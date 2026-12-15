package com.maktaba.app.ui

import android.content.Intent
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.maktaba.app.AppState
import com.maktaba.app.ai.CloudAi
import com.maktaba.app.ai.GroundedAi
import com.maktaba.app.ai.WorkspaceAi
import com.maktaba.app.data.AiChat
import com.maktaba.app.data.AiChatMessage
import com.maktaba.app.data.AiNote
import com.maktaba.app.data.Catalog
import com.maktaba.app.data.CloudSync
import com.maktaba.app.data.Downloader
import com.maktaba.app.data.FlashDeck
import com.maktaba.app.data.Flashcard
import com.maktaba.app.data.LibFile
import com.maktaba.app.data.Question
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * «المساعد الذكي» — مساحة عمل ذكاء اصطناعي على نمط NotebookLM:
 * الطالب يختار مصادره (كتب منزّلة أو من الفهرس)، يكتب تعليماته لأسلوب
 * الإجابة، يحادث مصادره بإجابات مستشهد بها [الكتاب — صفحة N]، ويولّد
 * من الاستوديو ملخصات وأدلة مذاكرة وخرائط ذهنية وأسئلة وبطاقات، ويحفظ
 * النتائج في ملاحظاته. «سؤال وجواب» بين الطلاب بقي قسماً داخل التبويب.
 */
private const val MAX_SOURCES = 5

private val BUILT_IN_PRESETS = listOf(
    "اشرح بالدارجي السوداني وبأمثلة من الحياة اليومية",
    "ركّز على ما يأتي في الامتحان واذكر صيغ الأسئلة المحتملة",
    "إجابات قصيرة ومباشرة في نقاط",
    "اشرح خطوة بخطوة كأني أقرأ الدرس أول مرة",
    "بالفصحى البسيطة مع تعريف كل مصطلح جديد",
)

private fun fmtDate(millis: Long): String =
    SimpleDateFormat("yyyy/MM/dd", Locale.US).format(Date(millis))

@Composable
fun AiWorkspaceScreen(state: AppState, nav: NavController) {
    val ctx = LocalContext.current
    val store = state.store
    val scope = rememberCoroutineScope()

    var section by remember { mutableStateOf("chat") } // chat|studio|notes|qa
    var showSources by remember { mutableStateOf(false) }
    var showInstructions by remember { mutableStateOf(false) }
    var showChats by remember { mutableStateOf(false) }

    // المصادر المحددة محفوظة في المخزن (نفس اختيار دفتر الذكاء).
    val refreshTick = state.refresh
    val downloaded = remember(refreshTick) {
        Catalog.allFiles.filter { it.isPdf && Downloader.isDownloaded(ctx, it.id) && it.id !in store.hiddenIds() }
    }
    val selectedIds = store.sourceIds()
    val selectedFiles = downloaded.filter { it.id in selectedIds }.take(MAX_SOURCES)
    val instructions = store.aiInstructions

    // نصوص المصادر المستخرجة تُحفظ في الذاكرة طوال الجلسة.
    val docsCache = remember { mutableMapOf<String, GroundedAi.SourceDoc>() }
    var busy by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf("") }
    val cancelFlag = remember { AtomicBoolean(false) }
    var runJob by remember { mutableStateOf<Job?>(null) }

    suspend fun loadDocs(): List<GroundedAi.SourceDoc> = withContext(Dispatchers.IO) {
        selectedFiles.map { f ->
            docsCache[f.id] ?: GroundedAi.SourceDoc(
                f,
                GroundedAi.extract(
                    ctx, f, Downloader.localFile(ctx, f.id),
                    onProgress = { done, total, _ ->
                        scope.launch(Dispatchers.Main) {
                            phase = "قراءة ضوئية لـ«${f.name}»: صفحة $done من $total…"
                        }
                    },
                    isCancelled = { cancelFlag.get() },
                ),
            ).also { docsCache[f.id] = it }
        }.filter { d -> d.pages.any { it.text.isNotBlank() } }
    }

    fun shareText(title: String, body: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, "$title\n\n$body")
            }
            ctx.startActivity(Intent.createChooser(intent, "مشاركة"))
        } catch (_: Throwable) {
            Toast.makeText(ctx, "تعذّرت المشاركة", Toast.LENGTH_SHORT).show()
        }
    }

    fun saveNote(title: String, body: String, kind: String) {
        store.saveAiNote(
            AiNote(
                id = "note-${System.currentTimeMillis()}",
                title = title.ifBlank { "ملاحظة" },
                body = body,
                date = System.currentTimeMillis(),
                sources = selectedFiles.joinToString("، ") { it.name },
                kind = kind,
            )
        )
        state.bump()
        Toast.makeText(ctx, "حُفظت في ملاحظاتي", Toast.LENGTH_SHORT).show()
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        // ---- الترويسة: المصادر + التعليمات ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("المساعد الذكي", fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = Palette.TextPrimary, maxLines = 1, softWrap = false)
                Text("حادث كتبك وولّد منها — بتعليماتك أنت", fontSize = 12.sp,
                    color = Palette.TextSecondary, maxLines = 1, softWrap = false,
                    overflow = TextOverflow.Ellipsis)
            }
            AppOutlinedButton("المصادر (${selectedFiles.size})", onClick = { showSources = true })
            Spacer(Modifier.width(8.dp))
            AppOutlinedButton(
                if (instructions.isBlank()) "تعليماتي" else "تعليماتي ●",
                onClick = { showInstructions = true },
            )
        }

        if (selectedFiles.isEmpty()) {
            Card(
                Modifier.fillMaxWidth().padding(top = 10.dp),
                colors = CardDefaults.cardColors(containerColor = Palette.AccentTint),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("ابدأ باختيار مصادرك", fontWeight = FontWeight.Bold,
                        color = Palette.TextPrimary)
                    Text(
                        "اختر كتاباً أو أكثر من كتبك المنزّلة (أو نزّل من المكتبة)، " +
                            "وسيجيب المساعد من نصها فقط مع ذكر الكتاب والصفحة.",
                        fontSize = 13.sp, color = Palette.TextSecondary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    AppButton("اختر مصادرك", onClick = { showSources = true },
                        modifier = Modifier.padding(top = 10.dp))
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (f in selectedFiles) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(Palette.AccentTint)
                            .border(1.dp, Palette.MenuBorder, RoundedCornerShape(50))
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        GlyphIcon(Glyph.BOOK, Palette.Accent, 16.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(f.name, fontSize = 12.sp, color = Palette.TextPrimary,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(150.dp))
                        Text(" ✕", fontSize = 13.sp, color = Palette.TextSecondary,
                            modifier = Modifier.clickable {
                                store.setSource(f.id, false); state.bump()
                            }.padding(horizontal = 4.dp))
                    }
                }
            }
        }

        // ---- أقسام التبويب ----
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChipButton("المحادثة", section == "chat", { section = "chat" })
            ChipButton("الاستوديو", section == "studio", { section = "studio" })
            ChipButton("ملاحظاتي", section == "notes", { section = "notes" })
            ChipButton("سؤال وجواب", section == "qa", { section = "qa" })
        }

        if (busy) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            ) {
                CircularProgressIndicator(
                    Modifier.size(20.dp), color = Palette.Accent, strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(10.dp))
                Text(phase.ifBlank { "جاري العمل…" }, fontSize = 13.sp,
                    color = Palette.TextSecondary, modifier = Modifier.weight(1f),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                AppTextButton("إلغاء", onClick = {
                    cancelFlag.set(true); runJob?.cancel(); busy = false; phase = ""
                })
            }
        }

        Box(Modifier.fillMaxSize().padding(top = 6.dp)) {
            when (section) {
                "studio" -> StudioSection(
                    state = state,
                    selectedFiles = selectedFiles,
                    instructions = instructions,
                    busy = busy,
                    setBusy = { b, p -> busy = b; phase = p },
                    loadDocs = { loadDocs() },
                    cancelFlag = cancelFlag,
                    setJob = { runJob = it },
                    onSaveNote = { t, b, k -> saveNote(t, b, k) },
                    onShare = { t, b -> shareText(t, b) },
                    onPickSources = { showSources = true },
                )
                "notes" -> NotesSection(
                    state = state,
                    onShare = { t, b -> shareText(t, b) },
                )
                "qa" -> QaScreen(state, nav)
                else -> ChatSection(
                    state = state,
                    selectedFiles = selectedFiles,
                    instructions = instructions,
                    busy = busy,
                    setBusy = { b, p -> busy = b; phase = p },
                    loadDocs = { loadDocs() },
                    cancelFlag = cancelFlag,
                    setJob = { runJob = it },
                    onSaveNote = { t, b, k -> saveNote(t, b, k) },
                    onShare = { t, b -> shareText(t, b) },
                    onPickSources = { showSources = true },
                    showChats = showChats,
                    setShowChats = { showChats = it },
                )
            }
        }
    }

    if (showSources) {
        SourcesDialog(
            state = state,
            downloaded = downloaded,
            onDismiss = { showSources = false },
        )
    }
    if (showInstructions) {
        InstructionsDialog(state = state, onDismiss = { showInstructions = false })
    }
}

// ---------------- حوار المصادر ----------------

@Composable
private fun SourcesDialog(
    state: AppState,
    downloaded: List<LibFile>,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val store = state.store
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var downloadingId by remember { mutableStateOf<String?>(null) }
    var downloadProgress by remember { mutableStateOf(0f) }
    var message by remember { mutableStateOf("") }
    // تصفح بالأزرار: المراحل ← الصفوف ← المواد ← الكتب
    var browseLevel by remember { mutableStateOf(0) }
    var browseStage by remember { mutableStateOf("") }
    var browseGrade by remember { mutableStateOf("") }
    var browseSubject by remember { mutableStateOf("") }
    val selectedIds = store.sourceIds()

    val shownDownloaded = downloaded.filter {
        query.isBlank() || it.name.contains(query, ignoreCase = true) ||
            it.grade.contains(query) || it.subject.contains(query, ignoreCase = true)
    }
    val catalogMatches = remember(query, state.refresh, browseLevel, browseGrade, browseSubject) {
        when {
            query.isNotBlank() -> Catalog.search(query, null, null)
                .filter { it.isPdf && !Downloader.isDownloaded(ctx, it.id) && it.id !in store.hiddenIds() }
                .take(25)
            browseLevel >= 3 -> Catalog.allFiles
                .filter { it.grade == browseGrade && it.subject == browseSubject && it.isPdf &&
                    !Downloader.isDownloaded(ctx, it.id) && it.id !in store.hiddenIds() }
                .take(40)
            else -> emptyList()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface,
        title = { Text("مصادر المساعد", fontWeight = FontWeight.Bold, color = Palette.TextPrimary) },
        text = {
            Column {
                Text(
                    "اختر حتى $MAX_SOURCES كتب. الإجابات تُبنى من نصها فقط مع الاستشهاد بالصفحة.",
                    fontSize = 12.sp, color = Palette.TextSecondary,
                )
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    label = { Text("ابحث في كتبك والمكتبة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                if (query.isBlank()) {
                    val crumbs = mutableListOf("المرحلة")
                    if (browseLevel >= 1) crumbs.add(browseStage.replace("المرحلة ", ""))
                    if (browseLevel >= 2) crumbs.add(browseGrade)
                    if (browseLevel >= 3) crumbs.add(browseSubject)
                    Breadcrumb(crumbs) { i -> browseLevel = i }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp)) {
                        when (browseLevel) {
                            0 -> Catalog.stages.forEach { st ->
                                NavBigButton(st.name, "${st.grades.size} صف", Glyph.LIBRARY,
                                    accent = st.name.contains("ثانوية"),
                                    modifier = Modifier.fillMaxWidth()) {
                                    browseStage = st.name; browseLevel = 1
                                }
                            }
                            1 -> (Catalog.stages.firstOrNull { it.name == browseStage }?.grades
                                ?: emptyList()).chunked(2).forEach { pair ->
                                Row(Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { g ->
                                        NavBigButton(g.name, "", Glyph.LAYERS,
                                            accent = g.name.contains("الثالث"),
                                            modifier = Modifier.weight(1f)) {
                                            browseGrade = g.name; browseLevel = 2
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                            2 -> {
                                val gf = Catalog.allFiles.filter {
                                    it.grade == browseGrade && it.id !in store.hiddenIds() }
                                Catalog.subjectsOf(gf).chunked(2).forEach { pair ->
                                    Row(Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        pair.forEach { (name, files) ->
                                            NavBigButton(name, "${files.size} ملف",
                                                subjectGlyph(name), modifier = Modifier.weight(1f)) {
                                                browseSubject = name; browseLevel = 3
                                            }
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                            else -> Text("كتب $browseSubject — نزّل ما تريده ليكون مصدراً:",
                                color = Palette.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
                if (message.isNotBlank()) {
                    Text(message, fontSize = 12.sp, color = Palette.Accent,
                        modifier = Modifier.padding(top = 6.dp))
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(top = 8.dp)) {
                    if (shownDownloaded.isEmpty() && catalogMatches.isEmpty()) {
                        item {
                            Text(
                                if (downloaded.isEmpty())
                                    "لا كتب منزّلة بعد — ابحث أعلاه ونزّل كتاباً ليكون مصدرك الأول."
                                else "لا نتائج مطابقة.",
                                fontSize = 13.sp, color = Palette.TextSecondary,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        }
                    }
                    items(shownDownloaded, key = { "d-" + it.id }) { f ->
                        val checked = f.id in selectedIds
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    if (!checked && selectedIds.size >= MAX_SOURCES) {
                                        message = "الحد الأقصى $MAX_SOURCES مصادر — أزل واحداً أولاً."
                                    } else {
                                        store.setSource(f.id, !checked); state.bump()
                                    }
                                }
                                .padding(vertical = 6.dp),
                        ) {
                            Checkbox(checked = checked, onCheckedChange = { on ->
                                if (on && selectedIds.size >= MAX_SOURCES) {
                                    message = "الحد الأقصى $MAX_SOURCES مصادر — أزل واحداً أولاً."
                                } else {
                                    store.setSource(f.id, on); state.bump()
                                }
                            })
                            Column(Modifier.weight(1f)) {
                                Text(f.name, fontSize = 14.sp, color = Palette.TextPrimary,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text("${f.stage} — ${f.grade} — ${f.category}",
                                    fontSize = 11.sp, color = Palette.TextSecondary,
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (catalogMatches.isNotEmpty()) {
                        item {
                            Text("من المكتبة (تحتاج تنزيلاً أولاً)", fontWeight = FontWeight.SemiBold,
                                color = Palette.TextPrimary, fontSize = 13.sp,
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                        }
                        items(catalogMatches, key = { "c-" + it.id }) { f ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(f.name, fontSize = 14.sp, color = Palette.TextPrimary,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${f.stage} — ${f.grade} — ${Catalog.formatSize(f.size)}",
                                        fontSize = 11.sp, color = Palette.TextSecondary,
                                        maxLines = 1, softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (downloadingId == f.id) {
                                    CircularProgressIndicator(
                                        Modifier.size(22.dp), color = Palette.Accent,
                                        strokeWidth = 2.dp,
                                    )
                                    Text(" ${(downloadProgress * 100).toInt()}٪",
                                        fontSize = 12.sp, color = Palette.TextSecondary)
                                } else {
                                    AppOutlinedButton("نزّل", onClick = {
                                        downloadingId = f.id; downloadProgress = 0f; message = ""
                                        scope.launch {
                                            val r = Downloader.download(ctx, f) { p ->
                                                downloadProgress = p
                                            }
                                            downloadingId = null
                                            if (r.isSuccess) {
                                                if (store.sourceIds().size < MAX_SOURCES) {
                                                    store.setSource(f.id, true)
                                                }
                                                message = "نُزّل «${f.name}» وأُضيف لمصادرك."
                                            } else {
                                                message = r.exceptionOrNull()?.message
                                                    ?: "تعذّر التنزيل — حاول تاني."
                                            }
                                            state.bump()
                                        }
                                    })
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { AppButton("تم", onClick = onDismiss) },
    )
}

// ---------------- حوار تعليمات الطالب ----------------

@Composable
private fun InstructionsDialog(state: AppState, onDismiss: () -> Unit) {
    val store = state.store
    var text by remember { mutableStateOf(store.aiInstructions) }
    var message by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface,
        title = { Text("تعليماتي للمساعد", fontWeight = FontWeight.Bold, color = Palette.TextPrimary) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "اكتب كيف تريد أن يجيبك المساعد، وستُرفق تعليماتك بكل سؤال وناتج. " +
                        "مثال: «اشرح بالدارجي وبأمثلة من الحياة» أو «ركّز على أسئلة الامتحان».",
                    fontSize = 12.sp, color = Palette.TextSecondary,
                )
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(1000) },
                    label = { Text("تعليماتك") },
                    placeholder = { Text("اشرح بالدارجي السوداني وبأمثلة من الحياة…") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp).padding(top = 8.dp),
                )
                Text("قوالب جاهزة", fontWeight = FontWeight.SemiBold,
                    color = Palette.TextPrimary, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 12.dp))
                for (preset in BUILT_IN_PRESETS) {
                    AppTextButton(preset, onClick = { text = preset })
                }
                val saved = store.aiInstructionPresets()
                if (saved.isNotEmpty()) {
                    Text("قوالبي المحفوظة", fontWeight = FontWeight.SemiBold,
                        color = Palette.TextPrimary, fontSize = 13.sp,
                        modifier = Modifier.padding(top = 8.dp))
                    for (preset in saved) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AppTextButton(preset, onClick = { text = preset },
                                modifier = Modifier.weight(1f))
                            AppTextButton("حذف", textColor = Palette.Error, onClick = {
                                store.deleteAiInstructionPreset(preset); state.bump()
                            })
                        }
                    }
                }
                if (message.isNotBlank()) {
                    Text(message, fontSize = 12.sp, color = Palette.Accent,
                        modifier = Modifier.padding(top = 6.dp))
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppOutlinedButton("حفظ كقالب", onClick = {
                        if (text.isBlank()) message = "اكتب تعليمات أولاً."
                        else {
                            store.addAiInstructionPreset(text)
                            message = "حُفظت كقالب."; state.bump()
                        }
                    }, modifier = Modifier.weight(1f))
                    AppOutlinedButton("مسح", onClick = { text = "" },
                        modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            AppButton("حفظ التعليمات", onClick = {
                store.aiInstructions = text.trim()
                state.bump(); onDismiss()
            })
        },
        dismissButton = { AppTextButton("إلغاء", onClick = onDismiss) },
    )
}

// ---------------- قسم المحادثة مع المصادر ----------------

@Composable
private fun ChatSection(
    state: AppState,
    selectedFiles: List<LibFile>,
    instructions: String,
    busy: Boolean,
    setBusy: (Boolean, String) -> Unit,
    loadDocs: suspend () -> List<GroundedAi.SourceDoc>,
    cancelFlag: AtomicBoolean,
    setJob: (Job?) -> Unit,
    onSaveNote: (String, String, String) -> Unit,
    onShare: (String, String) -> Unit,
    onPickSources: () -> Unit,
    showChats: Boolean,
    setShowChats: (Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    val store = state.store
    val scope = rememberCoroutineScope()
    var messages by remember { mutableStateOf<List<AiChatMessage>>(emptyList()) }
    var chatId by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var localFallback by remember { mutableStateOf<String?>(null) }
    var lastQuestion by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            try { listState.animateScrollToItem(messages.size - 1) } catch (_: Throwable) { }
        }
    }

    fun persistChat(msgs: List<AiChatMessage>) {
        if (msgs.isEmpty()) return
        val id = chatId ?: "chat-${System.currentTimeMillis()}".also { chatId = it }
        store.saveAiChat(
            AiChat(
                id = id,
                title = msgs.firstOrNull { it.role == "user" }?.text?.take(60) ?: "محادثة",
                date = System.currentTimeMillis(),
                sources = selectedFiles.joinToString("، ") { it.name },
                messages = msgs,
            )
        )
    }

    fun send(question: String, appendUser: Boolean) {
        val q = question.trim()
        if (q.isBlank() || busy) return
        if (selectedFiles.isEmpty()) { onPickSources(); return }
        lastQuestion = q
        error = null; localFallback = null
        val history = messages
        if (appendUser) {
            messages = messages + AiChatMessage("user", q)
            input = ""
        }
        cancelFlag.set(false)
        setBusy(true, "جارٍ قراءة المصادر…")
        setJob(scope.launch(Dispatchers.IO) {
            try {
                val docs = loadDocs()
                if (docs.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        error = "لم أجد نصاً قابلاً للقراءة في المصادر المحددة حتى بعد " +
                            "القراءة الضوئية — جرّب ملفاً أوضح أو مصدراً آخر."
                        setBusy(false, "")
                    }
                    return@launch
                }
                withContext(Dispatchers.Main) { setBusy(true, "جاري التفكير من مصادرك…") }
                val r = WorkspaceAi.chat(ctx, docs, history, q, instructions)
                withContext(Dispatchers.Main) {
                    if (r.ok && !r.text.isNullOrBlank()) {
                        val updated = (if (appendUser) messages else history + AiChatMessage("user", q)) +
                            AiChatMessage("assistant", r.text)
                        messages = updated
                        persistChat(updated)
                        store.recordActivityToday()
                    } else {
                        error = CloudAi.errorMessage(r.errorKind, r.httpCode)
                        // بديل محلي استخلاصي من المصادر نفسها — لا نترك الطالب بلا شيء.
                        val pts = GroundedAi.explain(docs, q)
                        localFallback = if (pts.isEmpty()) null else
                            "وضع محلي — أهم ما وجدته في مصادرك:\n\n" +
                                pts.joinToString("\n\n") { (src, s) -> "• $s\n(المصدر: $src)" }
                    }
                    setBusy(false, "")
                }
            } catch (_: Throwable) {
                withContext(Dispatchers.Main) {
                    if (!cancelFlag.get()) {
                        error = "تعذّر إكمال الطلب — حاول تاني."
                    }
                    setBusy(false, "")
                }
            }
        })
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppOutlinedButton("محادثة جديدة", onClick = {
                messages = emptyList(); chatId = null
                error = null; localFallback = null; input = ""
            }, modifier = Modifier.weight(1f))
            AppOutlinedButton("محادثاتي المحفوظة", onClick = { setShowChats(true) },
                modifier = Modifier.weight(1f))
        }

        if (messages.isEmpty() && error == null) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 14.dp)) {
                Text("اسأل مصادرك أي شيء", fontWeight = FontWeight.Bold,
                    color = Palette.TextPrimary, fontSize = 16.sp)
                Text(
                    "الإجابات من كتبك المحددة فقط، مع ذكر الكتاب ورقم الصفحة. " +
                        "جرّب أحد الأسئلة المقترحة أو اكتب سؤالك تحت.",
                    fontSize = 13.sp, color = Palette.TextSecondary,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(10.dp))
                val suggestions = buildList {
                    if (selectedFiles.isNotEmpty()) {
                        add("لخّص أهم ما في «${selectedFiles.first().name}»")
                    }
                    add("ما أهم نقاط الامتحان في مصادري؟")
                    add("اشرح أصعب مفهوم في مصادري ببساطة")
                    add("ما المصطلحات التي يجب أن أحفظها من مصادري؟")
                    add("قارن بين أهم مفهومين في مصادري")
                }
                for (s in suggestions) {
                    Card(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .clickable(enabled = !busy) { send(s, appendUser = true) },
                        colors = CardDefaults.cardColors(containerColor = Palette.Card),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(s, fontSize = 14.sp, color = Palette.TextPrimary,
                            modifier = Modifier.padding(14.dp))
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(messages.size) { i ->
                    val m = messages[i]
                    if (m.role == "user") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                            Card(
                                Modifier.fillMaxWidth(0.88f),
                                colors = CardDefaults.cardColors(containerColor = Palette.AccentTint),
                                shape = RoundedCornerShape(16.dp),
                            ) {
                                Text(m.text, fontSize = 15.sp, color = Palette.TextPrimary,
                                    modifier = Modifier.padding(12.dp))
                            }
                        }
                    } else {
                        Card(
                            Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = Palette.Card),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(m.text, fontSize = 15.sp, color = Palette.TextPrimary)
                                Row(
                                    Modifier.padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    AppTextButton("حفظ كملاحظة", onClick = {
                                        onSaveNote(
                                            messages.getOrNull(i - 1)?.text?.take(60)
                                                ?: "إجابة من المساعد",
                                            m.text, "chat",
                                        )
                                    })
                                    AppTextButton("مشاركة", onClick = {
                                        onShare("من مكتبة الروّاد — المساعد الذكي", m.text)
                                    })
                                }
                            }
                        }
                    }
                }
                if (error != null) {
                    item {
                        ErrorCard(
                            message = error ?: "",
                            localFallback = localFallback,
                            onRetry = { send(lastQuestion, appendUser = false) },
                            retryEnabled = !busy && lastQuestion.isNotBlank(),
                        )
                    }
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                label = { Text("اسأل مصادرك…") },
                modifier = Modifier.weight(1f).heightIn(max = 110.dp),
            )
            AppButton("إرسال", onClick = { send(input, appendUser = true) },
                enabled = !busy && input.isNotBlank())
        }
    }

    if (showChats) {
        val chats = store.aiChats()
        AlertDialog(
            onDismissRequest = { setShowChats(false) },
            containerColor = Palette.Surface,
            title = { Text("محادثاتي المحفوظة", fontWeight = FontWeight.Bold, color = Palette.TextPrimary) },
            text = {
                if (chats.isEmpty()) {
                    Text("لا محادثات محفوظة بعد — ابدأ محادثة وستُحفظ تلقائياً.",
                        fontSize = 13.sp, color = Palette.TextSecondary)
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                        items(chats, key = { it.id }) { chat ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                                    .clickable {
                                        messages = chat.messages
                                        chatId = chat.id
                                        error = null; localFallback = null
                                        setShowChats(false)
                                    }
                                    .padding(vertical = 8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(chat.title, fontSize = 14.sp, color = Palette.TextPrimary,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${fmtDate(chat.date)} — ${chat.messages.size} رسالة" +
                                            if (chat.sources.isNotBlank()) " — ${chat.sources}" else "",
                                        fontSize = 11.sp, color = Palette.TextSecondary,
                                        maxLines = 1, softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                AppTextButton("حذف", textColor = Palette.Error, onClick = {
                                    store.deleteAiChat(chat.id); state.bump()
                                })
                            }
                        }
                    }
                }
            },
            confirmButton = { AppButton("إغلاق", onClick = { setShowChats(false) }) },
        )
    }
}

/** بطاقة خطأ صريحة: السبب الحقيقي + إعادة محاولة + بديل محلي إن وُجد. */
@Composable
private fun ErrorCard(
    message: String,
    localFallback: String?,
    onRetry: () -> Unit,
    retryEnabled: Boolean,
) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = Palette.Card),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(message, fontSize = 14.sp, color = Palette.Error)
            if (!localFallback.isNullOrBlank()) {
                Text(localFallback, fontSize = 14.sp, color = Palette.TextPrimary,
                    modifier = Modifier.padding(top = 10.dp))
            }
            AppOutlinedButton("حاول تاني", onClick = onRetry, enabled = retryEnabled,
                modifier = Modifier.padding(top = 10.dp))
        }
    }
}

// ---------------- قسم الاستوديو ----------------

private data class StudioResult(
    val toolId: String,
    val title: String,
    val body: String = "",
    val mindmap: WorkspaceAi.MindNode? = null,
    val questions: List<Question> = emptyList(),
    val cards: List<Pair<String, String>> = emptyList(),
)

@Composable
private fun StudioSection(
    state: AppState,
    selectedFiles: List<LibFile>,
    instructions: String,
    busy: Boolean,
    setBusy: (Boolean, String) -> Unit,
    loadDocs: suspend () -> List<GroundedAi.SourceDoc>,
    cancelFlag: AtomicBoolean,
    setJob: (Job?) -> Unit,
    onSaveNote: (String, String, String) -> Unit,
    onShare: (String, String) -> Unit,
    onPickSources: () -> Unit,
) {
    val ctx = LocalContext.current
    val store = state.store
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<StudioResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var localFallback by remember { mutableStateOf<String?>(null) }
    var lastToolId by remember { mutableStateOf<String?>(null) }
    var qCount by remember { mutableStateOf(10) }
    var cardCount by remember { mutableStateOf(20) }
    var picked by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var deckSaved by remember { mutableStateOf(false) }
    var submitMsg by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }

    fun run(toolId: String) {
        if (busy) return
        if (selectedFiles.isEmpty()) { onPickSources(); return }
        lastToolId = toolId
        error = null; localFallback = null; submitMsg = null
        picked = emptyMap(); deckSaved = false
        cancelFlag.set(false)
        setBusy(true, "جارٍ قراءة المصادر…")
        setJob(scope.launch(Dispatchers.IO) {
            try {
                val docs = loadDocs()
                if (docs.isEmpty()) {
                    withContext(Dispatchers.Main) {
                        error = "لم أجد نصاً قابلاً للقراءة في المصادر المحددة حتى بعد " +
                            "القراءة الضوئية — جرّب ملفاً أوضح أو مصدراً آخر."
                        setBusy(false, "")
                    }
                    return@launch
                }
                withContext(Dispatchers.Main) { setBusy(true, "جاري التوليد من مصادرك…") }
                val tool = WorkspaceAi.studioTools.firstOrNull { it.id == toolId }
                when {
                    tool != null -> {
                        val r = WorkspaceAi.studio(ctx, tool, docs, instructions)
                        withContext(Dispatchers.Main) {
                            if (r.ok && (!r.text.isNullOrBlank() || !r.mindmapJson.isNullOrBlank())) {
                                val tree = if (toolId == "mindmap")
                                    WorkspaceAi.parseMindmap(r.mindmapJson ?: r.text) else null
                                result = StudioResult(
                                    toolId = toolId,
                                    title = tool.title + " — " +
                                        selectedFiles.joinToString("، ") { it.name },
                                    body = r.text ?: tree?.let { WorkspaceAi.mindmapToText(it) } ?: "",
                                    mindmap = tree,
                                )
                                store.recordActivityToday()
                            } else {
                                error = CloudAi.errorMessage(r.errorKind, r.httpCode)
                                val pts = GroundedAi.summarize(docs)
                                localFallback = if (pts.isEmpty()) null else
                                    "وضع محلي — ملخص استخلاصي من مصادرك:\n\n" +
                                        pts.joinToString("\n\n") { (src, s) -> "• $s\n(المصدر: $src)" }
                            }
                            setBusy(false, "")
                        }
                    }
                    toolId == "questions" -> {
                        val r = WorkspaceAi.questions(ctx, docs, instructions, qCount)
                        withContext(Dispatchers.Main) {
                            if (r.ok && r.questions.isNotEmpty()) {
                                result = StudioResult(
                                    toolId = toolId,
                                    title = "أسئلة تدريبية — " +
                                        selectedFiles.joinToString("، ") { it.name },
                                    questions = r.questions,
                                )
                                store.recordActivityToday()
                            } else {
                                error = CloudAi.errorMessage(r.errorKind, r.httpCode)
                                val local = GroundedAi.generateQuestions(docs, qCount, "mcq")
                                if (local.isNotEmpty()) {
                                    result = StudioResult(
                                        toolId = toolId,
                                        title = "أسئلة تدريبية (وضع محلي) — " +
                                            selectedFiles.joinToString("، ") { it.name },
                                        questions = local,
                                    )
                                    localFallback = "وضع محلي — الأسئلة مولّدة على الجهاز " +
                                        "لأن الذكاء السحابي لم يرد."
                                }
                            }
                            setBusy(false, "")
                        }
                    }
                    else -> { // flashcards
                        val outcome = WorkspaceAi.flashcards(ctx, docs, instructions, cardCount)
                        withContext(Dispatchers.Main) {
                            if (outcome.cards.isNotEmpty()) {
                                result = StudioResult(
                                    toolId = toolId,
                                    title = "بطاقات ذكية — " +
                                        selectedFiles.joinToString("، ") { it.name },
                                    cards = outcome.cards,
                                )
                                store.recordActivityToday()
                            } else {
                                error = CloudAi.errorMessage(outcome.errorKind)
                                val (_, localCards) = GroundedAi.review(docs)
                                if (localCards.isNotEmpty()) {
                                    result = StudioResult(
                                        toolId = toolId,
                                        title = "بطاقات ذكية (وضع محلي) — " +
                                            selectedFiles.joinToString("، ") { it.name },
                                        cards = localCards,
                                    )
                                    localFallback = "وضع محلي — البطاقات مستخرجة على الجهاز " +
                                        "لأن الذكاء السحابي لم يرد."
                                }
                            }
                            setBusy(false, "")
                        }
                    }
                }
            } catch (_: Throwable) {
                withContext(Dispatchers.Main) {
                    if (!cancelFlag.get()) error = "تعذّر إكمال التوليد — حاول تاني."
                    setBusy(false, "")
                }
            }
        })
    }

    val toolCards = WorkspaceAi.studioTools.map { it.id to (it.title to it.hint) } + listOf(
        "questions" to ("أسئلة تدريبية" to "اختيار من متعدد تفاعلي من مصادرك"),
        "flashcards" to ("بطاقات ذكية" to "بطاقات حفظ تُحفظ في مجموعاتك"),
    )

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(
                "ولّد من مصادرك المحددة — بتعليماتك أنت، وباستشهاد بالكتاب والصفحة.",
                fontSize = 13.sp, color = Palette.TextSecondary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        // شبكة أدوات: بطاقتان في كل صف
        val rows = toolCards.chunked(2)
        items(rows.size) { rowIdx ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((id, titleHint) in rows[rowIdx]) {
                    Card(
                        Modifier.weight(1f)
                            .clickable(enabled = !busy) { run(id) },
                        colors = CardDefaults.cardColors(
                            containerColor = if (result?.toolId == id)
                                Palette.AccentTint else Palette.Card
                        ),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            GlyphIcon(
                                when (id) {
                                    "mindmap" -> Glyph.LAYERS
                                    "questions" -> Glyph.QUIZ
                                    "flashcards" -> Glyph.LAYERS
                                    "timeline" -> Glyph.CALENDAR
                                    "faq" -> Glyph.HELP
                                    else -> Glyph.NOTEBOOK
                                },
                                Palette.Accent, 24.dp,
                            )
                            Text(titleHint.first, fontWeight = FontWeight.Bold,
                                color = Palette.TextPrimary, fontSize = 15.sp,
                                modifier = Modifier.padding(top = 8.dp),
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            Text(titleHint.second, fontSize = 11.sp,
                                color = Palette.TextSecondary,
                                modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                }
                if (rows[rowIdx].size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                Text("عدد الأسئلة:", fontSize = 12.sp, color = Palette.TextSecondary,
                    maxLines = 1, softWrap = false)
                for (n in listOf(5, 10, 15)) {
                    ChipButton("$n", qCount == n, { qCount = n })
                }
                Text("عدد البطاقات:", fontSize = 12.sp, color = Palette.TextSecondary,
                    maxLines = 1, softWrap = false)
                for (n in listOf(10, 20, 30)) {
                    ChipButton("$n", cardCount == n, { cardCount = n })
                }
            }
        }
        if (error != null) {
            item {
                ErrorCard(
                    message = error ?: "",
                    localFallback = if (result == null) localFallback else null,
                    onRetry = { lastToolId?.let { run(it) } },
                    retryEnabled = !busy && lastToolId != null,
                )
            }
        }
        val res = result
        if (res != null) {
            item {
                if (!localFallback.isNullOrBlank() && error != null) {
                    Text(localFallback ?: "", fontSize = 12.sp, color = Palette.Accent,
                        modifier = Modifier.padding(bottom = 6.dp))
                }
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Palette.Card),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(res.title, fontWeight = FontWeight.Bold,
                            color = Palette.TextPrimary, fontSize = 15.sp)
                        Spacer(Modifier.height(8.dp))
                        when {
                            res.mindmap != null -> MindmapTree(res.mindmap)
                            res.questions.isNotEmpty() -> {
                                val answered = picked.size
                                val correct = res.questions.indices.count {
                                    picked[it] == res.questions[it].answer
                                }
                                Text(
                                    "أجبت عن $answered من ${res.questions.size}" +
                                        if (answered > 0) " — الصحيح: $correct" else "",
                                    fontSize = 12.sp, color = Palette.TextSecondary,
                                )
                                Spacer(Modifier.height(6.dp))
                                res.questions.forEachIndexed { qi, q ->
                                    Text("${qi + 1}. ${q.text}", fontSize = 15.sp,
                                        color = Palette.TextPrimary,
                                        modifier = Modifier.padding(top = 10.dp))
                                    q.options.forEachIndexed { oi, opt ->
                                        val chosen = picked[qi]
                                        val bg = when {
                                            chosen == null -> Palette.Surface
                                            oi == q.answer -> Palette.AccentTint
                                            oi == chosen -> Palette.Error.copy(alpha = 0.18f)
                                            else -> Palette.Surface
                                        }
                                        Box(
                                            Modifier.fillMaxWidth().padding(top = 6.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(bg)
                                                .border(1.dp, Palette.CardBorder, RoundedCornerShape(12.dp))
                                                .clickable(enabled = chosen == null) {
                                                    picked = picked + (qi to oi)
                                                }
                                                .padding(12.dp),
                                        ) {
                                            Text(opt, fontSize = 14.sp, color = Palette.TextPrimary)
                                        }
                                    }
                                    if (picked[qi] != null && q.explanation.isNotBlank()) {
                                        Text(q.explanation, fontSize = 13.sp,
                                            color = Palette.TextSecondary,
                                            modifier = Modifier.padding(top = 6.dp))
                                    }
                                }
                            }
                            res.cards.isNotEmpty() -> {
                                res.cards.forEachIndexed { i, (front, back) ->
                                    Column(
                                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Palette.Surface)
                                            .border(1.dp, Palette.CardBorder, RoundedCornerShape(12.dp))
                                            .padding(12.dp),
                                    ) {
                                        Text("${i + 1}. $front", fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Palette.TextPrimary)
                                        Text(back, fontSize = 13.sp,
                                            color = Palette.TextSecondary,
                                            modifier = Modifier.padding(top = 4.dp))
                                    }
                                }
                            }
                            else -> Text(res.body, fontSize = 15.sp, color = Palette.TextPrimary)
                        }

                        // إجراءات الناتج
                        Row(
                            Modifier.fillMaxWidth().padding(top = 12.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (res.cards.isNotEmpty()) {
                                AppButton(
                                    if (deckSaved) "حُفظت المجموعة ✓" else "حفظ كمجموعة بطاقات",
                                    onClick = {
                                        if (!deckSaved) {
                                            val now = System.currentTimeMillis()
                                            val first = selectedFiles.firstOrNull()
                                            store.saveCardDeck(
                                                FlashDeck(
                                                    id = "deck-$now",
                                                    name = "بطاقات المساعد — " +
                                                        (first?.subject ?: "مصادري"),
                                                    grade = first?.grade ?: "",
                                                    subject = first?.subject ?: "",
                                                    bookName = selectedFiles
                                                        .joinToString("، ") { it.name },
                                                    origin = "ai", date = now,
                                                    cards = res.cards.mapIndexed { i, (f, b) ->
                                                        Flashcard("deck-$now-$i", f, b)
                                                    },
                                                )
                                            )
                                            deckSaved = true
                                            state.bump()
                                            Toast.makeText(ctx,
                                                "حُفظت في تبويب البطاقات",
                                                Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    enabled = !deckSaved,
                                )
                            }
                            if (res.questions.isNotEmpty()) {
                                AppOutlinedButton(
                                    if (submitting) "جارٍ الإرسال…" else "إرسال للأدمن للاعتماد",
                                    onClick = {
                                        if (!submitting) {
                                            submitting = true; submitMsg = null
                                            scope.launch {
                                                var sent = 0; var queued = 0
                                                for (q in res.questions) {
                                                    store.addQuestion(q.copy(status = "pending"))
                                                    when (CloudSync.submitQuestion(ctx, store, q)) {
                                                        CloudSync.SubmitResult.SENT -> sent++
                                                        CloudSync.SubmitResult.QUEUED -> queued++
                                                        CloudSync.SubmitResult.LOCAL_ONLY -> { }
                                                    }
                                                }
                                                submitMsg = when {
                                                    sent > 0 -> "أُرسلت $sent أسئلة للأدمن — " +
                                                        "ستظهر في بنك الأسئلة بعد اعتمادها."
                                                    queued > 0 -> "حُفظت الأسئلة وستُرسل للأدمن " +
                                                        "عند عودة الاتصال."
                                                    else -> "حُفظت الأسئلة للمراجعة في لوحة الأدمن."
                                                }
                                                submitting = false
                                                state.bump()
                                            }
                                        }
                                    },
                                    enabled = !submitting,
                                )
                            }
                            val noteBody = when {
                                res.mindmap != null -> WorkspaceAi.mindmapToText(res.mindmap)
                                res.questions.isNotEmpty() -> res.questions.mapIndexed { i, q ->
                                    "${i + 1}. ${q.text}\n" +
                                        q.options.mapIndexed { oi, o ->
                                            "   ${oi + 1}) $o" +
                                                if (oi == q.answer) " ✓" else ""
                                        }.joinToString("\n") +
                                        if (q.explanation.isNotBlank())
                                            "\n   الشرح: ${q.explanation}" else ""
                                }.joinToString("\n\n")
                                res.cards.isNotEmpty() -> res.cards.mapIndexed { i, (f, b) ->
                                    "${i + 1}. $f\n   $b"
                                }.joinToString("\n\n")
                                else -> res.body
                            }
                            AppOutlinedButton("حفظ كملاحظة", onClick = {
                                onSaveNote(res.title, noteBody, res.toolId)
                            })
                            AppOutlinedButton("مشاركة", onClick = {
                                onShare(res.title, noteBody)
                            })
                            AppOutlinedButton("إعادة توليد", onClick = { run(res.toolId) },
                                enabled = !busy)
                        }
                        if (!submitMsg.isNullOrBlank()) {
                            Text(submitMsg ?: "", fontSize = 12.sp, color = Palette.Accent,
                                modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

// ---------------- شجرة الخريطة الذهنية ----------------

@Composable
private fun MindmapTree(root: WorkspaceAi.MindNode) {
    // حالة الطي بمفتاح مسار العقدة؛ الافتراضي: الجذر وفروعه مفتوحة.
    var collapsed by remember(root) { mutableStateOf<Set<String>>(emptySet()) }

    @Composable
    fun NodeRow(node: WorkspaceAi.MindNode, depth: Int, path: String) {
        val isCollapsed = path in collapsed
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
                .padding(start = (depth * 18).dp, top = 3.dp, bottom = 3.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    when (depth) {
                        0 -> Palette.AccentTint
                        1 -> Palette.Surface
                        else -> Palette.Card
                    }
                )
                .clickable(enabled = node.children.isNotEmpty()) {
                    collapsed = if (isCollapsed) collapsed - path else collapsed + path
                }
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            if (node.children.isNotEmpty()) {
                Text(if (isCollapsed) "◀" else "▼", fontSize = 11.sp, color = Palette.Accent)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                node.title,
                fontSize = if (depth == 0) 16.sp else 14.sp,
                fontWeight = if (depth <= 1) FontWeight.Bold else FontWeight.Normal,
                color = Palette.TextPrimary,
            )
        }
        if (!isCollapsed) {
            node.children.forEachIndexed { i, child ->
                NodeRow(child, depth + 1, "$path/$i")
            }
        }
    }
    Column { NodeRow(root, 0, "root") }
}

// ---------------- قسم ملاحظاتي ----------------

@Composable
private fun NotesSection(
    state: AppState,
    onShare: (String, String) -> Unit,
) {
    val store = state.store
    var viewing by remember { mutableStateOf<AiNote?>(null) }
    var editing by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    var newBody by remember { mutableStateOf("") }
    val notes = store.aiNotes()

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppButton("ملاحظة جديدة", onClick = { editing = true },
                modifier = Modifier.weight(1f))
        }
        if (notes.isEmpty()) {
            Text(
                "لا ملاحظات بعد. احفظ أي ناتج من المحادثة أو الاستوديو، أو اكتب ملاحظتك بنفسك — " +
                    "كلها محفوظة على جهازك وتعمل بدون إنترنت.",
                fontSize = 13.sp, color = Palette.TextSecondary,
                modifier = Modifier.padding(top = 14.dp),
            )
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(notes, key = { it.id }) { note ->
                    Card(
                        Modifier.fillMaxWidth().clickable { viewing = note },
                        colors = CardDefaults.cardColors(containerColor = Palette.Card),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(note.title, fontWeight = FontWeight.Bold,
                                color = Palette.TextPrimary, fontSize = 15.sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                fmtDate(note.date) +
                                    if (note.sources.isNotBlank()) " — ${note.sources}" else "",
                                fontSize = 11.sp, color = Palette.TextSecondary,
                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            Text(note.body, fontSize = 13.sp, color = Palette.TextSecondary,
                                maxLines = 3, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    val view = viewing
    if (view != null) {
        AlertDialog(
            onDismissRequest = { viewing = null },
            containerColor = Palette.Surface,
            title = {
                Text(view.title, fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
            },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        fmtDate(view.date) +
                            if (view.sources.isNotBlank()) " — المصادر: ${view.sources}" else "",
                        fontSize = 11.sp, color = Palette.TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    val tree = if (view.kind == "mindmap")
                        WorkspaceAi.parseMindmap(view.body) else null
                    if (tree != null) MindmapTree(tree)
                    else Text(view.body, fontSize = 15.sp, color = Palette.TextPrimary)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    AppTextButton("مشاركة", onClick = { onShare(view.title, view.body) })
                    AppTextButton("حذف", textColor = Palette.Error, onClick = {
                        store.deleteAiNote(view.id); viewing = null; state.bump()
                    })
                    AppButton("إغلاق", onClick = { viewing = null })
                }
            },
        )
    }

    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            containerColor = Palette.Surface,
            title = { Text("ملاحظة جديدة", fontWeight = FontWeight.Bold, color = Palette.TextPrimary) },
            text = {
                Column {
                    OutlinedTextField(
                        value = newTitle, onValueChange = { newTitle = it },
                        label = { Text("العنوان") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = newBody, onValueChange = { newBody = it },
                        label = { Text("نص الملاحظة") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp)
                            .padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                AppButton("حفظ", onClick = {
                    if (newBody.isNotBlank()) {
                        store.saveAiNote(
                            AiNote(
                                id = "note-${System.currentTimeMillis()}",
                                title = newTitle.ifBlank { "ملاحظة" },
                                body = newBody.trim(),
                                date = System.currentTimeMillis(),
                                kind = "note",
                            )
                        )
                        newTitle = ""; newBody = ""; editing = false; state.bump()
                    }
                }, enabled = newBody.isNotBlank())
            },
            dismissButton = { AppTextButton("إلغاء", onClick = { editing = false }) },
        )
    }
}
