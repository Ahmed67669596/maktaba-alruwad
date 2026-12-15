package com.maktaba.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** مجموعة اختبار مدمجة في التطبيق (assets/quizzes.json) — تعمل أوفلاين. */
data class BundledQuiz(
    val subject: String,
    val title: String,
    val grade: String, // فارغ = الصف الثالث ثانوي (المجموعات المستوردة)
    val questions: List<Question>,
    val fromCloud: Boolean = false, // مجموعة سحابية من الأدمن (تعلو على المدمجة)
) {
    /** الصف الفعلي: بلا حقل grade تخص الثالث ثانوي. */
    val effectiveGrade: String get() = grade.ifBlank { Quizzes.THIRD_SECONDARY }
    /** مفتاح الدمج مع السحابة: صف + مادة + عنوان. */
    val mergeKey: String get() = quizMergeKey(effectiveGrade, subject, title)
}

/** مفتاح مطابقة مجموعة مدمجة بسحابية (مسافات زائدة لا تكسر المطابقة). */
fun quizMergeKey(grade: String, subject: String, title: String): String =
    listOf(grade, subject, title)
        .joinToString("|") { it.trim().replace(Regex("\\s+"), " ") }

/**
 * قراءة اختبارات assets/quizzes.json بشكل دفاعي: الحقول الناقصة أو
 * البديلة لا تُسقط التطبيق أبداً، والأسئلة غير الصالحة تُتخطى.
 * الشكل المتوقع:
 * {"quizzes":[{"subject":"اللغة العربية","title":"...","questions":[
 *   {"q":"...","options":["...","..."],"correct":0,"explanation":"..."}]}]}
 * ويُقبل أيضاً "question"/"text" بدل "q"، و"answer" (رقم أو نص الخيار
 * الصحيح) بدل "correct"، و"grade" اختيارياً لتحديد صف المجموعة.
 */
object Quizzes {
    const val THIRD_SECONDARY = "الصف الثالث ثانوي"

    private var cache: List<BundledQuiz>? = null

    fun load(context: Context): List<BundledQuiz> {
        cache?.let { return it }
        val parsed = try {
            val text = context.assets.open("quizzes.json").bufferedReader().readText()
            parse(text)
        } catch (_: Throwable) {
            emptyList()
        }
        cache = parsed
        return parsed
    }

    /**
     * مجموعات صف معيّن مدمجةً مع السحابة: مجموعة سحابية بنفس
     * الصف+المادة+العنوان تحل محل المدمجة، والسحابية الجديدة تُضاف،
     * والسحابية المخفية (visible=false) تُخفي المدمجة المطابقة.
     * قبل ترحيل جداول الاختبارات/أوفلاين: المدمجة + آخر كاش سحابي بصمت.
     */
    fun forGrade(context: Context, grade: String): List<BundledQuiz> {
        val overrideKeys = try { CloudSync.cloudQuizOverrideKeys } catch (_: Throwable) { emptySet() }
        val bundled = load(context).filter {
            it.effectiveGrade == grade && it.mergeKey !in overrideKeys
        }
        val cloud = try {
            CloudSync.cloudQuizzes.filter { it.effectiveGrade == grade }
        } catch (_: Throwable) { emptyList() }
        return bundled + cloud
    }

    private fun parse(text: String): List<BundledQuiz> {
        val trimmed = text.trim()
        val arr: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            else -> JSONObject(trimmed).optJSONArray("quizzes") ?: JSONArray()
        }
        val out = mutableListOf<BundledQuiz>()
        for (i in 0 until arr.length()) {
            try {
                val o = arr.optJSONObject(i) ?: continue
                val subject = o.optString("subject").trim().ifBlank { "عام" }
                val title = o.optString("title").trim().ifBlank { subject }
                val grade = o.optString("grade").trim()
                val qsJson = o.optJSONArray("questions") ?: JSONArray()
                val questions = mutableListOf<Question>()
                for (j in 0 until qsJson.length()) {
                    parseQuestion(qsJson.optJSONObject(j), subject, "bundled-$i-$j")
                        ?.let { questions.add(it) }
                }
                if (questions.isNotEmpty()) {
                    out.add(BundledQuiz(subject, title, grade, questions))
                }
            } catch (_: Throwable) {
                // مجموعة تالفة واحدة لا تُسقط بقية المجموعات.
            }
        }
        return out
    }

    private fun parseQuestion(o: JSONObject?, subject: String, id: String): Question? {
        if (o == null) return null
        val text = o.optString("q").ifBlank { o.optString("question") }
            .ifBlank { o.optString("text") }.trim()
        if (text.isBlank()) return null
        val optsJson = o.optJSONArray("options") ?: o.optJSONArray("choices") ?: return null
        val options = mutableListOf<String>()
        for (k in 0 until optsJson.length()) {
            val raw = optsJson.opt(k)
            val opt = when (raw) {
                is JSONObject -> raw.optString("text").ifBlank { raw.optString("label") }
                else -> raw?.toString() ?: ""
            }.trim()
            if (opt.isNotBlank()) options.add(opt)
        }
        if (options.size < 2) return null
        // الإجابة الصحيحة: "correct" أو "answer"، رقماً أو نص الخيار نفسه.
        var correct = -1
        for (key in listOf("correct", "answer", "correctIndex")) {
            if (!o.has(key) || o.isNull(key)) continue
            val v = o.opt(key)
            correct = when (v) {
                is Number -> v.toInt()
                is String -> v.trim().toIntOrNull()
                    ?: options.indexOfFirst { it == v.trim() }
                else -> -1
            }
            if (correct in options.indices) break
            correct = -1
        }
        if (correct !in options.indices) return null
        return Question(
            id = id,
            text = text,
            options = options,
            answer = correct,
            explanation = o.optString("explanation").ifBlank { o.optString("explain") }.trim(),
            subject = subject,
            origin = "bundled",
            status = "approved",
        )
    }
}
