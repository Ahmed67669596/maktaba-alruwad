package com.maktaba.admin

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** تصنيفات المحتوى المستورد من تليجرام كما تظهر للطالب. */
val IMPORT_CATEGORIES = listOf(
    "حصص", "فيديوهات", "صوتيات", "المذكرات", "الكتب الدراسية",
    "الامتحانات السابقة", "حلول الامتحانات", "أوراق عمل وقوانين",
    "مراجعات ختامية", "امتحانات تجريبية",
)

@Composable
private fun PickerRow(label: String, options: List<String>, selected: String,
                      onPick: (String) -> Unit) {
    Text(label, color = Palette.TextSecondary, fontSize = 14.sp)
    Spacer(Modifier.height(6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> Chip(o, selected == o) { onPick(o) } }
    }
}

// ---------- إضافة محتوى من رابط تليجرام (قائمة انتظار) ----------

@Composable
fun CloudTelegramImport(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var imports by remember { mutableStateOf<List<CloudContentImport>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    var url by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf(STAGES.last()) }
    var grade by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("حصص") }
    var title by remember { mutableStateOf("") }

    val grades = remember { Catalog.files.map { it.grade }.distinct() }
    val subjects = remember {
        (Catalog.files.map { it.category } + listOf(
            "التربية الإسلامية", "اللغة العربية", "اللغة الإنجليزية",
            "الرياضيات المتخصصة", "الرياضيات الأساسية", "الفيزياء",
            "الكيمياء", "الأحياء", "علوم الحاسوب", "العلوم الهندسية",
            "التاريخ", "الجغرافيا", "الدراسات الإسلامية",
        )).distinct()
    }

    LaunchedEffect(reload) {
        loading = true; error = null
        try { imports = Cloud.listContentImports(code) }
        catch (e: CloudException) { error = e.message }
        loading = false
    }
    fun act(block: suspend () -> Unit) {
        scope.launch {
            try { block(); reload++ }
            catch (e: CloudException) {
                Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("أضف حصصاً وفيديوهات وصوتيات وملفات من قنواتك في تليجرام برابطها فقط: " +
                "انسخ رابط الرسالة (t.me/...) والصقه هنا وحدّد المرحلة والصف والمادة والتصنيف. " +
                "يدخل الطلب قائمة الانتظار، ثم يُنزَّل الملف من تليجرام ويُرفع ويظهر " +
                "تلقائياً في تطبيق الطالب — الاستيراد ليس فورياً ولا يظهر المحتوى إلا بعد اكتماله.",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            AdminCard {
                Text("إضافة من رابط تليجرام", color = Palette.TextPrimary,
                    fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                AdminField(url, { url = it }, "رابط رسالة تليجرام (https://t.me/...)")
                Spacer(Modifier.height(10.dp))
                PickerRow("المرحلة:", STAGES, stage) { stage = it }
                Spacer(Modifier.height(10.dp))
                PickerRow("الصف:", grades, grade) { grade = it }
                Spacer(Modifier.height(8.dp))
                AdminField(grade, { grade = it }, "الصف (مثال: الصف الثالث ثانوي)")
                Spacer(Modifier.height(10.dp))
                PickerRow("المادة:", subjects, subject) { subject = it }
                Spacer(Modifier.height(8.dp))
                AdminField(subject, { subject = it }, "المادة (مثال: الفيزياء)")
                Spacer(Modifier.height(10.dp))
                PickerRow("التصنيف:", IMPORT_CATEGORIES, category) { category = it }
                Spacer(Modifier.height(8.dp))
                AdminField(title, { title = it },
                    "عنوان الحصة / الملف (مثال: حصة الحركة الدائرية ١)")
                Spacer(Modifier.height(12.dp))
                GreenButton("إضافة لقائمة الانتظار") {
                    val link = url.trim()
                    when {
                        !Regex("^https?://(t\\.me|telegram\\.me)/", RegexOption.IGNORE_CASE)
                            .containsMatchIn(link) ->
                            Toast.makeText(ctx,
                                "الصق رابط رسالة تليجرام صحيحاً يبدأ بـ https://t.me/",
                                Toast.LENGTH_LONG).show()
                        grade.isBlank() ->
                            Toast.makeText(ctx, "اختر الصف", Toast.LENGTH_SHORT).show()
                        subject.isBlank() ->
                            Toast.makeText(ctx, "اختر المادة", Toast.LENGTH_SHORT).show()
                        title.isBlank() ->
                            Toast.makeText(ctx, "اكتب عنوان الحصة / الملف",
                                Toast.LENGTH_SHORT).show()
                        else -> act {
                            Cloud.addContentImport(code, link, stage, grade.trim(),
                                subject.trim(), category, title.trim())
                            url = ""; title = ""
                            Toast.makeText(ctx,
                                "أُضيف لقائمة الانتظار — سيظهر للطلاب بعد اكتمال الاستيراد",
                                Toast.LENGTH_LONG).show()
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
            SectionTitle("قائمة انتظار الاستيراد (${imports.size})")
            if (loading) Text("جارٍ التحميل…", color = Palette.TextSecondary)
            if (!loading && imports.isEmpty() && error == null)
                Text("لا طلبات بعد — أضف أول حصة أو ملف من النموذج أعلاه.",
                    color = Palette.TextSecondary, fontSize = 14.sp)
        }
        items(imports, key = { it.id }) { imp ->
            AdminCard {
                Text(imp.title.ifBlank { "بدون عنوان" }, color = Palette.TextPrimary,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("${imp.stage} · ${imp.grade} · ${imp.subject} · ${imp.category}",
                    color = Palette.TextSecondary, fontSize = 13.sp)
                Text(imp.url, color = Palette.Cyan, fontSize = 12.sp)
                Text(
                    when (imp.status) {
                        "done" -> "تم الاستيراد ✓ — ظاهر الآن في تطبيق الطالب"
                        "failed" -> "فشل الاستيراد — راجع الرابط أو اطلب إعادة المحاولة"
                        else -> "بانتظار الاستيراد — يُنزَّل من تليجرام ويظهر للطلاب بعدها"
                    },
                    color = when (imp.status) {
                        "done" -> Palette.Accent
                        "failed" -> Palette.Error
                        else -> Palette.TextSecondary
                    }, fontSize = 13.sp)
                if (imp.note.isNotBlank())
                    Text(imp.note, color = Palette.TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                GhostButton("حذف من القائمة", Palette.Error) {
                    act { Cloud.deleteContentImport(code, imp.id) }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// ---------- إدارة المواد: إضافة / إعادة تسمية / إخفاء ----------

@Composable
fun CloudSubjects(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var subjects by remember { mutableStateOf<List<CloudSubject>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    var editingId by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf(STAGES.last()) }
    var grade by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var renamedFrom by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(true) }
    var editingSort by remember { mutableStateOf(0) }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }

    val grades = remember { Catalog.files.map { it.grade }.distinct() }

    LaunchedEffect(reload) {
        loading = true; error = null
        try { subjects = Cloud.listSubjects(code) }
        catch (e: CloudException) { error = e.message }
        loading = false
    }
    fun act(block: suspend () -> Unit) {
        scope.launch {
            try { block(); reload++ }
            catch (e: CloudException) {
                Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show()
            }
        }
    }
    fun resetForm() {
        editingId = ""; grade = ""; name = ""; renamedFrom = ""
        visible = true; editingSort = 0
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("تحكّم في مواد كل صف كما يراها الطالب: أضف مادة جديدة، أو أعد تسمية " +
                "مادة موجودة (اكتب اسمها الحالي في «الاسم القديم» واسمها الجديد)، " +
                "أو أخفِ مادة بملفاتها عن الطلاب دون حذفها.",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            AdminCard {
                Text(if (editingId.isEmpty()) "مادة جديدة / إعادة تسمية / إخفاء"
                     else "تعديل المادة",
                    color = Palette.TextPrimary, fontSize = 17.sp,
                    fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                PickerRow("المرحلة:", STAGES, stage) { stage = it }
                Spacer(Modifier.height(10.dp))
                PickerRow("الصف:", grades, grade) { grade = it }
                Spacer(Modifier.height(8.dp))
                AdminField(grade, { grade = it }, "الصف (مثال: الصف الثالث ثانوي)")
                Spacer(Modifier.height(8.dp))
                AdminField(name, { name = it }, "اسم المادة (الجديد عند إعادة التسمية)")
                Spacer(Modifier.height(8.dp))
                AdminField(renamedFrom, { renamedFrom = it },
                    "الاسم القديم في التطبيق (لإعادة التسمية/الإخفاء فقط)")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("ظاهرة للطلاب", visible) { visible = true }
                    Chip("مخفية", !visible) { visible = false }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GreenButton(if (editingId.isEmpty()) "حفظ المادة" else "حفظ التعديل") {
                        when {
                            grade.isBlank() ->
                                Toast.makeText(ctx, "اختر الصف", Toast.LENGTH_SHORT).show()
                            name.isBlank() ->
                                Toast.makeText(ctx, "اكتب اسم المادة",
                                    Toast.LENGTH_SHORT).show()
                            else -> act {
                                Cloud.upsertSubject(code, CloudSubject(
                                    id = editingId, stage = stage,
                                    grade = grade.trim(), name = name.trim(),
                                    renamedFrom = renamedFrom.trim(),
                                    visible = visible,
                                    sort = if (editingId.isEmpty()) subjects.size
                                           else editingSort))
                                resetForm()
                                Toast.makeText(ctx, "تم حفظ المادة",
                                    Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    if (editingId.isNotEmpty()) GhostButton("إلغاء التعديل") { resetForm() }
                }
            }
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Error, fontSize = 15.sp)
                Spacer(Modifier.height(6.dp))
                GhostButton("إعادة المحاولة") { reload++ }
            }
            SectionTitle("المواد السحابية (${subjects.size})")
            if (loading) Text("جارٍ التحميل…", color = Palette.TextSecondary)
            if (!loading && subjects.isEmpty() && error == null)
                Text("لا مواد سحابية بعد — مواد التطبيق المدمجة تعمل كما هي، " +
                    "وأضف هنا فقط ما تريد إضافته أو إعادة تسميته أو إخفاءه.",
                    color = Palette.TextSecondary, fontSize = 14.sp)
        }
        items(subjects, key = { it.id }) { s ->
            AdminCard {
                Text(s.name, color = Palette.TextPrimary,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("${s.stage} · ${s.grade}" +
                    if (s.renamedFrom.isNotBlank() && s.renamedFrom != s.name)
                        " · كانت: ${s.renamedFrom}" else "",
                    color = Palette.TextSecondary, fontSize = 13.sp)
                Text(if (s.visible) "ظاهرة للطلاب" else "مخفية عن الطلاب",
                    color = if (s.visible) Palette.Accent else Palette.Error,
                    fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                if (confirmDeleteId == s.id) {
                    Text("حذف المادة السحابية «${s.name}»؟ تعود المادة المدمجة كما كانت.",
                        color = Palette.Error, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("تأكيد الحذف", Palette.Error) {
                            confirmDeleteId = null
                            act { Cloud.deleteSubject(code, s.id) }
                        }
                        GhostButton("إلغاء") { confirmDeleteId = null }
                    }
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("تعديل") {
                            editingId = s.id; stage = s.stage; grade = s.grade
                            name = s.name; renamedFrom = s.renamedFrom
                            visible = s.visible; editingSort = s.sort
                        }
                        GhostButton(if (s.visible) "إخفاء" else "إظهار") {
                            act { Cloud.upsertSubject(code, s.copy(visible = !s.visible)) }
                        }
                        GhostButton("حذف", Palette.Error) { confirmDeleteId = s.id }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// ---------- الحصص والوسائط السحابية: إظهار / إخفاء / حذف ----------

@Composable
fun CloudLessons(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var books by remember { mutableStateOf<List<CloudBook>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var filter by remember { mutableStateOf("الكل") }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }

    val mediaCategories = listOf("حصص", "فيديوهات", "صوتيات")
    val lessons = books.filter {
        it.category in mediaCategories || it.materialType in mediaCategories ||
            it.mimeType.startsWith("video/") || it.mimeType.startsWith("audio/")
    }.filter { filter == "الكل" || it.category == filter || it.materialType == filter }

    LaunchedEffect(reload) {
        loading = true; error = null
        try { books = Cloud.listBooks(code) }
        catch (e: CloudException) { error = e.message }
        loading = false
    }
    fun act(block: suspend () -> Unit) {
        scope.launch {
            try { block(); reload++ }
            catch (e: CloudException) {
                Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show()
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("الحصص والفيديوهات والصوتيات المضافة سحابياً (من روابط تليجرام بعد " +
                "اكتمال استيرادها، أو من «إضافة كتاب / مذكرة»). أخفِ أي حصة عن " +
                "الطلاب أو احذفها نهائياً. لإضافة حصة جديدة برابط تليجرام استخدم " +
                "قسم «إضافة من تليجرام».",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            PickerRow("التصنيف:", listOf("الكل") + mediaCategories, filter) { filter = it }
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Error, fontSize = 15.sp)
                Spacer(Modifier.height(6.dp))
                GhostButton("إعادة المحاولة") { reload++ }
            }
            SectionTitle("الحصص والوسائط (${lessons.size})")
            if (loading) Text("جارٍ التحميل…", color = Palette.TextSecondary)
            if (!loading && lessons.isEmpty() && error == null)
                Text("لا حصص سحابية بعد — أضف أول حصة من «إضافة من تليجرام».",
                    color = Palette.TextSecondary, fontSize = 14.sp)
        }
        items(lessons, key = { it.id }) { b ->
            AdminCard {
                Text(b.title, color = Palette.TextPrimary,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(listOf(b.stage, b.grade, b.subject, b.category)
                    .filter { it.isNotBlank() }.joinToString(" · "),
                    color = Palette.TextSecondary, fontSize = 13.sp)
                Text(if (b.published) "ظاهرة للطلاب" else "مخفية عن الطلاب",
                    color = if (b.published) Palette.Accent else Palette.Error,
                    fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                if (confirmDeleteId == b.id) {
                    Text("حذف «${b.title}» نهائياً من السحابة؟",
                        color = Palette.Error, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("تأكيد الحذف", Palette.Error) {
                            confirmDeleteId = null
                            act { Cloud.deleteBook(code, b.id) }
                        }
                        GhostButton("إلغاء") { confirmDeleteId = null }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton(if (b.published) "إخفاء" else "إظهار") {
                            act { Cloud.upsertBook(code, b.copy(published = !b.published)) }
                        }
                        GhostButton("حذف", Palette.Error) { confirmDeleteId = b.id }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}
