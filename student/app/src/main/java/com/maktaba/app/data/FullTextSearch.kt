package com.maktaba.app.data

import android.content.Context
import com.maktaba.app.ai.GroundedAi
import com.maktaba.app.ai.WorkspaceAi

/**
 * بحث شامل في نصوص الكتب المنزّلة — أوفلاين بالكامل.
 *
 * الفهرس هو ذاكرة استخراج النص نفسها التي يستخدمها «المساعد الذكي»
 * (text2/<fileId>.txt: طبقة نص PDFBox أو OCR عربي للكتب الممسوحة).
 * البحث الفوري يمر على الكتب المفهرسة أصلاً؛ وفهرسة الباقي تتم كتاباً
 * كتاباً (تزايدياً) مع تقدم وإلغاء، وكل كتاب يُفهرس مرة واحدة ثم يبقى
 * قابلاً للبحث والمساعد معاً.
 */
object FullTextSearch {

    data class Hit(
        val file: LibFile,
        val page: Int, // 1-based كما يراها الطالب
        val snippet: String,
        val hitsInPage: Int,
    )

    /** الكتب PDF المنزّلة فعلاً وسليمة (الوسائط لا نص لها). */
    fun downloadedBooks(context: Context): List<LibFile> =
        Catalog.allFiles.filter { it.isPdf && Downloader.isDownloaded(context, it.id) }

    /** هل الكتاب مفهرس (نصه المستخرج محفوظ ومكتمل)؟ */
    fun isIndexed(context: Context, fileId: String): Boolean =
        GroundedAi.cachedPages(context, fileId) != null

    fun indexedCount(context: Context, books: List<LibFile>): Int =
        books.count { isIndexed(context, it.id) }

    /**
     * فهرسة كتاب واحد (استخراج نص أو OCR عند الحاجة) — تُحفظ في ذاكرة
     * المساعد نفسها. يعيد true إن صار للكتاب نص قابل للبحث.
     */
    fun indexBook(
        context: Context,
        file: LibFile,
        onPageProgress: ((done: Int, total: Int, ocr: Boolean) -> Unit)? = null,
        isCancelled: () -> Boolean = { false },
    ): Boolean {
        if (isIndexed(context, file.id)) return true
        val local = Downloader.localFile(context, file.id)
        val pages = try {
            GroundedAi.extract(context, file, local, onPageProgress, isCancelled)
        } catch (_: Throwable) {
            emptyList()
        }
        return pages.isNotEmpty() && isIndexed(context, file.id)
    }

    /**
     * بحث في الكتب المفهرسة: مطابقة مُطبَّعة عربياً (ة/ه، ى/ي، الهمزات
     * والتشكيل لا تمنع الوصول)، والنتيجة كتاب + صفحة + مقتطف حول أول
     * تطابق. كل كلمات البحث يجب أن تظهر في الصفحة نفسها.
     */
    fun search(context: Context, books: List<LibFile>, query: String): List<Hit> {
        val words = WorkspaceAi.normalizeForMatch(query)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }
            .distinct()
        if (words.isEmpty()) return emptyList()
        val out = mutableListOf<Hit>()
        for (book in books) {
            val pages = GroundedAi.cachedPages(context, book.id) ?: continue
            var bookHits = 0
            for (p in pages) {
                if (bookHits >= 8 || out.size >= 120) break
                val norm = WorkspaceAi.normalizeForMatch(p.text)
                if (!words.all { norm.contains(it) }) continue
                val firstIdx = words.map { norm.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
                val hits = words.sumOf { w ->
                    var n = 0; var i = norm.indexOf(w)
                    while (i >= 0 && n < 20) { n++; i = norm.indexOf(w, i + w.length) }
                    n
                }
                out.add(Hit(book, p.page, snippet(p.text, norm, firstIdx), hits))
                bookHits++
            }
            if (out.size >= 120) break
        }
        return out.sortedByDescending { it.hitsInPage }
    }

    /** مقتطف من النص الأصلي حول موضع التطابق (التطبيع لا يغيّر الأطوال تقريباً). */
    private fun snippet(original: String, normalized: String, matchIdx: Int): String {
        val src = if (kotlin.math.abs(original.length - normalized.length) <=
            maxOf(20, original.length / 10)) original else normalized
        val start = (matchIdx - 70).coerceAtLeast(0)
        val end = (matchIdx + 110).coerceAtMost(src.length)
        if (start >= end) return src.take(180)
        val body = src.substring(start, end).replace(Regex("\\s+"), " ").trim()
        return (if (start > 0) "… " else "") + body + (if (end < src.length) " …" else "")
    }
}
