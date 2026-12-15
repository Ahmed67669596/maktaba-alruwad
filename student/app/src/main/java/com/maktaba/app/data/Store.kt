package com.maktaba.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** سؤال في بنك الأسئلة: معتمد من الأدمن أو مضاف من طالب/ذكاء بانتظار الاعتماد. */
data class Question(
    val id: String,
    val text: String,
    val options: List<String>,
    val answer: Int, // index of correct option, -1 for essay
    val explanation: String,
    val subject: String,
    val sourceFile: String = "",
    val sourcePage: Int = 0,
    val kind: String = "mcq", // mcq | tf | essay
    val origin: String = "student", // student | ai | cloud
    val status: String = "approved", // approved | pending | rejected
)

data class QaPost(val id: String, val question: String, val answer: String, val by: String)
data class ExamResult(val subject: String, val score: Int, val total: Int, val date: Long)
/** دقة الطالب في موضوع واحد (مجموعة أسئلة) من امتحانات المحاكاة. */
data class TopicStat(val subject: String, val topic: String, val accuracy: Double, val total: Int)
data class PlanTask(
    val id: String, val title: String, val done: Boolean, val date: Long,
    val subject: String = "",
    val dueDay: Long = 0L, // epochDay الاستحقاق؛ 0 = مهمة يدوية بلا يوم محدد
    val generated: Boolean = false, // من مولّد الخطة الذكية (تُستبدل عند إعادة التوليد)
)

/** مجموعة أسئلة مولّدة بالذكاء الاصطناعي من كتاب، محفوظة محلياً للتدريب أوفلاين. */
data class GeneratedSet(
    val id: String,
    val grade: String,
    val subject: String,
    val bookName: String,
    val difficulty: String,
    val date: Long,
    val questions: List<Question>,
)

/** بطاقة حفظ واحدة مع حالة التكرار المتباعد: streak نجاحات متتالية،
 *  وdueDay رقم اليوم (epochDay) الذي تستحق فيه المراجعة. */
data class Flashcard(
    val id: String,
    val front: String,
    val back: String,
    val streak: Int = 0,
    val dueDay: Long = 0L, // 0 = مستحقة فوراً (جديدة)
)

/** مجموعة بطاقات حفظ: مولّدة بالذكاء من كتاب، أو أنشأها المستخدم بنفسه. */
data class FlashDeck(
    val id: String,
    val name: String,
    val grade: String = "",
    val subject: String = "",
    val bookName: String = "",
    val origin: String = "manual", // ai | manual | sample
    val date: Long = 0L,
    val cards: List<Flashcard> = emptyList(),
)

/** ملاحظة محفوظة في «المساعد الذكي»: ناتج ذكاء اصطناعي أو ملاحظة الطالب نفسه. */
data class AiNote(
    val id: String,
    val title: String,
    val body: String,
    val date: Long,
    val sources: String = "", // أسماء المصادر التي بُنيت عليها
    val kind: String = "note", // summary|study_guide|faq|timeline|briefing|mindmap|chat|note
)

/** رسالة واحدة في محادثة المساعد الذكي مع المصادر. */
data class AiChatMessage(val role: String, val text: String) // user | assistant

/** محادثة محفوظة مع مصادر الطالب (تُستأنف أوفلاين للقراءة). */
data class AiChat(
    val id: String,
    val title: String,
    val date: Long,
    val sources: String = "",
    val messages: List<AiChatMessage> = emptyList(),
)

/** رقم اليوم المحلي (أيام منذ 1970 بتوقيت الجهاز) — أساس السلسلة وسؤال اليوم.
 *  minSdk 21 فلا java.time؛ يُحسب من الإزاحة الزمنية المحلية. */
fun epochDayNow(now: Long = System.currentTimeMillis()): Long {
    val offset = java.util.TimeZone.getDefault().getOffset(now)
    return Math.floorDiv(now + offset, 86_400_000L)
}

/**
 * مخزن محلي واحد (JSON في التخزين الداخلي): لا خوادم، لا حسابات خارجية،
 * يعمل أوفلاين بالكامل. كل بيانات الطالب تبقى على جهازه.
 */
class Store(private val context: Context) {
    private val file get() = File(context.filesDir, "app_state.json")
    private var root: JSONObject = load()

    // كتابة الحالة على خيط خلفية واحد (بالترتيب): إعادة كتابة app_state.json
    // كاملة على الخيط الرئيسي عند كل تغيير — ومنها setLastPage+markPageRead
    // عند كل تغيير صفحة — كانت تجمّد الواجهة. اللقطة النصية تُؤخذ فوراً
    // على خيط الاستدعاء فيبقى الترتيب والمحتوى كما كان، والكتابة فقط مؤجلة.
    private val saveExecutor = Executors.newSingleThreadExecutor()

    private fun load(): JSONObject = try {
        if (file.exists()) JSONObject(file.readText()) else JSONObject()
    } catch (_: Throwable) { JSONObject() }

    fun save() {
        val text = try { root.toString() } catch (_: Throwable) { return }
        try {
            saveExecutor.execute {
                try { file.writeText(text) } catch (_: Throwable) { }
            }
        } catch (_: Throwable) {
            // المنفّذ مغلق (إيقاف العملية): محاولة أخيرة متزامنة.
            try { file.writeText(text) } catch (_: Throwable) { }
        }
    }

    // ---- scalars ----
    var points: Int
        get() = root.optInt("points", 0)
        set(v) { root.put("points", v); save() }
    /** مرحلة الطالب وصفّه (يحددهما من «المزيد» أو بطاقة الرئيسية) —
     *  لاشتراكات FCM المستهدفة وفلترة الإعلانات. فارغ = لم يحدد بعد. */
    var studentStage: String
        get() = root.optString("studentStage", "")
        set(v) { root.put("studentStage", v); save() }
    var studentGrade: String
        get() = root.optString("studentGrade", "")
        set(v) { root.put("studentGrade", v); save() }
    var dailyGoal: Int
        get() = root.optInt("dailyGoal", 5)
        set(v) { root.put("dailyGoal", v); save() }
    /** موعد الامتحان (millis) يضبطه الطالب من «خطتي»؛ 0 = غير مضبوط. */
    var examDate: Long
        get() = root.optLong("examDate", 0L)
        set(v) { root.put("examDate", v); save() }

    fun addPoints(n: Int) { points += n }

    // ---- سلسلة الأيام المتتالية (نشاط حقيقي: فتح التطبيق/قراءة/إجابة) ----
    fun recordActivityToday() {
        val today = epochDayNow()
        val days = activityDays().toMutableSet()
        if (days.add(today)) {
            // احتفظ بآخر 400 يوم فقط حتى لا يتضخم الملف.
            val kept = days.filter { it >= today - 400 }.sorted()
            root.put("activityDays", JSONArray(kept)); save()
        }
    }
    fun activityDays(): Set<Long> {
        val a = root.optJSONArray("activityDays") ?: return emptySet()
        return (0 until a.length()).mapNotNull {
            try { a.optLong(it).takeIf { d -> d > 0 } } catch (_: Throwable) { null }
        }.toSet()
    }
    /** أيام متتالية تنتهي اليوم (أو أمس إن لم يُسجَّل نشاط اليوم بعد). */
    fun streakDays(): Int {
        val days = activityDays()
        var cursor = epochDayNow()
        if (cursor !in days) cursor -= 1
        var streak = 0
        while (cursor in days) { streak++; cursor -= 1 }
        return streak
    }

    // ---- generic JSON arrays ----
    private fun arr(key: String): JSONArray = root.optJSONArray(key) ?: JSONArray().also { root.put(key, it) }
    private fun putArr(key: String, a: JSONArray) { root.put(key, a); save() }

    // ---- bookmarks / notes / last page ----
    fun lastPage(fileId: String): Int = root.optJSONObject("lastPage")?.optInt(fileId, 0) ?: 0
    fun setLastPage(fileId: String, page: Int) {
        val o = root.optJSONObject("lastPage") ?: JSONObject().also { root.put("lastPage", it) }
        o.put(fileId, page)
        // ختم وقت آخر قراءة + أبعد صفحة وصلها الطالب (لـ«أكمل القراءة» والتقدم).
        val at = root.optJSONObject("lastReadAt") ?: JSONObject().also { root.put("lastReadAt", it) }
        at.put(fileId, System.currentTimeMillis())
        val mx = root.optJSONObject("maxPage") ?: JSONObject().also { root.put("maxPage", it) }
        if (page > mx.optInt(fileId, 0)) mx.put(fileId, page)
        save()
    }
    fun lastReadAt(fileId: String): Long = root.optJSONObject("lastReadAt")?.optLong(fileId, 0L) ?: 0L
    /** أحدث كتاب قُرئ (بختم الوقت)؛ null إن لم يُقرأ شيء بعد بهذه النسخة. */
    fun lastReadFileId(): String? {
        val o = root.optJSONObject("lastReadAt") ?: return null
        var best: String? = null; var bestAt = 0L
        o.keys().forEach { k ->
            val at = o.optLong(k, 0L)
            if (at > bestAt) { bestAt = at; best = k }
        }
        return best
    }
    fun maxPage(fileId: String): Int = root.optJSONObject("maxPage")?.optInt(fileId, 0) ?: 0
    /** إجمالي صفحات الكتاب كما رآها القارئ عند فتحه؛ 0 = غير معروف بعد. */
    fun pageCount(fileId: String): Int = root.optJSONObject("pageCount")?.optInt(fileId, 0) ?: 0
    fun setPageCount(fileId: String, count: Int) {
        if (count <= 0 || pageCount(fileId) == count) return
        val o = root.optJSONObject("pageCount") ?: JSONObject().also { root.put("pageCount", it) }
        o.put(fileId, count); save()
    }
    /**
     * إنجاز المنهج ٪ من بيانات حقيقية: مجموع أبعد صفحة وصلها الطالب في
     * الكتب التي فُتحت (عدد صفحاتها معروف) ÷ مجموع صفحات تلك الكتب.
     * لا كتب مفتوحة بعد = 0 بصدق، بلا أرقام مخترعة.
     */
    fun curriculumProgressPercent(): Int {
        val counts = root.optJSONObject("pageCount") ?: return 0
        var reached = 0L; var total = 0L
        counts.keys().forEach { k ->
            val c = counts.optInt(k, 0)
            if (c > 0) {
                total += c
                reached += minOf(maxPage(k) + 1, c).coerceAtLeast(0)
            }
        }
        if (total <= 0) return 0
        return ((reached * 100) / total).toInt().coerceIn(0, 100)
    }
    fun bookmarks(fileId: String): Set<Int> {
        val o = root.optJSONObject("bookmarks")?.optJSONArray(fileId) ?: return emptySet()
        return (0 until o.length()).mapNotNull {
            try { o.optInt(it) } catch (_: Throwable) { null }
        }.toSet()
    }
    fun toggleBookmark(fileId: String, page: Int) {
        val all = root.optJSONObject("bookmarks") ?: JSONObject().also { root.put("bookmarks", it) }
        val set = bookmarks(fileId).toMutableSet()
        if (!set.add(page)) set.remove(page)
        all.put(fileId, JSONArray(set.sorted()))
        save()
    }
    fun notes(fileId: String, page: Int): List<String> {
        val o = root.optJSONObject("notes")?.optJSONObject(fileId)?.optJSONArray(page.toString())
            ?: return emptyList()
        return (0 until o.length()).mapNotNull {
            try { o.optString(it) } catch (_: Throwable) { null }
        }
    }
    fun addNote(fileId: String, page: Int, text: String) {
        val all = root.optJSONObject("notes") ?: JSONObject().also { root.put("notes", it) }
        val perFile = all.optJSONObject(fileId) ?: JSONObject().also { all.put(fileId, it) }
        val list = perFile.optJSONArray(page.toString()) ?: JSONArray().also { perFile.put(page.toString(), it) }
        list.put(text); save()
    }
    fun readPages(fileId: String): Int = root.optJSONObject("readPages")?.optInt(fileId, 0) ?: 0
    fun markPageRead(fileId: String) {
        val o = root.optJSONObject("readPages") ?: JSONObject().also { root.put("readPages", it) }
        o.put(fileId, readPages(fileId) + 1)
        // عدّاد صفحات اليوم وحده (لهدف اليوم) — يُصفَّر مع تغيّر اليوم.
        val today = epochDayNow()
        if (root.optLong("readDay", -1L) != today) {
            root.put("readDay", today); root.put("readToday", 0)
        }
        root.put("readToday", root.optInt("readToday", 0) + 1)
        save()
    }
    fun readTodayPages(): Int =
        if (root.optLong("readDay", -1L) == epochDayNow()) root.optInt("readToday", 0) else 0
    fun totalReadPages(): Int {
        val o = root.optJSONObject("readPages") ?: return 0
        var s = 0; o.keys().forEach { s += o.optInt(it) }; return s
    }

    // ---- hidden / new files (تُدار من لوحة الأدمن المنفصلة؛ التطبيق هنا يحترمها فقط) ----
    fun hiddenIds(): Set<String> {
        val a = root.optJSONArray("hidden") ?: return emptySet()
        return (0 until a.length()).mapNotNull {
            try { a.optString(it).takeIf { s -> s.isNotEmpty() } } catch (_: Throwable) { null }
        }.toSet()
    }
    fun setHidden(fileId: String, hidden: Boolean) {
        val set = hiddenIds().toMutableSet()
        if (hidden) set.add(fileId) else set.remove(fileId)
        root.put("hidden", JSONArray(set)); save()
    }
    fun newIds(): Set<String> {
        val a = root.optJSONArray("isNew") ?: return emptySet()
        return (0 until a.length()).mapNotNull {
            try { a.optString(it).takeIf { s -> s.isNotEmpty() } } catch (_: Throwable) { null }
        }.toSet()
    }
    fun setNew(fileId: String, isNew: Boolean) {
        val set = newIds().toMutableSet()
        if (isNew) set.add(fileId) else set.remove(fileId)
        root.put("isNew", JSONArray(set)); save()
    }

    // ---- إشعارات المحتوى الجديد (محلية، بدون Firebase) ----
    /** مفتاح إشعارات المحتوى الجديد في «المزيد» — مفعّل افتراضياً. */
    var notifyNewContent: Boolean
        get() = root.optBoolean("notifyNewContent", true)
        set(v) { root.put("notifyNewContent", v); save() }
    /** هل طُلب إذن الإشعارات من قبل؟ (لا نزعج الطالب كل مرة) */
    var notifPermissionAsked: Boolean
        get() = root.optBoolean("notifPermissionAsked", false)
        set(v) { root.put("notifPermissionAsked", v); save() }
    /** لقطة آخر محتوى سحابي معروف (مفاتيح b:/s:/q:) لكشف الجديد فعلاً. */
    fun cloudSeenIds(): Set<String> {
        val a = root.optJSONArray("cloudSeen") ?: return emptySet()
        return (0 until a.length()).mapNotNull {
            try { a.optString(it).takeIf { s -> s.isNotEmpty() } } catch (_: Throwable) { null }
        }.toSet()
    }
    fun setCloudSeenIds(ids: Set<String>) {
        root.put("cloudSeen", JSONArray(ids)); save()
    }
    var cloudSnapshotReady: Boolean
        get() = root.optBoolean("cloudSnapshotReady", false)
        set(v) { root.put("cloudSnapshotReady", v); save() }
    /** كتب جديدة لم يرها الطالب بعد — عدّاد شارة تبويب المكتبة. */
    fun unseenNewIds(): Set<String> {
        val a = root.optJSONArray("unseenNew") ?: return emptySet()
        return (0 until a.length()).mapNotNull {
            try { a.optString(it).takeIf { s -> s.isNotEmpty() } } catch (_: Throwable) { null }
        }.toSet()
    }
    fun addUnseenNew(ids: Collection<String>) {
        if (ids.isEmpty()) return
        root.put("unseenNew", JSONArray(unseenNewIds() + ids)); save()
    }
    fun clearUnseenNew() {
        if (unseenNewIds().isEmpty()) return
        root.put("unseenNew", JSONArray()); save()
    }
    /**
     * يقصّ شارة الكتب الجديدة على ما ما زال موجوداً فعلاً في الفهرس:
     * كتاب حذفه الأدمن من السحابة لا يبقى عدّاده عالقاً في الفقاعة.
     */
    fun pruneUnseenNew(existingIds: Set<String>) {
        val kept = unseenNewIds().filter { it in existingIds }
        if (kept.size != unseenNewIds().size) {
            root.put("unseenNew", JSONArray(kept)); save()
        }
    }
    /** إعلانات جديدة لم يرها/يخفها الطالب بعد — جزء من عدّاد الفقاعة. */
    fun unseenAnnouncementIds(): Set<String> {
        val a = root.optJSONArray("unseenAnnouncements") ?: return emptySet()
        return (0 until a.length()).mapNotNull {
            try { a.optString(it).takeIf { s -> s.isNotEmpty() } } catch (_: Throwable) { null }
        }.toSet()
    }
    fun addUnseenAnnouncements(ids: Collection<String>) {
        val fresh = ids.filter { it !in dismissedAnnouncementIds() }
        if (fresh.isEmpty()) return
        root.put("unseenAnnouncements", JSONArray(unseenAnnouncementIds() + fresh)); save()
    }
    fun markAnnouncementSeen(id: String) {
        if (id !in unseenAnnouncementIds()) return
        root.put("unseenAnnouncements", JSONArray(unseenAnnouncementIds() - id)); save()
    }
    /**
     * يقصّ إعلانات الفقاعة على الفعّالة الموجودة حالياً فقط: إعلان
     * حذفه/أوقفه الأدمن يختفي من العدّاد عند أول مزامنة ناجحة.
     */
    fun pruneUnseenAnnouncements(activeIds: Set<String>) {
        val kept = unseenAnnouncementIds().filter {
            it in activeIds && it !in dismissedAnnouncementIds()
        }
        if (kept.size != unseenAnnouncementIds().size) {
            root.put("unseenAnnouncements", JSONArray(kept)); save()
        }
    }
    /** إعلانات أخفاها الطالب (لكل إعلان على حدة) — لا تظهر مجدداً. */
    fun dismissedAnnouncementIds(): Set<String> {
        val a = root.optJSONArray("dismissedAnnouncements") ?: return emptySet()
        return (0 until a.length()).mapNotNull {
            try { a.optString(it).takeIf { s -> s.isNotEmpty() } } catch (_: Throwable) { null }
        }.toSet()
    }
    fun dismissAnnouncement(id: String) {
        root.put("dismissedAnnouncements", JSONArray(dismissedAnnouncementIds() + id))
        // الإخفاء = رآه الطالب: يزول من فقاعة الإشعارات فوراً وبشكل دائم.
        root.put("unseenAnnouncements", JSONArray(unseenAnnouncementIds() - id))
        save()
    }

    // ---- questions ----
    private fun questionFrom(o: JSONObject) = Question(
        id = o.optString("id"), text = o.optString("text"),
        options = o.optJSONArray("options")?.let { arr ->
            (0 until arr.length()).mapNotNull {
                try { arr.optString(it) } catch (_: Throwable) { null }
            }
        } ?: emptyList(),
        answer = o.optInt("answer", -1), explanation = o.optString("explanation"),
        subject = o.optString("subject"), sourceFile = o.optString("sourceFile"),
        sourcePage = o.optInt("sourcePage", 0), kind = o.optString("kind", "mcq"),
        origin = o.optString("origin", "student"), status = o.optString("status", "approved"),
    )
    private fun questionTo(q: Question) = JSONObject().apply {
        put("id", q.id); put("text", q.text); put("options", JSONArray(q.options))
        put("answer", q.answer); put("explanation", q.explanation); put("subject", q.subject)
        put("sourceFile", q.sourceFile); put("sourcePage", q.sourcePage)
        put("kind", q.kind); put("origin", q.origin); put("status", q.status)
    }
    fun allQuestions(): List<Question> {
        val a = arr("questions")
        return (0 until a.length()).mapNotNull {
            try { a.optJSONObject(it)?.let { o -> questionFrom(o) } } catch (_: Throwable) { null }
        }
    }
    fun approvedQuestions(): List<Question> {
        // لا أسئلة مدمجة: البنك من المعتمد سحابياً/محلياً فقط (قرار أحمد:
        // الأسئلة الجاهزة برا المقرر). أي بقايا قديمة origin=sample تُستبعد.
        val local = allQuestions().filter { it.status == "approved" && it.origin != "sample" }
        val localIds = local.map { it.id }.toSet()
        val cloud = CloudSync.questions.filter { it.id !in localIds }
        return local + cloud
    }
    fun pendingQuestions(): List<Question> = allQuestions().filter { it.status == "pending" }
    fun addQuestion(q: Question) {
        val a = arr("questions"); a.put(questionTo(q)); putArr("questions", a)
    }
    fun updateQuestion(q: Question) {
        val a = arr("questions")
        for (i in 0 until a.length()) {
            if (a.optJSONObject(i)?.optString("id") == q.id) { a.put(i, questionTo(q)); break }
        }
        putArr("questions", a)
    }
    fun deleteQuestion(id: String) {
        val a = arr("questions"); val b = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optString("id") != id) b.put(o)
        }
        putArr("questions", b)
    }

    // ---- Q&A ----
    fun qaPosts(): List<QaPost> {
        val a = arr("qa")
        return (0 until a.length()).mapNotNull {
            try {
                val o = a.optJSONObject(it) ?: return@mapNotNull null
                QaPost(o.optString("id"), o.optString("question"), o.optString("answer"), o.optString("by"))
            } catch (_: Throwable) { null }
        }
    }
    fun addQa(q: String, by: String) {
        val a = arr("qa")
        a.put(JSONObject().apply {
            put("id", System.currentTimeMillis().toString()); put("question", q)
            put("answer", ""); put("by", by)
        }); putArr("qa", a)
    }
    fun answerQa(id: String, answer: String) {
        val a = arr("qa")
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optString("id") == id) { o.put("answer", answer); break }
        }
        putArr("qa", a)
    }

    // ---- exam history ----
    fun examHistory(): List<ExamResult> {
        val a = arr("exams")
        return (0 until a.length()).mapNotNull {
            try {
                val o = a.optJSONObject(it) ?: return@mapNotNull null
                ExamResult(o.optString("subject"), o.optInt("score"), o.optInt("total"), o.optLong("date"))
            } catch (_: Throwable) { null }
        }
    }
    fun addExam(r: ExamResult) {
        val a = arr("exams")
        a.put(JSONObject().apply {
            put("subject", r.subject); put("score", r.score); put("total", r.total); put("date", r.date)
        }); putArr("exams", a)
    }
    fun weakSubjects(): Map<String, Double> =
        subjectAccuracy().filter { it.value < 0.6 }

    /** دقة كل مادة من محاكاة الامتحان و«اختبر نفسك» (0..1) — للخطة الذكية. */
    fun subjectAccuracy(): Map<String, Double> {
        val bySubject = examHistory().filter { it.subject.isNotBlank() && it.total > 0 }
            .groupBy { it.subject }
        return bySubject.mapValues { (_, rs) ->
            val total = rs.sumOf { it.total }
            if (total <= 0) 0.0 else rs.sumOf { it.score }.toDouble() / total
        }
    }

    // ---- مواضيع ضعيفة من امتحان المحاكاة (عنوان مجموعة الأسئلة = الموضوع) ----
    /** يسجّل نتيجة موضوع واحد؛ تُدمج مع السابق فتظهر نقاط الضعف الحقيقية. */
    fun recordTopicResult(subject: String, topic: String, correct: Int, total: Int) {
        if (total <= 0 || topic.isBlank()) return
        val all = root.optJSONObject("topicStats") ?: JSONObject().also { root.put("topicStats", it) }
        val key = subject.trim() + "|" + topic.trim()
        val o = all.optJSONObject(key) ?: JSONObject().also { all.put(key, it) }
        o.put("subject", subject.trim()); o.put("topic", topic.trim())
        o.put("correct", o.optInt("correct", 0) + correct.coerceIn(0, total))
        o.put("total", o.optInt("total", 0) + total)
        o.put("date", System.currentTimeMillis())
        save()
    }
    /** (المادة، الموضوع، الدقة 0..1، عدد الأسئلة) مرتبة من الأضعف. */
    fun topicAccuracy(): List<TopicStat> {
        val all = root.optJSONObject("topicStats") ?: return emptyList()
        val out = mutableListOf<TopicStat>()
        all.keys().forEach { k ->
            val o = all.optJSONObject(k) ?: return@forEach
            val total = o.optInt("total", 0)
            if (total > 0) out.add(TopicStat(
                o.optString("subject"), o.optString("topic"),
                o.optInt("correct", 0).toDouble() / total, total,
            ))
        }
        return out.sortedWith(compareBy({ it.accuracy }, { -it.total }))
    }
    fun weakTopics(limit: Int = 8): List<TopicStat> =
        topicAccuracy().filter { it.accuracy < 0.6 }.take(limit)

    // ---- وضع التركيز (بومودورو) ----
    var focusWorkMin: Int
        get() = root.optInt("focusWorkMin", 25).coerceIn(5, 120)
        set(v) { root.put("focusWorkMin", v.coerceIn(5, 120)); save() }
    var focusBreakMin: Int
        get() = root.optInt("focusBreakMin", 5).coerceIn(1, 60)
        set(v) { root.put("focusBreakMin", v.coerceIn(1, 60)); save() }
    var focusKeepAwake: Boolean
        get() = root.optBoolean("focusKeepAwake", true)
        set(v) { root.put("focusKeepAwake", v); save() }
    var focusSound: Boolean
        get() = root.optBoolean("focusSound", true)
        set(v) { root.put("focusSound", v); save() }
    var focusNotify: Boolean
        get() = root.optBoolean("focusNotify", true)
        set(v) { root.put("focusNotify", v); save() }
    /** جلسات تركيز مكتملة في يوم معيّن (epochDay). */
    fun focusSessionsOn(day: Long): Int =
        root.optJSONObject("focusSessions")?.optInt(day.toString(), 0) ?: 0
    fun focusSessionsToday(): Int = focusSessionsOn(epochDayNow())
    fun focusSessionsTotal(): Int {
        val o = root.optJSONObject("focusSessions") ?: return 0
        var s = 0; o.keys().forEach { s += o.optInt(it, 0) }; return s
    }
    /** يسجّل جلسة تركيز مكتملة اليوم ويعيد عدد جلسات اليوم. */
    fun recordFocusSession(): Int {
        val today = epochDayNow()
        val o = root.optJSONObject("focusSessions") ?: JSONObject().also { root.put("focusSessions", it) }
        val n = o.optInt(today.toString(), 0) + 1
        o.put(today.toString(), n)
        // احتفظ بسنة واحدة تقريباً حتى لا يتضخم الملف.
        val stale = mutableListOf<String>()
        o.keys().forEach { k -> if ((k.toLongOrNull() ?: 0L) < today - 400) stale.add(k) }
        stale.forEach { o.remove(it) }
        save(); recordActivityToday()
        return n
    }

    // ---- study plan ----
    private fun taskTo(t: PlanTask) = JSONObject().apply {
        put("id", t.id); put("title", t.title); put("done", t.done); put("date", t.date)
        put("subject", t.subject); put("dueDay", t.dueDay); put("generated", t.generated)
    }
    fun planTasks(): List<PlanTask> {
        val a = arr("tasks")
        return (0 until a.length()).mapNotNull {
            try {
                val o = a.optJSONObject(it) ?: return@mapNotNull null
                PlanTask(
                    o.optString("id"), o.optString("title"), o.optBoolean("done"),
                    o.optLong("date"), o.optString("subject"),
                    o.optLong("dueDay", 0L), o.optBoolean("generated", false),
                )
            } catch (_: Throwable) { null }
        }.sortedWith(compareBy({ if (it.dueDay == 0L) Long.MAX_VALUE else it.dueDay }, { it.date }))
    }
    fun addTask(title: String) {
        val a = arr("tasks")
        a.put(taskTo(PlanTask(
            System.currentTimeMillis().toString(), title, false, System.currentTimeMillis(),
        ))); putArr("tasks", a)
    }
    fun toggleTask(id: String) {
        val a = arr("tasks")
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optString("id") == id) { o.put("done", !o.optBoolean("done")); break }
        }
        putArr("tasks", a)
    }
    fun deleteTask(id: String) {
        putArr("tasks", JSONArray(planTasks().filter { it.id != id }.map { taskTo(it) }))
    }
    /** يستبدل مهام الخطة المولّدة فقط؛ مهام الطالب اليدوية لا تُمسّ. */
    fun replaceGeneratedTasks(tasks: List<PlanTask>) {
        val manual = planTasks().filter { !it.generated }
        putArr("tasks", JSONArray((manual + tasks).map { taskTo(it) }))
    }
    /** مواد الخطة الذكية المختارة آخر مرة. */
    var planSubjects: List<String>
        get() {
            val a = root.optJSONArray("planSubjects") ?: return emptyList()
            return (0 until a.length()).mapNotNull {
                try { a.optString(it).takeIf { s -> s.isNotBlank() } } catch (_: Throwable) { null }
            }
        }
        set(v) { root.put("planSubjects", JSONArray(v)); save() }

    // ---- تذكير المذاكرة اليومي ----
    var reminderEnabled: Boolean
        get() = root.optBoolean("reminderEnabled", false)
        set(v) { root.put("reminderEnabled", v); save() }
    var reminderHour: Int
        get() = root.optInt("reminderHour", 17)
        set(v) { root.put("reminderHour", v.coerceIn(0, 23)); save() }
    var reminderMinute: Int
        get() = root.optInt("reminderMinute", 0)
        set(v) { root.put("reminderMinute", v.coerceIn(0, 59)); save() }
    /** آخر نسخة احتياطية سحابية ناجحة من هذا الجهاز (millis)؛ 0 = لا نسخة بعد. */
    var lastBackupAt: Long
        get() = root.optLong("lastBackupAt", 0L)
        set(v) { root.put("lastBackupAt", v); save() }

    // ---- notebook sources ----
    fun sourceIds(): Set<String> {
        val a = root.optJSONArray("sources") ?: return emptySet()
        return (0 until a.length()).mapNotNull {
            try { a.optString(it).takeIf { s -> s.isNotEmpty() } } catch (_: Throwable) { null }
        }.toSet()
    }
    fun setSource(fileId: String, selected: Boolean) {
        val set = sourceIds().toMutableSet()
        if (selected) set.add(fileId) else set.remove(fileId)
        root.put("sources", JSONArray(set)); save()
    }

    // ---- صندوق صادر المزامنة السحابية (أسئلة بانتظار الإرسال للأدمن) ----
    fun outbox(): List<JSONObject> {
        val a = root.optJSONArray("outbox") ?: return emptyList()
        return (0 until a.length()).mapNotNull {
            try { a.optJSONObject(it) } catch (_: Throwable) { null }
        }
    }
    fun addToOutbox(payload: JSONObject) {
        val a = arr("outbox"); a.put(payload); putArr("outbox", a)
    }
    fun replaceOutbox(items: List<JSONObject>) {
        putArr("outbox", JSONArray(items))
    }

    // ---- سؤال اليوم (إجابة واحدة في اليوم، نقاط مرة واحدة) ----
    fun dailyAnsweredDay(): Long = root.optLong("dailyQDay", -1L)
    fun dailyAnsweredChoice(): Int = root.optInt("dailyQChoice", -1)
    /** يسجّل إجابة اليوم؛ يعيد true إن كانت الأولى اليوم (تستحق النقاط). */
    fun recordDailyAnswer(choice: Int): Boolean {
        val today = epochDayNow()
        if (dailyAnsweredDay() == today) return false
        root.put("dailyQDay", today); root.put("dailyQChoice", choice); save()
        recordActivityToday()
        return true
    }

    // ---- مجموعات الأسئلة المولّدة المحفوظة (تدريب أوفلاين) ----
    fun generatedSets(): List<GeneratedSet> {
        val a = root.optJSONArray("genSets") ?: return emptyList()
        return (0 until a.length()).mapNotNull {
            try {
                val o = a.optJSONObject(it) ?: return@mapNotNull null
                val qs = o.optJSONArray("questions") ?: JSONArray()
                GeneratedSet(
                    id = o.optString("id"), grade = o.optString("grade"),
                    subject = o.optString("subject"), bookName = o.optString("bookName"),
                    difficulty = o.optString("difficulty"), date = o.optLong("date"),
                    questions = (0 until qs.length()).mapNotNull { i ->
                        try { qs.optJSONObject(i)?.let { q -> questionFrom(q) } }
                        catch (_: Throwable) { null }
                    },
                )
            } catch (_: Throwable) { null }
        }.filter { it.questions.isNotEmpty() }.sortedByDescending { it.date }
    }
    fun saveGeneratedSet(set: GeneratedSet) {
        val a = arr("genSets")
        a.put(JSONObject().apply {
            put("id", set.id); put("grade", set.grade); put("subject", set.subject)
            put("bookName", set.bookName); put("difficulty", set.difficulty)
            put("date", set.date)
            put("questions", JSONArray(set.questions.map { q -> questionTo(q) }))
        })
        // سقف 30 مجموعة: الأقدم تُحذف حتى لا يتضخم ملف الحالة.
        val kept = generatedSets().take(30)
        val b = JSONArray()
        kept.forEach { s ->
            b.put(JSONObject().apply {
                put("id", s.id); put("grade", s.grade); put("subject", s.subject)
                put("bookName", s.bookName); put("difficulty", s.difficulty)
                put("date", s.date)
                put("questions", JSONArray(s.questions.map { q -> questionTo(q) }))
            })
        }
        putArr("genSets", b)
    }
    fun deleteGeneratedSet(id: String) {
        val kept = generatedSets().filter { it.id != id }
        val b = JSONArray()
        kept.forEach { s ->
            b.put(JSONObject().apply {
                put("id", s.id); put("grade", s.grade); put("subject", s.subject)
                put("bookName", s.bookName); put("difficulty", s.difficulty)
                put("date", s.date)
                put("questions", JSONArray(s.questions.map { q -> questionTo(q) }))
            })
        }
        putArr("genSets", b)
    }

    // ---- مجموعات بطاقات الحفظ + التكرار المتباعد ----
    private fun cardTo(c: Flashcard) = JSONObject().apply {
        put("id", c.id); put("front", c.front); put("back", c.back)
        put("streak", c.streak); put("dueDay", c.dueDay)
    }
    private fun cardFrom(o: JSONObject) = Flashcard(
        id = o.optString("id"), front = o.optString("front"), back = o.optString("back"),
        streak = o.optInt("streak", 0), dueDay = o.optLong("dueDay", 0L),
    )
    private fun deckTo(d: FlashDeck) = JSONObject().apply {
        put("id", d.id); put("name", d.name); put("grade", d.grade)
        put("subject", d.subject); put("bookName", d.bookName)
        put("origin", d.origin); put("date", d.date)
        put("cards", JSONArray(d.cards.map { cardTo(it) }))
    }
    private fun deckFrom(o: JSONObject): FlashDeck {
        val cs = o.optJSONArray("cards") ?: JSONArray()
        return FlashDeck(
            id = o.optString("id"), name = o.optString("name"),
            grade = o.optString("grade"), subject = o.optString("subject"),
            bookName = o.optString("bookName"), origin = o.optString("origin", "manual"),
            date = o.optLong("date"),
            cards = (0 until cs.length()).mapNotNull { i ->
                try { cs.optJSONObject(i)?.let { cardFrom(it) } } catch (_: Throwable) { null }
            }.filter { it.front.isNotBlank() && it.back.isNotBlank() },
        )
    }
    /** كل المجموعات. لا بطاقات مدمجة (قرار أحمد): أي مجموعة عيّنة قديمة
     *  زُرعت بنسخة سابقة تُحذف من التخزين عند أول قراءة. */
    fun cardDecks(): List<FlashDeck> {
        val a = root.optJSONArray("cardDecks") ?: return emptyList()
        val all = (0 until a.length()).mapNotNull {
            try { a.optJSONObject(it)?.let { o -> deckFrom(o) } } catch (_: Throwable) { null }
        }
        val kept = all.filter { it.origin != "sample" && it.id != "sample-deck" }
        if (kept.size != all.size) {
            putArr("cardDecks", JSONArray(kept.map { deckTo(it) }))
        }
        return kept.filter { it.cards.isNotEmpty() }.sortedByDescending { it.date }
    }
    private fun writeDecks(decks: List<FlashDeck>) {
        // سقف 30 مجموعة: الأقدم تُحذف حتى لا يتضخم ملف الحالة.
        putArr("cardDecks", JSONArray(decks.take(30).map { deckTo(it) }))
    }
    fun saveCardDeck(deck: FlashDeck) {
        writeDecks(listOf(deck) + cardDecks().filter { it.id != deck.id })
    }
    fun deleteCardDeck(id: String) {
        writeDecks(cardDecks().filter { it.id != id })
    }
    /** تحديث حالة بطاقة واحدة (بعد «عرفتها»/«لسه») داخل مجموعتها. */
    fun updateCard(deckId: String, card: Flashcard) {
        val decks = cardDecks().map { d ->
            if (d.id != deckId) d
            else d.copy(cards = d.cards.map { if (it.id == card.id) card else it })
        }
        writeDecks(decks)
    }
    /** إعادة تسمية مجموعة وتحديث مادتها/صفها (مجموعات المستخدم قابلة للتحرير كاملة). */
    fun renameDeck(deckId: String, name: String, subject: String, grade: String) {
        writeDecks(cardDecks().map {
            if (it.id == deckId) it.copy(
                name = name.ifBlank { it.name }, subject = subject, grade = grade,
            ) else it
        })
    }
    fun addCardToDeck(deckId: String, card: Flashcard) {
        writeDecks(cardDecks().map {
            if (it.id == deckId) it.copy(cards = it.cards + card) else it
        })
    }
    fun deleteCard(deckId: String, cardId: String) {
        writeDecks(cardDecks().map {
            if (it.id == deckId) it.copy(cards = it.cards.filter { c -> c.id != cardId }) else it
        }.filter { it.cards.isNotEmpty() })
    }
    /** البطاقات المستحقة اليوم عبر كل المجموعات: (المجموعة، البطاقة). */
    fun dueCards(): List<Pair<FlashDeck, Flashcard>> {
        val today = epochDayNow()
        return cardDecks().flatMap { d ->
            d.cards.filter { it.dueDay <= today }.map { d to it }
        }
    }
    fun dueCardCount(): Int = dueCards().size

    // ---- المساعد الذكي (NotebookLM-style): تعليمات الطالب + ملاحظات + محادثات ----
    /** تعليمات الطالب الحالية لأسلوب إجابة الذكاء (تُرفق بكل طلب). */
    var aiInstructions: String
        get() = root.optString("aiInstructions", "")
        set(v) { root.put("aiInstructions", v.take(1000)); save() }
    /** تعليمات محفوظة كقوالب جاهزة يعيد الطالب استخدامها. */
    fun aiInstructionPresets(): List<String> {
        val a = root.optJSONArray("aiPresets") ?: return emptyList()
        return (0 until a.length()).mapNotNull {
            try { a.optString(it).takeIf { s -> s.isNotBlank() } } catch (_: Throwable) { null }
        }
    }
    fun addAiInstructionPreset(text: String) {
        val t = text.trim().take(1000)
        if (t.isBlank()) return
        val kept = (listOf(t) + aiInstructionPresets().filter { it != t }).take(12)
        root.put("aiPresets", JSONArray(kept)); save()
    }
    fun deleteAiInstructionPreset(text: String) {
        root.put("aiPresets", JSONArray(aiInstructionPresets().filter { it != text })); save()
    }

    private fun aiNoteTo(n: AiNote) = JSONObject().apply {
        put("id", n.id); put("title", n.title); put("body", n.body)
        put("date", n.date); put("sources", n.sources); put("kind", n.kind)
    }
    fun aiNotes(): List<AiNote> {
        val a = root.optJSONArray("aiNotes") ?: return emptyList()
        return (0 until a.length()).mapNotNull {
            try {
                val o = a.optJSONObject(it) ?: return@mapNotNull null
                AiNote(
                    id = o.optString("id"), title = o.optString("title"),
                    body = o.optString("body"), date = o.optLong("date"),
                    sources = o.optString("sources"), kind = o.optString("kind", "note"),
                )
            } catch (_: Throwable) { null }
        }.filter { it.body.isNotBlank() }.sortedByDescending { it.date }
    }
    fun saveAiNote(note: AiNote) {
        // سقف 100 ملاحظة: الأقدم تُحذف حتى لا يتضخم ملف الحالة.
        val kept = (listOf(note) + aiNotes().filter { it.id != note.id }).take(100)
        putArr("aiNotes", JSONArray(kept.map { aiNoteTo(it) }))
    }
    fun deleteAiNote(id: String) {
        putArr("aiNotes", JSONArray(aiNotes().filter { it.id != id }.map { aiNoteTo(it) }))
    }

    private fun aiChatTo(c: AiChat) = JSONObject().apply {
        put("id", c.id); put("title", c.title); put("date", c.date)
        put("sources", c.sources)
        put("messages", JSONArray(c.messages.map { m ->
            JSONObject().apply { put("role", m.role); put("text", m.text) }
        }))
    }
    fun aiChats(): List<AiChat> {
        val a = root.optJSONArray("aiChats") ?: return emptyList()
        return (0 until a.length()).mapNotNull {
            try {
                val o = a.optJSONObject(it) ?: return@mapNotNull null
                val ms = o.optJSONArray("messages") ?: JSONArray()
                AiChat(
                    id = o.optString("id"), title = o.optString("title"),
                    date = o.optLong("date"), sources = o.optString("sources"),
                    messages = (0 until ms.length()).mapNotNull { i ->
                        try {
                            val m = ms.optJSONObject(i) ?: return@mapNotNull null
                            AiChatMessage(m.optString("role", "user"), m.optString("text"))
                        } catch (_: Throwable) { null }
                    }.filter { it.text.isNotBlank() },
                )
            } catch (_: Throwable) { null }
        }.filter { it.messages.isNotEmpty() }.sortedByDescending { it.date }
    }
    fun saveAiChat(chat: AiChat) {
        // سقف 20 محادثة و60 رسالة للمحادثة حتى لا يتضخم ملف الحالة.
        val trimmed = chat.copy(messages = chat.messages.takeLast(60))
        val kept = (listOf(trimmed) + aiChats().filter { it.id != chat.id }).take(20)
        putArr("aiChats", JSONArray(kept.map { aiChatTo(it) }))
    }
    fun deleteAiChat(id: String) {
        putArr("aiChats", JSONArray(aiChats().filter { it.id != id }.map { aiChatTo(it) }))
    }

    // ---- النسخ الاحتياطي السحابي: تصدير/استيراد تقدم الطالب فقط ----
    // مفاتيح التقدم والبطاقات والملاحظات والخطة والنقاط. لا مفاتيح
    // إخفاء/محتوى جديد/صندوق صادر/إشعارات — تلك خاصة بالجهاز والمزامنة.
    private val backupKeys = listOf(
        "points", "dailyGoal", "examDate", "activityDays",
        "studentStage", "studentGrade",
        "lastPage", "lastReadAt", "maxPage", "pageCount",
        "bookmarks", "notes", "readPages", "readDay", "readToday",
        "questions", "qa", "exams", "tasks", "planSubjects",
        "reminderEnabled", "reminderHour", "reminderMinute",
        "sources", "dailyQDay", "dailyQChoice",
        "genSets", "cardDecks", "topicStats",
        "focusWorkMin", "focusBreakMin", "focusKeepAwake", "focusSound",
        "focusNotify", "focusSessions",
        "aiInstructions", "aiPresets", "aiNotes", "aiChats",
    )

    fun exportState(): JSONObject {
        val out = JSONObject()
        out.put("_backupVersion", 1)
        out.put("_exportedAt", System.currentTimeMillis())
        for (k in backupKeys) {
            if (root.has(k)) out.put(k, root.opt(k))
        }
        return out
    }

    /** يستبدل مفاتيح التقدم بما في النسخة؛ بقية حالة الجهاز لا تُمسّ. */
    fun importState(state: JSONObject) {
        for (k in backupKeys) {
            if (state.has(k) && !state.isNull(k)) root.put(k, state.opt(k))
        }
        save()
    }

    fun badges(): List<String> {
        val b = mutableListOf<String>()
        if (totalReadPages() >= 10) b.add("قارئ مثابر")
        if (examHistory().any { it.total > 0 && it.score == it.total }) b.add("علامة كاملة")
        if (points >= 100) b.add("جامع النقاط")
        if (planTasks().count { it.done } >= 5) b.add("منظم ممتاز")
        return b
    }
}
