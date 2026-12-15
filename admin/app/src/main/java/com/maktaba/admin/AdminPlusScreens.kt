package com.maktaba.admin

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** تنسيق تاريخ/وقت قادم من السحابة للعرض المختصر. */
fun prettyDateTime(iso: String): String {
    if (iso.isBlank()) return ""
    return iso.replace("T", " ").take(16)
}

fun todayStr(offsetDays: Int = 0): String {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, offsetDays)
    return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
}

// ---------- لوحة أرقام حية: أكثر تنزيلاً وبحثاً ----------

@Composable
fun LiveStatsCard(code: String) {
    var top by remember { mutableStateOf<TopEvents?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(code, reload) {
        if (code.isEmpty()) return@LaunchedEffect
        try { top = Cloud.topEvents(code); error = null }
        catch (e: CloudException) { error = e.message }
    }
    SectionTitle("الأرقام الحية")
    AdminCard {
        when {
            code.isEmpty() -> Text("أدخل رمز الدخول السحابي لعرض أكثر الكتب تنزيلاً وأكثر المواد بحثاً.",
                color = Palette.TextSecondary, fontSize = 15.sp)
            error != null -> Text(error ?: "", color = Palette.TextSecondary, fontSize = 15.sp)
            top == null -> Text("جارٍ جلب الأرقام الحية…",
                color = Palette.TextSecondary, fontSize = 15.sp)
            else -> {
                StatRow("إجمالي تنزيلات الملفات", "${top!!.totalDownloads}")
                StatRow("إجمالي عمليات البحث", "${top!!.totalSearches}")
                if (top!!.downloads.isEmpty() && top!!.searches.isEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("العدّادات تبدأ من الصفر وتزيد مع أحداث التنزيل والبحث " +
                        "من تطبيق الطالب بعد تحديثه القادم.",
                        color = Palette.TextSecondary, fontSize = 14.sp)
                }
                if (top!!.downloads.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("الأكثر تنزيلاً", color = Palette.Accent,
                        fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    top!!.downloads.forEach { e ->
                        StatRow(e.label + if (e.subject.isNotBlank()) " · ${e.subject}" else "",
                            "${e.count}")
                    }
                }
                if (top!!.searches.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("الأكثر بحثاً", color = Palette.Accent,
                        fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    top!!.searches.forEach { e ->
                        StatRow(e.label + if (e.subject.isNotBlank()) " · ${e.subject}" else "",
                            "${e.count}")
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        GhostButton("تحديث الأرقام الحية") { reload++ }
    }
}

// ---------- تنبيه الطلبات المعلقة (لوحة التحكم) ----------

@Composable
fun PendingAlertsCard(
    code: String, session: SessionInfo?, goCloud: (String) -> Unit,
) {
    if (code.isEmpty() || session == null) return
    var quizImports by remember { mutableStateOf<Int?>(null) }
    var contentImports by remember { mutableStateOf<Int?>(null) }
    var questions by remember { mutableStateOf<Int?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(code, session, reload) {
        if (session.has(Perms.QUIZZES)) {
            try {
                quizImports = Cloud.listQuizImports(code).count { it.status == "pending" }
            } catch (_: CloudException) { quizImports = null }
            try {
                questions = Cloud.listQuestions(code).count { it.status == "pending" }
            } catch (_: CloudException) { questions = null }
        }
        if (session.has(Perms.CONTENT)) {
            try {
                contentImports = Cloud.listContentImports(code)
                    .count { it.status == "pending" }
            } catch (_: CloudException) { contentImports = null }
        }
    }
    val total = (quizImports ?: 0) + (contentImports ?: 0) + (questions ?: 0)
    SectionTitle("طلبات معلقة")
    AdminCard {
        if (total == 0) {
            Text("لا طلبات معلقة — كل شيء مُنجز ✓",
                color = Palette.Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        } else {
            Text("عندك $total طلباً بانتظارك:", color = Palette.TextPrimary,
                fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        if (questions != null)
            StatRow("أسئلة طلاب بانتظار المراجعة", "$questions")
        if (quizImports != null)
            StatRow("طلبات استيراد اختبارات", "$quizImports")
        if (contentImports != null)
            StatRow("طلبات استيراد حصص/ملفات", "$contentImports")
        Spacer(Modifier.height(6.dp))
        Text("العدد يُفحص تلقائياً كل دقيقة والتطبيق مفتوح، ويصلك " +
            "إشعار على هاتفك عند وصول طلب جديد. والتطبيق مقفول لا " +
            "تنبيه فوري — افتحه لترى الجديد.",
            color = Palette.TextSecondary, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostButton("تحديث الآن") { reload++ }
            if ((questions ?: 0) > 0)
                GreenButton("مراجعة الأسئلة") { goCloud("questions") }
            if ((quizImports ?: 0) > 0)
                GhostButton("طلبات الاختبارات") { goCloud("quizzes") }
            if ((contentImports ?: 0) > 0)
                GhostButton("طلبات المحتوى") { goCloud("telegram") }
        }
    }
}

// ---------- إشعارات مجدولة ----------

@Composable
fun ScheduledPushes(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<ScheduledPush>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var editingId by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(todayStr(1)) }
    var time by remember { mutableStateOf("19:00") }
    var targetStage by remember { mutableStateOf("") }
    var targetGrade by remember { mutableStateOf("") }

    LaunchedEffect(reload) {
        loading = true; error = null
        try { items = Cloud.listScheduledPushes(code) }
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
        editingId = ""; title = ""; body = ""; date = todayStr(1); time = "19:00"
        targetStage = ""; targetGrade = ""
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            AdminCard {
                Text(if (editingId.isEmpty()) "جدولة إشعار" else "تعديل إشعار مجدول",
                    color = Palette.TextPrimary, fontSize = 17.sp,
                    fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("الإشعار يُحفظ بوقته. الإرسال التلقائي في الوقت المضبوط " +
                    "يحتاج مهمة خادم لسه ما اتفعّلت — لحدي ما تتفعّل اضغط " +
                    "«إرسال الآن» لما يحين وقته.",
                    color = Palette.TextSecondary, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                AdminField(title, { title = it }, "عنوان الإشعار")
                Spacer(Modifier.height(8.dp))
                AdminField(body, { body = it }, "نص الإشعار", singleLine = false)
                Spacer(Modifier.height(8.dp))
                AdminField(date, { date = it }, "التاريخ (yyyy-MM-dd)")
                Spacer(Modifier.height(8.dp))
                AdminField(time, { time = it }, "الوقت (HH:mm) بتوقيت السودان")
                Spacer(Modifier.height(10.dp))
                TargetPicker(targetStage, targetGrade) { s, g ->
                    targetStage = s; targetGrade = g
                }
                Spacer(Modifier.height(14.dp))
                AnnouncementPreview(title, body, targetStage, targetGrade)
                Spacer(Modifier.height(12.dp))
                GreenButton(if (editingId.isEmpty()) "حفظ الجدولة" else "حفظ التعديل") {
                    val d = date.trim(); val t = time.trim()
                    when {
                        title.isBlank() -> Toast.makeText(
                            ctx, "اكتب عنوان الإشعار", Toast.LENGTH_SHORT).show()
                        !d.matches(Regex("""\d{4}-\d{2}-\d{2}""")) ||
                            !t.matches(Regex("""\d{2}:\d{2}""")) -> Toast.makeText(
                            ctx, "التاريخ بصيغة yyyy-MM-dd والوقت HH:mm",
                            Toast.LENGTH_LONG).show()
                        else -> act {
                            Cloud.upsertScheduledPush(code,
                                editingId.takeIf { it.isNotEmpty() },
                                title.trim(), body.trim(), "${d}T$t:00+02:00",
                                targetStage, targetGrade)
                            resetForm()
                            Toast.makeText(ctx, "تمت جدولة الإشعار",
                                Toast.LENGTH_SHORT).show()
                        }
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
            SectionTitle("المجدولة (${items.size})")
            if (loading) Text("جارٍ التحميل…", color = Palette.TextSecondary)
            if (!loading && items.isEmpty() && error == null)
                Text("لا إشعارات مجدولة بعد.", color = Palette.TextSecondary,
                    fontSize = 14.sp)
        }
        items(items, key = { it.id }) { p ->
            AdminCard {
                Text(p.title, color = Palette.TextPrimary,
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                if (p.body.isNotBlank())
                    Text(p.body, color = Palette.TextSecondary, fontSize = 14.sp)
                Text("إلى: ${Targeting.label(p.targetStage, p.targetGrade)}",
                    color = Palette.Cyan, fontSize = 13.sp)
                Text("الوقت: ${prettyDateTime(p.sendAt)} · " + when (p.status) {
                    "sent" -> "أُرسل ✓"
                    "cancelled" -> "ملغي"
                    else -> "مجدول — بانتظار الإرسال"
                } + if (p.createdBy.isNotBlank()) " · بواسطة ${p.createdBy}" else "",
                    color = if (p.status == "pending") Palette.Cyan
                            else Palette.TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p.status == "pending") {
                        GreenButton("إرسال الآن") {
                            act {
                                Cloud.upsertAnnouncement(code, CloudAnnouncement(
                                    "", p.title, p.body, true, "",
                                    p.targetStage, p.targetGrade))
                                // دفع فوري بموضوع الهدف (announcements
                                // للكل، stage_*/grade_* للموجه).
                                val msg = when (Cloud.sendPush(
                                    code, p.title, p.body,
                                    Targeting.topic(p.targetStage, p.targetGrade))) {
                                    Cloud.PushResult.SENT ->
                                        "أُرسل الإشعار إلى " + Targeting.label(
                                            p.targetStage, p.targetGrade)
                                    Cloud.PushResult.NOT_ACTIVATED ->
                                        "حُفظ الإشعار — الفوري لسه ما مفعّل، بيصل عند فتح التطبيق"
                                    Cloud.PushResult.FAILED ->
                                        "حُفظ الإشعار — تعذّر الفوري، بيصل عند فتح التطبيق"
                                }
                                Cloud.setScheduledPushStatus(code, p.id, "sent")
                                Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                            }
                        }
                        GhostButton("تعديل") {
                            editingId = p.id; title = p.title; body = p.body
                            date = p.sendAt.take(10)
                            time = p.sendAt.drop(11).take(5).ifBlank { "19:00" }
                            targetStage = p.targetStage
                            targetGrade = p.targetGrade
                        }
                        GhostButton("إلغاء الجدولة", Palette.Error) {
                            act { Cloud.setScheduledPushStatus(code, p.id, "cancelled") }
                        }
                    }
                    GhostButton("حذف", Palette.Error) {
                        act { Cloud.deleteScheduledPush(code, p.id) }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// ---------- سؤال اليوم بالتقويم ----------

@Composable
fun DailyCalendar(code: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var approved by remember { mutableStateOf<List<CloudQuestion>>(emptyList()) }
    var schedule by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var selectedDay by remember { mutableStateOf(todayStr(1)) }

    LaunchedEffect(reload) {
        loading = true; error = null
        try {
            approved = Cloud.listQuestions(code).filter { it.status == "approved" }
            schedule = Cloud.listDailySchedule(code)
        } catch (e: CloudException) { error = e.message }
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
    val days = (0..13).map { todayStr(it) }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("جهّز سؤال اليوم لأيام قادمة: اختر اليوم ثم اختر سؤالاً معتمداً. " +
                "زر «تفعيل كسؤال اليوم» لليوم الحالي بيشتغل طوالي عند الطلاب.",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                days.forEach { d ->
                    val label = when (d) {
                        todayStr(0) -> "اليوم"
                        todayStr(1) -> "بكرة"
                        else -> d.drop(5)
                    } + if (schedule.containsKey(d)) " ✓" else ""
                    Chip(label, selectedDay == d) { selectedDay = d }
                }
            }
            Spacer(Modifier.height(10.dp))
            val chosen = approved.firstOrNull { it.id == schedule[selectedDay] }
            AdminCard {
                Text(
                    when {
                        loading -> "جارٍ التحميل…"
                        chosen != null -> "$selectedDay: ${chosen.question}"
                        else -> "$selectedDay: لا سؤال مجدول — اختر من المعتمدة تحت."
                    },
                    color = Palette.TextPrimary, fontSize = 15.sp,
                    fontWeight = FontWeight.Bold)
                if (chosen != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (selectedDay == todayStr(0))
                            GreenButton("تفعيل كسؤال اليوم الآن") {
                                act {
                                    Cloud.setDailyPin(code, chosen.id)
                                    Toast.makeText(ctx, "فُعّل كسؤال اليوم",
                                        Toast.LENGTH_SHORT).show()
                                }
                            }
                        GhostButton("إلغاء جدولة اليوم", Palette.Error) {
                            act { Cloud.setDailySchedule(code, selectedDay, null) }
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
                Text("لا أسئلة معتمدة سحابياً بعد — اعتمد أسئلة أولاً.",
                    color = Palette.TextSecondary, fontSize = 14.sp)
        }
        items(approved, key = { it.id }) { q ->
            CloudQuestionCard(q) {
                if (schedule[selectedDay] == q.id) {
                    Text("مجدول ليوم $selectedDay ✓", color = Palette.Cyan,
                        fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                } else {
                    GreenButton("جدولة ليوم $selectedDay") {
                        act {
                            Cloud.setDailySchedule(code, selectedDay, q.id)
                            Toast.makeText(ctx, "جُدول السؤال ليوم $selectedDay",
                                Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// ---------- سجل نشاط المشرفين ----------

@Composable
fun ActivityLogScreen(code: String) {
    var entries by remember { mutableStateOf<List<ActivityEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(reload) {
        loading = true; error = null
        try { entries = Cloud.listActivity(code) }
        catch (e: CloudException) { error = e.message }
        loading = false
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("منو عدّل شنو ومتين — آخر 200 عملية من المالك والمشرفين " +
                "(من تطبيق الأدمن v1.8 فما فوق).",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            GhostButton("تحديث السجل") { reload++ }
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Error, fontSize = 15.sp)
            }
            if (loading) {
                Spacer(Modifier.height(10.dp))
                Text("جارٍ التحميل…", color = Palette.TextSecondary)
            }
            if (!loading && entries.isEmpty() && error == null) {
                Spacer(Modifier.height(10.dp))
                Text("لا نشاط مسجل بعد.", color = Palette.TextSecondary,
                    fontSize = 14.sp)
            }
            Spacer(Modifier.height(6.dp))
        }
        items(entries) { e ->
            AdminCard {
                Text("${e.actorName} — ${e.action}", color = Palette.TextPrimary,
                    fontWeight = FontWeight.Bold, fontSize = 15.sp)
                if (e.detail.isNotBlank())
                    Text(e.detail, color = Palette.TextSecondary, fontSize = 14.sp)
                Text(prettyDateTime(e.createdAt) +
                    if (e.role == "owner") " · مالك" else " · مشرف",
                    color = Palette.TextSecondary, fontSize = 12.sp)
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// ---------- نسخة احتياطية: تصدير كل المحتوى السحابي ----------

@Composable
fun BackupExport(code: String, session: SessionInfo) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf<String?>(null) }
    var backupJson by remember { mutableStateOf<String?>(null) }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val json = backupJson
        if (uri != null && json != null) {
            try {
                ctx.contentResolver.openOutputStream(uri)?.use {
                    it.write(json.toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(ctx, "تم حفظ النسخة الاحتياطية", Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                Toast.makeText(ctx, "تعذّر الحفظ: ${t.message}",
                    Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        AdminCard {
            Text("نسخة احتياطية من المحتوى السحابي", color = Palette.TextPrimary,
                fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("ملف JSON واحد فيه الاختبارات وأسئلتها والأسئلة السحابية " +
                "والكتب والأقسام والمواد والإعلانات — حسب صلاحياتك. " +
                "احفظه في مكان آمن برا التلفون.",
                color = Palette.TextSecondary, fontSize = 14.sp)
            summary?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Palette.Accent, fontSize = 14.sp,
                    fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GreenButton(if (busy) "جارٍ التجميع…" else "تجميع النسخة الاحتياطية",
                    enabled = !busy) {
                    busy = true; summary = null
                    scope.launch {
                        try {
                            val root = JSONObject()
                            root.put("exported_at", todayStr(0))
                            root.put("app", "maktaba-admin v1.8")
                            val counts = mutableListOf<String>()
                            if (session.has(Perms.CONTENT)) {
                                val books = Cloud.listBooks(code)
                                root.put("books", JSONArray(books.map { b ->
                                    JSONObject().apply {
                                        put("id", b.id); put("title", b.title)
                                        put("stage", b.stage); put("grade", b.grade)
                                        put("category", b.category)
                                        put("subject", b.subject)
                                        put("drive_file_id", b.driveFileId)
                                        put("size_bytes", b.sizeBytes)
                                        put("published", b.published)
                                    }
                                }))
                                counts += "كتب ${books.size}"
                                val sections = Cloud.listSections()
                                root.put("sections", JSONArray(sections.map { s ->
                                    JSONObject().apply {
                                        put("id", s.id); put("name", s.name)
                                        put("stage", s.stage); put("sort", s.sort)
                                    }
                                }))
                                counts += "أقسام ${sections.size}"
                                try {
                                    val subjects = Cloud.listSubjects(code)
                                    root.put("subjects", JSONArray(subjects.map { s ->
                                        JSONObject().apply {
                                            put("id", s.id); put("stage", s.stage)
                                            put("grade", s.grade); put("name", s.name)
                                            put("renamed_from", s.renamedFrom)
                                            put("visible", s.visible)
                                        }
                                    }))
                                    counts += "مواد ${subjects.size}"
                                } catch (_: CloudException) { }
                            }
                            if (session.has(Perms.QUIZZES)) {
                                val questions = Cloud.listQuestions(code)
                                root.put("questions", JSONArray(questions.map { q ->
                                    JSONObject().apply {
                                        put("id", q.id); put("question", q.question)
                                        put("options", JSONArray(q.options))
                                        put("correct_index", q.correctIndex)
                                        put("explanation", q.explanation)
                                        put("subject", q.subject)
                                        put("grade", q.grade); put("status", q.status)
                                    }
                                }))
                                counts += "أسئلة ${questions.size}"
                                try {
                                    val quizzes = Cloud.listQuizzes(code)
                                    val quizQs = Cloud.listQuizQuestions(code)
                                    root.put("quizzes", JSONArray(quizzes.map { z ->
                                        JSONObject().apply {
                                            put("id", z.id); put("grade", z.grade)
                                            put("subject", z.subject)
                                            put("title", z.title)
                                            put("visible", z.visible)
                                            put("questions", JSONArray(
                                                quizQs.filter { it.quizId == z.id }
                                                    .map { q ->
                                                        JSONObject().apply {
                                                            put("q", q.q)
                                                            put("options",
                                                                JSONArray(q.options))
                                                            put("correct", q.correct)
                                                            put("explanation",
                                                                q.explanation)
                                                        }
                                                    }))
                                        }
                                    }))
                                    counts += "اختبارات ${quizzes.size} " +
                                        "(${quizQs.size} سؤال)"
                                } catch (_: CloudException) { }
                            }
                            if (session.has(Perms.ANNOUNCEMENTS)) {
                                val anns = Cloud.listAnnouncements(code)
                                root.put("announcements", JSONArray(anns.map { a ->
                                    JSONObject().apply {
                                        put("id", a.id); put("title", a.title)
                                        put("body", a.body); put("active", a.active)
                                    }
                                }))
                                counts += "إعلانات ${anns.size}"
                            }
                            backupJson = root.toString(2)
                            summary = "جاهزة: " + counts.joinToString(" · ")
                        } catch (e: CloudException) {
                            Toast.makeText(ctx, e.message, Toast.LENGTH_LONG).show()
                        }
                        busy = false
                    }
                }
                if (backupJson != null) {
                    GhostButton("حفظ ملف") {
                        saveLauncher.launch("maktaba-backup-${todayStr(0)}.json")
                    }
                    GhostButton("مشاركة") {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_SUBJECT,
                                "نسخة احتياطية — مكتبة الروّاد")
                            putExtra(Intent.EXTRA_TEXT, backupJson)
                        }
                        ctx.startActivity(
                            Intent.createChooser(send, "مشاركة النسخة الاحتياطية"))
                    }
                }
            }
        }
    }
}
