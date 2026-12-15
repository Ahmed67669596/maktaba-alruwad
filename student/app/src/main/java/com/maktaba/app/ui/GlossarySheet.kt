package com.maktaba.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import com.maktaba.app.ai.CloudAi
import com.maktaba.app.ai.GroundedAi
import com.maktaba.app.data.Glossary
import com.maktaba.app.data.GlossaryEntry
import com.maktaba.app.data.LibFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * قاموس المصطلحات داخل القارئ:
 * - مصطلحات موجودة فعلاً في نص الصفحة الحالية (تُستخرج محلياً) — اضغط أي مصطلح.
 * - بحث حر عن أي مصطلح مدرسي في القاموس المدمج (أوفلاين).
 * - ما لا يوجد محلياً: شرح بالذكاء السحابي (maktaba-ai) عند الاتصال،
 *   ورسالة صادقة عند عدم الاتصال/عدم الوجود — لا تعريف مخترع.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GlossaryDialog(
    file: LibFile,
    localPdf: java.io.File,
    currentPage: Int, // 0-based
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var entry by remember { mutableStateOf<GlossaryEntry?>(null) }
    var notFoundTerm by remember { mutableStateOf<String?>(null) }
    var pageTerms by remember { mutableStateOf<List<GlossaryEntry>>(emptyList()) }
    var pageText by remember { mutableStateOf("") }
    var pageLoading by remember { mutableStateOf(true) }
    var pageNoText by remember { mutableStateOf(false) }
    var aiText by remember { mutableStateOf<String?>(null) }
    var aiLoading by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var extractRequested by remember { mutableStateOf(false) }

    LaunchedEffect(file.id, currentPage, extractRequested) {
        pageLoading = true
        val (text, terms) = withContext(Dispatchers.IO) {
            try {
                // من الذاكرة المؤقتة أولاً حتى يفتح القاموس طوالي؛
                // الاستخراج الكامل (وقد يشمل OCR لكتاب ممسوح) لا يبدأ
                // إلا بضغطة الطالب الصريحة تحت.
                val cached = GroundedAi.cachedPages(ctx, file.id)
                val pages = cached ?: if (extractRequested)
                    GroundedAi.extract(ctx, file, localPdf) else emptyList()
                val t = pages.firstOrNull { it.page == currentPage + 1 }?.text ?: ""
                t to Glossary.termsInText(t)
            } catch (_: Throwable) {
                "" to emptyList()
            }
        }
        pageText = text
        pageTerms = terms
        pageNoText = text.isBlank()
        pageLoading = false
    }

    fun lookup(term: String) {
        val t = term.trim()
        if (t.isBlank()) return
        aiText = null; aiError = null
        val found = Glossary.lookup(t)
        entry = found
        notFoundTerm = if (found == null) t else null
    }

    fun askAi(term: String) {
        if (aiLoading) return
        aiLoading = true; aiError = null; aiText = null
        scope.launch {
            val contextText = if (pageText.isNotBlank()) {
                "=== ${file.name} ===\n[صفحة ${currentPage + 1}] " +
                    pageText.take(6000)
            } else {
                // بلا نص صفحة: سياق المادة والصف فقط، والمصطلح نفسه.
                "[صفحة 1] مصطلح من مادة ${file.subject} للصف ${file.grade}: $term"
            }
            val result = try {
                CloudAi.call(
                    ctx, "explain", contextText,
                    question = "اشرح المصطلح «$term» شرحاً مدرسياً قصيراً وواضحاً " +
                        "لطالب ${file.grade} في مادة ${file.subject}، مع مثال واحد إن أمكن. " +
                        "إن لم يكن المصطلح من المنهج المدرسي فقل ذلك بصراحة.",
                    bookTitle = file.name, subject = file.subject, grade = file.grade,
                )
            } catch (_: Throwable) {
                null
            }
            aiLoading = false
            when {
                result?.ok == true && !result.text.isNullOrBlank() -> aiText = result.text
                else -> aiError = "المصطلح غير موجود في القاموس المدمج، و" +
                    CloudAi.errorMessage(result?.errorKind, result?.httpCode ?: 0)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("قاموس المصطلحات — صفحة ${currentPage + 1}") },
        text = {
            Column(
                Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("اكتب مصطلحاً…", maxLines = 1) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    AppButton("ابحث", onClick = { lookup(query) })
                }
                val suggestions = remember(query) {
                    if (query.trim().length >= 2) Glossary.suggest(query) else emptyList()
                }
                if (suggestions.isNotEmpty() && entry == null && notFoundTerm == null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        suggestions.forEach { e ->
                            TermChip(e.term) { query = e.term; lookup(e.term) }
                        }
                    }
                }

                val e = entry
                if (e != null) {
                    Card(
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Palette.Cyan.copy(alpha = 0.55f)),
                        colors = CardDefaults.cardColors(containerColor = Palette.AccentTint),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(e.term, fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Palette.TextPrimary,
                                    modifier = Modifier.weight(1f))
                                Text(e.subject, fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold, color = Palette.OnAccent,
                                    modifier = Modifier.clip(RoundedCornerShape(50))
                                        .background(Palette.Accent)
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                    maxLines = 1, softWrap = false)
                            }
                            Text(e.definition, fontSize = 15.sp,
                                color = Palette.TextPrimary,
                                modifier = Modifier.padding(top = 8.dp))
                            if (e.example.isNotBlank()) {
                                Text("مثال: ${e.example}", fontSize = 13.sp,
                                    color = Palette.TextSecondary,
                                    modifier = Modifier.padding(top = 6.dp))
                            }
                            Text("من القاموس المدمج — يعمل أوفلاين",
                                fontSize = 11.sp, color = Palette.TextSecondary,
                                modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }

                val missing = notFoundTerm
                if (missing != null) {
                    Text(
                        "«$missing» غير موجود في القاموس المدمج.",
                        color = Palette.TextPrimary, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    if (aiLoading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 10.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(22.dp),
                                color = Palette.Accent)
                            Text("جاري الشرح بالذكاء الاصطناعي…",
                                color = Palette.TextSecondary,
                                modifier = Modifier.padding(start = 10.dp))
                        }
                    } else if (aiText == null) {
                        AppButton("اشرحه بالذكاء الاصطناعي (يحتاج اتصالاً)",
                            onClick = { askAi(missing) },
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
                    }
                    val err = aiError
                    if (err != null) {
                        Text(err, fontSize = 13.sp, color = Palette.Error,
                            modifier = Modifier.padding(top = 8.dp))
                    }
                    val ai = aiText
                    if (ai != null) {
                        Card(
                            Modifier.fillMaxWidth().padding(top = 10.dp),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, Palette.CardBorder),
                            colors = CardDefaults.cardColors(containerColor = Palette.Card),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text("شرح الذكاء الاصطناعي — $missing",
                                    fontWeight = FontWeight.Bold,
                                    color = Palette.Accent)
                                Text(ai, fontSize = 14.sp,
                                    color = Palette.TextPrimary,
                                    modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text("مصطلحات هذه الصفحة", fontWeight = FontWeight.Bold,
                    color = Palette.TextPrimary)
                when {
                    pageLoading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp),
                            color = Palette.Accent)
                        Text("جارٍ قراءة نص الصفحة…", fontSize = 13.sp,
                            color = Palette.TextSecondary,
                            modifier = Modifier.padding(start = 10.dp))
                    }
                    pageNoText -> Column {
                        Text(
                            if (extractRequested)
                                "تعذّر استخراج نص هذه الصفحة (قد تكون صورة ممسوحة) — " +
                                    "ابحث عن المصطلح فوق يدوياً."
                            else "نص هذا الكتاب ما اتفهرس لسه على جهازك — " +
                                "ابحث عن المصطلح فوق يدوياً، أو استخرج نص الصفحة " +
                                "(قد يأخذ وقتاً لو الكتاب ممسوحاً ضوئياً).",
                            fontSize = 13.sp, color = Palette.TextSecondary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        if (!extractRequested) {
                            AppOutlinedButton("استخرج نص الصفحة ومصطلحاتها",
                                onClick = { extractRequested = true },
                                modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                    pageTerms.isEmpty() -> Text(
                        "لا مصطلحات من القاموس في هذه الصفحة — ابحث فوق عن أي مصطلح يقابلك.",
                        fontSize = 13.sp, color = Palette.TextSecondary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    else -> {
                        Text("اضغط أي مصطلح لشرحه:",
                            fontSize = 12.sp, color = Palette.TextSecondary,
                            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            pageTerms.forEach { t ->
                                TermChip(t.term) { query = t.term; lookup(t.term) }
                            }
                        }
                    }
                }

                // نص الصفحة بكلمات قابلة للضغط: اضغط الكلمة الصعبة نفسها.
                if (pageText.isNotBlank()) {
                    Spacer(Modifier.height(16.dp))
                    Text("نص الصفحة — اضغط أي كلمة لشرحها",
                        fontWeight = FontWeight.Bold, color = Palette.TextPrimary)
                    val words = remember(pageText) {
                        pageText.split(Regex("\\s+"))
                            .map { it.trim() }.filter { it.isNotBlank() }.take(220)
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        words.forEach { w ->
                            val clean = w.trim('،', '.', ':', '؛', '(', ')', '«', '»', '"')
                            Text(
                                w, fontSize = 14.sp, color = Palette.TextPrimary,
                                maxLines = 1, softWrap = false,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                    .background(Palette.Card)
                                    .clickable(enabled = clean.length >= 3) {
                                        query = clean; lookup(clean)
                                    }
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                    }
                    if (pageText.split(Regex("\\s+")).size > 220) {
                        Text("…يُعرض أول جزء من نص الصفحة.",
                            fontSize = 12.sp, color = Palette.TextSecondary,
                            modifier = Modifier.padding(top = 6.dp),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {
            AppButton("إغلاق", onClick = onDismiss)
        },
    )
}

@Composable
private fun TermChip(term: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(Palette.AccentTint)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(term, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = Palette.Accent, maxLines = 1, softWrap = false)
    }
}
