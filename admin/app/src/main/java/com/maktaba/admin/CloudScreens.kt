package com.maktaba.admin

import android.widget.Toast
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

val STAGES = listOf("المرحلة الابتدائية", "المرحلة المتوسطة", "المرحلة الثانوية")
val CATEGORIES = listOf("الكتب الدراسية", "المذكرات", "الامتحانات السابقة", "المُريـحات")

@Composable
fun CloudScreen(
    sessionCode: String, session: SessionInfo?,
    setSession: (String, SessionInfo?) -> Unit,
    section: String, setSection: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        SectionTitle("الربط السحابي")
        if (!SupaConfig.enabled) {
            AdminCard {
                Text("الربط السحابي غير مفعّل بعد", color = Palette.Accent,
                    fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("شاشات السحابة (إضافة كتب ومذكرات وأقسام جديدة ومراجعة أسئلة الطلاب) جاهزة، " +
                    "وستعمل فور تعبئة إعدادات Supabase في التطبيق وتطبيق قاعدة البيانات. " +
                    "بقية التطبيق يعمل محلياً كالمعتاد.",
                    color = Palette.TextSecondary, fontSize = 15.sp)
            }
            return@Column
        }

        if (sessionCode.isEmpty() || session == null) {
            CloudCodeEntry(setSession)
            return@Column
        }

        // هوية الجلسة + خروج (الرمز يبقى في الذاكرة فقط).
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                if (session.isOwner) "مسجّل كمالك — صلاحية كاملة"
                else "مسجّل كمشرف: ${session.name}",
                color = Palette.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            GhostButton("تسجيل الخروج") { setSession("", null) }
        }
        if (session.legacy) {
            Spacer(Modifier.height(6.dp))
            Text("الاختبارات والمشرفون يحتاجان تطبيق ترحيل 14 ديسمبر في Supabase أولاً.",
                color = Palette.TextSecondary, fontSize = 13.sp)
        }
        Spacer(Modifier.height(10.dp))

        // الأقسام الظاهرة حسب الصلاحيات فقط.
        val sections = buildList {
            if (session.has(Perms.CONTENT) || session.has(Perms.QUIZZES))
                add("search" to "بحث وفلترة")
            if (session.has(Perms.CONTENT)) {
                add("telegram" to "إضافة من تليجرام")
                add("lessons" to "الحصص")
                add("books" to "إضافة كتاب / مذكرة")
                add("sections" to "الأقسام")
                add("subjects" to "المواد")
            }
            if (session.has(Perms.QUIZZES)) {
                add("questions" to "أسئلة سحابية")
                if (!session.legacy) add("quizzes" to "الاختبارات")
                add("daily" to "سؤال اليوم")
                add("dailycal" to "تقويم سؤال اليوم")
            }
            if (session.has(Perms.SUPERVISORS) && !session.legacy) {
                add("supervisors" to "المشرفون")
                add("activity" to "سجل النشاط")
            }
            if (session.isOwner || session.has(Perms.SUPERVISORS))
                add("backup" to "نسخة احتياطية")
        }
        if (sections.isEmpty()) {
            AdminCard {
                Text("لا أقسام متاحة لصلاحياتك هنا — راجع المالك.",
                    color = Palette.TextSecondary, fontSize = 15.sp)
            }
            return@Column
        }
        val current = if (sections.any { it.first == section }) section
                      else sections.first().first
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            sections.forEach { (id, label) ->
                Chip(label, current == id) { setSection(id) }
            }
        }
        Spacer(Modifier.height(10.dp))
        when (current) {
            "search" -> GlobalSearchScreen(sessionCode, session, setSection)
            "telegram" -> CloudTelegramImport(sessionCode)
            "lessons" -> CloudLessons(sessionCode)
            "books" -> CloudBooks(sessionCode)
            "sections" -> CloudSections(sessionCode)
            "subjects" -> CloudSubjects(sessionCode)
            "quizzes" -> CloudQuizzes(sessionCode)
            "supervisors" -> CloudSupervisors(sessionCode)
            "daily" -> CloudDailyPin(sessionCode)
            "dailycal" -> DailyCalendar(sessionCode)
            "activity" -> ActivityLogScreen(sessionCode)
            "backup" -> BackupExport(sessionCode, session)
            else -> CloudQuestions(sessionCode)
        }
    }
}

// ---------- إدخال رمز الأدمن السحابي (مشترك: السحابة + الإشعارات) ----------

@Composable
fun CloudCodeEntry(setSession: (String, SessionInfo?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var codeInput by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AdminCard {
        Text("رمز الدخول السحابي", color = Palette.TextPrimary,
            fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("أدخل رمز المالك أو رمز المشرف للمتابعة — يُطلب مرة واحدة في كل جلسة ويبقى في الذاكرة فقط، " +
            "وستظهر لك الأقسام المسموحة لصلاحياتك فقط. " +
            "إن لم يُعيَّن رمز المالك بعد، اختر رمزاً (8 أحرف على الأقل) واضغط «تعيين كرمز مالك جديد».",
            color = Palette.TextSecondary, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        AdminField(codeInput, { codeInput = it }, "رمز المالك أو المشرف", password = true)
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = Palette.Error, fontSize = 14.sp)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GreenButton("دخول", enabled = !busy) {
                if (codeInput.isEmpty()) {
                    error = "أدخل الرمز أولاً"; return@GreenButton
                }
                busy = true; error = null
                scope.launch {
                    try {
                        val info = Cloud.whoami(codeInput)
                        setSession(codeInput, info); codeInput = ""
                        Toast.makeText(ctx,
                            if (info.isOwner) "مرحباً — دخلت كمالك"
                            else "مرحباً ${info.name} — دخلت كمشرف",
                            Toast.LENGTH_SHORT).show()
                    } catch (e: CloudException) {
                        // قبل تطبيق ترحيل الاختبارات والمشرفين: المالك
                        // يدخل بالتحقق القديم (قائمة الأسئلة) كالمعتاد،
                        // وتُخفى الشاشتان الجديدتان حتى يُطبَّق الترحيل.
                        if (e.message?.contains("فعّل الاختبارات والمشرفين") == true) {
                            try {
                                Cloud.listQuestions(codeInput)
                                setSession(codeInput, SessionInfo.owner(legacy = true))
                                codeInput = ""
                                Toast.makeText(ctx,
                                    "دخلت كمالك — طبّق ترحيل الاختبارات والمشرفين لتفعيلهما",
                                    Toast.LENGTH_LONG).show()
                            } catch (e2: CloudException) { error = e2.message }
                        } else error = e.message
                    }
                    busy = false
                }
            }
            GhostButton("تعيين كرمز مالك جديد (أول مرة)") {
                if (codeInput.length < 8) {
                    error = "الرمز يجب أن يكون 8 أحرف على الأقل"; return@GhostButton
                }
                busy = true; error = null
                scope.launch {
                    try {
                        Cloud.setAdminCode(null, codeInput)
                        setSession(codeInput, SessionInfo.owner()); codeInput = ""
                        Toast.makeText(ctx, "تم تعيين رمز المالك", Toast.LENGTH_SHORT).show()
                    } catch (e: CloudException) { error = e.message }
                    busy = false
                }
            }
        }
    }
}

// ---------- تبويب الإشعارات الرئيسي ----------

@Composable
fun NotificationsScreen(
    sessionCode: String, session: SessionInfo?,
    setSession: (String, SessionInfo?) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        SectionTitle("الإشعارات")
        Text("الإشعار بيصل الطلاب فوراً حتى والتطبيق مقفول، وكمان كبطاقة في الرئيسية.",
            color = Palette.TextSecondary, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        when {
            !SupaConfig.enabled -> AdminCard {
                Text("الربط السحابي غير مفعّل بعد", color = Palette.Accent,
                    fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("إرسال الإشعارات للطلاب يعمل فور تفعيل إعدادات Supabase في التطبيق.",
                    color = Palette.TextSecondary, fontSize = 15.sp)
            }
            sessionCode.isEmpty() || session == null -> CloudCodeEntry(setSession)
            !session.has(Perms.ANNOUNCEMENTS) -> AdminCard {
                Text("ليس لديك صلاحية الإعلانات والإشعارات — راجع المالك.",
                    color = Palette.TextSecondary, fontSize = 15.sp)
            }
            else -> {
                var mode by remember { mutableStateOf("now") }
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("إرسال فوري", mode == "now") { mode = "now" }
                    Chip("إشعارات مجدولة", mode == "scheduled") { mode = "scheduled" }
                }
                Spacer(Modifier.height(12.dp))
                if (mode == "scheduled") ScheduledPushes(sessionCode)
                else CloudAnnouncements(sessionCode)
            }
        }
    }
}

// ---------- كتب سحابية ----------

@Composable
fun CloudBooks(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var books by remember { mutableStateOf<List<CloudBook>>(emptyList()) }
    var sections by remember { mutableStateOf<List<CloudSection>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    var editingId by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf(STAGES[2]) }
    var grade by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(CATEGORIES[0]) }
    var customCategory by remember { mutableStateOf("") }
    var driveLink by remember { mutableStateOf("") }
    var sizeMb by remember { mutableStateOf("") }
    var sectionId by remember { mutableStateOf<String?>(null) }
    var published by remember { mutableStateOf(true) }

    LaunchedEffect(reload) {
        loading = true; error = null
        try {
            sections = Cloud.listSections()
            books = Cloud.listBooks(code)
        } catch (e: CloudException) { error = e.message }
        loading = false
    }

    fun resetForm() {
        editingId = ""; title = ""; grade = ""; driveLink = ""; sizeMb = ""
        customCategory = ""; sectionId = null; published = true
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            AdminCard {
                Text(if (editingId.isEmpty()) "إضافة كتاب / مذكرة" else "تعديل كتاب",
                    color = Palette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                AdminField(title, { title = it }, "عنوان الكتاب / المذكرة")
                Spacer(Modifier.height(8.dp))
                Text("المرحلة:", color = Palette.TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    STAGES.forEach { s -> Chip(s, stage == s) { stage = s } }
                }
                Spacer(Modifier.height(8.dp))
                AdminField(grade, { grade = it }, "الصف (مثال: الصف الثالث ثانوي)")
                Spacer(Modifier.height(8.dp))
                Text("التصنيف:", color = Palette.TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CATEGORIES.forEach { c -> Chip(c, category == c) { category = c } }
                    Chip("تصنيف آخر", category == "custom") { category = "custom" }
                }
                if (category == "custom") {
                    Spacer(Modifier.height(8.dp))
                    AdminField(customCategory, { customCategory = it }, "اسم التصنيف الجديد")
                }
                if (sections.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("القسم (اختياري):", color = Palette.TextSecondary, fontSize = 14.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("بدون قسم", sectionId == null) { sectionId = null }
                        sections.forEach { s -> Chip(s.name, sectionId == s.id) { sectionId = s.id } }
                    }
                }
                Spacer(Modifier.height(8.dp))
                AdminField(driveLink, { driveLink = it }, "رابط Google Drive أو معرّف الملف")
                Text("الملف يبقى على Drive — شاركه «أي شخص لديه الرابط» حتى يستطيع الطلاب تنزيله.",
                    color = Palette.TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                AdminField(sizeMb, { sizeMb = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    "الحجم بالميغابايت (اختياري)")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("منشور للطلاب", published) { published = true }
                    Chip("مسودة مخفية", !published) { published = false }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GreenButton(if (editingId.isEmpty()) "إضافة إلى السحابة" else "حفظ التعديل") {
                        val driveId = extractDriveId(driveLink)
                        val cat = if (category == "custom") customCategory.trim() else category
                        when {
                            title.isBlank() -> Toast.makeText(ctx, "اكتب عنوان الكتاب", Toast.LENGTH_SHORT).show()
                            driveId.isBlank() -> Toast.makeText(ctx, "الصق رابط Drive أو معرّف الملف", Toast.LENGTH_SHORT).show()
                            cat.isBlank() -> Toast.makeText(ctx, "اكتب اسم التصنيف", Toast.LENGTH_SHORT).show()
                            else -> scope.launch {
                                try {
                                    Cloud.upsertBook(code, CloudBook(
                                        id = editingId, title = title.trim(), stage = stage,
                                        grade = grade.trim(), category = cat, driveFileId = driveId,
                                        sizeBytes = ((sizeMb.toDoubleOrNull() ?: 0.0) * 1_000_000).toLong(),
                                        sectionId = sectionId, published = published))
                                    Toast.makeText(ctx, "تم الحفظ في السحابة", Toast.LENGTH_SHORT).show()
                                    resetForm(); reload++
                                } catch (e: CloudException) {
                                    Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                    if (editingId.isNotEmpty()) GhostButton("إلغاء التعديل") { resetForm() }
                }
            }
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Error, fontSize = 15.sp)
                GhostButton("إعادة المحاولة") { reload++ }
            }
            SectionTitle("الكتب السحابية (${books.size})")
            if (loading) Text("جارٍ التحميل…", color = Palette.TextSecondary)
            if (!loading && books.isEmpty() && error == null)
                Text("لا توجد كتب سحابية بعد — أضف أول كتاب من النموذج أعلاه.",
                    color = Palette.TextSecondary, fontSize = 14.sp)
        }
        items(books, key = { it.id }) { b ->
            AdminCard {
                Text(b.title, color = Palette.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("${b.stage} · ${b.grade} · ${b.category}" +
                    if (b.sizeBytes > 0) " · ${Catalog.formatSize(b.sizeBytes)}" else "",
                    color = Palette.TextSecondary, fontSize = 13.sp)
                Text(if (b.published) "منشور للطلاب" else "مسودة مخفية",
                    color = if (b.published) Palette.Accent else Palette.Error, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("تعديل") {
                        editingId = b.id; title = b.title; stage = b.stage.ifBlank { STAGES[2] }
                        grade = b.grade
                        if (b.category in CATEGORIES) { category = b.category; customCategory = "" }
                        else { category = "custom"; customCategory = b.category }
                        driveLink = b.driveFileId
                        sizeMb = if (b.sizeBytes > 0) "%.1f".format(b.sizeBytes / 1_000_000.0) else ""
                        sectionId = b.sectionId; published = b.published
                    }
                    GhostButton(if (b.published) "إخفاء" else "نشر") {
                        scope.launch {
                            try { Cloud.upsertBook(code, b.copy(published = !b.published)); reload++ }
                            catch (e: CloudException) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
                        }
                    }
                    GhostButton("حذف", Palette.Error) {
                        scope.launch {
                            try { Cloud.deleteBook(code, b.id); reload++ }
                            catch (e: CloudException) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// ---------- أقسام سحابية ----------

@Composable
fun CloudSections(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sections by remember { mutableStateOf<List<CloudSection>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf(STAGES[2]) }

    LaunchedEffect(reload) {
        loading = true; error = null
        try { sections = Cloud.listSections() }
        catch (e: CloudException) { error = e.message }
        loading = false
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            AdminCard {
                Text(if (editingId == null) "إضافة قسم جديد" else "تعديل قسم",
                    color = Palette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                AdminField(name, { name = it }, "اسم القسم")
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    STAGES.forEach { s -> Chip(s, stage == s) { stage = s } }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GreenButton(if (editingId == null) "إضافة القسم" else "حفظ التعديل") {
                        if (name.isBlank()) {
                            Toast.makeText(ctx, "اكتب اسم القسم", Toast.LENGTH_SHORT).show()
                        } else scope.launch {
                            try {
                                Cloud.upsertSection(code, editingId, name.trim(), stage, sections.size)
                                name = ""; editingId = null; reload++
                                Toast.makeText(ctx, "تم الحفظ", Toast.LENGTH_SHORT).show()
                            } catch (e: CloudException) {
                                Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    if (editingId != null) GhostButton("إلغاء") { editingId = null; name = "" }
                }
            }
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Error, fontSize = 15.sp)
                GhostButton("إعادة المحاولة") { reload++ }
            }
            SectionTitle("الأقسام (${sections.size})")
            if (loading) Text("جارٍ التحميل…", color = Palette.TextSecondary)
            if (!loading && sections.isEmpty() && error == null)
                Text("لا توجد أقسام سحابية بعد.", color = Palette.TextSecondary, fontSize = 14.sp)
        }
        items(sections, key = { it.id }) { s ->
            AdminCard {
                Text(s.name, color = Palette.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(s.stage, color = Palette.TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("تعديل") { editingId = s.id; name = s.name; stage = s.stage.ifBlank { STAGES[2] } }
                    GhostButton("حذف", Palette.Error) {
                        scope.launch {
                            try { Cloud.deleteSection(code, s.id); reload++ }
                            catch (e: CloudException) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// ---------- أسئلة سحابية ----------

@Composable
fun CloudQuestions(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var questions by remember { mutableStateOf<List<CloudQuestion>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    var showForm by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var grade by remember { mutableStateOf("") }
    var explanation by remember { mutableStateOf("") }
    var options by remember { mutableStateOf(listOf("", "", "", "")) }
    var correct by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        loading = true; error = null
        try { questions = Cloud.listQuestions(code) }
        catch (e: CloudException) { error = e.message }
        loading = false
    }

    fun act(block: suspend () -> Unit) {
        scope.launch {
            try { block(); reload++ }
            catch (e: CloudException) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
        }
    }

    val pending = questions.filter { it.status == "pending" }
    val approved = questions.filter { it.status == "approved" }
    val rejected = questions.filter { it.status == "rejected" }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("أسئلة الطلاب تصل معلّقة ولا تظهر لهم إلا بعد اعتمادك.",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            GreenButton(if (showForm) "إغلاق النموذج" else "إضافة سؤال معتمد مباشرة") { showForm = !showForm }
            if (showForm) {
                Spacer(Modifier.height(12.dp))
                AdminCard {
                    AdminField(text, { text = it }, "نص السؤال", singleLine = false)
                    Spacer(Modifier.height(8.dp))
                    AdminField(subject, { subject = it }, "المادة")
                    Spacer(Modifier.height(8.dp))
                    AdminField(grade, { grade = it }, "الصف (اختياري)")
                    options.forEachIndexed { i, opt ->
                        Spacer(Modifier.height(8.dp))
                        AdminField(opt, { v -> options = options.mapIndexed { j, o -> if (j == i) v else o } },
                            "الخيار ${i + 1}")
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("الإجابة الصحيحة:", color = Palette.TextSecondary, fontSize = 14.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (0..3).forEach { i -> Chip("${i + 1}", correct == i) { correct = i } }
                    }
                    Spacer(Modifier.height(8.dp))
                    AdminField(explanation, { explanation = it }, "الشرح", singleLine = false)
                    Spacer(Modifier.height(14.dp))
                    QuestionPreview(text, options, subject, grade)
                    Spacer(Modifier.height(12.dp))
                    GreenButton("نشر السؤال معتمداً") {
                        val opts = options.map { it.trim() }.filter { it.isNotEmpty() }
                        when {
                            text.isBlank() -> Toast.makeText(ctx, "اكتب نص السؤال", Toast.LENGTH_SHORT).show()
                            opts.size < 2 -> Toast.makeText(ctx, "أدخل خيارين على الأقل", Toast.LENGTH_SHORT).show()
                            correct >= opts.size -> Toast.makeText(ctx, "الإجابة الصحيحة خارج الخيارات", Toast.LENGTH_SHORT).show()
                            else -> act {
                                Cloud.upsertQuestion(code, CloudQuestion(
                                    id = "", question = text.trim(), options = opts,
                                    correctIndex = correct, explanation = explanation.trim(),
                                    subject = subject.trim(), grade = grade.trim(), status = "approved"))
                                text = ""; subject = ""; grade = ""; explanation = ""
                                options = listOf("", "", "", ""); correct = 0; showForm = false
                            }
                        }
                    }
                }
            }
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Error, fontSize = 15.sp)
                GhostButton("إعادة المحاولة") { reload++ }
            }
            if (loading) { Spacer(Modifier.height(10.dp)); Text("جارٍ التحميل…", color = Palette.TextSecondary) }
        }

        if (pending.isNotEmpty()) {
            item { SectionTitle("بانتظار المراجعة (${pending.size})") }
            items(pending, key = { it.id }) { q ->
                CloudQuestionCard(q) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GreenButton("اعتماد") { act { Cloud.setQuestionStatus(code, q.id, "approved") } }
                        GhostButton("رفض", Palette.Error) { act { Cloud.setQuestionStatus(code, q.id, "rejected") } }
                        GhostButton("حذف", Palette.Error) { act { Cloud.deleteQuestion(code, q.id) } }
                    }
                }
            }
        }
        if (approved.isNotEmpty()) {
            item { SectionTitle("المعتمدة سحابياً (${approved.size})") }
            items(approved, key = { it.id }) { q ->
                CloudQuestionCard(q) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("إرجاع للمراجعة") { act { Cloud.setQuestionStatus(code, q.id, "pending") } }
                        GhostButton("حذف", Palette.Error) { act { Cloud.deleteQuestion(code, q.id) } }
                    }
                }
            }
        }
        if (rejected.isNotEmpty()) {
            item { SectionTitle("المرفوضة (${rejected.size})") }
            items(rejected, key = { it.id }) { q ->
                CloudQuestionCard(q) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("اعتماد") { act { Cloud.setQuestionStatus(code, q.id, "approved") } }
                        GhostButton("حذف نهائي", Palette.Error) { act { Cloud.deleteQuestion(code, q.id) } }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
fun CloudQuestionCard(q: CloudQuestion, actions: @Composable () -> Unit) {
    // بطاقة المراجعة تعرض المحتوى كاملاً قبل الاعتماد/الرفض:
    // السؤال، كل الخيارات، الإجابة الصحيحة، الشرح، المادة/الصف،
    // المرسل وتاريخ الإرسال إن توفرا.
    AdminCard {
        Text(q.question, color = Palette.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        val meta = listOf(q.subject, q.grade).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotEmpty()) Text("المادة/الصف: $meta", color = Palette.TextSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(6.dp))
        if (q.options.isEmpty())
            Text("لا خيارات مرفقة مع هذا السؤال.", color = Palette.Error, fontSize = 14.sp)
        q.options.forEachIndexed { i, opt ->
            Text("${i + 1}. $opt" + if (i == q.correctIndex) "  ✓ (الإجابة الصحيحة)" else "",
                color = if (i == q.correctIndex) Palette.Accent else Palette.TextSecondary,
                fontSize = 14.sp,
                fontWeight = if (i == q.correctIndex) FontWeight.Bold else FontWeight.Normal)
        }
        if (q.correctIndex < 0 || q.correctIndex >= q.options.size)
            Text("تنبيه: لم تُحدَّد إجابة صحيحة صالحة لهذا السؤال.",
                color = Palette.Error, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        if (q.explanation.isNotBlank())
            Text("الشرح: ${q.explanation}", color = Palette.TextSecondary, fontSize = 14.sp)
        val origin = listOf(
            if (q.submittedBy.isNotBlank()) "المرسل: ${q.submittedBy}" else "",
            if (q.createdAt.isNotBlank()) "أُرسل: ${prettyDateTime(q.createdAt)}" else "",
        ).filter { it.isNotBlank() }.joinToString(" · ")
        if (origin.isNotEmpty())
            Text(origin, color = Palette.TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        actions()
    }
}

// ---------- إرسال الإشعارات للطلاب (إعلانات سحابية) ----------

@Composable
fun CloudAnnouncements(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<CloudAnnouncement>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var editingId by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var active by remember { mutableStateOf(true) }
    var targetStage by remember { mutableStateOf("") }
    var targetGrade by remember { mutableStateOf("") }

    LaunchedEffect(reload) {
        loading = true; error = null
        try { items = Cloud.listAnnouncements(code) }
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
        editingId = ""; title = ""; body = ""; active = true
        targetStage = ""; targetGrade = ""
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            AdminCard {
                Text(if (editingId.isEmpty()) "إشعار جديد" else "تعديل إشعار",
                    color = Palette.TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(10.dp))
                AdminField(title, { title = it }, "عنوان الإشعار")
                Spacer(Modifier.height(8.dp))
                AdminField(body, { body = it }, "نص الإشعار", singleLine = false)
                Spacer(Modifier.height(10.dp))
                TargetPicker(targetStage, targetGrade) { s, g ->
                    targetStage = s; targetGrade = g
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("فعّال (يظهر للطلاب)", active) { active = true }
                    Chip("موقوف", !active) { active = false }
                }
                Spacer(Modifier.height(14.dp))
                AnnouncementPreview(title, body, targetStage, targetGrade)
                Spacer(Modifier.height(14.dp))
                // زر الإرسال الكبير المتدرج — الإجراء الرئيسي في الشاشة.
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
                        .background(brandBrush())
                        .clickable {
                            if (title.isBlank()) {
                                Toast.makeText(ctx, "اكتب عنوان الإشعار", Toast.LENGTH_SHORT).show()
                            } else act {
                                val wasEdit = editingId.isNotEmpty()
                                val sendTitle = title.trim()
                                val sendBody = body.trim()
                                val sendActive = active
                                val sendStage = targetStage
                                val sendGrade = targetGrade
                                Cloud.upsertAnnouncement(code, CloudAnnouncement(
                                    editingId, sendTitle, sendBody, sendActive, "",
                                    sendStage, sendGrade))
                                resetForm()
                                // إشعار فوري FCM لإشعار جديد فعّال،
                                // بموضوع الهدف: announcements للكل،
                                // stage_* للمرحلة، grade_* للصف
                                // (الدالة تقبل الموضوع بقائمة بيضاء
                                // والطالب مشترك في موضوع صفه).
                                val msg = if (wasEdit) {
                                    "تم حفظ تعديل الإشعار"
                                } else if (!sendActive) {
                                    "تم حفظ الإشعار موقوفاً — لن يظهر للطلاب"
                                } else when (Cloud.sendPush(
                                    code, sendTitle, sendBody,
                                    Targeting.topic(sendStage, sendGrade))) {
                                    Cloud.PushResult.SENT ->
                                        "تم إرسال الإشعار إلى " +
                                            Targeting.label(sendStage, sendGrade)
                                    Cloud.PushResult.NOT_ACTIVATED ->
                                        "تم إرسال الإشعار للطلاب — الإشعار الفوري لسه ما مفعّل، بيصل عند فتح التطبيق"
                                    Cloud.PushResult.FAILED ->
                                        "تم حفظ الإشعار — تعذّر الإشعار الفوري، بيصل الطلاب عند فتح التطبيق"
                                }
                                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                            }
                        }
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlyphIcon(Glyph.BELL, Color(0xFF06240F), 22.dp)
                        Text(if (editingId.isEmpty()) "إرسال الإشعار للطلاب" else "حفظ التعديل",
                            color = Color(0xFF06240F), fontSize = 17.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
                if (editingId.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    GhostButton("إلغاء التعديل") { resetForm() }
                }
            }
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Error, fontSize = 15.sp)
                GhostButton("إعادة المحاولة") { reload++ }
            }
            SectionTitle("الإشعارات المرسلة (${items.size})")
            if (loading) Text("جارٍ التحميل…", color = Palette.TextSecondary)
            if (!loading && items.isEmpty() && error == null)
                Text("ما أرسلت أي إشعار بعد — اكتب أول إشعار أعلاه واضغط «إرسال الإشعار للطلاب».",
                    color = Palette.TextSecondary, fontSize = 14.sp)
        }
        items(items, key = { it.id }) { a ->
            AdminCard {
                Text(a.title, color = Palette.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (a.body.isNotBlank())
                    Text(a.body, color = Palette.TextSecondary, fontSize = 14.sp)
                Text(if (a.active) "فعّال — يظهر للطلاب" else "موقوف — لا يظهر للطلاب",
                    color = if (a.active) Palette.Accent else Palette.Error, fontSize = 13.sp)
                Text("إلى: ${Targeting.label(a.targetStage, a.targetGrade)}",
                    color = Palette.Cyan, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton(if (a.active) "إيقاف" else "تفعيل") {
                        act { Cloud.upsertAnnouncement(code, a.copy(active = !a.active)) }
                    }
                    GhostButton("تعديل") {
                        editingId = a.id; title = a.title; body = a.body; active = a.active
                        targetStage = a.targetStage; targetGrade = a.targetGrade
                    }
                    GhostButton("حذف", Palette.Error) {
                        act { Cloud.deleteAnnouncement(code, a.id) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// ---------- تثبيت سؤال اليوم ----------

@Composable
fun CloudDailyPin(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var approved by remember { mutableStateOf<List<CloudQuestion>>(emptyList()) }
    var pin by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(reload) {
        loading = true; error = null
        try {
            approved = Cloud.listQuestions(code).filter { it.status == "approved" }
            pin = Cloud.dailyPin()
        } catch (e: CloudException) { error = e.message }
        loading = false
    }

    fun act(block: suspend () -> Unit) {
        scope.launch {
            try { block(); reload++ }
            catch (e: CloudException) { Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show() }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("ثبّت سؤالاً معتمداً ليكون «سؤال اليوم» عند كل الطلاب، أو اتركه للتناوب اليومي التلقائي.",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            AdminCard {
                val pinnedQ = approved.firstOrNull { it.id == pin }
                Text(
                    when {
                        loading -> "جارٍ التحميل…"
                        pinnedQ != null -> "المثبّت حالياً: ${pinnedQ.question}"
                        pin != null -> "يوجد تثبيت لسؤال لم يعد معتمداً — سيُستخدم التناوب اليومي حتى تثبّت غيره."
                        else -> "لا تثبيت حالياً — سؤال اليوم بالتناوب التلقائي حسب التاريخ."
                    },
                    color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (pin != null) {
                    Spacer(Modifier.height(10.dp))
                    GhostButton("إلغاء التثبيت (رجوع للتناوب)") {
                        act {
                            Cloud.setDailyPin(code, null)
                            Toast.makeText(ctx, "أُلغي التثبيت", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Error, fontSize = 15.sp)
                GhostButton("إعادة المحاولة") { reload++ }
            }
            SectionTitle("الأسئلة المعتمدة (${approved.size})")
            if (!loading && approved.isEmpty() && error == null)
                Text("لا أسئلة معتمدة سحابياً بعد — اعتمد أسئلة من «أسئلة سحابية» أولاً.",
                    color = Palette.TextSecondary, fontSize = 14.sp)
        }
        items(approved, key = { it.id }) { q ->
            CloudQuestionCard(q) {
                if (q.id == pin) {
                    Text("مثبّت كسؤال اليوم ✓", color = Palette.Cyan,
                        fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                } else {
                    GreenButton("تثبيت كسؤال اليوم") {
                        act {
                            Cloud.setDailyPin(code, q.id)
                            Toast.makeText(ctx, "ثُبّت كسؤال اليوم", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}
