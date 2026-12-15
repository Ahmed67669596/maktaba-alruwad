package com.maktaba.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID

/**
 * نسخ احتياطي سحابي لتقدم الطالب — بلا حساب وبلا تسجيل دخول.
 *
 * المفتاح: معرّف الجهاز المجهول (UUID نفسه المستخدم في نبضة الإحصائيات)
 * افتراضياً، أو رمز نسخ يختاره الطالب بنفسه إن أراد الاستعادة على
 * جهاز جديد. ما يصل الخادم هو بصمة SHA-256 للمفتاح فقط — الرمز نفسه
 * لا يُرسل ولا يُحفظ في أي مكان، ولا أسرار في النسخة (تقدم وبطاقات
 * وملاحظات وخطة ونقاط فقط، من Store.exportState).
 *
 * قبل تطبيق ترحيل maktaba_backups في Supabase تردّ الدالة 404 فيعرض
 * التطبيق رسالة صادقة «لسه ما اتفعّل» ولا يتعطل شيء.
 */
object CloudBackup {

    enum class Outcome { OK, NOT_ENABLED, NO_BACKUP, OFFLINE, ERROR }

    data class Result(val outcome: Outcome, val atMillis: Long = 0L)

    /** معرّف الجهاز المجهول (يُولّد مرة ويبقى) — نفس معرّف نبضة الاستخدام. */
    fun deviceId(context: Context): String {
        val prefs = context.getSharedPreferences("maktaba_usage", Context.MODE_PRIVATE)
        var id = prefs.getString("device_id", null)
        if (id.isNullOrBlank() || id.length !in 8..64) {
            id = UUID.randomUUID().toString()
            prefs.edit().putString("device_id", id).apply()
        }
        return id
    }

    /** بصمة مفتاح النسخة: الرمز إن كتبه الطالب، وإلا معرّف الجهاز. */
    private fun keyHash(context: Context, code: String): String {
        val secret = code.trim().ifBlank { deviceId(context) }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("maktaba-backup:$secret".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    suspend fun save(context: Context, store: Store, code: String): Result =
        withContext(Dispatchers.IO) {
            val cfg = CloudSync.loadConfig(context)
            if (!cfg.enabled) return@withContext Result(Outcome.NOT_ENABLED)
            try {
                val payload = JSONObject().apply {
                    put("p_key_hash", keyHash(context, code))
                    put("p_payload", store.exportState())
                }
                val (codeHttp, _) = postRpc(cfg, "maktaba_backup_save", payload)
                when {
                    codeHttp in 200..299 -> {
                        store.lastBackupAt = System.currentTimeMillis()
                        Result(Outcome.OK, store.lastBackupAt)
                    }
                    codeHttp == 404 -> Result(Outcome.NOT_ENABLED)
                    codeHttp == 0 -> Result(Outcome.OFFLINE)
                    else -> Result(Outcome.ERROR)
                }
            } catch (_: Throwable) {
                Result(Outcome.OFFLINE)
            }
        }

    suspend fun restore(context: Context, store: Store, code: String): Result =
        withContext(Dispatchers.IO) {
            val cfg = CloudSync.loadConfig(context)
            if (!cfg.enabled) return@withContext Result(Outcome.NOT_ENABLED)
            try {
                val payload = JSONObject().apply {
                    put("p_key_hash", keyHash(context, code))
                }
                val (codeHttp, body) = postRpc(cfg, "maktaba_backup_load", payload)
                when {
                    codeHttp == 404 -> Result(Outcome.NOT_ENABLED)
                    codeHttp == 0 -> Result(Outcome.OFFLINE)
                    codeHttp !in 200..299 -> Result(Outcome.ERROR)
                    body.isBlank() || body.trim() == "null" -> Result(Outcome.NO_BACKUP)
                    else -> {
                        // الدالة تعيد {payload, updated_at} أو payload مباشرة.
                        val root = JSONObject(body)
                        val state = root.optJSONObject("payload") ?: root
                        if (state.length() == 0) Result(Outcome.NO_BACKUP)
                        else {
                            store.importState(state)
                            Result(Outcome.OK, System.currentTimeMillis())
                        }
                    }
                }
            } catch (_: Throwable) {
                Result(Outcome.ERROR)
            }
        }

    /** يعيد (رمز HTTP أو 0 عند فشل الشبكة، نص الرد). */
    private fun postRpc(cfg: CloudSync.Config, fn: String, payload: JSONObject): Pair<Int, String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(cfg.url + "/rest/v1/rpc/$fn").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("apikey", cfg.anonKey)
            conn.setRequestProperty("Authorization", "Bearer ${cfg.anonKey}")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val http = conn.responseCode
            val stream = if (http in 200..299) conn.inputStream else conn.errorStream
            val body = try { stream?.bufferedReader()?.readText() ?: "" } catch (_: Throwable) { "" }
            http to body
        } catch (_: Throwable) {
            0 to ""
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) { }
        }
    }
}
