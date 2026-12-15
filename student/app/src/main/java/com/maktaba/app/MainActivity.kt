package com.maktaba.app

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.maktaba.app.data.Catalog
import com.maktaba.app.data.Store
import com.maktaba.app.ui.AppMenuItem
import com.maktaba.app.ui.DownloadsScreen
import com.maktaba.app.ui.Glyph
import com.maktaba.app.ui.GlyphIcon
import com.maktaba.app.ui.Palette
import com.maktaba.app.ui.TopCircleButton
import com.maktaba.app.ui.MockExamScreen
import com.maktaba.app.ui.FocusScreen
import com.maktaba.app.ui.HomeScreen
import com.maktaba.app.ui.LibraryScreen
import com.maktaba.app.ui.MoreScreen
import com.maktaba.app.ui.NotebookScreen
import com.maktaba.app.ui.PlanScreen
import com.maktaba.app.ui.AiWorkspaceScreen
import com.maktaba.app.ui.QuizScreen
import com.maktaba.app.ui.ReaderScreen
import com.maktaba.app.ui.MediaScreen
import com.maktaba.app.ui.ImageScreen
import com.maktaba.app.ui.SelfTestScreen
import com.maktaba.app.ui.SearchScreen
import java.io.File

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_OPEN_ROUTE = "open_route"
        /** وجهة مطلوبة من إشعار محتوى جديد (تُستهلك مرة واحدة في الواجهة). */
        var pendingRoute by mutableStateOf<String?>(null)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // إشعار محتوى جديد محلي يرسل open_route؛ إشعار FCM فوري يرسل
        // data.type (announcement -> الرئيسية، book -> المكتبة).
        val route = intent.getStringExtra(EXTRA_OPEN_ROUTE)
            ?: when (intent.getStringExtra("type")) {
                "book" -> "library"
                "announcement" -> "home"
                else -> null
            }
        route?.let { pendingRoute = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        pendingRoute = intent?.getStringExtra(EXTRA_OPEN_ROUTE)
            ?: when (intent?.getStringExtra("type")) {
                "book" -> "library"
                "announcement" -> "home"
                else -> null
            }
        super.onCreate(savedInstanceState)
        // حذف سجل التعطل القديم من النسخ السابقة (أزيلت شاشة سجل الأخطاء
        // بطلب أحمد بعد إصلاح التعطل؛ لا حاجة للاحتفاظ بالملف).
        try { File(filesDir, "crash_log.txt").delete() } catch (_: Throwable) { }
        // حارس تعطل: أي خطأ أثناء التهيئة — بما فيه java.lang.Error مثل
        // NoClassDefFoundError — يعرض شاشة خطأ بدل إغلاق التطبيق بصمت.
        var catalogError: String? = null
        var store: Store? = null
        try {
            Catalog.load(this)
            store = Store(this)
            // نشاط اليوم لسلسلة الأيام المتتالية في الواجهة الرئيسية.
            try { store.recordActivityToday() } catch (_: Throwable) { }
            // إشعارات فورية FCM: تهيئة يدوية + اشتراك موضوع الإعلانات
            // حسب مفتاح «المزيد». أي فشل صامت (لا خدمات Play مثلاً) —
            // فحص المحتوى الجديد عند الفتح يبقى البديل.
            try {
                com.maktaba.app.push.Push.syncSubscription(
                    this, store.notifyNewContent, store.studentStage, store.studentGrade)
            } catch (_: Throwable) { }
            // نبضة استخدام مجهولة (مرة لكل فتح، في الخلفية، فشل صامت)
            // لإحصائيات لوحة الأدمن — بلا أي بيانات شخصية.
            try { com.maktaba.app.data.UsagePing.pingAsync(this) } catch (_: Throwable) { }
            // تذكير المذاكرة اليومي: إعادة ضبط المنبّه المحلي عند كل فتح.
            try { com.maktaba.app.data.StudyPlan.syncReminder(this, store) } catch (_: Throwable) { }
        } catch (t: Throwable) {
            catalogError = t.message ?: t.javaClass.simpleName
        }
        val readyStore = store
        try {
            setContent {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    MaterialTheme(
                        // تصميم داكن أخضر مطابق لصورة أحمد المرجعية.
                        colorScheme = darkColorScheme(
                            primary = Palette.Accent,
                            onPrimary = Color(0xFF06240F),
                            primaryContainer = Palette.AccentTint,
                            onPrimaryContainer = Palette.Accent,
                            secondary = Palette.Accent,
                            onSecondary = Color(0xFF06240F),
                            tertiary = Palette.Accent,
                            background = Palette.Background,
                            onBackground = Palette.TextPrimary,
                            surface = Palette.Surface,
                            onSurface = Palette.TextPrimary,
                            surfaceVariant = Palette.Card,
                            onSurfaceVariant = Palette.TextSecondary,
                            outline = Palette.CardBorder,
                            error = Palette.Error,
                        )
                    ) {
                        if (catalogError != null || readyStore == null) {
                            androidx.compose.foundation.layout.Column(
                                modifier = Modifier.padding(24.dp),
                            ) {
                                Text("تعذّر تشغيل المكتبة", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                Text(catalogError ?: "", modifier = Modifier.padding(top = 8.dp))
                            }
                        } else {
                            MaktabaApp(readyStore)
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            // فشل Compose نفسه (مثلاً كلاس R مفقود): شاشة خطأ عادية بدون Compose.
            try {
                val tv = android.widget.TextView(this).apply {
                    text = "تعذّر تشغيل المكتبة.\n${t.javaClass.simpleName}: ${t.message}"
                    setPadding(48, 48, 48, 48)
                    textSize = 16f
                }
                setContentView(tv)
            } catch (_: Throwable) {
                // لا شيء آخر يمكن عرضه؛ لا نموت بصمت داخل onCreate.
            }
        }
    }
}

/** معرّف بناء مرئي في شاشة «المزيد» — لمعرفة أي نسخة مثبّتة على الهاتف. */
const val BUILD_LABEL = "الإصدار 2.7.0 — امتحان محاكاة بزمن + وضع التركيز + قاموس المصطلحات + تنزيل الكل"

/** حالة التطبيق المشتركة: المخزن + عدّاد لإعادة الرسم بعد أي تغيير. */
class AppState(val store: Store) {
    var refresh by mutableStateOf(0)
    fun bump() { refresh++ }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaktabaApp(store: Store) {
    val state = remember { AppState(store) }
    val nav = rememberNavController()
    // إذن إشعارات المحتوى الجديد (أندرويد 13+): يُطلب عند أول محتوى جديد
    // فعلاً أو عند تفعيل المفتاح في «المزيد» — لا يحجب البدء أبداً،
    // والشارة داخل التطبيق تعمل حتى لو رُفض.
    val appCtxForNotif = LocalContext.current
    val notifPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            try { com.maktaba.app.data.NewContent.postPending(appCtxForNotif) } catch (_: Throwable) { }
        }
    }
    // مزامنة سحابية عند بدء التشغيل دون حجب الواجهة: تُطبّق آخر نسخة
    // محفوظة فوراً (أوفلاين)، ثم تُجلب أحدث الإضافات في الخلفية.
    // إن لم يُفعَّل الإعداد (supabase.json فارغ) لا يحدث شيء إطلاقاً.
    val appCtx = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        try {
            if (com.maktaba.app.data.CloudSync.enabled(appCtx)) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.maktaba.app.data.CloudSync.applyCached(appCtx)
                }
                state.bump()
                val ok = com.maktaba.app.data.CloudSync.sync(appCtx, store)
                if (ok) state.bump()
                // أول محتوى جديد فعلاً + المفتاح مفعّل + لا إذن بعد:
                // اطلب الإذن الآن (مرة واحدة)؛ الشارة تعمل في كل حال.
                if (ok && com.maktaba.app.data.NewContent.lastNewCount > 0 &&
                    store.notifyNewContent && !store.notifPermissionAsked &&
                    android.os.Build.VERSION.SDK_INT >= 33 &&
                    !com.maktaba.app.data.NewContent.hasPermission(appCtx)
                ) {
                    store.notifPermissionAsked = true
                    try {
                        notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } catch (_: Throwable) { }
                }
            }
        } catch (_: Throwable) {
            // المزامنة اختيارية؛ فشلها لا يؤثر على التطبيق أبداً.
        }
    }
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route ?: "home"
    // ضغطة رجوع واحدة على الرئيسية لا تغلق التطبيق بصمت:
    // يلزم ضغطتان خلال ثانيتين للخروج.
    val ctx = LocalContext.current
    var lastBackPress by remember { mutableStateOf(0L) }
    BackHandler(enabled = route == "home") {
        val now = System.currentTimeMillis()
        if (now - lastBackPress < 2000) {
            (ctx as? Activity)?.finish()
        } else {
            lastBackPress = now
            Toast.makeText(ctx, "اضغط رجوع مرة أخرى للخروج", Toast.LENGTH_SHORT).show()
        }
    }
    // القارئ بملء الشاشة بدون شريط تنقل سفلي.
    // ملاحظة: لا توجد أي لوحة أدمن في هذا التطبيق إطلاقاً — لوحة الأدمن
    // تطبيق/موقع منفصل تماماً، ولا يمكن الوصول إليها من داخل تطبيق الطلاب.
    val fullScreen = route.startsWith("reader") || route.startsWith("media") ||
        route.startsWith("image") || route == "focus"
    // ستة تبويبات كما في التصميم المرجعي؛ «المزيد» (فيه إصدار البناء
    // وحقوق المطور وترتيب المتفوقين) يُفتح من زر النقاط الثلاث العلوي.
    val tabs: List<Triple<String, String, Glyph?>> = listOf(
        Triple("home", "الرئيسية", null),
        Triple("library", "المكتبة", Glyph.LIBRARY),
        Triple("quiz", "الأسئلة", Glyph.QUIZ),
        Triple("plan", "خطتي", Glyph.CALENDAR),
        Triple("flashcards", "البطاقات", Glyph.LAYERS),
        Triple("qa", "المساعد الذكي", Glyph.NOTEBOOK),
    )
    var menuOpen by remember { mutableStateOf(false) }
    // تنقّل التبويبات والقائمة العلوية: الضغطة تصل دائماً لجذر الوجهة.
    // ملاحظة مهمة: لا تستخدم saveState/restoreState هنا — في Navigation
    // 2.7.7 تُحفظ الحالة المُزالة بمفتاح وجهة popUpTo نفسها ("home")،
    // فعند الضغط على «الرئيسية» مع restoreState تُستعاد الشاشة السابقة
    // فوق الرئيسية فوراً ولا يرجع المستخدم للرئيسية (بلاغ أحمد في 1.7).
    // الحل الحتمي: الرئيسية = إزالة كل ما فوقها؛ غيرها = إزالة كل ما فوق
    // الرئيسية ثم فتح الوجهة من جديد (حتى لو كانت هي الحالية، فيُعاد
    // إنشاء الشاشة عند جذرها وتُصفَّر حالتها الداخلية كالمولّد/الدراسة).
    fun go(r: String, label: String) {
        // فتح المكتبة يصفّر عدّاد شارة المحتوى الجديد (تبقى «جديد» على الكتب
        // حتى تُفتح/تُنزَّل).
        if (r == "library") {
            try { store.clearUnseenNew() } catch (_: Throwable) { }
        }
        try {
            if (r == "home") {
                if (!nav.popBackStack("home", false)) {
                    nav.navigate("home") { launchSingleTop = true }
                }
            } else {
                nav.navigate(r) {
                    launchSingleTop = true
                    popUpTo("home") { inclusive = false }
                }
            }
        } catch (t: Throwable) {
            Toast.makeText(ctx, "تعذّر فتح $label: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }
    // فتح وجهة من إشعار محتوى جديد (مرة واحدة).
    val pendingRoute = MainActivity.pendingRoute
    androidx.compose.runtime.LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) {
            MainActivity.pendingRoute = null
            go(pendingRoute, "المكتبة")
        }
    }
    // قراءة عدّاد التحديث حتى تُعاد رسم الشارة بعد المزامنة/التصفير.
    val refreshTick = state.refresh
    // فقاعة الإشعارات: كتب جديدة لم تُرَ + إعلانات جديدة لم تُخفَ،
    // مقصوصة على ما ما زال موجوداً فعلاً — حذف الأدمن أو إخفاء الطالب
    // يزيلها فوراً ولا يعلق العدّاد.
    val unseenCount = try {
        val existingBookIds = Catalog.allFiles.map { it.id }.toSet()
        val booksPart = store.unseenNewIds().count { it in existingBookIds }
        val activeAnnIds = com.maktaba.app.data.CloudSync.announcements
            .filter {
                com.maktaba.app.data.Targeting.matches(
                    it.targetStage, it.targetGrade, store.studentStage, store.studentGrade)
            }
            .map { it.id }.toSet()
        val dismissed = store.dismissedAnnouncementIds()
        val annPart = store.unseenAnnouncementIds()
            .count { it in activeAnnIds && it !in dismissed }
        booksPart + annPart
    } catch (_: Throwable) { 0 }
    Scaffold(
        containerColor = Palette.Background,
        topBar = {
            if (!fullScreen) {
                // شريط علوي متناسق: ثلاثة أزرار دائرية بنفس الحجم (52dp)
                // والسطح والحدّ، أيقونات متمركزة على خط واحد — نقاط ثلاث
                // (قائمة) يميناً، شعار المنتصف، قائمة يساراً (RTL).
                Row(
                    modifier = Modifier.fillMaxWidth().background(Palette.Background)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box {
                        TopCircleButton(onClick = { menuOpen = true }) {
                            GlyphIcon(Glyph.MORE, Palette.TextPrimary, 24.dp)
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            offset = DpOffset(x = 0.dp, y = 8.dp),
                            modifier = Modifier.width(268.dp)
                                .shadow(12.dp, RoundedCornerShape(18.dp))
                                .clip(RoundedCornerShape(18.dp))
                                .background(Palette.MenuSurface)
                                .border(1.dp, Palette.MenuBorder, RoundedCornerShape(18.dp)),
                        ) {
                            Column(Modifier.padding(vertical = 6.dp)) {
                                AppMenuItem(Glyph.GRID, "المزيد") {
                                    menuOpen = false; go("more", "المزيد")
                                }
                                HorizontalDivider(
                                    color = Palette.MenuBorder.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                AppMenuItem(Glyph.STORAGE, "التنزيلات وإدارة التخزين") {
                                    menuOpen = false; go("downloads", "التنزيلات")
                                }
                                HorizontalDivider(
                                    color = Palette.MenuBorder.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                AppMenuItem(Glyph.NOTEBOOK, "دفتر الذكاء الاصطناعي") {
                                    menuOpen = false; go("notebook", "الدفتر")
                                }
                                HorizontalDivider(
                                    color = Palette.MenuBorder.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                AppMenuItem(Glyph.EXAM, "امتحان محاكاة كامل بزمن") {
                                    menuOpen = false; go("exam", "الامتحان")
                                }
                                HorizontalDivider(
                                    color = Palette.MenuBorder.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                AppMenuItem(Glyph.TARGET, "وضع التركيز") {
                                    menuOpen = false; go("focus", "وضع التركيز")
                                }
                                HorizontalDivider(
                                    color = Palette.MenuBorder.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                AppMenuItem(Glyph.NOTEBOOK, "بحث شامل في نصوص الكتب") {
                                    menuOpen = false; go("search", "البحث الشامل")
                                }
                                HorizontalDivider(
                                    color = Palette.MenuBorder.copy(alpha = 0.55f),
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                                AppMenuItem(Glyph.STORAGE, "النسخ الاحتياطي السحابي") {
                                    menuOpen = false; go("more", "المزيد")
                                }
                            }
                        }
                    }
                    TopCircleButton(
                        onClick = { go("home", "الرئيسية") },
                        containerColor = Palette.AccentTint,
                    ) { com.maktaba.app.ui.BrandLogo(40.dp) }
                    TopCircleButton(onClick = { go("more", "المزيد") }) {
                        GlyphIcon(Glyph.MENU, Palette.TextPrimary, 24.dp)
                    }
                }
            }
        },
        bottomBar = {
            if (!fullScreen) {
                NavigationBar(containerColor = Palette.Background) {
                    for ((r, label, glyph) in tabs) {
                        val selected = route == r
                        val tint = if (selected) Palette.Accent else Palette.TextSecondary
                        NavigationBarItem(
                            selected = selected,
                            onClick = { go(r, label) },
                            icon = {
                                // شارة عدّاد المحتوى الجديد على تبويب المكتبة.
                                if (r == "library" && unseenCount > 0) {
                                    androidx.compose.material3.BadgedBox(
                                        badge = {
                                            androidx.compose.material3.Badge(
                                                containerColor = Palette.Accent,
                                                contentColor = Color(0xFF06240F),
                                            ) {
                                                Text(
                                                    if (unseenCount > 9) "9+" else unseenCount.toString(),
                                                    fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                                    maxLines = 1, softWrap = false,
                                                )
                                            }
                                        }
                                    ) { GlyphIcon(glyph!!, tint, 24.dp) }
                                } else if (glyph == null) {
                                    Icon(Icons.Filled.Home, contentDescription = label, tint = tint)
                                } else GlyphIcon(glyph, tint, 24.dp)
                            },
                            label = {
                                Text(label, color = tint, fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1, softWrap = false,
                                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = Color.Transparent,
                                selectedIconColor = Palette.Accent,
                                selectedTextColor = Palette.Accent,
                                unselectedIconColor = Palette.TextSecondary,
                                unselectedTextColor = Palette.TextSecondary,
                            ),
                        )
                    }
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "home", modifier = Modifier.fillMaxSize().padding(pad)) {
            composable("home") { HomeScreen(state, nav) }
            composable("library") { LibraryScreen(state, nav) }
            composable("quiz") { QuizScreen(state, nav) }
            composable("plan") { PlanScreen(state, nav, initialTab = 0) }
            composable("flashcards") { PlanScreen(state, nav, initialTab = 1) }
            composable("more") { MoreScreen(state, nav) }
            composable("downloads") { DownloadsScreen(state, nav) }
            composable("notebook") { NotebookScreen(state, nav) }
            composable("qa") { AiWorkspaceScreen(state, nav) }
            composable("exam") { MockExamScreen(state, nav) }
            composable("focus") { FocusScreen(state, nav) }
            composable("search") { SearchScreen(state, nav) }
            composable(
                "reader/{fileId}",
                arguments = listOf(navArgument("fileId") { type = NavType.StringType }),
            ) { entry ->
                ReaderScreen(state, nav, entry.arguments?.getString("fileId") ?: "")
            }
            // مشغّل الصوت/الفيديو وعارض الصور (حسب mimeType في الفهرس).
            composable(
                "media/{fileId}",
                arguments = listOf(navArgument("fileId") { type = NavType.StringType }),
            ) { entry ->
                MediaScreen(state, nav, entry.arguments?.getString("fileId") ?: "")
            }
            composable(
                "image/{fileId}",
                arguments = listOf(navArgument("fileId") { type = NavType.StringType }),
            ) { entry ->
                ImageScreen(state, nav, entry.arguments?.getString("fileId") ?: "")
            }
            // «اختبر نفسك» داخل قسم الصف في المكتبة: صف محدد أو اختيار صف.
            composable("selftest") { SelfTestScreen(state, nav, "") }
            composable(
                "selftest/{grade}",
                arguments = listOf(navArgument("grade") { type = NavType.StringType }),
            ) { entry ->
                SelfTestScreen(state, nav, entry.arguments?.getString("grade") ?: "")
            }
        }
    }
}
