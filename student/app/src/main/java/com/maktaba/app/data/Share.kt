package com.maktaba.app.data

import android.content.Context
import android.content.Intent

/**
 * مشاركة واتساب: نص جاهز فيه رابط تنزيل التطبيق دائماً (دعاية مجانية
 * من طالب لطالب). يفتح واتساب مباشرة إن كان مثبّتاً، وإلا قائمة
 * المشاركة العامة — لا يتعطل أبداً لغياب واتساب.
 */
object Share {
    const val APP_LINK =
        "https://github.com/Ahmed67669596/maktaba-alruwad/releases/download/v2.5.1/Maktaba-Alruwad-v2.5.1.apk"

    fun whatsapp(context: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        try {
            val wa = Intent(send).setPackage("com.whatsapp")
            context.startActivity(wa)
        } catch (_: Throwable) {
            try {
                context.startActivity(Intent.createChooser(send, "مشاركة عبر"))
            } catch (_: Throwable) { }
        }
    }

    fun app(context: Context) = whatsapp(
        context,
        "📚 مكتبة الروّاد — كتب ومذكرات وامتحانات وحلول لكل المراحل، " +
            "و59 اختباراً داخل التطبيق، ويشتغل بدون نت بعد التنزيل.\n" +
            "نزّله من هنا:\n$APP_LINK",
    )

    fun file(context: Context, file: LibFile) {
        val link = file.webViewLink.ifBlank { file.downloadUrl }
        whatsapp(
            context,
            "📄 ${file.displayName}\n${file.subject} · ${file.grade} · ${file.typeLabel}\n" +
                "رابط الملف:\n$link\n\n" +
                "من تطبيق مكتبة الروّاد — نزّله من هنا:\n$APP_LINK",
        )
    }

    fun question(context: Context, q: Question) {
        val opts = q.options.mapIndexed { i, o -> "${i + 1}. $o" }.joinToString("\n")
        whatsapp(
            context,
            "❓ سؤال ${q.subject}:\n${q.text}\n$opts\n\n" +
                "جرّب تجاوب — والإجابة وشرحها في مكتبة الروّاد:\n$APP_LINK",
        )
    }

    fun result(context: Context, title: String, score: Int, total: Int) {
        val pct = if (total > 0) score * 100 / total else 0
        whatsapp(
            context,
            "🎉 نتيجتي في «$title»: $score من $total ($pct٪)\n" +
                "اختبر نفسك أنت كمان في مكتبة الروّاد:\n$APP_LINK",
        )
    }
}
