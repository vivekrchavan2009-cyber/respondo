package com.respondo.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.respondo.app.ui.theme.LocalRC
import com.respondo.app.ui.theme.LocalUiPower
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@Composable
private fun loopState(from: Float, to: Float, ms: Int, reverse: Boolean, label: String): State<Float> =
    rememberInfiniteTransition(label = label).animateFloat(
        from, to, infiniteRepeatable(tween(ms, easing = LinearEasing), if (reverse) RepeatMode.Reverse else RepeatMode.Restart), label = label,
    )

private class Particle(val x: Float, val y: Float, val r: Float, val laps: Int, val twinkle: Int, val phase: Float)

@Composable
fun AuroraBackground(content: @Composable BoxScope.() -> Unit) {
    val rc = LocalRC.current
    val particles = remember {
        List(48) { Particle(Random.nextFloat(), Random.nextFloat(), 0.8f + Random.nextFloat() * 2f, 1 + Random.nextInt(3), 3 + Random.nextInt(6), Random.nextFloat() * 6.28f) }
    }
    val animate = LocalUiPower.current.animate
    val tState = if (animate) loopState(0f, 1f, 90_000, false, "bg") else remember { mutableStateOf(0f) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(rc.bg2, rc.bg, rc.bg)))) {
        Canvas(Modifier.fillMaxSize()) {
            val t = tState.value
            val c1 = Offset(size.width * 0.9f, size.height * 0.02f)
            drawCircle(Brush.radialGradient(listOf(rc.accent.copy(alpha = 0.22f), Color.Transparent), center = c1, radius = size.width), radius = size.width, center = c1)
            val c2 = Offset(size.width * 0.05f, size.height * 0.95f)
            drawCircle(Brush.radialGradient(listOf(rc.accent2.copy(alpha = 0.20f), Color.Transparent), center = c2, radius = size.width * 0.9f), radius = size.width * 0.9f, center = c2)
            particles.forEach { p ->
                val y = (((p.y - t * p.laps) % 1f) + 1f) % 1f
                val a = 0.22f + 0.30f * (0.5f + 0.5f * sin(2f * PI.toFloat() * p.twinkle * t + p.phase))
                drawCircle(rc.accent.copy(alpha = a), radius = p.r.dp.toPx(), center = Offset(p.x * size.width, y * size.height))
            }
        }
        content()
    }
}

@Composable
fun GlassCard(modifier: Modifier = Modifier, borderTint: Color? = null, padding: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) {
    val rc = LocalRC.current
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.04f))))
            .border(1.dp, Brush.linearGradient(listOf((borderTint ?: rc.accent).copy(alpha = 0.45f), Color.White.copy(alpha = 0.06f))), shape)
            .padding(padding),
        content = content,
    )
}

@Composable
fun GlowText(text: String, color: Color, size: TextUnit, weight: FontWeight = FontWeight.Light, modifier: Modifier = Modifier, spacing: TextUnit = TextUnit.Unspecified) {
    Text(
        text, modifier = modifier, textAlign = TextAlign.Center, maxLines = 1,
        style = TextStyle(
            color = color, fontSize = size, fontWeight = weight, letterSpacing = spacing,
            fontFeatureSettings = "tnum", shadow = Shadow(color.copy(alpha = 0.85f), blurRadius = 28f),
        ),
    )
}

@Composable
fun SectionLabel(text: String) {
    Text(text.uppercase(), color = LocalRC.current.dim, fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
fun NeonButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = LocalRC.current.accent,
    enabled: Boolean = true, filled: Boolean = true, height: Dp = 54.dp, fontSize: TextUnit = 14.sp,
) {
    val rc = LocalRC.current
    val shape = RoundedCornerShape(height / 2)
    val a = if (enabled) 1f else 0.35f
    Box(
        modifier
            .height(height)
            .alpha(a)
            .then(if (enabled && filled) Modifier.shadow(18.dp, shape, ambientColor = color, spotColor = color) else Modifier)
            .clip(shape)
            .background(if (filled) Brush.horizontalGradient(listOf(color, color.copy(alpha = 0.75f))) else Brush.linearGradient(listOf(color.copy(alpha = 0.12f), color.copy(alpha = 0.05f))))
            .border(1.dp, color.copy(alpha = if (filled) 0.0f else 0.6f), shape)
            .clickable(enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (filled) rc.bg else color, fontWeight = FontWeight.Bold, fontSize = fontSize, letterSpacing = 1.5.sp, maxLines = 1)
    }
}

@Composable
fun StatusPill(label: String, color: Color, pulse: Boolean) {
    val animate = LocalUiPower.current.animate
    val aState = if (animate && pulse) loopState(1f, 0.25f, 800, true, "pill") else remember { mutableStateOf(1f) }
    Row(
        Modifier.clip(CircleShape).background(color.copy(alpha = 0.14f)).border(1.dp, color.copy(alpha = 0.5f), CircleShape).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).alpha(aState.value).clip(CircleShape).background(color))
        Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, maxLines = 1)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val rc = LocalRC.current
    val shape = RoundedCornerShape(50)
    Box(
        modifier.clip(shape)
            .background(if (selected) rc.accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, if (selected) rc.accent else Color.White.copy(alpha = 0.12f), shape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) rc.accent else rc.text, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun CountdownRing(progress: Float, color: Color, pulse: Boolean, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(450), label = "ring")
    val animate = LocalUiPower.current.animate
    val glowState = if (animate && pulse) loopState(0.15f, 0.45f, 900, true, "ringPulse") else remember { mutableStateOf(0.3f) }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val stroke = 12.dp.toPx()
            val inset = stroke * 1.6f
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val tl = Offset(inset, inset)
            // tick marks
            val r = size.minDimension / 2f
            for (i in 0 until 60) {
                val ang = (i * 6f - 90f) * PI.toFloat() / 180f
                val len = if (i % 5 == 0) 9.dp.toPx() else 5.dp.toPx()
                val o = Offset(center.x + cos(ang) * r, center.y + sin(ang) * r)
                val n = Offset(center.x + cos(ang) * (r - len), center.y + sin(ang) * (r - len))
                drawLine(color.copy(alpha = if (i % 5 == 0) 0.45f else 0.18f), o, n, strokeWidth = 1.5.dp.toPx())
            }
            drawArc(Color.White.copy(alpha = 0.06f), -90f, 360f, false, tl, arcSize, style = Stroke(stroke))
            if (animated > 0.001f) {
                drawArc(color.copy(alpha = if (pulse) glowState.value else 0.22f), -90f, 360f * animated, false, tl, arcSize, style = Stroke(stroke * 2.4f, cap = StrokeCap.Round))
                rotate(-90f) {
                    drawArc(Brush.sweepGradient(listOf(color.copy(alpha = 0.55f), color)), 0f, 360f * animated, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
        }
        content()
    }
}

@Composable
fun RespondoLogo(size: Dp = 34.dp) {
    val rc = LocalRC.current
    Canvas(Modifier.size(size)) {
        val s = Stroke(width = size.toPx() * 0.09f, cap = StrokeCap.Round)
        drawCircle(rc.accent.copy(alpha = 0.25f), radius = this.size.minDimension / 2f, style = Stroke(this.size.minDimension * 0.2f))
        drawCircle(Brush.linearGradient(listOf(rc.accent, rc.accent2)), radius = this.size.minDimension * 0.42f, style = s)
        val w = this.size.width; val h = this.size.height
        drawLine(Color.White, Offset(w * 0.32f, h * 0.52f), Offset(w * 0.45f, h * 0.65f), strokeWidth = s.width, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.45f, h * 0.65f), Offset(w * 0.69f, h * 0.36f), strokeWidth = s.width, cap = StrokeCap.Round)
    }
}
