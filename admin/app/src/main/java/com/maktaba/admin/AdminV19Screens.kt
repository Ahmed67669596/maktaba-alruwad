package com.maktaba.admin

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

// ---------- استهداف الإشعارات: مرحلة/صف ----------

/**
 * مخطط مواضيع FCM للاستهداف — يجب أن يشترك تطبيق الطالب في نفس
 * المواضيع: announcements للكل، stage_* للمرحلة، grade_* للصف.
 */
object Targeting {
    val STAGE_GRADES: Map<String, List<String>> = linkedMapOf(
        "المرحلة الابتدائية" to listOf(
            "الصف الأول ابتدائي", "الصف الثاني الابتدائي",
            "الصف الثالث الابتدائي", "الصف الرابع الابتدائي",
            "الصف الخامس الابتدائي", "الصف السادس الابتدائي"),
        "المرحلة المتوسطة" to listOf(
            "الصف الاول متوسط", "الصف الثاني متوسط", "الصف الثالث متوسط"),
        "المرحلة الثانوية" to listOf(
            "الصف الاول ثانوي", "الصف الثاني ثانوي", "الصف الثالث ثانوي"),
    )

    private val STAGE_TOPICS = mapOf(
        "المرحلة الابتدائية" to "stage_primary",
        "المرحلة المتوسطة" to "stage_middle",
        "المرحلة الثانوية" to "stage_secondary",
    )

    private val GRADE_TOPICS = mapOf(
        "الصف الأول ابتدائي" to "grade_p1",
        "الصف الثاني الابتدائي" to "grade_p2",
        "الصف الثالث الابتدائي" to "grade_p3",
        "الصف الرابع الابتدائي" to "grade_p4",
        "الصف الخامس الابتدائي" to "grade_p5",
        "الصف السادس الابتدائي" to "grade_p6",
        "الصف الاول متوسط" to "grade_m1",
        "الصف الثاني متوسط" to "grade_m2",
        "الصف الثالث متوسط" to "grade_m3",
        "الصف الاول ثانوي" to "grade_s1",
        "الصف الثاني ثانوي" to "grade_s2",
        "الصف الثالث ثانوي" to "grade_s3",
    )

    /** موضوع FCM للهدف: صف محدد، أو مرحلة، أو كل الطلاب. */
    fun topic(stage: String, grade: String): String =
        GRADE_TOPICS[grade] ?: STAGE_TOPICS[stage] ?: "announcements"

    fun isTargeted(stage: String, grade: String): Boolean =
        stage.isNotBlank() || grade.isNotBlank()

    /** وصف عربي للهدف يظهر للأدمن وللطالب في المعاينة. */
    fun label(stage: String, grade: String): String = when {
        grade.isNotBlank() -> grade
        stage.isNotBlank() -> stage
        else -> "كل الطلاب"
    }
}

/** اختيار هدف الإشعار: كل الطلاب / مرحلة / صف داخل المرحلة. */
@Composable
fun TargetPicker(
    stage: String, grade: String,
    onChange: (stage: String, grade: String) -> Unit,
) {
    Text("إرسال إلى:", color = Palette.TextSecondary, fontSize = 14.sp)
    Spacer(Modifier.height(6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("كل الطلاب", stage.isBlank()) { onChange("", "") }
        Targeting.STAGE_GRADES.keys.forEach { s ->
            Chip(s.removePrefix("المرحلة "), stage == s) {
                onChange(if (stage == s) "" else s, "")
            }
        }
    }
    val grades = Targeting.STAGE_GRADES[stage].orEmpty()
    if (grades.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("كل صفوف المرحلة", grade.isBlank()) { onChange(stage, "") }
            grades.forEach { g ->
                Chip(g, grade == g) { onChange(stage, if (grade == g) "" else g) }
            }
        }
    }
    if (Targeting.isTargeted(stage, grade)) {
        Spacer(Modifier.height(8.dp))
        Text("إشعار موجه إلى ${Targeting.label(stage, grade)} فقط، " +
            "ويصلهم فورياً — ما بيصل باقي الطلاب.",
            color = Palette.Cyan, fontSize = 13.sp)
    }
}

// ---------- معاينة قبل النشر: كما يراها الطالب ----------

/** معاينة إشعار: بطاقة الرئيسية + شكل إشعار الهاتف. */
@Composable
fun AnnouncementPreview(
    title: String, body: String, stage: String, grade: String,
) {
    Text("معاينة كما يراها الطالب", color = Palette.Accent,
        fontSize = 14.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    // بطاقة الإعلان في رئيسية تطبيق الطالب.
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(
                listOf(Color(0xFF123528), Color(0xFF0B2E3A))))
            .border(1.dp, Palette.Cyan.copy(alpha = 0.6f),
                RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlyphIcon(Glyph.BELL, Palette.Accent, 20.dp)
                Text("إعلان جديد", color = Palette.Accent, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold)
                if (Targeting.isTargeted(stage, grade))
                    Text("· ${Targeting.label(stage, grade)}",
                        color = Palette.Cyan, fontSize = 12.sp)
            }
            Spacer(Modifier.height(6.dp))
            Text(title.ifBlank { "عنوان الإشعار" }, color = Palette.TextPrimary,
                fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (body.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(body, color = Palette.TextSecondary, fontSize = 14.sp)
            }
        }
    }
    Spacer(Modifier.height(8.dp))
    // شكل الإشعار الفوري على الهاتف.
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.CardBorder, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandLogo(40.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("مكتبة الروّاد · الآن", color = Palette.TextSecondary,
                fontSize = 12.sp)
            Text(title.ifBlank { "عنوان الإشعار" }, color = Palette.TextPrimary,
                fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (body.isNotBlank())
                Text(body, color = Palette.TextSecondary, fontSize = 13.sp,
                    maxLines = 2)
        }
    }
}

/** معاينة سؤال كما يراه الطالب في بنك الأسئلة (بدون كشف الإجابة). */
@Composable
fun QuestionPreview(
    question: String, options: List<String>, subject: String, grade: String,
) {
    Text("معاينة كما يراها الطالب", color = Palette.Accent,
        fontSize = 14.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Palette.Card)
            .border(1.dp, Palette.CardBorder, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Column {
            val meta = listOf(subject, grade).filter { it.isNotBlank() }
                .joinToString(" · ")
            if (meta.isNotEmpty())
                Text(meta, color = Palette.Cyan, fontSize = 13.sp,
                    fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(question.ifBlank { "نص السؤال" }, color = Palette.TextPrimary,
                fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            options.filter { it.isNotBlank() }.forEachIndexed { i, opt ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Palette.Surface)
                        .border(1.dp, Palette.CardBorder,
                            RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(26.dp).clip(CircleShape)
                        .background(Palette.AccentTint),
                        contentAlignment = Alignment.Center) {
                        Text("${i + 1}", color = Palette.Accent,
                            fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(opt, color = Palette.TextPrimary, fontSize = 15.sp)
                }
            }
            if (options.all { it.isBlank() })
                Text("الخيارات تظهر هنا بعد كتابتها",
                    color = Palette.TextSecondary, fontSize = 13.sp)
        }
    }
}

// ---------- بحث وفلترة شاملة في المحتوى السحابي ----------

private data class SearchHit(
    val kind: String, val kindLabel: String, val title: String,
    val meta: String, val section: String, val status: String,
    val subject: String, val grade: String,
)

/**
 * بحث واحد في الكتب والاختبارات والأسئلة وطلبات الاستيراد،
 * بفلترة النوع والحالة والمادة والصف. الضغط ينقلك لقسم التعديل.
 * الأقسام الظاهرة حسب صلاحيات المشرف فقط.
 */
@Composable
fun GlobalSearchScreen(
    code: String, session: SessionInfo, goCloud: (String) -> Unit,
) {
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var grade by remember { mutableStateOf("") }

    LaunchedEffect(reload) {
        loading = true; error = null
        val out = mutableListOf<SearchHit>()
        val errors = mutableListOf<String>()
        if (session.has(Perms.CONTENT)) {
            try {
                Cloud.listBooks(code).forEach { b ->
                    out += SearchHit("book", "كتاب/محتوى", b.title,
                        listOf(b.stage, b.grade, b.category, b.subject)
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        "books", if (b.published) "منشور" else "مخفي",
                        b.subject, b.grade)
                }
            } catch (e: CloudException) { errors += e.message ?: "" }
            try {
                Cloud.listContentImports(code).forEach { i ->
                    out += SearchHit("import", "طلب استيراد محتوى",
                        i.title.ifBlank { i.url },
                        listOf(i.stage, i.grade, i.subject, i.category)
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        "telegram", statusLabel(i.status), i.subject, i.grade)
                }
            } catch (_: CloudException) { /* قبل ترحيل المحتوى */ }
        }
        if (session.has(Perms.QUIZZES)) {
            try {
                Cloud.listQuizzes(code).forEach { z ->
                    out += SearchHit("quiz", "مجموعة اختبار", z.title,
                        listOf(z.grade, z.subject)
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        "quizzes", if (z.visible) "ظاهرة" else "مخفية",
                        z.subject, z.grade)
                }
            } catch (_: CloudException) { /* قبل ترحيل الاختبارات */ }
            try {
                Cloud.listQuestions(code).forEach { q ->
                    out += SearchHit("question", "سؤال", q.question,
                        listOf(q.subject, q.grade)
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        "questions", statusLabel(q.status), q.subject, q.grade)
                }
            } catch (e: CloudException) { errors += e.message ?: "" }
            try {
                Cloud.listQuizImports(code).forEach { i ->
                    out += SearchHit("quizimport", "طلب استيراد اختبار",
                        i.title.ifBlank { i.url },
                        listOf(i.grade, i.subject)
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        "quizzes", statusLabel(i.status), i.subject, i.grade)
                }
            } catch (_: CloudException) { }
        }
        hits = out
        if (out.isEmpty() && errors.isNotEmpty()) error = errors.first()
        loading = false
    }

    val subjects = remember(hits) {
        hits.map { it.subject }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val grades = remember(hits) {
        hits.map { it.grade }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val statuses = remember(hits) { hits.map { it.status }.distinct() }
    val shown = hits.filter { h ->
        (query.isBlank() || h.title.contains(query.trim(), true) ||
            h.meta.contains(query.trim(), true)) &&
        (kind.isBlank() || h.kind == kind) &&
        (status.isBlank() || h.status == status) &&
        (subject.isBlank() || h.subject == subject) &&
        (grade.isBlank() || h.grade == grade)
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("ابحث في كل المحتوى السحابي وعدّل من قسمه مباشرة.",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            AdminField(query, { query = it }, "ابحث بالعنوان أو المادة أو الصف")
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("الكل (${hits.size})", kind.isBlank()) { kind = "" }
                listOf("book" to "كتب", "quiz" to "اختبارات",
                    "question" to "أسئلة", "import" to "طلبات محتوى",
                    "quizimport" to "طلبات اختبارات").forEach { (id, label) ->
                    val n = hits.count { it.kind == id }
                    if (n > 0) Chip("$label ($n)", kind == id) {
                        kind = if (kind == id) "" else id
                    }
                }
            }
            if (statuses.size > 1) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("كل الحالات", status.isBlank()) { status = "" }
                    statuses.forEach { s ->
                        Chip(s, status == s) { status = if (status == s) "" else s }
                    }
                }
            }
            if (subjects.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("كل المواد", subject.isBlank()) { subject = "" }
                    subjects.forEach { s ->
                        Chip(s, subject == s) {
                            subject = if (subject == s) "" else s
                        }
                    }
                }
            }
            if (grades.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("كل الصفوف", grade.isBlank()) { grade = "" }
                    grades.forEach { g ->
                        Chip(g, grade == g) { grade = if (grade == g) "" else g }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${shown.size} نتيجة", color = Palette.Accent,
                    fontWeight = FontWeight.Bold, fontSize = 15.sp)
                GhostButton("تحديث") { reload++ }
            }
            if (loading) {
                Spacer(Modifier.height(8.dp))
                Text("جارٍ جلب المحتوى…", color = Palette.TextSecondary)
            }
            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Palette.Error, fontSize = 15.sp)
            }
            if (!loading && shown.isEmpty() && error == null) {
                Spacer(Modifier.height(8.dp))
                Text("لا نتائج مطابقة — جرّب كلمة أخرى أو امسح الفلاتر.",
                    color = Palette.TextSecondary, fontSize = 14.sp)
            }
            Spacer(Modifier.height(4.dp))
        }
        items(shown) { h ->
            AdminCard(Modifier.clickable { goCloud(h.section) }) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(h.kindLabel, color = Palette.Cyan, fontSize = 12.sp,
                        fontWeight = FontWeight.Bold)
                    Text("· ${h.status}", color = Palette.TextSecondary,
                        fontSize = 12.sp)
                }
                Spacer(Modifier.height(4.dp))
                Text(h.title, color = Palette.TextPrimary, fontSize = 16.sp,
                    fontWeight = FontWeight.Bold)
                if (h.meta.isNotBlank())
                    Text(h.meta, color = Palette.TextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                Text("اضغط للتعديل في قسمه ←", color = Palette.Accent,
                    fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

private fun statusLabel(status: String): String = when (status) {
    "pending" -> "بانتظار المراجعة/الاستيراد"
    "approved" -> "معتمد"
    "rejected" -> "مرفوض"
    "done" -> "تم الاستيراد"
    "failed" -> "فشل الاستيراد"
    else -> status
}

// ---------- إحصائية نمو أسبوعية ----------

/** أعمدة أسبوعية: مستخدمون جدد وتنزيلات (آخر 8 أسابيع). */
@Composable
fun WeeklyGrowthCard(code: String) {
    var weeks by remember { mutableStateOf<List<WeekGrowth>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(code, reload) {
        if (code.isEmpty()) return@LaunchedEffect
        try { weeks = Cloud.weeklyGrowth(code); error = null }
        catch (e: CloudException) { error = e.message }
    }
    SectionTitle("النمو الأسبوعي")
    AdminCard {
        when {
            error != null -> Text(error ?: "", color = Palette.TextSecondary,
                fontSize = 15.sp)
            weeks == null -> Text("جارٍ جلب النمو الأسبوعي…",
                color = Palette.TextSecondary, fontSize = 15.sp)
            else -> {
                val list = weeks!!
                Text("مستخدمون جدد كل أسبوع", color = Palette.Accent,
                    fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.height(8.dp))
                WeekBars(list.map { it.weekStart to it.newUsers },
                    Palette.Accent)
                Spacer(Modifier.height(14.dp))
                Text("تنزيلات الملفات كل أسبوع", color = Palette.Cyan,
                    fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.height(8.dp))
                WeekBars(list.map { it.weekStart to it.downloads },
                    Palette.Cyan)
                Spacer(Modifier.height(10.dp))
                val last = list.lastOrNull()
                if (last != null) {
                    StatRow("هذا الأسبوع: مستخدمون جدد", "${last.newUsers}")
                    StatRow("هذا الأسبوع: تنزيلات", "${last.downloads}")
                    StatRow("هذا الأسبوع: بحث", "${last.searches}")
                }
                Text("تنزيلات الأسابيع تُحسب من لقطات يومية تبدأ من " +
                    "تطبيق ترحيل v1.9، فأول أسبوع قد يبدو ناقصاً.",
                    color = Palette.TextSecondary, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        GhostButton("تحديث النمو الأسبوعي") { reload++ }
    }
}

@Composable
private fun WeekBars(data: List<Pair<String, Long>>, color: Color) {
    val max = (data.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
    Row(Modifier.fillMaxWidth().height(110.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom) {
        data.forEach { (week, value) ->
            Column(Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom) {
                Text("$value", color = Palette.TextPrimary, fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth()
                    .height((64f * value / max).dp.coerceAtLeast(3.dp))
                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                    .background(color))
                Spacer(Modifier.height(4.dp))
                Text(week.drop(5), color = Palette.TextSecondary,
                    fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}

// ---------- تنبيه فوري للأدمن عند طلبات جديدة ----------

/**
 * تنبيه محلي حقيقي: أثناء فتح التطبيق وتسجيل الدخول السحابي يُفحص
 * عدد الطلبات المعلقة دورياً، وإن زاد عن آخر عدد معروف يظهر إشعار
 * على هاتف الأدمن. بلا خادم دفع للأدمن لا تنبيه والتطبيق مقفول —
 * هذا مذكور بصراحة في الواجهة.
 */
object AdminAlerts {
    private const val PREFS = "admin_alerts"
    private const val KEY_LAST_PENDING = "last_pending"
    private const val CHANNEL = "admin_pending"

    /** آخر عدد معروف، أو -1 أول مرة (لا تنبيه عند أول فحص). */
    fun lastPending(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_LAST_PENDING, -1)

    fun savePending(ctx: Context, count: Int) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_LAST_PENDING, count).apply()
    }

    fun notifyNewPending(ctx: Context, added: Int, total: Int) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = ctx.getSystemService(NotificationManager::class.java)
                if (nm.getNotificationChannel(CHANNEL) == null) {
                    nm.createNotificationChannel(NotificationChannel(
                        CHANNEL, "طلبات معلقة جديدة",
                        NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "أسئلة وطلبات استيراد بانتظار الأدمن"
                    })
                }
            }
            val intent = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(ctx, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE)
            val notif = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("طلبات جديدة في مكتبة الروّاد")
                .setContentText(
                    "وصل $added طلباً جديداً — المعلق الآن $total بانتظارك")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()
            NotificationManagerCompat.from(ctx).notify(1901, notif)
        } catch (_: Throwable) {
            // إذن الإشعارات مرفوض أو غير متاح — الشارة داخل التطبيق تكفي.
        }
    }
}
