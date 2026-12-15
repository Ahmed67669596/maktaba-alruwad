package com.maktaba.app.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.maktaba.app.data.ExamResult
import com.maktaba.app.data.Question
import com.maktaba.app.data.Quizzes
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** سؤال امتحان مع موضوعه (عنوان مجموعته) لتحليل الأخطاء. */
private data class ExamItem(val question: Question, val topic: String)

private fun playableQ(q: Question): Boolean =
    q.kind != "essay" && q.options.size >= 2 && q.answer in q.options.indices

private fun normSubjectKey(s: String): String =
    s.trim().lowercase()
        .replace('ة', 'ه').replace('ى', 'ي')
        .replace('إ', 'ا').replace('أ', 'ا').replace('آ', 'ا')
        .split(Regex("\\s+")).joinToString("") { it.removePrefix("ال") }

private fun sameSubjectName(a: String, b: String): Boolean {
    val x = normSubjectKey(a); val y = normSubjectKey(b)
    if (x.isEmpty() || y.isEmpty()) return false
    return x == y || (x.length >= 3 && y.contains(x)) || (y.length >= 3 && x.contains(y))
}

/**
 * كل أسئلة صف واحد من مصادر التطبيق الحقيقية: مجموعات مدمجة/سحابية
 * (59 مجموعة)، مجموعات مولّدة محفوظة، وبنك الأسئلة المعتمد.
 * تُزال المكررات بنص السؤال. لا أسئلة مخترعة أبداً.
 */
private fun examPool(
    state: AppState,
    context: android.content.Context,
    grade: String,
): List<ExamItem> {
    val out = mutableListOf<ExamItem>()
    try {
        for (quiz in Quizzes.forGrade(context, grade)) {
            for (q in quiz.questions) {
                if (playableQ(q)) out.add(ExamItem(q, quiz.title))
            }
        }
    } catch (_: Throwable) { }
    try {
        for (set in state.store.generatedSets().filter { it.grade == grade }) {
            for (q in set.questions) {
                if (playableQ(q)) out.add(ExamItem(q, set.bookName))
            }
        }
    } catch (_: Throwable) { }
    try {
        for (q in state.store.approvedQuestions()) {
            if (playableQ(q)) out.add(ExamItem(q, "بنك الأسئلة المعتمد"))
        }
    } catch (_: Throwable) { }
    val seen = mutableSetOf<String>()
    return out.filter { item ->
        val key = item.question.text.trim().replace(Regex("\\s+"), " ")
        key.isNotBlank() && seen.add(key)
    }
}

private enum class MockStage { SETUP, RUNNING, RESULT }

/**
 * امتحان محاكاة كامل بزمن: اختيار الصف والمادة وعدد الأسئلة والمدة،
 * عدّاد تنازلي، تسليم فوري التصحيح، تحليل أخطاء (مواد ومواضيع ضعيفة)،
 * ومراجعة كل سؤال بإجابته الصحيحة وشرحها. النتيجة تُسجَّل في تتبع
 * نقاط الضعف نفسه الذي تغذيه الخطة الذكية (subjectAccuracy/weakTopics).
 */
@Composable
fun MockExamScreen(state: AppState, nav: NavController) {
    val ctx = LocalContext.current
    val store = state.store
    val grades = remember {
        Catalog.stages.flatMap { s -> s.grades.map { s.name to it.name } }
    }
    var grade by remember {
        mutableStateOf(
            grades.firstOrNull { it.second == Quizzes.THIRD_SECONDARY }?.second
                ?: grades.lastOrNull()?.second ?: ""
        )
    }
    val pool = remember(grade, state.refresh) { examPool(state, ctx, grade) }
    val subjects = remember(pool) {
        pool.groupBy { it.question.subject.ifBlank { "عام" } }
            .entries
            .sortedWith(compareBy({ Catalog.subjectRank(it.key) }, { it.key }))
            .map { it.key to it.value.size }
    }
    var subject by remember(grade) { mutableStateOf<String?>(null) } // null = كل المواد
    val available = remember(pool, subject) {
        if (subject == null) pool
        else pool.filter { sameSubjectName(it.question.subject, subject!!) }
    }
    var countChoice by remember { mutableStateOf(20) }
    var minutesChoice by remember { mutableStateOf(30) }

    var stage by remember { mutableStateOf(MockStage.SETUP) }
    var examItems by remember { mutableStateOf<List<ExamItem>>(emptyList()) }
    var answers by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var idx by remember { mutableStateOf(0) }
    var secondsLeft by remember { mutableStateOf(0) }
    var totalSeconds by remember { mutableStateOf(0) }
    var startedAt by remember { mutableStateOf(0L) }
    var finishedAt by remember { mutableStateOf(0L) }
    var timedOut by remember { mutableStateOf(false) }
    var recorded by remember { mutableStateOf(false) }
    var showSubmitConfirm by remember { mutableStateOf(false) }
    var showQuitConfirm by remember { mutableStateOf(false) }
    var reviewOnlyWrong by remember { mutableStateOf(false) }

    fun finish(timeout: Boolean) {
        if (stage != MockStage.RUNNING) return
        timedOut = timeout
        finishedAt = System.currentTimeMillis()
        stage = MockStage.RESULT
    }

    LaunchedEffect(stage) {
        if (stage != MockStage.RUNNING) return@LaunchedEffect
        while (stage == MockStage.RUNNING && secondsLeft > 0) {
            delay(1000)
            if (stage == MockStage.RUNNING) secondsLeft--
        }
        if (stage == MockStage.RUNNING && secondsLeft <= 0) finish(timeout = true)
    }

    BackHandler(enabled = stage == MockStage.RUNNING) { showQuitConfirm = true }
    BackHandler(enabled = stage == MockStage.RESULT) {
        stage = MockStage.SETUP
    }

    Column(Modifier.fillMaxSize().background(Palette.Background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TopCircleButton(
                onClick = {
                    when (stage) {
                        MockStage.RUNNING -> showQuitConfirm = true
                        MockStage.RESULT -> stage = MockStage.SETUP
                        MockStage.SETUP -> nav.popBackStack()
                    }
                },
                size = 44.dp,
            ) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "رجوع",
                    tint = Palette.TextPrimary, modifier = Modifier.padding(11.dp))
            }
            Column(Modifier.weight(1f)) {
                Text("امتحان محاكاة كامل بزمن", color = Palette.TextPrimary,
                    fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1,
                    softWrap = false, overflow = TextOverflow.Ellipsis)
                Text("أسئلة حقيقية من بنكك ومجموعاتك — تصحيح وتحليل أخطاء فوري",
                    color = Palette.TextSecondary, fontSize = 12.sp, maxLines = 1,
                    softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(13.dp))
                    .background(Palette.AccentTint),
                contentAlignment = Alignment.Center,
            ) { GlyphIcon(Glyph.EXAM, Palette.Accent, 26.dp) }
        }

        when (stage) {
            MockStage.SETUP -> {
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
                ) {
                    item { SectionTitle("اختر الصف") }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            grades.chunked(2).forEach { pair ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    pair.forEach { (_, g) ->
                                        ChipButton(g, selected = grade == g, onClick = {
                                            grade = g
                                        }, modifier = Modifier.weight(1f))
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    item { SectionTitle("اختر المادة") }
                    if (subjects.isEmpty()) {
                        item {
                            Text(
                                "لا أسئلة لهذا الصف بعد — المجموعات الجاهزة حالياً للصف الثالث ثانوي، " +
                                    "ولأي صف تقدر تولّد أسئلة من كتابك بالذكاء الاصطناعي من تبويب «الأسئلة» " +
                                    "أو تضيف سؤالاً لاعتماد الأدمن، وحتظهر هنا طوالي.",
                                color = Palette.TextSecondary,
                            )
                            AppButton("ولّد أسئلة بالذكاء الاصطناعي",
                                onClick = { nav.navigate("quiz") },
                                modifier = Modifier.padding(top = 12.dp))
                        }
                    } else {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ChipButton(
                                    "كل المواد — امتحان شامل (${pool.size} سؤال)",
                                    selected = subject == null,
                                    onClick = { subject = null },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                subjects.chunked(2).forEach { pair ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        pair.forEach { (name, n) ->
                                            ChipButton("$name ($n)",
                                                selected = subject == name,
                                                onClick = { subject = name },
                                                modifier = Modifier.weight(1f))
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                        item { SectionTitle("عدد الأسئلة") }
                        item {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                            ) {
                                listOf(10, 20, 30, 50).forEach { n ->
                                    ChipButton("$n سؤال",
                                        selected = countChoice == n,
                                        onClick = { countChoice = n })
                                }
                            }
                            val realCount = minOf(countChoice, available.size)
                            Text(
                                if (realCount < countChoice)
                                    "المتاح في ${subject ?: "كل المواد"}: ${available.size} سؤال — حيكون امتحانك $realCount سؤال."
                                else "حيكون امتحانك $realCount سؤال من ${available.size} متاح.",
                                fontSize = 13.sp, color = Palette.TextSecondary,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        item { SectionTitle("مدة الامتحان") }
                        item {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                            ) {
                                listOf(10, 20, 30, 45, 60, 90).forEach { m ->
                                    ChipButton("$m دقيقة",
                                        selected = minutesChoice == m,
                                        onClick = { minutesChoice = m })
                                }
                            }
                        }
                        item {
                            Spacer(Modifier.height(16.dp))
                            AppButton(
                                text = "ابدأ الامتحان الآن",
                                onClick = {
                                    val realCount = minOf(countChoice, available.size)
                                    if (realCount > 0) {
                                        examItems = available.shuffled().take(realCount)
                                        answers = emptyMap()
                                        idx = 0
                                        totalSeconds = minutesChoice * 60
                                        secondsLeft = totalSeconds
                                        startedAt = System.currentTimeMillis()
                                        finishedAt = 0L
                                        timedOut = false
                                        recorded = false
                                        reviewOnlyWrong = false
                                        stage = MockStage.RUNNING
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = available.isNotEmpty(),
                            )
                            Text(
                                "التصحيح والشرح يظهران بعد التسليم بس — زي الامتحان الحقيقي. " +
                                    "النتيجة بتتسجل في نقاط ضعفك وتغذي خطتك الذكية.",
                                fontSize = 12.sp, color = Palette.TextSecondary,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                    // سجل النتائج ونقاط الضعف الحالية
                    val history = try { store.examHistory() } catch (_: Throwable) { emptyList() }
                    val weak = try {
                        store.weakSubjects().entries.sortedBy { it.value }
                    } catch (_: Throwable) { emptyList() }
                    val weakTopics = try { store.weakTopics(5) } catch (_: Throwable) { emptyList() }
                    if (weak.isNotEmpty() || weakTopics.isNotEmpty()) {
                        item { SectionTitle("مراجعة ذكية — نقاط ضعفك") }
                        items(weak) { (s, acc) ->
                            Text("• $s — دقتك ${"%.0f".format(acc * 100)}٪",
                                color = Palette.TextPrimary,
                                modifier = Modifier.padding(vertical = 2.dp))
                        }
                        items(weakTopics) { t ->
                            Text("• موضوع: ${t.topic} (${t.subject}) — ${"%.0f".format(t.accuracy * 100)}٪ من ${t.total} سؤال",
                                fontSize = 13.sp, color = Palette.TextSecondary,
                                modifier = Modifier.padding(vertical = 2.dp))
                        }
                    }
                    if (history.isNotEmpty()) {
                        item { SectionTitle("سجل نتائجي") }
                        items(history.takeLast(6).reversed()) { r ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(vertical = 3.dp),
                            ) {
                                Text(r.subject, modifier = Modifier.width(110.dp),
                                    fontSize = 13.sp, maxLines = 1, softWrap = false,
                                    overflow = TextOverflow.Ellipsis)
                                Box(Modifier.weight(1f)) {
                                    GradientProgress(
                                        if (r.total > 0) r.score.toFloat() / r.total else 0f)
                                }
                                Text(
                                    "${r.score}/${r.total} · " +
                                        SimpleDateFormat("MM-dd", Locale.getDefault())
                                            .format(Date(r.date)),
                                    fontSize = 12.sp, color = Palette.TextSecondary,
                                    modifier = Modifier.padding(start = 8.dp),
                                    maxLines = 1, softWrap = false,
                                )
                            }
                        }
                    }
                }
            }

            MockStage.RUNNING -> {
                val item = examItems.getOrNull(idx)
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val urgent = secondsLeft <= 60
                        Text(
                            "⏱ %02d:%02d".format(secondsLeft / 60, secondsLeft % 60),
                            fontSize = 20.sp, fontWeight = FontWeight.Bold,
                            color = if (urgent) Palette.Error else Palette.Accent,
                            maxLines = 1, softWrap = false,
                        )
                        Spacer(Modifier.weight(1f))
                        Text("أجبت ${answers.size} من ${examItems.size}",
                            color = Palette.TextSecondary, fontSize = 13.sp,
                            maxLines = 1, softWrap = false)
                    }
                    GradientProgress(
                        progress = if (totalSeconds > 0)
                            secondsLeft.toFloat() / totalSeconds else 0f,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    // أرقام الأسئلة: تنقّل سريع وحالة كل سؤال
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                    ) {
                        examItems.indices.forEach { i ->
                            val answered = answers.containsKey(i)
                            Box(
                                Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
                                    .background(
                                        when {
                                            i == idx -> Palette.Accent
                                            answered -> Palette.AccentTint
                                            else -> Palette.Card
                                        }
                                    )
                                    .clickable { idx = i },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("${i + 1}", fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (i == idx) Palette.OnAccent
                                        else if (answered) Palette.Accent
                                        else Palette.TextSecondary)
                            }
                        }
                    }
                    if (item == null) {
                        Text("لا سؤال هنا.", color = Palette.TextSecondary)
                    } else {
                        val q = item.question
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                "سؤال ${idx + 1} من ${examItems.size} · ${q.subject} · ${item.topic}",
                                color = Palette.TextSecondary, fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(q.text, fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Palette.TextPrimary,
                                modifier = Modifier.padding(vertical = 10.dp))
                            q.options.forEachIndexed { i, opt ->
                                val chosen = answers[idx] == i
                                Card(
                                    modifier = Modifier.fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                        .clickable { answers = answers + (idx to i) },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (chosen) Palette.Accent else Palette.CardBorder),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (chosen)
                                            Color(0xFF1E4630) else Palette.Card),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(14.dp),
                                    ) {
                                        Text(opt, color = Palette.TextPrimary,
                                            modifier = Modifier.weight(1f))
                                        if (chosen) Text("✓", color = Palette.Accent,
                                            fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(vertical = 12.dp),
                    ) {
                        AppOutlinedButton("السابق",
                            onClick = { if (idx > 0) idx-- },
                            modifier = Modifier.weight(1f), enabled = idx > 0)
                        if (idx < examItems.size - 1) {
                            AppButton("التالي", onClick = { idx++ },
                                modifier = Modifier.weight(1f))
                        }
                        AppButton("تسليم الامتحان", onClick = {
                            if (answers.size < examItems.size) showSubmitConfirm = true
                            else finish(timeout = false)
                        }, modifier = Modifier.weight(1.4f))
                    }
                }
            }

            MockStage.RESULT -> {
                val score = examItems.indices.count {
                    answers[it] == examItems[it].question.answer
                }
                val total = examItems.size
                val pct = if (total > 0) score * 100 / total else 0
                val usedSec = if (finishedAt > startedAt)
                    ((finishedAt - startedAt) / 1000).toInt() else totalSeconds - secondsLeft
                // تحليل حسب المادة والموضوع
                val bySubject = examItems.indices.groupBy {
                    examItems[it].question.subject.ifBlank { "عام" }
                }.map { (s, ids) ->
                    Triple(s, ids.count { answers[it] == examItems[it].question.answer }, ids.size)
                }.sortedBy { if (it.third > 0) it.second.toFloat() / it.third else 1f }
                val byTopic = examItems.indices.groupBy {
                    examItems[it].question.subject.ifBlank { "عام" } to examItems[it].topic
                }.map { (key, ids) ->
                    Triple(key, ids.count { answers[it] == examItems[it].question.answer }, ids.size)
                }.sortedBy { if (it.third > 0) it.second.toFloat() / it.third else 1f }
                val weakTopicsHere = byTopic.filter {
                    it.third > 0 && it.second.toFloat() / it.third < 0.6f
                }

                LaunchedEffect(stage) {
                    // تسجيل مرة واحدة في تتبع نقاط الضعف/الخطة الذكية.
                    try {
                        if (!recorded && total > 0) {
                            recorded = true
                            val now = System.currentTimeMillis()
                            for ((s, correct, n) in bySubject) {
                                store.addExam(ExamResult(s, correct, n, now))
                            }
                            for ((key, correct, n) in byTopic) {
                                store.recordTopicResult(key.first, key.second, correct, n)
                            }
                            store.addPoints(score * 2)
                            store.recordActivityToday()
                            state.bump()
                        }
                    } catch (_: Throwable) { }
                }

                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
                ) {
                    item {
                        Card(
                            Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, Palette.Cyan.copy(alpha = 0.55f)),
                            colors = CardDefaults.cardColors(containerColor = Palette.AccentTint),
                        ) {
                            Column(
                                Modifier.padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    if (timedOut) "انتهى الوقت — تم التسليم تلقائياً"
                                    else "انتهى الامتحان 🎉",
                                    fontSize = 18.sp, fontWeight = FontWeight.Bold,
                                    color = Palette.TextPrimary,
                                )
                                Text("$score من $total — $pct٪",
                                    fontSize = 30.sp, fontWeight = FontWeight.Bold,
                                    color = Palette.Accent,
                                    modifier = Modifier.padding(top = 8.dp))
                                Text(
                                    when {
                                        pct >= 90 -> "ممتاز! مستوى جاهزية عالي 🏆"
                                        pct >= 75 -> "جيد جداً — قربت من القمة"
                                        pct >= 60 -> "جيد — راجع أخطاءك تحت وحتتقدم"
                                        pct >= 40 -> "محتاج مراجعة — تحليل الأخطاء تحت يوريك تبدأ من وين"
                                        else -> "ما تستسلم — راجع المواضيع الضعيفة وارجع حاول تاني"
                                    },
                                    color = Palette.TextPrimary, fontSize = 14.sp,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                                Text(
                                    "الزمن المستغرق: %02d:%02d".format(usedSec / 60, usedSec % 60) +
                                        " من $minutesChoice دقيقة · أجبت ${answers.size} من $total",
                                    fontSize = 12.sp, color = Palette.TextSecondary,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                                GradientProgress(
                                    if (total > 0) score.toFloat() / total else 0f,
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                        }
                    }
                    item { SectionTitle("تحليل الأخطاء — حسب المادة") }
                    items(bySubject) { (s, correct, n) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 3.dp),
                        ) {
                            Text(s, modifier = Modifier.width(120.dp), fontSize = 13.sp,
                                maxLines = 1, softWrap = false,
                                overflow = TextOverflow.Ellipsis)
                            Box(Modifier.weight(1f)) {
                                GradientProgress(if (n > 0) correct.toFloat() / n else 0f)
                            }
                            Text("$correct/$n", fontSize = 12.sp,
                                color = if (n > 0 && correct.toFloat() / n < 0.6f)
                                    Palette.Error else Palette.TextSecondary,
                                modifier = Modifier.padding(start = 8.dp),
                                maxLines = 1, softWrap = false)
                        }
                    }
                    if (weakTopicsHere.isNotEmpty()) {
                        item { SectionTitle("مواضيع ضعيفة — راجعها أولاً") }
                        items(weakTopicsHere) { (key, correct, n) ->
                            Text(
                                "• ${key.second} (${key.first}): $correct من $n — " +
                                    "راجع دروسها في المكتبة وبطاقاتها، واتسجلت في نقاط ضعفك للخطة الذكية.",
                                fontSize = 13.sp, color = Palette.TextPrimary,
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                        }
                    } else {
                        item {
                            Text("لا مواضيع ضعيفة في هذا الامتحان ✓",
                                color = Palette.Accent,
                                modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                    item {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 14.dp),
                        ) {
                            ChipButton("مراجعة كل الأسئلة",
                                selected = !reviewOnlyWrong,
                                onClick = { reviewOnlyWrong = false })
                            ChipButton("أخطائي بس",
                                selected = reviewOnlyWrong,
                                onClick = { reviewOnlyWrong = true })
                        }
                    }
                    val reviewIds = examItems.indices.filter { i ->
                        !reviewOnlyWrong || answers[i] != examItems[i].question.answer
                    }
                    if (reviewIds.isEmpty()) {
                        item {
                            Text("لا أخطاء — علامة كاملة! 🎉",
                                color = Palette.Accent,
                                modifier = Modifier.padding(top = 10.dp))
                        }
                    }
                    itemsIndexed(reviewIds) { _, i ->
                        val item = examItems[i]
                        val q = item.question
                        val mine = answers[i]
                        val ok = mine == q.answer
                        Card(
                            Modifier.fillMaxWidth().padding(vertical = 5.dp),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(
                                1.dp,
                                if (ok) Palette.CardBorder else Palette.Error.copy(alpha = 0.6f)),
                            colors = CardDefaults.cardColors(containerColor = Palette.Card),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(
                                    "${i + 1}. ${if (ok) "✓" else "✗"} ${q.text}",
                                    fontWeight = FontWeight.SemiBold,
                                    color = Palette.TextPrimary,
                                )
                                Text("${q.subject} · ${item.topic}",
                                    fontSize = 12.sp, color = Palette.TextSecondary,
                                    modifier = Modifier.padding(top = 3.dp))
                                Text(
                                    "إجابتك: " + (mine?.let { q.options.getOrNull(it) }
                                        ?: "لم تُجب"),
                                    fontSize = 13.sp,
                                    color = if (ok) Palette.Accent else Palette.Error,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                                if (!ok) {
                                    Text(
                                        "الإجابة الصحيحة: ${q.options.getOrNull(q.answer) ?: ""}",
                                        fontSize = 13.sp, color = Palette.Accent,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(top = 3.dp),
                                    )
                                }
                                if (q.explanation.isNotBlank()) {
                                    Text("الشرح: ${q.explanation}",
                                        fontSize = 13.sp,
                                        color = Palette.TextSecondary,
                                        modifier = Modifier.padding(top = 5.dp))
                                }
                            }
                        }
                    }
                    item {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(top = 16.dp),
                        ) {
                            AppButton("امتحان جديد", onClick = {
                                stage = MockStage.SETUP
                            }, modifier = Modifier.weight(1f))
                            AppOutlinedButton("شارك نتيجتي واتساب", onClick = {
                                com.maktaba.app.data.Share.result(
                                    ctx,
                                    "امتحان محاكاة — ${subject ?: "كل المواد"} ($grade)",
                                    score, total,
                                )
                            }, modifier = Modifier.weight(1.2f))
                        }
                        AppOutlinedButton("شوف نقاط ضعفك في خطتي", onClick = {
                            nav.navigate("plan")
                        }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                }
            }
        }
    }

    if (showSubmitConfirm) {
        val unanswered = examItems.size - answers.size
        AlertDialog(
            onDismissRequest = { showSubmitConfirm = false },
            title = { Text("تسليم الامتحان؟") },
            text = {
                Text("لسه عندك $unanswered سؤال بلا إجابة — حتتحسب خطأ. " +
                    "متأكد عايز تسلّم هسي؟")
            },
            confirmButton = {
                AppButton("سلّم الآن", onClick = {
                    showSubmitConfirm = false
                    finish(timeout = false)
                })
            },
            dismissButton = {
                AppTextButton("أكمل الامتحان", onClick = { showSubmitConfirm = false },
                    textColor = Palette.TextSecondary)
            },
        )
    }
    if (showQuitConfirm) {
        AlertDialog(
            onDismissRequest = { showQuitConfirm = false },
            title = { Text("الخروج من الامتحان؟") },
            text = { Text("إجاباتك الحالية ما حتتسجل لو طلعت هسي.") },
            confirmButton = {
                AppButton("اخرج بدون تسليم", onClick = {
                    showQuitConfirm = false
                    stage = MockStage.SETUP
                })
            },
            dismissButton = {
                AppTextButton("أكمل الامتحان", onClick = { showQuitConfirm = false },
                    textColor = Palette.TextSecondary)
            },
        )
    }
}
