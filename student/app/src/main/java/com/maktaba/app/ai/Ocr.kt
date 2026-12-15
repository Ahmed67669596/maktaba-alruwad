package com.maktaba.app.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

/**
 * قراءة ضوئية عربية على الجهاز (OCR) للكتب الممسوحة ضوئياً التي لا
 * طبقة نص فيها (امتحانات ومذكرات غالباً).
 *
 * لماذا Tesseract وليس ML Kit؟ ML Kit Text Recognition لا يدعم الخط
 * العربي إطلاقاً (لاتيني/صيني/ديفاناغري/ياباني/كوري فقط — تحققنا
 * 2026-12-11: لا artifact باسم text-recognition-arabic). Tesseract
 * (tess-two 9.1.0) مع ara.traineddata يعمل أوفلاين بالكامل على الجهاز.
 *
 * الصفحات تُرسم بـ PdfRenderer (~200dpi) وتُقرأ صفحة صفحة مع تقدم
 * وإلغاء؛ النتيجة تُحفظ في ذاكرة GroundedAi المؤقتة فتتم مرة واحدة.
 */
object Ocr {
    data class Result(
        val pages: List<GroundedAi.PageText>,
        val donePages: Int,
        val totalPages: Int,
        val ok: Boolean,
    )

    /** ينسخ ara.traineddata من assets إلى التخزين الداخلي عند أول استخدام. */
    private fun ensureTessData(context: Context): File? {
        return try {
            val dir = File(context.filesDir, "tessdata")
            dir.mkdirs()
            val dest = File(dir, "ara.traineddata")
            val assetSize = try {
                context.assets.openFd("tessdata/ara.traineddata").use { it.length }
            } catch (_: Throwable) { -1L }
            if (!dest.exists() || (assetSize > 0 && dest.length() != assetSize)) {
                context.assets.open("tessdata/ara.traineddata").use { input ->
                    dest.outputStream().use { input.copyTo(it) }
                }
            }
            // TessBaseAPI.init يتوقع المسار الأب لمجلد tessdata.
            context.filesDir
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * يقرأ صفحات PDF ضوئياً بدءاً من بعد [startAfterPage] (للاستئناف)،
     * مدمجاً مع [existing] (صفحات مقروءة سابقاً أو ذات طبقة نص).
     * يتوقف عند الإلغاء ويعيد ما أُنجز حتى الآن.
     */
    fun ocrPages(
        context: Context,
        pdf: File,
        startAfterPage: Int,
        existing: Map<Int, GroundedAi.PageText>,
        onProgress: ((done: Int, total: Int, ocr: Boolean) -> Unit)? = null,
        isCancelled: () -> Boolean = { false },
    ): Result {
        val pages = existing.toMutableMap()
        val dataPath = ensureTessData(context)
            ?: return Result(pages.values.toList(), startAfterPage, 0, ok = false)
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var api: TessBaseAPI? = null
        var total = 0
        var done = startAfterPage
        return try {
            pfd = ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            total = renderer.pageCount
            api = TessBaseAPI()
            if (!api.init(dataPath.absolutePath, "ara")) {
                return Result(pages.values.toList(), done, total, ok = false)
            }
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            for (index in 0 until total) {
                val pageNo = index + 1
                if (pageNo <= startAfterPage) continue
                if (isCancelled()) break
                if (pageNo !in pages) {
                    val text = ocrPage(renderer, index, api)
                    if (text.isNotEmpty()) pages[pageNo] = GroundedAi.PageText(pageNo, text)
                }
                done = pageNo
                try { onProgress?.invoke(done, total, true) } catch (_: Throwable) { }
            }
            Result(pages.values.toList(), done, total, ok = true)
        } catch (_: Throwable) {
            // أي فشل (ملف تالف، ذاكرة، مكتبة أصلية): أعد ما أُنجز،
            // وok=false حتى لا تُحفظ نتيجة فاشلة كأنها مكتملة.
            Result(pages.values.toList(), done, total, ok = false)
        } finally {
            try { api?.end() } catch (_: Throwable) { }
            try { renderer?.close() } catch (_: Throwable) { }
            try { pfd?.close() } catch (_: Throwable) { }
        }
    }

    /** يرسم صفحة واحدة ويقرأها. يعيد نصاً مطبّعاً أو فارغاً. */
    private fun ocrPage(renderer: PdfRenderer, index: Int, api: TessBaseAPI): String {
        var bitmap: Bitmap? = null
        return try {
            renderer.openPage(index).use { page ->
                // ~200dpi: عرض مستهدف 1750px، سقف ارتفاع 2400px لحدّ الذاكرة.
                val scale = 1750f / page.width.coerceAtLeast(1)
                var w = (page.width * scale).toInt().coerceIn(600, 2000)
                var h = (page.height * scale).toInt().coerceAtLeast(1)
                if (h > 2400) {
                    w = (w * 2400f / h).toInt().coerceAtLeast(400)
                    h = 2400
                }
                val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap = bmp
            }
            val bmp = bitmap ?: return ""
            api.setImage(bmp)
            val raw = try { api.getUTF8Text() } catch (_: Throwable) { null } ?: ""
            try { api.clear() } catch (_: Throwable) { }
            GroundedAi.normalizeArabic(raw)
        } catch (_: Throwable) {
            ""
        } finally {
            try { bitmap?.recycle() } catch (_: Throwable) { }
        }
    }
}
