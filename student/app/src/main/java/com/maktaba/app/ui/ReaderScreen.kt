package com.maktaba.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star as OutlinedStar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.maktaba.app.AppState
import com.maktaba.app.ai.CloudAi
import com.maktaba.app.ai.GroundedAi
import com.maktaba.app.data.Catalog
import com.maktaba.app.data.Downloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ReaderMode { NORMAL, NIGHT, SEPIA }

private fun applyMode(src: Bitmap, mode: ReaderMode): Bitmap {
    if (mode == ReaderMode.NORMAL) return src
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint()
    when (mode) {
        ReaderMode.NIGHT -> {
            // عكس الألوان للوضع الليلي
            paint.colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            )))
        }
        ReaderMode.SEPIA -> {
            paint.colorFilter = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                0.393f, 0.769f, 0.189f, 0f, 0f,
                0.349f, 0.686f, 0.168f, 0f, 0f,
                0.272f, 0.534f, 0.131f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            )))
        }
        else -> {}
    }
    canvas.drawBitmap(src, 0f, 0f, paint)
    return out
}

/** قارئ PDF داخلي خفيف: صفحة كاملة، سحب + أزرار، قفز لصفحة، علامات، بحث، ليلي/سيبيا. */
@Composable
fun ReaderScreen(state: AppState, nav: NavController, fileId: String) {
    val ctx = LocalContext.current
    val store = state.store
    val file = Catalog.fileById(fileId)
    val local = Downloader.localFile(ctx, fileId)
    var pageCount by remember { mutableStateOf(0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf(ReaderMode.NORMAL) }
    var showJump by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showAi by remember { mutableStateOf(false) }
    var showGlossary by remember { mutableStateOf(false) }
    var jumpText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<Int>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var aiText by remember { mutableStateOf("") }
    var aiLoading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val startPage = remember { store.lastPage(fileId) }

    if (file == null) { Text("الملف غير موجود في الفهرس.", modifier = Modifier.padding(16.dp)); return }
    // isDownloaded يتحقق من توقيع %PDF ويحذف أي ملف تالف من تنزيل سابق
    // (صفحة HTML أو تنزيل مقطوع) فيظهر كغير منزّل قابل لإعادة التنزيل.
    if (!Downloader.isDownloaded(ctx, fileId)) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text("هذا الكتاب غير منزّل بعد.", fontWeight = FontWeight.Bold)
            Text("نزّله من تبويب «المكتبة» أولاً (مرة واحدة أونلاين)، ثم اقرأه أوفلاين.")
            AppButton("رجوع للمكتبة", onClick = { nav.popBackStack() }, modifier = Modifier.padding(top = 12.dp))
        }
        return
    }

    LaunchedEffect(fileId) {
        // لا تكتب حالة Compose من داخل withContext(IO): اجمع الخطأ ثم عيّنه
        // على الخيط الرئيسي بعد عودة withContext.
        val (count, err) = withContext(Dispatchers.IO) {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            var c = 0
            var e: String? = null
            try {
                pfd = ParcelFileDescriptor.open(local, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                c = renderer.pageCount
            } catch (t: Throwable) {
                e = "تعذّر فتح الملف: ${t.message ?: t.javaClass.simpleName}"
                c = 0
            } finally {
                try { renderer?.close() } catch (_: Throwable) { }
                try { pfd?.close() } catch (_: Throwable) { }
            }
            c to e
        }
        loadError = err
        pageCount = count
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageCount })
    // استئناف من آخر صفحة بعد تحميل عدد الصفحات
    LaunchedEffect(pageCount) {
        if (pageCount > 0) {
            // حفظ إجمالي الصفحات لعرض «صفحة N من M» ونسبة التقدم في الرئيسية،
            // وتسجيل نشاط اليوم لسلسلة الأيام المتتالية.
            try { store.setPageCount(fileId, pageCount); store.recordActivityToday() }
            catch (_: Throwable) { }
            if (startPage in 1 until pageCount) pagerState.scrollToPage(startPage)
        }
    }
    // حفظ آخر صفحة تلقائياً
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            store.setLastPage(fileId, page)
            store.markPageRead(fileId)
        }
    }
    val currentPage = pagerState.currentPage

    Column(Modifier.fillMaxSize().background(if (mode == ReaderMode.NIGHT) Color.Black else Color(0xFFF5F5F5))) {
        // شريط علوي نحيف في سطر واحد
        Row(Modifier.fillMaxWidth().background(Palette.Background)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TopCircleButton(onClick = { nav.popBackStack() }, size = 44.dp) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "رجوع",
                    tint = Palette.TextPrimary, modifier = Modifier.padding(11.dp))
            }
            Text(file.name, color = Palette.TextPrimary, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f), maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis)
            Text("${currentPage + 1}/$pageCount", color = Palette.TextSecondary,
                maxLines = 1, softWrap = false)
            AppTextButton("اذهب", onClick = { showJump = true })
            TopCircleButton(onClick = { showSearch = true }, size = 44.dp) {
                Icon(Icons.Filled.Search, contentDescription = "بحث",
                    tint = Palette.TextPrimary, modifier = Modifier.padding(11.dp))
            }
            AppTextButton(
                text = when (mode) { ReaderMode.NORMAL -> "ليلي"; ReaderMode.NIGHT -> "سيبيا"; ReaderMode.SEPIA -> "عادي" },
                onClick = {
                    mode = when (mode) { ReaderMode.NORMAL -> ReaderMode.NIGHT; ReaderMode.NIGHT -> ReaderMode.SEPIA; ReaderMode.SEPIA -> ReaderMode.NORMAL }
                },
            )
            TopCircleButton(onClick = { store.toggleBookmark(fileId, currentPage); state.bump() }, size = 44.dp) {
                Icon(
                    if (currentPage in store.bookmarks(fileId)) Icons.Filled.Star else Icons.Outlined.OutlinedStar,
                    contentDescription = "علامة مرجعية",
                    tint = if (currentPage in store.bookmarks(fileId)) Palette.Accent else Palette.TextPrimary,
                    modifier = Modifier.padding(11.dp))
            }
        }
        if (loadError != null) {
            Text(loadError!!, color = Palette.Error, modifier = Modifier.padding(16.dp))
            return@Column
        }
        if (pageCount == 0) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        // صفحة كاملة تملأ الشاشة — سحب يمين/شمال + أزرار
        Box(Modifier.weight(1f).fillMaxWidth()) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                PageView(local, page, mode)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AppOutlinedButton("الصفحة السابقة",
                onClick = { scope.launch { if (currentPage > 0) pagerState.animateScrollToPage(currentPage - 1) } })
            AppTextButton("ملاحظات (${store.notes(fileId, currentPage).size})",
                onClick = { showNotes = true })
            AppButton("قاموس المصطلحات", onClick = { showGlossary = true })
            AppTextButton("شرح بالذكاء الاصطناعي", onClick = { showAi = true })
            AppButton("الصفحة التالية",
                onClick = { scope.launch { if (currentPage < pageCount - 1) pagerState.animateScrollToPage(currentPage + 1) } })
        }
    }

    if (showGlossary) {
        GlossaryDialog(
            file = file,
            localPdf = local,
            currentPage = currentPage,
            onDismiss = { showGlossary = false },
        )
    }
    if (showJump) {
        AlertDialog(
            onDismissRequest = { showJump = false },
            title = { Text("القفز إلى صفحة") },
            text = {
                OutlinedTextField(value = jumpText, onValueChange = { jumpText = it },
                    label = { Text("رقم الصفحة (1 – $pageCount)") })
            },
            confirmButton = {
                AppButton(text = "اذهب", onClick = {
                    val n = jumpText.toIntOrNull()
                    if (n != null && n in 1..pageCount) {
                        scope.launch { pagerState.scrollToPage(n - 1) }
                        showJump = false; jumpText = ""
                    }
                })
            },
            dismissButton = { AppTextButton("إلغاء", onClick = { showJump = false }) },
        )
    }
    if (showNotes) {
        AlertDialog(
            onDismissRequest = { showNotes = false },
            title = { Text("تظليل وملاحظات — صفحة ${currentPage + 1}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    store.notes(fileId, currentPage).forEach { Text("• $it", modifier = Modifier.padding(vertical = 2.dp)) }
                    OutlinedTextField(value = noteText, onValueChange = { noteText = it }, label = { Text("ملاحظة جديدة") })
                }
            },
            confirmButton = {
                AppButton(text = "حفظ", onClick = {
                    if (noteText.isNotBlank()) { store.addNote(fileId, currentPage, noteText); noteText = ""; state.bump() }
                    showNotes = false
                })
            },
            dismissButton = { AppTextButton("إغلاق", onClick = { showNotes = false }) },
        )
    }
    if (showSearch) {
        AlertDialog(
            onDismissRequest = { showSearch = false },
            title = { Text("بحث داخل الكتاب") },
            text = {
                Column {
                    OutlinedTextField(value = searchQuery, onValueChange = { searchQuery = it }, label = { Text("كلمة البحث") })
                    if (searching) CircularProgressIndicator(Modifier.padding(8.dp))
                    if (searchError != null) Text(searchError!!, color = Palette.Error, fontSize = 13.sp)
                    searchResults.take(10).forEach { p ->
                        AppTextButton("الصفحة ${p + 1}", onClick = {
                            scope.launch { pagerState.scrollToPage(p) }; showSearch = false
                        })
                    }
                    if (searchResults.isEmpty() && searchQuery.isNotBlank() && !searching) {
                        Text("لا نتائج — جرّب كلمة أخرى.", color = Palette.TextSecondary)
                    }
                }
            },
            confirmButton = {
                AppButton(text = "ابحث", onClick = {
                    if (searchQuery.isNotBlank()) {
                        searching = true
                        searchError = null
                        scope.launch(Dispatchers.IO) {
                            try {
                                val pages = GroundedAi.extract(ctx, file, local)
                                val res = pages.filter { it.text.contains(searchQuery, ignoreCase = true) }.map { it.page - 1 }
                                withContext(Dispatchers.Main) { searchResults = res; searching = false }
                            } catch (t: Throwable) {
                                withContext(Dispatchers.Main) {
                                    searchError = "تعذّر البحث: ${t.message ?: t.javaClass.simpleName}"
                                    searching = false
                                }
                            }
                        }
                    }
                })
            },
            dismissButton = { AppTextButton("إغلاق", onClick = { showSearch = false }) },
        )
    }
    if (showAi) {
        AlertDialog(
            onDismissRequest = { showAi = false },
            title = { Text("شرح بالذكاء الاصطناعي — صفحة ${currentPage + 1}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (aiLoading) Column {
                        CircularProgressIndicator()
                        Text("جاري التحليل بالذكاء الاصطناعي…", color = Palette.TextSecondary,
                            modifier = Modifier.padding(top = 8.dp))
                    }
                    else if (aiText.isEmpty()) Text("اضغط «اشرح هذه الصفحة» — الشرح من نص هذه الصفحة نفسها، بذكاء سحابي حقيقي عند توفر الاتصال أو محلياً بدونه، ويذكر المصدر والصفحة.")
                    else Text(aiText)
                }
            },
            confirmButton = {
                AppButton(text = "اشرح هذه الصفحة", onClick = {
                    aiLoading = true
                    scope.launch(Dispatchers.IO) {
                        try {
                            val pages = GroundedAi.extract(ctx, file, local)
                            val doc = GroundedAi.SourceDoc(file, pages)
                            // سحابي أولاً: نص الصفحة الحالية وجاراتها بعلامات صفحات
                            val near = pages.filter { kotlin.math.abs(it.page - (currentPage + 1)) <= 1 }
                            val excerpt = if (near.isNotEmpty()) {
                                "=== ${file.name} ===\n" + near.joinToString("\n") { "[صفحة ${it.page}] ${it.text}" }
                            } else CloudAi.buildExcerpt(listOf(doc))
                            val key = CloudAi.cacheKey("explain-page", listOf(file.id), "page-${currentPage + 1}", 0)
                            val cached = CloudAi.cached(ctx, key, file.subject, file.name)
                            val cloud = cached ?: if (excerpt.isNotBlank()) CloudAi.call(
                                ctx, "explain", excerpt,
                                question = "اشرح صفحة ${currentPage + 1} من هذا الكتاب",
                                bookTitle = file.name, subject = file.subject, grade = file.grade,
                                cacheKey = key,
                            ) else null
                            val text = when {
                                cloud?.ok == true && cloud.text != null -> cloud.text
                                else -> {
                                    val points = GroundedAi.explain(listOf(doc), pages.getOrNull(currentPage)?.text?.take(200) ?: file.name)
                                    if (points.isEmpty()) "لم أجد نصاً قابلاً للاستخلاص في هذه الصفحة (قد تكون صورة ممسوحة ضوئياً)."
                                    else "وضع محلي — " +
                                        CloudAi.errorMessage(cloud?.errorKind, cloud?.httpCode ?: 0) +
                                        "\n\n" +
                                        points.joinToString("\n\n") { (src, s) -> "• $s\n(المصدر: $src)" }
                                }
                            }
                            withContext(Dispatchers.Main) { aiText = text; aiLoading = false }
                        } catch (t: Throwable) {
                            withContext(Dispatchers.Main) {
                                aiText = "تعذّر الشرح: ${t.message ?: t.javaClass.simpleName}"
                                aiLoading = false
                            }
                        }
                    }
                })
            },
            dismissButton = { AppTextButton("إغلاق", onClick = { showAi = false }) },
        )
    }
}

@Composable
private fun PageView(local: java.io.File, page: Int, mode: ReaderMode) {
    var bitmap by remember(page, mode) { mutableStateOf<Bitmap?>(null) }
    var pageError by remember(page, mode) { mutableStateOf<String?>(null) }
    // مرجع للصورة الحالية (خارج حالة Compose المقيّدة بالصفحة/الوضع) حتى
    // نعيد تدويرها عند مغادرة الصفحة، لا عند استبدالها فقط.
    val bitmapRef = remember { java.util.concurrent.atomic.AtomicReference<Bitmap?>(null) }
    val disposedRef = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    androidx.compose.runtime.DisposableEffect(page, mode) {
        disposedRef.set(false)
        onDispose {
            disposedRef.set(true)
            val old = bitmapRef.getAndSet(null)
            try { if (old != null && !old.isRecycled) old.recycle() } catch (_: Throwable) { }
        }
    }
    LaunchedEffect(page, mode) {
        withContext(Dispatchers.IO) {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            var pdfPage: PdfRenderer.Page? = null
            var src: Bitmap? = null
            var rendered: Bitmap? = null
            var err: String? = null
            try {
                pfd = ParcelFileDescriptor.open(local, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                if (page < renderer.pageCount) {
                    pdfPage = renderer.openPage(page)
                    val w = pdfPage.width
                    val h = pdfPage.height
                    if (w <= 0 || h <= 0) throw IllegalStateException("أبعاد الصفحة غير صالحة")
                    // حدّ أقصى 2048 بكسل للبعد الواحد حتى لا يطلب Bitmap بحجم فلكي
                    // (عندما يكون العرض 0 يصبح المقياس لانهائياً).
                    val scale = (1080f / w).coerceIn(0.05f, 4f)
                    val bw = (w * scale).toInt().coerceIn(1, 2048)
                    val bh = (h * scale).toInt().coerceIn(1, 2048)
                    src = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                    pdfPage.render(src, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    rendered = applyMode(src, mode)
                    if (rendered !== src) src.recycle()
                    src = null
                }
            } catch (t: Throwable) {
                // يشمل OutOfMemoryError: عرض رسالة بدل التعطل.
                rendered?.recycle(); rendered = null
                src?.recycle(); src = null
                err = "تعذّر عرض هذه الصفحة: ${t.message ?: t.javaClass.simpleName}"
            } finally {
                try { pdfPage?.close() } catch (_: Throwable) { }
                try { renderer?.close() } catch (_: Throwable) { }
                try { pfd?.close() } catch (_: Throwable) { }
            }
            val finalBmp = rendered
            val finalErr = err
            withContext(Dispatchers.Main) {
                if (disposedRef.get()) {
                    // الصفحة غادرت أثناء العرض: أعد تدوير النتيجة فوراً.
                    try { if (finalBmp != null && !finalBmp.isRecycled) finalBmp.recycle() } catch (_: Throwable) { }
                    return@withContext
                }
                if (finalBmp != null) {
                    // أعد تدوير الصورة السابقة قبل استبدالها — كانت تتسرب
                    // (~16 ميغا لكل صفحة، ومضاعفة مع NIGHT/SEPIA).
                    val old = bitmapRef.getAndSet(finalBmp)
                    try { if (old != null && old !== finalBmp && !old.isRecycled) old.recycle() } catch (_: Throwable) { }
                    bitmap = finalBmp
                }
                if (finalErr != null) pageError = finalErr
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val bmp = bitmap
        val err = pageError
        when {
            err != null -> Text(err, color = Palette.Error, modifier = Modifier.padding(16.dp))
            bmp != null -> Image(bmp.asImageBitmap(), contentDescription = "صفحة ${page + 1}", modifier = Modifier.fillMaxSize())
            else -> CircularProgressIndicator()
        }
    }
}
