package com.maktaba.app.ui

import android.app.Activity
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.SurfaceView
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.NavController
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.maktaba.app.AppState
import com.maktaba.app.data.Catalog
import com.maktaba.app.data.Downloader
import com.maktaba.app.data.LibFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun formatMediaTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** شريط علوي موحّد لشاشات الوسائط/الصورة (رجوع + عنوان سطر واحد). */
@Composable
private fun MediaTopBar(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Palette.Background)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TopCircleButton(onClick = onBack, size = 44.dp) {
            Icon(Icons.Filled.ArrowBack, contentDescription = "رجوع",
                tint = Palette.TextPrimary, modifier = Modifier.padding(11.dp))
        }
        Text(title, color = Palette.TextPrimary, fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f), maxLines = 1, softWrap = false,
            overflow = TextOverflow.Ellipsis)
    }
}

/**
 * بوابة تنزيل مشتركة: إن لم يكن الملف منزّلاً تعرض العنوان والحجم وزر
 * «تنزيل وتشغيل/عرض» مع شريط التقدم، وبعد نجاح التنزيل تعرض المحتوى.
 * التنزيل مرة واحدة ثم تشغيل/عرض أوفلاين من التخزين المحلي.
 */
@Composable
private fun DownloadGate(
    state: AppState,
    file: LibFile,
    actionLabel: String,
    glyph: Glyph,
    content: @Composable (onCorrupt: () -> Unit) -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloaded by remember(file.id) {
        mutableStateOf(try { Downloader.isDownloaded(ctx, file) } catch (_: Throwable) { false })
    }
    var progress by remember(file.id) { mutableStateOf<Float?>(null) }
    var error by remember(file.id) { mutableStateOf<String?>(null) }

    if (downloaded) {
        // ملف تالف أثناء التشغيل/العرض: ارجع لبوابة التنزيل لإعادة تنزيله.
        content { downloaded = false }
        return
    }
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(120.dp).clip(RoundedCornerShape(28.dp)).background(Palette.AccentTint),
            contentAlignment = Alignment.Center,
        ) { GlyphIcon(glyph, Palette.Accent, 64.dp) }
        Spacer(Modifier.height(18.dp))
        Text(file.displayName, fontSize = 19.sp, fontWeight = FontWeight.Bold,
            color = Palette.TextPrimary)
        Text(
            "${file.grade} · ${file.category} · ${Catalog.formatSize(file.size)}",
            fontSize = 13.sp, color = Palette.TextSecondary,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            "يُنزَّل مرة واحدة أونلاين، ثم يعمل أوفلاين من جهازك.",
            fontSize = 13.sp, color = Palette.TextSecondary,
            modifier = Modifier.padding(top = 4.dp),
        )
        val p = progress
        if (p != null) {
            GradientProgress(p, Modifier.padding(top = 20.dp))
            Text("جارٍ التنزيل… ${(p * 100).toInt()}٪", color = Palette.Accent,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
        } else {
            AppButton(
                text = actionLabel,
                onClick = {
                    scope.launch {
                        error = null
                        progress = 0f
                        val r = Downloader.download(ctx, file) { pr -> progress = pr }
                        progress = null
                        if (r.isSuccess) {
                            try {
                                state.store.addPoints(5)
                                state.store.setNew(file.id, false)
                                state.store.recordActivityToday()
                            } catch (_: Throwable) { }
                            downloaded = true
                            state.bump()
                        } else {
                            error = r.exceptionOrNull()?.message
                                ?: "تعذّر التنزيل — تأكد من الاتصال وحاول مرة أخرى."
                        }
                    }
                },
                modifier = Modifier.padding(top = 20.dp),
            )
        }
        val err = error
        if (err != null) {
            Text(err, color = Palette.Error, fontSize = 13.sp,
                modifier = Modifier.padding(top = 12.dp))
        }
    }
}

/**
 * مشغّل صوت/فيديو محلي (ExoPlayer من media3، بدون media3-ui غير
 * المتوفرة): سطح فيديو SurfaceView + عناصر تحكم مرسومة بتصميم التطبيق
 * (تشغيل/إيقاف، شريط تقدّم، أوقات، سرعة). يُحرَّر المشغّل عند مغادرة
 * الشاشة ويتوقف مؤقتاً عند إيقاف النشاط (خروج/قفل شاشة).
 */
@Composable
fun MediaScreen(state: AppState, nav: NavController, fileId: String) {
    val file = Catalog.fileById(fileId)
    Column(Modifier.fillMaxSize().background(Palette.Background)) {
        MediaTopBar(file?.displayName ?: "مشغّل الوسائط") { nav.popBackStack() }
        if (file == null) {
            Text("الملف غير موجود في الفهرس.", color = Palette.TextSecondary,
                modifier = Modifier.padding(16.dp))
            return@Column
        }
        DownloadGate(
            state = state, file = file,
            actionLabel = "تنزيل وتشغيل",
            glyph = if (file.isVideo) Glyph.VIDEO else Glyph.AUDIO,
        ) {
            MediaPlayer(state, file, it)
        }
    }
}

@Composable
private fun MediaPlayer(state: AppState, file: LibFile, onCorrupt: () -> Unit) {
    val ctx = LocalContext.current
    val local = remember(file.id) { Downloader.localFile(ctx, file) }
    var isPlaying by remember(file.id) { mutableStateOf(false) }
    var buffering by remember(file.id) { mutableStateOf(true) }
    var ended by remember(file.id) { mutableStateOf(false) }
    var positionMs by remember(file.id) { mutableStateOf(0L) }
    var durationMs by remember(file.id) { mutableStateOf(0L) }
    var speed by remember(file.id) { mutableStateOf(1f) }
    var aspect by remember(file.id) { mutableStateOf(16f / 9f) }
    var playerError by remember(file.id) { mutableStateOf<String?>(null) }
    var scrubbing by remember(file.id) { mutableStateOf(false) }
    var scrubFraction by remember(file.id) { mutableStateOf(0f) }
    val player = remember(file.id) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(local)))
            prepare()
            playWhenReady = true
        }
    }

    // إبقاء الشاشة مضيئة أثناء الفيديو فقط.
    DisposableEffect(file.id, file.isVideo) {
        val window = (ctx as? Activity)?.window
        if (file.isVideo) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (file.isVideo) window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                ended = playbackState == Player.STATE_ENDED
                if (playbackState == Player.STATE_READY && player.duration > 0) {
                    durationMs = player.duration
                }
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect = videoSize.width.toFloat() * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                playerError = "تعذّر تشغيل هذا الملف — قد يكون التنزيل غير مكتمل. " +
                    "احذف التنزيل وحاول من جديد."
            }
        }
        player.addListener(listener)
        // إيقاف مؤقت عند مغادرة التطبيق/قفل الشاشة (لا تشغيل في الخلفية).
        val activity = ctx as? androidx.activity.ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                try { player.pause() } catch (_: Throwable) { }
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
            try { player.removeListener(listener) } catch (_: Throwable) { }
            try { player.release() } catch (_: Throwable) { }
        }
    }

    LaunchedEffect(player) {
        while (true) {
            try {
                if (!scrubbing) positionMs = player.currentPosition.coerceAtLeast(0)
                val d = player.duration
                if (d > 0) durationMs = d
            } catch (_: Throwable) { }
            delay(500)
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (file.isVideo) {
            Box(
                Modifier.fillMaxWidth()
                    .aspectRatio(aspect.coerceIn(0.5f, 2.4f))
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { c -> SurfaceView(c).also { player.setVideoSurfaceView(it) } },
                    modifier = Modifier.fillMaxSize(),
                )
                if (buffering && playerError == null) {
                    CircularProgressIndicator(color = Palette.Accent)
                }
            }
        } else {
            Column(
                Modifier.fillMaxWidth().padding(top = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(150.dp).clip(RoundedCornerShape(36.dp))
                        .background(Palette.AccentTint)
                        .border(1.dp, Palette.CardBorder, RoundedCornerShape(36.dp)),
                    contentAlignment = Alignment.Center,
                ) { GlyphIcon(Glyph.AUDIO, Palette.Accent, 84.dp) }
                if (buffering && playerError == null) {
                    CircularProgressIndicator(
                        color = Palette.Accent,
                        modifier = Modifier.padding(top = 16.dp).size(28.dp),
                    )
                }
            }
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(file.displayName, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                color = Palette.TextPrimary)
            Text("${file.grade} · ${file.category}", fontSize = 12.sp,
                color = Palette.TextSecondary, modifier = Modifier.padding(top = 3.dp))

            val err = playerError
            if (err != null) {
                Text(err, color = Palette.Error, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 10.dp))
                AppOutlinedButton(
                    text = "حذف التنزيل وإعادة المحاولة",
                    onClick = {
                        try { player.stop() } catch (_: Throwable) { }
                        Downloader.delete(ctx, file)
                        state.bump()
                        onCorrupt()
                    },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            // شريط التقدّم من اليسار لليمين كما في كل المشغّلات.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Text(formatMediaTime(positionMs), color = Palette.TextSecondary, fontSize = 13.sp,
                        maxLines = 1, softWrap = false)
                    val fraction = when {
                        scrubbing -> scrubFraction
                        durationMs > 0 -> (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                        else -> 0f
                    }
                    Slider(
                        value = fraction,
                        onValueChange = { scrubbing = true; scrubFraction = it },
                        onValueChangeFinished = {
                            if (durationMs > 0) {
                                player.seekTo((scrubFraction * durationMs).toLong())
                                ended = false
                            }
                            scrubbing = false
                        },
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = Palette.Accent,
                            activeTrackColor = Palette.Accent,
                            inactiveTrackColor = Palette.CardBorder,
                        ),
                    )
                    Text(formatMediaTime(durationMs), color = Palette.TextSecondary, fontSize = 13.sp,
                        maxLines = 1, softWrap = false)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppOutlinedButton("رجوع 10 ثوانٍ", onClick = {
                    player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0))
                    ended = false
                })
                Box(
                    modifier = Modifier.size(68.dp).clip(CircleShape)
                        .background(brandBrush())
                        .clickable {
                            when {
                                ended -> { player.seekTo(0); ended = false; player.play() }
                                player.isPlaying -> player.pause()
                                else -> player.play()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        when {
                            ended -> "إعادة"
                            isPlaying -> "إيقاف"
                            else -> "تشغيل"
                        },
                        color = Palette.OnAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        maxLines = 1, softWrap = false,
                    )
                }
                AppOutlinedButton("تقديم 10 ثوانٍ", onClick = {
                    val target = player.currentPosition + 10_000
                    player.seekTo(if (durationMs > 0) target.coerceAtMost(durationMs) else target)
                })
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()),
            ) {
                Text("السرعة:", color = Palette.TextSecondary, fontSize = 13.sp,
                    maxLines = 1, softWrap = false)
                for (s in listOf(0.75f, 1f, 1.25f, 1.5f, 2f)) {
                    ChipButton(
                        text = if (s == 1f) "1x" else "${s}x",
                        selected = speed == s,
                        onClick = { speed = s; player.setPlaybackSpeed(s) },
                    )
                }
            }
        }
    }
}

/** عارض صورة بملء الشاشة: تنزيل أولاً عند الحاجة، ثم فكّ ترميز محلي. */
@Composable
fun ImageScreen(state: AppState, nav: NavController, fileId: String) {
    val file = Catalog.fileById(fileId)
    Column(Modifier.fillMaxSize().background(Palette.Background)) {
        MediaTopBar(file?.displayName ?: "صورة") { nav.popBackStack() }
        if (file == null) {
            Text("الملف غير موجود في الفهرس.", color = Palette.TextSecondary,
                modifier = Modifier.padding(16.dp))
            return@Column
        }
        DownloadGate(
            state = state, file = file,
            actionLabel = "تنزيل وعرض",
            glyph = Glyph.IMAGE,
        ) {
            ImageViewer(state, file, it)
        }
    }
}

@Composable
private fun ImageViewer(state: AppState, file: LibFile, onCorrupt: () -> Unit) {
    val ctx = LocalContext.current
    var bitmap by remember(file.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var error by remember(file.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(file.id) {
        val (bmp, err) = withContext(Dispatchers.IO) {
            try {
                val local: File = Downloader.localFile(ctx, file)
                // فكّ ترميز بمقياس مخفّض للصور الكبيرة حتى لا تنفد الذاكرة.
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(local.path, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val decoded = BitmapFactory.decodeFile(local.path, opts)
                if (decoded == null) null to "تعذّر عرض هذه الصورة — قد يكون التنزيل غير مكتمل."
                else decoded to null
            } catch (t: Throwable) {
                null to "تعذّر عرض هذه الصورة: ${t.message ?: t.javaClass.simpleName}"
            }
        }
        bitmap = bmp
        error = err
    }

    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val bmp = bitmap
        val err = error
        when {
            bmp != null -> Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = file.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            err != null -> Column(
                Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(err, color = Palette.Error, fontSize = 14.sp)
                AppOutlinedButton(
                    text = "حذف التنزيل وإعادة المحاولة",
                    onClick = {
                        Downloader.delete(ctx, file)
                        state.bump()
                        onCorrupt()
                    },
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            else -> CircularProgressIndicator(color = Palette.Accent)
        }
    }
}
