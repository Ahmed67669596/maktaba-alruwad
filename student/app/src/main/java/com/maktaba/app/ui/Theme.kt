package com.maktaba.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ripple.rememberRipple
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.maktaba.app.R
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** لوحة التصميم الداكن — الهوية الجديدة: تدرّج أخضر←سماوي (شعار ٦،
 *  على نمط هوية بوت رواد الشهادة) فوق قاعدة داكنة مخضرّة مزرقّة. */
object Palette {
    val Background = Color(0xFF0A1310)      // داكن مخضرّ مزرقّ
    val Surface = Color(0xFF0F1B16)
    val Card = Color(0xFF14221B)            // بطاقات أفتح قليلاً
    val CardBorder = Color(0xFF2A4238)
    val Accent = Color(0xFF2EE66B)          // أخضر ساطع (بداية التدرّج)
    val Cyan = Color(0xFF22D3EE)            // سماوي (نهاية التدرّج)
    val AccentTint = Color(0xFF123528)      // خلفية أيقونة المستند
    val TextPrimary = Color(0xFFF2F5F2)
    val TextSecondary = Color(0xFF9DB3A8)
    val TopButton = Color(0xFF1D2B24)       // أزرار دائرية علوية
    val MenuSurface = Card                  // سطح القائمة العلوية المنسدلة
    val MenuBorder = Color(0xFF2F5B4A)      // حدّ القائمة/الأزرار العلوية
    val OnAccent = Color(0xFF06240F)        // نص فوق الأخضر الساطع
    val Error = Color(0xFFFF8A80)
}

/** تدرّج الهوية أخضر←سماوي (أزرار رئيسية، أشرطة تقدّم، بطاقات مميزة). */
fun brandBrush(): Brush = Brush.horizontalGradient(listOf(Palette.Accent, Palette.Cyan))

/** شعار مكتبة الروّاد الجديد (قبعة تخرّج + كتاب مفتوح، تدرّج أخضر لسماوي). */
@Composable
fun BrandLogo(size: Dp = 44.dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.logo_brand),
        contentDescription = "شعار مكتبة الروّاد",
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(RoundedCornerShape(size * 0.28f))
            .border(1.dp, Palette.MenuBorder, RoundedCornerShape(size * 0.28f)),
    )
}

/** شريط تقدّم بتدرّج الهوية بدل اللون المسطّح. */
@Composable
fun GradientProgress(progress: Float, modifier: Modifier = Modifier) {
    val frac = progress.coerceIn(0f, 1f)
    Box(
        modifier.fillMaxWidth().height(6.dp)
            .clip(RoundedCornerShape(50)).background(Palette.CardBorder)
    ) {
        if (frac > 0f) {
            Box(
                Modifier.fillMaxWidth(frac).fillMaxHeight()
                    .clip(RoundedCornerShape(50)).background(brandBrush())
            )
        }
    }
}

enum class Glyph { DOC, DOWNLOAD, CHEVRON, LIBRARY, LAYERS, CALENDAR, HELP, QUIZ, BOOK, MENU, MORE, GRID, STORAGE, NOTEBOOK, EXAM, AUDIO, VIDEO, IMAGE, CLOCK, TARGET }

/** أيقونات خطية مرسومة (حزمة الأيقونات الأساسية لا تحوي مستند/تنزيل/طبقات). */
@Composable
fun GlyphIcon(kind: Glyph, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = this.size.width
            val h = this.size.height
            val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round)
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
                drawLine(tint, Offset(w * x1, h * y1), Offset(w * x2, h * y2), strokeWidth = stroke.width, cap = StrokeCap.Round)
            when (kind) {
                Glyph.DOC, Glyph.BOOK -> {
                    drawRoundRect(tint, topLeft = Offset(w * 0.24f, h * 0.08f),
                        size = Size(w * 0.52f, h * 0.84f), cornerRadius = CornerRadius(w * 0.08f), style = stroke)
                    line(0.36f, 0.34f, 0.64f, 0.34f)
                    line(0.36f, 0.52f, 0.64f, 0.52f)
                    line(0.36f, 0.70f, 0.55f, 0.70f)
                }
                Glyph.DOWNLOAD -> {
                    line(0.50f, 0.10f, 0.50f, 0.62f)
                    line(0.28f, 0.42f, 0.50f, 0.66f)
                    line(0.72f, 0.42f, 0.50f, 0.66f)
                    line(0.16f, 0.86f, 0.84f, 0.86f)
                    line(0.16f, 0.72f, 0.16f, 0.86f)
                    line(0.84f, 0.72f, 0.84f, 0.86f)
                }
                Glyph.CHEVRON -> {
                    line(0.62f, 0.22f, 0.38f, 0.50f)
                    line(0.38f, 0.50f, 0.62f, 0.78f)
                }
                Glyph.LIBRARY -> {
                    // أعمدة كتب واقفة كما في الصورة
                    line(0.24f, 0.88f, 0.24f, 0.30f)
                    line(0.44f, 0.88f, 0.44f, 0.16f)
                    line(0.64f, 0.88f, 0.64f, 0.38f)
                    line(0.82f, 0.88f, 0.74f, 0.24f)
                    line(0.12f, 0.88f, 0.90f, 0.88f)
                }
                Glyph.LAYERS -> {
                    line(0.50f, 0.14f, 0.90f, 0.38f); line(0.90f, 0.38f, 0.50f, 0.62f)
                    line(0.50f, 0.62f, 0.10f, 0.38f); line(0.10f, 0.38f, 0.50f, 0.14f)
                    line(0.14f, 0.62f, 0.50f, 0.84f); line(0.50f, 0.84f, 0.86f, 0.62f)
                }
                Glyph.CALENDAR -> {
                    drawRoundRect(tint, topLeft = Offset(w * 0.12f, h * 0.20f),
                        size = Size(w * 0.76f, h * 0.70f), cornerRadius = CornerRadius(w * 0.08f), style = stroke)
                    line(0.32f, 0.10f, 0.32f, 0.30f)
                    line(0.68f, 0.10f, 0.68f, 0.30f)
                    line(0.34f, 0.58f, 0.46f, 0.70f)
                    line(0.46f, 0.70f, 0.68f, 0.44f)
                }
                Glyph.HELP, Glyph.QUIZ -> {
                    drawCircle(tint, radius = w * 0.40f, center = Offset(w / 2, h / 2), style = stroke)
                }
                Glyph.MENU -> {
                    line(0.18f, 0.30f, 0.82f, 0.30f)
                    line(0.18f, 0.50f, 0.82f, 0.50f)
                    line(0.18f, 0.70f, 0.82f, 0.70f)
                }
                Glyph.MORE -> {
                    drawCircle(tint, radius = w * 0.075f, center = Offset(w * 0.50f, h * 0.24f))
                    drawCircle(tint, radius = w * 0.075f, center = Offset(w * 0.50f, h * 0.50f))
                    drawCircle(tint, radius = w * 0.075f, center = Offset(w * 0.50f, h * 0.76f))
                }
                Glyph.GRID -> {
                    // شبكة ٢×٢ (المزيد)
                    listOf(0.14f to 0.14f, 0.54f to 0.14f, 0.14f to 0.54f, 0.54f to 0.54f).forEach { (x, y) ->
                        drawRoundRect(tint, topLeft = Offset(w * x, h * y),
                            size = Size(w * 0.32f, h * 0.32f),
                            cornerRadius = CornerRadius(w * 0.07f), style = stroke)
                    }
                }
                Glyph.STORAGE -> {
                    // صينية تنزيل/تخزين
                    line(0.50f, 0.10f, 0.50f, 0.50f)
                    line(0.32f, 0.34f, 0.50f, 0.54f)
                    line(0.68f, 0.34f, 0.50f, 0.54f)
                    line(0.14f, 0.66f, 0.30f, 0.86f)
                    line(0.30f, 0.86f, 0.70f, 0.86f)
                    line(0.70f, 0.86f, 0.86f, 0.66f)
                }
                Glyph.NOTEBOOK -> {
                    // دفتر بسطور ولمعة ذكاء اصطناعي
                    drawRoundRect(tint, topLeft = Offset(w * 0.16f, h * 0.14f),
                        size = Size(w * 0.56f, h * 0.74f), cornerRadius = CornerRadius(w * 0.08f), style = stroke)
                    line(0.30f, 0.38f, 0.58f, 0.38f)
                    line(0.30f, 0.56f, 0.58f, 0.56f)
                    line(0.80f, 0.14f, 0.80f, 0.34f)
                    line(0.70f, 0.24f, 0.90f, 0.24f)
                }
                Glyph.EXAM -> {
                    // لوحة امتحان بعلامة صح
                    drawRoundRect(tint, topLeft = Offset(w * 0.22f, h * 0.14f),
                        size = Size(w * 0.56f, h * 0.76f), cornerRadius = CornerRadius(w * 0.08f), style = stroke)
                    line(0.40f, 0.14f, 0.60f, 0.14f)
                    line(0.36f, 0.56f, 0.47f, 0.68f)
                    line(0.47f, 0.68f, 0.66f, 0.40f)
                }
                Glyph.AUDIO -> {
                    // نغمة موسيقية (قصائد منشدة/صوتيات)
                    drawCircle(tint, radius = w * 0.15f, center = Offset(w * 0.34f, h * 0.76f), style = stroke)
                    drawCircle(tint, radius = w * 0.15f, center = Offset(w * 0.76f, h * 0.66f), style = stroke)
                    line(0.49f, 0.76f, 0.49f, 0.20f)
                    line(0.91f, 0.66f, 0.91f, 0.12f)
                    line(0.49f, 0.20f, 0.91f, 0.12f)
                }
                Glyph.VIDEO -> {
                    // شاشة بمثلث تشغيل (فيديوهات)
                    drawRoundRect(tint, topLeft = Offset(w * 0.10f, h * 0.20f),
                        size = Size(w * 0.80f, h * 0.60f), cornerRadius = CornerRadius(w * 0.10f), style = stroke)
                    line(0.42f, 0.36f, 0.42f, 0.64f)
                    line(0.42f, 0.36f, 0.68f, 0.50f)
                    line(0.42f, 0.64f, 0.68f, 0.50f)
                }
                Glyph.CLOCK -> {
                    // ساعة وضع التركيز
                    drawCircle(tint, radius = w * 0.40f, center = Offset(w / 2, h / 2), style = stroke)
                    line(0.50f, 0.50f, 0.50f, 0.28f)
                    line(0.50f, 0.50f, 0.66f, 0.58f)
                }
                Glyph.TARGET -> {
                    // هدف التركيز: دوائر متحدة المركز
                    drawCircle(tint, radius = w * 0.42f, center = Offset(w / 2, h / 2), style = stroke)
                    drawCircle(tint, radius = w * 0.26f, center = Offset(w / 2, h / 2), style = stroke)
                    drawCircle(tint, radius = w * 0.10f, center = Offset(w / 2, h / 2))
                }
                Glyph.IMAGE -> {
                    // صورة: إطار + شمس + جبل
                    drawRoundRect(tint, topLeft = Offset(w * 0.12f, h * 0.16f),
                        size = Size(w * 0.76f, h * 0.68f), cornerRadius = CornerRadius(w * 0.08f), style = stroke)
                    drawCircle(tint, radius = w * 0.09f, center = Offset(w * 0.32f, h * 0.36f), style = stroke)
                    line(0.16f, 0.78f, 0.42f, 0.52f)
                    line(0.42f, 0.52f, 0.58f, 0.66f)
                    line(0.58f, 0.66f, 0.72f, 0.54f)
                    line(0.72f, 0.54f, 0.86f, 0.74f)
                }
            }
        }
        if (kind == Glyph.HELP) {
            Text("؟", color = tint, fontSize = (size.value * 0.62f).sp, fontWeight = FontWeight.Bold)
        }
        if (kind == Glyph.QUIZ) {
            // لمبة فكرة داخل الدائرة
            Canvas(Modifier.size(size)) {
                val w = this.size.width; val h = this.size.height
                drawCircle(tint, radius = w * 0.17f, center = Offset(w / 2, h * 0.42f),
                    style = Stroke(width = w * 0.08f, cap = StrokeCap.Round))
                drawLine(tint, Offset(w * 0.42f, h * 0.66f), Offset(w * 0.58f, h * 0.66f),
                    strokeWidth = w * 0.08f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.45f, h * 0.76f), Offset(w * 0.55f, h * 0.76f),
                    strokeWidth = w * 0.08f, cap = StrokeCap.Round)
            }
        }
    }
}


/**
 * أزرار موحّدة لكل الشاشات: نصّها دائماً سطر واحد (maxLines=1 + softWrap=false)
 * فلا يلتفّ منتصف الكلمة عمودياً أبداً («المراجعة الذكية»/«أسئلة» سابقاً).
 * أي زر جديد يجب أن يستخدم هذه المكوّنات لا Button الخام مباشرة.
 */
@Composable
fun SingleLineText(text: String, color: Color = Color.Unspecified, fontWeight: FontWeight? = null) {
    Text(text, color = color, fontWeight = fontWeight,
        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}

@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .background(
                if (enabled) brandBrush()
                else Brush.horizontalGradient(listOf(Palette.CardBorder, Palette.CardBorder))
            ),
        enabled = enabled,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent, contentColor = Palette.OnAccent,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Palette.TextSecondary),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) { SingleLineText(text, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun AppOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    OutlinedButton(
        onClick = onClick, modifier = modifier.heightIn(min = 44.dp), enabled = enabled,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, Palette.MenuBorder),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Accent),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
    ) { SingleLineText(text) }
}

@Composable
fun AppTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textColor: Color = Palette.Accent,
) {
    TextButton(
        onClick = onClick, modifier = modifier.heightIn(min = 40.dp), enabled = enabled,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.textButtonColors(contentColor = textColor),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
    ) { SingleLineText(text) }
}

/** شريحة اختيار (مرحلة/صف/تبويب): المختارة خضراء ممتلئة، وغيرها محدّدة. */
@Composable
fun ChipButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (selected) {
        Button(
            onClick = onClick, modifier = modifier.heightIn(min = 42.dp),
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, Palette.Cyan),
            colors = ButtonDefaults.buttonColors(
                containerColor = Palette.Accent, contentColor = Palette.OnAccent),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) { SingleLineText(text, fontWeight = FontWeight.SemiBold) }
    } else {
        OutlinedButton(
            onClick = onClick, modifier = modifier.heightIn(min = 42.dp),
            shape = RoundedCornerShape(50),
            border = BorderStroke(1.dp, Palette.MenuBorder),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Palette.Accent),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) { SingleLineText(text) }
    }
}

/**
 * زر دائري علوي موحّد: نفس الحجم والسطح والحدّ وتمركز الأيقونة في كل
 * الشاشات (الشريط الرئيسي وشريط القارئ)، وتموّج أخضر عند اللمس.
 */
@Composable
fun TopCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    containerColor: Color = Palette.TopButton,
    content: @Composable () -> Unit,
) {
    Box(
        modifier.size(size).clip(CircleShape)
            .background(containerColor)
            .border(1.dp, Palette.MenuBorder, CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = rememberRipple(color = Palette.Accent.copy(alpha = 0.30f)),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** عنصر قائمة علوية: أيقونة خضراء في مربع مظلّل + نص سطر واحد + تموّج أخضر. */
@Composable
fun AppMenuItem(glyph: Glyph, text: String, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
        modifier = Modifier.fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = rememberRipple(color = Palette.Accent.copy(alpha = 0.22f)),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(Palette.AccentTint),
            contentAlignment = Alignment.Center,
        ) { GlyphIcon(glyph, Palette.Accent, 22.dp) }
        Spacer(Modifier.width(12.dp))
        SingleLineText(text, color = Palette.TextPrimary, fontWeight = FontWeight.SemiBold)
    }
}
