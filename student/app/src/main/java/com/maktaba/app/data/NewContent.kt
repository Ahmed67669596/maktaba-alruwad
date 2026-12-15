package com.maktaba.app.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.maktaba.app.MainActivity
import com.maktaba.app.R
import org.json.JSONArray

/**
 * إشعارات محتوى جديد — فحص عند فتح التطبيق (بديل/مكمّل للإشعارات
 * الفورية FCM في push/Push.kt، ويعمل حتى بدون خدمات Google Play).
 *
 * بعد كل مزامنة سحابية ناجحة نقارن معرّفات الكتب/الأقسام/الأسئلة
 * المعتمدة بلقطة آخر مزامنة محفوظة في Store. أول مزامنة ناجحة تحفظ
 * اللقطة بصمت (لا إزعاج بمحتوى موجود أصلاً). بعدها أي معرّف جديد
 * فعلاً = شارة «جديد» في المكتبة + عدّاد على تبويب المكتبة + إشعار
 * نظام محلي (إن كان المفتاح مفعّلاً والإذن ممنوحاً). الضغط على
 * الإشعار يفتح التطبيق على المكتبة.
 */
object NewContent {
    private const val CHANNEL_ID = "new_content"
    private const val NOTIF_ID = 4201

    /** إشعار معلّق بانتظار منح الإذن (تطلبه الواجهة عند أول محتوى جديد). */
    @Volatile var pendingTitle: String? = null
        private set
    @Volatile var pendingBody: String? = null
        private set
    /** عدد عناصر جديدة في آخر مزامنة (0 = لا جديد) — لطلب الإذن في وقته. */
    @Volatile var lastNewCount: Int = 0
        private set

    /**
     * يُستدعى بعد مزامنة سحابية ناجحة فقط. يعيد عدد العناصر الجديدة.
     * لا يرمي أبداً: الإشعارات تحسين اختياري لا يكسر المزامنة.
     */
    fun onSyncSuccess(
        context: Context,
        store: Store,
        sections: JSONArray,
        books: JSONArray,
        questions: JSONArray,
        announcements: JSONArray? = null,
    ): Int {
        return try {
            val bookTitles = linkedMapOf<String, String>() // driveId -> title
            for (i in 0 until books.length()) {
                val o = books.optJSONObject(i) ?: continue
                val driveId = o.optString("drive_file_id").trim()
                    .ifBlank { o.optString("file_id").trim() }
                val title = o.optString("title").trim().ifBlank { o.optString("name").trim() }
                if (driveId.isNotBlank() && title.isNotBlank()) bookTitles[driveId] = title
            }
            val sectionNames = linkedMapOf<String, String>()
            for (i in 0 until sections.length()) {
                val o = sections.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val name = o.optString("name").trim()
                if (id.isNotBlank() && name.isNotBlank()) sectionNames[id] = name
            }
            val questionIds = mutableSetOf<String>()
            for (i in 0 until questions.length()) {
                val o = questions.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                if (id.isNotBlank()) questionIds.add(id)
            }

            // الإعلانات الفعّالة: id -> عنوان. null = تعذّر جلبها (قبل
            // الترحيل مثلاً) فتُحفظ مفاتيحها القديمة ولا يُحتسب جديد.
            val announcementTitles = linkedMapOf<String, String>()
            if (announcements != null) {
                for (i in 0 until announcements.length()) {
                    val o = announcements.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val title = o.optString("title").trim()
                    // إعلان مستهدف لمرحلة/صف آخرين لا يدخل الشارة
                    // ولا الإشعار المحلي. بلا أعمدة استهداف (قبل
                    // ترحيل admin-v19) القيم فارغة = للجميع كما كان.
                    val targeted = Targeting.matches(
                        o.optString("target_stage").trim().takeIf { it != "null" } ?: "",
                        o.optString("target_grade").trim().takeIf { it != "null" } ?: "",
                        store.studentStage, store.studentGrade,
                    )
                    if (id.isNotBlank() && title.isNotBlank() &&
                        o.optBoolean("active", true) && targeted) {
                        announcementTitles[id] = title
                    }
                }
            }

            val current = mutableSetOf<String>()
            bookTitles.keys.forEach { current.add("b:$it") }
            sectionNames.keys.forEach { current.add("s:$it") }
            questionIds.forEach { current.add("q:$it") }
            if (announcements != null) {
                announcementTitles.keys.forEach { current.add("a:$it") }
            } else {
                current.addAll(store.cloudSeenIds().filter { it.startsWith("a:") })
            }

            if (!store.cloudSnapshotReady) {
                // أول مزامنة: لقطة صامتة، لا إشعار بمحتوى موجود أصلاً.
                store.setCloudSeenIds(current)
                store.cloudSnapshotReady = true
                store.pruneUnseenNew(bookTitles.keys)
                if (announcements != null) {
                    store.pruneUnseenAnnouncements(announcementTitles.keys)
                }
                lastNewCount = 0
                return 0
            }

            // مصالحة الفقاعة في كل مزامنة ناجحة (حتى بلا جديد): ما حذفه
            // الأدمن — كتاباً أو إعلاناً — يزول من العدّاد فوراً ولا يعلق.
            store.pruneUnseenNew(bookTitles.keys)
            if (announcements != null) {
                store.pruneUnseenAnnouncements(announcementTitles.keys)
            }

            val seen = store.cloudSeenIds()
            val newBooks = bookTitles.filterKeys { "b:$it" !in seen }
            val newSections = sectionNames.filterKeys { "s:$it" !in seen }
            val newQuestions = questionIds.filter { "q:$it" !in seen }
            val newAnnouncements = announcementTitles.filterKeys { "a:$it" !in seen }
            store.setCloudSeenIds(current)

            val total = newBooks.size + newSections.size + newQuestions.size + newAnnouncements.size
            lastNewCount = total
            if (total == 0) return 0

            // شارة داخل التطبيق: عدّاد الفقاعة + «جديد» على الكتب.
            // الإعلانات الجديدة تدخل العدّاد وتزول عند إخفائها من البطاقة
            // أو حذف الأدمن لها (المصالحة فوق).
            if (newBooks.isNotEmpty()) {
                store.addUnseenNew(newBooks.keys)
                newBooks.keys.forEach { store.setNew(it, true) }
            }
            if (newAnnouncements.isNotEmpty()) {
                store.addUnseenAnnouncements(newAnnouncements.keys)
            }

            val (title, body) = composeText(
                newBooks.values.toList(), newSections.values.toList(),
                newQuestions.size, newAnnouncements.values.toList(),
            )
            if (store.notifyNewContent) {
                if (hasPermission(context)) {
                    postNotification(context, title, body)
                    pendingTitle = null; pendingBody = null
                } else {
                    // الواجهة تطلب الإذن الآن (أول محتوى جديد) ثم تنشر المعلّق.
                    pendingTitle = title; pendingBody = body
                }
            }
            total
        } catch (_: Throwable) {
            0
        }
    }

    private fun composeText(
        books: List<String>, sections: List<String>, questions: Int,
        announcements: List<String> = emptyList(),
    ): Pair<String, String> {
        val parts = mutableListOf<String>()
        if (announcements.isNotEmpty()) parts.addAll(announcements.take(3))
        if (books.isNotEmpty()) parts.add(books.take(3).joinToString("، "))
        if (sections.isNotEmpty()) parts.add("قسم جديد: " + sections.joinToString("، "))
        if (questions > 0) parts.add("$questions سؤال معتمد جديد في بنك الأسئلة")
        val title = when {
            announcements.isNotEmpty() -> "إعلان جديد"
            books.size == 1 -> "كتاب جديد في المكتبة"
            books.size > 1 -> "${books.size} كتب جديدة وصلت"
            sections.isNotEmpty() -> "قسم جديد في المكتبة"
            else -> "محتوى جديد في المكتبة"
        }
        return title to parts.joinToString("\n")
    }

    fun hasPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** ينشر الإشعار المعلّق بعد منح الإذن (إن وُجد). */
    fun postPending(context: Context) {
        val t = pendingTitle ?: return
        val b = pendingBody ?: ""
        pendingTitle = null; pendingBody = null
        postNotification(context, t, b)
    }

    fun postNotification(
        context: Context, title: String, body: String,
        route: String = "library", notifId: Int = NOTIF_ID,
    ) {
        try {
            if (!hasPermission(context)) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                val channel = NotificationChannel(
                    CHANNEL_ID, "محتوى جديد", NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "تنبيه عند إضافة كتب أو أقسام أو أسئلة أو إعلانات جديدة للمكتبة" }
                nm.createNotificationChannel(channel)
            }
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_ROUTE, route)
            }
            val pi = PendingIntent.getActivity(
                context, notifId, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val largeIcon = try {
                android.graphics.BitmapFactory.decodeResource(
                    context.resources, R.drawable.logo_brand)
            } catch (_: Throwable) { null }
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                // أيقونة صغيرة أحادية من الشعار الجديد + الشعار كاملاً كبيراً.
                .setSmallIcon(R.drawable.ic_notification)
                .apply { if (largeIcon != null) setLargeIcon(largeIcon) }
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            nm.notify(notifId, notif)
        } catch (_: Throwable) {
            // الإشعار اختياري؛ فشله لا يؤثر على التطبيق.
        }
    }
}
