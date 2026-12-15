package com.maktaba.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maktaba.app.AppState
import com.maktaba.app.data.Catalog
import com.maktaba.app.data.DownloadControl
import com.maktaba.app.data.Downloader
import com.maktaba.app.data.LibFile
import com.maktaba.app.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * «تنزيل الكل» لمادة/تصنيف كامل بضغطة واحدة.
 * المدير يعيش خارج الشاشة (نطاق تطبيق) فلا يموت التنزيل إن تنقّل
 * الطالب داخل التطبيق، ويُظهر تقدمه أينما عاد لبطاقة التنزيل.
 * تنزيل متسلسل (ملفاً ملفاً) رحمة ببيانات الموبايل، مع إيقاف
 * مؤقت/استئناف/إلغاء، وتخطي المنزّل أصلاً، وملخص فشل + إعادة.
 */
object BulkDownloads {
    enum class Phase { IDLE, RUNNING, PAUSED, DONE, CANCELLED }

    var phase by mutableStateOf(Phase.IDLE)
        private set
    var title by mutableStateOf("")
        private set
    var totalFiles by mutableStateOf(0)
        private set
    var doneFiles by mutableStateOf(0)
        private set
    var skippedFiles by mutableStateOf(0)
        private set
    var currentName by mutableStateOf("")
        private set
    /** تقدم شامل 0..1 محسوب بالبايت (حجم الفهرس) لا بعدد الملفات. */
    var progress by mutableStateOf(0f)
        private set
    var failures by mutableStateOf<List<Pair<LibFile, String>>>(emptyList())
        private set

    private var control: DownloadControl? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val active: Boolean get() = phase == Phase.RUNNING || phase == Phase.PAUSED

    fun pause() {
        control?.paused = true
        if (phase == Phase.RUNNING) phase = Phase.PAUSED
    }

    fun resume() {
        control?.paused = false
        if (phase == Phase.PAUSED) phase = Phase.RUNNING
    }

    fun cancel() {
        control?.cancelled = true
        control?.paused = false
    }

    fun dismiss() {
        if (!active) {
            phase = Phase.IDLE
            failures = emptyList()
            title = ""
        }
    }

    /**
     * يبدأ تنزيل [files] (يُتخطى المنزّل السليم). [onFinished] يُستدعى
     * على الخيط الرئيسي عند الانتهاء/الإلغاء لتحديث الواجهة والنقاط.
     */
    fun start(
        context: android.content.Context,
        store: Store,
        jobTitle: String,
        files: List<LibFile>,
        onFinished: () -> Unit,
    ) {
        if (active) return
        val appCtx = context.applicationContext
        val ctl = DownloadControl()
        control = ctl
        title = jobTitle
        failures = emptyList()
        doneFiles = 0
        skippedFiles = 0
        progress = 0f
        currentName = ""
        phase = Phase.RUNNING
        scope.launch {
            val pending = mutableListOf<LibFile>()
            for (f in files) {
                val already = try { Downloader.isDownloaded(appCtx, f) }
                catch (_: Throwable) { false }
                if (already) skippedFiles++ else pending.add(f)
            }
            totalFiles = pending.size
            val totalBytes = pending.sumOf { it.size.coerceAtLeast(1L) }
            var completedBytes = 0L
            val failed = mutableListOf<Pair<LibFile, String>>()
            for (f in pending) {
                if (ctl.cancelled) break
                // إيقاف مؤقت بين الملفات أيضاً (داخل الملف يتكفل Downloader).
                while (ctl.paused && !ctl.cancelled) {
                    kotlinx.coroutines.delay(300)
                }
                if (ctl.cancelled) break
                currentName = f.name
                val size = f.size.coerceAtLeast(1L)
                val result = Downloader.download(appCtx, f, control = ctl) { frac ->
                    progress = ((completedBytes + (size * frac).toLong()).toFloat() /
                        totalBytes.coerceAtLeast(1L)).coerceIn(0f, 1f)
                }
                if (ctl.cancelled) break
                if (result.isSuccess) {
                    completedBytes += size
                    doneFiles++
                    progress = (completedBytes.toFloat() /
                        totalBytes.coerceAtLeast(1L)).coerceIn(0f, 1f)
                    try {
                        store.addPoints(5)
                        store.setNew(f.id, false)
                    } catch (_: Throwable) { }
                } else {
                    failed.add(f to (result.exceptionOrNull()?.message
                        ?: "تعذّر التنزيل — حاول تاني."))
                }
            }
            failures = failed
            currentName = ""
            phase = if (ctl.cancelled) Phase.CANCELLED else Phase.DONE
            if (phase == Phase.DONE && failed.isEmpty()) progress = 1f
            try { onFinished() } catch (_: Throwable) { }
        }
    }
}

/**
 * بطاقة «تنزيل الكل» في شاشة التصنيف (كل مواده) وشاشة المادة:
 * تحذير حجم قبل البدء (بيانات الموبايل)، تقدم شامل، إيقاف/إلغاء،
 * وملخص ما فشل مع إعادة المحاولة.
 */
@Composable
fun BulkDownloadCard(state: AppState, title: String, files: List<LibFile>) {
    val ctx = LocalContext.current
    val refresh = state.refresh
    var showConfirm by remember { mutableStateOf(false) }
    // يُعاد الحساب بعد كل تحديث حالة (انتهاء تنزيل جماعي/فردي).
    val pending = remember(files, refresh, BulkDownloads.phase) {
        files.filter { f ->
            try { !Downloader.isDownloaded(ctx, f) } catch (_: Throwable) { true }
        }
    }
    val pendingBytes = pending.sumOf { it.size }
    val largest = pending.maxByOrNull { it.size }
    val mine = BulkDownloads.title == title &&
        BulkDownloads.phase != BulkDownloads.Phase.IDLE

    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.Cyan.copy(alpha = 0.55f)),
        colors = CardDefaults.cardColors(containerColor = Palette.AccentTint),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(13.dp))
                        .background(Palette.Card),
                    contentAlignment = Alignment.Center,
                ) { GlyphIcon(Glyph.DOWNLOAD, Palette.Accent, 27.dp) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("تنزيل الكل — $title", fontWeight = FontWeight.Bold,
                        color = Palette.TextPrimary, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(
                        when {
                            files.isEmpty() -> "لا ملفات هنا بعد"
                            pending.isEmpty() -> "كل الملفات منزّلة ✓ (${files.size} ملف) — تقرأها أوفلاين"
                            else -> "${pending.size} ملف باقٍ · ${Catalog.formatSize(pendingBytes)}" +
                                if (files.size > pending.size)
                                    " · ${files.size - pending.size} منزّل أصلاً" else ""
                        },
                        fontSize = 12.sp, color = Palette.TextSecondary, maxLines = 1,
                        softWrap = false, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }

            if (mine && BulkDownloads.active) {
                Spacer(Modifier.height(10.dp))
                Text(
                    (if (BulkDownloads.phase == BulkDownloads.Phase.PAUSED)
                        "متوقف مؤقتاً — " else "جارٍ التنزيل — ") +
                        "${BulkDownloads.doneFiles} من ${BulkDownloads.totalFiles} ملف" +
                        if (BulkDownloads.currentName.isNotBlank())
                            " · ${BulkDownloads.currentName}" else "",
                    fontSize = 13.sp, color = Palette.TextPrimary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                GradientProgress(BulkDownloads.progress,
                    modifier = Modifier.padding(vertical = 8.dp))
                Text("${(BulkDownloads.progress * 100).toInt()}٪",
                    fontSize = 12.sp, color = Palette.TextSecondary)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    if (BulkDownloads.phase == BulkDownloads.Phase.PAUSED) {
                        AppButton("استئناف", onClick = { BulkDownloads.resume() },
                            modifier = Modifier.weight(1f))
                    } else {
                        AppOutlinedButton("إيقاف مؤقت", onClick = { BulkDownloads.pause() },
                            modifier = Modifier.weight(1f))
                    }
                    AppOutlinedButton("إلغاء التنزيل", onClick = { BulkDownloads.cancel() },
                        modifier = Modifier.weight(1f))
                }
            } else if (mine && (BulkDownloads.phase == BulkDownloads.Phase.DONE ||
                    BulkDownloads.phase == BulkDownloads.Phase.CANCELLED)) {
                Spacer(Modifier.height(10.dp))
                val failed = BulkDownloads.failures
                Text(
                    when {
                        BulkDownloads.phase == BulkDownloads.Phase.CANCELLED ->
                            "أُلغي التنزيل — نُزّل ${BulkDownloads.doneFiles} ملف قبل الإلغاء، والباقي كما هو."
                        failed.isEmpty() ->
                            "اكتمل التنزيل ✓ ${BulkDownloads.doneFiles} ملف جديد" +
                                if (BulkDownloads.skippedFiles > 0)
                                    " وتُخطي ${BulkDownloads.skippedFiles} منزّل أصلاً" else ""
                        else ->
                            "نُزّل ${BulkDownloads.doneFiles} ملف، وفشل ${failed.size} — شوفها تحت وحاول تاني."
                    },
                    fontSize = 13.sp, color = Palette.TextPrimary,
                )
                failed.take(8).forEach { (f, why) ->
                    Text("✗ ${f.name} — $why", fontSize = 12.sp,
                        color = Palette.Error, modifier = Modifier.padding(top = 4.dp))
                }
                if (failed.size > 8) {
                    Text("…و${failed.size - 8} ملفاً آخر فشل.",
                        fontSize = 12.sp, color = Palette.TextSecondary)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    if (failed.isNotEmpty()) {
                        AppButton("إعادة تنزيل الفاشل", onClick = {
                            BulkDownloads.start(ctx, state.store, title,
                                failed.map { it.first }) { state.bump() }
                        }, modifier = Modifier.weight(1f))
                    }
                    AppOutlinedButton("إغلاق", onClick = {
                        BulkDownloads.dismiss(); state.bump()
                    }, modifier = Modifier.weight(1f))
                }
            } else if (pending.isNotEmpty()) {
                AppButton(
                    text = "تنزيل الكل (${pending.size} ملف · ${Catalog.formatSize(pendingBytes)})",
                    onClick = { showConfirm = true },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    enabled = !BulkDownloads.active,
                )
                if (BulkDownloads.active) {
                    Text("في تنزيل جماعي شغال حالياً (${BulkDownloads.title}) — خلّصه أو ألغيه أولاً.",
                        fontSize = 12.sp, color = Palette.TextSecondary,
                        modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("تنزيل كل ملفات $title؟") },
            text = {
                Column {
                    Text(
                        "حيتنزّل ${pending.size} ملف بحجم إجمالي ${Catalog.formatSize(pendingBytes)}" +
                            if (files.size > pending.size)
                                "، وحنتخطى ${files.size - pending.size} ملف منزّل أصلاً." else "."
                    )
                    if (pendingBytes >= 50_000_000L) {
                        Text(
                            "⚠ الحجم كبير — لو على بيانات الموبايل ح يستهلك من باقتك. " +
                                "الأفضل تنزّله على واي فاي.",
                            color = Palette.Error,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    if (largest != null && largest.size >= 100_000_000L) {
                        Text(
                            "أكبر ملف: ${largest.name} (${Catalog.formatSize(largest.size)}).",
                            fontSize = 13.sp, color = Palette.TextSecondary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    Text(
                        "تقدر توقف مؤقتاً أو تلغي في أي وقت، والمنزّل بيبقى عندك أوفلاين.",
                        fontSize = 13.sp, color = Palette.TextSecondary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            },
            confirmButton = {
                AppButton("ابدأ التنزيل", onClick = {
                    showConfirm = false
                    BulkDownloads.start(ctx, state.store, title, files) { state.bump() }
                })
            },
            dismissButton = {
                AppTextButton("إلغاء", onClick = { showConfirm = false },
                    textColor = Palette.TextSecondary)
            },
        )
    }
}
