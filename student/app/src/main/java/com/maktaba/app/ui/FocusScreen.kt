package com.maktaba.app.ui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.navigation.NavController
import com.maktaba.app.AppState
import kotlinx.coroutines.delay

/**
 * وضع التركيز: مؤقّت بومودورو بسيط بلا مشتتات.
 * جلسة تركيز (25 دقيقة افتراضياً) ثم استراحة (5)، قابلة للتعديل،
 * عدّاد جلسات اليوم/الإجمالي، إبقاء الشاشة مضيئة اختيارياً،
 * وتنبيه صوتي/إشعار عند الاكتمال (اختياريان).
 */
private enum class FocusPhase { IDLE, FOCUS, BREAK, FOCUS_DONE, BREAK_DONE }

@Composable
fun FocusScreen(state: AppState, nav: NavController) {
    val store = state.store
    val ctx = LocalContext.current
    var workMin by remember { mutableStateOf(store.focusWorkMin) }
    var breakMin by remember { mutableStateOf(store.focusBreakMin) }
    var keepAwake by remember { mutableStateOf(store.focusKeepAwake) }
    var soundOn by remember { mutableStateOf(store.focusSound) }
    var notifyOn by remember { mutableStateOf(store.focusNotify) }
    var taskText by remember { mutableStateOf("") }

    var phase by remember { mutableStateOf(FocusPhase.IDLE) }
    var running by remember { mutableStateOf(false) }
    var totalSec by remember { mutableStateOf(workMin * 60) }
    var remainSec by remember { mutableStateOf(workMin * 60) }
    var endAtMs by remember { mutableStateOf(0L) }
    var sessionsToday by remember { mutableStateOf(store.focusSessionsToday()) }
    var sessionsTotal by remember { mutableStateOf(store.focusSessionsTotal()) }

    // إبقاء الشاشة مضيئة أثناء الجلسة إن اختار الطالب ذلك.
    DisposableEffect(running, keepAwake) {
        val activity = ctx as? android.app.Activity
        if (running && keepAwake) {
            try { activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            catch (_: Throwable) { }
        }
        onDispose {
            try { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            catch (_: Throwable) { }
        }
    }

    fun finishPhase() {
        running = false
        remainSec = 0
        if (soundOn) playFocusTone()
        when (phase) {
            FocusPhase.FOCUS -> {
                sessionsToday = try { store.recordFocusSession() }
                    catch (_: Throwable) { sessionsToday + 1 }
                sessionsTotal = try { store.focusSessionsTotal() }
                    catch (_: Throwable) { sessionsTotal + 1 }
                try { store.addPoints(10) } catch (_: Throwable) { }
                phase = FocusPhase.FOCUS_DONE
                if (notifyOn) postFocusNotification(
                    ctx, "اكتملت جلسة التركيز 🎉",
                    "أنجزت $workMin دقيقة تركيز — خد استراحة $breakMin دقيقة وارجع.",
                )
                state.bump()
            }
            FocusPhase.BREAK -> {
                phase = FocusPhase.BREAK_DONE
                if (notifyOn) postFocusNotification(
                    ctx, "انتهت الاستراحة",
                    "جاهز لجلسة تركيز جديدة؟ افتح وضع التركيز وابدأ.",
                )
            }
            else -> { }
        }
    }

    LaunchedEffect(running, endAtMs) {
        if (!running) return@LaunchedEffect
        while (running) {
            val left = ((endAtMs - System.currentTimeMillis() + 999) / 1000)
                .toInt().coerceAtLeast(0)
            remainSec = left
            if (left <= 0) {
                finishPhase()
                break
            }
            delay(250)
        }
    }

    fun startPhase(next: FocusPhase, minutes: Int) {
        phase = next
        totalSec = minutes * 60
        remainSec = minutes * 60
        endAtMs = System.currentTimeMillis() + minutes * 60_000L
        running = true
    }

    fun reset() {
        running = false
        phase = FocusPhase.IDLE
        totalSec = workMin * 60
        remainSec = workMin * 60
    }

    BackHandler(enabled = running) {
        // الخروج أثناء الجلسة يوقفها بصدق بدل ترك مؤقّت وهمي شغال.
        reset()
        nav.popBackStack()
    }

    Column(
        Modifier.fillMaxSize().background(Palette.Background)
            .verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TopCircleButton(onClick = { reset(); nav.popBackStack() }, size = 44.dp) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "رجوع",
                    tint = Palette.TextPrimary, modifier = Modifier.padding(11.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("وضع التركيز", color = Palette.TextPrimary,
                    fontWeight = FontWeight.Bold, fontSize = 19.sp,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                Text("ذاكر بتركيز، وخد استراحة — بدون مشتتات",
                    color = Palette.TextSecondary, fontSize = 12.sp,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(13.dp))
                    .background(Palette.AccentTint),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.TARGET, Palette.Accent, 26.dp) }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            when (phase) {
                FocusPhase.IDLE -> "جاهز تبدأ؟"
                FocusPhase.FOCUS -> if (running) "وقت التركيز 📚" else "متوقف مؤقتاً"
                FocusPhase.BREAK -> if (running) "استراحة ☕" else "الاستراحة متوقفة"
                FocusPhase.FOCUS_DONE -> "أحسنت! اكتملت الجلسة 🎉"
                FocusPhase.BREAK_DONE -> "انتهت الاستراحة — جاهز تكمل؟"
            },
            fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
        )
        if (taskText.isNotBlank() && phase != FocusPhase.IDLE) {
            Text(taskText, fontSize = 14.sp, color = Palette.Accent,
                modifier = Modifier.padding(top = 4.dp), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }

        // حلقة المؤقّت بتدرّج الهوية
        val frac = if (totalSec > 0) remainSec.toFloat() / totalSec else 0f
        Box(
            Modifier.padding(vertical = 18.dp).size(240.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val strokeW = 16.dp.toPx()
                val inset = strokeW / 2
                val arcSize = Size(size.width - strokeW, size.height - strokeW)
                drawArc(
                    color = Palette.CardBorder, startAngle = -90f, sweepAngle = 360f,
                    useCenter = false, topLeft = Offset(inset, inset), size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )
                drawArc(
                    brush = brandBrush(), startAngle = -90f,
                    sweepAngle = 360f * frac.coerceIn(0f, 1f),
                    useCenter = false, topLeft = Offset(inset, inset), size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "%02d:%02d".format(remainSec / 60, remainSec % 60),
                    fontSize = 52.sp, fontWeight = FontWeight.Bold,
                    color = Palette.TextPrimary, maxLines = 1, softWrap = false,
                )
                Text(
                    when (phase) {
                        FocusPhase.BREAK, FocusPhase.BREAK_DONE -> "استراحة $breakMin دقيقة"
                        else -> "تركيز $workMin دقيقة"
                    },
                    fontSize = 13.sp, color = Palette.TextSecondary,
                )
            }
        }

        // عدّاد الجلسات (حقيقي من التخزين المحلي)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FocusStat(Modifier.weight(1f), "$sessionsToday", "جلسات اليوم")
            FocusStat(Modifier.weight(1f), "$sessionsTotal", "جلساتك كلها")
            FocusStat(Modifier.weight(1f), "${sessionsToday * workMin}", "دقيقة تركيز اليوم")
        }
        if (sessionsToday > 0) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 10.dp),
            ) {
                repeat(minOf(sessionsToday, 12)) {
                    Box(
                        Modifier.size(12.dp).clip(RoundedCornerShape(50))
                            .background(Palette.Accent)
                    )
                }
                if (sessionsToday > 12) {
                    Text("+${sessionsToday - 12}", color = Palette.Accent,
                        fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        when (phase) {
            FocusPhase.IDLE, FocusPhase.BREAK_DONE -> {
                AppButton(
                    text = if (phase == FocusPhase.BREAK_DONE)
                        "ابدأ جلسة تركيز جديدة" else "ابدأ التركيز",
                    onClick = { startPhase(FocusPhase.FOCUS, workMin) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            FocusPhase.FOCUS, FocusPhase.BREAK -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (running) {
                        AppButton("إيقاف مؤقت", onClick = { running = false },
                            modifier = Modifier.weight(1f))
                    } else {
                        AppButton("استئناف", onClick = {
                            endAtMs = System.currentTimeMillis() + remainSec * 1000L
                            running = true
                        }, modifier = Modifier.weight(1f))
                    }
                    AppOutlinedButton("إنهاء", onClick = { reset() },
                        modifier = Modifier.weight(1f))
                }
                if (phase == FocusPhase.BREAK) {
                    AppTextButton("تخطي الاستراحة وابدأ التركيز", onClick = {
                        startPhase(FocusPhase.FOCUS, workMin)
                    }, modifier = Modifier.padding(top = 4.dp))
                }
            }
            FocusPhase.FOCUS_DONE -> {
                AppButton("ابدأ الاستراحة ($breakMin دقيقة)", onClick = {
                    startPhase(FocusPhase.BREAK, breakMin)
                }, modifier = Modifier.fillMaxWidth())
                AppOutlinedButton("جلسة تركيز أخرى طوالي", onClick = {
                    startPhase(FocusPhase.FOCUS, workMin)
                }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }

        if (phase == FocusPhase.IDLE || phase == FocusPhase.BREAK_DONE) {
            Spacer(Modifier.height(18.dp))
            Card(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, Palette.CardBorder),
                colors = CardDefaults.cardColors(containerColor = Palette.Card),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("إعدادات الجلسة", fontWeight = FontWeight.Bold,
                        color = Palette.TextPrimary)
                    OutlinedTextField(
                        value = taskText, onValueChange = { taskText = it.take(80) },
                        label = { Text("شنو حتذاكر؟ (اختياري)", maxLines = 1) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    )
                    Text("مدة التركيز: $workMin دقيقة", fontSize = 13.sp,
                        color = Palette.TextSecondary,
                        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        listOf(15, 25, 35, 45, 60).forEach { m ->
                            ChipButton("$m", selected = workMin == m, onClick = {
                                workMin = m; store.focusWorkMin = m
                                totalSec = m * 60; remainSec = m * 60
                            })
                        }
                        ChipButton("−5", selected = false, onClick = {
                            workMin = (workMin - 5).coerceAtLeast(5)
                            store.focusWorkMin = workMin
                            totalSec = workMin * 60; remainSec = workMin * 60
                        })
                        ChipButton("+5", selected = false, onClick = {
                            workMin = (workMin + 5).coerceAtMost(120)
                            store.focusWorkMin = workMin
                            totalSec = workMin * 60; remainSec = workMin * 60
                        })
                    }
                    Text("مدة الاستراحة: $breakMin دقيقة", fontSize = 13.sp,
                        color = Palette.TextSecondary,
                        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        listOf(5, 10, 15).forEach { m ->
                            ChipButton("$m", selected = breakMin == m, onClick = {
                                breakMin = m; store.focusBreakMin = m
                            })
                        }
                        ChipButton("−1", selected = false, onClick = {
                            breakMin = (breakMin - 1).coerceAtLeast(1)
                            store.focusBreakMin = breakMin
                        })
                        ChipButton("+1", selected = false, onClick = {
                            breakMin = (breakMin + 1).coerceAtMost(60)
                            store.focusBreakMin = breakMin
                        })
                    }
                    FocusSwitch("إبقاء الشاشة مضيئة أثناء الجلسة", keepAwake) {
                        keepAwake = it; store.focusKeepAwake = it
                    }
                    FocusSwitch("صوت عند انتهاء الجلسة", soundOn) {
                        soundOn = it; store.focusSound = it
                    }
                    FocusSwitch("إشعار عند انتهاء الجلسة", notifyOn) {
                        notifyOn = it; store.focusNotify = it
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun FocusStat(modifier: Modifier, value: String, label: String) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Palette.CardBorder),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                color = Palette.Accent, maxLines = 1, softWrap = false)
            Text(label, fontSize = 11.sp, color = Palette.TextSecondary,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun FocusSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
    ) {
        Text(label, fontSize = 14.sp, color = Palette.TextPrimary,
            modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun playFocusTone() {
    try {
        val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
        tone.startTone(ToneGenerator.TONE_PROP_BEEP, 600)
        // تحرير بعد انتهاء النغمة حتى لا يتسرب المورد.
        Thread {
            try { Thread.sleep(900) } catch (_: Throwable) { }
            try { tone.release() } catch (_: Throwable) { }
        }.start()
    } catch (_: Throwable) { }
}

private fun postFocusNotification(context: Context, title: String, body: String) {
    try {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(
                    "focus_timer", "وضع التركيز",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply { description = "تنبيه انتهاء جلسة التركيز أو الاستراحة" }
            )
        }
        val open = Intent(context, com.maktaba.app.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(com.maktaba.app.MainActivity.EXTRA_OPEN_ROUTE, "focus")
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        val content = PendingIntent.getActivity(context, 7401, open, flags)
        val notif = NotificationCompat.Builder(context, "focus_timer")
            .setSmallIcon(com.maktaba.app.R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(content)
            .setAutoCancel(true)
            .build()
        nm.notify(7401, notif)
    } catch (_: Throwable) {
        // بلا إذن إشعارات: التنبيه داخل التطبيق والصوت يكفيان.
    }
}
