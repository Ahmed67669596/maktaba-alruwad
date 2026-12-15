package com.maktaba.admin

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

const val BUILD_LABEL = "بناء 15 ديسمبر 2026 — أدمن v1.9.1"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        var loadError: String? = null
        var store: AdminStore? = null
        try {
            Catalog.load(this)
            SupaConfig.load(this)
            store = AdminStore(this)
        } catch (t: Throwable) {
            loadError = t.message ?: t.javaClass.simpleName
        }
        val readyStore = store
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(
                    colorScheme = darkColorScheme(
                        primary = Palette.Accent, onPrimary = Color(0xFF06240F),
                        primaryContainer = Palette.AccentTint, onPrimaryContainer = Palette.Accent,
                        secondary = Palette.Accent, onSecondary = Color(0xFF06240F),
                        tertiary = Palette.Accent,
                        background = Palette.Background, onBackground = Palette.TextPrimary,
                        surface = Palette.Surface, onSurface = Palette.TextPrimary,
                        surfaceVariant = Palette.Card, onSurfaceVariant = Palette.TextSecondary,
                        outline = Palette.CardBorder, error = Palette.Error,
                    )
                ) {
                    if (loadError != null || readyStore == null) {
                        Column(Modifier.fillMaxSize().background(Palette.Background).padding(24.dp)) {
                            Text("تعذّر تشغيل تطبيق الأدمن", fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                            Text(loadError ?: "", color = Palette.Error, modifier = Modifier.padding(top = 8.dp))
                        }
                    } else {
                        AdminApp(readyStore)
                    }
                }
            }
        }
    }
}

// ---------- مكوّنات مشتركة ----------

@Composable
fun AdminCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth()
            .border(1.dp, Palette.CardBorder, RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) { Column(Modifier.padding(16.dp)) { content() } }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = Palette.TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
}

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected) Palette.Accent else Palette.Card)
            .border(1.dp, if (selected) Palette.Cyan else Palette.CardBorder, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(label, color = if (selected) Color(0xFF06240F) else Palette.Accent,
            fontSize = 14.sp, maxLines = 1, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminField(value: String, onChange: (String) -> Unit, label: String,
               modifier: Modifier = Modifier, singleLine: Boolean = true, password: Boolean = false) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        modifier = modifier.fillMaxWidth(), singleLine = singleLine,
        visualTransformation = if (password) PasswordVisualTransformation()
                               else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = if (password) KeyboardOptions(keyboardType = KeyboardType.Password)
                          else KeyboardOptions.Default,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Palette.TextPrimary, unfocusedTextColor = Palette.TextPrimary,
            focusedBorderColor = Palette.Accent, unfocusedBorderColor = Palette.CardBorder,
            focusedLabelColor = Palette.Accent, unfocusedLabelColor = Palette.TextSecondary,
            cursorColor = Palette.Accent,
        ),
    )
}

@Composable
fun GreenButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(
            if (enabled) brandBrush()
            else androidx.compose.ui.graphics.Brush.horizontalGradient(
                listOf(Palette.TopButton, Palette.TopButton))),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent,
            contentColor = Color(0xFF06240F), disabledContainerColor = Color.Transparent,
            disabledContentColor = Palette.TextSecondary),
        shape = RoundedCornerShape(50)) {
        Text(text, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun GhostButton(text: String, color: Color = Palette.Accent, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, shape = RoundedCornerShape(50),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color)) { Text(text) }
}

// ---------- شاشة رمز الأدمن ----------

@Composable
fun PinScreen(onUnlocked: () -> Unit) {
    val ctx = LocalContext.current
    val firstRun = remember { !AdminAuth.isSet(ctx) }
    var code by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var lockMs by remember { mutableStateOf(AdminAuth.lockRemainingMs(ctx)) }

    LaunchedEffect(lockMs) {
        while (lockMs > 0) { delay(500); lockMs = AdminAuth.lockRemainingMs(ctx) }
    }

    Column(
        Modifier.fillMaxSize().background(Palette.Background).padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BrandLogo(96.dp)
        Spacer(Modifier.height(14.dp))
        AdminBadge()
        Spacer(Modifier.height(10.dp))
        Text("أدمن مكتبة الروّاد", color = Palette.TextPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            if (firstRun) "أول مرة: اختر رمز أدمن خاصاً بك (8 أحرف على الأقل). سيُطلب منك في كل مرة تفتح التطبيق."
            else "أدخل رمز الأدمن للمتابعة.",
            color = Palette.TextSecondary, fontSize = 15.sp)
        Spacer(Modifier.height(20.dp))
        AdminField(code, { code = it }, if (firstRun) "رمز الأدمن الجديد" else "رمز الأدمن", password = true)
        if (firstRun) {
            Spacer(Modifier.height(12.dp))
            AdminField(confirm, { confirm = it }, "تأكيد الرمز", password = true)
        }
        if (lockMs > 0) {
            Spacer(Modifier.height(12.dp))
            Text("محاولات خاطئة كثيرة — حاول بعد ${(lockMs + 999) / 1000} ثانية.",
                color = Palette.Error, fontSize = 15.sp)
        }
        error?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = Palette.Error, fontSize = 15.sp)
        }
        Spacer(Modifier.height(20.dp))
        GreenButton(if (firstRun) "حفظ الرمز والدخول" else "دخول", enabled = lockMs <= 0) {
            if (firstRun) {
                when {
                    code.length < 8 -> error = "الرمز قصير — 8 أحرف على الأقل."
                    code != confirm -> error = "الرمزان غير متطابقين."
                    else -> { AdminAuth.setCode(ctx, code); onUnlocked() }
                }
            } else {
                if (AdminAuth.verify(ctx, code)) onUnlocked()
                else {
                    lockMs = AdminAuth.lockRemainingMs(ctx)
                    error = if (lockMs > 0) null else "رمز غير صحيح."
                    code = ""
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(BUILD_LABEL, color = Palette.TextSecondary, fontSize = 13.sp)
    }
}

// ---------- هيكل التطبيق ----------

@Composable
fun AdminApp(store: AdminStore) {
    var unlocked by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    fun bump() { refresh++ }

    if (!unlocked) { PinScreen { unlocked = true }; return }

    var tab by remember { mutableStateOf("dashboard") }
    var cloudCode by remember { mutableStateOf("") } // رمز الدخول السحابي: في الذاكرة فقط
    var session by remember { mutableStateOf<SessionInfo?>(null) }
    var cloudSection by remember { mutableStateOf("books") }
    fun setSession(code: String, info: SessionInfo?) {
        cloudCode = code; session = info
    }
    // قبل تسجيل الدخول السحابي تظهر كل التبويبات (شاشات السحابة تطلب
    // الرمز)؛ بعد دخول مشرف تُخفى الأقسام خارج صلاحياته. المالك يرى الكل.
    fun can(perm: String) = session?.has(perm) ?: true

    // تنبيه فوري للأدمن (v1.9): فحص دوري للطلبات المعلقة أثناء فتح
    // التطبيق وتسجيل الدخول، شارة على تبويب اللوحة، وإشعار محلي عند
    // وصول جديد. التطبيق مقفول = لا تنبيه (لا خادم دفع للأدمن).
    val appCtx = LocalContext.current
    var pendingBadge by remember { mutableStateOf(0) }
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(session) {
        if (session != null &&
            android.os.Build.VERSION.SDK_INT >= 33) {
            notifPermission.launch(
                android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(cloudCode, session) {
        val sess = session
        if (!SupaConfig.enabled || cloudCode.isEmpty() || sess == null)
            return@LaunchedEffect
        while (true) {
            var total = 0
            var ok = false
            if (sess.has(Perms.QUIZZES)) {
                try {
                    total += Cloud.listQuestions(cloudCode)
                        .count { it.status == "pending" }
                    ok = true
                } catch (_: CloudException) { }
                try {
                    total += Cloud.listQuizImports(cloudCode)
                        .count { it.status == "pending" }
                } catch (_: CloudException) { }
            }
            if (sess.has(Perms.CONTENT)) {
                try {
                    total += Cloud.listContentImports(cloudCode)
                        .count { it.status == "pending" }
                    ok = true
                } catch (_: CloudException) { }
            }
            if (ok) {
                pendingBadge = total
                val last = AdminAlerts.lastPending(appCtx)
                if (last >= 0 && total > last)
                    AdminAlerts.notifyNewPending(appCtx, total - last, total)
                AdminAlerts.savePending(appCtx, total)
            }
            delay(60_000)
        }
    }
    val tabs = buildList {
        add(Triple("dashboard", "لوحة التحكم", Glyph.CALENDAR))
        if (can(Perms.ANNOUNCEMENTS))
            add(Triple("notifications", "الإشعارات", Glyph.BELL))
        if (can(Perms.CONTENT))
            add(Triple("content", "المحتوى", Glyph.LIBRARY))
        if (can(Perms.QUIZZES))
            add(Triple("questions", "الأسئلة", Glyph.QUIZ))
        if (can(Perms.CONTENT) || can(Perms.QUIZZES) || can(Perms.SUPERVISORS))
            add(Triple("cloud", "السحابة", Glyph.LAYERS))
        add(Triple("more", "المزيد", Glyph.HELP))
    }
    // إن كان التبويب الحالي خارج الصلاحيات (بعد دخول مشرف) اعرض اللوحة.
    val currentTab = if (tabs.any { it.first == tab }) tab else "dashboard"
    Scaffold(
        containerColor = Palette.Background,
        topBar = {
            Row(
                Modifier.fillMaxWidth().background(Palette.Background)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Palette.TopButton)
                    .clickable { tab = "more" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "المزيد", tint = Palette.TextPrimary)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    BrandLogo(52.dp)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("مكتبة الروّاد", color = Palette.TextPrimary,
                            fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        AdminBadge()
                    }
                }
                Box(Modifier.size(52.dp).clip(CircleShape).background(Palette.TopButton)
                    .clickable { tab = "dashboard" }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Home, contentDescription = "لوحة التحكم", tint = Palette.TextPrimary)
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Palette.Background) {
                for ((id, label, glyph) in tabs) {
                    val selected = currentTab == id
                    val tint = if (selected) Palette.Accent else Palette.TextSecondary
                    NavigationBarItem(
                        selected = selected, onClick = { tab = id },
                        icon = {
                            if (id == "dashboard" && pendingBadge > 0) {
                                BadgedBox(badge = {
                                    Badge(containerColor = Palette.Error,
                                        contentColor = Color.White) {
                                        Text("$pendingBadge", fontSize = 11.sp)
                                    }
                                }) { GlyphIcon(glyph, tint, 24.dp) }
                            } else GlyphIcon(glyph, tint, 24.dp)
                        },
                        label = { Text(label, color = tint, maxLines = 1, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = Color.Transparent,
                            selectedIconColor = Palette.Accent, selectedTextColor = Palette.Accent,
                            unselectedIconColor = Palette.TextSecondary,
                            unselectedTextColor = Palette.TextSecondary,
                        ),
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            // قراءة refresh تجعل الشاشات تُرسم من جديد بعد أي تغيير في المخزن.
            @Suppress("UNUSED_EXPRESSION") refresh
            when (currentTab) {
                "dashboard" -> DashboardScreen(store, cloudCode, session, ::setSession,
                    go = { tab = it },
                    goCloud = { section -> cloudSection = section; tab = "cloud" })
                "notifications" -> NotificationsScreen(cloudCode, session, ::setSession)
                "content" -> ContentScreen(store) { bump() }
                "questions" -> QuestionsScreen(store) { bump() }
                "cloud" -> CloudScreen(cloudCode, session, ::setSession,
                    cloudSection) { cloudSection = it }
                else -> MoreScreen(store, session,
                    onLock = { unlocked = false; setSession("", null) }) { bump() }
            }
        }
    }
}

// ---------- لوحة التحكم ----------

@Composable
fun StatRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Palette.TextSecondary, fontSize = 15.sp)
        Text(value, color = Palette.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun DashboardScreen(
    store: AdminStore, cloudCode: String, session: SessionInfo?,
    setSession: (String, SessionInfo?) -> Unit,
    go: (String) -> Unit, goCloud: (String) -> Unit,
) {
    // قبل الدخول السحابي كل شيء ظاهر؛ للمشرف حسب صلاحياته فقط.
    fun can(perm: String) = session?.has(perm) ?: true
    val files = Catalog.files
    val totalSize = files.sumOf { it.size }
    val pendingLocal = store.questions().count { it.status == "pending" }

    // إحصائيات السحابة: تُجلب فقط بعد إدخال رمز الأدمن السحابي في تبويب
    // «السحابة» (يبقى في الذاكرة). فشل الإعلانات قبل الترحيل لا يكسر الباقي.
    var cloudPending by remember { mutableStateOf<Int?>(null) }
    var cloudApproved by remember { mutableStateOf<Int?>(null) }
    var cloudBooks by remember { mutableStateOf<Int?>(null) }
    var cloudSections by remember { mutableStateOf<Int?>(null) }
    var cloudAnnouncements by remember { mutableStateOf<Int?>(null) }
    var cloudError by remember { mutableStateOf<String?>(null) }
    var cloudLoading by remember { mutableStateOf(false) }
    LaunchedEffect(cloudCode, session) {
        if (!SupaConfig.enabled || cloudCode.isEmpty()) return@LaunchedEffect
        cloudLoading = true; cloudError = null
        // كل عدد يُجلب فقط إن كانت صلاحيته متاحة، وفشله لا يكسر الباقي.
        if (can(Perms.QUIZZES)) try {
            val qs = Cloud.listQuestions(cloudCode)
            cloudPending = qs.count { it.status == "pending" }
            cloudApproved = qs.count { it.status == "approved" }
        } catch (e: CloudException) { cloudError = e.message }
        if (can(Perms.CONTENT)) try {
            cloudBooks = Cloud.listBooks(cloudCode).size
            cloudSections = Cloud.listSections().size
        } catch (e: CloudException) { if (cloudError == null) cloudError = e.message }
        if (can(Perms.ANNOUNCEMENTS)) try {
            cloudAnnouncements = Cloud.listAnnouncements(cloudCode).size
        } catch (_: CloudException) { cloudAnnouncements = null }
        cloudLoading = false
    }

    // إحصائيات الاستخدام: مستخدمون (نبضات مجهولة من تطبيق الطالب،
    // تحتاج رمز الأدمن السحابي + ترحيل الإحصائيات) وتنزيلات GitHub
    // (عامة، تُجلب دائماً). كل فشل يظهر كملحوظة عربية — لا انهيار.
    var statsReload by remember { mutableStateOf(0) }
    var usage by remember { mutableStateOf<UsageStats?>(null) }
    var usageError by remember { mutableStateOf<String?>(null) }
    var usageLoading by remember { mutableStateOf(false) }
    LaunchedEffect(cloudCode, session, statsReload) {
        if (!SupaConfig.enabled || cloudCode.isEmpty() || !can(Perms.STATS))
            return@LaunchedEffect
        usageLoading = true; usageError = null
        try { usage = Cloud.usageStats(cloudCode) }
        catch (e: CloudException) { usage = null; usageError = e.message }
        usageLoading = false
    }
    var downloads by remember { mutableStateOf<List<ReleaseDownloads>?>(null) }
    var downloadsError by remember { mutableStateOf<String?>(null) }
    var downloadsLoading by remember { mutableStateOf(false) }
    LaunchedEffect(statsReload) {
        downloadsLoading = true; downloadsError = null
        try { downloads = Cloud.githubDownloads() }
        catch (e: CloudException) { downloads = null; downloadsError = e.message }
        downloadsLoading = false
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            SectionTitle("لوحة التحكم")
            if (session != null) {
                Text(
                    if (session.isOwner) "مسجّل كمالك — صلاحية كاملة"
                    else "مسجّل كمشرف: ${session.name} — " +
                        session.permissions.joinToString(" · ") { Perms.LABELS[it] ?: it },
                    color = Palette.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
            }
            // إجراء سريع بارز: إرسال إشعار للطلاب (بصلاحية الإعلانات).
            if (can(Perms.ANNOUNCEMENTS)) {
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(50))
                    .background(brandBrush())
                    .clickable { go("notifications") }
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlyphIcon(Glyph.BELL, Color(0xFF06240F), 22.dp)
                    Text("إرسال إشعار للطلاب", color = Color(0xFF06240F),
                        fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            Spacer(Modifier.height(12.dp))
            }
            // أبرز رقم: أسئلة بانتظار الاعتماد (بصلاحية الأسئلة والاختبارات).
            val pendingTotal = (cloudPending ?: 0) + pendingLocal
            if (can(Perms.QUIZZES)) {
            Card(
                modifier = Modifier.fillMaxWidth()
                    .border(1.dp, Palette.Cyan.copy(alpha = 0.6f), RoundedCornerShape(16.dp)),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
            ) {
                Column(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(
                        androidx.compose.ui.graphics.Brush.linearGradient(
                            listOf(Color(0xFF123528), Color(0xFF0B2E3A))))
                        .padding(16.dp)
                ) {
                    Text("أسئلة بانتظار الاعتماد", color = Palette.TextPrimary,
                        fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text("$pendingTotal", color = Palette.Accent,
                        fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            !SupaConfig.enabled -> "محلياً على هذا الجهاز"
                            cloudCode.isEmpty() -> "محلياً — أدخل رمز المالك أو المشرف لعرض أسئلة الطلاب"
                            cloudLoading -> "جارٍ جلب أعداد السحابة…"
                            else -> "منها ${cloudPending ?: 0} سحابية من الطلاب و$pendingLocal محلية"
                        },
                        color = Palette.TextSecondary, fontSize = 13.sp)
                    if (pendingTotal > 0) {
                        Spacer(Modifier.height(10.dp))
                        GreenButton("مراجعة الأسئلة الآن") {
                            go(if (cloudCode.isNotEmpty()) "cloud" else "questions")
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            }
            // إحصائيات الاستخدام بصلاحية الإحصائيات فقط.
            if (can(Perms.STATS)) {
            SectionTitle("إحصائيات الاستخدام")
            AdminCard {
                when {
                    !SupaConfig.enabled -> Text(
                        "الربط السحابي غير مفعّل بعد — إحصائيات المستخدمين تظهر بعد تفعيله.",
                        color = Palette.TextSecondary, fontSize = 15.sp)
                    cloudCode.isEmpty() -> Text(
                        "أدخل رمز المالك أو المشرف لعرض إجمالي المستخدمين والنشطين اليوم:",
                        color = Palette.TextSecondary, fontSize = 15.sp)
                    usageLoading -> Text("جارٍ جلب إحصائيات المستخدمين…",
                        color = Palette.TextSecondary, fontSize = 15.sp)
                    usageError != null -> Text(usageError ?: "",
                        color = Palette.TextSecondary, fontSize = 15.sp)
                    usage != null -> {
                        StatRow("إجمالي المستخدمين", "${usage!!.totalUsers}")
                        StatRow("النشطون اليوم", "${usage!!.dailyUsers}")
                        StatRow("النشطون هذا الأسبوع", "${usage!!.weeklyUsers}")
                        StatRow("مستخدمون جدد اليوم", "${usage!!.newToday}")
                    }
                    else -> Text("لا بيانات بعد — تظهر الأرقام بعد أول فتح لتطبيق الطالب.",
                        color = Palette.TextSecondary, fontSize = 15.sp)
                }
                Spacer(Modifier.height(8.dp))
                when {
                    downloadsLoading -> Text("جارٍ جلب عدد التنزيلات من GitHub…",
                        color = Palette.TextSecondary, fontSize = 15.sp)
                    downloadsError != null -> Text(downloadsError ?: "",
                        color = Palette.TextSecondary, fontSize = 15.sp)
                    downloads != null -> {
                        StatRow("عدد التنزيلات (GitHub)",
                            "${downloads!!.sumOf { it.downloads }}")
                        downloads!!.forEach { rel ->
                            StatRow("تنزيلات إصدار ${rel.tag}", "${rel.downloads}")
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                GhostButton("تحديث الإحصائيات") { statsReload++ }
            }
            }
            if (SupaConfig.enabled && cloudCode.isEmpty()) {
                Spacer(Modifier.height(12.dp))
                CloudCodeEntry(setSession)
            }
            // تنبيه الطلبات المعلقة + الأرقام الحية (v1.8).
            if (SupaConfig.enabled && cloudCode.isNotEmpty()) {
                PendingAlertsCard(cloudCode, session, goCloud)
                if (can(Perms.STATS)) {
                    LiveStatsCard(cloudCode)
                    WeeklyGrowthCard(cloudCode)
                }
            }
            // اختصارات سريعة للشاشتين الجديدتين (حسب الصلاحية).
            if (can(Perms.QUIZZES) || can(Perms.SUPERVISORS)) {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (can(Perms.QUIZZES))
                        GreenButton("الاختبارات") { goCloud("quizzes") }
                    if (can(Perms.SUPERVISORS))
                        GhostButton("المشرفون") { goCloud("supervisors") }
                }
            }
            Spacer(Modifier.height(12.dp))
            AdminCard {
                StatRow("إجمالي الملفات", "${Catalog.totalFilesStat} ملف")
                StatRow("الحجم الكلي", Catalog.formatSize(totalSize))
                StatRow("ملفات مميزة (محلياً)", "${store.featured().size}")
                StatRow("ملفات مخفية (محلياً)", "${store.hidden().size}")
                StatRow("أسئلة محلية معتمدة", "${store.questions().count { it.status == "approved" }}")
            }
            SectionTitle("السحابة")
            AdminCard {
                when {
                    !SupaConfig.enabled -> Text(
                        "الربط السحابي غير مفعّل بعد — الإدارة محلية على هذا الجهاز.",
                        color = Palette.TextSecondary, fontSize = 15.sp)
                    cloudCode.isEmpty() -> {
                        Text("أدخل رمز المالك أو المشرف من تبويب «السحابة» لعرض أعداد الكتب والأقسام والأسئلة والإعلانات.",
                            color = Palette.TextSecondary, fontSize = 15.sp)
                        Spacer(Modifier.height(10.dp))
                        GreenButton("فتح تبويب السحابة") { go("cloud") }
                    }
                    cloudError != null -> Text(cloudError ?: "",
                        color = Palette.Error, fontSize = 15.sp)
                    cloudLoading -> Text("جارٍ التحميل…", color = Palette.TextSecondary, fontSize = 15.sp)
                    else -> {
                        if (can(Perms.CONTENT)) {
                            StatRow("كتب سحابية", "${cloudBooks ?: 0}")
                            StatRow("أقسام سحابية", "${cloudSections ?: 0}")
                        }
                        if (can(Perms.QUIZZES)) {
                            StatRow("أسئلة سحابية معتمدة", "${cloudApproved ?: 0}")
                            StatRow("أسئلة سحابية بانتظار المراجعة", "${cloudPending ?: 0}")
                        }
                        if (can(Perms.ANNOUNCEMENTS))
                            StatRow("إشعارات مرسلة", cloudAnnouncements?.toString()
                                ?: "— (حدّث قاعدة البيانات أولاً)")
                    }
                }
            }
            SectionTitle("حسب المرحلة")
            AdminCard {
                files.groupBy { it.stage }.forEach { (stage, list) ->
                    StatRow(stage, "${list.size} ملف · ${Catalog.formatSize(list.sumOf { it.size })}")
                }
            }
            SectionTitle("حسب الصف")
            AdminCard {
                files.groupBy { it.grade }.entries.sortedByDescending { it.value.size }.forEach { (grade, list) ->
                    StatRow(grade, "${list.size} ملف")
                }
            }
            SectionTitle("حسب التصنيف")
            AdminCard {
                files.groupBy { it.category }.entries.sortedByDescending { it.value.size }.forEach { (cat, list) ->
                    StatRow(cat, "${list.size} ملف · ${Catalog.formatSize(list.sumOf { it.size })}")
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (can(Perms.CONTENT))
                    GreenButton("إدارة المحتوى") { go("content") }
                if (can(Perms.QUIZZES))
                    GhostButton("مراجعة الأسئلة ($pendingTotal)") { go("questions") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---------- إدارة المحتوى ----------

@Composable
fun ContentScreen(store: AdminStore, bump: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf<String?>(null) }
    var grade by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf<String?>(null) }
    val featured = store.featured()
    val hidden = store.hidden()
    val stages = remember { Catalog.files.map { it.stage }.distinct() }
    val grades = remember(stage) {
        Catalog.files.filter { stage == null || it.stage == stage }.map { it.grade }.distinct()
    }
    val categories = remember { Catalog.files.map { it.category }.distinct() }
    val shown = Catalog.files.filter { f ->
        (query.isBlank() || f.name.contains(query.trim(), true) || f.path.contains(query.trim(), true)) &&
        (stage == null || f.stage == stage) &&
        (grade == null || f.grade == grade) &&
        (category == null || f.category == category)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        SectionTitle("إدارة المحتوى")
        Text("مميزة: ${featured.size} · مخفية: ${hidden.size} (تُحفظ محلياً على هذا الجهاز)",
            color = Palette.TextSecondary, fontSize = 14.sp)
        Spacer(Modifier.height(10.dp))
        AdminField(query, { query = it }, "ابحث في كل الملفات")
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("كل المراحل", stage == null) { stage = null; grade = null }
            stages.forEach { s -> Chip(s, stage == s) { stage = if (stage == s) null else s; grade = null } }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("كل الصفوف", grade == null) { grade = null }
            grades.forEach { g -> Chip(g, grade == g) { grade = if (grade == g) null else g } }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("كل التصنيفات", category == null) { category = null }
            categories.forEach { c -> Chip(c, category == c) { category = if (category == c) null else c } }
        }
        Spacer(Modifier.height(10.dp))
        Text("${shown.size} ملف", color = Palette.Accent, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(shown, key = { it.id }) { f ->
                AdminCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                            .background(Palette.AccentTint), contentAlignment = Alignment.Center) {
                            GlyphIcon(Glyph.DOC, Palette.Accent, 26.dp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(f.name, color = Palette.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("${f.grade} · ${f.category} · ${Catalog.formatSize(f.size)}",
                                color = Palette.TextSecondary, fontSize = 13.sp)
                            Text(f.stage, color = Palette.TextSecondary, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip(if (f.id in featured) "★ مميز" else "تمييز", f.id in featured) {
                            store.toggleFeatured(f.id); bump()
                        }
                        Chip(if (f.id in hidden) "مخفي" else "إخفاء", f.id in hidden) {
                            store.toggleHidden(f.id); bump()
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

// ---------- بنك الأسئلة ----------

@Composable
fun QuestionCard(q: Question, actions: @Composable () -> Unit) {
    AdminCard {
        Text(q.text, color = Palette.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        val meta = listOf(q.subject, q.grade).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotEmpty()) Text(meta, color = Palette.TextSecondary, fontSize = 13.sp)
        q.options.forEachIndexed { i, opt ->
            Text("${i + 1}. $opt" + if (i == q.answer) "  ✓" else "",
                color = if (i == q.answer) Palette.Accent else Palette.TextSecondary, fontSize = 14.sp)
        }
        if (q.explanation.isNotBlank())
            Text("الشرح: ${q.explanation}", color = Palette.TextSecondary, fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        actions()
    }
}

@Composable
fun QuestionsScreen(store: AdminStore, bump: () -> Unit) {
    val ctx = LocalContext.current
    val stored = store.questions()
    val pending = stored.filter { it.status == "pending" }
    val approved = stored.filter { it.status == "approved" }
    val rejected = stored.filter { it.status == "rejected" }

    var showForm by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var grade by remember { mutableStateOf("") }
    var explanation by remember { mutableStateOf("") }
    var options by remember { mutableStateOf(listOf("", "", "", "")) }
    var correct by remember { mutableStateOf(0) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            try {
                ctx.contentResolver.openOutputStream(uri)?.use {
                    it.write(store.exportJson().toByteArray(Charsets.UTF_8))
                }
                Toast.makeText(ctx, "تم تصدير بنك الأسئلة", Toast.LENGTH_SHORT).show()
            } catch (t: Throwable) {
                Toast.makeText(ctx, "تعذّر التصدير: ${t.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val content = ctx.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)?.readText() ?: ""
                val n = store.importJson(content)
                Toast.makeText(ctx,
                    if (n < 0) "ملف غير صالح — لم يُستورد شيء" else "تم استيراد $n سؤال",
                    Toast.LENGTH_LONG).show()
                if (n > 0) bump()
            } catch (t: Throwable) {
                Toast.makeText(ctx, "تعذّر الاستيراد: ${t.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            SectionTitle("بنك الأسئلة")
            Text("معتمدة: ${approved.size} · بانتظار المراجعة: ${pending.size} · مرفوضة: ${rejected.size}",
                color = Palette.TextSecondary, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GreenButton(if (showForm) "إغلاق النموذج" else "إضافة سؤال") { showForm = !showForm }
                GhostButton("تصدير JSON") { exportLauncher.launch("maktaba-questions.json") }
                GhostButton("مشاركة") {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_SUBJECT, "بنك أسئلة مكتبة الروّاد")
                        putExtra(Intent.EXTRA_TEXT, store.exportJson())
                    }
                    ctx.startActivity(Intent.createChooser(send, "مشاركة بنك الأسئلة"))
                }
                GhostButton("استيراد JSON") {
                    importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                }
            }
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
                    Spacer(Modifier.height(12.dp))
                    GreenButton("حفظ السؤال (معتمد)") {
                        val opts = options.map { it.trim() }.filter { it.isNotEmpty() }
                        when {
                            text.isBlank() -> Toast.makeText(ctx, "اكتب نص السؤال", Toast.LENGTH_SHORT).show()
                            opts.size < 2 -> Toast.makeText(ctx, "أدخل خيارين على الأقل", Toast.LENGTH_SHORT).show()
                            correct >= opts.size -> Toast.makeText(ctx, "الإجابة الصحيحة خارج الخيارات المدخلة", Toast.LENGTH_SHORT).show()
                            else -> {
                                store.addQuestion(Question(
                                    id = "admin-${System.currentTimeMillis()}",
                                    text = text.trim(), options = opts, answer = correct,
                                    explanation = explanation.trim(), subject = subject.trim(),
                                    grade = grade.trim(), origin = "admin", status = "approved"))
                                text = ""; subject = ""; grade = ""; explanation = ""
                                options = listOf("", "", "", ""); correct = 0; showForm = false
                                bump()
                                Toast.makeText(ctx, "تمت إضافة السؤال", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
        }

        if (pending.isNotEmpty()) {
            item { SectionTitle("بانتظار المراجعة (${pending.size})") }
            items(pending, key = { it.id }) { q ->
                QuestionCard(q) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GreenButton("اعتماد") { store.updateQuestion(q.copy(status = "approved")); bump() }
                        GhostButton("رفض", Palette.Error) { store.updateQuestion(q.copy(status = "rejected")); bump() }
                        GhostButton("حذف", Palette.Error) { store.deleteQuestion(q.id); bump() }
                    }
                }
            }
        }

        item { SectionTitle("الأسئلة المعتمدة") }
        if (approved.isEmpty()) {
            item {
                Text("لا أسئلة محلية معتمدة بعد — أضف سؤالاً من النموذج أعلاه أو اعتمد أسئلة الطلاب من تبويب «السحابة».",
                    color = Palette.TextSecondary, fontSize = 14.sp)
            }
        }
        items(approved, key = { it.id }) { q ->
            QuestionCard(q) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostButton("إرجاع للمراجعة") { store.updateQuestion(q.copy(status = "pending")); bump() }
                    GhostButton("حذف", Palette.Error) { store.deleteQuestion(q.id); bump() }
                }
            }
        }

        if (rejected.isNotEmpty()) {
            item { SectionTitle("المرفوضة (${rejected.size})") }
            items(rejected, key = { it.id }) { q ->
                QuestionCard(q) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GhostButton("اعتماد") { store.updateQuestion(q.copy(status = "approved")); bump() }
                        GhostButton("حذف نهائي", Palette.Error) { store.deleteQuestion(q.id); bump() }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// ---------- المزيد: الحقوق والتواصل والإعدادات ----------

@Composable
fun ContactRow(label: String, value: String, url: String) {
    val ctx = LocalContext.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable {
                try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                catch (_: Throwable) {
                    Toast.makeText(ctx, "تعذّر فتح الرابط", Toast.LENGTH_SHORT).show()
                }
            }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Palette.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(value, color = Palette.Accent, fontSize = 15.sp)
    }
}

@Composable
fun MoreScreen(store: AdminStore, session: SessionInfo?, onLock: () -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    var current by remember { mutableStateOf("") }
    var newCode by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var msgError by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            SectionTitle("حقوق المطور")
            AdminCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrandLogo(56.dp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("حقوق المطور: أحمد التجاني", color = Palette.TextPrimary,
                            fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("تطبيق أدمن مكتبة الروّاد — إدارة محتوى وبنك أسئلة مكتبة الروّاد.",
                            color = Palette.TextSecondary, fontSize = 14.sp)
                    }
                }
            }
            SectionTitle("تواصل مع المطور")
            AdminCard {
                ContactRow("واتساب", "+249 96 766 9595", "https://wa.me/249967669595")
                ContactRow("تليجرام", "@i249i", "https://t.me/i249i")
                ContactRow("فيسبوك", "الرواد شوب", "https://www.facebook.com/profile.php?id=61597226154506")
            }
            if (session != null) {
                SectionTitle("جلسة السحابة")
                AdminCard {
                    Text(
                        if (session.isOwner) "مسجّل كمالك — صلاحية كاملة"
                        else "مسجّل كمشرف: ${session.name}",
                        color = Palette.TextPrimary, fontSize = 16.sp,
                        fontWeight = FontWeight.Bold)
                    if (!session.isOwner) {
                        Spacer(Modifier.height(4.dp))
                        Text("صلاحياتك: " + session.permissions
                            .joinToString(" · ") { Perms.LABELS[it] ?: it }
                            .ifEmpty { "لا صلاحيات" },
                            color = Palette.TextSecondary, fontSize = 14.sp)
                    }
                }
            }
            SectionTitle("تغيير رمز الأدمن")
            AdminCard {
                AdminField(current, { current = it }, "الرمز الحالي", password = true)
                Spacer(Modifier.height(8.dp))
                AdminField(newCode, { newCode = it }, "الرمز الجديد (8 أحرف على الأقل)", password = true)
                Spacer(Modifier.height(8.dp))
                AdminField(confirm, { confirm = it }, "تأكيد الرمز الجديد", password = true)
                msg?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = if (msgError) Palette.Error else Palette.Accent, fontSize = 14.sp)
                }
                Spacer(Modifier.height(12.dp))
                GreenButton("تغيير الرمز") {
                    when {
                        !AdminAuth.verify(ctx, current) -> { msg = "الرمز الحالي غير صحيح."; msgError = true }
                        newCode.length < 8 -> { msg = "الرمز الجديد قصير — 8 أحرف على الأقل."; msgError = true }
                        newCode != confirm -> { msg = "الرمزان الجديدان غير متطابقين."; msgError = true }
                        else -> {
                            AdminAuth.setCode(ctx, newCode)
                            current = ""; newCode = ""; confirm = ""
                            msg = "تم تغيير رمز الأدمن بنجاح."; msgError = false
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            GhostButton("قفل التطبيق الآن") { onLock() }
            Spacer(Modifier.height(20.dp))
            Text("إصدار التطبيق: $BUILD_LABEL", color = Palette.TextSecondary, fontSize = 13.sp)
            Text(if (SupaConfig.enabled) "الربط السحابي مفعّل." else "الربط السحابي غير مفعّل بعد — بانتظار إعدادات Supabase.",
                color = Palette.TextSecondary, fontSize = 13.sp)
            Spacer(Modifier.height(24.dp))
        }
    }
}
