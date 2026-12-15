package com.maktaba.app.data

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * نبضة استخدام مجهولة الهوية: عند فتح التطبيق (مرة واحدة لكل عملية)
 * يُرسَل معرّف عشوائي (UUID) مولّد على الجهاز + إصدار التطبيق إلى RPC
 * maktaba_ping في Supabase، ليظهر في لوحة الأدمن: إجمالي المستخدمين
 * والنشطون اليوم والجدد. لا اسم ولا رقم ولا أي بيانات شخصية.
 *
 * فشل صامت تماماً: قبل تطبيق ترحيل الإحصائيات في Supabase (أو بلا
 * إنترنت) لا يحدث شيء ولا يتأثر التطبيق إطلاقاً.
 */
object UsagePing {
    private val sent = AtomicBoolean(false)

    fun pingAsync(context: Context) {
        if (!sent.compareAndSet(false, true)) return
        val appCtx = context.applicationContext
        Thread {
            try {
                val cfg = CloudSync.loadConfig(appCtx)
                if (!cfg.enabled) return@Thread
                val prefs = appCtx.getSharedPreferences("maktaba_usage", Context.MODE_PRIVATE)
                var deviceId = prefs.getString("device_id", null)
                if (deviceId.isNullOrBlank() || deviceId.length !in 8..64) {
                    deviceId = UUID.randomUUID().toString()
                    prefs.edit().putString("device_id", deviceId).apply()
                }
                val version = try {
                    @Suppress("DEPRECATION")
                    appCtx.packageManager.getPackageInfo(appCtx.packageName, 0).versionName ?: ""
                } catch (_: Throwable) { "" }
                val payload = JSONObject().apply {
                    put("p_device_id", deviceId)
                    put("p_app_version", version)
                }
                var conn: HttpURLConnection? = null
                try {
                    conn = URL(cfg.url + "/rest/v1/rpc/maktaba_ping")
                        .openConnection() as HttpURLConnection
                    conn.requestMethod = "POST"
                    conn.connectTimeout = 8_000
                    conn.readTimeout = 8_000
                    conn.setRequestProperty("apikey", cfg.anonKey)
                    conn.setRequestProperty("Authorization", "Bearer ${cfg.anonKey}")
                    conn.setRequestProperty("Content-Type", "application/json")
                    conn.doOutput = true
                    conn.outputStream.use {
                        it.write(payload.toString().toByteArray(Charsets.UTF_8))
                    }
                    conn.responseCode // إتمام الطلب فقط؛ النتيجة لا تهم
                } finally {
                    try { conn?.disconnect() } catch (_: Throwable) { }
                }
            } catch (_: Throwable) {
                // صامت: الإحصائيات لا تكسر التطبيق أبداً.
            }
        }.start()
    }
}
