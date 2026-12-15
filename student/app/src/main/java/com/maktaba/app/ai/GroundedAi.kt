package com.maktaba.app.ai

import android.content.Context
import com.maktaba.app.data.LibFile
import com.maktaba.app.data.Question
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.text.Normalizer

/**
 * "دفتر الملاحظات" (NotebookLM-style) — ذكاء اصطناعي مقيّد بالمصادر:
 * الطالب يختار ملفاً أو أكثر، وكل الشرح والملخص والمراجعة والأسئلة تُولَّد
 * من نص تلك الملفات فقط، مع ذكر اسم الملف ورقم الصفحة في كل إجابة.
 *
 * التنفيذ محلي بالكامل (استخلاص نص + OCR عند الحاجة + تلخيص استخلاصي +
 * توليد أسئلة من الجمل): لا مفتاح API ولا بيانات اعتماد داخل التطبيق،
 * ولا يرسل نص الكتب لأي خادم، ويعمل أوفلاين بعد تنزيل الملف.
 *
 * إصلاح 2026-12-11 («لم أجد نصاً»): السبب لم يكن أن الكتب المدرسية
 * ممسوحة — كتاب التربية الإسلامية ثاني ابتدائي له طبقة نص حقيقية
 * (تحققنا في VM: 56/56 صفحة، 241 جملة). السبب أن أصول pdfbox-android
 * (موارد cmap) لم تكن تُحزم في الـ APK فكان الاستخلاص يرمي IOException
 * على الجهاز، ثم يُحفظ الفشل الفارغ في الذاكرة المؤقتة للأبد. الآن:
 * الأصول تُحزم، والذاكرة المؤقتة v2 لا تحفظ النتائج الفارغة أبداً،
 * والنص العربي يُطبَّع (إزالة محارف الاتجاه والتطويل وإصلاح لام-ألف)،
 * والكتب الممسوحة فعلاً (امتحانات/مذكرات) تُقرأ بـ OCR عربي على الجهاز
 * (Tesseract) مرة واحدة مع تقدم وإلغاء واستئناف، ثم تُحفظ.
 */
object GroundedAi {
    data class PageText(val page: Int, val text: String)
    data class SourceDoc(val file: LibFile, val pages: List<PageText>)

    private val stopWords = setOf(
        "في", "من", "إلى", "على", "أن", "إن", "ما", "لا", "لم", "لن", "هو", "هي", "كان", "يكون",
        "هذا", "هذه", "ذلك", "التي", "الذي", "الذين", "كما", "عند", "بعد", "قبل", "بين", "مع",
        "أو", "و", "ثم", "قد", "لقد", "كل", "أي", "بعض", "غير", "عن", "لدى", "حيث", "إذا",
        "the", "and", "of", "to", "in", "is", "are", "a", "an",
    )

    // ---------------- تطبيع النص العربي المستخرج ----------------

    /**
     * يصلح آثار استخراج PDF العربي الشائعة: محارف تحكم الاتجاه (bidi)،
     * التطويل، أشكال العرض (presentation forms عبر NFKC)، وانقلاب
     * لام-ألف في بداية الكلمة (االبتدائية→الابتدائية، اإلسالمية→الإسلامية،
     * املرحلة→المرحلة) وكلمات شائعة (اهلل→الله، الرمحن→الرحمن، يف→في).
     */
    fun normalizeArabic(raw: String): String {
        var s = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        s = s.replace(Regex("[\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069\\u0640\\u00AD]"), "")
        s = s.replace("اهلل", "الله").replace("الرمحن", "الرحمن")
            .replace("إىل", "إلى").replace("السالم", "السلام")
        s = Regex("(^|\\s)اال(?=[\\u0600-\\u06FF])").replace(s) { "${it.groupValues[1]}الا" }
        s = Regex("(^|\\s)اإل(?=[\\u0600-\\u06FF])").replace(s) { "${it.groupValues[1]}الإ" }
        s = Regex("(^|\\s)األ(?=[\\u0600-\\u06FF])").replace(s) { "${it.groupValues[1]}الأ" }
        s = Regex("(^|\\s)امل(?=[\\u0600-\\u06FF])").replace(s) { "${it.groupValues[1]}الم" }
        s = Regex("(^|\\s)يف(?=\\s|$)").replace(s) { "${it.groupValues[1]}في" }
        return s.replace(Regex("\\s+"), " ").trim()
    }

    fun arabicLetters(s: String): Int = s.count { it in '\u0600'..'\u06FF' }

    // ---------------- الذاكرة المؤقتة v2 ----------------
    // الصيغة: سطر أول ###META total=N done=M ocr=0|1### ثم كتل ###PAGE n###
    // done<total يعني OCR جزئي قابل للاستئناف. لا تُحفظ نتيجة فارغة أبداً
    // (تسميم الذاكرة كان جزءاً من عطل «لم أجد نصاً»).

    private data class CacheData(val total: Int, val done: Int, val ocr: Boolean, val pages: List<PageText>)

    fun cacheFile(context: Context, fileId: String): File =
        File(context.filesDir, "text2/$fileId.txt")

    private fun readCache(context: Context, fileId: String): CacheData? {
        val cache = cacheFile(context, fileId)
        if (!cache.exists()) return null
        return try {
            val lines = cache.readLines()
            if (lines.isEmpty()) { cache.delete(); return null }
            val meta = Regex("###META total=(\\d+) done=(\\d+) ocr=(\\d)###")
                .matchEntire(lines[0].trim())
            if (meta == null) { cache.delete(); return null }
            val pages = mutableListOf<PageText>()
            var page = 0
            val buf = StringBuilder()
            for (line in lines.drop(1)) {
                val m = Regex("###PAGE (\\d+)###").matchEntire(line.trim())
                if (m != null) {
                    if (page > 0 && buf.isNotBlank()) pages.add(PageText(page, buf.toString().trim()))
                    page = m.groupValues[1].toIntOrNull() ?: 0; buf.clear()
                } else buf.append(line).append(' ')
            }
            if (page > 0 && buf.isNotBlank()) pages.add(PageText(page, buf.toString().trim()))
            val total = meta.groupValues[1].toInt()
            val done = meta.groupValues[2].toInt()
            // ذاكرة مكتملة لكن بلا أي نص = مسمومة من بناء قديم: احذف وأعد.
            if (done >= total && pages.isEmpty()) { cache.delete(); return null }
            CacheData(total, done, meta.groupValues[3] == "1", pages)
        } catch (_: Throwable) {
            try { cache.delete() } catch (_: Throwable) { }
            null
        }
    }

    /**
     * صفحات الكتاب من الذاكرة المؤقتة إن كانت مكتملة — للبحث الشامل
     * الفوري دون إعادة استخراج. null = غير مفهرس بعد (أو فهرسة جزئية).
     */
    fun cachedPages(context: Context, fileId: String): List<PageText>? {
        val cached = readCache(context, fileId) ?: return null
        return if (cached.done >= cached.total && cached.pages.isNotEmpty()) cached.pages else null
    }

    private fun writeCache(context: Context, fileId: String, total: Int, done: Int, ocr: Boolean, pages: List<PageText>) {
        // لا تحفظ نتيجة مكتملة فارغة أبداً.
        if (done >= total && pages.isEmpty()) return
        try {
            val cache = cacheFile(context, fileId)
            cache.parentFile?.mkdirs()
            val sb = StringBuilder("###META total=$total done=$done ocr=${if (ocr) 1 else 0}###\n")
            for (p in pages.sortedBy { it.page }) {
                sb.append("###PAGE ${p.page}###\n").append(p.text).append('\n')
            }
            cache.writeText(sb.toString())
        } catch (_: Throwable) { /* التخزين المؤقت اختياري */ }
    }

    // ---------------- الاستخلاص + OCR ----------------

    /**
     * يستخرج نص الكتاب صفحة صفحة: طبقة النص أولاً، وإن كانت فارغة/ضئيلة
     * (كتاب ممسوح ضوئياً) يقرأ الصفحات بـ OCR عربي على الجهاز مع تقدم
     * وإلغاء واستئناف من الذاكرة المؤقتة. onProgress(done, total, ocr).
     */
    fun extract(
        context: Context,
        file: LibFile,
        localPdf: File,
        onProgress: ((done: Int, total: Int, ocr: Boolean) -> Unit)? = null,
        isCancelled: () -> Boolean = { false },
    ): List<PageText> {
        val cached = readCache(context, file.id)
        if (cached != null && cached.done >= cached.total && cached.pages.isNotEmpty()) {
            return cached.pages
        }

        // 1) طبقة النص عبر PDFBox (تعمل الآن بعد حزم أصول pdfbox في APK).
        val textLayer = extractTextLayer(context, localPdf)
        val totalPages = textLayer.second
        val layerPages = textLayer.first
        val layerArabic = layerPages.sumOf { arabicLetters(it.text) }
        val layerSentences = sentences(layerPages).size
        if (layerArabic >= 300 && layerSentences >= 3) {
            writeCache(context, file.id, totalPages, totalPages, ocr = false, layerPages)
            return layerPages
        }

        // 2) كتاب ممسوح (أو طبقة نص شبه فارغة): OCR صفحة صفحة.
        // الصفحات ذات نص حقيقي تُحتفظ بها كما هي، والباقي يُقرأ ضوئياً.
        val existing = (cached?.pages ?: emptyList()).associateBy { it.page }.toMutableMap()
        for (p in layerPages) {
            if (arabicLetters(p.text) >= 40 && p.page !in existing) existing[p.page] = p
        }
        val startDone = cached?.done ?: 0
        val result = Ocr.ocrPages(
            context, localPdf,
            startAfterPage = startDone,
            existing = existing,
            onProgress = onProgress,
            isCancelled = isCancelled,
        )
        val pages = result.pages.sortedBy { it.page }
        if (result.ok) {
            // احفظ حتى لو جزئياً (إلغاء) ليُستأنف لاحقاً؛ writeCache
            // يرفض حفظ نتيجة مكتملة فارغة.
            writeCache(context, file.id, result.totalPages, result.donePages, ocr = true, pages)
        }
        // إن فشل OCR كلياً لكن طبقة النص فيها شيء، أعد ما وُجد بدل لا شيء.
        return if (pages.isNotEmpty()) pages else layerPages
    }

    /** طبقة النص فقط. يعيد (الصفحات ذات النص، إجمالي عدد الصفحات). */
    private fun extractTextLayer(context: Context, localPdf: File): Pair<List<PageText>, Int> {
        var doc: PDDocument? = null
        return try {
            PDFBoxResourceLoader.init(context)
            doc = PDDocument.load(localPdf)
            val total = doc.numberOfPages
            val out = mutableListOf<PageText>()
            val stripper = PDFTextStripper()
            for (p in 1..total) {
                stripper.startPage = p
                stripper.endPage = p
                val t = normalizeArabic(stripper.getText(doc))
                if (t.isNotEmpty()) out.add(PageText(p, t))
            }
            out to total
        } catch (_: Throwable) {
            // يشمل غياب موارد pdfbox أو JP2Decoder أو نفاد ذاكرة:
            // OCR في extract() هو البديل، فلا نتعطل هنا.
            emptyList<PageText>() to 0
        } finally {
            try { doc?.close() } catch (_: Throwable) { }
        }
    }

    /** يقسّم نص الصفحات إلى جمل مع رقم الصفحة (تقسيم متين ضد القطع الطويلة). */
    fun sentences(pages: List<PageText>): List<Pair<Int, String>> {
        val out = mutableListOf<Pair<Int, String>>()
        for (p in pages) {
            val segments = p.text.split(Regex("(?<=[.!؟…])\\s+|\\n+"))
            for (seg in segments) {
                var rest = seg.trim()
                // قطعة بلا ترقيم جمل (شائع في OCR وطبقات النص): قسّمها
                // عند الفواصل العربية أو حدود كلمات حتى لا تُرفض كلها.
                while (rest.length > 400) {
                    var cut = rest.lastIndexOf('،', 380)
                    if (cut < 120) cut = rest.lastIndexOf(' ', 380)
                    if (cut < 60) break
                    val head = rest.substring(0, cut + 1).trim()
                    if (head.length in 25..400 && arabicLetters(head) >= 10) out.add(p.page to head)
                    rest = rest.substring(cut + 1).trim()
                }
                if (rest.length in 25..400 && arabicLetters(rest) >= 10) out.add(p.page to rest)
            }
        }
        return out
    }

    private fun wordFreq(sents: List<String>): Map<String, Int> {
        val freq = mutableMapOf<String, Int>()
        for (s in sents) {
            s.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 && it !in stopWords }
                .forEach { freq[it] = (freq[it] ?: 0) + 1 }
        }
        return freq
    }

    /** ملخص استخلاصي: أهم الجمل من المصادر المحددة فقط، مع الصفحات. */
    fun summarize(docs: List<SourceDoc>, maxSentences: Int = 6): List<Pair<String, String>> {
        val all = docs.flatMap { d -> sentences(d.pages).map { (page, s) -> Triple(d.file.name, page, s) } }
        if (all.isEmpty()) return emptyList()
        val freq = wordFreq(all.map { it.third })
        return all.sortedByDescending { (_, _, s) ->
            s.split(Regex("[^\\p{L}\\p{N}]+")).sumOf { freq[it] ?: 0 }
        }.take(maxSentences)
            .sortedBy { it.second }
            .map { (file, page, s) -> "$file — صفحة $page" to s }
    }

    /** شرح صفحة/موضوع: الجمل الأقرب للموضوع من المصادر المحددة فقط. */
    fun explain(docs: List<SourceDoc>, topic: String): List<Pair<String, String>> {
        val keys: List<String> = topic.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }
            .map { normalizeArabic(it) }
        val all: List<Triple<String, Int, String>> = ArrayList<Triple<String, Int, String>>().apply {
            for (d in docs) for ((page, s) in sentences(d.pages)) add(Triple(d.file.name, page, s))
        }
        val scored = ArrayList<Pair<Triple<String, Int, String>, Int>>()
        for (t in all) {
            var score = 0
            for (k in keys) if (t.third.contains(k)) score += 2
            if (score > 0) scored.add(t to score)
        }
        scored.sortByDescending { it.second }
        val picked: List<Triple<String, Int, String>> = if (scored.isNotEmpty()) {
            scored.map { it.first }
        } else {
            summarize(docs, 4).map { (src, s) -> Triple(src, 0, s) }
        }
        val out = ArrayList<Pair<String, String>>()
        for ((file, page, s) in picked.take(5)) out.add("$file — صفحة $page" to s)
        return out
    }

    /** مراجعة: نقاط رئيسية + بطاقات حفظ مستخرجة من المصادر. */
    fun review(docs: List<SourceDoc>): Pair<List<Pair<String, String>>, List<Pair<String, String>>> {
        val summary = summarize(docs, 5)
        val all = docs.flatMap { d -> sentences(d.pages).map { (page, s) -> Triple(d.file.name, page, s) } }
        val freq = wordFreq(all.map { it.third })
        val terms = freq.entries.sortedByDescending { it.value }.take(6)
        val cards = terms.mapNotNull { (term, _) ->
            val s = all.find { it.third.contains(term) } ?: return@mapNotNull null
            "ما المقصود بـ «$term»؟ (من ${s.first} — صفحة ${s.second})" to s.third
        }
        return summary to cards
    }

    /**
     * توليد أسئلة من نص المصادر المحددة فقط.
     * كل سؤال يذكر الملف والصفحة، ويذهب للمراجعة (pending) قبل النشر.
     */
    fun generateQuestions(docs: List<SourceDoc>, count: Int, type: String): List<Question> {
        val all = docs.flatMap { d -> sentences(d.pages).map { (page, s) -> Triple(d.file, page, s) } }
        if (all.isEmpty()) return emptyList()
        val freq = wordFreq(all.map { it.third })
        val keyWords = freq.entries.sortedByDescending { it.value }.map { it.key }
        val picked = all.shuffled().take(count * 2)
        val out = mutableListOf<Question>()
        var n = 0
        for ((file, page, s) in picked) {
            if (out.size >= count) break
            val id = "ai-${System.currentTimeMillis()}-$n"; n++
            when (type) {
                "tf" -> {
                    val truthful = out.size % 2 == 0
                    val text = if (truthful) s else s.replace(Regex("\\b(هو|هي|يكون|تكون)\\b"), "ليس")
                    out.add(Question(id, "صح أم خطأ: $text", listOf("صح", "خطأ"),
                        if (truthful) 0 else 1,
                        "الإجابة من النص الأصلي: «$s»",
                        file.subject, file.name, page, "tf", "ai", "pending"))
                }
                "essay" -> {
                    out.add(Question(id, "اشرح باختصار: ما ورد في النص التالي؟ «${s.take(150)}»", emptyList(), -1,
                        "إجابة نموذجية من النص: «$s»",
                        file.subject, file.name, page, "essay", "ai", "pending"))
                }
                else -> {
                    val keyword = keyWords.firstOrNull { s.contains(it) } ?: continue
                    val blanked = s.replace(keyword, "........")
                    val distractors = keyWords.filter { it != keyword && !s.contains(it) }.take(3)
                    if (distractors.size < 3) continue
                    val options = (distractors + keyword).shuffled()
                    out.add(Question(id, "أكمل من النص: $blanked", options, options.indexOf(keyword),
                        "الإجابة من النص الأصلي: «$s»",
                        file.subject, file.name, page, "mcq", "ai", "pending"))
                }
            }
        }
        return out
    }
}
