package com.maktaba.app.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.maktaba.app.AppState
import com.maktaba.app.data.Catalog
import com.maktaba.app.data.CloudBackup
import com.maktaba.app.data.FullTextSearch
import com.maktaba.app.data.StudyPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------- بحث شامل في نصوص الكتب ----------------

/**
 * بحث في نص كل الكتب المنزّلة المفهرسة (أوفلاين). الفهرسة تزايدية:
 * كتاباً كتاباً مع تقدم وإلغاء، وكل كتاب يُفهرس مرة واحدة في ذاكرة
 * المساعد الذكي نفسها. النتيجة تفتح القارئ على الصفحة نفسها.
 */
@Composable
fun SearchScreen(state: AppState, nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<FullTextSearch.Hit>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var indexing by remember { mutableStateOf(false) }
    var indexMsg by remember { mutableStateOf<String?>(null) }
    var indexProgress by remember { mutableStateOf(0f) }
    val cancelRef = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val refresh = state.refresh
    val books = remember(refresh) {
        try { FullTextSearch.downloadedBooks(ctx) } catch (_: Throwable) { emptyList() }
    }
    val indexed = remember(refresh, indexing) {
        try { FullTextSearch.indexedCount(ctx, books) } catch (_: Throwable) { 0 }
    }

    fun runSearch() {
        if (query.isBlank() || searching) return
        searching = true
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                try { FullTextSearch.search(ctx, books, query) }
                catch (_: Throwable) { emptyList() }
            }
            hits = res; searched = true; searching = false
            // عدّاد «أكثر المواد بحثاً»: عند البحث الصريح فقط، مواد أول
            // 20 نتيجة (لا نص البحث أبداً)، ودون تكرار داخل الجلسة.
            if (res.isNotEmpty()) {
                try {
                    com.maktaba.app.data.EventTracking.trackSearch(
                        ctx, query, res.take(20).map { it.file.subject })
                } catch (_: Throwable) { }
            }
        }
    }

    fun runIndexing() {
        if (indexing) return
        indexing = true; indexMsg = null; indexProgress = 0f
        cancelRef.set(false)
        scope.launch {
            val todo = withContext(Dispatchers.IO) {
                books.filter { !FullTextSearch.isIndexed(ctx, it.id) }
            }
            var doneBooks = 0
            var okBooks = 0
            for (book in todo) {
                if (cancelRef.get()) break
                val ok = withContext(Dispatchers.IO) {
                    FullTextSearch.indexBook(ctx, book,
                        onPageProgress = { d, t, ocr ->
                            val frac = if (t > 0) d.toFloat() / t else 0f
                            scope.launch {
                                indexProgress = (doneBooks + frac) / todo.size.coerceAtLeast(1)
                                indexMsg = "فهرسة «${book.displayName}»" +
                                    if (ocr) " — قراءة ضوئية صفحة $d من $t" else "…"
                            }
                        },
                        isCancelled = { cancelRef.get() })
                }
                doneBooks++
                if (ok) okBooks++
                indexProgress = doneBooks.toFloat() / todo.size.coerceAtLeast(1)
                indexMsg = "تمت فهرسة $doneBooks من ${todo.size} كتاباً…"
            }
            indexing = false
            indexMsg = when {
                cancelRef.get() -> "توقفت الفهرسة — المفهرس حتى الآن جاهز للبحث، وكمل الباقي متى شئت."
                todo.isEmpty() -> "كل كتبك المنزّلة مفهرسة أصلاً ✓"
                else -> "اكتملت الفهرسة: $okBooks كتاباً جديداً صار قابلاً للبحث ✓"
            }
            state.bump()
            if (query.isNotBlank()) runSearch()
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        SectionTitle("بحث شامل في نصوص الكتب")
        Text(
            "ابحث بكلمة داخل نص كل كتبك المنزّلة — النتيجة توريك الكتاب والصفحة والمقتطف، وتفتح القارئ عليها. يشتغل أوفلاين.",
            fontSize = 13.sp, color = Palette.TextSecondary,
        )
        Text(
            "الكتب المنزّلة: ${books.size} · المفهرسة الجاهزة للبحث: $indexed",
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Palette.Accent,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (books.isEmpty()) {
            Text(
                "لا كتب منزّلة بعد — نزّل كتباً من تبويب «المكتبة» أولاً، وبعدها فهرسها وابحث فيها هنا.",
                color = Palette.TextSecondary, modifier = Modifier.padding(top = 10.dp),
            )
            AppButton("تصفح المكتبة", onClick = { nav.navigate("library") },
                modifier = Modifier.padding(top = 12.dp))
            return@Column
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            label = { Text("كلمة أو عبارة داخل الكتب", maxLines = 1) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 10.dp),
        ) {
            AppButton(
                text = if (searching) "جارٍ البحث…" else "ابحث في النصوص",
                onClick = { runSearch() },
                modifier = Modifier.weight(1f), enabled = !searching,
            )
            if (indexing) {
                AppOutlinedButton("إيقاف الفهرسة", onClick = { cancelRef.set(true) },
                    modifier = Modifier.weight(1f))
            } else if (indexed < books.size) {
                AppOutlinedButton(
                    "فهرسة باقي الكتب (${books.size - indexed})",
                    onClick = { runIndexing() },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (indexing) {
            LinearProgressIndicator(
                progress = indexProgress, color = Palette.Accent,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
        val msg = indexMsg
        if (msg != null) Text(msg, fontSize = 13.sp, color = Palette.TextSecondary,
            modifier = Modifier.padding(top = 8.dp))
        if (searching) CircularProgressIndicator(
            color = Palette.Accent, modifier = Modifier.padding(top = 12.dp))
        if (searched && !searching) {
            Text(
                if (hits.isEmpty())
                    "لا نتائج في الكتب المفهرسة — جرّب كلمة أخرى، أو فهرس باقي الكتب أولاً."
                else "${hits.size} نتيجة",
                color = Palette.TextSecondary, modifier = Modifier.padding(top = 10.dp),
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(top = 6.dp)) {
            items(hits) { hit ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
                        .clickable {
                            try { state.store.setLastPage(hit.file.id, hit.page - 1) }
                            catch (_: Throwable) { }
                            nav.navigate("reader/${hit.file.id}")
                        },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Palette.CardBorder),
                    colors = CardDefaults.cardColors(containerColor = Palette.Card),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                hit.file.displayName, fontWeight = FontWeight.Bold,
                                color = Palette.TextPrimary, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                "صفحة ${hit.page}", color = Palette.Accent,
                                fontWeight = FontWeight.Bold, fontSize = 13.sp,
                                maxLines = 1, softWrap = false,
                            )
                        }
                        Text(
                            "${hit.file.subject} · ${hit.file.grade}",
                            fontSize = 12.sp, color = Palette.TextSecondary,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                        Text(
                            hit.snippet, fontSize = 14.sp, color = Palette.TextPrimary,
                            modifier = Modifier.padding(top = 7.dp),
                        )
                    }
                }
            }
        }
    }
}

// ---------------- الخطة الذكية + التذكير (داخل خطتي) ----------------

@Composable
fun SmartPlanCard(state: AppState) {
    val store = state.store
    val refresh = state.refresh
    val allSubjects = remember(refresh) {
        try {
            Catalog.allFiles.map { it.subject }
                .filter { it.isNotBlank() && it != "جرعات تحفيزية" }
                .distinct()
                .sortedWith(compareBy({ Catalog.subjectRank(it) }, { it }))
        } catch (_: Throwable) { emptyList() }
    }
    var selected by remember(refresh) {
        mutableStateOf(store.planSubjects.toSet())
    }
    var msg by remember { mutableStateOf<String?>(null) }
    val accuracy = remember(refresh) { store.subjectAccuracy() }
    val exam = store.examDate

    Card(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.Cyan.copy(alpha = 0.5f)),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("خطة مذاكرة ذكية 🗓️", fontSize = 16.sp, fontWeight = FontWeight.Bold,
                color = Palette.TextPrimary)
            Text(
                if (exam > 0)
                    "اختر موادك وأولّد لك جلسات يومية حتى الامتحان — المواد الضعيفة (من نتائج اختباراتك) تأخذ جلسات أكثر، وآخر يومين مراجعة وامتحان تجريبي."
                else
                    "اختر موادك وأولّد لك خطة أسبوعين — أو حدّد موعد الامتحان فوق فتتوزع الجلسات حتى يومه. المواد الضعيفة تأخذ جلسات أكثر.",
                fontSize = 13.sp, color = Palette.TextSecondary,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(10.dp))
            // شرائح المواد: صفوف قابلة للتمرير أفقياً، الضعيفة موسومة.
            allSubjects.chunked(4).forEach { rowSubjects ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                        .padding(vertical = 3.dp),
                ) {
                    rowSubjects.forEach { subject ->
                        val acc = accuracy[subject]
                        val label = subject + when {
                            acc == null -> ""
                            acc < 0.6 -> " ⚠"
                            else -> " ${"%.0f".format(acc * 100)}٪"
                        }
                        ChipButton(
                            label,
                            selected = subject in selected,
                            onClick = {
                                selected = if (subject in selected)
                                    selected - subject else selected + subject
                            },
                        )
                    }
                }
            }
            AppButton(
                text = "ولّد خطتي (${selected.size} مادة)",
                onClick = {
                    if (selected.isEmpty()) {
                        msg = "اختر مادة واحدة على الأقل أولاً."
                    } else {
                        val n = StudyPlan.generate(store, selected.toList(), store.examDate)
                        msg = if (n > 0) "تم توليد خطتك: $n جلسة موزعة على الأيام الجاية ✓ مهامك اليدوية زي ما هي."
                            else "تعذّر التوليد — اختر موادك وحاول مرة أخرى."
                        state.bump()
                    }
                },
                modifier = Modifier.padding(top = 12.dp),
            )
            val m = msg
            if (m != null) Text(m, fontSize = 13.sp, color = Palette.Accent,
                modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderCard(state: AppState) {
    val store = state.store
    val ctx = LocalContext.current
    var enabled by remember(state.refresh) { mutableStateOf(store.reminderEnabled) }
    var showTime by remember { mutableStateOf(false) }
    val timeText = "%02d:%02d".format(store.reminderHour, store.reminderMinute)
    val notifLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }

    Card(
        Modifier.fillMaxWidth().padding(top = 10.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.CardBorder),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("تذكير المذاكرة اليومي ⏰", fontWeight = FontWeight.Bold,
                    color = Palette.TextPrimary)
                Text(
                    if (enabled) "إشعار كل يوم الساعة $timeText بمهام خطتك المستحقة"
                    else "إشعار يومي بمهام خطتك في الوقت البتختاره",
                    fontSize = 12.sp, color = Palette.TextSecondary,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (enabled) {
                AppOutlinedButton(timeText, onClick = { showTime = true })
                Spacer(Modifier.width(6.dp))
            }
            Switch(
                checked = enabled,
                onCheckedChange = { on ->
                    enabled = on
                    store.reminderEnabled = on
                    StudyPlan.syncReminder(ctx, store)
                    if (on && android.os.Build.VERSION.SDK_INT >= 33 &&
                        !com.maktaba.app.data.NewContent.hasPermission(ctx)
                    ) {
                        try {
                            notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        } catch (_: Throwable) { }
                    }
                    state.bump()
                },
            )
        }
    }
    if (showTime) {
        val pickerState = rememberTimePickerState(
            initialHour = store.reminderHour,
            initialMinute = store.reminderMinute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTime = false },
            title = { Text("وقت التذكير اليومي") },
            text = { TimePicker(state = pickerState) },
            confirmButton = {
                AppButton("حفظ", onClick = {
                    store.reminderHour = pickerState.hour
                    store.reminderMinute = pickerState.minute
                    StudyPlan.syncReminder(ctx, store)
                    showTime = false
                    state.bump()
                })
            },
            dismissButton = {
                AppTextButton("إلغاء", onClick = { showTime = false },
                    textColor = Palette.TextSecondary)
            },
        )
    }
}

// ---------------- النسخ الاحتياطي السحابي (داخل المزيد) ----------------

@Composable
fun BackupCard(state: AppState) {
    val store = state.store
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var confirmRestore by remember { mutableStateOf(false) }

    fun outcomeText(r: CloudBackup.Result, restore: Boolean): String = when (r.outcome) {
        CloudBackup.Outcome.OK ->
            if (restore) "تمت الاستعادة ✓ تقدمك وبطاقاتك وملاحظاتك وخطتك رجعت زي ما كانت."
            else "تم رفع النسخة الاحتياطية ✓"
        CloudBackup.Outcome.NOT_ENABLED ->
            "النسخ السحابي لسه ما اتفعّل من إدارة التطبيق — جرّب لاحقاً، وتقدمك محفوظ على جهازك زي ما هو."
        CloudBackup.Outcome.NO_BACKUP ->
            "ما لقينا نسخة بهذا المفتاح — تأكد من رمز النسخ، أو ارفع نسخة أولاً من جهازك الأصلي."
        CloudBackup.Outcome.OFFLINE ->
            "لا اتصال حالياً — تأكد من النت وحاول مرة أخرى."
        CloudBackup.Outcome.ERROR ->
            "تعذّرت العملية — حاول مرة أخرى بعد شوية."
    }

    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Palette.CardBorder),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("النسخ الاحتياطي السحابي ☁️", fontSize = 16.sp,
                fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
            Text(
                "احفظ تقدمك وبطاقاتك وملاحظاتك وخطتك ونقاطك في السحابة، " +
                    "واستعدها لو غيّرت تلفونك — بلا حساب. اكتب رمز نسخ من عندك " +
                    "لو عايز الاستعادة على جهاز جديد، واحفظه عندك: بدونه ما في زول يقدر يصل نسختك، ولا نحن.",
                fontSize = 13.sp, color = Palette.TextSecondary,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (store.lastBackupAt > 0) {
                Text(
                    "آخر نسخة من هذا الجهاز: " + SimpleDateFormat(
                        "yyyy-MM-dd HH:mm", Locale.getDefault()
                    ).format(Date(store.lastBackupAt)),
                    fontSize = 12.sp, color = Palette.Accent,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            OutlinedTextField(
                value = code, onValueChange = { code = it },
                label = { Text("رمز النسخ (اختياري — للاستعادة على جهاز جديد)", maxLines = 1) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 12.dp),
            ) {
                AppButton(
                    text = if (busy) "جارٍ…" else "رفع نسخة احتياطية",
                    onClick = {
                        if (!busy) {
                            busy = true; msg = null
                            scope.launch {
                                val r = CloudBackup.save(ctx, store, code)
                                msg = outcomeText(r, restore = false)
                                busy = false; state.bump()
                            }
                        }
                    },
                    modifier = Modifier.weight(1f), enabled = !busy,
                )
                AppOutlinedButton(
                    text = "استعادة نسخة",
                    onClick = { if (!busy) confirmRestore = true },
                    modifier = Modifier.weight(1f), enabled = !busy,
                )
            }
            val m = msg
            if (m != null) Text(
                m, fontSize = 13.sp,
                color = if (m.startsWith("تم")) Palette.Accent else Palette.Error,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("استعادة النسخة الاحتياطية؟") },
            text = {
                Text("الاستعادة حتستبدل تقدمك وبطاقاتك وملاحظاتك وخطتك الحالية بما في النسخة السحابية. متأكد؟")
            },
            confirmButton = {
                AppButton("استعادة", onClick = {
                    confirmRestore = false
                    busy = true; msg = null
                    scope.launch {
                        val r = CloudBackup.restore(ctx, store, code)
                        msg = outcomeText(r, restore = true)
                        busy = false; state.bump()
                    }
                })
            },
            dismissButton = {
                AppTextButton("إلغاء", onClick = { confirmRestore = false },
                    textColor = Palette.TextSecondary)
            },
        )
    }
}
