package com.maktaba.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * مزامنة سحابية اختيارية (Supabase) — إضافات الأدمن (أقسام/كتب/أسئلة
 * معتمدة) تصل للطلاب دون تحديث التطبيق.
 *
 * العقد: assets/supabase.json فيه {"url": "...", "anon_key": "..."}.
 * إن كان فارغاً فالمزامنة معطّلة بصمت ويعمل التطبيق أوفلاين بالفهرس
 * المدمج تماماً كما اليوم. عند وجود الإعداد والاتصال:
 *  - تُجلب الأقسام والكتب المنشورة والأسئلة المعتمدة عبر REST بمفتاح anon.
 *  - تُدمج مع الفهرس المدمج (إزالة تكرار بـ drive_file_id) وتُحفظ آخر
 *    استجابة ناجحة لتظل الإضافات متاحة أوفلاين.
 *  - أسئلة الطلاب تُرسل RPC فتصل pending لمراجعة الأدمن؛ عند انقطاع
 *    الاتصال تُحفظ في صندوق صادر محلي وتُرسل عند أول مزامنة ناجحة.
 * لا حسابات طلاب ولا تسجيل دخول. لا يُحجب بدء التشغيل على الشبكة أبداً.
 */
object CloudSync {
    data class Config(val url: String, val anonKey: String) {
        val enabled: Boolean get() = url.isNotBlank() && anonKey.isNotBlank()
    }

    enum class SubmitResult { SENT, QUEUED, LOCAL_ONLY }

    /**
     * إعلان أدمن فعّال (يصل مع المزامنة ويُحفظ أوفلاين).
     * targetStage/targetGrade من أعمدة admin-v19 الاختيارية:
     * قبل الترحيل لا وجود لها فتكون فارغة = الإعلان لكل الطلاب.
     */
    data class Announcement(
        val id: String, val title: String, val body: String, val createdAt: String,
        val targetStage: String = "", val targetGrade: String = "",
    )

    @Volatile var config: Config? = null
        private set
    @Volatile var questions: List<Question> = emptyList()
        private set
    /** أحدث الإعلانات الفعّالة أولاً (فارغة قبل ترحيل الإعلانات). */
    @Volatile var announcements: List<Announcement> = emptyList()
        private set
    /**
     * سؤال اليوم المحسوم: صف تقويم اليوم (maktaba_daily_schedule بتاريخ
     * Africa/Khartoum) أولاً، وإلا تثبيت الأدمن daily_question_id،
     * وإلا null للتناوب اليومي. قبل ترحيل التقويم/أوفلاين بلا كاش
     * يبقى سلوك التثبيت/التناوب كما كان تماماً.
     */
    @Volatile var dailyQuestionId: String? = null
        private set
    @Volatile private var pinnedDailyQuestionId: String? = null
    @Volatile private var scheduledDailyQuestionId: String? = null
    @Volatile var lastSyncAt: Long = 0L
        private set
    /** مجموعات اختبار سحابية ظاهرة من الأدمن (تعلو على المدمجة). */
    @Volatile var cloudQuizzes: List<BundledQuiz> = emptyList()
        private set
    /**
     * مفاتيح (صف|مادة|عنوان) كل المجموعات السحابية المعروفة — الظاهرة
     * والمخفية — لإخفاء/استبدال المدمجة المطابقة في Quizzes.forGrade.
     */
    @Volatile var cloudQuizOverrideKeys: Set<String> = emptySet()
        private set

    fun loadConfig(context: Context): Config {
        config?.let { return it }
        val cfg = try {
            val text = context.assets.open("supabase.json").bufferedReader().readText()
            val o = JSONObject(text)
            Config(o.optString("url").trim().trimEnd('/'), o.optString("anon_key").trim())
        } catch (_: Throwable) {
            Config("", "")
        }
        config = cfg
        return cfg
    }

    fun enabled(context: Context): Boolean = loadConfig(context).enabled

    private fun cacheFile(context: Context) = File(context.filesDir, "cloud_cache.json")

    /** يطبّق آخر استجابة محفوظة (أوفلاين) إن وُجدت. يعيد true إن طُبّق شيء. */
    fun applyCached(context: Context): Boolean {
        return try {
            val f = cacheFile(context)
            if (!f.exists()) return false
            val root = JSONObject(f.readText())
            applyPayload(
                root.optJSONArray("sections") ?: JSONArray(),
                root.optJSONArray("books") ?: JSONArray(),
                root.optJSONArray("questions") ?: JSONArray(),
                root.optJSONArray("announcements"),
                root.optJSONArray("settings"),
                root.optJSONArray("quizzes"),
                root.optJSONArray("quiz_questions"),
                root.optJSONArray("subjects"),
                root.optJSONArray("daily_schedule"),
            )
            lastSyncAt = root.optLong("synced_at", 0L)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * مزامنة كاملة: جلب + حفظ + تطبيق + إفراغ صندوق الصادر.
     * مهلة 8 ثوانٍ لكل طلب، وفشل صامت (يبقى الكاش/المدمج).
     */
    suspend fun sync(context: Context, store: Store? = null): Boolean = withContext(Dispatchers.IO) {
        val cfg = loadConfig(context)
        if (!cfg.enabled) return@withContext false
        try {
            val sections = getJsonArray(cfg, "/rest/v1/maktaba_sections?select=*&order=sort")
                ?: return@withContext false
            val books = getJsonArray(cfg, "/rest/v1/maktaba_books?select=*&published=eq.true")
                ?: return@withContext false
            val qs = getJsonArray(cfg, "/rest/v1/maktaba_questions?select=*&status=eq.approved")
                ?: return@withContext false
            // الإعلانات والإعدادات اختيارية: قبل تطبيق ترحيلها تفشل بصمت
            // ويبقى آخر كاش معروف كما هو — لا تكسر المزامنة الأساسية أبداً.
            val cached = try {
                val f = cacheFile(context)
                if (f.exists()) JSONObject(f.readText()) else null
            } catch (_: Throwable) { null }
            val anns = getJsonArray(
                cfg, "/rest/v1/maktaba_announcements?select=*&active=eq.true&order=created_at.desc"
            ) ?: cached?.optJSONArray("announcements")
            val settings = getJsonArray(cfg, "/rest/v1/maktaba_settings?select=*")
                ?: cached?.optJSONArray("settings")
            // اختبارات الأدمن اختيارية كالإعلانات: قبل ترحيل جدوليها
            // (maktaba_quizzes/maktaba_quiz_questions) يفشل الجلب بصمت
            // ويبقى المدمج + آخر كاش. تُجلب بلا فلتر visible حتى تصل
            // المخفية فتُخفي المدمجة المطابقة؛ إن قيّدت RLS القراءة
            // بالظاهرة فقط وصلت الظاهرة وحدها وعمل الدمج بما وصل.
            val quizzes = getJsonArray(
                cfg, "/rest/v1/maktaba_quizzes?select=*&order=sort"
            ) ?: cached?.optJSONArray("quizzes")
            val quizQuestions = getJsonArray(
                cfg, "/rest/v1/maktaba_quiz_questions?select=*&order=sort"
            ) ?: cached?.optJSONArray("quiz_questions")
            // مواد الأدمن (إضافة/إعادة تسمية/إخفاء) اختيارية كذلك:
            // قبل ترحيل maktaba_subjects يفشل الجلب بصمت ويبقى الكاش.
            val subjects = getJsonArray(
                cfg, "/rest/v1/maktaba_subjects?select=*&order=sort"
            ) ?: cached?.optJSONArray("subjects")
            // تقويم سؤال اليوم اختياري كذلك: قبل ترحيل admin-plus يعيد
            // 404 فيفشل بصمت ويبقى الكاش/التثبيت. تُجلب صفوف اليوم
            // القادمة (90 يوماً) لتظل صالحة أوفلاين في أيامها، ويُختار
            // صف اليوم بتوقيت الخرطوم عند التطبيق. نجاح فارغ = لا تقويم
            // فيمسح الكاش القديم؛ فشل = إبقاء آخر كاش معروف.
            val dailySchedule = getJsonArray(
                cfg, "/rest/v1/maktaba_daily_schedule?select=day,question_id" +
                    "&day=gte.${khartoumToday()}&order=day.asc&limit=90"
            ) ?: cached?.optJSONArray("daily_schedule")
            try {
                cacheFile(context).writeText(
                    JSONObject().apply {
                        put("sections", sections); put("books", books); put("questions", qs)
                        if (anns != null) put("announcements", anns)
                        if (settings != null) put("settings", settings)
                        if (quizzes != null) put("quizzes", quizzes)
                        if (quizQuestions != null) put("quiz_questions", quizQuestions)
                        if (subjects != null) put("subjects", subjects)
                        if (dailySchedule != null) put("daily_schedule", dailySchedule)
                        put("synced_at", System.currentTimeMillis())
                    }.toString()
                )
            } catch (_: Throwable) { }
            applyPayload(sections, books, qs, anns, settings, quizzes, quizQuestions, subjects, dailySchedule)
            lastSyncAt = System.currentTimeMillis()
            // كشف المحتوى الجديد فعلاً (شارة + إشعار محلي) — لا يكسر المزامنة.
            if (store != null) NewContent.onSyncSuccess(context, store, sections, books, qs, anns)
            if (store != null) flushOutbox(context, store)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun applyPayload(
        sections: JSONArray, books: JSONArray, qs: JSONArray,
        anns: JSONArray? = null, settings: JSONArray? = null,
        quizzesJson: JSONArray? = null, quizQuestionsJson: JSONArray? = null,
        subjectsJson: JSONArray? = null,
        dailyScheduleJson: JSONArray? = null,
    ) {
        // --- الأقسام والكتب -> مراحل إضافية في الفهرس ---
        val sectionNames = mutableMapOf<String, String>()
        val sectionOrder = mutableListOf<String>()
        for (i in 0 until sections.length()) {
            val o = sections.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val name = firstNonBlank(o, "name", "title", "label")
            if (id.isNotBlank() && name.isNotBlank()) {
                sectionNames[id] = name
                sectionOrder.add(id)
            }
        }
        val byStage = linkedMapOf<String, MutableList<LibFile>>()
        for (i in 0 until books.length()) {
            val o = books.optJSONObject(i) ?: continue
            val driveId = firstNonBlank(o, "drive_file_id", "driveFileId", "file_id")
            val title = firstNonBlank(o, "title", "name")
            if (driveId.isBlank() || title.isBlank()) continue
            val sectionId = firstNonBlank(o, "section_id", "sectionId")
            val stageName = sectionNames[sectionId]
                ?: firstNonBlank(o, "stage", "section").ifBlank { "إضافات جديدة" }
            val grade = firstNonBlank(o, "grade").ifBlank { "عام" }
            val category = firstNonBlank(o, "category", "subject").ifBlank { "كتب مضافة" }
            val size = o.optLong("size", o.optLong("size_bytes", 0L))
            val mime = firstNonBlank(o, "mime_type", "mimeType")
            // الامتداد حسب نوع الوسائط حتى تفتح الحصص/الصوتيات في المشغّل.
            val ext = when {
                mime.startsWith("video/") -> ".mp4"
                mime.startsWith("audio/") -> ".mp3"
                mime.startsWith("image/") -> ".jpg"
                else -> ".pdf"
            }
            val hasExt = Regex("(?i)\\.(pdf|mp3|m4a|ogg|wav|mp4|mkv|webm|jpe?g|png|webp)$")
                .containsMatchIn(title)
            byStage.getOrPut(stageName) { mutableListOf() }.add(
                LibFile(
                    id = driveId,
                    name = if (hasExt) title else "$title$ext",
                    size = size,
                    webViewLink = "https://drive.google.com/file/d/$driveId/view",
                    stage = stageName, grade = grade, category = category,
                    path = "$stageName / $grade / $category / $title",
                    mimeType = mime,
                    subjectName = firstNonBlank(o, "subject").ifBlank { category },
                    materialType = firstNonBlank(o, "materialType", "material_type")
                        .ifBlank { category },
                )
            )
        }
        val cloudStages = byStage.map { (stageName, files) ->
            val grades = files.groupBy { it.grade }.map { (gradeName, gf) ->
                Grade("cloud-$stageName-$gradeName", gradeName, gf)
            }
            Stage("cloud-$stageName", stageName, grades)
        }
        // قواعد مواد الأدمن: إعادة تسمية/إخفاء مواد الصفوف.
        val subjectRules = mutableListOf<SubjectRule>()
        if (subjectsJson != null) {
            for (i in 0 until subjectsJson.length()) {
                val o = subjectsJson.optJSONObject(i) ?: continue
                val grade = o.optString("grade").trim()
                val name = o.optString("name").trim()
                if (grade.isBlank() || name.isBlank()) continue
                subjectRules.add(SubjectRule(
                    grade = grade, name = name,
                    renamedFrom = o.optString("renamed_from").trim(),
                    visible = o.optBoolean("visible", true),
                ))
            }
        }
        Catalog.applyCloud(cloudStages, subjectRules)

        // --- الأسئلة المعتمدة -> بنك الأسئلة (موسومة «معتمد» لا «عيّنة») ---
        val parsed = mutableListOf<Question>()
        for (i in 0 until qs.length()) {
            val o = qs.optJSONObject(i) ?: continue
            val text = firstNonBlank(o, "question", "text")
            if (text.isBlank()) continue
            val options = parseOptions(o)
            val correct = when {
                o.has("correct_index") -> o.optInt("correct_index", -1)
                o.has("answer") -> o.optInt("answer", -1)
                o.has("correct") -> o.optInt("correct", -1)
                else -> -1
            }
            parsed.add(
                Question(
                    id = "cloud-" + o.optString("id", i.toString()),
                    text = text,
                    options = options,
                    answer = correct,
                    explanation = firstNonBlank(o, "explanation"),
                    subject = firstNonBlank(o, "subject").ifBlank { "عام" },
                    kind = if (options.isEmpty()) "essay" else "mcq",
                    origin = "معتمد",
                    status = "approved",
                )
            )
        }
        questions = parsed

        // --- الإعلانات الفعّالة (الأحدث أولاً كما رتّبها الخادم) ---
        if (anns != null) {
            val list = mutableListOf<Announcement>()
            for (i in 0 until anns.length()) {
                val o = anns.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val title = o.optString("title").trim()
                if (id.isBlank() || title.isBlank()) continue
                if (!o.optBoolean("active", true)) continue
                fun target(key: String): String =
                    o.optString(key).trim().takeIf { it != "null" } ?: ""
                list.add(Announcement(
                    id, title, o.optString("body").trim(), o.optString("created_at"),
                    targetStage = target("target_stage"),
                    targetGrade = target("target_grade"),
                ))
            }
            announcements = list
        }

        // --- سؤال اليوم: تقويم اليوم يسبق تثبيت الأدمن ---
        if (settings != null) {
            var pin: String? = null
            for (i in 0 until settings.length()) {
                val o = settings.optJSONObject(i) ?: continue
                if (o.optString("key") == "daily_question_id") {
                    pin = o.optString("value").trim().takeIf { it.isNotBlank() && it != "null" }
                }
            }
            pinnedDailyQuestionId = pin
        }
        if (dailyScheduleJson != null) {
            val today = khartoumToday()
            var scheduled: String? = null
            for (i in 0 until dailyScheduleJson.length()) {
                val o = dailyScheduleJson.optJSONObject(i) ?: continue
                if (o.optString("day").trim() == today) {
                    scheduled = o.optString("question_id").trim()
                        .takeIf { it.isNotBlank() && it != "null" }
                    break
                }
            }
            // صف يشير لسؤال غير معتمد/غير قابل للعب لا يحجب التثبيت:
            // يُعامل كأنه غير موجود ويرجع سؤال اليوم للتثبيت/التناوب.
            scheduledDailyQuestionId = scheduled?.takeIf { id ->
                parsed.any { q ->
                    (q.id == id || q.id == "cloud-$id") &&
                        q.kind != "essay" && q.options.size >= 2 &&
                        q.answer in q.options.indices
                }
            }
        }
        dailyQuestionId = scheduledDailyQuestionId ?: pinnedDailyQuestionId

        // --- مجموعات اختبار الأدمن (تعلو على المدمجة) ---
        if (quizzesJson != null) {
            try { applyCloudQuizzes(quizzesJson, quizQuestionsJson) }
            catch (_: Throwable) { /* اختبارات تالفة لا تكسر المزامنة */ }
        }
    }

    /**
     * مجموعات اختبار الأدمن: maktaba_quizzes + أسئلتها من
     * maktaba_quiz_questions (options jsonb). الظاهرة ذات الأسئلة تصبح
     * مجموعات سحابية، وكل المفاتيح المعروفة (ظاهرة/مخفية/فارغة) تُسجَّل
     * لتعلو على المدمجة المطابقة صفاً ومادة وعنواناً. grade بأسماء
     * صفوف الفهرس كما هي (مثال: الصف الثالث ثانوي).
     */
    private fun applyCloudQuizzes(quizzesJson: JSONArray, quizQuestionsJson: JSONArray?) {
        val questionsByQuiz = mutableMapOf<String, MutableList<Pair<Int, Question>>>()
        if (quizQuestionsJson != null) {
            for (i in 0 until quizQuestionsJson.length()) {
                val o = quizQuestionsJson.optJSONObject(i) ?: continue
                val quizId = o.optString("quiz_id").trim()
                val text = firstNonBlank(o, "q", "question", "text")
                if (quizId.isBlank() || text.isBlank()) continue
                val options = parseOptions(o)
                val correct = when {
                    o.has("correct") -> o.optInt("correct", -1)
                    o.has("answer") -> o.optInt("answer", -1)
                    o.has("correct_index") -> o.optInt("correct_index", -1)
                    else -> -1
                }
                if (options.size < 2 || correct !in options.indices) continue
                questionsByQuiz.getOrPut(quizId) { mutableListOf() }.add(
                    o.optInt("sort", i) to Question(
                        id = "cloud-quiz-" + o.optString("id", "$quizId-$i"),
                        text = text,
                        options = options,
                        answer = correct,
                        explanation = firstNonBlank(o, "explanation"),
                        subject = "",
                        origin = "cloud",
                        status = "approved",
                    )
                )
            }
        }
        val visible = mutableListOf<Pair<Int, BundledQuiz>>()
        val overrideKeys = mutableSetOf<String>()
        for (i in 0 until quizzesJson.length()) {
            val o = quizzesJson.optJSONObject(i) ?: continue
            val subject = firstNonBlank(o, "subject").ifBlank { "عام" }
            val title = firstNonBlank(o, "title", "name").ifBlank { subject }
            val grade = firstNonBlank(o, "grade")
            overrideKeys.add(quizMergeKey(
                grade.ifBlank { Quizzes.THIRD_SECONDARY }, subject, title))
            val visibleRaw = o.opt("visible")
            val isVisible = when (visibleRaw) {
                is Boolean -> visibleRaw
                is Number -> visibleRaw.toInt() != 0
                is String -> visibleRaw.trim().lowercase() !in listOf("false", "0", "no")
                else -> true
            }
            if (!isVisible) continue
            val qs = questionsByQuiz[o.optString("id").trim()].orEmpty()
                .sortedBy { it.first }
                .map { it.second.copy(subject = subject) }
            if (qs.isEmpty()) continue
            visible.add(o.optInt("sort", i) to BundledQuiz(
                subject = subject, title = title, grade = grade,
                questions = qs, fromCloud = true,
            ))
        }
        cloudQuizzes = visible.sortedBy { it.first }.map { it.second }
        cloudQuizOverrideKeys = overrideKeys
    }

    /** تاريخ اليوم في السودان (yyyy-MM-dd) مهما كان توقيت جهاز الطالب. */
    private fun khartoumToday(): String {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("Africa/Khartoum")
        return fmt.format(java.util.Date())
    }

    private fun parseOptions(o: JSONObject): List<String> {
        val arr = o.optJSONArray("options")
        if (arr != null) {
            return (0 until arr.length()).mapNotNull {
                try { arr.optString(it).takeIf { s -> s.isNotBlank() } } catch (_: Throwable) { null }
            }
        }
        val raw = o.optString("options", "")
        if (raw.isBlank()) return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull {
                try { a.optString(it).takeIf { s -> s.isNotBlank() } } catch (_: Throwable) { null }
            }
        } catch (_: Throwable) {
            raw.split("\n", "|").map { it.trim() }.filter { it.isNotEmpty() }
        }
    }

    private fun firstNonBlank(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = o.optString(k, "").trim()
            if (v.isNotEmpty() && v != "null") return v
        }
        return ""
    }

    // ---------------- إرسال أسئلة الطلاب ----------------

    /**
     * يرسل سؤال طالب لمراجعة الأدمن (pending). عند غياب الإعداد يعيد
     * LOCAL_ONLY (يُحفظ محلياً فقط كما اليوم)؛ عند فشل الشبكة يُحفظ في
     * صندوق الصادر ويعيد QUEUED — لا يضيع نص الطالب بصمت أبداً.
     */
    suspend fun submitQuestion(context: Context, store: Store, q: Question): SubmitResult {
        val cfg = loadConfig(context)
        if (!cfg.enabled) return SubmitResult.LOCAL_ONLY
        val payload = JSONObject().apply {
            put("p_question", q.text)
            put("p_options", JSONArray(q.options))
            put("p_correct_index", q.answer)
            put("p_explanation", q.explanation)
            put("p_subject", q.subject)
            put("p_grade", "")
        }
        val sent = withContext(Dispatchers.IO) { postRpc(cfg, payload) }
        if (sent) return SubmitResult.SENT
        store.addToOutbox(payload)
        return SubmitResult.QUEUED
    }

    private suspend fun flushOutbox(context: Context, store: Store) {
        val cfg = loadConfig(context)
        if (!cfg.enabled) return
        val pending = store.outbox()
        if (pending.isEmpty()) return
        val remaining = mutableListOf<JSONObject>()
        for (payload in pending) {
            val ok = try { postRpc(cfg, payload) } catch (_: Throwable) { false }
            if (!ok) remaining.add(payload)
        }
        store.replaceOutbox(remaining)
    }

    // ---------------- HTTP ----------------

    private fun open(cfg: Config, path: String): HttpURLConnection {
        val conn = URL(cfg.url + path).openConnection() as HttpURLConnection
        conn.connectTimeout = 8_000
        conn.readTimeout = 8_000
        conn.setRequestProperty("apikey", cfg.anonKey)
        conn.setRequestProperty("Authorization", "Bearer ${cfg.anonKey}")
        conn.setRequestProperty("Content-Type", "application/json")
        return conn
    }

    private fun getJsonArray(cfg: Config, path: String): JSONArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = open(cfg, path)
            conn.requestMethod = "GET"
            if (conn.responseCode !in 200..299) return null
            val text = conn.inputStream.bufferedReader().readText()
            JSONArray(text)
        } catch (_: Throwable) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) { }
        }
    }

    private fun postRpc(cfg: Config, payload: JSONObject): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            conn = open(cfg, "/rest/v1/rpc/maktaba_submit_question")
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            conn.responseCode in 200..299
        } catch (_: Throwable) {
            false
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) { }
        }
    }
}
