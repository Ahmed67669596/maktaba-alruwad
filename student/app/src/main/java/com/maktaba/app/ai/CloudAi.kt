package com.maktaba.app.ai

import android.content.Context
import com.maktaba.app.data.CloudSync
import com.maktaba.app.data.Question
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * ذكاء اصطناعي سحابي حقيقي (دالة Supabase Edge ‏maktaba-ai -> Gemini).
 *
 * التطبيق يرسل مقتطفاً من نص الكتاب المستخرج محلياً (مع علامات صفحات)
 * ويستلم ملخصاً/شرحاً/إجابة/أسئلة متماسكة. لا مفتاح LLM في التطبيق
 * أبداً — المفتاح في أسرار Supabase، والتطبيق يستخدم مفتاح anon فقط.
 * أي فشل (لا اتصال، لا مفتاح بعد، حصة منتهية، مهلة) يعيد null فيرجع
 * المستدعي بصمت للنتيجة المحلية الاستخلاصية مع تنبيه «وضع محلي».
 * النتائج الناجحة تُحفظ محلياً لتوفير الحصة؛ «تحديث» يتجاوز الحفظ.
 */
object CloudAi {
    /** نتيجة الاستدعاء: عند الفشل errorKind يميّز السبب الحقيقي للواجهة
     *  (timeout | offline | no_key | quota | old_function | upstream)
     *  فلا تُلام الشبكة إن ردّ الخادم بخطأ. */
    data class Result(
        val text: String? = null,
        val questions: List<Question> = emptyList(),
        val errorKind: String? = null,
        val httpCode: Int = 0,
        /** شجرة خريطة ذهنية JSON من الدالة المحدّثة (mode=mindmap) إن وُجدت. */
        val mindmapJson: String? = null,
    ) {
        val ok: Boolean get() = errorKind == null
    }

    /** رسالة عربية دقيقة لسبب فشل الذكاء السحابي. */
    fun errorMessage(kind: String?, httpCode: Int = 0): String = when (kind) {
        "timeout" -> "انتهت المهلة: الخادم أخذ وقتاً طويلاً في الرد (الشبكة بطيئة أو النموذج مشغول) — حاول تاني."
        "offline" -> "لا اتصال فعلياً بخادم الذكاء — تأكد من الإنترنت وحاول تاني."
        "no_key" -> "الذكاء السحابي غير مفعّل بعد (لا مفتاح API في Supabase) — فعّله أولاً ثم حاول تاني."
        "quota" -> "انتهت حصة الذكاء الاصطناعي مؤقتاً — انتظر قليلاً وحاول تاني."
        "old_function" -> "دالة الذكاء في Supabase بالنسخة القديمة — حدّثها بلصق الكود الجديد في اللوحة ثم حاول تاني."
        "upstream" -> "خطأ من خادم الذكاء الاصطناعي" +
            (if (httpCode > 0) " (رمز $httpCode)" else "") + " — حاول تاني بعد قليل."
        else -> "تعذّر الوصول للذكاء السحابي — حاول تاني."
    }

    private const val MAX_PAYLOAD = 20_000

    // ---------------- بناء المقتطف من المصادر ----------------

    /**
     * مقتطف ≤20 ألف حرف بعلامات [صفحة N] واسم الكتاب.
     * مع query (سؤال/موضوع/أسئلة): الصفحات الأقرب للكلمات المفتاحية أولاً.
     * بدون query (ملخص): عيّنة موزعة على طول الكتاب (بداية/وسط/نهاية).
     */
    fun buildExcerpt(docs: List<GroundedAi.SourceDoc>, query: String? = null, seed: Int = 0): String {
        val pages = docs.flatMap { d -> d.pages.map { d.file.name to it } }
            .filter { it.second.text.isNotBlank() }
        if (pages.isEmpty()) return ""
        val ordered: List<Pair<String, GroundedAi.PageText>> = if (!query.isNullOrBlank()) {
            val keys = query.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 }
            if (keys.isEmpty()) pages else pages.sortedByDescending { (_, p) ->
                keys.sumOf { k -> p.text.split(k).size - 1 }
            }
        } else {
            // توزيع متساوٍ: خطوة ثابتة عبر كل الصفحات حتى نغطي الكتاب كله.
            // seed يزيح نقطة البداية فتتنوع المقتطفات عند «ولّد مجموعة جديدة».
            val step = maxOf(1, pages.size / 40)
            val offset = if (step > 1) Math.floorMod(seed, step) else 0
            val sampled = pages.filterIndexed { i, _ -> (i + offset) % step == 0 }
            if (sampled.isEmpty()) pages else sampled
        }
        val sb = StringBuilder()
        var currentBook = ""
        for ((book, page) in ordered) {
            val chunk = "[صفحة ${page.page}] ${page.text}\n"
            if (sb.length + chunk.length > MAX_PAYLOAD) {
                if (sb.isEmpty()) sb.append(chunk.take(MAX_PAYLOAD))
                continue
            }
            if (book != currentBook) {
                sb.append("\n=== $book ===\n"); currentBook = book
            }
            sb.append(chunk)
        }
        return sb.toString().trim()
    }

    // ---------------- الحفظ المحلي للنتائج ----------------

    fun cacheKey(mode: String, bookIds: List<String>, question: String, count: Int): String {
        val raw = mode + "|" + bookIds.sorted().joinToString(",") + "|" + question.trim() + "|" + count
        return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun cacheFile(context: Context, key: String) =
        File(context.filesDir, "cloud_ai/$key.json")

    fun cached(context: Context, key: String, subject: String, sourceFile: String): Result? {
        return try {
            val f = cacheFile(context, key)
            if (!f.exists()) return null
            parseResponse(JSONObject(f.readText()), subject, sourceFile)
        } catch (_: Throwable) {
            null
        }
    }

    private fun saveCache(context: Context, key: String, body: JSONObject) {
        try {
            val f = cacheFile(context, key)
            f.parentFile?.mkdirs()
            f.writeText(body.toString())
        } catch (_: Throwable) { /* اختياري */ }
    }

    // ---------------- الاستدعاء ----------------

    /**
     * يستدعي الدالة السحابية ويعيد النتيجة أو سبب الفشل الحقيقي في
     * errorKind (المستدعي يرجع محلياً مع عرض السبب). mode:
     * summary|explain|questions|ask. مهلة قراءة 90 ثانية: قياسات حقيقية
     * أظهرت 14–25 ثانية من VM قريبة، ومن شبكة موبايل سودانية لفرانكفورت
     * + زمن النموذج قد تتجاوز 30 ثانية بسهولة.
     */
    suspend fun call(
        context: Context,
        mode: String,
        text: String,
        question: String = "",
        bookTitle: String = "",
        subject: String = "",
        grade: String = "",
        count: Int = 5,
        cacheKey: String? = null,
        /** حقول إضافية للدالة المحدّثة (instructions/history/sources)؛
         *  الدالة المنشورة حالياً تتجاهلها، فيعمل التطبيق قبل إعادة النشر. */
        extra: JSONObject? = null,
    ): Result = withContext(Dispatchers.IO) {
        val cfg = CloudSync.loadConfig(context)
        if (!cfg.enabled) return@withContext Result(errorKind = "no_key")
        if (text.isBlank()) return@withContext Result(errorKind = "upstream")
        val payload = JSONObject().apply {
            put("mode", mode)
            put("text", text.take(MAX_PAYLOAD))
            if (question.isNotBlank()) put("question", question)
            if (bookTitle.isNotBlank()) put("bookTitle", bookTitle)
            if (subject.isNotBlank()) put("subject", subject)
            if (grade.isNotBlank()) put("grade", grade)
            put("count", count)
            // دمج الحقول الإضافية (لا تطغى على الحقول الأساسية أعلاه).
            if (extra != null) {
                val keys = extra.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (!has(k)) put(k, extra.opt(k))
                }
            }
        }
        var conn: HttpURLConnection? = null
        try {
            conn = URL(cfg.url + "/functions/v1/maktaba-ai").openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 90_000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("apikey", cfg.anonKey)
            conn.setRequestProperty("Authorization", "Bearer ${cfg.anonKey}")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader()?.readText() ?: ""
            if (code !in 200..299) {
                val err = try { JSONObject(raw).optString("error") } catch (_: Throwable) { "" }
                return@withContext Result(
                    errorKind = when {
                        err == "no_key" || code == 503 -> "no_key"
                        err == "quota" || code == 429 -> "quota"
                        err == "bad_request" || code == 400 -> "old_function"
                        else -> "upstream"
                    },
                    httpCode = code,
                )
            }
            val body = JSONObject(raw)
            if (!body.optBoolean("ok", false)) {
                return@withContext Result(errorKind = "upstream", httpCode = code)
            }
            val result = parseResponse(body, subject, bookTitle)
                ?: return@withContext Result(errorKind = "upstream", httpCode = code)
            if (cacheKey != null) saveCache(context, cacheKey, body)
            result
        } catch (e: java.net.SocketTimeoutException) {
            Result(errorKind = "timeout")
        } catch (_: Throwable) {
            Result(errorKind = "offline")
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) { }
        }
    }

    /** نتيجة توليد البطاقات: cards عند النجاح، وإلا errorKind لرسالة عربية دقيقة.
     *  errorKind: offline | no_key | quota | old_function | upstream */
    data class CardsOutcome(val cards: List<Pair<String, String>> = emptyList(), val errorKind: String? = null)

    /**
     * توليد بطاقات حفظ (mode=flashcards). خلافاً لـ call() يميّز سبب الفشل
     * لأن الواجهة تعرض رسالة لكل حالة — ومنها الدالة القديمة قبل إعادة النشر
     * (400 bad_request لأنها لا تعرف mode=flashcards بعد).
     */
    suspend fun callFlashcards(
        context: Context,
        text: String,
        bookTitle: String = "",
        subject: String = "",
        grade: String = "",
        count: Int = 20,
    ): CardsOutcome = withContext(Dispatchers.IO) {
        val cfg = CloudSync.loadConfig(context)
        if (!cfg.enabled) return@withContext CardsOutcome(errorKind = "no_key")
        if (text.isBlank()) return@withContext CardsOutcome(errorKind = "upstream")
        val payload = JSONObject().apply {
            put("mode", "flashcards")
            put("text", text.take(MAX_PAYLOAD))
            if (bookTitle.isNotBlank()) put("bookTitle", bookTitle)
            if (subject.isNotBlank()) put("subject", subject)
            if (grade.isNotBlank()) put("grade", grade)
            put("count", count)
        }
        var conn: HttpURLConnection? = null
        try {
            conn = URL(cfg.url + "/functions/v1/maktaba-ai").openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 90_000
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("apikey", cfg.anonKey)
            conn.setRequestProperty("Authorization", "Bearer ${cfg.anonKey}")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val raw = stream?.bufferedReader()?.readText() ?: ""
            if (code !in 200..299) {
                val err = try { JSONObject(raw).optString("error") } catch (_: Throwable) { "" }
                return@withContext CardsOutcome(errorKind = when {
                    err == "no_key" || code == 503 -> "no_key"
                    err == "quota" || code == 429 -> "quota"
                    err == "bad_request" || code == 400 -> "old_function"
                    else -> "upstream"
                })
            }
            val body = JSONObject(raw)
            if (!body.optBoolean("ok", false)) {
                return@withContext CardsOutcome(errorKind = "upstream")
            }
            val arr = body.optJSONArray("cards") ?: JSONArray()
            val seen = mutableSetOf<String>()
            val cards = mutableListOf<Pair<String, String>>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val front = o.optString("front").trim()
                val back = o.optString("back").trim()
                if (front.isBlank() || back.isBlank() || !seen.add(front)) continue
                cards.add(front to back)
            }
            if (cards.isEmpty()) CardsOutcome(errorKind = "upstream")
            else CardsOutcome(cards = cards.take(count))
        } catch (e: java.net.SocketTimeoutException) {
            CardsOutcome(errorKind = "timeout")
        } catch (_: Throwable) {
            CardsOutcome(errorKind = "offline")
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) { }
        }
    }

    data class PingOutcome(
        val ok: Boolean,
        val millis: Long,
        val errorKind: String? = null,
        val httpCode: Int = 0,
    )

    /** تشخيص صغير: طلب ask تافه لقياس الوصول والمهلة لخادم الذكاء. */
    suspend fun ping(context: Context): PingOutcome {
        val start = System.currentTimeMillis()
        val r = call(
            context, "ask",
            text = "[صفحة 1] الخلية هي وحدة بناء الكائن الحي.",
            question = "ما وحدة بناء الكائن الحي؟",
            count = 1,
        )
        return PingOutcome(
            ok = r.ok,
            millis = System.currentTimeMillis() - start,
            errorKind = r.errorKind,
            httpCode = r.httpCode,
        )
    }

    private fun parseResponse(body: JSONObject, subject: String, sourceFile: String): Result? {
        if (!body.optBoolean("ok", false)) return null
        val qs = body.optJSONArray("questions")
        if (qs != null) {
            val out = mutableListOf<Question>()
            for (i in 0 until qs.length()) {
                val o = qs.optJSONObject(i) ?: continue
                val text = o.optString("question").trim()
                val optsArr = o.optJSONArray("options") ?: JSONArray()
                val options = (0 until optsArr.length()).map { optsArr.optString(it).trim() }
                val correct = o.optInt("correctIndex", -1)
                if (text.isBlank() || options.size != 4 || options.any { it.isBlank() } ||
                    correct !in 0..3
                ) continue
                out.add(
                    Question(
                        id = "cloud-ai-${System.currentTimeMillis()}-$i",
                        text = text,
                        options = options,
                        answer = correct,
                        explanation = o.optString("explanation").trim(),
                        subject = subject.ifBlank { "عام" },
                        sourceFile = sourceFile,
                        sourcePage = 0,
                        kind = "mcq",
                        origin = "ai",
                        status = "pending",
                    )
                )
            }
            return if (out.isEmpty()) null else Result(questions = out)
        }
        val result = body.optString("result").trim()
        val mindmap = body.optJSONObject("mindmap")?.toString()
        return if (result.isBlank() && mindmap.isNullOrBlank()) null
        else Result(text = result.ifBlank { null }, mindmapJson = mindmap)
    }
}
