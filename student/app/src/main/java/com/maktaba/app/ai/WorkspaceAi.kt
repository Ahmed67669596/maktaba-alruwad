package com.maktaba.app.ai

import android.content.Context
import com.maktaba.app.data.AiChatMessage
import org.json.JSONArray
import org.json.JSONObject

/**
 * «المساعد الذكي» على نمط NotebookLM: الطالب يختار مصادره ويكتب تعليماته،
 * وكل إجابة/ناتج مبني فقط على مقاطع مسترجعة من تلك المصادر مع استشهاد
 * [اسم الكتاب — صفحة N].
 *
 * الدالة المنشورة حالياً تعرف فقط summary|explain|questions|ask|flashcards،
 * وإعادة نشرها متوقفة على وصول لوحة Supabase. لذلك كل طلب هنا:
 *  1) يجرّب الوضع الجديد (chat/study_guide/mindmap/faq/timeline/briefing)
 *     مع حقول instructions/history/sources — تعمل فور إعادة النشر.
 *  2) إن ردّت الدالة القديمة 400 (old_function) يركّب الطلب نفسه عبر
 *     ask/summary: التعليمات وسجل المحادثة والمهمة في ترويسة حقل text
 *     قبل المقتطف، فيعمل التبويب كاملاً اليوم دون انتظار إعادة النشر.
 */
object WorkspaceAi {

    /** عقدة خريطة ذهنية قابلة للعرض كشجرة قابلة للطي. */
    data class MindNode(val title: String, val children: List<MindNode> = emptyList())

    // ---------------- استرجاع المقاطع من المصادر ----------------

    /** تطبيع عربي للمطابقة: إزالة التشكيل والتطويل وتوحيد الحروف المتشابهة. */
    fun normalizeForMatch(s: String): String {
        var t = GroundedAi.normalizeArabic(s)
        t = t.replace(Regex("[\\u064B-\\u0652\\u0670]"), "")
        t = t.replace('ة', 'ه').replace('ى', 'ي')
            .replace('إ', 'ا').replace('أ', 'ا').replace('آ', 'ا')
            .replace('ؤ', 'و').replace('ئ', 'ي')
        return t.lowercase()
    }

    private val stopWords = setOf(
        "في", "من", "الي", "على", "ان", "ما", "لا", "لم", "لن", "هو", "هي", "كان",
        "هذا", "هذه", "ذلك", "التي", "الذي", "كما", "عند", "بعد", "قبل", "بين",
        "مع", "او", "ثم", "قد", "كل", "اي", "بعض", "غير", "عن", "حيث", "اذا",
        "اشرح", "لخص", "اذكر", "عرف", "ما", "هو", "هي", "كيف", "لماذا", "متى",
        "the", "and", "of", "to", "in", "is", "are",
    )

    private fun keywords(query: String): List<String> =
        normalizeForMatch(query).split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 2 && it !in stopWords }
            .distinct()

    private data class Chunk(val book: String, val page: Int, val text: String, val order: Int)

    /** تقسيم صفحات المصادر لمقاطع ~1100 حرف مع الاحتفاظ باسم الكتاب والصفحة. */
    private fun chunks(docs: List<GroundedAi.SourceDoc>): List<Chunk> {
        val out = mutableListOf<Chunk>()
        var order = 0
        for (d in docs) {
            for (p in d.pages) {
                var rest = p.text.trim()
                if (rest.isBlank()) continue
                while (rest.length > 1100) {
                    var cut = rest.lastIndexOf(' ', 1100)
                    if (cut < 400) cut = 1100
                    out.add(Chunk(d.file.name, p.page, rest.substring(0, cut).trim(), order++))
                    rest = rest.substring(cut).trim()
                }
                if (rest.isNotBlank()) out.add(Chunk(d.file.name, p.page, rest, order++))
            }
        }
        return out
    }

    /**
     * مقتطف مستشهد به ≤ maxChars: كل مقطع مسبوق بـ[اسم الكتاب — صفحة N].
     * مع query: المقاطع الأعلى تطابقاً للكلمات المفتاحية (مُطبَّعة عربياً)
     * أولاً، مع إبقاء مقاطع من كل مصدر إن أمكن. بدون query (ملخص/استوديو):
     * عيّنة موزعة على طول كل مصدر حتى تُغطى الكتب كلها لا بداياتها فقط.
     */
    fun buildCitedExcerpt(
        docs: List<GroundedAi.SourceDoc>,
        query: String? = null,
        maxChars: Int = 17_000,
    ): String {
        val all = chunks(docs)
        if (all.isEmpty()) return ""
        val keys = if (query.isNullOrBlank()) emptyList() else keywords(query)
        val ordered: List<Chunk> = if (keys.isNotEmpty()) {
            val scored = all.map { c ->
                val norm = normalizeForMatch(c.text)
                var score = 0
                for (k in keys) {
                    var idx = norm.indexOf(k)
                    var hits = 0
                    while (idx >= 0 && hits < 6) { hits++; idx = norm.indexOf(k, idx + k.length) }
                    score += hits * (if (k.length >= 5) 3 else 2)
                }
                c to score
            }
            val relevant = scored.filter { it.second > 0 }
                .sortedWith(compareByDescending<Pair<Chunk, Int>> { it.second }.thenBy { it.first.order })
                .map { it.first }
            // إن لم يوجد تطابق حقيقي، عيّنة موزعة بدل مقاطع عشوائية.
            if (relevant.isEmpty()) distributed(all, docs) else relevant
        } else {
            distributed(all, docs)
        }
        val sb = StringBuilder()
        for (c in ordered) {
            val block = "[${c.book} — صفحة ${c.page}] ${c.text}\n"
            if (sb.length + block.length > maxChars) {
                if (sb.isEmpty()) sb.append(block.take(maxChars))
                continue
            }
            sb.append(block)
        }
        return sb.toString().trim()
    }

    /** عيّنة موزعة: خطوة ثابتة داخل كل مصدر على حدة فتُمثَّل كل المصادر. */
    private fun distributed(all: List<Chunk>, docs: List<GroundedAi.SourceDoc>): List<Chunk> {
        val perBook = docs.map { d -> all.filter { it.book == d.file.name } }
            .filter { it.isNotEmpty() }
        if (perBook.isEmpty()) return all
        val out = mutableListOf<Chunk>()
        // جولات متناوبة بين المصادر: مقطع من كل مصدر ثم التالي،
        // مع خطوة داخل المصدر حتى نغطي طوله كله لا أوله فقط.
        val cursors = perBook.map { book ->
            val step = maxOf(1, book.size / 18)
            book.filterIndexed { i, _ -> i % step == 0 }
        }
        var i = 0
        while (cursors.any { i < it.size }) {
            for (book in cursors) if (i < book.size) out.add(book[i])
            i++
        }
        return out
    }

    // ---------------- تركيب الطلبات ----------------

    private fun extra(
        instructions: String,
        history: List<AiChatMessage> = emptyList(),
        sources: List<String> = emptyList(),
    ): JSONObject = JSONObject().apply {
        if (instructions.isNotBlank()) put("instructions", instructions.take(1000))
        if (history.isNotEmpty()) {
            put("history", JSONArray(history.takeLast(12).map { m ->
                JSONObject().apply {
                    put("role", m.role)
                    put("content", m.text.take(2000))
                }
            }))
        }
        if (sources.isNotEmpty()) put("sources", JSONArray(sources.take(10)))
    }

    /**
     * ترويسة التركيب للأوضاع المنشورة: التعليمات + السجل + المهمة قبل
     * المقتطف داخل حقل text نفسه (حقل question في الدالة القديمة يُقتطع
     * عند 1000 حرف، فلا يصلح لحمل التعليمات والسجل).
     */
    private fun composedText(
        task: String,
        instructions: String,
        history: List<AiChatMessage>,
        excerpt: String,
    ): String {
        val sb = StringBuilder()
        sb.append("تعليمات مهمة: اعتمد فقط على مقاطع المصادر أسفل، واستشهد بصيغة ")
            .append("[اسم الكتاب — صفحة N] عند كل معلومة. إن لم توجد الإجابة في ")
            .append("المقاطع قل ذلك صراحة ولا تخمّن من خارجها.\n")
        if (instructions.isNotBlank()) {
            sb.append("تعليمات الطالب عن أسلوب الإجابة (التزم بها ما لم تتعارض مع ")
                .append("الاعتماد على المصادر): ").append(instructions.take(1000)).append('\n')
        }
        if (history.isNotEmpty()) {
            sb.append("سجل المحادثة حتى الآن:\n")
            for (m in history.takeLast(8)) {
                sb.append(if (m.role == "user") "الطالب: " else "المساعد: ")
                    .append(m.text.take(600)).append('\n')
            }
        }
        sb.append("المهمة: ").append(task).append("\n\nمقاطع المصادر:\n")
        // الترويسة + المقتطف داخل حد إرسال التطبيق (20 ألفاً).
        val head = sb.toString()
        return head + excerpt.take((19_500 - head.length).coerceAtLeast(2_000))
    }

    private fun titles(docs: List<GroundedAi.SourceDoc>) = docs.map { it.file.name }
    private fun firstMeta(docs: List<GroundedAi.SourceDoc>) =
        (docs.firstOrNull()?.file?.subject ?: "") to (docs.firstOrNull()?.file?.grade ?: "")

    /**
     * محادثة مع المصادر: يجرّب mode=chat (الدالة المحدّثة)، ويرجع لتركيب
     * ask عند الدالة المنشورة. النتيجة نص الإجابة أو errorKind الحقيقي.
     */
    suspend fun chat(
        context: Context,
        docs: List<GroundedAi.SourceDoc>,
        history: List<AiChatMessage>,
        question: String,
        instructions: String,
    ): CloudAi.Result {
        val excerpt = buildCitedExcerpt(docs, query = question)
        if (excerpt.isBlank()) return CloudAi.Result(errorKind = "upstream")
        val (subject, grade) = firstMeta(docs)
        val bookTitle = titles(docs).joinToString("، ")
        val fresh = CloudAi.call(
            context, "chat", excerpt,
            question = question.take(1000),
            bookTitle = bookTitle, subject = subject, grade = grade,
            extra = extra(instructions, history, titles(docs)),
        )
        if (fresh.ok || fresh.errorKind != "old_function") return fresh
        // الدالة المنشورة لا تعرف chat: ركّب عبر ask.
        return CloudAi.call(
            context, "ask",
            composedText("أجب عن سؤال الطالب التالي من المقاطع فقط.", instructions, history, excerpt),
            question = question.take(1000),
            bookTitle = bookTitle, subject = subject, grade = grade,
        )
    }

    /** أدوات الاستوديو النصية: الوضع الجديد + وضع الرجوع + مهمة التركيب. */
    data class StudioTool(
        val id: String,
        val title: String,
        val hint: String,
        val newMode: String,
        val fallbackMode: String, // ask | summary
        val task: String,
    )

    val studioTools: List<StudioTool> = listOf(
        StudioTool(
            "summary", "ملخص شامل", "ملخص منظّم بعناوين وأهم النقاط والمصطلحات",
            "summary", "summary",
            "اكتب ملخصاً شاملاً منظّماً بعناوين فرعية ونقاط من المقاطع فقط، ثم «أهم النقاط» ثم «مصطلحات مهمة» بتعريفات من النص، مع الاستشهاد [اسم الكتاب — صفحة N].",
        ),
        StudioTool(
            "study_guide", "دليل مذاكرة", "مفاهيم أساسية وتعريفات ونقاط امتحان محتملة",
            "study_guide", "summary",
            "اكتب دليل مذاكرة من المقاطع فقط: ١) المفاهيم الأساسية وشرحها، ٢) التعريفات المهمة حرفياً من النص، ٣) العلاقات والمقارنات، ٤) نقاط يُحتمل أن تأتي في الامتحان مع سبب أهميتها من النص، ٥) أسئلة مراجعة سريعة بإجاباتها. استشهد [اسم الكتاب — صفحة N].",
        ),
        StudioTool(
            "faq", "أسئلة شائعة", "أهم الأسئلة التي يسألها الطلاب وإجاباتها من المصادر",
            "faq", "ask",
            "اكتب قائمة أسئلة شائعة (٨–١٢ سؤالاً) كما يسألها الطلاب عن هذا المحتوى، كل سؤال بصيغة «س:» وإجابته «ج:» من المقاطع فقط مع الاستشهاد [اسم الكتاب — صفحة N].",
        ),
        StudioTool(
            "timeline", "خط زمني", "الأحداث والتواريخ مرتبة زمنياً إن وُجدت",
            "timeline", "ask",
            "استخرج خطاً زمنياً من المقاطع فقط: كل حدث أو تاريخ مذكور مرتباً من الأقدم للأحدث بصيغة «التاريخ/الفترة — الحدث» مع الاستشهاد [اسم الكتاب — صفحة N]. إن لم توجد تواريخ أو أحداث مرتبة في المقاطع قل ذلك صراحة واذكر تسلسل الموضوعات كما وردت.",
        ),
        StudioTool(
            "briefing", "تقرير موجز", "موجز تنفيذي: الفكرة، الأدلة، الخلاصة",
            "briefing", "summary",
            "اكتب تقريراً موجزاً من المقاطع فقط: «الخلاصة في سطرين»، ثم «أهم الأفكار والأدلة» بنقاط مستشهد بها [اسم الكتاب — صفحة N]، ثم «ما يجب أن يتذكره الطالب» و«نقاط تحتاج مراجعة».",
        ),
        StudioTool(
            "mindmap", "خريطة ذهنية", "شجرة مفاهيم قابلة للطي من محتوى المصادر",
            "mindmap", "ask",
            "ابنِ خريطة ذهنية من المقاطع فقط وأعد JSON فقط دون أي نص قبله أو بعده بهذا الشكل بالضبط: {\"title\":\"الموضوع الرئيسي\",\"children\":[{\"title\":\"فرع\",\"children\":[{\"title\":\"نقطة\"}]}]}. اجعل ٤–٧ فروع رئيسية، ولكل فرع ٢–٥ نقاط قصيرة من النص، واذكر الصفحة داخل عنوان النقطة إن أمكن مثل «النقطة [صفحة 12]».",
        ),
    )

    /**
     * توليد ناتج استوديو نصي/خريطة: الوضع الجديد أولاً، والرجوع لتركيب
     * ask/summary عند الدالة المنشورة. تعليمات الطالب تُرفق دائماً.
     */
    suspend fun studio(
        context: Context,
        tool: StudioTool,
        docs: List<GroundedAi.SourceDoc>,
        instructions: String,
    ): CloudAi.Result {
        val excerpt = buildCitedExcerpt(docs, query = null)
        if (excerpt.isBlank()) return CloudAi.Result(errorKind = "upstream")
        val (subject, grade) = firstMeta(docs)
        val bookTitle = titles(docs).joinToString("، ")
        // ملخص شامل يعمل اليوم أصلاً (summary منشور)؛ التعليمات في الترويسة
        // لأن وضع summary المنشور يأخذ المهمة من question المقتطع.
        if (tool.id == "summary") {
            return CloudAi.call(
                context, "summary",
                composedText(tool.task, instructions, emptyList(), excerpt),
                question = "ملخص شامل من المصادر المحددة",
                bookTitle = bookTitle, subject = subject, grade = grade,
                extra = extra(instructions, sources = titles(docs)),
            )
        }
        val fresh = CloudAi.call(
            context, tool.newMode, excerpt,
            question = tool.task.take(1000),
            bookTitle = bookTitle, subject = subject, grade = grade,
            extra = extra(instructions, sources = titles(docs)),
        )
        if (fresh.ok || fresh.errorKind != "old_function") return fresh
        return CloudAi.call(
            context, tool.fallbackMode,
            composedText(tool.task, instructions, emptyList(), excerpt),
            question = tool.title,
            bookTitle = bookTitle, subject = subject, grade = grade,
        )
    }

    /**
     * أسئلة تدريبية من المصادر (mode=questions المنشور): التعليمات في
     * ترويسة النص لأن وضع questions يتجاهل حقل question.
     */
    suspend fun questions(
        context: Context,
        docs: List<GroundedAi.SourceDoc>,
        instructions: String,
        count: Int,
    ): CloudAi.Result {
        val excerpt = buildCitedExcerpt(docs, query = null)
        if (excerpt.isBlank()) return CloudAi.Result(errorKind = "upstream")
        val (subject, grade) = firstMeta(docs)
        return CloudAi.call(
            context, "questions",
            composedText(
                "أنشئ أسئلة اختيار من متعدد من المقاطع فقط كما هو مطلوب في تعليمات النظام.",
                instructions, emptyList(), excerpt,
            ),
            bookTitle = titles(docs).joinToString("، "),
            subject = subject, grade = grade, count = count,
            extra = extra(instructions, sources = titles(docs)),
        )
    }

    /** بطاقات ذكية من المصادر (mode=flashcards المنشور منذ إعادة نشر 11 ديسمبر). */
    suspend fun flashcards(
        context: Context,
        docs: List<GroundedAi.SourceDoc>,
        instructions: String,
        count: Int,
    ): CloudAi.CardsOutcome {
        val excerpt = buildCitedExcerpt(docs, query = null)
        if (excerpt.isBlank()) return CloudAi.CardsOutcome(errorKind = "upstream")
        val (subject, grade) = firstMeta(docs)
        return CloudAi.callFlashcards(
            context,
            composedText(
                "أنشئ بطاقات حفظ من المقاطع فقط كما هو مطلوب في تعليمات النظام.",
                instructions, emptyList(), excerpt,
            ),
            bookTitle = titles(docs).joinToString("، "),
            subject = subject, grade = grade, count = count,
        )
    }

    // ---------------- تحليل الخريطة الذهنية ----------------

    /**
     * يحلّل شجرة الخريطة من JSON الدالة أو من نص النموذج (JSON داخل النص
     * أو مخطط مندرج بمسافات/شرطات). يعيد null إن تعذّر التحليل فيُعرض النص.
     */
    fun parseMindmap(raw: String?): MindNode? {
        if (raw.isNullOrBlank()) return null
        val s = raw.trim()
            .replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*```$"), "")
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try {
                val node = nodeFromJson(JSONObject(s.substring(start, end + 1)), 0)
                if (node != null && node.children.isNotEmpty()) return node
            } catch (_: Throwable) { /* جرّب المخطط النصي */ }
        }
        return parseOutline(s)
    }

    private fun nodeFromJson(o: JSONObject, depth: Int): MindNode? {
        if (depth > 5) return null
        val title = o.optString("title").ifBlank { o.optString("name") }
            .ifBlank { o.optString("label") }.trim()
        if (title.isBlank()) return null
        val kids = mutableListOf<MindNode>()
        val arr = o.optJSONArray("children") ?: o.optJSONArray("nodes")
        if (arr != null) {
            for (i in 0 until minOf(arr.length(), 12)) {
                val c = arr.optJSONObject(i) ?: continue
                nodeFromJson(c, depth + 1)?.let { kids.add(it) }
            }
        }
        return MindNode(title.take(160), kids)
    }

    /** مخطط نصي مندرج: سطر بلا إزاحة = جذر/فرع، والإزاحة تحدد العمق. */
    private fun parseOutline(s: String): MindNode? {
        val lines = s.lines().map { it.trimEnd() }.filter { it.isNotBlank() }
        if (lines.size < 3) return null
        data class Line(val depth: Int, val title: String)
        val parsed = lines.mapNotNull { line ->
            val indent = line.takeWhile { it == ' ' || it == '\t' }.length
            var title = line.trim()
                .removePrefix("-").removePrefix("•").removePrefix("*").trim()
            title = title.replace(Regex("^\\d+[.)]\\s*"), "")
                .replace(Regex("^#{1,6}\\s*"), "").trim()
            if (title.isBlank() || title.length > 200) null
            else Line(indent / 2, title)
        }
        if (parsed.size < 3) return null
        val minDepth = parsed.minOf { it.depth }
        // بناء شجرة بمكدس: كل سطر ابن لآخر سطر أقل عمقاً منه.
        class Builder(val title: String) { val kids = mutableListOf<Builder>() }
        val root = Builder(parsed.first().title)
        val stack = mutableListOf<Pair<Int, Builder>>()
        stack.add((parsed.first().depth - minDepth) to root)
        for (line in parsed.drop(1)) {
            val depth = line.depth - minDepth
            val node = Builder(line.title)
            while (stack.size > 1 && stack.last().first >= depth) stack.removeAt(stack.lastIndex)
            stack.last().second.kids.add(node)
            stack.add(depth to node)
        }
        fun freeze(b: Builder): MindNode = MindNode(b.title, b.kids.map { freeze(it) })
        val tree = freeze(root)
        return if (tree.children.isEmpty()) null else tree
    }

    /** نص قابل للمشاركة/الحفظ من شجرة الخريطة (مخطط مندرج). */
    fun mindmapToText(node: MindNode, depth: Int = 0): String {
        val sb = StringBuilder()
        sb.append("  ".repeat(depth)).append(if (depth == 0) "" else "- ")
            .append(node.title).append('\n')
        for (c in node.children) sb.append(mindmapToText(c, depth + 1))
        return sb.toString()
    }
}
