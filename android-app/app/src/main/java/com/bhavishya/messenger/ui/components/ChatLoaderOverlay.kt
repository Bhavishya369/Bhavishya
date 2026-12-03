package com.bhavishya.messenger.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bhavishya.messenger.ui.theme.LatoFontFamily
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure Jetpack Compose vector Canvas reproduction of `#loader` (`v44`) from `login.html` + `login.css` + `login.js`:
 * - Light (#eef0ff -> #dfe4ff, ink #8d99f0) & Dark (#292537 -> #111215, ink #a98bff) modes
 * - Speech-bubble mascot with blinking eyes, rosy cheeks, striped straw, and juice cup with liquid wave
 * - Floating musical notes, twinkling stars / crescent moon in dark mode, pastel bubbles, scrolling "hahaha" cards
 * - Bottom status pill + percent & rising balloon pulling up the wavy curtain reveal (`revealProgress`)
 */
@Composable
fun ChatLoaderOverlay(
    visible: Boolean,
    isDark: Boolean,
    statusText: String,
    progressPercent: Int,
    revealProgress: Float, // 0f = covered, 1f = curtain pulled off screen
    modifier: Modifier = Modifier
) {
    if (!visible && revealProgress >= 0.99f) return

    val animatedProgress by animateFloatAsState(
        targetValue = progressPercent.coerceIn(0, 100) / 100f,
        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
        label = "loaderProgress"
    )

    val infinite = rememberInfiniteTransition(label = "chatLoaderAnim")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart),
        label = "phase"
    )
    val scrollCardProgress by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "cardScroll"
    )
    val blinkVal by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3400, easing = LinearEasing), RepeatMode.Restart),
        label = "blink"
    )

    val bgTop = if (isDark) Color(0xFF292537) else Color(0xFFEEF0FF)
    val bgBottom = if (isDark) Color(0xFF111215) else Color(0xFFDFE4FF)
    val inkColor = if (isDark) Color(0xFFA98BFF) else Color(0xFF8D99F0)
    val bubbleFill = if (isDark) Color(0xFF24232E) else Color.White
    val cardBg = if (isDark) Color(0xFF2A2B32) else Color.White
    val juiceColor = if (isDark) Color(0xFFA98BFF) else Color(0xFFA7B3FF)
    val cheekColor = Color(0xFFFFB2C1)
    val textColor = if (isDark) Color(0xFFDFD6FF) else Color(0xFF6B78D6)

    val textMeasurer = rememberTextMeasurer()

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(bottom = 0.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val curtainShiftY = -h * 1.15f * revealProgress

            // Wavy curtain backdrop path
            val curtainBottomY = (h + curtainShiftY).coerceAtLeast(-40f)
            if (curtainBottomY <= 0f) return@Canvas

            val curtainPath = Path().apply {
                moveTo(0f, 0f)
                lineTo(w, 0f)
                lineTo(w, curtainBottomY)
                if (revealProgress > 0.01f) {
                    val waves = 6
                    val segW = w / waves
                    for (i in waves downTo 1) {
                        val x2 = (i - 1) * segW
                        val cx = x2 + segW * 0.5f
                        val amp = 22f * sin(phase + i * 0.8f)
                        quadraticTo(cx, curtainBottomY + amp, x2, curtainBottomY)
                    }
                } else {
                    lineTo(0f, curtainBottomY)
                }
                close()
            }

            drawPath(
                path = curtainPath,
                brush = Brush.verticalGradient(listOf(bgTop, bgBottom))
            )

            // Dark mode moon & stars
            if (isDark) {
                val starCoords = listOf(
                    0.12f to 0.14f, 0.28f to 0.09f, 0.75f to 0.11f,
                    0.88f to 0.22f, 0.18f to 0.34f, 0.83f to 0.38f
                )
                starCoords.forEachIndexed { idx, (sx, sy) ->
                    val alpha = 0.35f + 0.45f * ((sin(phase + idx * 1.3f) + 1f) * 0.5f)
                    drawCircle(
                        color = Color(0xFFDCD6FF).copy(alpha = alpha),
                        radius = 3.5f + (idx % 2) * 2f,
                        center = Offset(w * sx, h * sy + curtainShiftY)
                    )
                }
                val moonCenter = Offset(w * 0.80f, h * 0.16f + curtainShiftY)
                drawCircle(color = Color(0xFFE9E2FF).copy(alpha = 0.85f), radius = 28f, center = moonCenter)
                drawCircle(color = bgTop, radius = 24f, center = moonCenter + Offset(10f, -6f))
            }

            // Scrolling "hahaha" cards in background
            val cardSpecs = listOf(
                0.08f to 0f,
                0.70f to 0.42f,
                0.14f to 0.72f
            )
            cardSpecs.forEachIndexed { idx, (xFrac, offsetFrac) ->
                val yNorm = ((scrollCardProgress + offsetFrac) % 1f)
                val cy = h * (1.05f - yNorm * 1.15f) + curtainShiftY
                val cx = w * xFrac
                val cw = 132.dp.toPx()
                val ch = 44.dp.toPx()
                val alpha = (1f - kotlin.math.abs(yNorm - 0.5f) * 1.8f).coerceIn(0f, 0.42f)
                if (alpha > 0.02f) {
                    drawRoundRect(
                        color = cardBg.copy(alpha = alpha),
                        topLeft = Offset(cx, cy),
                        size = Size(cw, ch),
                        cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                    )
                    drawCircle(
                        color = inkColor.copy(alpha = alpha),
                        radius = 10.dp.toPx(),
                        center = Offset(cx + 18.dp.toPx(), cy + ch * 0.5f)
                    )
                    val label = if (idx % 2 == 0) "hahaha" else "secret..."
                    val labelTopLeft = Offset(cx + 36.dp.toPx(), cy + 13.dp.toPx())
                    if (labelTopLeft.x in 0f..w && labelTopLeft.y in 0f..h) {
                        drawText(
                            textMeasurer = textMeasurer,
                            text = label,
                            topLeft = labelTopLeft,
                            style = TextStyle(
                                color = inkColor.copy(alpha = alpha * 1.5f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = LatoFontFamily
                            )
                        )
                    }
                }
            }

            // Center Mascot Scene
            val centerX = w * 0.5f
            val centerY = h * 0.47f + curtainShiftY
            val floatDy = sin(phase) * 9.dp.toPx()

            // Mascot outer speech-bubble head
            val bubbleW = 148.dp.toPx()
            val bubbleH = 126.dp.toPx()
            val bLeft = centerX - bubbleW * 0.5f
            val bTop = centerY - bubbleH * 0.55f + floatDy

            val mascotPath = Path().apply {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        left = bLeft,
                        top = bTop,
                        right = bLeft + bubbleW,
                        bottom = bTop + bubbleH,
                        cornerRadius = CornerRadius(52.dp.toPx(), 52.dp.toPx())
                    )
                )
            }
            drawPath(mascotPath, color = bubbleFill)
            drawPath(mascotPath, color = inkColor, style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

            // Speech bubble tail
            val tailPath = Path().apply {
                moveTo(bLeft + 26.dp.toPx(), bTop + bubbleH - 4.dp.toPx())
                lineTo(bLeft + 10.dp.toPx(), bTop + bubbleH + 18.dp.toPx())
                lineTo(bLeft + 46.dp.toPx(), bTop + bubbleH - 2.dp.toPx())
            }
            drawPath(tailPath, color = bubbleFill)
            drawPath(tailPath, color = inkColor, style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

            // Eyes (blink near blinkVal in 0.92..0.98)
            val isBlinking = blinkVal > 0.93f
            val eyeY = bTop + 48.dp.toPx()
            val eyeRadius = 7.dp.toPx()
            listOf(centerX - 24.dp.toPx(), centerX + 24.dp.toPx()).forEach { ex ->
                if (isBlinking) {
                    drawLine(
                        color = inkColor,
                        start = Offset(ex - eyeRadius, eyeY),
                        end = Offset(ex + eyeRadius, eyeY),
                        strokeWidth = 3.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                } else {
                    drawCircle(color = inkColor, radius = eyeRadius, center = Offset(ex, eyeY))
                    drawCircle(color = Color.White, radius = 2.2.dp.toPx(), center = Offset(ex - 2.dp.toPx(), eyeY - 2.dp.toPx()))
                }
            }

            // Rosy cheeks
            drawCircle(color = cheekColor.copy(alpha = 0.7f), radius = 8.dp.toPx(), center = Offset(centerX - 38.dp.toPx(), eyeY + 15.dp.toPx()))
            drawCircle(color = cheekColor.copy(alpha = 0.7f), radius = 8.dp.toPx(), center = Offset(centerX + 38.dp.toPx(), eyeY + 15.dp.toPx()))

            // Little 'o' sipping mouth
            drawCircle(color = inkColor, radius = 4.5.dp.toPx(), center = Offset(centerX, eyeY + 20.dp.toPx()))

            // Juice Cup in front right
            val cupW = 48.dp.toPx()
            val cupH = 56.dp.toPx()
            val cupLeft = centerX + 30.dp.toPx()
            val cupTop = bTop + bubbleH - 20.dp.toPx()

            // Straw from mouth to cup
            drawLine(
                color = inkColor,
                start = Offset(centerX + 3.dp.toPx(), eyeY + 21.dp.toPx()),
                end = Offset(cupLeft + cupW * 0.5f, cupTop + 12.dp.toPx()),
                strokeWidth = 5.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Cup liquid wave
            val waveY = cupTop + 20.dp.toPx() + sin(phase * 2f) * 3.dp.toPx()
            drawRoundRect(
                color = bubbleFill,
                topLeft = Offset(cupLeft, cupTop),
                size = Size(cupW, cupH),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
            )
            drawRoundRect(
                color = juiceColor.copy(alpha = 0.78f),
                topLeft = Offset(cupLeft + 4.dp.toPx(), waveY),
                size = Size(cupW - 8.dp.toPx(), (cupTop + cupH - waveY - 4.dp.toPx()).coerceAtLeast(8f)),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )
            drawRoundRect(
                color = inkColor,
                topLeft = Offset(cupLeft, cupTop),
                size = Size(cupW, cupH),
                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                style = Stroke(width = 4.dp.toPx())
            )

            // Floating Musical Notes
            val noteOffsets = listOf(
                Triple(-62.dp.toPx(), -58.dp.toPx(), "♪"),
                Triple(68.dp.toPx(), -66.dp.toPx(), "♫"),
                Triple(86.dp.toPx(), -22.dp.toPx(), "♪")
            )
            noteOffsets.forEachIndexed { i, (nx, ny, glyph) ->
                val bob = sin(phase + i * 1.4f) * 8.dp.toPx()
                val alpha = 0.5f + 0.45f * ((sin(phase + i) + 1f) * 0.5f)
                val noteTopLeft = Offset(centerX + nx, bTop + ny + bob)
                if (noteTopLeft.x in 0f..w && noteTopLeft.y in 0f..h) {
                    drawText(
                        textMeasurer = textMeasurer,
                        text = glyph,
                        topLeft = noteTopLeft,
                        style = TextStyle(
                            color = inkColor.copy(alpha = alpha),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }

            // Rising Balloon on curtain reveal
            if (revealProgress > 0.01f) {
                val balloonX = w * 0.5f
                val balloonY = curtainBottomY + 24.dp.toPx()
                drawLine(
                    color = inkColor,
                    start = Offset(balloonX, balloonY + 18.dp.toPx()),
                    end = Offset(balloonX, curtainBottomY),
                    strokeWidth = 2.5.dp.toPx()
                )
                drawOval(
                    color = inkColor,
                    topLeft = Offset(balloonX - 18.dp.toPx(), balloonY - 22.dp.toPx()),
                    size = Size(36.dp.toPx(), 44.dp.toPx())
                )
            }
        }

        // Bottom Status Pill (fades smoothly during curtain reveal)
        if (revealProgress < 0.35f) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 52.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val pulseAlpha = 0.45f + 0.55f * ((sin(phase * 1.8f) + 1f) * 0.5f)
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(inkColor.copy(alpha = pulseAlpha))
                    )
                    Text(
                        text = "$statusText ${(animatedProgress * 100).toInt()}%",
                        color = textColor,
                        fontFamily = LatoFontFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .size(width = 180.dp, height = 5.dp)
                        .clip(CircleShape)
                        .background(inkColor.copy(alpha = 0.22f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Transparent)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(animatedProgress.coerceAtLeast(0.05f))
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(inkColor)
                        )
                    }
                }
            }
        }
    }
}
