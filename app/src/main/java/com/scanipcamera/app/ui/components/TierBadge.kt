package com.scanipcamera.app.ui.components

import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scanipcamera.app.data.ddns.TierIcon
import com.scanipcamera.app.data.ddns.TierStyle

/** Hệ thống tắt hoạt ảnh (Tuỳ chọn nhà phát triển / Hỗ trợ tiếp cận) thì huy hiệu đứng yên, giống web. */
@Composable
fun rememberReduceMotion(): Boolean {
    val cr = LocalContext.current.contentResolver
    return remember { Settings.Global.getFloat(cr, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

private fun Long.toColor() = Color(this.toInt())
private fun Color.isLight() = (0.299f * red + 0.587f * green + 0.114f * blue) * 255f > 150f

private val FIXED = mutableStateOf(0f)

@Composable
private fun InfiniteTransition.loop(ms: Int, still: Boolean, from: Float = 0f, to: Float = 1f, linear: Boolean = true): State<Float> =
    if (still) FIXED else animateFloat(from, to, infiniteRepeatable(tween(ms, easing = if (linear) LinearEasing else FastOutSlowInEasing)), label = "tb$ms")

@Composable
private fun InfiniteTransition.pingPong(ms: Int, still: Boolean): State<Float> =
    if (still) FIXED else animateFloat(0f, 1f, infiniteRepeatable(tween(ms, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "tp$ms")

/**
 * Huy hiệu gói kiểu thẻ hologram (giống `tier-badge.css` của trang web): nổi lên xuống, dải sáng kim loại quét ngang,
 * thỉnh thoảng lật 3D, và hiệu ứng riêng từng hạng.
 */
@Composable
fun TierBadge(style: TierStyle, modifier: Modifier = Modifier) {
    val still = rememberReduceMotion()
    val t = rememberInfiniteTransition(label = "tierBadge")
    val float = t.pingPong(2000, still)                       // tb-float 4s (đi + về)
    val foil = t.loop(3000, still)                            // tb-foil 3s
    val flip = if (still) FIXED else t.animateFloat(0f, 360f, infiniteRepeatable(keyframes {
        durationMillis = 6000; 0f at 0; 0f at 5200; 360f at 6000 using FastOutSlowInEasing
    }), label = "tbFlip")                                     // tb-flip 6s
    val aura = t.pingPong(1300, still)                        // tb-aura 2.6s
    val spinSlow = t.loop(9000, still, 0f, 360f)              // tb-spin 9s
    val aurora = t.loop(6000, still)                          // tb-aurora 6s
    val ember = t.loop(2200, still)                           // tb-ember 2.2s
    val twinkle = t.loop(1900, still)                         // tb-twinkle 1.9s

    val base = style.color.toColor()
    val light = base.isLight()
    val fg = if (light) Color(0xFF1F2937) else Color.White
    val shape = RoundedCornerShape(12.dp)
    val glow = if (style.icon == TierIcon.CROWN || style.icon == TierIcon.DIAMOND) 0.35f + 0.4f * aura.value else 0.25f

    Box(
        modifier
            .height(44.dp)
            .widthIn(min = 116.dp)
            .graphicsLayer {
                translationY = (float.value - 0.5f) * 4.dp.toPx()
                rotationY = flip.value
                cameraDistance = 12f * density
            }
            .border(1.5.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = glow), base, Color.White.copy(alpha = glow))), shape)
            .clip(shape)
            .background(
                if (style.icon == TierIcon.DIAMOND) Brush.linearGradient(
                    listOf(lerp(base, Color(0xFF4F46E5), 0.35f + 0.3f * aurora.value), base, lerp(base, Color(0xFF0EA5E9), 0.25f + 0.25f * (1 - aurora.value)))
                ) else Brush.linearGradient(listOf(lerp(base, Color.White, 0.28f), base, lerp(base, Color.Black, 0.22f)))
            )
            .drawWithContent {
                // Lớp sau biểu tượng
                when (style.icon) {
                    TierIcon.CROWN -> drawRays(Offset(26.dp.toPx(), size.height / 2), size.height * 1.1f, spinSlow.value, Color.White.copy(alpha = 0.18f))
                    TierIcon.DIAMOND -> drawAurora(aurora.value)
                    else -> {}
                }
                drawContent()
                // Lớp trước: hạt bay / lấp lánh
                when (style.icon) {
                    TierIcon.SHIELD -> drawEmbers(ember.value)
                    TierIcon.STARS -> drawGlints(twinkle.value, 4)
                    TierIcon.DIAMOND -> drawGlints(twinkle.value, 3)
                    else -> {}
                }
                if (style.icon != TierIcon.HOURGLASS) drawFoil(foil.value)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(26.dp).graphicsLayer { if (style.icon == TierIcon.HOURGLASS) rotationZ = spinSlow.value }) {
                drawTierIcon(style.icon, fg)
            }
            Spacer(Modifier.width(8.dp))
            Text(style.name.uppercase(), color = fg, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, letterSpacing = 1.sp, maxLines = 1)
        }
    }
}

/** Avatar trên thanh tiêu đề: chữ cái đầu tên tài khoản, có vòng sáng màu gói chạy quanh. Chưa đăng nhập: biểu tượng người. */
@Composable
fun TierAvatar(initial: String?, style: TierStyle?, size: Dp = 28.dp, modifier: Modifier = Modifier) {
    val still = rememberReduceMotion()
    val spin = rememberInfiniteTransition(label = "avatar").loop(3000, still || style == null, 0f, 360f)
    val ring = style?.color?.toColor()
    Box(
        modifier.size(size + 6.dp).drawWithContent {
            if (ring != null) rotate(spin.value) {
                drawCircle(
                    Brush.sweepGradient(listOf(ring.copy(alpha = 0.15f), ring, Color.White, ring, ring.copy(alpha = 0.15f))),
                    radius = this.size.minDimension / 2 - 1.5.dp.toPx(), style = Stroke(3.dp.toPx())
                )
            }
            drawContent()
        },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(size).clip(CircleShape).background(ring ?: MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            if (initial.isNullOrBlank()) {
                Icon(Icons.Default.Person, contentDescription = "Tài khoản", tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(size * 0.7f))
            } else {
                Text(
                    initial.take(1).uppercase(), fontWeight = FontWeight.Bold, fontSize = (size.value * 0.45f).sp,
                    color = if (ring == null) MaterialTheme.colorScheme.onPrimaryContainer else if (ring.isLight()) Color(0xFF1F2937) else Color.White
                )
            }
        }
    }
}

// ---------------- Vẽ hiệu ứng ----------------

private fun DrawScope.drawFoil(p: Float) {
    val w = size.width
    val x = -w * 0.6f + p * w * 2.2f
    drawRect(Brush.linearGradient(
        listOf(Color.Transparent, Color.White.copy(alpha = 0.38f), Color.Transparent),
        start = Offset(x - w * 0.25f, 0f), end = Offset(x + w * 0.25f, size.height)
    ))
}

private fun DrawScope.drawRays(c: Offset, r: Float, deg: Float, color: Color) = rotate(deg, c) {
    for (i in 0 until 12) {
        val a = Math.toRadians(i * 30.0)
        val b = Math.toRadians(i * 30.0 + 12)
        val p = Path().apply {
            moveTo(c.x, c.y)
            lineTo(c.x + r * Math.cos(a).toFloat(), c.y + r * Math.sin(a).toFloat())
            lineTo(c.x + r * Math.cos(b).toFloat(), c.y + r * Math.sin(b).toFloat())
            close()
        }
        drawPath(p, color)
    }
}

private fun DrawScope.drawAurora(p: Float) {
    val w = size.width
    drawCircle(Brush.radialGradient(listOf(Color(0xFF22D3EE).copy(alpha = 0.45f), Color.Transparent), Offset(w * (0.2f + 0.6f * p), 0f), w * 0.45f), w * 0.45f, Offset(w * (0.2f + 0.6f * p), 0f))
    drawCircle(Brush.radialGradient(listOf(Color(0xFFA855F7).copy(alpha = 0.5f), Color.Transparent), Offset(w * (0.8f - 0.6f * p), size.height), w * 0.45f), w * 0.45f, Offset(w * (0.8f - 0.6f * p), size.height))
}

private fun DrawScope.drawEmbers(p: Float) {
    for (i in 0 until 4) {
        val q = (p + i / 4f) % 1f
        val x = size.width * (0.18f + 0.2f * i)
        val y = size.height * (1f - q)
        drawCircle(Color(0xFFFDBA74).copy(alpha = (1f - q) * 0.9f), radius = 1.8.dp.toPx() * (1f - q * 0.5f), center = Offset(x, y))
    }
}

private fun DrawScope.drawGlints(p: Float, n: Int) {
    for (i in 0 until n) {
        val q = (p + i / n.toFloat()) % 1f
        val a = if (q < 0.5f) q * 2 else (1 - q) * 2
        val c = Offset(size.width * (0.3f + 0.6f * ((i * 0.37f) % 1f)), size.height * (0.25f + 0.5f * ((i * 0.61f) % 1f)))
        val r = 4.dp.toPx() * a
        val star = Path().apply {
            moveTo(c.x, c.y - r); lineTo(c.x + r * 0.25f, c.y - r * 0.25f); lineTo(c.x + r, c.y); lineTo(c.x + r * 0.25f, c.y + r * 0.25f)
            lineTo(c.x, c.y + r); lineTo(c.x - r * 0.25f, c.y + r * 0.25f); lineTo(c.x - r, c.y); lineTo(c.x - r * 0.25f, c.y - r * 0.25f); close()
        }
        drawPath(star, Color.White.copy(alpha = a))
    }
}

// Biểu tượng lấy đúng đường vẽ trong tier-badge.js (viewBox gốc), co giãn vừa khung.
private val SHIELD = "M8 1L14 3.5V8C14 11.8 11.4 14.4 8 15.3C4.6 14.4 2 11.8 2 8V3.5Z"
private val STAR1 = "M6.5 2L8 5.3L11.5 5.7L8.9 8.1L9.6 11.6L6.5 9.8L3.4 11.6L4.1 8.1L1.5 5.7L5 5.3Z"
private val STAR2 = "M14.5 5L15.6 7.4L18.2 7.7L16.3 9.5L16.8 12.1L14.5 10.8L12.2 12.1L12.7 9.5L10.8 7.7L13.4 7.4Z"
private val CROWN = "M1 4L4.3 7.2L8 1.5L11.7 7.2L15 4L13.6 12.5H2.4Z"
private val HOURGLASS = "M4 1.5h8M4 14.5h8M5 1.5c0 3.5 6 3.5 6 6.5s-6 3-6 6.5M11 1.5c0 3.5-6 3.5-6 6.5s6 3 6 6.5"
private val DIAMOND = listOf(
    "M4 0L6.5 5H0Z" to 0xFFC7D2FE, "M4 0H14L11.5 5H6.5Z" to 0xFFEEF2FF, "M14 0L18 5H11.5Z" to 0xFFA5B4FC,
    "M0 5H6.5L9 16Z" to 0xFF818CF8, "M6.5 5H11.5L9 16Z" to 0xFFE0E7FF, "M11.5 5H18L9 16Z" to 0xFF6366F1
)

private fun path(d: String) = PathParser().parsePathString(d).toPath()

private fun DrawScope.fit(vw: Float, vh: Float, block: DrawScope.() -> Unit) {
    val s = minOf(size.width / vw, size.height / vh)
    translate((size.width - vw * s) / 2, (size.height - vh * s) / 2) { scale(s, s, Offset.Zero) { block() } }
}

private fun DrawScope.drawTierIcon(icon: TierIcon, fg: Color) = when (icon) {
    TierIcon.HOURGLASS -> fit(16f, 16f) { drawPath(path(HOURGLASS), fg, style = Stroke(1.6f)) }
    TierIcon.SHIELD -> fit(16f, 16f) { drawPath(path(SHIELD), fg) }
    TierIcon.STARS -> fit(20f, 16f) { drawPath(path(STAR1), fg); drawPath(path(STAR2), fg) }
    TierIcon.CROWN -> fit(16f, 14f) { drawPath(path(CROWN), fg) }
    TierIcon.DIAMOND -> fit(18f, 16f) { DIAMOND.forEach { (d, c) -> drawPath(path(d), c.toColor()) } }
}

@Preview(showBackground = true)
@Composable
private fun TierBadgePreview() {
    androidx.compose.foundation.layout.Column(Modifier.padding(12.dp)) {
        listOf(
            TierStyle("free", "Miễn phí", 0xFF94A3B8, TierIcon.HOURGLASS), TierStyle("bronze", "Đồng", 0xFFB45309, TierIcon.SHIELD),
            TierStyle("silver", "Bạc", 0xFF9CA3AF, TierIcon.STARS), TierStyle("gold", "Vàng", 0xFFD4A017, TierIcon.CROWN),
            TierStyle("premium", "Premium", 0xFF1E1B4B, TierIcon.DIAMOND)
        ).forEach { TierBadge(it, Modifier.padding(4.dp)) }
        TierAvatar("T", TierStyle("premium", "Premium", 0xFF1E1B4B, TierIcon.DIAMOND))
    }
}
