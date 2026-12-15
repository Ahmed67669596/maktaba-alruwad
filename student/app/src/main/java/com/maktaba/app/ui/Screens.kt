package com.maktaba.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.maktaba.app.AppState
import com.maktaba.app.data.Catalog
import com.maktaba.app.data.Downloader
import com.maktaba.app.data.LibFile
import com.maktaba.app.data.Question
import com.maktaba.app.data.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SectionTitle(t: String) {
    Text(t, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
fun FileRow(state: AppState, nav: NavController, file: LibFile, showDownload: Boolean = true) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // تحصين قراءات الصف: أي خطأ هنا يجب ألا يهرب من التركيب فيقتل التطبيق
    // (المكتبة أول مكان يُركَّب فيه FileRow على تثبيت جديد).
    val downloaded = try { Downloader.isDownloaded(ctx, file) } catch (t: Throwable) { false }
    val isNew = try { file.id in state.store.newIds() } catch (_: Throwable) { false }
    val hidden = try { file.id in state.store.hiddenIds() } catch (_: Throwable) { false }
    val sizeText = try { Catalog.formatSize(file.size) } catch (_: Throwable) { "" }
    if (hidden) return
    // بطاقة كتاب كما في التصميم المرجعي: أيقونة مستند خضراء يميناً داخل
    // مربع مظلّل، عنوان أبيض عريض، سطر فرعي رمادي، تنزيل + سهم يساراً.
    // التوجيه حسب النوع: PDF للقارئ، صوت/فيديو للمشغّل، صورة للعارض.
    // الوسائط والصور تُفتح حتى قبل التنزيل (شاشتها تعرض «تنزيل وتشغيل»)،
    // أما الكتاب فيُفتح بعد تنزيله كما كان.
    fun openFile() {
        try { state.store.setNew(file.id, false) } catch (_: Throwable) { }
        nav.navigate(file.openRoute)
    }
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
            .clickable {
                if (downloaded || !file.isPdf) openFile()
            },
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.CardBorder),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(56.dp).clip(RoundedCornerShape(14.dp))
                        .background(Palette.AccentTint),
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(
                        when {
                            file.isAudio -> Glyph.AUDIO
                            file.isVideo -> Glyph.VIDEO
                            file.isImage -> Glyph.IMAGE
                            else -> Glyph.DOC
                        },
                        Palette.Accent, 30.dp,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(file.name, fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${file.subject} · ${file.typeLabel} · $sizeText",
                        fontSize = 12.sp, color = Palette.TextSecondary, maxLines = 1, softWrap = false,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    if (isNew) Text("جديد", color = Palette.Accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    if (file.isMedia || file.isImage) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 6.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Palette.AccentTint)
                                .clickable { openFile() }
                                .padding(horizontal = 10.dp, vertical = 5.dp)) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = "تشغيل",
                                tint = Palette.Accent, modifier = Modifier.size(18.dp))
                            Text(if (file.isImage) "عرض الصورة" else "تشغيل",
                                color = Palette.Accent, fontWeight = FontWeight.Bold,
                                fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
                // مشاركة واتساب ظاهرة على كل بطاقة ملف (رابط الملف + رابط التطبيق).
                AppTextButton("مشاركة", onClick = {
                    com.maktaba.app.data.Share.file(ctx, file)
                })
                if (downloaded) {
                    IconButton(onClick = { openFile() }) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "فتح", tint = Palette.Accent)
                    }
                } else if (showDownload) {
                    val p = progress
                    if (p != null) {
                        CircularProgressIndicator(progress = p, color = Palette.Accent,
                            modifier = Modifier.size(28.dp).padding(2.dp))
                    } else {
                        IconButton(onClick = {
                            scope.launch {
                                error = null
                                val r = Downloader.download(ctx, file) { p -> progress = p }
                                progress = null
                                if (r.isSuccess) {
                                    state.store.addPoints(5)
                                    try { state.store.setNew(file.id, false) } catch (_: Throwable) { }
                                    state.bump()
                                }
                                else error = r.exceptionOrNull()?.message
                            }
                        }) { GlyphIcon(Glyph.DOWNLOAD, Palette.TextSecondary, 26.dp) }
                    }
                }
                GlyphIcon(Glyph.CHEVRON, Palette.TextSecondary, 22.dp)
            }
            val errText = error
            if (errText != null) Text(errText, color = Palette.Error, fontSize = 12.sp)
        }
    }
}

// ---------------- الرئيسية: لوحة الطالب ----------------
@Composable
private fun StatCard(modifier: Modifier, value: String, label: String) {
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
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Palette.Accent,
                maxLines = 1, softWrap = false)
            Text(label, fontSize = 11.sp, color = Palette.TextSecondary,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun QuickAction(modifier: Modifier, glyph: Glyph, label: String, onClick: () -> Unit) {
    Card(
        modifier = modifier.clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Palette.CardBorder),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(Palette.AccentTint),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(glyph, Palette.Accent, 25.dp) }
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** سطر التحية الفرعي: عدّاد الامتحان إن ضُبط موعده في «خطتي»، وإلا تحفيز يومي. */
private fun homeSubtitle(store: Store): String {
    val exam = store.examDate
    if (exam > 0) {
        val examDay = Math.floorDiv(exam, 86_400_000L)
        val days = (examDay - com.maktaba.app.data.epochDayNow()).toInt()
        return when {
            days > 1 -> "واصل من وين وقفت — باقي $days يوم للامتحان"
            days == 1 -> "واصل من وين وقفت — امتحانك بكرة، بالتوفيق!"
            days == 0 -> "امتحانك اليوم — بالتوفيق، أنت جاهز!"
            else -> "واصل من وين وقفت — خطوة صغيرة كل يوم تصنع الفرق"
        }
    }
    val lines = listOf(
        "واصل من وين وقفت — خطوة صغيرة كل يوم تصنع الفرق",
        "كل صفحة تقرأها اليوم تقرّبك من هدفك",
        "المذاكرة القليلة كل يوم خير من الكثير مرة واحدة",
        "ابدأ بدرس واحد، والباقي بيجي براهو",
    )
    return lines[(com.maktaba.app.data.epochDayNow() % lines.size).toInt()]
}

@Composable
fun HomeScreen(state: AppState, nav: NavController) {
    val store = state.store
    val ctx = LocalContext.current
    val refresh = state.refresh // اشتراك في إعادة الرسم بعد أي تغيير
    val newFiles = remember(refresh) {
        Catalog.allFiles.filter { it.id in store.newIds() && it.id !in store.hiddenIds() }
    }
    val tasks = store.planTasks()
    val done = tasks.count { it.done }
    val goal = store.dailyGoal
    val readToday = store.readTodayPages()
    val hour = remember { java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) }
    val greeting = if (hour in 5..11) "صباح الخير" else "مساء الخير"
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("$greeting 👋", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
        Text(homeSubtitle(store), color = Palette.TextSecondary, fontSize = 13.sp,
            modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(14.dp))
        AnnouncementCard(state)
        StudentProfilePromptCard(state, nav)
        // إحصائيات حقيقية من بيانات الطالب المحلية — لا أرقام مخترعة.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatCard(Modifier.weight(1f), "${store.streakDays()}", "أيام متتالية")
            StatCard(Modifier.weight(1f), "${store.points}", "نقطة")
            StatCard(Modifier.weight(1f), "${store.curriculumProgressPercent()}٪", "إنجاز المنهج")
        }
        SectionTitle("أكمل القراءة")
        ContinueReadingCard(state, nav)
        Spacer(Modifier.height(10.dp))
        DailyQuestionCard(state)
        SectionTitle("اختصارات سريعة")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickAction(Modifier.weight(1f), Glyph.EXAM, "امتحان محاكاة بزمن") { nav.navigate("exam") }
            QuickAction(Modifier.weight(1f), Glyph.LAYERS, "بطاقات الحفظ") { nav.navigate("flashcards") }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickAction(Modifier.weight(1f), Glyph.NOTEBOOK, "دفتر الذكاء الاصطناعي") { nav.navigate("notebook") }
            QuickAction(Modifier.weight(1f), Glyph.CALENDAR, "خطتي") { nav.navigate("plan") }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickAction(Modifier.weight(1f), Glyph.TARGET, "وضع التركيز") { nav.navigate("focus") }
            QuickAction(Modifier.weight(1f), Glyph.QUIZ, "اختبر نفسك") { nav.navigate("selftest") }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickAction(Modifier.weight(1f), Glyph.BOOK, "بحث شامل في الكتب") { nav.navigate("search") }
            QuickAction(Modifier.weight(1f), Glyph.HELP, "شارك التطبيق واتساب") {
                com.maktaba.app.data.Share.app(ctx)
            }
        }
        SectionTitle("مهام اليوم ($done/${tasks.size})")
        Text("هدف اليوم: $readToday / $goal صفحات", fontSize = 13.sp, color = Palette.TextSecondary)
        GradientProgress(
            progress = (readToday.toFloat() / goal.coerceAtLeast(1)).coerceIn(0f, 1f),
            modifier = Modifier.padding(vertical = 6.dp),
        )
        if (tasks.isEmpty()) Text("لا مهام بعد — ولّد خطة ذكية أو أضف مهمة من تبويب «خطتي».", color = Palette.TextSecondary)
        // مهام اليوم المستحقة أولاً (خطة ذكية)، وإلا أول مهامك.
        val todayDay = com.maktaba.app.data.epochDayNow()
        val dueToday = tasks.filter { it.dueDay in 1..todayDay }
        (if (dueToday.isNotEmpty()) dueToday else tasks).take(3).forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = t.done, onCheckedChange = { store.toggleTask(t.id); state.bump() })
                Text(t.title)
            }
        }
        if (newFiles.isNotEmpty()) {
            SectionTitle("كتب جديدة وصلت")
            newFiles.take(3).forEach { FileRow(state, nav, it) }
        }
        SectionTitle("تحدي الأسبوع")
        listOf(
            "اقرأ 20 صفحة هذا الأسبوع",
            "ولّد مجموعة أسئلة من مادة وراجعها",
            "راجع بطاقاتك المستحقة كل يوم",
            "أكمل امتحاناً محاكى واحداً",
        ).forEach { Text("• $it", modifier = Modifier.padding(vertical = 2.dp)) }
    }
}

/** أحدث كتاب قُرئ مع موضعه؛ حالة فارغة ودودة إن لم تبدأ القراءة بعد. */
@Composable
private fun ContinueReadingCard(state: AppState, nav: NavController) {
    val store = state.store
    val ctx = LocalContext.current
    val refresh = state.refresh
    val file = remember(refresh) {
        try {
            val hidden = store.hiddenIds()
            Catalog.allFiles
                .filter { it.id !in hidden && (store.lastReadAt(it.id) > 0 || store.lastPage(it.id) > 0) }
                .sortedWith(compareByDescending<LibFile> { store.lastReadAt(it.id) }
                    .thenByDescending { store.lastPage(it.id) })
                .firstOrNull { Downloader.isDownloaded(ctx, it.id) }
        } catch (_: Throwable) { null }
    }
    if (file == null) {
        Card(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, Palette.CardBorder),
            colors = CardDefaults.cardColors(containerColor = Palette.Card),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("لسه ما بديت قراءة", fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                Text("نزّل كتاباً من المكتبة وابدأ — وحتلقاه هنا تكمل من وين وقفت.",
                    fontSize = 13.sp, color = Palette.TextSecondary, modifier = Modifier.padding(top = 4.dp))
                AppButton("تصفح المكتبة", onClick = { nav.navigate("library") },
                    modifier = Modifier.padding(top = 10.dp))
            }
        }
        return
    }
    val page = store.lastPage(file.id) + 1
    val total = store.pageCount(file.id)
    Card(
        modifier = Modifier.fillMaxWidth().clickable { nav.navigate("reader/${file.id}") },
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.CardBorder),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Palette.AccentTint),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.DOC, Palette.Accent, 30.dp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(file.name, fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (total > 0) "صفحة $page من $total" else "وصلت لصفحة $page",
                    fontSize = 12.sp, color = Palette.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (total > 0) {
                    GradientProgress(
                        progress = (page.toFloat() / total).coerceIn(0f, 1f),
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            GlyphIcon(Glyph.CHEVRON, Palette.TextSecondary, 22.dp)
        }
    }
}

/**
 * سؤال اليوم: سؤال واحد يومياً بالتناوب الحتمي حسب التاريخ — من أسئلة
 * السحابة المعتمدة من الأدمن فقط. لا أسئلة مدمجة (قرار أحمد: برا المقرر):
 * إن لم توجد أسئلة معتمدة تُخفى البطاقة بالكامل.
 * إجابة واحدة في اليوم ونقاطها مرة واحدة (تُحفظ محلياً).
 */
@Composable
private fun DailyQuestionCard(state: AppState) {
    val store = state.store
    val refresh = state.refresh
    val today = com.maktaba.app.data.epochDayNow()
    val picked = remember(refresh, today) {
        try {
            val cloud = com.maktaba.app.data.CloudSync.questions
                .filter { it.kind != "essay" && it.options.size >= 2 && it.answer in it.options.indices }
                .sortedBy { it.id }
            if (cloud.isEmpty()) null
            else {
                // dailyQuestionId محسوم في CloudSync: تقويم اليوم أولاً،
                // ثم تثبيت الأدمن، وإلا التناوب الحتمي حسب التاريخ.
                val pin = com.maktaba.app.data.CloudSync.dailyQuestionId
                val pinned = pin?.let { p ->
                    cloud.firstOrNull { it.id == "cloud-$p" || it.id == p }
                }
                (pinned ?: cloud[(today % cloud.size).toInt()]) to true
            }
        } catch (_: Throwable) { null }
    }
    val (q, fromCloud) = picked ?: return
    val answeredToday = store.dailyAnsweredDay() == today
    val chosen = if (answeredToday) store.dailyAnsweredChoice() else -1
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.Cyan.copy(alpha = 0.55f)),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
    ) {
        Column(
            Modifier.clip(RoundedCornerShape(18.dp)).background(
                androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(Color(0xFF14532D), Color(0xFF0B2E3A))
                )
            ).padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("سؤال اليوم", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                Spacer(Modifier.weight(1f))
                Text(
                    "معتمد",
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Palette.OnAccent,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Palette.Accent)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
            Text(q.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Palette.TextPrimary,
                modifier = Modifier.padding(top = 8.dp))
            if (!answeredToday) {
                Text("جاوب واكسب 10 نقاط", fontSize = 12.sp, color = Color(0xFFBFE8CC),
                    modifier = Modifier.padding(top = 2.dp))
            }
            q.options.forEachIndexed { i, opt ->
                val bg = when {
                    !answeredToday -> Palette.Card
                    i == q.answer -> Color(0xFF1E4630)
                    i == chosen -> Color(0xFF4A2323)
                    else -> Palette.Card
                }
                Card(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        .clickable(enabled = !answeredToday) {
                            if (store.recordDailyAnswer(i) && i == q.answer) store.addPoints(10)
                            state.bump()
                        },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (answeredToday && i == q.answer) Palette.Accent else Palette.CardBorder,
                    ),
                    colors = CardDefaults.cardColors(containerColor = bg),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    ) {
                        Text(opt, color = Palette.TextPrimary, modifier = Modifier.weight(1f))
                        if (answeredToday && i == q.answer)
                            Text("✓", color = Palette.Accent, fontWeight = FontWeight.Bold)
                        if (answeredToday && i == chosen && i != q.answer)
                            Text("✗", color = Palette.Error, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (answeredToday) {
                Text(
                    if (chosen == q.answer) "إجابة صحيحة! +10 نقاط — سؤال جديد بكرة."
                    else "إجابة خاطئة — الصحيحة مميّزة بالأخضر. سؤال جديد بكرة.",
                    fontWeight = FontWeight.Bold,
                    color = if (chosen == q.answer) Palette.Accent else Palette.Error,
                    modifier = Modifier.padding(top = 10.dp),
                )
                if (q.explanation.isNotBlank()) {
                    Text("الشرح: ${q.explanation}", fontSize = 13.sp, color = Color(0xFFD7E8DC),
                        modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}


/**
 * أحدث إعلان فعّال من الأدمن (يصل مع المزامنة السحابية ويُحفظ أوفلاين).
 * قابل للإخفاء لكل إعلان على حدة ويُحفظ الإخفاء محلياً؛ إن لم يوجد
 * إعلان أو أُخفي الأحدث وكل ما قبله لا تظهر البطاقة إطلاقاً.
 */
@Composable
private fun AnnouncementCard(state: AppState) {
    val store = state.store
    val refresh = state.refresh
    val ann = remember(refresh) {
        try {
            val dismissed = store.dismissedAnnouncementIds()
            com.maktaba.app.data.CloudSync.announcements
                .firstOrNull {
                    it.id !in dismissed &&
                        com.maktaba.app.data.Targeting.matches(
                            it.targetStage, it.targetGrade,
                            store.studentStage, store.studentGrade)
                }
        } catch (_: Throwable) { null }
    } ?: return
    Card(
        Modifier.fillMaxWidth().padding(bottom = 14.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.Cyan.copy(alpha = 0.55f)),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
    ) {
        Column(
            Modifier.clip(RoundedCornerShape(18.dp)).background(
                androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(Color(0xFF123528), Color(0xFF0B2E3A))
                )
            ).padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "إعلان",
                    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Palette.OnAccent,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(brandBrush())
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
                Spacer(Modifier.weight(1f))
                AppTextButton("إخفاء", onClick = {
                    store.dismissAnnouncement(ann.id); state.bump()
                }, textColor = Palette.TextSecondary)
            }
            Text(ann.title, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                color = Palette.TextPrimary, modifier = Modifier.padding(top = 6.dp))
            if (ann.body.isNotBlank()) {
                Text(ann.body, fontSize = 14.sp, color = Color(0xFFD7E8DC),
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}


/**
 * اختيار مرحلة الطالب وصفه: يحدد اشتراكات الإشعارات المستهدفة
 * (مواضيع المرحلة والصف) والإعلانات التي تظهر له. التغيير يلغي اشتراك
 * المواضيع القديمة فوراً عبر Push.syncSubscription.
 */
@Composable
fun StudentProfileCard(state: AppState) {
    val store = state.store
    val ctx = LocalContext.current
    val refresh = state.refresh
    var stage by remember(refresh) { mutableStateOf(store.studentStage) }
    var grade by remember(refresh) { mutableStateOf(store.studentGrade) }
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.CardBorder),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (grade.isBlank()) "حدّد مرحلتك وصفك"
                else "أنت في: $grade",
                fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
            )
            Text(
                "عشان توصلك الإعلانات والإشعارات الخاصة بصفك بس، وما يزعجك كلام صفوف تانية.",
                fontSize = 12.sp, color = Palette.TextSecondary,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                Catalog.stages.forEach { st ->
                    ChipButton(st.name.replace("المرحلة ", ""),
                        selected = stage == st.name,
                        onClick = {
                            stage = st.name
                            if (Catalog.stages.firstOrNull { it.name == st.name }
                                    ?.grades?.none { it.name == grade } == true) {
                                grade = ""
                            }
                        })
                }
            }
            val grades = Catalog.stages.firstOrNull { it.name == stage }?.grades
                ?: emptyList()
            if (grades.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    grades.chunked(2).forEach { pair ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            pair.forEach { g ->
                                ChipButton(g.name, selected = grade == g.name,
                                    onClick = {
                                        grade = g.name
                                        store.studentStage = stage
                                        store.studentGrade = g.name
                                        try {
                                            com.maktaba.app.push.Push.syncSubscription(
                                                ctx, store.notifyNewContent, stage, g.name)
                                        } catch (_: Throwable) { }
                                        state.bump()
                                    },
                                    modifier = Modifier.weight(1f))
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            if (grade.isNotBlank()) {
                Text("✓ محفوظ — إشعارات $grade مفعّلة، وإعلانات الصفوف التانية ما حتظهر ليك.",
                    fontSize = 12.sp, color = Palette.Accent,
                    modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
}

/** بطاقة تنبيه في الرئيسية تظهر فقط حتى يحدد الطالب صفه. */
@Composable
private fun StudentProfilePromptCard(state: AppState, nav: NavController) {
    val refresh = state.refresh
    if (remember(refresh) { state.store.studentGrade }.isNotBlank()) return
    var expanded by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth().padding(bottom = 14.dp)
            .clickable { expanded = !expanded },
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.Cyan.copy(alpha = 0.55f)),
        colors = CardDefaults.cardColors(containerColor = Palette.AccentTint),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("حدّد صفك عشان توصلك إشعارات صفك بس 📣",
                fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
            Text("اضغط هنا واختر مرحلتك وصفك — ثواني وخلاص.",
                fontSize = 12.sp, color = Palette.TextSecondary,
                modifier = Modifier.padding(top = 4.dp))
            if (expanded) {
                Spacer(Modifier.height(10.dp))
                StudentProfileCard(state)
            }
        }
    }
}

// ---------------- المكتبة ----------------
/** بطاقة «اختبر نفسك» داخل قسم الصف في المكتبة، كفئة من فئاته. */
@Composable
private fun SelfTestEntryCard(gradeName: String?, onOpen: (String?) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
            .clickable { onOpen(gradeName) },
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.MenuBorder),
        colors = CardDefaults.cardColors(containerColor = Palette.AccentTint),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(14.dp))
                    .background(Palette.Card),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.QUIZ, Palette.Accent, 30.dp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (gradeName == null) "اختبر نفسك"
                    else "اختبر نفسك — $gradeName",
                    fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (gradeName == null) "اختر الصف ثم المادة — أسئلة تعمل أوفلاين"
                    else "أسئلة $gradeName حسب المادة — تعمل أوفلاين",
                    fontSize = 12.sp, color = Palette.TextSecondary,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            GlyphIcon(Glyph.CHEVRON, Palette.TextSecondary, 22.dp)
        }
    }
}

/**
 * منتقي كتاب بنفس أزرار المكتبة: المراحل ← الصفوف ← المواد ← الكتاب.
 * stageData: مرحلة ← (صف ← كتبه الدراسية). يعيد الاختيار عبر onPick.
 */
@Composable
fun BookPickerButtons(
    stageData: List<Pair<String, List<Pair<String, List<LibFile>>>>>,
    subjectOf: (LibFile) -> String,
    onPick: (stage: String, grade: String, subject: String, book: LibFile?) -> Unit,
) {
    var level by remember(stageData) { mutableStateOf(0) }
    var stageName by remember(stageData) { mutableStateOf(stageData.lastOrNull()?.first ?: "") }
    var gradeName by remember(stageData) { mutableStateOf("") }
    var subjectName by remember(stageData) { mutableStateOf("") }
    val grades = stageData.firstOrNull { it.first == stageName }?.second ?: emptyList()
    val gradeBooks = grades.firstOrNull { it.first == gradeName }?.second ?: emptyList()
    val subjects = gradeBooks.groupBy { subjectOf(it) }.entries
        .sortedWith(compareBy({ Catalog.subjectRank(it.key) }, { it.key }))
        .map { it.key to it.value }
    val subjectBooks = subjects.firstOrNull { it.first == subjectName }?.second ?: emptyList()
    val crumbs = mutableListOf("المرحلة")
    if (level >= 1) crumbs.add(stageName.replace("المرحلة ", ""))
    if (level >= 2) crumbs.add(gradeName)
    if (level >= 3) crumbs.add(subjectName)
    Breadcrumb(crumbs) { i -> level = i }
    when (level) {
        0 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            stageData.forEach { (name, gs) ->
                NavBigButton(name, "${gs.size} صف", when {
                    name.contains("ابتدائية") -> Glyph.BOOK
                    name.contains("متوسطة") -> Glyph.LAYERS
                    else -> Glyph.LIBRARY
                }, accent = name.contains("ثانوية"), modifier = Modifier.fillMaxWidth()) {
                    stageName = name; gradeName = ""; subjectName = ""; level = 1
                }
            }
        }
        1 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            grades.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { (name, books) ->
                        NavBigButton(name, "${books.size} كتاب", Glyph.LAYERS,
                            accent = name.contains("الثالث"), modifier = Modifier.weight(1f)) {
                            gradeName = name; subjectName = ""; level = 2
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        2 -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            subjects.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { (name, books) ->
                        NavBigButton(name, "${books.size} كتاب", subjectGlyph(name),
                            modifier = Modifier.weight(1f)) {
                            subjectName = name
                            if (books.size == 1) {
                                onPick(stageName, gradeName, name, books.first()); level = 3
                            } else level = 3
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (subjectBooks.size <= 1) {
                Text("الكتاب المختار: ${subjectBooks.firstOrNull()?.name ?: "—"}",
                    color = Palette.TextSecondary, fontSize = 13.sp)
                AppOutlinedButton("تغيير المادة", onClick = { level = 2 })
            } else {
                subjectBooks.forEach { b ->
                    NavBigButton(
                        b.name.replace(Regex("(?i)\\.pdf$"), ""),
                        "${Catalog.formatSize(b.size)}", Glyph.BOOK,
                        modifier = Modifier.fillMaxWidth(),
                    ) { onPick(stageName, gradeName, subjectName, b) }
                }
            }
        }
    }
}

@Composable
fun NavBigButton(
    title: String, subtitle: String, glyph: Glyph, accent: Boolean = false,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    Card(
        modifier = modifier.clickable { onClick() },
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, if (accent) Palette.Accent else Palette.CardBorder),
        colors = CardDefaults.cardColors(
            containerColor = if (accent) Palette.AccentTint else Palette.Card),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(58.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (accent) Palette.Card else Palette.AccentTint),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(glyph, Palette.Accent, 32.dp) }
            Text(title, fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
                fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 10.dp))
            if (subtitle.isNotBlank()) Text(subtitle, fontSize = 12.sp,
                color = Palette.TextSecondary, maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
fun Breadcrumb(parts: List<String>, onTap: (Int) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(vertical = 4.dp),
    ) {
        parts.forEachIndexed { i, p ->
            val last = i == parts.lastIndex
            Text(
                p, fontSize = 13.sp,
                fontWeight = if (last) FontWeight.Bold else FontWeight.Normal,
                color = if (last) Palette.Accent else Palette.TextSecondary,
                maxLines = 1, softWrap = false,
                modifier = Modifier.clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !last) { onTap(i) }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
            if (!last) Text("‹", color = Palette.TextSecondary, fontSize = 14.sp)
        }
    }
}

fun subjectGlyph(subject: String): Glyph = when {
    subject.contains("تحفيزية") -> Glyph.VIDEO
    subject.contains("أدلة") -> Glyph.CALENDAR
    subject.contains("حاسوب") || subject.contains("تقنية") -> Glyph.GRID
    subject.contains("هندسية") || subject.contains("فنون") -> Glyph.LAYERS
    subject.contains("رياضيات") -> Glyph.EXAM
    else -> Glyph.BOOK
}

private fun typeGlyph(type: String): Glyph = when {
    type.contains("امتحان") || type.contains("حلول") -> Glyph.EXAM
    type.contains("صوتيات") || type.contains("قصائد") -> Glyph.AUDIO
    type.contains("فيديو") -> Glyph.VIDEO
    type.contains("مذكرات") || type.contains("أوراق") -> Glyph.NOTEBOOK
    type.contains("أدلة") -> Glyph.CALENDAR
    else -> Glyph.BOOK
}

/** تصنيفات العرض: الامتحانات وحلولها في زر واحد كما طلب أحمد. */
private val CLASSIFICATIONS: List<Pair<String, List<String>>> = listOf(
    "الكتب الدراسية" to listOf("الكتاب الدراسي"),
    "الامتحانات السابقة وحلولها" to listOf("الامتحانات السابقة", "حلول الامتحانات", "حلول تمارين الكتاب"),
    "المذكرات" to listOf("المذكرات"),
    "المُريحات" to listOf("المُريحات"),
    "أوراق عمل وقوانين" to listOf("أوراق عمل وقوانين"),
    "القصائد المنشدة" to listOf("القصائد المنشدة"),
    "حصص" to listOf("حصص"),
    "صوتيات" to listOf("صوتيات"),
    "فيديوهات" to listOf("فيديوهات"),
    "امتحانات تجريبية" to listOf("امتحانات تجريبية"),
    "مراجعات ختامية" to listOf("مراجعات ختامية"),
    "أدلة وجداول" to listOf("أدلة وجداول"),
    "جرعات تحفيزية" to listOf("جرعات تحفيزية"),
)

@Composable
fun LibraryScreen(state: AppState, nav: NavController) {
    var query by remember { mutableStateOf("") }
    // شاشات متتابعة بأزرار: المراحل ← الصفوف ← التصنيف (مجلدات) ← المواد ← الملفات
    // طلب أحمد: داخل الصف مجلد للكتب فيه كل الكتب، والمذكرات داخلها مجلدات مواد، وهكذا.
    var level by remember { mutableStateOf(0) }
    var stageIdx by remember { mutableStateOf(if (Catalog.stages.size > 2) 2 else 0) }
    var gradeName by remember { mutableStateOf<String?>(null) }
    var openSubject by remember { mutableStateOf<String?>(null) }
    var openClass by remember { mutableStateOf<String?>(null) }
    val stages = Catalog.stages
    val libCtx = LocalContext.current
    val libScope = rememberCoroutineScope()
    var syncing by remember { mutableStateOf(false) }
    var syncMsg by remember { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(enabled = level > 0 && query.isBlank()) {
        level -= 1
    }
    if (stages.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            SectionTitle("المكتبة")
            Text("الفهرس فارغ حالياً — لا توجد مراحل لعرضها. أغلق التطبيق وأعد فتحه، وإن استمرت المشكلة أخبرنا من شاشة «المزيد».", color = Palette.TextSecondary)
            AppButton("إعادة المحاولة", onClick = { state.bump() }, modifier = Modifier.padding(top = 12.dp))
        }
        return
    }
    val stage = stages.getOrNull(stageIdx) ?: stages.first()
    val grade = stage.grades.firstOrNull { it.name == gradeName } ?: stage.grades.firstOrNull()
    val hidden = remember(state.refresh) {
        try { state.store.hiddenIds() } catch (_: Throwable) { emptySet() }
    }
    val gradeFiles = remember(grade?.name, state.refresh) {
        try { (grade?.files ?: emptyList()).filter { it.id !in hidden } }
        catch (_: Throwable) { emptyList() }
    }
    val subjects = remember(gradeFiles) { Catalog.subjectsOf(gradeFiles) }
    // ملفات تصنيف واحد داخل الصف؛ «جرعات تحفيزية» قسم بموضوعه لا بنوعه
    fun classFiles(label: String): List<com.maktaba.app.data.LibFile> {
        if (label == "جرعات تحفيزية") return gradeFiles.filter { it.subject == "جرعات تحفيزية" }
        val types = CLASSIFICATIONS.firstOrNull { it.first == label }?.second ?: listOf(label)
        return gradeFiles.filter { it.typeLabel in types && it.subject != "جرعات تحفيزية" }
    }
    val classSubjects = remember(gradeFiles, openClass) {
        Catalog.subjectsOf(classFiles(openClass ?: ""))
    }
    val subjectFiles = classSubjects.firstOrNull { it.first == openSubject }?.second ?: emptyList()
    val searchFiles = remember(query, state.refresh) {
        if (query.isBlank()) emptyList()
        else try { Catalog.search(query, null, null).filter { it.id !in hidden } }
        catch (_: Throwable) { emptyList() }
    }
    // عدّاد «أكثر المواد بحثاً» للأدمن: مواد أول 20 نتيجة فقط (لا نص
    // البحث أبداً)، بعد توقف الكتابة 1.5 ثانية، ودون تكرار داخل الجلسة.
    LaunchedEffect(query, searchFiles) {
        if (query.isBlank() || searchFiles.isEmpty()) return@LaunchedEffect
        delay(1_500)
        try {
            com.maktaba.app.data.EventTracking.trackSearch(
                libCtx, query, searchFiles.take(20).map { it.subject })
        } catch (_: Throwable) { }
    }
    fun stageCount(s: com.maktaba.app.data.Stage) =
        s.grades.sumOf { g -> g.files.count { it.id !in hidden } }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("ابحث في كل الكتب والمذكرات والامتحانات", maxLines = 1) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        // مدخل ظاهر للبحث داخل نصوص الكتب نفسها (لا أسماء الملفات فقط).
        Card(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                .clickable { nav.navigate("search") },
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Palette.Cyan.copy(alpha = 0.5f)),
            colors = CardDefaults.cardColors(containerColor = Palette.AccentTint),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = Palette.Accent)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("بحث شامل في نصوص الكتب", fontWeight = FontWeight.Bold,
                        color = Palette.TextPrimary, maxLines = 1, softWrap = false,
                        overflow = TextOverflow.Ellipsis)
                    Text("ابحث بكلمة داخل كتبك المنزّلة واصل لصفحتها طوالي",
                        fontSize = 12.sp, color = Palette.TextSecondary,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
                GlyphIcon(Glyph.CHEVRON, Palette.TextSecondary, 22.dp)
            }
        }
        if (query.isNotBlank()) {
            Text("${searchFiles.size} نتيجة بحث", color = Palette.TextSecondary,
                modifier = Modifier.padding(vertical = 6.dp))
            if (searchFiles.isEmpty())
                Text("لا توجد ملفات مطابقة — جرّب كلمة أخرى.", color = Palette.TextSecondary)
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(searchFiles.take(200)) { FileRow(state, nav, it) }
                if (searchFiles.size > 200) item {
                    Text("يتم عرض أول 200 نتيجة — ضيّق البحث أكثر.", color = Palette.TextSecondary)
                }
            }
            return@Column
        }
        // مسار التنقل
        val crumbs = mutableListOf("المكتبة")
        if (level >= 1) crumbs.add(stage.name.replace("المرحلة ", ""))
        if (level >= 2) crumbs.add(grade?.name ?: "")
        if (level >= 3) crumbs.add(openClass ?: "")
        if (level >= 4) crumbs.add(openSubject ?: "")
        Breadcrumb(crumbs) { i -> level = i }
        if (com.maktaba.app.data.CloudSync.enabled(libCtx) && level == 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppOutlinedButton(
                    text = if (syncing) "جارٍ التحديث…" else "تحديث المحتوى",
                    onClick = {
                        if (!syncing) {
                            syncing = true; syncMsg = null
                            libScope.launch {
                                val ok = com.maktaba.app.data.CloudSync.sync(libCtx, state.store)
                                syncing = false
                                syncMsg = if (ok) "تم تحديث المحتوى." else "تعذّر التحديث — تحقق من الاتصال."
                                if (ok) state.bump()
                            }
                        }
                    },
                )
                val msg = syncMsg
                if (msg != null) Text(msg, fontSize = 12.sp, color = Palette.TextSecondary,
                    modifier = Modifier.padding(start = 8.dp))
            }
        }
        when (level) {
            0 -> { // ١) المراحل: ٣ أزرار كبيرة متناسقة
                SectionTitle("اختر المرحلة")
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    stages.forEachIndexed { i, s ->
                        NavBigButton(
                            title = s.name,
                            subtitle = "${s.grades.size} صف · ${stageCount(s)} ملف",
                            glyph = when {
                                s.name.contains("ابتدائية") -> Glyph.BOOK
                                s.name.contains("متوسطة") -> Glyph.LAYERS
                                else -> Glyph.LIBRARY
                            },
                            accent = s.name.contains("ثانوية"),
                            modifier = Modifier.fillMaxWidth(),
                        ) { stageIdx = i; gradeName = null; openSubject = null; openClass = null; level = 1 }
                    }
                }
            }
            1 -> { // ٢) الصفوف
                SectionTitle("اختر الصف — ${stage.name}")
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(stage.grades.chunked(2)) { pair ->
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { g ->
                                val count = g.files.count { it.id !in hidden }
                                NavBigButton(
                                    title = g.name,
                                    subtitle = "$count ملف",
                                    glyph = Glyph.LAYERS,
                                    accent = g.name.contains("الثالث"),
                                    modifier = Modifier.weight(1f),
                                ) { gradeName = g.name; openSubject = null; openClass = null; level = 2 }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            2 -> { // ٣) مجلدات التصنيف داخل الصف
                SectionTitle("مجلدات ${grade?.name ?: ""}")
                Text("اختر المجلد — وداخله مجلدات المواد",
                    color = Palette.TextSecondary, modifier = Modifier.padding(bottom = 8.dp))
                val present = CLASSIFICATIONS.mapNotNull { (label, _) ->
                    val files = classFiles(label)
                    if (files.isEmpty()) null else label to files
                }
                val known = CLASSIFICATIONS.flatMap { it.second }.toSet()
                val extra = gradeFiles.filter { it.typeLabel !in known && it.subject != "جرعات تحفيزية" }
                    .groupBy { it.typeLabel }.entries
                    .sortedBy { Catalog.typeRank(it.key) }
                    .map { it.key to it.value }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { SelfTestEntryCard(grade?.name) { g ->
                        if (g == null) nav.navigate("selftest")
                        else nav.navigate("selftest/${android.net.Uri.encode(g)}")
                    } }
                    items((present + extra).chunked(2)) { pair ->
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { (label, files) ->
                                NavBigButton(
                                    title = label,
                                    subtitle = "${files.size} ملف",
                                    glyph = typeGlyph(label),
                                    accent = label == "الكتب الدراسية",
                                    modifier = Modifier.weight(1f),
                                ) { openClass = label; openSubject = null; level = 3 }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            3 -> { // ٤) مجلدات المواد داخل التصنيف
                SectionTitle(openClass ?: "")
                Text("${grade?.name ?: ""} — اختر المادة",
                    color = Palette.TextSecondary, modifier = Modifier.padding(bottom = 8.dp))
                BulkDownloadCard(
                    state,
                    title = "${openClass ?: ""} · ${grade?.name ?: ""}",
                    files = classFiles(openClass ?: ""),
                )
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(classSubjects.chunked(2)) { pair ->
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { (name, files) ->
                                NavBigButton(
                                    title = name,
                                    subtitle = "${files.size} ملف",
                                    glyph = subjectGlyph(name),
                                    modifier = Modifier.weight(1f),
                                ) { openSubject = name; level = 4 }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            else -> { // ٥) الملفات
                val types = CLASSIFICATIONS.firstOrNull { it.first == openClass }?.second
                    ?: listOf(openClass ?: "")
                val files = subjectFiles
                SectionTitle(openSubject ?: "")
                Text("${openClass ?: ""} · ${grade?.name ?: ""} · ${files.size} ملف",
                    color = Palette.TextSecondary, modifier = Modifier.padding(bottom = 6.dp))
                BulkDownloadCard(
                    state,
                    title = "${openSubject ?: ""} — ${openClass ?: ""} · ${grade?.name ?: ""}",
                    files = files,
                )
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    if (types.size > 1) {
                        types.forEach { t ->
                            val tf = files.filter { it.typeLabel == t }.sortedBy { it.name }
                            if (tf.isNotEmpty()) {
                                item { SectionTitle("$t (${tf.size})") }
                                items(tf) { FileRow(state, nav, it) }
                            }
                        }
                    } else {
                        items(files.sortedBy { it.name }) { FileRow(state, nav, it) }
                    }
                }
            }
        }
    }
}

// ---------------- بنك الأسئلة ----------------
@Composable
fun QuizScreen(state: AppState, nav: NavController) {
    val questions = remember(state.refresh) { state.store.approvedQuestions() }
    var idx by remember { mutableStateOf(0) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var newText by remember { mutableStateOf("") }
    var newSubject by remember { mutableStateOf("") }
    var addMsg by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val quizCtx = LocalContext.current
    val quizScope = rememberCoroutineScope()
    val q = questions.getOrNull(idx)
    var mode by remember { mutableStateOf(0) } // 0 بنك الأسئلة | 1 توليد بالذكاء الاصطناعي
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            ChipButton("بنك الأسئلة", selected = mode == 0, onClick = { mode = 0 })
            ChipButton("ولّد أسئلة بالذكاء الاصطناعي", selected = mode == 1, onClick = { mode = 1 })
            ChipButton("امتحان محاكاة بزمن", selected = false, onClick = { nav.navigate("exam") })
        }
        if (mode == 1) {
            GeneratorSection(state)
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("بنك الأسئلة")
            Spacer(Modifier.weight(1f))
            AppTextButton("أضف سؤالاً", onClick = { showAdd = !showAdd })
        }
        Text("الأسئلة المضافة من الطلاب تذهب للمراجعة في لوحة الأدمن المنفصلة قبل النشر.", fontSize = 12.sp, color = Palette.TextSecondary)
        if (showAdd) {
            OutlinedTextField(value = newText, onValueChange = { newText = it },
                label = { Text("اكتب سؤالك هنا") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = newSubject, onValueChange = { newSubject = it },
                label = { Text("المادة (مثال: الرياضيات)", maxLines = 1) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            AppButton(
                text = if (sending) "جارٍ الإرسال…" else "إرسال للمراجعة",
                onClick = {
                if (newText.isNotBlank() && !sending) {
                    sending = true; addMsg = null
                    val question = Question(
                        "stu-${System.currentTimeMillis()}", newText, listOf("صح", "خطأ"), 0,
                        "سؤال أضافه طالب — بانتظار مراجعة لوحة الأدمن المنفصلة.",
                        newSubject.ifBlank { "عام" }, origin = "student", status = "pending",
                    )
                    // يُحفظ محلياً دائماً (لا يضيع نص الطالب)، ويُرسل سحابياً
                    // لمراجعة الأدمن إن فُعّلت المزامنة؛ عند انقطاع الاتصال
                    // يُحفظ في صندوق الصادر ويُرسل عند أول مزامنة ناجحة.
                    state.store.addQuestion(question)
                    quizScope.launch {
                        val result = com.maktaba.app.data.CloudSync.submitQuestion(quizCtx, state.store, question)
                        addMsg = when (result) {
                            com.maktaba.app.data.CloudSync.SubmitResult.SENT ->
                                "تم إرسال سؤالك وسيظهر بعد مراجعة الأدمن."
                            com.maktaba.app.data.CloudSync.SubmitResult.QUEUED ->
                                "لا اتصال حالياً — حُفظ سؤالك وسيُرسل تلقائياً عند عودة الاتصال، وسيظهر بعد مراجعة الأدمن."
                            com.maktaba.app.data.CloudSync.SubmitResult.LOCAL_ONLY ->
                                "حُفظ سؤالك على جهازك بانتظار مراجعة الأدمن."
                        }
                        sending = false
                        newText = ""; newSubject = ""; showAdd = false; state.bump()
                    }
                }
            }, modifier = Modifier.padding(top = 8.dp))
        }
        val msg = addMsg
        if (msg != null) Text(msg, color = Palette.Accent, fontSize = 13.sp,
            modifier = Modifier.padding(top = 8.dp))
        if (q == null) {
            Text(
                "بنك الأسئلة فارغ حالياً — لا أسئلة جاهزة خارج المقرر. " +
                    "ولّد أسئلة من كتابك بالذكاء الاصطناعي من التبويب فوق، " +
                    "أو أضف سؤالك بنفسك وسيظهر هنا بعد اعتماد الأدمن.",
                color = Palette.TextSecondary, modifier = Modifier.padding(top = 12.dp),
            )
            AppButton("ولّد أسئلة بالذكاء الاصطناعي", onClick = { mode = 1 },
                modifier = Modifier.padding(top = 12.dp))
            return@Column
        }
        Text("سؤال ${idx + 1} من ${questions.size} • ${q.subject} • ${when (q.origin) { "ai" -> "بالذكاء الاصطناعي"; "student" -> "من طالب"; else -> "معتمد" }}",
            color = Palette.TextSecondary, fontSize = 13.sp)
        if (q.sourceFile.isNotEmpty()) Text("المصدر: ${q.sourceFile} — صفحة ${q.sourcePage}", fontSize = 12.sp, color = Palette.TextSecondary)
        Spacer(Modifier.height(8.dp))
        Text(q.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        if (q.kind == "essay") {
            Text("سؤال مقالي — قارن إجابتك بالإجابة النموذجية بعد المحاولة.")
            Text("الإجابة النموذجية: ${q.explanation}", modifier = Modifier.padding(top = 8.dp))
        } else {
            q.options.forEachIndexed { i, opt ->
                val color = when {
                    selected == null -> Palette.Card
                    i == q.answer -> Color(0xFF1E4630)
                    i == selected -> Color(0xFF4A2323)
                    else -> Palette.Card
                }
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .clickable(enabled = selected == null) {
                            selected = i
                            if (i == q.answer) { state.store.addPoints(10); state.bump() }
                        },
                    colors = CardDefaults.cardColors(containerColor = color),
                ) { Text(opt, modifier = Modifier.padding(14.dp)) }
            }
            if (selected != null) {
                Text(if (selected == q.answer) "إجابة صحيحة! +10 نقاط" else "إجابة خاطئة.",
                    fontWeight = FontWeight.Bold, color = if (selected == q.answer) Palette.Accent else Palette.Error)
                Text("الشرح: ${q.explanation}", modifier = Modifier.padding(top = 6.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        AppOutlinedButton("شارك هذا السؤال واتساب", onClick = {
            com.maktaba.app.data.Share.question(quizCtx, q)
        }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppOutlinedButton("السابق", onClick = { if (idx > 0) { idx--; selected = null } },
                modifier = Modifier.weight(1f))
            AppButton("التالي", onClick = { if (idx < questions.size - 1) { idx++; selected = null } },
                modifier = Modifier.weight(1f))
            AppOutlinedButton("امتحان محاكاة بزمن", onClick = { nav.navigate("exam") },
                modifier = Modifier.weight(1.3f))
        }
    }
}

// محاكاة الامتحان الكاملة بزمن في ui/MockExamScreen.kt (route = "exam").


/** موعد الامتحان: يضبطه الطالب هنا، ويظهر عدّاده في تحية الواجهة الرئيسية. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExamDateCard(state: AppState) {
    val store = state.store
    val refresh = state.refresh
    var showPicker by remember { mutableStateOf(false) }
    val exam = store.examDate
    Card(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Palette.CardBorder),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("موعد الامتحان", fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                Text(
                    if (exam > 0) {
                        val days = (Math.floorDiv(exam, 86_400_000L) -
                            com.maktaba.app.data.epochDayNow()).toInt()
                        val dateText = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                            .format(Date(exam))
                        when {
                            days > 1 -> "$dateText — باقي $days يوم"
                            days == 1 -> "$dateText — امتحانك بكرة"
                            days == 0 -> "$dateText — امتحانك اليوم"
                            else -> "$dateText — الموعد فات، حدّد موعداً جديداً"
                        }
                    } else "غير مضبوط — حدّده ويظهر العدّاد في الرئيسية",
                    fontSize = 12.sp, color = Palette.TextSecondary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            AppOutlinedButton(if (exam > 0) "تغيير" else "تحديد التاريخ",
                onClick = { showPicker = true })
            if (exam > 0) {
                AppTextButton("إلغاء", onClick = { store.examDate = 0L; state.bump() },
                    textColor = Palette.Error)
            }
        }
    }
    if (showPicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = if (exam > 0) exam else System.currentTimeMillis()
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                AppTextButton("حفظ", onClick = {
                    val picked = pickerState.selectedDateMillis
                    if (picked != null) { store.examDate = picked; state.bump() }
                    showPicker = false
                })
            },
            dismissButton = {
                AppTextButton("إلغاء", onClick = { showPicker = false },
                    textColor = Palette.TextSecondary)
            },
        ) { DatePicker(state = pickerState) }
    }
}

// ---------------- خطة المذاكرة + بطاقات ----------------

/** بطاقة مهمة واحدة بنفس لغة بطاقات التطبيق: حدّ، زوايا 16، حشوة موحّدة. */
@Composable
private fun PlanTaskCard(
    title: String,
    done: Boolean,
    subtitle: String? = null,
    onToggle: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Palette.CardBorder),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            if (onToggle != null) {
                Checkbox(checked = done, onCheckedChange = { onToggle() })
            }
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(
                    title,
                    fontSize = 15.sp,
                    fontWeight = if (done) FontWeight.Normal else FontWeight.SemiBold,
                    color = if (done) Palette.TextSecondary else Palette.TextPrimary,
                    textDecoration = if (done)
                        androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                )
                if (subtitle != null) Text(
                    subtitle, fontSize = 12.sp, color = Palette.TextSecondary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (done) Icon(
                Icons.Filled.Check, contentDescription = "منجزة",
                tint = Palette.Accent, modifier = Modifier.size(20.dp),
            )
            if (onDelete != null) IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "حذف المهمة",
                    tint = Palette.Error)
            }
        }
    }
}

/** ملخّص تقدم اليوم أعلى «خطتي»: نفس بطاقات إحصائيات الرئيسية. */
@Composable
private fun PlanProgressCard(state: AppState, dueDone: Int, dueTotal: Int) {
    val store = state.store
    val goal = store.dailyGoal.coerceAtLeast(1)
    val readToday = store.readTodayPages()
    Card(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.CardBorder),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("تقدمك اليوم", fontSize = 16.sp, fontWeight = FontWeight.Bold,
                color = Palette.TextPrimary)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard(Modifier.weight(1f), "$dueDone/$dueTotal", "مهام اليوم")
                StatCard(Modifier.weight(1f), "$readToday/$goal", "صفحات اليوم")
                StatCard(Modifier.weight(1f), "${store.points}", "نقطة")
            }
            Spacer(Modifier.height(12.dp))
            Text("هدف القراءة اليومي: $readToday من $goal صفحات",
                fontSize = 13.sp, color = Palette.TextSecondary)
            GradientProgress(
                progress = (readToday.toFloat() / goal).coerceIn(0f, 1f),
                modifier = Modifier.padding(top = 6.dp),
            )
            Text("إجمالي ما قرأته: ${store.totalReadPages()} صفحة",
                fontSize = 12.sp, color = Palette.TextSecondary,
                modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
fun PlanScreen(state: AppState, nav: NavController, initialTab: Int = 0) {
    val store = state.store
    var newTask by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(initialTab) }
    val refresh = state.refresh // إعادة قراءة المهام بعد أي تغيير
    val tasks = remember(refresh) { store.planTasks() }
    val weak = remember(refresh) {
        store.weakSubjects().entries.sortedBy { it.value }
            .map { it.key to it.value }
    }
    val weakTopics = remember(refresh) {
        try { store.weakTopics(8) } catch (_: Throwable) { emptyList() }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(16.dp))
        Text("خطتي", fontSize = 22.sp, fontWeight = FontWeight.Bold,
            color = Palette.TextPrimary)
        Text("مهامك اليوم، خطتك الذكية، وتقدمك — كلها في مكان واحد مرتّب",
            fontSize = 13.sp, color = Palette.TextSecondary,
            modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
        // صف شرائح قابل للتمرير أفقياً ونص سطر واحد: بدونها تُضغط آخر
        // شريحة («المراجعة الذكية») فيلتفّ نصها عمودياً حرفاً حرفاً.
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            ChipButton("خطة المذاكرة", selected = tab == 0, onClick = { tab = 0 })
            ChipButton("بطاقات الحفظ", selected = tab == 1, onClick = { tab = 1 })
            ChipButton("المراجعة الذكية", selected = tab == 2, onClick = { tab = 2 })
        }
        when (tab) {
            0 -> {
                val todayDay = com.maktaba.app.data.epochDayNow()
                val dueTasks = tasks.filter { it.dueDay in 1..todayDay }
                    .sortedWith(compareBy({ it.done }, { it.dueDay }))
                val upcoming = tasks.filter { it.dueDay > todayDay }
                    .sortedBy { it.dueDay }
                val manual = tasks.filter { it.dueDay == 0L }
                    .sortedBy { it.done }
                // قائمة واحدة قابلة للتمرير بترتيب واضح: التقدم، مهام
                // اليوم، مهامي وإضافتها، الجاية، ثم إعداد الخطة والتذكير.
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        top = 8.dp, bottom = 24.dp),
                ) {
                    item {
                        PlanProgressCard(
                            state,
                            dueDone = dueTasks.count { it.done },
                            dueTotal = dueTasks.size,
                        )
                    }
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                                .clickable { nav.navigate("focus") },
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, Palette.Cyan.copy(alpha = 0.55f)),
                            colors = CardDefaults.cardColors(
                                containerColor = Palette.AccentTint),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            ) {
                                Box(
                                    Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))
                                        .background(Palette.Card),
                                    contentAlignment = Alignment.Center,
                                ) { GlyphIcon(Glyph.TARGET, Palette.Accent, 29.dp) }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("وضع التركيز", fontWeight = FontWeight.Bold,
                                        color = Palette.TextPrimary, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "جلسات تركيز ${store.focusWorkMin} دقيقة + استراحة ${store.focusBreakMin} — " +
                                            "أنجزت اليوم ${store.focusSessionsToday()} جلسة",
                                        fontSize = 12.sp, color = Palette.TextSecondary,
                                        maxLines = 1, softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                                GlyphIcon(Glyph.CHEVRON, Palette.TextSecondary, 22.dp)
                            }
                        }
                    }
                    item { SectionTitle("مهام اليوم والمستحقة") }
                    if (dueTasks.isEmpty()) {
                        item {
                            Text(
                                if (upcoming.isEmpty())
                                    "لا مهام مستحقة اليوم — ولّد خطة ذكية تحت أو أضف مهمة بنفسك."
                                else "خلّصت مهام اليوم ✓ الجاية في خطتك تحت.",
                                color = Palette.TextSecondary, fontSize = 13.sp,
                            )
                        }
                    } else {
                        items(dueTasks, key = { it.id }) { t ->
                            PlanTaskCard(
                                title = t.title,
                                done = t.done,
                                subtitle = when {
                                    t.subject.isNotBlank() -> t.subject
                                    t.dueDay < todayDay -> "مستحقة من قبل — خلّصها اليوم"
                                    else -> null
                                },
                                onToggle = { store.toggleTask(t.id); state.bump() },
                            )
                        }
                    }
                    item { SectionTitle("مهامي") }
                    if (manual.isEmpty()) {
                        item {
                            Text("لا مهام يدوية بعد — أضف أول مهمة تحت.",
                                color = Palette.TextSecondary, fontSize = 13.sp)
                        }
                    } else {
                        items(manual, key = { it.id }) { t ->
                            PlanTaskCard(
                                title = t.title,
                                done = t.done,
                                subtitle = t.subject.ifBlank { null },
                                onToggle = { store.toggleTask(t.id); state.bump() },
                                onDelete = { store.deleteTask(t.id); state.bump() },
                            )
                        }
                    }
                    item {
                        Card(
                            Modifier.fillMaxWidth().padding(top = 8.dp),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, Palette.CardBorder),
                            colors = CardDefaults.cardColors(
                                containerColor = Palette.Card),
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Text("أضف مهمة", fontWeight = FontWeight.Bold,
                                    color = Palette.TextPrimary)
                                OutlinedTextField(
                                    value = newTask,
                                    onValueChange = { newTask = it },
                                    label = { Text("مثال: مراجعة درس التيمم") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                        .padding(top = 10.dp),
                                )
                                AppButton(
                                    "أضف مهمة",
                                    onClick = {
                                        if (newTask.isNotBlank()) {
                                            store.addTask(newTask)
                                            newTask = ""
                                            state.bump()
                                        }
                                    },
                                    modifier = Modifier.padding(top = 10.dp),
                                    enabled = newTask.isNotBlank(),
                                )
                            }
                        }
                    }
                    if (upcoming.isNotEmpty()) {
                        item {
                            SectionTitle("الجاية في خطتك (${upcoming.size} جلسة)")
                        }
                        items(upcoming.take(30), key = { it.id }) { t ->
                            val inDays = (t.dueDay - todayDay).toInt()
                            PlanTaskCard(
                                title = t.title,
                                done = t.done,
                                subtitle = listOfNotNull(
                                    when (inDays) {
                                        1 -> "بكرة"
                                        2 -> "بعد بكرة"
                                        else -> "بعد $inDays يوم"
                                    },
                                    t.subject.ifBlank { null },
                                ).joinToString(" · "),
                            )
                        }
                        if (upcoming.size > 30) item {
                            Text(
                                "…و${upcoming.size - 30} جلسة أخرى بعدها في الخطة.",
                                color = Palette.TextSecondary, fontSize = 13.sp,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                    item { SectionTitle("إعداد خطتك") }
                    item { ExamDateCard(state) }
                    item { SmartPlanCard(state) }
                    item { ReminderCard(state) }
                }
            }
            1 -> {
                Box(Modifier.fillMaxSize().padding(top = 8.dp)) {
                    FlashcardsSection(state)
                }
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        top = 8.dp, bottom = 24.dp),
                ) {
                    item { SectionTitle("مراجعة ذكية — من أخطائك") }
                    if (weak.isEmpty() && weakTopics.isEmpty()) {
                        item {
                            Card(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, Palette.CardBorder),
                                colors = CardDefaults.cardColors(
                                    containerColor = Palette.Card),
                            ) {
                                Text(
                                    "لا مواد ضعيفة حالياً ✓ أكمل امتحاناً لتظهر هنا المواد التي تحتاج مراجعة.",
                                    color = Palette.TextSecondary, fontSize = 14.sp,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                    } else {
                        items(weak, key = { it.first }) { (s, acc) ->
                            Card(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, Palette.CardBorder),
                                colors = CardDefaults.cardColors(
                                    containerColor = Palette.Card),
                            ) {
                                Column(Modifier.padding(16.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(s, fontWeight = FontWeight.Bold,
                                            color = Palette.TextPrimary,
                                            modifier = Modifier.weight(1f))
                                        Text("دقتك ${"%.0f".format(acc * 100)}٪",
                                            color = Palette.Accent,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp)
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    GradientProgress(acc.toFloat())
                                    Text(
                                        "راجع أسئلة هذه المادة في بنك الأسئلة، وأعد الامتحان بعد المراجعة.",
                                        fontSize = 13.sp,
                                        color = Palette.TextSecondary,
                                        modifier = Modifier.padding(top = 8.dp),
                                    )
                                    AppTextButton(
                                        "راجع في بنك الأسئلة",
                                        onClick = { nav.navigate("quiz") },
                                    )
                                }
                            }
                        }
                    }
                    if (weakTopics.isNotEmpty()) {
                        item { SectionTitle("مواضيع ضعيفة من امتحانات المحاكاة") }
                        items(weakTopics, key = { it.subject + "|" + it.topic }) { t ->
                            Card(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, Palette.CardBorder),
                                colors = CardDefaults.cardColors(
                                    containerColor = Palette.Card),
                            ) {
                                Column(Modifier.padding(16.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(t.topic, fontWeight = FontWeight.Bold,
                                            color = Palette.TextPrimary,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("دقتك ${"%.0f".format(t.accuracy * 100)}٪",
                                            color = Palette.Error,
                                            fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    }
                                    Text("${t.subject} · من ${t.total} سؤال في امتحانات المحاكاة",
                                        fontSize = 12.sp, color = Palette.TextSecondary,
                                        modifier = Modifier.padding(top = 4.dp))
                                    Spacer(Modifier.height(8.dp))
                                    GradientProgress(t.accuracy.toFloat())
                                    AppTextButton(
                                        "أعد امتحان محاكاة في هذه المادة",
                                        onClick = { nav.navigate("exam") },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- المزيد / التنزيلات / سؤال وجواب ----------------
@Composable
fun MoreScreen(state: AppState, nav: NavController) {
    val store = state.store
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        SectionTitle("المزيد")
        listOf(
            "امتحان محاكاة كامل بزمن" to "exam",
            "وضع التركيز" to "focus",
            "بحث شامل في نصوص الكتب" to "search",
            "دفتر الذكاء الاصطناعي (مصادر محددة)" to "notebook",
            "التنزيلات وإدارة التخزين" to "downloads",
            "سؤال وجواب بين الطلاب" to "qa",
        ).forEach { (label, route) ->
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { nav.navigate(route) }) {
                Text(label, modifier = Modifier.padding(16.dp), fontWeight = FontWeight.SemiBold,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
        SectionTitle("النسخ الاحتياطي")
        BackupCard(state)
        SectionTitle("شارك التطبيق")
        Card(
            Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                com.maktaba.app.data.Share.app(ctx)
            },
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, Palette.CardBorder),
            colors = CardDefaults.cardColors(containerColor = Palette.Card),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Text("شارك مكتبة الروّاد مع زملائك واتساب",
                    fontWeight = FontWeight.SemiBold, color = Palette.TextPrimary,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                Text("مشاركة", color = Palette.Accent, fontWeight = FontWeight.Bold,
                    fontSize = 13.sp)
            }
        }
        SectionTitle("نقاطك وشاراتك")
        Text("النقاط: ${store.points}")
        Text("الشارات: ${store.badges().joinToString("، ").ifEmpty { "لا شارات بعد — اقرأ وأجب لتكسبها" }}")
        SectionTitle("نقاطي")
        Text("أنت — ${store.points} نقطة (على جهازك؛ لا ترتيب وهمي)")
        Text("هذا التطبيق للطلاب فقط — لوحة الأدمن تطبيق/موقع منفصل تماماً، ولا يمكن الوصول إليها من هنا.",
            fontSize = 12.sp, color = Palette.TextSecondary, modifier = Modifier.padding(top = 16.dp))
        // ---- حقوق المطور والتواصل معه ----
        SectionTitle("حقوق المطور")
        Card(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, Palette.CardBorder),
            colors = CardDefaults.cardColors(containerColor = Palette.Card),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(16.dp),
            ) {
                BrandLogo(56.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("أحمد التجاني", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.Accent)
                    Text("مطوّر تطبيق مكتبة الروّاد", fontSize = 13.sp, color = Palette.TextSecondary,
                        modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        SectionTitle("تواصل مع المطور")
        listOf(
            "واتساب" to "https://wa.me/249967669595",
            "تليجرام" to "https://t.me/i249i",
            "فيسبوك" to "https://www.facebook.com/profile.php?id=61597226154506",
        ).forEach { (label, url) ->
            Card(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                    try {
                        ctx.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(url),
                            )
                        )
                    } catch (_: Throwable) { }
                },
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, Palette.CardBorder),
                colors = CardDefaults.cardColors(containerColor = Palette.Card),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Text(label, fontWeight = FontWeight.SemiBold, color = Palette.TextPrimary,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    Text("فتح", color = Palette.Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
        SectionTitle("صفي ومرحلتي")
        StudentProfileCard(state)
        // ---- إشعارات المحتوى الجديد ----
        SectionTitle("الإشعارات")
        var notifyOn by remember { mutableStateOf(store.notifyNewContent) }
        val notifLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) { }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("إشعارات المحتوى الجديد", fontWeight = FontWeight.SemiBold,
                    color = Palette.TextPrimary, maxLines = 1, softWrap = false,
                    overflow = TextOverflow.Ellipsis)
                Text("تنبيه فوري عند إعلان جديد أو إضافة كتب للمكتبة",
                    fontSize = 12.sp, color = Palette.TextSecondary)
            }
            Switch(
                checked = notifyOn,
                onCheckedChange = { on ->
                    notifyOn = on
                    store.notifyNewContent = on
                    // اشتراك/إلغاء اشتراك موضوع الإشعارات الفورية FCM.
                    try {
                        com.maktaba.app.push.Push.syncSubscription(
                            ctx, on, store.studentStage, store.studentGrade)
                    }
                    catch (_: Throwable) { }
                    state.bump()
                    if (on && android.os.Build.VERSION.SDK_INT >= 33 &&
                        !com.maktaba.app.data.NewContent.hasPermission(ctx)
                    ) {
                        store.notifPermissionAsked = true
                        try {
                            notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        } catch (_: Throwable) { }
                    }
                },
            )
        }
        // ---- تشخيص اتصال الذكاء السحابي ----
        SectionTitle("تشخيص الذكاء الاصطناعي")
        var pingBusy by remember { mutableStateOf(false) }
        var pingResult by remember { mutableStateOf<String?>(null) }
        val pingScope = rememberCoroutineScope()
        Text("لو التوليد فشل، اختبر الوصول لخادم الذكاء من شبكتك هنا.",
            fontSize = 12.sp, color = Palette.TextSecondary)
        AppOutlinedButton(
            text = if (pingBusy) "جارٍ الاختبار…" else "اختبار الاتصال بالذكاء",
            onClick = {
                if (!pingBusy) {
                    pingBusy = true; pingResult = null
                    pingScope.launch {
                        val r = com.maktaba.app.ai.CloudAi.ping(ctx)
                        val secs = "%.1f".format(r.millis / 1000.0)
                        pingResult = if (r.ok)
                            "وصل ✓ — الخادم ردّ في $secs ثانية. الذكاء السحابي شغال من شبكتك."
                        else
                            "ما وصل ✗ — بعد $secs ثانية: " +
                                com.maktaba.app.ai.CloudAi.errorMessage(r.errorKind, r.httpCode)
                        pingBusy = false
                    }
                }
            },
            modifier = Modifier.padding(top = 8.dp), enabled = !pingBusy,
        )
        val pr = pingResult
        if (pr != null) {
            Text(pr, fontSize = 13.sp,
                color = if (pr.startsWith("وصل")) Palette.Accent else Palette.Error,
                modifier = Modifier.padding(top = 8.dp))
        }
        Text("إصدار التطبيق: ${com.maktaba.app.BUILD_LABEL}",
            fontSize = 12.sp, color = Palette.TextSecondary, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
fun DownloadsScreen(state: AppState, nav: NavController) {
    val ctx = LocalContext.current
    val downloaded = remember(state.refresh) {
        Catalog.allFiles.filter { Downloader.isDownloaded(ctx, it) }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        SectionTitle("التنزيلات وإدارة التخزين")
        Text("المساحة المستخدمة: ${Catalog.formatSize(Downloader.downloadedSize(ctx))}")
        Text("الكتب والوسائط تُنزَّل مرة واحدة أونلاين، ثم تعمل أوفلاين. احذف ما لا تحتاجه لتوفير مساحة.",
            color = Palette.TextSecondary, fontSize = 13.sp)
        LazyColumn(Modifier.fillMaxSize()) {
            items(downloaded) { f ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(f.name, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                            overflow = TextOverflow.Ellipsis)
                        Text("${f.grade} • ${Catalog.formatSize(f.size)}", fontSize = 12.sp, color = Palette.TextSecondary)
                    }
                    IconButton(onClick = { nav.navigate(f.openRoute) }) { Icon(Icons.Filled.PlayArrow, contentDescription = "فتح") }
                    IconButton(onClick = { Downloader.delete(ctx, f); state.bump() }) {
                        Icon(Icons.Filled.Delete, contentDescription = "حذف التنزيل", tint = Palette.Error)
                    }
                }
            }
            if (downloaded.isEmpty()) item { Text("لا ملفات منزّلة بعد — نزّل من تبويب «المكتبة».", color = Palette.TextSecondary) }
        }
    }
}

@Composable
fun QaScreen(state: AppState, nav: NavController) {
    val store = state.store
    var q by remember { mutableStateOf("") }
    var answerFor by remember { mutableStateOf<String?>(null) }
    var answerText by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        SectionTitle("سؤال وجواب بين الطلاب")
        OutlinedTextField(value = q, onValueChange = { q = it }, label = { Text("اسأل سؤالك") },
            modifier = Modifier.fillMaxWidth())
        AppButton("انشر السؤال",
            onClick = { if (q.isNotBlank()) { store.addQa(q, "طالب"); q = ""; state.bump() } },
            modifier = Modifier.padding(top = 8.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            items(store.qaPosts()) { p ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(p.question, fontWeight = FontWeight.SemiBold)
                        if (p.answer.isNotBlank()) Text("الإجابة: ${p.answer}", color = Palette.TextSecondary)
                        else {
                            if (answerFor == p.id) {
                                OutlinedTextField(value = answerText, onValueChange = { answerText = it },
                                    label = { Text("اكتب إجابتك") }, modifier = Modifier.fillMaxWidth())
                                AppButton("أرسل الإجابة",
                                    onClick = { store.answerQa(p.id, answerText); answerText = ""; answerFor = null; state.bump() })
                            } else AppTextButton("أجب على هذا السؤال", onClick = { answerFor = p.id })
                        }
                    }
                }
            }
        }
    }
}
