package com.maktaba.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.navigation.NavController
import com.maktaba.app.AppState
import com.maktaba.app.data.Catalog
import com.maktaba.app.data.Question
import com.maktaba.app.data.Quizzes

/** مجموعة أسئلة قابلة للعب في «اختبر نفسك» مع مصدرها المعروض للطالب. */
private data class PlayableSet(
    val title: String,
    val subtitle: String,
    val questions: List<Question>,
)

private fun playable(questions: List<Question>): List<Question> =
    questions.filter { it.options.size >= 2 && it.answer in it.options.indices }

/** تطبيع اسم مادة للمطابقة (التربية الإسلامية ≈ تربيه اسلاميه). */
private fun normSubject(s: String): String =
    s.trim().lowercase()
        .replace('ة', 'ه').replace('ى', 'ي')
        .replace('إ', 'ا').replace('أ', 'ا').replace('آ', 'ا')
        .split(Regex("\\s+"))
        .joinToString("") { it.removePrefix("ال") }

private fun sameSubject(a: String, b: String): Boolean {
    val x = normSubject(a); val y = normSubject(b)
    if (x.isEmpty() || y.isEmpty()) return false
    return x == y || (x.length >= 3 && y.contains(x)) || (y.length >= 3 && x.contains(y))
}

/**
 * «اختبر نفسك» بنفس أزرار المكتبة: المراحل ← الصفوف ← المواد ←
 * مجموعات الاختبارات ← اللعب. كلها أوفلاين بلا روابط خارجية.
 * grade غير فارغة = الدخول من قسم الصف في المكتبة (يبدأ بالمواد،
 * والمسار يسمح بالرجوع للصفوف والمراحل).
 */
@Composable
fun SelfTestScreen(state: AppState, nav: NavController, grade: String) {
    val ctx = LocalContext.current
    var level by remember(grade) { mutableStateOf(if (grade.isBlank()) 0 else 2) }
    var stageName by remember(grade) {
        mutableStateOf(Catalog.stages.firstOrNull { s -> s.grades.any { it.name == grade } }?.name ?: "")
    }
    var selectedGrade by remember(grade) { mutableStateOf(grade) }
    var selectedSubject by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf<PlayableSet?>(null) }

    BackHandler(enabled = playing != null || level > 0) {
        when {
            playing != null -> playing = null
            level > 0 -> level -= 1
        }
    }

    val stage = Catalog.stages.firstOrNull { it.name == stageName }
    // مواد الصف وعدد مجموعات كل مادة
    val refresh = state.refresh
    val subjectSets = remember(selectedGrade, refresh, level) {
        if (selectedGrade.isBlank()) emptyMap()
        else try {
            val hidden = state.store.hiddenIds()
            val gradeFiles = Catalog.allFiles.filter { it.grade == selectedGrade && it.id !in hidden }
            val fileSubjects = Catalog.subjectsOf(gradeFiles).map { it.first }
            val bundled = Quizzes.forGrade(ctx, selectedGrade)
            val generated = state.store.generatedSets().filter { it.grade == selectedGrade }
            val bank = playable(state.store.approvedQuestions())
            val allSubjects = (fileSubjects + bundled.map { it.subject } + generated.map { it.subject })
                .filter { it.isNotBlank() }
                .distinctBy { normSubject(it) }
                .sortedWith(compareBy({ Catalog.subjectRank(it) }, { it }))
            allSubjects.associateWith { subject ->
                val sets = mutableListOf<PlayableSet>()
                bundled.filter { sameSubject(it.subject, subject) }.forEach { quiz ->
                    val qs = playable(quiz.questions)
                    if (qs.isNotEmpty()) sets.add(PlayableSet(
                        title = quiz.title,
                        subtitle = (if (quiz.fromCloud) "مجموعة من الأدمن" else "مجموعة جاهزة مدمجة") +
                            " · ${qs.size} سؤال",
                        questions = qs,
                    ))
                }
                generated.filter { sameSubject(it.subject, subject) }.forEach { set ->
                    val qs = playable(set.questions)
                    if (qs.isNotEmpty()) sets.add(PlayableSet(
                        title = "مجموعة مولّدة — ${set.bookName}",
                        subtitle = "من كتابك بالذكاء الاصطناعي" +
                            (if (set.difficulty.isNotBlank()) " · ${set.difficulty}" else "") +
                            " · ${qs.size} سؤال",
                        questions = qs,
                    ))
                }
                val bankQs = bank.filter { sameSubject(it.subject, subject) }
                if (bankQs.isNotEmpty()) sets.add(PlayableSet(
                    title = "أسئلة بنك الأسئلة المعتمدة",
                    subtitle = "معتمدة من الأدمن · ${bankQs.size} سؤال",
                    questions = bankQs,
                ))
                sets
            }.filterValues { it.isNotEmpty() } // مواد بلا أسئلة لا تظهر أصلاً
        } catch (_: Throwable) { emptyMap() }
    }

    Column(Modifier.fillMaxSize().background(Palette.Background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TopCircleButton(
                onClick = {
                    when {
                        playing != null -> playing = null
                        level > 0 -> level -= 1
                        else -> nav.popBackStack()
                    }
                },
                size = 44.dp,
            ) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "رجوع",
                    tint = Palette.TextPrimary, modifier = Modifier.padding(11.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("اختبر نفسك", color = Palette.TextPrimary, fontWeight = FontWeight.Bold,
                    fontSize = 18.sp, maxLines = 1, softWrap = false,
                    overflow = TextOverflow.Ellipsis)
                Text("أسئلة حسب المرحلة والصف والمادة — تعمل أوفلاين",
                    color = Palette.TextSecondary, fontSize = 12.sp,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(13.dp)).background(Palette.AccentTint),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.QUIZ, Palette.Accent, 26.dp) }
        }

        val current = playing
        if (current != null) {
            QuizPlayer(state, current) { playing = null }
            return@Column
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            val crumbs = mutableListOf("اختبر نفسك")
            if (level >= 1) crumbs.add(stageName.replace("المرحلة ", ""))
            if (level >= 2) crumbs.add(selectedGrade)
            if (level >= 3) crumbs.add(selectedSubject ?: "")
            Breadcrumb(crumbs) { i -> level = i }
            when (level) {
                0 -> { // المراحل
                    SectionTitle("اختر المرحلة")
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Catalog.stages.forEach { s ->
                            NavBigButton(
                                title = s.name,
                                subtitle = "${s.grades.size} صف",
                                glyph = when {
                                    s.name.contains("ابتدائية") -> Glyph.BOOK
                                    s.name.contains("متوسطة") -> Glyph.LAYERS
                                    else -> Glyph.LIBRARY
                                },
                                accent = s.name.contains("ثانوية"),
                                modifier = Modifier.fillMaxWidth(),
                            ) { stageName = s.name; selectedGrade = ""; selectedSubject = null; level = 1 }
                        }
                    }
                }
                1 -> { // الصفوف
                    SectionTitle("اختر الصف — $stageName")
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items((stage?.grades ?: emptyList()).chunked(2)) { pair ->
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { g ->
                                    NavBigButton(
                                        title = g.name, subtitle = "أسئلة حسب المادة",
                                        glyph = Glyph.QUIZ,
                                        accent = g.name.contains("الثالث"),
                                        modifier = Modifier.weight(1f),
                                    ) { selectedGrade = g.name; selectedSubject = null; level = 2 }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                2 -> { // المواد
                    SectionTitle("مواد $selectedGrade")
                    if (subjectSets.isEmpty()) {
                        Text("لا مواد أو أسئلة لهذا الصف بعد — ولّد أسئلة من كتابك بالذكاء الاصطناعي من تبويب «الأسئلة» وستظهر هنا.",
                            color = Palette.TextSecondary)
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(subjectSets.entries.toList().chunked(2)) { pair ->
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { (subject, sets) ->
                                    NavBigButton(
                                        title = subject,
                                        subtitle = if (sets.isEmpty()) "لا أسئلة بعد"
                                            else "${sets.size} اختبار · ${sets.sumOf { it.questions.size }} سؤال",
                                        glyph = subjectGlyph(subject),
                                        modifier = Modifier.weight(1f),
                                    ) { selectedSubject = subject; level = 3 }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                else -> { // مجموعات المادة
                    SectionTitle(selectedSubject ?: "")
                    val sets = subjectSets[selectedSubject].orEmpty()
                    if (sets.isEmpty()) {
                        Text("لا أسئلة بعد لهذه المادة — ولّد أسئلة من كتابها بالذكاء الاصطناعي من تبويب «الأسئلة» وستظهر هنا.",
                            color = Palette.TextSecondary)
                    }
                    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        items(sets) { set ->
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
                                    .clickable { playing = set },
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, Palette.CardBorder),
                                colors = CardDefaults.cardColors(containerColor = Palette.Card),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                ) {
                                    Box(
                                        Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))
                                            .background(Palette.AccentTint),
                                        contentAlignment = Alignment.Center,
                                    ) { GlyphIcon(Glyph.EXAM, Palette.Accent, 28.dp) }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(set.title, fontWeight = FontWeight.Bold,
                                            color = Palette.TextPrimary, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                        Text(set.subtitle, fontSize = 12.sp,
                                            color = Palette.TextSecondary, maxLines = 1,
                                            softWrap = false, overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 4.dp))
                                    }
                                    GlyphIcon(Glyph.CHEVRON, Palette.TextSecondary, 22.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** مشغّل اختبار أصلي: سؤال واحد كل مرة، تظليل فوري، شرح، نتيجة وإعادة. */
@Composable
private fun QuizPlayer(state: AppState, set: PlayableSet, onExit: () -> Unit) {
    var idx by remember(set) { mutableStateOf(0) }
    var selected by remember(set) { mutableStateOf<Int?>(null) }
    var score by remember(set) { mutableStateOf(0) }
    var finished by remember(set) { mutableStateOf(false) }
    var recorded by remember(set) { mutableStateOf(false) }
    val quizCtx = LocalContext.current
    val questions = set.questions
    val q = questions.getOrNull(idx)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text(set.title, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            color = Palette.TextPrimary, maxLines = 1, softWrap = false,
            overflow = TextOverflow.Ellipsis)
        if (finished || q == null) {
            Spacer(Modifier.height(24.dp))
            Text("انتهى الاختبار 🎉", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                color = Palette.TextPrimary)
            Text(
                "نتيجتك: $score من ${questions.size}" +
                    if (questions.isNotEmpty()) " (${score * 100 / questions.size}٪)" else "",
                fontSize = 16.sp, color = Palette.Accent, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 10.dp),
            )
            GradientProgress(
                progress = if (questions.isEmpty()) 0f
                    else score.toFloat() / questions.size,
                modifier = Modifier.padding(top = 14.dp),
            )
            // تسجيل النتيجة مرة واحدة: تغذي نقاط الضعف والخطة الذكية.
            androidx.compose.runtime.LaunchedEffect(finished) {
                try {
                    if (finished && !recorded && questions.isNotEmpty()) {
                        recorded = true
                        state.store.addExam(com.maktaba.app.data.ExamResult(
                            questions.firstOrNull()?.subject?.ifBlank { set.title } ?: set.title,
                            score, questions.size, System.currentTimeMillis(),
                        ))
                        state.store.addPoints(score * 2)
                        state.bump()
                    }
                } catch (_: Throwable) { }
            }
            AppOutlinedButton("شارك نتيجتي واتساب", onClick = {
                com.maktaba.app.data.Share.result(quizCtx, set.title, score, questions.size)
            }, modifier = Modifier.padding(top = 16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 20.dp),
            ) {
                AppButton("إعادة الاختبار", onClick = {
                    idx = 0; selected = null; score = 0; finished = false; recorded = false
                }, modifier = Modifier.weight(1f))
                AppOutlinedButton("رجوع للقائمة", onClick = onExit,
                    modifier = Modifier.weight(1f))
            }
            return@Column
        }

        Text("سؤال ${idx + 1} من ${questions.size} · ${q.subject}",
            color = Palette.TextSecondary, fontSize = 13.sp,
            modifier = Modifier.padding(top = 6.dp))
        GradientProgress(
            progress = idx.toFloat() / questions.size.coerceAtLeast(1),
            modifier = Modifier.padding(vertical = 10.dp),
        )
        Text(q.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            color = Palette.TextPrimary)
        if (q.sourceFile.isNotEmpty()) {
            Text("المصدر: ${q.sourceFile}" +
                if (q.sourcePage > 0) " — صفحة ${q.sourcePage}" else "",
                fontSize = 12.sp, color = Palette.TextSecondary,
                modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(12.dp))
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
                        if (i == q.answer) score++
                    },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Palette.CardBorder),
                colors = CardDefaults.cardColors(containerColor = color),
            ) {
                Text(opt, color = Palette.TextPrimary,
                    modifier = Modifier.padding(14.dp))
            }
        }
        if (selected != null) {
            Text(
                if (selected == q.answer) "إجابة صحيحة! ✅" else "إجابة خاطئة.",
                fontWeight = FontWeight.Bold,
                color = if (selected == q.answer) Palette.Accent else Palette.Error,
                modifier = Modifier.padding(top = 10.dp),
            )
            if (q.explanation.isNotBlank()) {
                Text("الشرح: ${q.explanation}", color = Palette.TextSecondary,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppOutlinedButton("رجوع للقائمة", onClick = onExit, modifier = Modifier.weight(1f))
            AppButton(
                text = if (idx < questions.size - 1) "التالي" else "عرض النتيجة",
                onClick = {
                    if (idx < questions.size - 1) {
                        idx++; selected = null
                    } else {
                        finished = true
                    }
                },
                enabled = selected != null,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
