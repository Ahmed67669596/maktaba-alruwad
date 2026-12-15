package com.maktaba.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * تنزيل ملفات المكتبة من روابط Drive المشارَكة، مرة واحدة ثم استخدام
 * أوفلاين: كتب PDF للقارئ، وصوتيات/فيديوهات للمشغّل، وصور للعارض.
 * التحقق حسب النوع: PDF بتوقيع %PDF كما كان، والوسائط/الصور باكتمال
 * الحجم المعلن وأن المحتوى ليس صفحة HTML من Drive.
 */
/** تحكّم خارجي في تنزيل جارٍ: إيقاف مؤقت/استئناف/إلغاء (تنزيل الكل). */
class DownloadControl {
    @Volatile var paused: Boolean = false
    @Volatile var cancelled: Boolean = false
}

object Downloader {
    /** مسار كتاب PDF منزّل (الاستخدام التاريخي: القارئ واستخراج النص). */
    fun localFile(context: Context, fileId: String): File =
        File(context.filesDir, "downloads/$fileId.pdf")

    /** امتداد الملف المحلي حسب نوعه الفعلي في الفهرس. */
    private fun extensionFor(file: LibFile): String = when (file.effectiveMime) {
        "application/pdf" -> "pdf"
        "audio/mpeg" -> "mp3"
        "audio/mp4" -> "m4a"
        "audio/ogg" -> "ogg"
        "audio/wav", "audio/x-wav" -> "wav"
        "video/mp4" -> "mp4"
        "video/x-matroska" -> "mkv"
        "video/webm" -> "webm"
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> file.name.substringAfterLast(".", "").lowercase()
            .takeIf { it.length in 2..5 && it.all { c -> c.isLetterOrDigit() } } ?: "bin"
    }

    /** مسار الملف المنزّل لأي نوع (PDF يبقى .pdf كما كان دائماً). */
    fun localFile(context: Context, file: LibFile): File =
        File(context.filesDir, "downloads/${file.id}.${extensionFor(file)}")

    /** هل يبدأ الملف بتوقيع PDF الحقيقي (%PDF)؟ */
    fun hasPdfMagic(file: File): Boolean = try {
        if (!file.exists() || file.length() < 4) false
        else file.inputStream().use { input ->
            val head = ByteArray(4)
            input.read(head) == 4 && String(head, Charsets.US_ASCII) == "%PDF"
        }
    } catch (_: Throwable) { false }

    /** هل يبدأ الملف بصفحة HTML (تحذير/تسجيل دخول من Drive) لا بملف حقيقي؟ */
    fun looksLikeHtml(file: File): Boolean = try {
        if (!file.exists() || file.length() == 0L) false
        else file.inputStream().use { input ->
            val head = ByteArray(512)
            val n = input.read(head)
            if (n <= 0) false
            else {
                val text = String(head, 0, n, Charsets.UTF_8).trimStart().lowercase()
                text.startsWith("<!doctype") || text.startsWith("<html")
            }
        }
    } catch (_: Throwable) { false }

    /**
     * هل كتاب PDF منزّل وسليم؟ (مسار .pdf فقط — الوسائط لا تظهر هنا،
     * فلا تدخل مصادر الذكاء الاصطناعي ولا قارئ PDF أبداً.)
     */
    fun isDownloaded(context: Context, fileId: String): Boolean {
        val f = localFile(context, fileId)
        if (!f.exists() || f.length() == 0L) return false
        if (hasPdfMagic(f)) return true
        // ملف تالف محفوظ من تنزيل سابق (صفحة HTML من Drive أو تنزيل
        // مقطوع): احذفه واعتبره غير منزّل ليتمكن الطالب من إعادة تنزيله
        // بدل أن يصطدم القارئ به كل مرة.
        try { f.delete() } catch (_: Throwable) { }
        try { File(context.filesDir, "text2/$fileId.txt").delete() } catch (_: Throwable) { }
        return false
    }

    /**
     * هل الملف منزّل وسليم حسب نوعه؟ PDF كما في الأعلى؛ الصوت/الفيديو/
     * الصورة يكفي وجودها بحجم غير صفري وألا تكون صفحة HTML — لا تُحذف
     * أبداً لغياب توقيع %PDF.
     */
    fun isDownloaded(context: Context, file: LibFile): Boolean {
        if (file.isPdf) return isDownloaded(context, file.id)
        val f = localFile(context, file)
        if (!f.exists() || f.length() == 0L) return false
        if (looksLikeHtml(f)) {
            try { f.delete() } catch (_: Throwable) { }
            return false
        }
        return true
    }

    fun downloadedSize(context: Context): Long {
        val dir = File(context.filesDir, "downloads")
        return dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    fun delete(context: Context, fileId: String) {
        // احذف كل امتدادات هذا المعرّف (PDF أو وسائط) حتى لا يبقى ملف يتيم.
        try {
            File(context.filesDir, "downloads").listFiles()
                ?.filter { it.name == "$fileId.pdf" || it.name.startsWith("$fileId.") }
                ?.forEach { try { it.delete() } catch (_: Throwable) { } }
        } catch (_: Throwable) { }
        File(context.filesDir, "text2/$fileId.txt").delete()
    }

    fun delete(context: Context, file: LibFile) = delete(context, file.id)

    suspend fun download(
        context: Context, file: LibFile,
        control: DownloadControl? = null,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        val what = if (file.isPdf) "الكتاب" else "الملف"
        try {
            // ملف سليم منزّل أصلاً لا يُحسب تنزيلاً جديداً في عدّاد الأدمن
            // (إعادة تنزيل فوقه/فتح من الكاش)؛ التالف يُحذف هنا فيُحسب.
            val alreadyDownloaded = try { isDownloaded(context, file) }
                catch (_: Throwable) { false }
            val dest = localFile(context, file)
            dest.parentFile?.mkdirs()
            conn = URL(file.downloadUrl).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 30_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            conn.connect()
            if (conn.responseCode !in 200..299) {
                return@withContext Result.failure(
                    Exception("تعذّر التنزيل (رمز ${conn.responseCode}). تأكد أن الملف مشارَك «أي شخص لديه الرابط».")
                )
            }
            // Drive قد يعيد صفحة HTML (تحذير فحص فيروسات أو تسجيل دخول)
            // بدل الملف: لا تحفظها كأنها كتاب/وسائط.
            val contentType = conn.contentType?.lowercase() ?: ""
            if (contentType.contains("text/html")) {
                return@withContext Result.failure(
                    Exception("تعذّر تنزيل $what — تأكد من الاتصال وحاول مرة أخرى.")
                )
            }
            val total = conn.contentLengthLong
            val tmp = File(dest.path + ".tmp")
            var done = 0L
            conn.inputStream.use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        // إيقاف مؤقت: انتظر هنا (الملف المؤقت يبقى كما هو)
                        // حتى الاستئناف أو الإلغاء — بلا فقدان ما نُزّل.
                        while (control?.paused == true && control?.cancelled != true) {
                            Thread.sleep(250)
                        }
                        if (control?.cancelled == true) {
                            throw java.io.IOException("أُلغي التنزيل")
                        }
                        out.write(buf, 0, read)
                        done += read
                        // تحديث الحالة يجب أن يتم على الخيط الرئيسي (Compose).
                        if (total > 0) withContext(Dispatchers.Main) { onProgress(done.toFloat() / total) }
                    }
                }
            }
            // تحقق قبل الاعتماد: اكتمال الحجم المعلن + سلامة المحتوى حسب
            // النوع (%PDF للكتب؛ غير HTML وغير فارغ للوسائط والصور).
            // بدونه يُحفظ تنزيل مقطوع أو صفحة HTML ويعجز المشغّل عن فتحه.
            val complete = total <= 0 || done == total
            val contentOk = if (file.isPdf) hasPdfMagic(tmp)
                else done > 0 && !looksLikeHtml(tmp)
            if (!complete || !contentOk) {
                try { tmp.delete() } catch (_: Throwable) { }
                return@withContext Result.failure(
                    Exception("تعذّر تنزيل $what — تأكد من الاتصال وحاول مرة أخرى.")
                )
            }
            val renamed = tmp.renameTo(dest)
            if (!renamed) {
                // renameTo قد يفشل عبر أنظمة ملفات مختلفة: انسخ ثم احذف المؤقت.
                try {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                } catch (t: Throwable) {
                    return@withContext Result.failure(
                        Exception("تعذّر حفظ الملف المنزّل: ${t.message ?: t.javaClass.simpleName}")
                    )
                }
            }
            // عدّاد تنزيل مجهول للأدمن — بعد نجاح حقيقي فقط، إطلاق ونسيان:
            // لا يحجب ولا يُفشل التنزيل، ويُتجاهل قبل تطبيق الترحيل.
            if (!alreadyDownloaded) {
                try { EventTracking.trackDownload(context, file) }
                catch (_: Throwable) { }
            }
            Result.success(dest)
        } catch (t: Throwable) {
            // يشمل OutOfMemoryError وNoClassDefFoundError: لا يهرب من
            // scope.launch في FileRow فيقتل العملية بصمت.
            // عند الإلغاء/الفشل احذف المؤقت حتى لا يبقى نصف ملف.
            try {
                val dest = localFile(context, file)
                File(dest.path + ".tmp").delete()
            } catch (_: Throwable) { }
            Result.failure(t)
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) { }
        }
    }
}
