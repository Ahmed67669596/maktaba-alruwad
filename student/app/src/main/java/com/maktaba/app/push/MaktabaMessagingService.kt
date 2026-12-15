package com.maktaba.app.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.maktaba.app.data.NewContent
import com.maktaba.app.data.Store

/**
 * استقبال إشعارات FCM الفورية (موضوع «announcements»).
 *
 * - التطبيق في الخلفية/مقفول: يعرض النظام إشعار notification تلقائياً
 *   بأيقونة/قناة الـ Manifest الافتراضية، والضغط يفتح التطبيق ومعه
 *   data.type في الـ Intent (يقرأه MainActivity).
 * - التطبيق في المقدمة: لا يعرض النظام شيئاً، فنعرض الإشعار بأنفسنا
 *   عبر قناة «محتوى جديد» نفسها.
 * يحترم مفتاح الإشعارات في «المزيد» حتى لو وصلت رسالة بعد إيقافه
 * (سباق إلغاء الاشتراك). لا يرمي أبداً.
 */
class MaktabaMessagingService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        try {
            Push.init(this)
            val title = message.notification?.title?.trim()
                ?: message.data["title"]?.trim()
                ?: return
            val body = message.notification?.body?.trim()
                ?: message.data["body"]?.trim()
                ?: ""
            if (title.isBlank()) return
            val store = Store(this)
            if (!store.notifyNewContent) return
            // إشعار مستهدف لمرحلة/صف آخرين (لو وصل رغم الاشتراكات،
            // كرسالة عامة تحمل target_*) لا يُعرض لهذا الطالب.
            val targetStage = message.data["target_stage"] ?: ""
            val targetGrade = message.data["target_grade"] ?: ""
            if (!com.maktaba.app.data.Targeting.matches(
                    targetStage, targetGrade, store.studentStage, store.studentGrade)
            ) return
            val route = if (message.data["type"] == "book") "library" else "home"
            NewContent.postNotification(this, title, body, route, PUSH_NOTIF_ID)
        } catch (_: Throwable) {
            // الإشعار اختياري؛ فشله لا يؤثر على التطبيق.
        }
    }

    override fun onNewToken(token: String) {
        try {
            // توكن جديد = إعادة تأكيد الاشتراك حسب مفتاح الإشعارات.
            val st = Store(this)
            Push.syncSubscription(this, st.notifyNewContent, st.studentStage, st.studentGrade)
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val PUSH_NOTIF_ID = 4202
    }
}
