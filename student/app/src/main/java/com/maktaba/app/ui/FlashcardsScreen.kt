package com.maktaba.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.maktaba.app.AppState
import com.maktaba.app.ai.CloudAi
import com.maktaba.app.ai.GroundedAi
import com.maktaba.app.data.Catalog
import com.maktaba.app.data.Downloader
import com.maktaba.app.data.FlashDeck
import com.maktaba.app.data.Flashcard
import com.maktaba.app.data.epochDayNow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** فترات التكرار المتباعد بالأيام حسب سلسلة النجاح: 1 ← 3 ← 7 ← 14. */
private fun reviewIntervalDays(streak: Int): Long =
    when {
        streak <= 1 -> 1L
        streak == 2 -> 3L
        streak == 3 -> 7L
        else -> 14L
    }

private data class SessionItem(val deckId: String, val card: Flashcard)

/**
 * بطاقات الحفظ: توليد بالذكاء الاصطناعي من كتاب المادة (نفس نمط مولّد
 * الأسئلة: مرحلة/صف/مادة من الفهرس الحقيقي، تنزيل الكتاب أولاً إن لزم،
 * توليد من نصه فقط عبر mode=flashcards)، مجموعات محفوظة أوفلاين،
 * إنشاء يدوي، ومراجعة يومية بتكرار متباعد بسيط وصادق.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlashcardsSection(state: AppState) {
    val store = state.store
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val refresh = state.refresh
    val decks = remember(refresh) { store.cardDecks() }
    val due = remember(refresh) { store.dueCards() }

    var sessionTitle by remember { mutableStateOf<String?>(null) }
    var sessionItems by remember { mutableStateOf<List<SessionItem>>(emptyList()) }

    // ---- منتقي التوليد (نفس نمط مولّد الأسئلة) ----
    val stageData = remember(refresh) {
        try {
            val hidden = store.hiddenIds()
            Catalog.stages.mapNotNull { stage ->
                val grades = stage.grades.mapNotNull { grade ->
                    val books = textbooksOf(grade.files, hidden)
                    if (books.isEmpty()) null else grade.name to books
                }
                if (grades.isEmpty()) null else stage.name to grades
            }
        } catch (_: Throwable) { emptyList() }
    }
    var stageName by remember { mutableStateOf(stageData.lastOrNull()?.first ?: "") }
    val grades = stageData.firstOrNull { it.first == stageName }?.second ?: emptyList()
    var gradeName by remember { mutableStateOf(grades.lastOrNull()?.first ?: "") }
    val gradeBooks = grades.firstOrNull { it.first == gradeName }?.second ?: emptyList()
    val subjects = remember(gradeBooks) {
        gradeBooks.groupBy { cleanSubject(it) }.entries
            .sortedBy { it.key }.map { it.key to it.value }
    }
    var subject by remember { mutableStateOf(subjects.firstOrNull()?.first ?: "") }
    val subjectBooks = subjects.firstOrNull { it.first == subject }?.second ?: emptyList()
    var bookId by remember { mutableStateOf(subjectBooks.firstOrNull()?.id ?: "") }
    val book = subjectBooks.firstOrNull { it.id == bookId } ?: subjectBooks.firstOrNull()

    var count by remember { mutableStateOf(20) }
    var busy by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf("") }
    var dlProgress by remember { mutableStateOf<Float?>(null) }
    var ocrProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var seed by remember { mutableStateOf(0) }
    val cancelFlag = remember { AtomicBoolean(false) }
    var job by remember { mutableStateOf<Job?>(null) }

    // ---- إنشاء يدوي ----
    var manualName by remember { mutableStateOf("") }
    var manualSubject by remember { mutableStateOf("") }
    var manualGrade by remember { mutableStateOf("") }
    var editDeckId by remember { mutableStateOf<String?>(null) }
    var manualFront by remember { mutableStateOf("") }
    var manualBack by remember { mutableStateOf("") }
    var manualCards by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var manualMsg by remember { mutableStateOf<String?>(null) }

    fun errorText(kind: String?): String =
        CloudAi.errorMessage(kind) + " مجموعاتك المحفوظة تحت تشتغل بدون نت."

    fun generate() {
        val target = book ?: run { error = "اختر مرحلة وصفاً ومادة لها كتاب أولاً."; return }
        if (busy) return
        busy = true; error = null
        dlProgress = null; ocrProgress = null
        cancelFlag.set(false)
        val useSeed = seed
        job = scope.launch(Dispatchers.IO) {
            try {
                if (!Downloader.isDownloaded(ctx, target.id)) {
                    withContext(Dispatchers.Main) {
                        phase = "جارٍ تنزيل الكتاب (${Catalog.formatSize(target.size)})…"
                    }
                    val r = Downloader.download(ctx, target) { p ->
                        scope.launch(Dispatchers.Main) { dlProgress = p }
                    }
                    if (r.isFailure) {
                        withContext(Dispatchers.Main) {
                            error = r.exceptionOrNull()?.message
                                ?: "تعذّر تنزيل الكتاب — تأكد من الاتصال وجرّب تاني."
                            busy = false; phase = ""; dlProgress = null
                        }
                        return@launch
                    }
                    withContext(Dispatchers.Main) { dlProgress = null; state.bump() }
                }
                withContext(Dispatchers.Main) { phase = "جارٍ قراءة نص الكتاب…" }
                val pages = GroundedAi.extract(
                    ctx, target, Downloader.localFile(ctx, target.id),
                    onProgress = { done, total, _ ->
                        scope.launch(Dispatchers.Main) { ocrProgress = done to total }
                    },
                    isCancelled = { cancelFlag.get() },
                )
                if (cancelFlag.get()) {
                    withContext(Dispatchers.Main) {
                        error = "أُلغي التوليد. ما اكتملت قراءة الكتاب — جرّب تاني وقت ما تكون جاهز."
                        busy = false; phase = ""; ocrProgress = null
                    }
                    return@launch
                }
                val excerpt = CloudAi.buildExcerpt(
                    listOf(GroundedAi.SourceDoc(target, pages)), query = null, seed = useSeed,
                )
                if (excerpt.isBlank()) {
                    withContext(Dispatchers.Main) {
                        error = "تعذّر قراءة نص هذا الكتاب (قد يكون صوراً ممسوحة غير واضحة) — " +
                            "جرّب كتاباً آخر. ما ولّدنا بطاقات من خارج الكتاب."
                        busy = false; phase = ""; ocrProgress = null
                    }
                    return@launch
                }
                withContext(Dispatchers.Main) {
                    phase = "جارٍ توليد البطاقات بالذكاء الاصطناعي…"; ocrProgress = null
                }
                val outcome = CloudAi.callFlashcards(
                    ctx, excerpt,
                    bookTitle = target.name, subject = subject, grade = gradeName,
                    count = count,
                )
                withContext(Dispatchers.Main) {
                    busy = false; phase = ""
                    if (outcome.cards.isEmpty()) {
                        error = errorText(outcome.errorKind)
                    } else {
                        val now = System.currentTimeMillis()
                        val deck = FlashDeck(
                            id = "deck-$now",
                            name = "بطاقات $subject — $gradeName",
                            grade = gradeName, subject = subject,
                            bookName = target.name, origin = "ai", date = now,
                            cards = outcome.cards.mapIndexed { i, (f, b) ->
                                Flashcard(id = "deck-$now-$i", front = f, back = b)
                            },
                        )
                        store.saveCardDeck(deck)
                        store.recordActivityToday()
                        seed = useSeed + 1
                        sessionTitle = deck.name
                        sessionItems = deck.cards.map { SessionItem(deck.id, it) }
                        state.bump()
                    }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    if (!cancelFlag.get()) {
                        error = "تعذّر التوليد: ${t.message ?: t.javaClass.simpleName} — جرّب تاني."
                    }
                    busy = false; phase = ""; dlProgress = null; ocrProgress = null
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // ---- جلسة الدراسة (تأخذ الشاشة عند فتحها) ----
        val title = sessionTitle
        if (title != null && sessionItems.isNotEmpty()) {
            StudySession(
                state = state,
                title = title,
                initial = sessionItems,
                onClose = { sessionTitle = null; sessionItems = emptyList(); state.bump() },
            )
            return@Column
        }

        val editing = decks.firstOrNull { it.id == editDeckId }
        if (editing != null) {
            DeckEditor(
                state = state,
                deck = editing,
                onClose = { editDeckId = null; state.bump() },
                onStudy = {
                    sessionTitle = editing.name
                    sessionItems = editing.cards.map { SessionItem(editing.id, it) }
                    editDeckId = null
                },
            )
            return@Column
        }

        SectionTitle("بطاقات الحفظ")
        Text(
            "بطاقات من كتابك الدراسي نفسه، ومراجعة يومية بتكرار متباعد: البطاقة العرفتها تبتعد، واللسه ترجع ليك قريب.",
            fontSize = 13.sp, color = Palette.TextSecondary,
        )

        // ---- مراجعة اليوم ----
        Card(
            Modifier.fillMaxWidth().padding(top = 12.dp).clickable(enabled = due.isNotEmpty()) {
                sessionTitle = "مراجعة اليوم"
                sessionItems = due.map { (d, c) -> SessionItem(d.id, c) }.shuffled()
            },
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, if (due.isNotEmpty()) Palette.Accent else Palette.CardBorder),
            colors = CardDefaults.cardColors(containerColor = Palette.Card),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Box(
                    Modifier.size(48.dp).clip(RoundedCornerShape(13.dp))
                        .background(Palette.AccentTint),
                    contentAlignment = Alignment.Center,
                ) { GlyphIcon(Glyph.CALENDAR, Palette.Accent, 26.dp) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("مراجعة اليوم", fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (due.isEmpty()) "لا بطاقات مستحقة اليوم — أحسنت، ارجع بكرة"
                        else "${due.size} بطاقة مستحقة للمراجعة من كل مجموعاتك",
                        fontSize = 12.sp, color = Palette.TextSecondary,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                if (due.isNotEmpty()) {
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp)).background(Palette.Accent)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text("${due.size}", color = Palette.OnAccent, fontWeight = FontWeight.Bold,
                            fontSize = 13.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        // ---- أنشئ مجموعة بنفسك (المستخدم يحدد بطاقاته) ----
        SectionTitle("أنشئ مجموعة بنفسك")
        Text("بطاقاتك على ذوقك: اختر أي حاجة بتناسبك واكتبها بنفسك، وتقدر تعدّلها في أي وقت.",
            fontSize = 13.sp, color = Palette.TextSecondary, modifier = Modifier.padding(bottom = 8.dp))
        OutlinedTextField(
            value = manualName, onValueChange = { manualName = it },
            label = { Text("اسم المجموعة (مثال: مصطلحات الكيمياء)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedTextField(
                value = manualSubject, onValueChange = { manualSubject = it },
                label = { Text("المادة (اختياري)", maxLines = 1) }, singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = manualGrade, onValueChange = { manualGrade = it },
                label = { Text("الصف (اختياري)", maxLines = 1) }, singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedTextField(
            value = manualFront, onValueChange = { manualFront = it },
            label = { Text("وجه البطاقة (سؤال أو مصطلح)") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        OutlinedTextField(
            value = manualBack, onValueChange = { manualBack = it },
            label = { Text("ظهر البطاقة (الإجابة أو التعريف)") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 10.dp),
        ) {
            AppOutlinedButton("أضف بطاقة", onClick = {
                if (manualFront.isNotBlank() && manualBack.isNotBlank()) {
                    manualCards = manualCards + (manualFront.trim() to manualBack.trim())
                    manualFront = ""; manualBack = ""; manualMsg = null
                } else {
                    manualMsg = "اكتب وجه البطاقة وظهرها أولاً."
                }
            }, modifier = Modifier.weight(1f))
            AppButton(
                text = "احفظ المجموعة (${manualCards.size})",
                onClick = {
                    if (manualCards.isEmpty()) {
                        manualMsg = "أضف بطاقة واحدة على الأقل قبل الحفظ."
                    } else {
                        val now = System.currentTimeMillis()
                        store.saveCardDeck(FlashDeck(
                            id = "deck-$now",
                            name = manualName.trim().ifBlank { "مجموعتي" },
                            grade = manualGrade.trim(), subject = manualSubject.trim(),
                            origin = "manual", date = now,
                            cards = manualCards.mapIndexed { i, (f, b) ->
                                Flashcard(id = "deck-$now-$i", front = f, back = b)
                            },
                        ))
                        manualCards = emptyList(); manualName = ""; manualSubject = ""; manualGrade = ""
                        manualMsg = "حُفظت المجموعة — تلقاها في «مجموعاتي» فوق."
                        state.bump()
                    }
                },
                modifier = Modifier.weight(1.2f),
            )
        }
        if (manualCards.isNotEmpty()) {
            Text(
                "بطاقات بانتظار الحفظ: " + manualCards.joinToString("، ") { it.first },
                fontSize = 12.sp, color = Palette.TextSecondary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        val mm = manualMsg
        if (mm != null) {
            Text(mm, fontSize = 13.sp, color = Palette.Accent, modifier = Modifier.padding(top = 8.dp))
        }

        // ---- التوليد بالذكاء الاصطناعي ----
        SectionTitle("ولّد بطاقات بالذكاء الاصطناعي")
        if (stageData.isEmpty()) {
            Text("الفهرس فارغ حالياً — لا كتب لعرضها.", color = Palette.TextSecondary)
        } else {
            BookPickerButtons(stageData, { cleanSubject(it) }) { st, gr, sub, bk ->
                stageName = st; gradeName = gr; subject = sub
                bookId = bk?.id ?: ""; error = null
            }
            val target = book
            if (target != null) {
                val downloaded = try { Downloader.isDownloaded(ctx, target.id) } catch (_: Throwable) { false }
                Card(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Palette.CardBorder),
                    colors = CardDefaults.cardColors(containerColor = Palette.Card),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(RoundedCornerShape(13.dp))
                                .background(Palette.AccentTint),
                            contentAlignment = Alignment.Center,
                        ) { GlyphIcon(Glyph.DOC, Palette.Accent, 26.dp) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(target.name, fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${target.grade} · ${target.category} · ${Catalog.formatSize(target.size)}" +
                                    if (downloaded) " · منزّل على جهازك" else " · غير منزّل بعد",
                                fontSize = 12.sp, color = Palette.TextSecondary,
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 3.dp),
                            )
                        }
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()),
                ) {
                    Text("عدد البطاقات:", fontWeight = FontWeight.Bold, fontSize = 13.sp,
                        maxLines = 1, softWrap = false)
                    listOf(10, 20, 30).forEach { n ->
                        ChipButton("$n", selected = count == n, onClick = { count = n })
                    }
                }
                if (busy) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 14.dp),
                    ) {
                        CircularProgressIndicator(color = Palette.Accent, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(phase, fontSize = 13.sp, color = Palette.TextSecondary,
                            modifier = Modifier.weight(1f))
                        AppOutlinedButton("إلغاء", onClick = {
                            cancelFlag.set(true); job?.cancel()
                            busy = false; phase = ""; dlProgress = null; ocrProgress = null
                        })
                    }
                    val dp = dlProgress
                    if (dp != null) {
                        GradientProgress(progress = dp.coerceIn(0f, 1f), modifier = Modifier.padding(top = 8.dp))
                    }
                    val op = ocrProgress
                    if (op != null && op.second > 0) {
                        Text("قراءة ضوئية: صفحة ${op.first} من ${op.second}",
                            fontSize = 12.sp, color = Palette.TextSecondary,
                            modifier = Modifier.padding(top = 6.dp))
                        GradientProgress(progress = (op.first.toFloat() / op.second).coerceIn(0f, 1f), modifier = Modifier.padding(top = 6.dp))
                    }
                } else {
                    AppButton(
                        text = if (downloaded) "ولّد البطاقات بالذكاء الاصطناعي"
                        else "نزّل الكتاب وولّد (${Catalog.formatSize(target.size)})",
                        onClick = { generate() },
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    )
                }
            }
        }
        val err = error
        if (err != null) {
            Text(err, color = Palette.Error, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            if (!busy) {
                AppOutlinedButton("حاول تاني", onClick = { generate() },
                    modifier = Modifier.padding(top = 8.dp))
            }
        }

        // ---- مجموعاتي ----
        SectionTitle("مجموعاتي")
        if (decks.isEmpty()) {
            Text("لا مجموعات بعد — أنشئ مجموعتك بنفسك فوق، أو ولّد واحدة بالذكاء الاصطناعي من كتابك.",
                fontSize = 13.sp, color = Palette.TextSecondary)
        }
        val today = epochDayNow()
        decks.forEach { deck ->
            val dueInDeck = deck.cards.count { it.dueDay <= today }
            Card(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable {
                    sessionTitle = deck.name
                    sessionItems = deck.cards.map { SessionItem(deck.id, it) }
                },
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, Palette.CardBorder),
                colors = CardDefaults.cardColors(containerColor = Palette.Card),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Box(
                        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                            .background(Palette.AccentTint),
                        contentAlignment = Alignment.Center,
                    ) { GlyphIcon(Glyph.LAYERS, Palette.Accent, 24.dp) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(deck.name, fontWeight = FontWeight.Bold, color = Palette.TextPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            buildString {
                                append("${deck.cards.size} بطاقة")
                                if (dueInDeck > 0) append(" · $dueInDeck مستحقة اليوم")
                                when (deck.origin) {
                                    "ai" -> append(" · بالذكاء الاصطناعي")
                                    else -> append(" · من إنشائك")
                                }
                                if (deck.date > 0) append(
                                    " · " + SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
                                        .format(Date(deck.date))
                                )
                            },
                            fontSize = 12.sp, color = Palette.TextSecondary,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    AppTextButton("تعديل", onClick = { editDeckId = deck.id })
                    IconButton(onClick = { store.deleteCardDeck(deck.id); state.bump() }) {
                        Icon(Icons.Filled.Delete, contentDescription = "حذف المجموعة", tint = Palette.Error)
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

/** جلسة دراسة: قلب البطاقة، «عرفتها»/«لسه»، تقدم، خلط وإعادة. */
@Composable
private fun StudySession(
    state: AppState,
    title: String,
    initial: List<SessionItem>,
    onClose: () -> Unit,
) {
    val store = state.store
    var queue by remember { mutableStateOf(initial) }
    var index by remember { mutableStateOf(0) }
    var flipped by remember { mutableStateOf(false) }
    var knownCount by remember { mutableStateOf(0) }
    var gradedCount by remember { mutableStateOf(0) }
    var requeues by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    val total = initial.size
    val item = queue.getOrNull(index)
    val finished = item == null

    fun grade(known: Boolean) {
        val current = item ?: return
        val today = epochDayNow()
        val updated = if (known) {
            val streak = current.card.streak + 1
            current.card.copy(streak = streak, dueDay = today + reviewIntervalDays(streak))
        } else {
            current.card.copy(streak = 0, dueDay = today + 1)
        }
        store.updateCard(current.deckId, updated)
        store.recordActivityToday()
        gradedCount++
        if (known) {
            knownCount++
            queue = queue.toMutableList().also { it[index] = SessionItem(current.deckId, updated) }
            index++
        } else {
            // ترجع في نفس الجلسة (مرتين كحد أقصى) وغداً في مراجعة اليوم.
            val times = requeues[current.card.id] ?: 0
            if (times < 2) {
                requeues = requeues + (current.card.id to times + 1)
                queue = queue.toMutableList().also {
                    it[index] = SessionItem(current.deckId, updated)
                    it.add(SessionItem(current.deckId, updated))
                }
            } else {
                queue = queue.toMutableList().also { it[index] = SessionItem(current.deckId, updated) }
            }
            index++
        }
        flipped = false
    }

    SectionTitle(title)
    if (finished) {
        Card(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, Palette.Accent),
            colors = CardDefaults.cardColors(containerColor = Palette.Card),
        ) {
            Column(
                Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("خلصت الجلسة 🎉", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = Palette.TextPrimary)
                Text(
                    "عرفت $knownCount من $total بطاقة. البطاقات العرفتها حترجع بعد أيام، واللسه حتلقاها في مراجعة بكرة.",
                    fontSize = 13.sp, color = Palette.TextSecondary, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 14.dp),
        ) {
            AppButton("إعادة الجلسة", onClick = {
                // إعادة بنفس البطاقات (حالتها المحفوظة لا تتغير إلا بالتقييم).
                val fresh = store.cardDecks()
                queue = initial.map { itm ->
                    val card = fresh.firstOrNull { it.id == itm.deckId }
                        ?.cards?.firstOrNull { it.id == itm.card.id } ?: itm.card
                    SessionItem(itm.deckId, card)
                }
                index = 0; flipped = false; knownCount = 0; gradedCount = 0
                requeues = emptyMap()
            }, modifier = Modifier.weight(1f))
            AppOutlinedButton("رجوع للبطاقات", onClick = onClose, modifier = Modifier.weight(1f))
        }
        return
    }

    val current = item!!
    Text(
        "بطاقة ${minOf(index + 1, queue.size)} من ${queue.size} · عرفت $knownCount",
        fontSize = 13.sp, color = Palette.TextSecondary, fontWeight = FontWeight.SemiBold,
    )
    GradientProgress(progress = if (queue.isEmpty()) 0f else (index.toFloat() / queue.size).coerceIn(0f, 1f), modifier = Modifier.padding(top = 8.dp))

    val rotation by animateFloatAsState(
        targetValue = if (flipped) 180f else 0f,
        animationSpec = tween(durationMillis = 350),
        label = "cardFlip",
    )
    val showBack = rotation > 90f
    Card(
        Modifier.fillMaxWidth().height(240.dp).padding(top = 16.dp)
            .graphicsLayer {
                rotationY = rotation
                cameraDistance = 12f * density
            }
            .clickable { flipped = !flipped },
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, if (showBack) Palette.Accent else Palette.CardBorder),
        colors = CardDefaults.cardColors(
            containerColor = if (showBack) Palette.AccentTint else Palette.Card,
        ),
    ) {
        Box(
            Modifier.fillMaxSize().padding(20.dp)
                .graphicsLayer { if (showBack) rotationY = 180f },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (showBack) "الإجابة" else "السؤال",
                    fontSize = 12.sp, color = Palette.Accent, fontWeight = FontWeight.Bold,
                )
                Text(
                    if (showBack) current.card.back else current.card.front,
                    fontSize = 19.sp, fontWeight = FontWeight.Bold,
                    color = Palette.TextPrimary, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 10.dp),
                )
                Text(
                    if (showBack) "قيّم نفسك تحت" else "اضغط على البطاقة لقلبها",
                    fontSize = 12.sp, color = Palette.TextSecondary,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
        }
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 16.dp),
    ) {
        AppButton("عرفتها ✓", onClick = { grade(true) }, modifier = Modifier.weight(1f))
        AppOutlinedButton("لسه", onClick = { grade(false) }, modifier = Modifier.weight(1f))
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 10.dp),
    ) {
        AppTextButton("خلط البطاقات", onClick = {
            val rest = queue.drop(index).shuffled()
            queue = queue.take(index) + rest
            flipped = false
        }, modifier = Modifier.weight(1f))
        AppTextButton("إنهاء الجلسة", onClick = onClose, modifier = Modifier.weight(1f))
    }
    Spacer(Modifier.height(16.dp))
}

/** محرر مجموعة: إعادة تسمية، مادة/صف، إضافة وتعديل وحذف البطاقات. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeckEditor(
    state: AppState,
    deck: FlashDeck,
    onClose: () -> Unit,
    onStudy: () -> Unit,
) {
    val store = state.store
    var name by remember(deck.id) { mutableStateOf(deck.name) }
    var subject by remember(deck.id) { mutableStateOf(deck.subject) }
    var grade by remember(deck.id) { mutableStateOf(deck.grade) }
    var editCardId by remember { mutableStateOf<String?>(null) }
    var editFront by remember { mutableStateOf("") }
    var editBack by remember { mutableStateOf("") }
    var newFront by remember { mutableStateOf("") }
    var newBack by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }

    SectionTitle("تعديل المجموعة")
    OutlinedTextField(
        value = name, onValueChange = { name = it },
        label = { Text("اسم المجموعة") }, singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
        OutlinedTextField(
            value = subject, onValueChange = { subject = it },
            label = { Text("المادة (اختياري)", maxLines = 1) }, singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = grade, onValueChange = { grade = it },
            label = { Text("الصف (اختياري)", maxLines = 1) }, singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
        AppButton("احفظ الاسم", onClick = {
            store.renameDeck(deck.id, name.trim(), subject.trim(), grade.trim())
            msg = "حُفظت بيانات المجموعة."
            state.bump()
        }, modifier = Modifier.weight(1f))
        AppOutlinedButton("ادرس المجموعة", onClick = onStudy, modifier = Modifier.weight(1f))
        AppTextButton("رجوع", onClick = onClose, modifier = Modifier.weight(0.7f))
    }
    val m = msg
    if (m != null) Text(m, color = Palette.Accent, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))

    SectionTitle("بطاقات المجموعة (${deck.cards.size})")
    deck.cards.forEach { card ->
        Card(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Palette.CardBorder),
            colors = CardDefaults.cardColors(containerColor = Palette.Card),
        ) {
            Column(Modifier.padding(14.dp)) {
                if (editCardId == card.id) {
                    OutlinedTextField(
                        value = editFront, onValueChange = { editFront = it },
                        label = { Text("وجه البطاقة") }, modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = editBack, onValueChange = { editBack = it },
                        label = { Text("ظهر البطاقة") },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 10.dp),
                    ) {
                        AppButton("احفظ البطاقة", onClick = {
                            if (editFront.isNotBlank() && editBack.isNotBlank()) {
                                store.updateCard(
                                    deck.id,
                                    card.copy(front = editFront.trim(), back = editBack.trim()),
                                )
                                editCardId = null
                                state.bump()
                            }
                        }, modifier = Modifier.weight(1f))
                        AppOutlinedButton("إلغاء", onClick = { editCardId = null },
                            modifier = Modifier.weight(1f))
                    }
                } else {
                    Text(card.front, fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                    Text(card.back, fontSize = 13.sp, color = Palette.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        AppTextButton("تعديل", onClick = {
                            editCardId = card.id; editFront = card.front; editBack = card.back
                        })
                        AppTextButton("حذف", onClick = {
                            store.deleteCard(deck.id, card.id)
                            state.bump()
                        })
                    }
                }
            }
        }
    }

    SectionTitle("أضف بطاقة جديدة")
    OutlinedTextField(
        value = newFront, onValueChange = { newFront = it },
        label = { Text("وجه البطاقة (سؤال أو مصطلح)") }, modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = newBack, onValueChange = { newBack = it },
        label = { Text("ظهر البطاقة (الإجابة أو التعريف)") },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    )
    AppButton("أضف البطاقة للمجموعة", onClick = {
        if (newFront.isNotBlank() && newBack.isNotBlank()) {
            store.addCardToDeck(
                deck.id,
                Flashcard(
                    id = "card-${System.currentTimeMillis()}",
                    front = newFront.trim(), back = newBack.trim(),
                ),
            )
            newFront = ""; newBack = ""
            state.bump()
        } else {
            msg = "اكتب وجه البطاقة وظهرها أولاً."
        }
    }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
    Spacer(Modifier.height(16.dp))
}
