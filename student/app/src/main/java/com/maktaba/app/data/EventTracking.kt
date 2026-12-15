package com.maktaba.app.data

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * عدّادات مجهولة للأدمن (أكثر الملفات تنزيلاً / أكثر المواد بحثاً)
 * عبر RPC maktaba_track_event — عدّاد مجمّع على الخادم فقط.
 *
 * الخصوصية: لا معرّف جهاز ولا مستخدم ولا نص بحث خام يغادر الجهاز.
 * البحث يُرسَل بمواد أول النتائج فقط (اسم المادة)، والتنزيل بمعرّف
 * الملف وعنوانه ومادته — وهي بيانات الفهرس العامة نفسها.
 *
 * فشل صامت تماماً: قبل تطبيق ترحيل admin-plus (404) أو بلا إنترنت
 * لا يحدث شيء، ولا يُحجب التنزيل/البحث ولا يفشل بسببه أبداً
 * (خيط خلفي + مهلة قصيرة + تجاهل النتيجة).
 */
object EventTracking {
    // منع تكرار نفس البحث (نفس النص + نفس المواد) داخل الجلسة الواحدة.
    // يُحفظ هاش فقط في الذاكرة، لا يُرسَل ولا يُخزَّن على القرص.
    private val seenSearches = mutableSetOf<String>()

    /** تنزيل حقيقي اكتمل للتو (لا يُستدعى للملف المنزّل أصلاً/الفاشل). */
    fun trackDownload(context: Context, file: LibFile) {
        sendAsync(
            context, listOf(
                Triple("download", file.id, file.displayName to file.subject)
            )
        )
    }

    /**
     * بحث أعاد نتائج: عدّ مرة واحدة لكل مادة مميزة بين أول النتائج.
     * [query] يُستخدم محلياً فقط لمنع التكرار (هاش في الذاكرة) ولا يُرسَل.
     */
    fun trackSearch(context: Context, query: String, subjects: List<String>) {
        val distinct = subjects.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (distinct.isEmpty()) return
        val token = sha256(query.trim().lowercase() + "|" + distinct.joinToString("|"))
        synchronized(seenSearches) {
            if (!seenSearches.add(token)) return
        }
        sendAsync(context, distinct.map { Triple("search", it, it to it) })
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun sendAsync(
        context: Context,
        events: List<Triple<String, String, Pair<String, String>>>,
    ) {
        if (events.isEmpty()) return
        val appCtx = context.applicationContext
        Thread {
            try {
                val cfg = CloudSync.loadConfig(appCtx)
                if (!cfg.enabled) return@Thread
                for ((kind, key, labelSubject) in events) {
                    val payload = JSONObject().apply {
                        put("p_kind", kind)
                        put("p_key", key)
                        put("p_label", labelSubject.first)
                        put("p_subject", labelSubject.second)
                    }
                    var conn: HttpURLConnection? = null
                    try {
                        conn = URL(cfg.url + "/rest/v1/rpc/maktaba_track_event")
                            .openConnection() as HttpURLConnection
                        conn.requestMethod = "POST"
                        conn.connectTimeout = 4_000
                        conn.readTimeout = 4_000
                        conn.setRequestProperty("apikey", cfg.anonKey)
                        conn.setRequestProperty("Authorization", "Bearer ${cfg.anonKey}")
                        conn.setRequestProperty("Content-Type", "application/json")
                        conn.doOutput = true
                        conn.outputStream.use {
                            it.write(payload.toString().toByteArray(Charsets.UTF_8))
                        }
                        conn.responseCode // إتمام الطلب فقط؛ 404 قبل الترحيل يُتجاهل
                    } catch (_: Throwable) {
                        // صامت: العدّادات لا تكسر التطبيق أبداً.
                    } finally {
                        try { conn?.disconnect() } catch (_: Throwable) { }
                    }
                }
            } catch (_: Throwable) {
                // صامت.
            }
        }.start()
    }
}
