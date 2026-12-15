package com.maktaba.app.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat

/**
 * خطة مذاكرة ذكية + تذكير يومي محلي.
 *
 * المولّد يوزّع جلسات المواد التي اختارها الطالب على الأيام الباقية
 * حتى الامتحان، بوزن أكبر للمواد الضعيفة (دقة أقل في محاكاة الامتحان
 * و«اختبر نفسك»)، وآخر يومين مراجعة شاملة وامتحان تجريبي. المهام
 * المولّدة موسومة في Store فتُستبدل عند إعادة التوليد ولا تمسّ مهام
 * الطالب اليدوية.
 *
 * التذكير منبّه محلي غير دقيق (setInexactRepeating) في الوقت الذي
 * يختاره الطالب — بلا إذن منبّهات دقيقة وبلا خادم، ويُعاد ضبطه بعد
 * إعادة تشغيل الجهاز.
 */
object StudyPlan {

    private val sessionKinds = listOf(
        "درس جديد من الكتاب", "مراجعة + بطاقات حفظ",
        "حل امتحانات سابقة", "مراجعة أخطاء + أسئلة",
    )

    /** وزن المادة: الضعيفة تأخذ جلسات أكثر. لا بيانات = وزن متوسط. */
    fun weightOf(store: Store, subject: String): Double {
        val acc = store.subjectAccuracy()[subject] ?: return 1.5
        return when {
            acc < 0.5 -> 3.0
            acc < 0.7 -> 2.0
            acc < 0.85 -> 1.3
            else -> 0.8
        }
    }

    /**
     * يولّد الخطة ويحفظها مهامّ يومية في Store. يعيد عدد المهام، أو
     * صفراً إن لم تُختر مواد. examDateMillis=0 يعني خطة أسبوعين افتراضية.
     */
    fun generate(store: Store, subjects: List<String>, examDateMillis: Long): Int {
        val chosen = subjects.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (chosen.isEmpty()) return 0
        val today = epochDayNow()
        val examDay = if (examDateMillis > 0) Math.floorDiv(examDateMillis, 86_400_000L)
            else today + 14
        // أيام المذاكرة: من اليوم حتى قبل الامتحان بيوم (يوم الامتحان نفسه راحة/مراجعة خفيفة).
        val studyDays = (examDay - today).toInt().coerceIn(1, 60)
        val sessionsPerDay = when {
            chosen.size <= 3 -> 2
            chosen.size <= 6 -> 3
            else -> 4
        }
        // قائمة مرجّحة: كل مادة تتكرر بقدر وزنها، ثم توزيع دائري حتى لا
        // تتجمع جلسات المادة الواحدة في يوم واحد قدر الإمكان.
        val weighted = mutableListOf<String>()
        for (s in chosen.sortedByDescending { weightOf(store, it) }) {
            val reps = (weightOf(store, s) * 2).toInt().coerceIn(1, 6)
            repeat(reps) { weighted.add(s) }
        }
        val tasks = mutableListOf<PlanTask>()
        var cursor = 0
        val sessionCount = mutableMapOf<String, Int>()
        for (d in 0 until studyDays) {
            val day = today + d
            val isLastTwo = examDateMillis > 0 && d >= studyDays - 2 && studyDays >= 4
            if (isLastTwo && d == studyDays - 2) {
                tasks.add(PlanTask(
                    id = "gen-$day-review", title = "مراجعة شاملة لكل المواد",
                    done = false, date = System.currentTimeMillis(),
                    subject = "", dueDay = day, generated = true,
                ))
                continue
            }
            if (isLastTwo && d == studyDays - 1) {
                tasks.add(PlanTask(
                    id = "gen-$day-mock", title = "امتحان تجريبي كامل + مراجعة الأخطاء",
                    done = false, date = System.currentTimeMillis(),
                    subject = "", dueDay = day, generated = true,
                ))
                continue
            }
            val usedToday = mutableSetOf<String>()
            repeat(sessionsPerDay) {
                var subject = weighted[cursor % weighted.size]
                var guard = 0
                while (subject in usedToday && guard < weighted.size) {
                    cursor++; guard++
                    subject = weighted[cursor % weighted.size]
                }
                cursor++
                usedToday.add(subject)
                val n = (sessionCount[subject] ?: 0) + 1
                sessionCount[subject] = n
                val kind = sessionKinds[(n - 1) % sessionKinds.size]
                val weakMark = if (weightOf(store, subject) >= 2.0) " (مادة تحتاج تركيز)" else ""
                tasks.add(PlanTask(
                    id = "gen-$day-$subject-$n",
                    title = "مذاكرة $subject — $kind$weakMark",
                    done = false, date = System.currentTimeMillis(),
                    subject = subject, dueDay = day, generated = true,
                ))
            }
            if (tasks.size >= 180) break
        }
        store.replaceGeneratedTasks(tasks)
        store.planSubjects = chosen
        return tasks.size
    }

    // ---------------- التذكير اليومي ----------------

    private const val CHANNEL_ID = "study_reminders"
    private const val REQUEST_CODE = 7301

    fun syncReminder(context: Context, store: Store) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pending = reminderPendingIntent(context)
        try {
            if (!store.reminderEnabled) {
                alarm.cancel(pending)
                return
            }
            val cal = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, store.reminderHour)
                set(java.util.Calendar.MINUTE, store.reminderMinute)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) {
                    add(java.util.Calendar.DAY_OF_YEAR, 1)
                }
            }
            alarm.setInexactRepeating(
                AlarmManager.RTC_WAKEUP, cal.timeInMillis,
                AlarmManager.INTERVAL_DAY, pending,
            )
        } catch (_: Throwable) { }
    }

    private fun reminderPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, StudyReminderReceiver::class.java)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags)
    }

    fun postReminder(context: Context) {
        try {
            val store = Store(context)
            if (!store.reminderEnabled) return
            val today = epochDayNow()
            val due = store.planTasks().filter { !it.done && it.dueDay in 1..today }
            val title = "وقت المذاكرة 📚"
            val body = when {
                due.isEmpty() -> "افتح خطتك وابدأ جلسة اليوم — خطوة صغيرة كل يوم تصنع الفرق."
                due.size == 1 -> "مهمة اليوم: ${due.first().title}"
                else -> "عندك ${due.size} مهام مستحقة — أولها: ${due.first().title}"
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE)
                as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID, "تذكير المذاكرة",
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply { description = "تذكير يومي بمهام خطة المذاكرة" }
                )
            }
            val open = Intent(context, com.maktaba.app.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(com.maktaba.app.MainActivity.EXTRA_OPEN_ROUTE, "plan")
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
            val content = PendingIntent.getActivity(context, REQUEST_CODE + 1, open, flags)
            val largeIcon = try {
                android.graphics.BitmapFactory.decodeResource(
                    context.resources, com.maktaba.app.R.drawable.logo_brand)
            } catch (_: Throwable) { null }
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(com.maktaba.app.R.drawable.ic_notification)
                .apply { if (largeIcon != null) setLargeIcon(largeIcon) }
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(content)
                .setAutoCancel(true)
                .build()
            nm.notify(REQUEST_CODE, notif)
        } catch (_: Throwable) { }
    }
}

/** يستقبل منبّه التذكير اليومي ويعرض الإشعار. */
class StudyReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        StudyPlan.postReminder(context)
    }
}

/** بعد إعادة تشغيل الجهاز: إعادة ضبط التذكير إن كان مفعّلاً. */
class StudyBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        try {
            if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
                StudyPlan.syncReminder(context, Store(context))
            }
        } catch (_: Throwable) { }
    }
}
