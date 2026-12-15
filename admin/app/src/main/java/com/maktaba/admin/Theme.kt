package com.maktaba.admin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** لوحة التصميم الداكن — نفس هوية تطبيق الطلاب: تدرّج أخضر←سماوي
 *  (شعار ٦) فوق قاعدة داكنة، مع شارة «أدمن» للتمييز. */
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
    val OnAccent = Color(0xFF06240F)
    val Error = Color(0xFFFF8A80)
}

/** تدرّج الهوية أخضر←سماوي. */
fun brandBrush(): Brush = Brush.horizontalGradient(listOf(Palette.Accent, Palette.Cyan))

/** شعار مكتبة الروّاد بنسخة الأدمن (شارة «أدمن» وحلقة سماوية). */
@Composable
fun BrandLogo(size: Dp = 44.dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.logo_brand),
        contentDescription = "شعار أدمن مكتبة الروّاد",
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(RoundedCornerShape(size * 0.28f))
            .border(1.dp, Palette.Cyan.copy(alpha = 0.6f), RoundedCornerShape(size * 0.28f)),
    )
}

/** شارة «أدمن» واضحة حتى لا يُخلط هذا التطبيق بتطبيق الطلاب. */
@Composable
fun AdminBadge(modifier: Modifier = Modifier) {
    Box(
        modifier.clip(RoundedCornerShape(50)).background(brandBrush())
            .padding(horizontal = 12.dp, vertical = 3.dp)
    ) {
        Text("أدمن", color = Palette.OnAccent, fontSize = 12.sp,
            fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

enum class Glyph { DOC, DOWNLOAD, CHEVRON, LIBRARY, LAYERS, CALENDAR, HELP, QUIZ, BOOK, STAR, CHECK, SHIELD, BELL }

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
                Glyph.STAR -> {
                    line(0.50f,0.12f,0.62f,0.40f); line(0.62f,0.40f,0.90f,0.42f)
                    line(0.90f,0.42f,0.68f,0.60f); line(0.68f,0.60f,0.76f,0.88f)
                    line(0.76f,0.88f,0.50f,0.72f); line(0.50f,0.72f,0.24f,0.88f)
                    line(0.24f,0.88f,0.32f,0.60f); line(0.32f,0.60f,0.10f,0.42f)
                    line(0.10f,0.42f,0.38f,0.40f); line(0.38f,0.40f,0.50f,0.12f)
                }
                Glyph.CHECK -> { line(0.16f,0.54f,0.40f,0.78f); line(0.40f,0.78f,0.86f,0.24f) }
                Glyph.SHIELD -> {
                    line(0.50f,0.08f,0.84f,0.20f); line(0.84f,0.20f,0.84f,0.50f)
                    line(0.84f,0.50f,0.50f,0.92f); line(0.50f,0.92f,0.16f,0.50f)
                    line(0.16f,0.50f,0.16f,0.20f); line(0.16f,0.20f,0.50f,0.08f)
                    line(0.36f,0.50f,0.47f,0.62f); line(0.47f,0.62f,0.66f,0.36f)
                }
                Glyph.BELL -> {
                    // جرس إشعارات: قبة + حافة + لسان
                    drawArc(tint, startAngle = 180f, sweepAngle = 180f, useCenter = false,
                        topLeft = Offset(w * 0.26f, h * 0.18f), size = Size(w * 0.48f, h * 0.48f),
                        style = stroke)
                    line(0.26f, 0.42f, 0.26f, 0.68f)
                    line(0.74f, 0.42f, 0.74f, 0.68f)
                    line(0.14f, 0.74f, 0.86f, 0.74f)
                    line(0.50f, 0.08f, 0.50f, 0.18f)
                    drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.50f, h * 0.87f))
                }
                Glyph.HELP, Glyph.QUIZ -> {
                    drawCircle(tint, radius = w * 0.40f, center = Offset(w / 2, h / 2), style = stroke)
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
