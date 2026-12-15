package com.maktaba.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maktaba.app.AppState
import com.maktaba.app.ai.CloudAi
import com.maktaba.app.ai.GroundedAi
import com.maktaba.app.data.Catalog
import com.maktaba.app.data.CloudSync
import com.maktaba.app.data.Downloader
import com.maktaba.app.data.GeneratedSet
import com.maktaba.app.data.LibFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** اسم المادة من اسم ملف الكتاب: «الرياضيات - ثالث ثانوي.pdf» -> «الرياضيات». */
internal fun cleanSubject(file: LibFile): String {
    val base = file.name.replace(Regex("(?i)\\.pdf$"), "").trim()
    val subj = base.substringBefore(" - ").trim().ifBlank { base }
    return subj.replace(Regex("\\s*\\(\\d+\\)$"), "").replace(Regex("\\s+"), " ").trim()
        .ifBlank { base }
}

/** الكتب الدراسية فقط من فهرس حقيقي؛ إن غابت الفئة في صف ما، كل ملفاته PDF. */
internal fun textbooksOf(files: List<LibFile>, hidden: Set<String>): List<LibFile> {
    val visible = files.filter { it.id !in hidden && it.isPdf }
    val books = visible.filter { it.category.contains("الكتب الدراسية") }
    return if (books.isNotEmpty()) books else visible
}

/**
 * توليد أسئلة بالذكاء الاصطناعي من المنهج: الطالب يختار المرحلة والصف
 * والمادة، فيُختار الكتاب الدراسي المطابق من الفهرس، ويُولَّد من نصه
 * الفعلي عبر دالة maktaba-ai السحابية (mode=questions) — لا توليد أبداً
 * من ذاكرة النموذج دون نص الكتاب. إن لم يكن الكتاب منزّلاً يُنزَّل أولاً
 * من Drive ثم يُولَّد. المجموعات تُحفظ محلياً للتدريب أوفلاين، وإرسالها
 * للأدمن يضعها pending فلا تدخل البنك إلا بعد الاعتماد.
 */
@Composable
fun GeneratorSection(state: AppState) {
    val store = state.store
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val refresh = state.refresh

    // مراحل/صفوف/مواد حقيقية فقط: ما له كتاب دراسي في الفهرس.
    val stageData = remember(refresh) {
        try {
            val hidden = store.hiddenIds()
            Catalog.stages.mapNotNull { stage ->
                val grades = stage.grades.mapNotNull { grade ->
                    val books = textbooksOf(grade.files, hidden)
                    if (books.isEmpty()) null else grade.name to books
                }
                if (grades.isEmpty()) null else stage.name to grades
            }
        } catch (_: Throwable) { emptyList() }
    }
    var stageName by remember { mutableStateOf(stageData.lastOrNull()?.first ?: "") }
    val grades = stageData.firstOrNull { it.first == stageName }?.second ?: emptyList()
    var gradeName by remember { mutableStateOf(grades.lastOrNull()?.first ?: "") }
    val gradeBooks = grades.firstOrNull { it.first == gradeName }?.second ?: emptyList()
    val subjects = remember(gradeBooks) {
        gradeBooks.groupBy { cleanSubject(it) }.entries
            .sortedBy { it.key }.map { it.key to it.value }
    }
    var subject by remember { mutableStateOf(subjects.firstOrNull()?.first ?: "") }
    val subjectBooks = subjects.firstOrNull { it.first == subject }?.second ?: emptyList()
    var bookId by remember { mutableStateOf(subjectBooks.firstOrNull()?.id ?: "") }
    val book = subjectBooks.firstOrNull { it.id == bookId } ?: subjectBooks.firstOrNull()

    var count by remember { mutableStateOf(10) }
    var difficulty by remember { mutableStateOf("متوسط") }
    var busy by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf("") }
    var dlProgress by remember { mutableStateOf<Float?>(null) }
    var ocrProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var currentSet by remember { mutableStateOf<GeneratedSet?>(null) }
    var picked by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var submitMsg by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var seed by remember { mutableStateOf(0) }
    val cancelFlag = remember { AtomicBoolean(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val savedSets = remember(refresh) { store.generatedSets() }

    fun generate() {
        val target = book ?: run { error = "اختر مرحلة وصفاً ومادة لها كتاب أولاً."; return }
        if (busy) return
        busy = true; error = null; submitMsg = null
        dlProgress = null; ocrProgress = null
        cancelFlag.set(false)
        val useSeed = seed
        job = scope.launch(Dispatchers.IO) {
            try {
                // 1) الكتاب يجب أن يكون على الجهاز: التوليد من نصه فقط.
                if (!Downloader.isDownloaded(ctx, target.id)) {
                    withContext(Dispatchers.Main) {
                        phase = "جارٍ تنزيل الكتاب (${Catalog.formatSize(target.size)})…"
                    }
                    val r = Downloader.download(ctx, target) { p ->
                        scope.launch(Dispatchers.Main) { dlProgress = p }
                    }
                    if (r.isFailure) {
                        withContext(Dispatchers.Main) {
                            error = r.exceptionOrNull()?.message
                                ?: "تعذّر تنزيل الكتاب — تأكد من الاتصال وجرّب تاني."
                            busy = false; phase = ""; dlProgress = null
                        }
                        return@launch
                    }
                    withContext(Dispatchers.Main) { dlProgress = null; state.bump() }
                }
                // 2) استخراج نص الكتاب محلياً (طبقة نص أو OCR مع تقدم وإلغاء).
                withContext(Dispatchers.Main) { phase = "جارٍ قراءة نص الكتاب…" }
                val pages = GroundedAi.extract(
                    ctx, target, Downloader.localFile(ctx, target.id),
                    onProgress = { done, total, _ ->
                        scope.launch(Dispatchers.Main) { ocrProgress = done to total }
                    },
                    isCancelled = { cancelFlag.get() },
                )
                if (cancelFlag.get()) {
                    withContext(Dispatchers.Main) {
                        error = "أُلغي التوليد. ما اكتملت قراءة الكتاب — جرّب تاني وقت ما تكون جاهز."
                        busy = false; phase = ""; ocrProgress = null
                    }
                    return@launch
                }
                val excerpt = CloudAi.buildExcerpt(
                    listOf(GroundedAi.SourceDoc(target, pages)), query = null, seed = useSeed,
                )
                if (excerpt.isBlank()) {
                    withContext(Dispatchers.Main) {
                        error = "تعذّر قراءة نص هذا الكتاب (قد يكون صوراً ممسوحة غير واضحة) — " +
                            "جرّب كتاباً آخر. ما ولّدنا أسئلة من خارج الكتاب."
                        busy = false; phase = ""; ocrProgress = null
                    }
                    return@launch
                }
                // 3) التوليد السحابي من نص الكتاب، والصعوبة تعليمة في حقل question.
                withContext(Dispatchers.Main) {
                    phase = "جارٍ توليد الأسئلة بالذكاء الاصطناعي…"; ocrProgress = null
                }
                val result = CloudAi.call(
                    ctx, "questions", excerpt,
                    question = "مستوى الصعوبة: $difficulty — ولّد أسئلة اختيار من متعدد متنوعة " +
                        "من نص الكتاب المرفق فقط، مع شرح قصير لكل إجابة",
                    bookTitle = target.name,
                    subject = subject,
                    grade = gradeName,
                    count = count,
                    cacheKey = null, // كل توليد مجموعة جديدة، لا نتيجة محفوظة
                )
                withContext(Dispatchers.Main) {
                    busy = false; phase = ""
                    if (!result.ok || result.questions.isEmpty()) {
                        error = CloudAi.errorMessage(result.errorKind, result.httpCode) +
                            " مجموعاتك المحفوظة تحت تشتغل بدون نت."
                    } else {
                        val now = System.currentTimeMillis()
                        val set = GeneratedSet(
                            id = "gen-$now", grade = gradeName, subject = subject,
                            bookName = target.name, difficulty = difficulty, date = now,
                            questions = result.questions.map {
                                it.copy(subject = subject, sourceFile = target.name)
                            },
                        )
                        store.saveGeneratedSet(set)
                        store.recordActivityToday()
                        currentSet = set; picked = emptyMap(); submitMsg = null
                        seed = useSeed + 1
                        state.bump()
                    }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    if (!cancelFlag.get()) {
                        error = "تعذّر التوليد: ${t.message ?: t.javaClass.simpleName} — جرّب تاني."
                    }
                    busy = false; phase = ""; dlProgress = null; ocrProgress = null
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
        Text(
            "اختر الصف والمادة، والذكاء الاصطناعي يولّد ليك أسئلة من كتابك الدراسي نفسه.",
            fontSize = 13.sp, color = Palette.TextSecondary,
        )
        if (stageData.isEmpty()) {
            Text("الفهرس فارغ حالياً — لا كتب لعرضها.", color = Palette.TextSecondary,
                modifier = Modifier.padding(top = 12.dp))
            return@Column
        }
        BookPickerButtons(stageData, { cleanSubject(it) }) { st, gr, sub, bk ->
            stageName = st; gradeName = gr; subject = sub
            bookId = bk?.id ?: ""; error = null
        }
        val target = book
        if (target != null) {
            val downloaded = try { Downloader.isDownloaded(ctx, target.id) } catch (_: Throwable) { false }
            Card(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, Palette.CardBorder),
                colors = CardDefaults.cardColors(containerColor = Palette.Card),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    Box(
                        Modifier.size(48.dp).clip(RoundedCornerShape(13.dp))
                            .background(Palette.AccentTint),
                        contentAlignment = Alignment.Center,
                    ) { GlyphIcon(Glyph.DOC, Palette.Accent, 26.dp) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(target.name, fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${target.grade} · ${target.category} · ${Catalog.formatSize(target.size)}" +
                                if (downloaded) " · منزّل على جهازك" else " · غير منزّل بعد",
                            fontSize = 12.sp, color = Palette.TextSecondary,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()),
            ) {
                Text("عدد الأسئلة:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                listOf(5, 10, 15).forEach { n ->
                    ChipButton("$n", selected = count == n, onClick = { count = n })
                }
                Spacer(Modifier.width(6.dp))
                Text("الصعوبة:", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                listOf("سهل", "متوسط", "صعب").forEach { d ->
                    ChipButton(d, selected = difficulty == d, onClick = { difficulty = d })
                }
            }
            if (busy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 14.dp),
                ) {
                    CircularProgressIndicator(color = Palette.Accent, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(phase, fontSize = 13.sp, color = Palette.TextSecondary,
                        modifier = Modifier.weight(1f))
                    AppOutlinedButton("إلغاء", onClick = {
                        cancelFlag.set(true); job?.cancel()
                        busy = false; phase = ""; dlProgress = null; ocrProgress = null
                    })
                }
                val dp = dlProgress
                if (dp != null) {
                    GradientProgress(progress = dp.coerceIn(0f, 1f), modifier = Modifier.padding(top = 8.dp))
                }
                val op = ocrProgress
                if (op != null && op.second > 0) {
                    Text("قراءة ضوئية: صفحة ${op.first} من ${op.second}",
                        fontSize = 12.sp, color = Palette.TextSecondary,
                        modifier = Modifier.padding(top = 6.dp))
                    GradientProgress(progress = (op.first.toFloat() / op.second).coerceIn(0f, 1f), modifier = Modifier.padding(top = 6.dp))
                }
            } else {
                AppButton(
                    text = if (downloaded) "ولّد الأسئلة بالذكاء الاصطناعي"
                    else "نزّل الكتاب وولّد (${Catalog.formatSize(target.size)})",
                    onClick = { generate() },
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                )
            }
        }
        val err = error
        if (err != null) {
            Text(err, color = Palette.Error, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            if (!busy) {
                AppOutlinedButton("حاول تاني", onClick = { generate() },
                    modifier = Modifier.padding(top = 8.dp))
            }
        }

        // ---- مجموعة التدريب الحالية ----
        val set = currentSet
        if (set != null) {
            SectionTitle("مجموعة ${set.subject} — ${set.grade} (${set.difficulty})")
            Text(
                "من كتاب: ${set.bookName} · حُفظت على جهازك وتشتغل بدون نت",
                fontSize = 12.sp, color = Palette.TextSecondary,
            )
            val answered = picked.size
            val score = picked.count { (qi, oi) -> set.questions.getOrNull(qi)?.answer == oi }
            Text(
                if (answered >= set.questions.size)
                    "نتيجتك النهائية: $score من ${set.questions.size}"
                else "أجبت $answered من ${set.questions.size} — الصحيحة $score",
                fontWeight = FontWeight.Bold, color = Palette.Accent,
                modifier = Modifier.padding(top = 8.dp),
            )
            set.questions.forEachIndexed { qi, q ->
                Card(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Palette.CardBorder),
                    colors = CardDefaults.cardColors(containerColor = Palette.Card),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text("${qi + 1}. ${q.text}", fontWeight = FontWeight.SemiBold,
                            color = Palette.TextPrimary)
                        val chosen = picked[qi]
                        q.options.forEachIndexed { oi, opt ->
                            val isCorrect = oi == q.answer
                            val bg = when {
                                chosen == null -> Palette.Surface
                                isCorrect -> Color(0xFF1E4630)
                                oi == chosen -> Color(0xFF4A2323)
                                else -> Palette.Surface
                            }
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                                    .clickable(enabled = chosen == null) {
                                        picked = picked + (qi to oi)
                                    },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (chosen != null && isCorrect) Palette.Accent
                                    else Palette.CardBorder,
                                ),
                                colors = CardDefaults.cardColors(containerColor = bg),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                ) {
                                    Text(opt, color = Palette.TextPrimary, modifier = Modifier.weight(1f))
                                    if (chosen != null && isCorrect)
                                        Text("✓", color = Palette.Accent, fontWeight = FontWeight.Bold)
                                    if (chosen != null && oi == chosen && !isCorrect)
                                        Text("✗", color = Palette.Error, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        if (chosen != null) {
                            Text(
                                if (chosen == q.answer) "إجابة صحيحة ✓"
                                else "إجابة خاطئة — الصحيحة مميّزة بالأخضر",
                                fontWeight = FontWeight.Bold,
                                color = if (chosen == q.answer) Palette.Accent else Palette.Error,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            if (q.explanation.isNotBlank()) {
                                Text(q.explanation, fontSize = 13.sp, color = Palette.TextSecondary,
                                    modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 14.dp),
            ) {
                AppButton("ولّد مجموعة جديدة", onClick = { generate() },
                    modifier = Modifier.weight(1f), enabled = !busy)
                AppOutlinedButton(
                    text = if (submitting) "جارٍ الإرسال…" else "إرسال للأدمن للاعتماد",
                    onClick = {
                        if (!submitting) {
                            submitting = true; submitMsg = null
                            val toSend = set.questions
                            scope.launch {
                                var sent = 0; var queued = 0
                                for (q in toSend) {
                                    store.addQuestion(q.copy(status = "pending"))
                                    when (CloudSync.submitQuestion(ctx, store, q)) {
                                        CloudSync.SubmitResult.SENT -> sent++
                                        CloudSync.SubmitResult.QUEUED -> queued++
                                        CloudSync.SubmitResult.LOCAL_ONLY -> { }
                                    }
                                }
                                submitMsg = when {
                                    sent > 0 -> "أُرسلت $sent أسئلة للأدمن — ستظهر في بنك الأسئلة بعد اعتمادها."
                                    queued > 0 -> "حُفظت الأسئلة وستُرسل للأدمن عند عودة الاتصال، وتظهر بعد اعتمادها."
                                    else -> "حُفظت الأسئلة للمراجعة في لوحة الأدمن المنفصلة."
                                }
                                submitting = false
                                state.bump()
                            }
                        }
                    },
                    modifier = Modifier.weight(1.2f), enabled = !busy && !submitting,
                )
            }
            val sm = submitMsg
            if (sm != null) {
                Text(sm, color = Palette.Accent, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }

        // ---- المجموعات المحفوظة (أوفلاين) ----
        SectionTitle("مجموعاتي المحفوظة")
        if (savedSets.isEmpty()) {
            Text("لا مجموعات محفوظة بعد — ولّد أول مجموعة وحتلقاها هنا تتدرب عليها بدون نت.",
                fontSize = 13.sp, color = Palette.TextSecondary)
        }
        savedSets.take(10).forEach { s ->
            Card(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                    currentSet = s; picked = emptyMap(); submitMsg = null; error = null
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(
                    1.dp,
                    if (currentSet?.id == s.id) Palette.Accent else Palette.CardBorder,
                ),
                colors = CardDefaults.cardColors(containerColor = Palette.Card),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${s.subject} — ${s.grade}", fontWeight = FontWeight.Bold,
                            color = Palette.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${s.difficulty} · ${s.questions.size} سؤال · " +
                                SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(s.date)),
                            fontSize = 12.sp, color = Palette.TextSecondary,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    IconButton(onClick = {
                        store.deleteGeneratedSet(s.id)
                        if (currentSet?.id == s.id) { currentSet = null; picked = emptyMap() }
                        state.bump()
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = "حذف المجموعة", tint = Palette.Error)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
