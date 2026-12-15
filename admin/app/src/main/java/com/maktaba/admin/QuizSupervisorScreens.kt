package com.maktaba.admin

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// ---------- الاختبارات: مجموعات (صف/مادة) وأسئلتها ----------

@Composable
fun CloudQuizzes(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var quizzes by remember { mutableStateOf<List<CloudQuiz>>(emptyList()) }
    var questions by remember { mutableStateOf<List<CloudQuizQuestion>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var selectedId by remember { mutableStateOf<String?>(null) }

    // نموذج المجموعة
    var editingId by remember { mutableStateOf("") }
    var grade by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(true) }
    var editingSort by remember { mutableStateOf(0) }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }

    // استيراد من رابط QuizBot (قائمة انتظار)
    var imports by remember { mutableStateOf<List<CloudQuizImport>>(emptyList()) }
    var importError by remember { mutableStateOf<String?>(null) }
    var impUrl by remember { mutableStateOf("") }
    var impGrade by remember { mutableStateOf("") }
    var impSubject by remember { mutableStateOf("") }
    var impTitle by remember { mutableStateOf("") }

    val grades = remember { Catalog.files.map { it.grade }.distinct() }

    LaunchedEffect(reload) {
        loading = true; error = null
        try {
            quizzes = Cloud.listQuizzes(code)
            questions = Cloud.listQuizQuestions(code)
        } catch (e: CloudException) { error = e.message }
        try {
            imports = Cloud.listQuizImports(code); importError = null
        } catch (e: CloudException) { importError = e.message }
        loading = false
    }

    fun act(block: suspend () -> Unit) {
        scope.launch {
            try { block(); reload++ }
            catch (e: CloudException) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
        }
    }
    fun resetForm() {
        editingId = ""; grade = ""; subject = ""; title = ""
        visible = true; editingSort = 0
    }

    val selected = quizzes.firstOrNull { it.id == selectedId }
    if (selected != null) {
        QuizQuestionsEditor(
            code = code, quiz = selected,
            questions = questions.filter { it.quizId == selected.id }
                .sortedWith(compareBy({ it.sort }, { it.q })),
            onBack = { selectedId = null },
            onChanged = { reload++ },
        )
        return
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("مجموعات اختبارات تظهر للطلاب في تطبيقهم حسب الصف والمادة. " +
                "المجموعة المخفية لا يراها الطلاب، وأسئلتها لا تصلهم.",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            AdminCard {
                Text(if (editingId.isEmpty()) "مجموعة اختبار جديدة" else "تعديل مجموعة الاختبار",
                    color = Palette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                Text("الصف:", color = Palette.TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    grades.forEach { g -> Chip(g, grade == g) { grade = g } }
                }
                Spacer(Modifier.height(8.dp))
                AdminField(grade, { grade = it }, "الصف (مثال: الصف الثالث ثانوي)")
                Spacer(Modifier.height(8.dp))
                AdminField(subject, { subject = it }, "المادة (مثال: الرياضيات)")
                Spacer(Modifier.height(8.dp))
                AdminField(title, { title = it }, "عنوان المجموعة (مثال: اختبار الوحدة الأولى)")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("ظاهرة للطلاب", visible) { visible = true }
                    Chip("مخفية", !visible) { visible = false }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GreenButton(if (editingId.isEmpty()) "إضافة المجموعة" else "حفظ التعديل") {
                        when {
                            grade.isBlank() -> Toast.makeText(ctx, "اختر الصف", Toast.LENGTH_SHORT).show()
                            subject.isBlank() -> Toast.makeText(ctx, "اكتب المادة", Toast.LENGTH_SHORT).show()
                            title.isBlank() -> Toast.makeText(ctx, "اكتب عنوان المجموعة", Toast.LENGTH_SHORT).show()
                            else -> act {
                                Cloud.upsertQuiz(code, CloudQuiz(
                                    id = editingId, grade = grade.trim(),
                                    subject = subject.trim(), title = title.trim(),
                                    visible = visible,
                                    sort = if (editingId.isEmpty()) quizzes.size else editingSort))
                                resetForm()
                                Toast.makeText(ctx, "تم حفظ المجموعة", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    if (editingId.isNotEmpty()) GhostButton("إلغاء التعديل") { resetForm() }
                }
            }
            Spacer(Modifier.height(12.dp))
            AdminCard {
                Text("استيراد من رابط QuizBot", color = Palette.TextPrimary,
                    fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("الصق رابط الاختبار وحدّد الصف والمادة والعنوان، وسيُضاف لقائمة الانتظار. " +
                    "سيتم الاستيراد — تُستخرج الأسئلة لاحقاً من القائمة وتُنشأ المجموعة، " +
                    "فالاستيراد ليس فورياً ولا تظهر المجموعة للطلاب إلا بعد اكتماله.",
                    color = Palette.TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                AdminField(impUrl, { impUrl = it }, "رابط اختبار QuizBot")
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    grades.forEach { g -> Chip(g, impGrade == g) { impGrade = g } }
                }
                Spacer(Modifier.height(8.dp))
                AdminField(impGrade, { impGrade = it }, "الصف (مثال: الصف الثالث ثانوي)")
                Spacer(Modifier.height(8.dp))
                AdminField(impSubject, { impSubject = it }, "المادة (مثال: الرياضيات)")
                Spacer(Modifier.height(8.dp))
                AdminField(impTitle, { impTitle = it }, "عنوان المجموعة بعد الاستيراد")
                Spacer(Modifier.height(12.dp))
                GreenButton("إضافة لقائمة الانتظار") {
                    when {
                        !impUrl.trim().startsWith("http") ->
                            Toast.makeText(ctx, "الصق رابط الاختبار أولاً", Toast.LENGTH_SHORT).show()
                        impGrade.isBlank() ->
                            Toast.makeText(ctx, "اختر الصف", Toast.LENGTH_SHORT).show()
                        impSubject.isBlank() ->
                            Toast.makeText(ctx, "اكتب المادة", Toast.LENGTH_SHORT).show()
                        impTitle.isBlank() ->
                            Toast.makeText(ctx, "اكتب عنوان المجموعة", Toast.LENGTH_SHORT).show()
                        else -> act {
                            Cloud.addQuizImport(code, impUrl.trim(), impGrade.trim(),
                                impSubject.trim(), impTitle.trim())
                            impUrl = ""; impTitle = ""
                            Toast.makeText(ctx,
                                "أُضيف لقائمة الانتظار — سيتم الاستيراد لاحقاً",
                                Toast.LENGTH_LONG).show()
                        }
                    }
                }
                importError?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = Palette.Error, fontSize = 14.sp)
                }
                if (imports.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text("قائمة انتظار الاستيراد (${imports.size})",
                        color = Palette.TextPrimary, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold)
                    imports.forEach { imp ->
                        Spacer(Modifier.height(8.dp))
                        Text(imp.title.ifBlank { "بدون عنوان" },
                            color = Palette.TextPrimary, fontWeight = FontWeight.Bold,
                            fontSize = 15.sp)
                        Text("${imp.grade} · ${imp.subject}",
                            color = Palette.TextSecondary, fontSize = 13.sp)
                        Text(imp.url, color = Palette.Cyan, fontSize = 12.sp)
                        Text(
                            when (imp.status) {
                                "done" -> "تم الاستيراد ✓"
                                "failed" -> "فشل الاستيراد — راجع الرابط أو اطلب إعادة المحاولة"
                                else -> "بانتظار الاستيراد — تُستخرج الأسئلة لاحقاً"
                            },
                            color = when (imp.status) {
                                "done" -> Palette.Accent
                                "failed" -> Palette.Error
                                else -> Palette.TextSecondary
                            },
                            fontSize = 13.sp)
                        Spacer(Modifier.height(4.dp))
                        GhostButton("حذف من القائمة", Palette.Error) {
                            act { Cloud.deleteQuizImport(code, imp.id) }
                        }
                    }
                }
            }
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Error, fontSize = 15.sp)
                Spacer(Modifier.height(6.dp))
                GhostButton("إعادة المحاولة") { reload++ }
            }
            if (loading) { Spacer(Modifier.height(10.dp)); Text("جارٍ التحميل…", color = Palette.TextSecondary) }
            if (!loading && quizzes.isEmpty() && error == null) {
                Spacer(Modifier.height(10.dp))
                Text("لا توجد مجموعات اختبارات بعد — أضف أول مجموعة من النموذج أعلاه، ثم افتح «الأسئلة» لإضافة أسئلتها.",
                    color = Palette.TextSecondary, fontSize = 14.sp)
            }
        }

        // التجميع: صف ← مادة ← مجموعات
        quizzes.groupBy { it.grade }.forEach { (g, byGrade) ->
            item { SectionTitle(if (g.isBlank()) "بدون صف" else g) }
            byGrade.groupBy { it.subject }.forEach { (s, bySubject) ->
                item {
                    Text(if (s.isBlank()) "بدون مادة" else s, color = Palette.Cyan,
                        fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 6.dp))
                }
                items(bySubject, key = { it.id }) { quiz ->
                    val count = questions.count { it.quizId == quiz.id }
                    AdminCard {
                        Text(quiz.title, color = Palette.TextPrimary,
                            fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("${quiz.grade} · ${quiz.subject} · $count سؤال",
                            color = Palette.TextSecondary, fontSize = 13.sp)
                        Text(if (quiz.visible) "ظاهرة للطلاب" else "مخفية عن الطلاب",
                            color = if (quiz.visible) Palette.Accent else Palette.Error,
                            fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        if (confirmDeleteId == quiz.id) {
                            Text("حذف المجموعة يحذف أسئلتها ($count) نهائياً — متأكد؟",
                                color = Palette.Error, fontSize = 14.sp)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GhostButton("تأكيد الحذف", Palette.Error) {
                                    confirmDeleteId = null
                                    act { Cloud.deleteQuiz(code, quiz.id) }
                                }
                                GhostButton("إلغاء") { confirmDeleteId = null }
                            }
                        } else {
                            Row(Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GreenButton("الأسئلة ($count)") { selectedId = quiz.id }
                                GhostButton("تعديل") {
                                    editingId = quiz.id; grade = quiz.grade
                                    subject = quiz.subject; title = quiz.title
                                    visible = quiz.visible; editingSort = quiz.sort
                                }
                                GhostButton(if (quiz.visible) "إخفاء" else "إظهار") {
                                    act { Cloud.upsertQuiz(code, quiz.copy(visible = !quiz.visible)) }
                                }
                                GhostButton("حذف", Palette.Error) { confirmDeleteId = quiz.id }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
fun QuizQuestionsEditor(
    code: String, quiz: CloudQuiz,
    questions: List<CloudQuizQuestion>,
    onBack: () -> Unit, onChanged: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var editingId by remember { mutableStateOf("") }
    var editingSort by remember { mutableStateOf(0) }
    var qText by remember { mutableStateOf("") }
    var options by remember { mutableStateOf(listOf("", "", "", "")) }
    var correct by remember { mutableStateOf(0) }
    var explanation by remember { mutableStateOf("") }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }

    fun act(block: suspend () -> Unit) {
        scope.launch {
            try { block(); onChanged() }
            catch (e: CloudException) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
        }
    }
    fun resetForm() {
        editingId = ""; qText = ""; options = listOf("", "", "", "")
        correct = 0; explanation = ""; editingSort = 0
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostButton("رجوع للمجموعات") { onBack() }
            }
            SectionTitle(quiz.title)
            Text("${quiz.grade} · ${quiz.subject} · ${questions.size} سؤال" +
                if (quiz.visible) "" else " · مخفية عن الطلاب",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            AdminCard {
                Text(if (editingId.isEmpty()) "سؤال جديد" else "تعديل سؤال",
                    color = Palette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                AdminField(qText, { qText = it }, "نص السؤال", singleLine = false)
                options.forEachIndexed { i, opt ->
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            AdminField(opt,
                                { v -> options = options.mapIndexed { j, o -> if (j == i) v else o } },
                                "الخيار ${i + 1}" + if (i >= 2) " (اختياري)" else "")
                        }
                        if (options.size > 2) {
                            GhostButton("حذف", Palette.Error) {
                                options = options.filterIndexed { j, _ -> j != i }
                                if (correct == i) correct = 0
                                else if (correct > i) correct--
                            }
                        }
                    }
                }
                if (options.size < 4) {
                    Spacer(Modifier.height(8.dp))
                    GhostButton("إضافة خيار") { options = options + "" }
                }
                Spacer(Modifier.height(10.dp))
                Text("الإجابة الصحيحة:", color = Palette.TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.indices.forEach { i -> Chip("${i + 1}", correct == i) { correct = i } }
                }
                Spacer(Modifier.height(8.dp))
                AdminField(explanation, { explanation = it }, "الشرح (اختياري)", singleLine = false)
                Spacer(Modifier.height(14.dp))
                QuestionPreview(qText, options, quiz.subject, quiz.grade)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GreenButton(if (editingId.isEmpty()) "إضافة السؤال" else "حفظ التعديل") {
                        // الخيارات الفارغة تُحذف مع إعادة حساب موضع الصحيحة.
                        val kept = options.mapIndexed { i, o -> i to o.trim() }
                            .filter { it.second.isNotEmpty() }
                        val correctPos = kept.indexOfFirst { it.first == correct }
                        when {
                            qText.isBlank() ->
                                Toast.makeText(ctx, "اكتب نص السؤال", Toast.LENGTH_SHORT).show()
                            kept.size < 2 ->
                                Toast.makeText(ctx, "أدخل خيارين على الأقل", Toast.LENGTH_SHORT).show()
                            correctPos < 0 ->
                                Toast.makeText(ctx, "الخيار الصحيح المحدد فارغ — املأه أو اختر غيره",
                                    Toast.LENGTH_SHORT).show()
                            else -> act {
                                Cloud.upsertQuizQuestion(code, CloudQuizQuestion(
                                    id = editingId, quizId = quiz.id, q = qText.trim(),
                                    options = kept.map { it.second }, correct = correctPos,
                                    explanation = explanation.trim(),
                                    sort = if (editingId.isEmpty()) questions.size else editingSort))
                                resetForm()
                                Toast.makeText(ctx, "تم حفظ السؤال", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    if (editingId.isNotEmpty()) GhostButton("إلغاء التعديل") { resetForm() }
                }
            }
            SectionTitle("أسئلة المجموعة (${questions.size})")
            if (questions.isEmpty())
                Text("لا أسئلة بعد — أضف أول سؤال من النموذج أعلاه.",
                    color = Palette.TextSecondary, fontSize = 14.sp)
        }
        items(questions, key = { it.id }) { q ->
            AdminCard {
                Text(q.q, color = Palette.TextPrimary,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                q.options.forEachIndexed { i, opt ->
                    Text("${i + 1}. $opt" + if (i == q.correct) "  ✓" else "",
                        color = if (i == q.correct) Palette.Accent else Palette.TextSecondary,
                        fontSize = 14.sp)
                }
                if (q.explanation.isNotBlank())
                    Text("الشرح: ${q.explanation}", color = Palette.TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                if (confirmDeleteId == q.id) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("تأكيد حذف السؤال", Palette.Error) {
                            confirmDeleteId = null
                            act { Cloud.deleteQuizQuestion(code, q.id) }
                        }
                        GhostButton("إلغاء") { confirmDeleteId = null }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("تعديل") {
                            editingId = q.id; editingSort = q.sort; qText = q.q
                            options = q.options.ifEmpty { listOf("", "") }
                            correct = q.correct.coerceIn(0, options.lastIndex.coerceAtLeast(0))
                            explanation = q.explanation
                        }
                        GhostButton("حذف", Palette.Error) { confirmDeleteId = q.id }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// ---------- المشرفون وصلاحياتهم ----------

@Composable
fun CloudSupervisors(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var supervisors by remember { mutableStateOf<List<CloudSupervisor>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    var editingId by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var newCode by remember { mutableStateOf("") }
    var permissions by remember { mutableStateOf<Set<String>>(emptySet()) }
    var active by remember { mutableStateOf(true) }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        loading = true; error = null
        try { supervisors = Cloud.listSupervisors(code) }
        catch (e: CloudException) { error = e.message }
        loading = false
    }

    fun act(block: suspend () -> Unit) {
        scope.launch {
            try { block(); reload++ }
            catch (e: CloudException) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
        }
    }
    fun resetForm() {
        editingId = null; name = ""; newCode = ""
        permissions = emptySet(); active = true
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("المشرف يدخل تطبيق الأدمن برمزه الخاص ويرى الأقسام المسموحة له فقط. " +
                "رمز المشرف يُحفظ مشفّراً على الخادم ولا يظهر هنا أبداً — سلّمه له بنفسك. " +
                "صلاحية «إدارة المشرفين» خطيرة: صاحبها يستطيع إضافة مشرفين بكل الصلاحيات، " +
                "فلا تمنحها إلا لمن تثق به تماماً.",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            AdminCard {
                Text(if (editingId == null) "مشرف جديد" else "تعديل مشرف",
                    color = Palette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                AdminField(name, { name = it }, "اسم المشرف")
                Spacer(Modifier.height(8.dp))
                AdminField(newCode, { newCode = it },
                    if (editingId == null) "رمز دخول المشرف (8 أحرف على الأقل)"
                    else "رمز جديد (اتركه فارغاً للإبقاء على رمزه الحالي)",
                    password = true)
                Spacer(Modifier.height(12.dp))
                Text("الصلاحيات:", color = Palette.TextSecondary, fontSize = 14.sp)
                Perms.ALL.forEach { perm ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable {
                                permissions = if (perm in permissions)
                                    permissions - perm else permissions + perm
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = perm in permissions,
                            onCheckedChange = { checked ->
                                permissions = if (checked) permissions + perm
                                              else permissions - perm
                            },
                            colors = CheckboxDefaults.colors(
                                checkedColor = Palette.Accent,
                                uncheckedColor = Palette.TextSecondary,
                                checkmarkColor = Palette.OnAccent,
                            ),
                        )
                        Text(Perms.LABELS[perm] ?: perm, color = Palette.TextPrimary,
                            fontSize = 15.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("نشط (يستطيع الدخول)", active) { active = true }
                    Chip("موقوف", !active) { active = false }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GreenButton(if (editingId == null) "إضافة المشرف" else "حفظ التعديل") {
                        when {
                            name.isBlank() ->
                                Toast.makeText(ctx, "اكتب اسم المشرف", Toast.LENGTH_SHORT).show()
                            editingId == null && newCode.length < 8 ->
                                Toast.makeText(ctx, "رمز المشرف 8 أحرف على الأقل",
                                    Toast.LENGTH_SHORT).show()
                            newCode.isNotEmpty() && newCode.length < 8 ->
                                Toast.makeText(ctx, "الرمز الجديد 8 أحرف على الأقل",
                                    Toast.LENGTH_SHORT).show()
                            permissions.isEmpty() ->
                                Toast.makeText(ctx, "اختر صلاحية واحدة على الأقل",
                                    Toast.LENGTH_SHORT).show()
                            else -> {
                                // الرمز يُلتقط هنا ويُمسح من الشاشة فوراً؛
                                // يذهب للخادم ليُجزّأ ولا يُحفظ في التطبيق.
                                val codeToSend = newCode
                                val idToSave = editingId
                                val nameToSave = name.trim()
                                val permsToSave = permissions
                                val activeToSave = active
                                newCode = ""
                                act {
                                    Cloud.upsertSupervisor(code, idToSave, nameToSave,
                                        codeToSend, permsToSave, activeToSave)
                                    resetForm()
                                    Toast.makeText(ctx, "تم حفظ المشرف", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                    if (editingId != null) GhostButton("إلغاء التعديل") { resetForm() }
                }
            }
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Error, fontSize = 15.sp)
                Spacer(Modifier.height(6.dp))
                GhostButton("إعادة المحاولة") { reload++ }
            }
            SectionTitle("المشرفون (${supervisors.size})")
            if (loading) Text("جارٍ التحميل…", color = Palette.TextSecondary)
            if (!loading && supervisors.isEmpty() && error == null)
                Text("لا مشرفين بعد — أضف أول مشرف من النموذج أعلاه.",
                    color = Palette.TextSecondary, fontSize = 14.sp)
        }
        items(supervisors, key = { it.id }) { sup ->
            AdminCard {
                Text(sup.name, color = Palette.TextPrimary,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    if (sup.permissions.isEmpty()) "بلا صلاحيات"
                    else sup.permissions.joinToString(" · ") { Perms.LABELS[it] ?: it },
                    color = Palette.TextSecondary, fontSize = 13.sp)
                Text(if (sup.active) "نشط" else "موقوف — لا يستطيع الدخول",
                    color = if (sup.active) Palette.Accent else Palette.Error, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                if (confirmDeleteId == sup.id) {
                    Text("حذف المشرف «${sup.name}» نهائياً؟ لن يستطيع الدخول برمزه بعدها.",
                        color = Palette.Error, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("تأكيد الحذف", Palette.Error) {
                            confirmDeleteId = null
                            act { Cloud.deleteSupervisor(code, sup.id) }
                        }
                        GhostButton("إلغاء") { confirmDeleteId = null }
                    }
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("تعديل") {
                            editingId = sup.id; name = sup.name; newCode = ""
                            permissions = sup.permissions; active = sup.active
                        }
                        GhostButton(if (sup.active) "إيقاف" else "تفعيل") {
                            act { Cloud.setSupervisorActive(code, sup.id, !sup.active) }
                        }
                        GhostButton("حذف", Palette.Error) { confirmDeleteId = sup.id }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}
