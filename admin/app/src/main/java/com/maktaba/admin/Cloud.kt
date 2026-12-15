package com.maktaba.admin

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/** إعدادات Supabase من assets/supabase.json — فارغة حتى يُفعَّل الربط. */
object SupaConfig {
    var url: String = ""
    var anonKey: String = ""
    val enabled: Boolean get() = url.isNotBlank() && anonKey.isNotBlank()

    fun load(context: Context) {
        try {
            val o = JSONObject(context.assets.open("supabase.json").bufferedReader().readText())
            url = o.optString("url").trim().trimEnd('/')
            anonKey = o.optString("anon_key").trim()
        } catch (_: Throwable) { url = ""; anonKey = "" }
    }
}

data class CloudSection(val id: String, val name: String, val stage: String, val sort: Int)
data class CloudBook(
    val id: String, val title: String, val stage: String, val grade: String,
    val category: String, val driveFileId: String, val sizeBytes: Long,
    val sectionId: String?, val published: Boolean,
    val subject: String = "", val materialType: String = "",
    val mimeType: String = "",
)

/** طلب استيراد محتوى من رابط تليجرام (قائمة انتظار). */
data class CloudContentImport(
    val id: String, val url: String, val stage: String, val grade: String,
    val subject: String, val category: String, val title: String,
    val status: String, val note: String,
)

/** مادة سحابية لصف: إضافة/إعادة تسمية/إخفاء عن الطلاب. */
data class CloudSubject(
    val id: String, val stage: String, val grade: String, val name: String,
    val renamedFrom: String, val visible: Boolean, val sort: Int,
)
data class CloudAnnouncement(
    val id: String, val title: String, val body: String,
    val active: Boolean, val createdAt: String,
    val targetStage: String = "", val targetGrade: String = "",
)
data class CloudQuestion(
    val id: String, val question: String, val options: List<String>,
    val correctIndex: Int, val explanation: String, val subject: String,
    val grade: String, val status: String,
    val createdAt: String = "", val submittedBy: String = "",
)

/** إشعار مجدول: يُحفظ بوقته، ويُرسل بزر «إرسال الآن» حتى تُفعَّل مهمة الخادم. */
data class ScheduledPush(
    val id: String, val title: String, val body: String,
    val sendAt: String, val status: String, val createdBy: String,
    val targetStage: String = "", val targetGrade: String = "",
)

/** أسبوع واحد في إحصائية النمو الأسبوعية. */
data class WeekGrowth(
    val weekStart: String, val newUsers: Long,
    val downloads: Long, val searches: Long,
)

/** سطر في سجل نشاط المالك والمشرفين. */
data class ActivityEntry(
    val actorName: String, val role: String, val action: String,
    val detail: String, val createdAt: String,
)

/** عدّاد تنزيل/بحث واحد في لوحة الأرقام الحية. */
data class TopEvent(val label: String, val subject: String, val count: Long)
data class TopEvents(
    val downloads: List<TopEvent>, val searches: List<TopEvent>,
    val totalDownloads: Long, val totalSearches: Long,
)

/** إحصائيات استخدام مجهولة الهوية من maktaba_admin_stats. */
data class UsageStats(
    val totalUsers: Long, val dailyUsers: Long,
    val weeklyUsers: Long, val newToday: Long,
)

/** تنزيلات إصدار واحد من GitHub Releases. */
data class ReleaseDownloads(val tag: String, val downloads: Long)

/** مفاتيح صلاحيات المشرفين (نفس مفاتيح قاعدة البيانات). */
object Perms {
    const val CONTENT = "content"
    const val QUIZZES = "quizzes"
    const val ANNOUNCEMENTS = "announcements"
    const val STATS = "stats"
    const val SUPERVISORS = "supervisors"
    val ALL = listOf(CONTENT, QUIZZES, ANNOUNCEMENTS, STATS, SUPERVISORS)
    val LABELS = mapOf(
        CONTENT to "إدارة المحتوى",
        QUIZZES to "الأسئلة والاختبارات",
        ANNOUNCEMENTS to "الإعلانات والإشعارات",
        STATS to "الإحصائيات",
        SUPERVISORS to "إدارة المشرفين",
    )
}

/**
 * هوية جلسة السحابة بعد تسجيل الدخول بالرمز: المالك (صلاحية كاملة)
 * أو مشرف بصلاحيات محددة — من RPC maktaba_whoami. legacy=true تعني
 * أن ترحيل الاختبارات والمشرفين لم يُطبَّق بعد ودخل المالك بالتحقق
 * القديم، فتُخفى شاشتا الاختبارات والمشرفين حتى يُطبَّق الترحيل.
 */
data class SessionInfo(
    val role: String, val name: String,
    val permissions: Set<String>, val legacy: Boolean = false,
) {
    val isOwner: Boolean get() = role == "owner"
    fun has(perm: String): Boolean = isOwner || perm in permissions
    companion object {
        fun owner(legacy: Boolean = false) =
            SessionInfo("owner", "المالك", Perms.ALL.toSet(), legacy)
    }
}

/** مجموعة اختبار سحابية (صف + مادة + عنوان). */
data class CloudQuiz(
    val id: String, val grade: String, val subject: String,
    val title: String, val visible: Boolean, val sort: Int,
)

/** سؤال داخل مجموعة اختبار. */
data class CloudQuizQuestion(
    val id: String, val quizId: String, val q: String,
    val options: List<String>, val correct: Int,
    val explanation: String, val sort: Int,
)

/** مشرف — بلا رمز إطلاقاً (الرمز يُجزّأ على الخادم ولا يعود). */
data class CloudSupervisor(
    val id: String, val name: String,
    val permissions: Set<String>, val active: Boolean,
)

/** طلب استيراد اختبار من رابط QuizBot (قائمة انتظار). */
data class CloudQuizImport(
    val id: String, val url: String, val grade: String,
    val subject: String, val title: String, val status: String,
)

class CloudException(message: String) : Exception(message)

/** عميل REST بسيط لـ Supabase (PostgREST) — بدون مكتبات إضافية. */
object Cloud {
    private suspend fun request(method: String, path: String, body: JSONObject? = null): String =
        withContext(Dispatchers.IO) {
            if (!SupaConfig.enabled) throw CloudException("الربط السحابي غير مفعّل بعد")
            val conn = URL("${SupaConfig.url}/rest/v1/$path").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 15000
                conn.readTimeout = 20000
                conn.setRequestProperty("apikey", SupaConfig.anonKey)
                conn.setRequestProperty("Authorization", "Bearer ${SupaConfig.anonKey}")
                conn.setRequestProperty("Content-Type", "application/json")
                if (body != null) {
                    conn.doOutput = true
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
                }
                val code = conn.responseCode
                val text = try {
                    (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader(Charsets.UTF_8)?.readText() ?: ""
                } catch (_: Throwable) { "" }
                if (code !in 200..299) throw CloudException(friendlyError(code, text))
                text
            } catch (e: CloudException) {
                throw e
            } catch (t: Throwable) {
                throw CloudException("تعذّر الاتصال بالسحابة — تأكد من الإنترنت وحاول مرة أخرى")
            } finally {
                conn.disconnect()
            }
        }

    private fun friendlyError(code: Int, body: String): String {
        val msg = try { JSONObject(body).optString("message") } catch (_: Throwable) { "" }
        return when {
            msg.contains("permission denied", true) ->
                "ليس لديك صلاحية لهذا القسم — اطلب من المالك منحك الصلاحية"
            msg.contains("supervisor inactive", true) ->
                "حساب المشرف موقوف — راجع المالك لتفعيله"
            msg.contains("supervisor code already in use", true) ->
                "هذا الرمز مستخدم لمشرف آخر — اختر رمزاً مختلفاً"
            msg.contains("must differ from owner", true) ->
                "رمز المشرف يجب أن يختلف عن رمز المالك"
            msg.contains("cannot remove own", true) ->
                "لا تستطيع سحب صلاحيتك أو إيقاف نفسك — المالك وحده يفعل ذلك"
            msg.contains("telegram link", true) ->
                "الصق رابط رسالة تليجرام صحيحاً يبدأ بـ https://t.me/"
            msg.contains("subject name", true) -> "اكتب اسم المادة"
            msg.contains("import url", true) -> "الصق رابطاً صحيحاً يبدأ بـ http"
            msg.contains("options must be", true) -> "الخيارات يجب أن تكون من 2 إلى 4"
            msg.contains("correct index", true) -> "الإجابة الصحيحة خارج الخيارات المدخلة"
            msg.contains("invalid admin code", true) ->
                "رمز الدخول غير صحيح — تأكد من رمز المالك أو المشرف"
            msg.contains("admin code not set", true) -> "لم يُعيَّن رمز المالك بعد — عيّنه أولاً"
            msg.contains("at least 8", true) -> "الرمز يجب أن يكون 8 أحرف على الأقل"
            code == 404 || msg.contains("Could not find", true) ||
                msg.contains("does not exist", true) || msg.contains("schema cache", true) ->
                "حدّث قاعدة البيانات أولاً — طبّق أحدث ملف ترحيل في Supabase ثم حاول مجدداً"
            msg.isNotBlank() -> "خطأ من السحابة ($code): $msg"
            else -> "خطأ من السحابة ($code) — حاول مرة أخرى"
        }
    }

    /** أسماء عربية للعمليات المسجلة في سجل النشاط (v1.8). */
    private val LOG_ACTIONS = mapOf(
        "maktaba_admin_upsert_section" to "حفظ قسم",
        "maktaba_admin_delete_section" to "حذف قسم",
        "maktaba_admin_upsert_book" to "حفظ كتاب/محتوى سحابي",
        "maktaba_admin_delete_book" to "حذف كتاب سحابي",
        "maktaba_admin_set_question_status" to "تغيير حالة سؤال مراجعة",
        "maktaba_admin_upsert_question" to "حفظ سؤال سحابي",
        "maktaba_admin_delete_question" to "حذف سؤال سحابي",
        "maktaba_admin_set_setting" to "تثبيت/إلغاء سؤال اليوم",
        "maktaba_admin_upsert_announcement" to "حفظ إشعار",
        "maktaba_admin_delete_announcement" to "حذف إشعار",
        "maktaba_admin_upsert_quiz" to "حفظ مجموعة اختبار",
        "maktaba_admin_delete_quiz" to "حذف مجموعة اختبار",
        "maktaba_admin_upsert_quiz_question" to "حفظ سؤال اختبار",
        "maktaba_admin_delete_quiz_question" to "حذف سؤال اختبار",
        "maktaba_admin_add_quiz_import" to "طلب استيراد اختبار",
        "maktaba_admin_delete_quiz_import" to "حذف طلب استيراد اختبار",
        "maktaba_admin_add_content_import" to "طلب استيراد محتوى من تليجرام",
        "maktaba_admin_delete_content_import" to "حذف طلب استيراد محتوى",
        "maktaba_admin_upsert_subject" to "حفظ مادة",
        "maktaba_admin_delete_subject" to "حذف مادة",
        "maktaba_admin_upsert_supervisor" to "حفظ مشرف",
        "maktaba_admin_set_supervisor_active" to "تفعيل/إيقاف مشرف",
        "maktaba_admin_delete_supervisor" to "حذف مشرف",
        "maktaba_admin_upsert_scheduled_push" to "جدولة إشعار",
        "maktaba_admin_set_scheduled_push_status" to "تغيير حالة إشعار مجدول",
        "maktaba_admin_delete_scheduled_push" to "حذف إشعار مجدول",
        "maktaba_admin_set_daily_schedule" to "جدولة سؤال يوم",
    )

    private suspend fun rpc(name: String, args: JSONObject): String {
        val result = request("POST", "rpc/$name", args)
        // سجل النشاط: بعد كل عملية تعديل ناجحة، بلا تعطيل العملية
        // نفسها إن لم يُطبَّق ترحيل v1.8 بعد. لا رموز في التفاصيل أبداً.
        val action = LOG_ACTIONS[name]
        val code = args.optString("p_code")
        if (action != null && code.isNotEmpty()) {
            val detail = listOf("p_title", "p_name", "p_question", "p_subject",
                "p_status", "p_day")
                .mapNotNull { args.optString(it).takeIf { v -> v.isNotBlank() && v != "null" } }
                .joinToString(" · ").take(300)
            try {
                request("POST", "rpc/maktaba_admin_log", JSONObject().apply {
                    put("p_code", code); put("p_action", action); put("p_detail", detail)
                })
            } catch (_: Throwable) { /* السجل اختياري قبل الترحيل */ }
        }
        return result
    }

    // ---------- الأقسام ----------
    suspend fun listSections(): List<CloudSection> {
        val arr = JSONArray(request("GET", "maktaba_sections?select=*&order=sort.asc,created_at.asc"))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            CloudSection(o.optString("id"), o.optString("name"), o.optString("stage"), o.optInt("sort"))
        }
    }

    suspend fun upsertSection(code: String, id: String?, name: String, stage: String, sort: Int) {
        rpc("maktaba_admin_upsert_section", JSONObject().apply {
            put("p_code", code); put("p_id", id ?: JSONObject.NULL)
            put("p_name", name); put("p_stage", stage); put("p_sort", sort)
        })
    }

    suspend fun deleteSection(code: String, id: String) {
        rpc("maktaba_admin_delete_section", JSONObject().apply {
            put("p_code", code); put("p_id", id)
        })
    }

    // ---------- الكتب ----------
    suspend fun listBooks(code: String): List<CloudBook> {
        val arr = JSONArray(rpc("maktaba_admin_list_books",
            JSONObject().apply { put("p_code", code) }))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            CloudBook(o.optString("id"), o.optString("title"), o.optString("stage"),
                o.optString("grade"), o.optString("category"), o.optString("drive_file_id"),
                o.optLong("size_bytes"), o.optString("section_id").takeIf { s -> s.isNotBlank() && s != "null" },
                o.optBoolean("published", true),
                o.optString("subject"), o.optString("material_type"),
                o.optString("mime_type"))
        }
    }

    suspend fun upsertBook(code: String, book: CloudBook) {
        fun args(withNew: Boolean) = JSONObject().apply {
            put("p_code", code)
            put("p_id", book.id.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("p_title", book.title); put("p_stage", book.stage); put("p_grade", book.grade)
            put("p_category", book.category); put("p_drive_file_id", book.driveFileId)
            put("p_size_bytes", book.sizeBytes)
            put("p_section_id", book.sectionId ?: JSONObject.NULL)
            put("p_published", book.published)
            if (withNew) {
                put("p_subject", book.subject)
                put("p_material_type", book.materialType)
                put("p_mime_type", book.mimeType)
            }
        }
        try {
            rpc("maktaba_admin_upsert_book", args(true))
        } catch (e: CloudException) {
            // قبل ترحيل 15 ديسمبر لا يعرف الخادم الوسائط الجديدة:
            // أعد المحاولة بالتوقيع القديم حتى لا يتعطل إضافة الكتب.
            if (e.message?.contains("حدّث قاعدة البيانات") == true)
                rpc("maktaba_admin_upsert_book", args(false))
            else throw e
        }
    }

    suspend fun deleteBook(code: String, id: String) {
        rpc("maktaba_admin_delete_book", JSONObject().apply {
            put("p_code", code); put("p_id", id)
        })
    }

    // ---------- الأسئلة ----------
    suspend fun listQuestions(code: String): List<CloudQuestion> {
        val arr = JSONArray(rpc("maktaba_admin_list_questions",
            JSONObject().apply { put("p_code", code) }))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val opts = o.optJSONArray("options")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optString(i).takeIf { s -> s.isNotBlank() } }
            } ?: emptyList()
            CloudQuestion(o.optString("id"), o.optString("question"), opts,
                o.optInt("correct_index", -1), o.optString("explanation"),
                o.optString("subject"), o.optString("grade"), o.optString("status", "pending"),
                o.optString("created_at"), o.optString("submitted_by"))
        }
    }

    suspend fun setQuestionStatus(code: String, id: String, status: String) {
        rpc("maktaba_admin_set_question_status", JSONObject().apply {
            put("p_code", code); put("p_id", id); put("p_status", status)
        })
    }

    suspend fun upsertQuestion(code: String, q: CloudQuestion) {
        rpc("maktaba_admin_upsert_question", JSONObject().apply {
            put("p_code", code)
            put("p_id", q.id.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("p_question", q.question); put("p_options", JSONArray(q.options))
            put("p_correct_index", q.correctIndex); put("p_explanation", q.explanation)
            put("p_subject", q.subject); put("p_grade", q.grade); put("p_status", q.status)
        })
    }

    suspend fun deleteQuestion(code: String, id: String) {
        rpc("maktaba_admin_delete_question", JSONObject().apply {
            put("p_code", code); put("p_id", id)
        })
    }

    // ---------- الإعلانات ----------
    /** كل الإعلانات بما فيها غير الفعّالة (RPC أدمن). */
    suspend fun listAnnouncements(code: String): List<CloudAnnouncement> {
        val arr = JSONArray(rpc("maktaba_admin_list_announcements",
            JSONObject().apply { put("p_code", code) }))
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            CloudAnnouncement(o.optString("id"), o.optString("title"), o.optString("body"),
                o.optBoolean("active", true), o.optString("created_at"),
                o.optString("target_stage"), o.optString("target_grade"))
        }
    }

    suspend fun upsertAnnouncement(code: String, a: CloudAnnouncement) {
        fun args(withTarget: Boolean) = JSONObject().apply {
            put("p_code", code)
            put("p_id", a.id.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("p_title", a.title); put("p_body", a.body); put("p_active", a.active)
            if (withTarget) {
                put("p_target_stage", a.targetStage)
                put("p_target_grade", a.targetGrade)
            }
        }
        try {
            rpc("maktaba_admin_upsert_announcement", args(true))
        } catch (e: CloudException) {
            // قبل ترحيل v1.9 لا يعرف الخادم وسيطي الاستهداف: أعد
            // بالتوقيع القديم — لكن الاستهداف لن يُحفظ، فنرفع إن كان
            // الإعلان موجهاً حتى لا يصل كل الطلاب بالغلط.
            if (e.message?.contains("حدّث قاعدة البيانات") == true) {
                if (a.targetStage.isNotBlank() || a.targetGrade.isNotBlank())
                    throw CloudException(
                        "الإشعار الموجه يحتاج تطبيق ترحيل v1.9 في Supabase " +
                            "(migration-2026-12-15-admin-v19.sql) أولاً")
                rpc("maktaba_admin_upsert_announcement", args(false))
            } else throw e
        }
    }

    suspend fun deleteAnnouncement(code: String, id: String) {
        rpc("maktaba_admin_delete_announcement", JSONObject().apply {
            put("p_code", code); put("p_id", id)
        })
    }

    /** نتيجة دفع الإشعار الفوري عبر دالة maktaba-push. */
    enum class PushResult { SENT, NOT_ACTIVATED, FAILED }

    /**
     * إشعار فوري FCM لكل الطلاب عبر Edge Function maktaba-push (تتحقق
     * من رمز الأدمن على الخادم ثم ترسل لموضوع announcements). لا يرمي
     * أبداً: فشل الدفع لا يلغي الإعلان المحفوظ — يصل الطلاب عند فتح
     * التطبيق كالمعتاد. NOT_ACTIVATED = سرّ FCM لم يُلصق بعد (no_key)
     * أو الدالة غير منشورة بعد.
     */
    suspend fun sendPush(
        code: String, title: String, body: String, topic: String = "announcements",
    ): PushResult =
        withContext(Dispatchers.IO) {
            try {
                if (!SupaConfig.enabled) return@withContext PushResult.FAILED
                val conn = URL("${SupaConfig.url}/functions/v1/maktaba-push")
                    .openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "POST"
                    conn.connectTimeout = 15000
                    conn.readTimeout = 30000
                    conn.setRequestProperty("apikey", SupaConfig.anonKey)
                    conn.setRequestProperty("Authorization", "Bearer ${SupaConfig.anonKey}")
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.doOutput = true
                    val payload = JSONObject().apply {
                        put("adminCode", code); put("title", title)
                        put("body", body); put("type", "announcement")
                        // موضوع FCM: announcements للكل، أو stage_*/grade_*
                        // للإشعار الموجه (الدالة تقبله بقائمة بيضاء).
                        put("topic", topic)
                    }
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8)
                        .use { it.write(payload.toString()) }
                    val httpCode = conn.responseCode
                    val text = try {
                        (if (httpCode in 200..299) conn.inputStream else conn.errorStream)
                            ?.bufferedReader(Charsets.UTF_8)?.readText() ?: ""
                    } catch (_: Throwable) { "" }
                    val error = try { JSONObject(text).optString("error") }
                        catch (_: Throwable) { "" }
                    when {
                        httpCode in 200..299 -> PushResult.SENT
                        error == "no_key" || httpCode == 404 -> PushResult.NOT_ACTIVATED
                        else -> PushResult.FAILED
                    }
                } finally {
                    conn.disconnect()
                }
            } catch (_: Throwable) {
                PushResult.FAILED
            }
        }

    // ---------- تثبيت سؤال اليوم ----------
    /** المعرّف المثبّت حالياً أو null (قراءة عامة من maktaba_settings). */
    suspend fun dailyPin(): String? {
        val arr = JSONArray(request("GET",
            "maktaba_settings?select=value&key=eq.daily_question_id"))
        if (arr.length() == 0) return null
        return arr.getJSONObject(0).optString("value").trim()
            .takeIf { it.isNotBlank() && it != "null" }
    }

    /** تثبيت سؤال معتمد كسؤال اليوم، أو إلغاء التثبيت بـ null. */
    suspend fun setDailyPin(code: String, questionId: String?) {
        rpc("maktaba_admin_set_setting", JSONObject().apply {
            put("p_code", code); put("p_key", "daily_question_id")
            put("p_value", questionId ?: JSONObject.NULL)
        })
    }

    suspend fun setAdminCode(oldCode: String?, newCode: String) {
        rpc("maktaba_admin_set_code", JSONObject().apply {
            put("p_old_code", oldCode ?: JSONObject.NULL)
            put("p_new_code", newCode)
        })
    }

    // ---------- الجلسة: مالك أم مشرف؟ ----------
    /**
     * ترجمة خطأ «الترحيل غير مطبق» لرسالة خاصة بالاختبارات والمشرفين،
     * حتى تظهر الشاشات الجديدة إرشاداً واضحاً بدل خطأ عام.
     */
    private suspend fun <T> newFeature(block: suspend () -> T): T =
        try { block() } catch (e: CloudException) {
            if (e.message?.contains("حدّث قاعدة البيانات") == true) throw CloudException(
                "فعّل الاختبارات والمشرفين بتطبيق ملف الترحيل في Supabase " +
                    "(migration-2026-12-14-quizzes-supervisors.sql) ثم حاول مجدداً")
            throw e
        }

    /**
     * تسجيل الدخول: يقبل رمز المالك أو رمز مشرف نشط، ويعيد الدور
     * والصلاحيات. قبل تطبيق ترحيل 14 ديسمبر ترمي برسالة التفعيل
     * أعلاه — وشاشة الدخول عندها ترجع للتحقق القديم للمالك فقط.
     */
    suspend fun whoami(code: String): SessionInfo = newFeature {
        val text = rpc("maktaba_whoami", JSONObject().apply { put("p_code", code) })
        val o = try { JSONObject(text) }
            catch (_: Throwable) { JSONArray(text).optJSONObject(0) ?: JSONObject() }
        val permsObj = o.optJSONObject("permissions") ?: JSONObject()
        val perms = Perms.ALL.filter { permsObj.optBoolean(it) }.toSet()
        SessionInfo(
            role = o.optString("role", "supervisor"),
            name = o.optString("name").ifBlank { "مشرف" },
            permissions = perms,
        )
    }

    // ---------- الاختبارات: مجموعات وأسئلة ----------
    suspend fun listQuizzes(code: String): List<CloudQuiz> = newFeature {
        val arr = JSONArray(rpc("maktaba_admin_list_quizzes",
            JSONObject().apply { put("p_code", code) }))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            CloudQuiz(o.optString("id"), o.optString("grade"), o.optString("subject"),
                o.optString("title"), o.optBoolean("visible", true), o.optInt("sort"))
        }
    }

    suspend fun upsertQuiz(code: String, quiz: CloudQuiz) = newFeature {
        rpc("maktaba_admin_upsert_quiz", JSONObject().apply {
            put("p_code", code)
            put("p_id", quiz.id.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("p_grade", quiz.grade); put("p_subject", quiz.subject)
            put("p_title", quiz.title); put("p_visible", quiz.visible)
            put("p_sort", quiz.sort)
        })
        Unit
    }

    suspend fun deleteQuiz(code: String, id: String) = newFeature {
        rpc("maktaba_admin_delete_quiz", JSONObject().apply {
            put("p_code", code); put("p_id", id)
        })
        Unit
    }

    /** كل أسئلة كل المجموعات مرة واحدة (للعرض المجمّع والأعداد). */
    suspend fun listQuizQuestions(code: String): List<CloudQuizQuestion> = newFeature {
        val arr = JSONArray(rpc("maktaba_admin_list_quiz_questions", JSONObject().apply {
            put("p_code", code); put("p_quiz_id", JSONObject.NULL)
        }))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val opts = o.optJSONArray("options")?.let { a ->
                (0 until a.length()).map { i -> a.optString(i) }
            } ?: emptyList()
            CloudQuizQuestion(o.optString("id"), o.optString("quiz_id"),
                o.optString("q"), opts, o.optInt("correct"),
                o.optString("explanation"), o.optInt("sort"))
        }
    }

    suspend fun upsertQuizQuestion(code: String, q: CloudQuizQuestion) = newFeature {
        rpc("maktaba_admin_upsert_quiz_question", JSONObject().apply {
            put("p_code", code)
            put("p_id", q.id.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("p_quiz_id", q.quizId); put("p_q", q.q)
            put("p_options", JSONArray(q.options)); put("p_correct", q.correct)
            put("p_explanation", q.explanation); put("p_sort", q.sort)
        })
        Unit
    }

    suspend fun deleteQuizQuestion(code: String, id: String) = newFeature {
        rpc("maktaba_admin_delete_quiz_question", JSONObject().apply {
            put("p_code", code); put("p_id", id)
        })
        Unit
    }

    // ---------- استيراد من رابط QuizBot (قائمة انتظار) ----------
    suspend fun listQuizImports(code: String): List<CloudQuizImport> = newFeature {
        val arr = JSONArray(rpc("maktaba_admin_list_quiz_imports",
            JSONObject().apply { put("p_code", code) }))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            CloudQuizImport(o.optString("id"), o.optString("url"),
                o.optString("grade"), o.optString("subject"),
                o.optString("title"), o.optString("status", "pending"))
        }
    }

    suspend fun addQuizImport(
        code: String, url: String, grade: String, subject: String, title: String,
    ) = newFeature {
        rpc("maktaba_admin_add_quiz_import", JSONObject().apply {
            put("p_code", code); put("p_url", url); put("p_grade", grade)
            put("p_subject", subject); put("p_title", title)
        })
        Unit
    }

    suspend fun deleteQuizImport(code: String, id: String) = newFeature {
        rpc("maktaba_admin_delete_quiz_import", JSONObject().apply {
            put("p_code", code); put("p_id", id)
        })
        Unit
    }

    // ---------- استيراد محتوى من تليجرام + المواد (ترحيل 15 ديسمبر) ----------
    private suspend fun <T> contentFeature(block: suspend () -> T): T =
        try { block() } catch (e: CloudException) {
            if (e.message?.contains("حدّث قاعدة البيانات") == true) throw CloudException(
                "فعّل إضافة المحتوى من تليجرام والمواد بتطبيق ملف الترحيل في Supabase " +
                    "(migration-2026-12-15-content-imports-subjects.sql) ثم حاول مجدداً")
            throw e
        }

    suspend fun listContentImports(code: String): List<CloudContentImport> =
        contentFeature {
            val arr = JSONArray(rpc("maktaba_admin_list_content_imports",
                JSONObject().apply { put("p_code", code) }))
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                CloudContentImport(o.optString("id"), o.optString("url"),
                    o.optString("stage"), o.optString("grade"),
                    o.optString("subject"), o.optString("category"),
                    o.optString("title"), o.optString("status", "pending"),
                    o.optString("note"))
            }
        }

    suspend fun addContentImport(
        code: String, url: String, stage: String, grade: String,
        subject: String, category: String, title: String,
    ) = contentFeature {
        rpc("maktaba_admin_add_content_import", JSONObject().apply {
            put("p_code", code); put("p_url", url); put("p_stage", stage)
            put("p_grade", grade); put("p_subject", subject)
            put("p_category", category); put("p_title", title)
        })
        Unit
    }

    suspend fun deleteContentImport(code: String, id: String) = contentFeature {
        rpc("maktaba_admin_delete_content_import", JSONObject().apply {
            put("p_code", code); put("p_id", id)
        })
        Unit
    }

    suspend fun listSubjects(code: String): List<CloudSubject> = contentFeature {
        val arr = JSONArray(rpc("maktaba_admin_list_subjects",
            JSONObject().apply { put("p_code", code) }))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            CloudSubject(o.optString("id"), o.optString("stage"),
                o.optString("grade"), o.optString("name"),
                o.optString("renamed_from"), o.optBoolean("visible", true),
                o.optInt("sort"))
        }
    }

    suspend fun upsertSubject(code: String, subject: CloudSubject) =
        contentFeature {
            rpc("maktaba_admin_upsert_subject", JSONObject().apply {
                put("p_code", code)
                put("p_id", subject.id.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
                put("p_stage", subject.stage); put("p_grade", subject.grade)
                put("p_name", subject.name)
                put("p_renamed_from", subject.renamedFrom)
                put("p_visible", subject.visible); put("p_sort", subject.sort)
            })
            Unit
        }

    suspend fun deleteSubject(code: String, id: String) = contentFeature {
        rpc("maktaba_admin_delete_subject", JSONObject().apply {
            put("p_code", code); put("p_id", id)
        })
        Unit
    }

    // ---------- المشرفون ----------
    suspend fun listSupervisors(code: String): List<CloudSupervisor> = newFeature {
        val arr = JSONArray(rpc("maktaba_admin_list_supervisors",
            JSONObject().apply { put("p_code", code) }))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val permsObj = o.optJSONObject("permissions") ?: JSONObject()
            CloudSupervisor(o.optString("id"), o.optString("name"),
                Perms.ALL.filter { p -> permsObj.optBoolean(p) }.toSet(),
                o.optBoolean("active", true))
        }
    }

    /**
     * إضافة/تعديل مشرف. newCode يُرسل للخادم فقط ليُجزّأ bcrypt هناك —
     * لا يُحفظ في التطبيق ولا يُسجَّل. فارغ عند التعديل = إبقاء الرمز.
     */
    suspend fun upsertSupervisor(
        code: String, id: String?, name: String, newCode: String?,
        permissions: Set<String>, active: Boolean,
    ) = newFeature {
        rpc("maktaba_admin_upsert_supervisor", JSONObject().apply {
            put("p_code", code)
            put("p_id", id?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("p_name", name)
            put("p_new_code", newCode?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            put("p_permissions", JSONObject().apply {
                Perms.ALL.forEach { p -> put(p, p in permissions) }
            })
            put("p_active", active)
        })
        Unit
    }

    suspend fun setSupervisorActive(code: String, id: String, active: Boolean) =
        newFeature {
            rpc("maktaba_admin_set_supervisor_active", JSONObject().apply {
                put("p_code", code); put("p_id", id); put("p_active", active)
            })
            Unit
        }

    suspend fun deleteSupervisor(code: String, id: String) = newFeature {
        rpc("maktaba_admin_delete_supervisor", JSONObject().apply {
            put("p_code", code); put("p_id", id)
        })
        Unit
    }

    // ---------- إحصائيات الاستخدام ----------
    /**
     * إجمالي المستخدمين والنشطون اليوم/الأسبوع والجدد اليوم، من نبضات
     * مجهولة الهوية يرسلها تطبيق الطالب عند الفتح. قبل تطبيق ترحيل
     * الإحصائيات يعيد الخادم 404 — تُترجم لرسالة تفعيل واضحة.
     */
    suspend fun usageStats(code: String): UsageStats {
        val text = try {
            rpc("maktaba_admin_stats", JSONObject().apply { put("p_code", code) })
        } catch (e: CloudException) {
            if (e.message?.contains("حدّث قاعدة البيانات") == true) throw CloudException(
                "فعّل الإحصائيات بتطبيق ملف الترحيل في Supabase " +
                    "(migration-2026-12-13-stats.sql) ثم حاول مجدداً")
            throw e
        }
        // RPC يعيد jsonb: كائن مباشر (أو مصفوفة فيها كائن احتياطاً).
        val o = try { JSONObject(text) }
            catch (_: Throwable) { JSONArray(text).optJSONObject(0) ?: JSONObject() }
        return UsageStats(
            totalUsers = o.optLong("total_users"),
            dailyUsers = o.optLong("daily_users"),
            weeklyUsers = o.optLong("weekly_users"),
            newToday = o.optLong("new_today"),
        )
    }

    // ---------- مزايا v1.8 (ترحيل admin-plus) ----------
    private suspend fun <T> plusFeature(block: suspend () -> T): T =
        try { block() } catch (e: CloudException) {
            if (e.message?.contains("حدّث قاعدة البيانات") == true) throw CloudException(
                "فعّل مزايا الأدمن الجديدة بتطبيق ملف الترحيل في Supabase " +
                    "(migration-2026-12-15-admin-plus.sql) ثم حاول مجدداً")
            throw e
        }

    suspend fun topEvents(code: String): TopEvents = plusFeature {
        val text = rpc("maktaba_admin_top_events",
            JSONObject().apply { put("p_code", code) })
        val o = try { JSONObject(text) }
            catch (_: Throwable) { JSONArray(text).optJSONObject(0) ?: JSONObject() }
        fun parse(key: String): List<TopEvent> {
            val arr = o.optJSONArray(key) ?: JSONArray()
            return (0 until arr.length()).map {
                val e = arr.getJSONObject(it)
                TopEvent(e.optString("label").ifBlank { e.optString("key") },
                    e.optString("subject"), e.optLong("count"))
            }
        }
        TopEvents(parse("downloads"), parse("searches"),
            o.optLong("total_downloads"), o.optLong("total_searches"))
    }

    suspend fun listScheduledPushes(code: String): List<ScheduledPush> =
        plusFeature {
            val arr = JSONArray(rpc("maktaba_admin_list_scheduled_pushes",
                JSONObject().apply { put("p_code", code) }))
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                ScheduledPush(o.optString("id"), o.optString("title"),
                    o.optString("body"), o.optString("send_at"),
                    o.optString("status", "pending"), o.optString("created_by"),
                    o.optString("target_stage"), o.optString("target_grade"))
            }
        }

    suspend fun upsertScheduledPush(
        code: String, id: String?, title: String, body: String, sendAtIso: String,
        targetStage: String = "", targetGrade: String = "",
    ) = plusFeature {
        fun args(withTarget: Boolean) = JSONObject().apply {
            put("p_code", code)
            put("p_id", id?.takeIf { it.isNotBlank() } ?: JSONObject.NULL)
            put("p_title", title); put("p_body", body); put("p_send_at", sendAtIso)
            if (withTarget) {
                put("p_target_stage", targetStage)
                put("p_target_grade", targetGrade)
            }
        }
        try {
            rpc("maktaba_admin_upsert_scheduled_push", args(true))
        } catch (e: CloudException) {
            if (e.message?.contains("فعّل مزايا الأدمن") == true ||
                e.message?.contains("حدّث قاعدة البيانات") == true) {
                if (targetStage.isNotBlank() || targetGrade.isNotBlank())
                    throw CloudException(
                        "الإشعار الموجه يحتاج تطبيق ترحيل v1.9 في Supabase " +
                            "(migration-2026-12-15-admin-v19.sql) أولاً")
                rpc("maktaba_admin_upsert_scheduled_push", args(false))
            } else throw e
        }
        Unit
    }

    // ---------- مزايا v1.9 (ترحيل admin-v19) ----------
    private suspend fun <T> v19Feature(block: suspend () -> T): T =
        try { block() } catch (e: CloudException) {
            if (e.message?.contains("حدّث قاعدة البيانات") == true) throw CloudException(
                "فعّل مزايا v1.9 بتطبيق ملف الترحيل في Supabase " +
                    "(migration-2026-12-15-admin-v19.sql) ثم حاول مجدداً")
            throw e
        }

    /** نمو آخر 8 أسابيع: مستخدمون جدد وتنزيلات وبحث كل أسبوع. */
    suspend fun weeklyGrowth(code: String): List<WeekGrowth> = v19Feature {
        val text = rpc("maktaba_admin_weekly_growth",
            JSONObject().apply { put("p_code", code) })
        val o = try { JSONObject(text) }
            catch (_: Throwable) { JSONArray(text).optJSONObject(0) ?: JSONObject() }
        val arr = o.optJSONArray("weeks") ?: JSONArray()
        (0 until arr.length()).map {
            val w = arr.getJSONObject(it)
            WeekGrowth(w.optString("week_start"), w.optLong("new_users"),
                w.optLong("downloads"), w.optLong("searches"))
        }
    }

    suspend fun setScheduledPushStatus(code: String, id: String, status: String) =
        plusFeature {
            rpc("maktaba_admin_set_scheduled_push_status", JSONObject().apply {
                put("p_code", code); put("p_id", id); put("p_status", status)
            })
            Unit
        }

    suspend fun deleteScheduledPush(code: String, id: String) = plusFeature {
        rpc("maktaba_admin_delete_scheduled_push", JSONObject().apply {
            put("p_code", code); put("p_id", id)
        })
        Unit
    }

    /** تقويم سؤال اليوم: يوم (yyyy-MM-dd) ← معرّف السؤال. */
    suspend fun listDailySchedule(code: String): Map<String, String> =
        plusFeature {
            val arr = JSONArray(rpc("maktaba_admin_list_daily_schedule",
                JSONObject().apply { put("p_code", code) }))
            (0 until arr.length()).associate {
                val o = arr.getJSONObject(it)
                o.optString("day") to o.optString("question_id")
            }
        }

    suspend fun setDailySchedule(code: String, day: String, questionId: String?) =
        plusFeature {
            rpc("maktaba_admin_set_daily_schedule", JSONObject().apply {
                put("p_code", code); put("p_day", day)
                put("p_question_id", questionId ?: JSONObject.NULL)
            })
            Unit
        }

    suspend fun listActivity(code: String): List<ActivityEntry> = plusFeature {
        val arr = JSONArray(rpc("maktaba_admin_list_activity",
            JSONObject().apply { put("p_code", code) }))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            ActivityEntry(o.optString("actor_name"), o.optString("role"),
                o.optString("action"), o.optString("detail"),
                o.optString("created_at"))
        }
    }

    /**
     * عدد تنزيلات التطبيق من GitHub Releases (API عام بلا حساب):
     * مجموع download_count لكل ملفات كل الإصدارات، مع تفصيل لكل إصدار.
     */
    suspend fun githubDownloads(): List<ReleaseDownloads> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = URL("https://api.github.com/repos/Ahmed67669596/maktaba-alruwad/releases?per_page=100")
                .openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "Maktaba-Admin")
            val code = conn.responseCode
            val text = try {
                (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.readText() ?: ""
            } catch (_: Throwable) { "" }
            if (code !in 200..299) throw CloudException(
                "تعذّر جلب عدد التنزيلات من GitHub ($code) — حاول مرة أخرى")
            val arr = JSONArray(text)
            (0 until arr.length()).map { i ->
                val rel = arr.getJSONObject(i)
                val assets = rel.optJSONArray("assets") ?: JSONArray()
                var sum = 0L
                for (j in 0 until assets.length()) {
                    sum += assets.optJSONObject(j)?.optLong("download_count") ?: 0L
                }
                ReleaseDownloads(rel.optString("tag_name", "?"), sum)
            }
        } catch (e: CloudException) {
            throw e
        } catch (t: Throwable) {
            throw CloudException("تعذّر جلب عدد التنزيلات — تأكد من الإنترنت وحاول مرة أخرى")
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) { }
        }
    }
}

/** استخراج معرّف ملف Drive من رابط كامل أو قبول المعرّف كما هو. */
fun extractDriveId(input: String): String {
    val s = input.trim()
    val patterns = listOf(
        Regex("""/file/d/([A-Za-z0-9_-]{10,})"""),
        Regex("""[?&]id=([A-Za-z0-9_-]{10,})"""),
        Regex("""/d/([A-Za-z0-9_-]{10,})"""),
    )
    for (p in patterns) p.find(s)?.let { return it.groupValues[1] }
    return s
}
