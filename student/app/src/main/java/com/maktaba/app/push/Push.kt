package com.maktaba.app.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging

/**
 * إشعارات فورية (FCM Push) — موضوع «announcements» العام + مواضيع
 * مستهدفة حسب مرحلة الطالب وصفه (انظر data/Targeting.kt).
 *
 * التهيئة يدوية بالكامل (بدون إضافة google-services ولا google-services.json):
 * قيم FirebaseOptions من مشروع Firebase «maktaba-alruwad» — انظر
 * ~/workspace/maktaba-cloud/firebase-config.md. مفتاح apiKey هنا معرّف
 * عميل عام يخرج داخل أي APK أندرويد عادياً، وليس سراً؛ مفتاح حساب
 * الخدمة الخاص بالإرسال يعيش فقط كسرّ FCM_SERVICE_ACCOUNT في Supabase.
 *
 * أي فشل (لا خدمات Google Play، خطأ تهيئة…) صامت تماماً: الإشعارات
 * الفورية تحسين اختياري، وفحص المحتوى الجديد عند فتح التطبيق
 * (NewContent) يبقى البديل العامل دائماً. لا يرمي أي دالة هنا أبداً.
 */
object Push {
    const val TOPIC = "announcements"

    // إعدادات Firebase — المكان الوحيد لهذه القيم في التطبيق.
    private const val API_KEY = "AIzaSyAl2JC_ZzxecSqXBpjyOX5PJVBeQhXRjGM"
    private const val APPLICATION_ID = "1:654581894733:android:6c50a39ddfb225a3ea1604"
    private const val PROJECT_ID = "maktaba-alruwad"
    private const val SENDER_ID = "654581894733"
    private const val STORAGE_BUCKET = "maktaba-alruwad.firebasestorage.app"

    @Volatile
    private var ready = false

    /** تهيئة FirebaseApp الافتراضي مرة واحدة؛ آمنة من أي خيط/عملية. */
    fun init(context: Context) {
        if (ready) return
        try {
            val appContext = context.applicationContext
            if (FirebaseApp.getApps(appContext).isEmpty()) {
                val options = FirebaseOptions.Builder()
                    .setApiKey(API_KEY)
                    .setApplicationId(APPLICATION_ID)
                    .setProjectId(PROJECT_ID)
                    .setGcmSenderId(SENDER_ID)
                    .setStorageBucket(STORAGE_BUCKET)
                    .build()
                FirebaseApp.initializeApp(appContext, options)
            }
            ready = true
        } catch (_: Throwable) {
            // بدون Push يبقى التطبيق كاملاً؛ فحص الفتح في NewContent يكفي.
            ready = false
        }
    }

    /**
     * مزامنة الاشتراك مع مفتاح الإشعارات في «المزيد» ومرحلة/صف الطالب:
     * مفعّل = اشتراك في «announcements» العام + موضوع مرحلته
     * (stage_primary/middle/secondary) وموضوع صفه
     * (grade_p1..p6/m1..m3/s1..s3)، وإلغاء اشتراك كل المواضيع
     * المستهدفة الأخرى (الصف/المرحلة القديمة عند التغيير).
     * موقوف = إلغاء اشتراك الكل. يُستدعى عند بدء التشغيل وعند
     * تغيير المفتاح أو الصف وتجديد التوكن. أي فشل صامت.
     */
    fun syncSubscription(
        context: Context,
        enabled: Boolean,
        studentStage: String = "",
        studentGrade: String = "",
    ) {
        init(context)
        if (!ready) return
        try {
            val messaging = FirebaseMessaging.getInstance()
            val mine = com.maktaba.app.data.Targeting
                .topicsFor(studentStage, studentGrade).toSet()
            val allTargeted = com.maktaba.app.data.Targeting.ALL_STAGE_TOPICS +
                com.maktaba.app.data.Targeting.ALL_GRADE_TOPICS
            if (enabled) {
                messaging.subscribeToTopic(TOPIC)
                for (t in allTargeted) {
                    if (t in mine) messaging.subscribeToTopic(t)
                    else messaging.unsubscribeFromTopic(t)
                }
            } else {
                messaging.unsubscribeFromTopic(TOPIC)
                for (t in allTargeted) messaging.unsubscribeFromTopic(t)
            }
        } catch (_: Throwable) {
            // صامت: الاشتراك يُعاد عند فتح التطبيق التالي.
        }
    }
}
