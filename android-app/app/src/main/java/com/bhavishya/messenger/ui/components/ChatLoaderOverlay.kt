package com.bhavishya.messenger.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bhavishya.messenger.ui.theme.LatoFontFamily
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Pure Jetpack Compose vector Canvas reproduction of `#loader` (`v44`) from `login.html` / `login.css`:
 * - 430x680 choreographed coordinate stage across 6 acts (sing -> drink/drain -> gate scroll/gaze ->
 *   "hahaha" giggle -> ribbed balloon pop + ripples + "wooh!" -> wavy cloth hem lift & 8 speed streaks)
 * - Light & Dark mode palettes + dark-mode top-left crescent moon
 * - Bottom #loader-status dot + statusText only (no % counter or linear progress bar)
 * - Zero Path allocations inside Canvas draw pass
 */
@Composable
fun ChatLoaderOverlay(
    visible: Boolean,
    isDark: Boolean,
    statusText: String,
    @Suppress("UNUSED_PARAMETER") progressPercent: Int,
    revealProgress: Float,
    modifier: Modifier = Modifier
) {
    if (!visible && revealProgress >= 0.99f) return

    var elapsedMs by remember { mutableFloatStateOf(0f) }
    var gatePulseSec by remember { mutableFloatStateOf(0f) }
    val showLoop = visible || revealProgress < 0.99f

    LaunchedEffect(visible) {
        if (visible) {
            elapsedMs = 0f
        }
    }

    LaunchedEffect(showLoop) {
        if (!showLoop) return@LaunchedEffect
        var prevFrame = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            val dt = (now - prevFrame).coerceIn(0L, 64L).toFloat()
            prevFrame = now
            gatePulseSec += dt / 1000f
            if (revealProgress <= 0.01f && visible) {
                // Advance up to the v44 Gate at 47.74% (~7638ms)
                elapsedMs = (elapsedMs + dt).coerceAtMost(7638f)
            }
        }
    }

    // Normalized timeline t in 0f..1f
    val gateFraction = 0.4774f
    val preGateT = (elapsedMs / 16000f).coerceIn(0f, gateFraction)
    val postRevealT = revealProgress.coerceIn(0f, 1f)
    val timelineT = if (postRevealT > 0.005f || !visible) {
        gateFraction + (1f - gateFraction) * postRevealT
    } else {
        preGateT
    }

    // Wavy curtain lift starts cleanly during final reveal phase
    val curtainLift = if (revealProgress > 0.45f) {
        ((revealProgress - 0.45f) / 0.55f).coerceIn(0f, 1f)
    } else if (!visible) {
        1f
    } else {
        0f
    }

    // Exact v44 light & dark palettes
    val bgTop = if (isDark) Color(0xFF292537) else Color(0xFFEEF0FF)
    val bgBottom = if (isDark) Color(0xFF111215) else Color(0xFFDFE4FF)
    val ink = if (isDark) Color(0xFFA98BFF) else Color(0xFF8D99F0)
    val mascotFill = if (isDark) Color(0xFF1E1F26) else Color.White
    val blushColor = Color(0xFFFFB5C8)
    val juiceColor = if (isDark) Color(0xFF6D45DC) else Color(0xFF7C5CFA)
    val cardFill = if (isDark) Color(0xFF2A2B32) else Color.White
    val cardShadow = if (isDark) Color(0xFF33245F) else Color(0x337C5CFA)
    val mouthColor = if (isDark) Color(0xFF43297F) else Color(0xFF4930A8)
    val statusColor = if (isDark) Color(0xFFDECFFF) else Color(0xFF4930A8)
    val hemFill = if (isDark) Color(0xFF111215) else Color(0xFFF3F2FF)
    val streakColor = if (isDark) Color(0x99A78BFA) else Color(0x8C6A59E7)

    // Pre-allocated Paths reused on every frame (zero GC pressure)
    val mascotPath = remember { Path() }
    val cupPath = remember { Path() }
    val juicePath = remember { Path() }
    val hemPath = remember { Path() }
    val hemStrokePath = remember { Path() }
    val moonPath = remember { Path() }
    val moonCutoutPath = remember { Path() }
    val moonCrescentPath = remember { Path() }
    var cachedMoonW by remember { mutableFloatStateOf(-1f) }
    var cachedMoonH by remember { mutableFloatStateOf(-1f) }
    val starPath = remember { Path() }
    val balloonPath = remember { Path() }

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val hahaLayout = remember(statusColor, density) {
        textMeasurer.measure(
            text = AnnotatedString("hahaha"),
            style = TextStyle(
                color = statusColor,
                fontFamily = LatoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
        )
    }
    val giggleLayout = remember(ink, density) {
        textMeasurer.measure(
            text = AnnotatedString("ha ha ha!"),
            style = TextStyle(
                color = ink,
                fontFamily = LatoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
        )
    }
    val woohLayout = remember(ink, density) {
        textMeasurer.measure(
            text = AnnotatedString("wooh!"),
            style = TextStyle(
                color = ink,
                fontFamily = LatoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp
            )
        )
    }
    val noteLayout1 = remember(ink, density) {
        textMeasurer.measure(
            text = AnnotatedString("♪"),
            style = TextStyle(color = ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        )
    }
    val noteLayout2 = remember(ink, density) {
        textMeasurer.measure(
            text = AnnotatedString("♫"),
            style = TextStyle(color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        )
    }

    val statusDotAlpha = 0.55f + 0.45f * sin(gatePulseSec * 4.5f)
    val curtainBrush = remember(bgTop, bgBottom) {
        Brush.verticalGradient(colors = listOf(bgTop, bgBottom))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = -size.height * curtainLift
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val hemH = 38.dp.toPx()

            // Curtain body backdrop
            drawRect(
                brush = curtainBrush,
                size = Size(w, h)
            )

            // Dark-mode crescent .moon at (12%, 14%) + subtle stars
            if (isDark) {
                if (cachedMoonW != w || cachedMoonH != h) {
                    cachedMoonW = w
                    cachedMoonH = h
                    val mx = w * 0.12f
                    val my = h * 0.14f
                    val mr = 20.dp.toPx()
                    moonPath.reset()
                    moonPath.addOval(Rect(mx - mr, my - mr, mx + mr, my + mr))
                    moonCutoutPath.reset()
                    moonCutoutPath.addOval(Rect(mx - mr * 0.35f, my - mr * 1.1f, mx + mr * 1.25f, my + mr * 0.7f))
                    moonCrescentPath.reset()
                    moonCrescentPath.op(moonPath, moonCutoutPath, androidx.compose.ui.graphics.PathOperation.Difference)
                }
                drawPath(moonCrescentPath, color = Color(0xFFE9DDFF))
            }

            // 8 vertical speed streaks during final lift act (t > 0.75)
            val streakAlpha = ((timelineT - 0.75f) / 0.20f).coerceIn(0f, 1f)
            if (streakAlpha > 0.01f) {
                val xFractions = floatArrayOf(0.10f, 0.21f, 0.33f, 0.46f, 0.58f, 0.71f, 0.83f, 0.91f)
                for (i in xFractions.indices) {
                    val sx = w * xFractions[i]
                    val sy = (h * (0.18f + (i % 3) * 0.14f) + streakAlpha * h * 0.25f) % (h * 0.8f)
                    val len = (64 + (i % 4) * 24).dp.toPx()
                    drawLine(
                        color = streakColor.copy(alpha = streakAlpha * 0.55f),
                        start = Offset(sx, sy),
                        end = Offset(sx, sy + len),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // 430x680 stage transform: u = min(w/450, h/520) on wide, min(w/430, h/720) on compact
            val u = if (w < 500.dp.toPx()) {
                min(w / 430f, h / 720f)
            } else {
                min(w / 450f, h / 520f)
            }
            val stageW = 430f * u
            val stageH = 680f * u
            val ox = (w - stageW) * 0.5f
            val oy = (h - stageH) * 0.46f

            // Twinkling stars around stage
            val starCoords = arrayOf(
                Offset(ox + 72f * u, oy + 145f * u),
                Offset(ox + 356f * u, oy + 160f * u),
                Offset(ox + 85f * u, oy + 475f * u),
                Offset(ox + 350f * u, oy + 455f * u)
            )
            for (i in starCoords.indices) {
                val sc = 0.6f + 0.4f * abs(sin(gatePulseSec * 2.2f + i * 1.4f))
                drawFourPointStar(
                    path = starPath,
                    center = starCoords[i],
                    radius = 7f * u * sc,
                    color = ink.copy(alpha = 0.45f * sc)
                )
            }

            // Act weights across timelineT
            val singPhase = ((timelineT - 0f) / 0.22f).coerceIn(0f, 1f)
            val drinkWeight = smoothPulse(timelineT, 0.18f, 0.26f, 0.40f, 0.46f)
            val feedWeight = smoothPulse(timelineT, 0.38f, 0.46f, 0.72f, 0.78f)
            val laughWeight = smoothPulse(timelineT, 0.50f, 0.58f, 0.72f, 0.78f)
            val balloonWeight = ((timelineT - 0.70f) / 0.30f).coerceIn(0f, 1f)

            // Mascot center shifts left during feed/giggle act
            val mascotShiftX = -78f * u * feedWeight
            val bounceY = -10f * u * abs(sin(gatePulseSec * 4.2f)) * (1f - drinkWeight * 0.6f)
            val mcX = ox + 215f * u + mascotShiftX
            val mcY = oy + 318f * u + bounceY

            // Act 1 singing musical notes
            if (timelineT < 0.28f) {
                val noteAlpha = (1f - (timelineT / 0.28f)).coerceIn(0f, 1f)
                val n1Y = mcY - 76f * u - ((gatePulseSec * 28f) % 24f) * u
                val n2Y = mcY - 88f * u - (((gatePulseSec + 0.5f) * 28f) % 24f) * u
                drawText(
                    textLayoutResult = noteLayout1,
                    topLeft = Offset(mcX - 72f * u, n1Y),
                    alpha = noteAlpha
                )
                drawText(
                    textLayoutResult = noteLayout2,
                    topLeft = Offset(mcX + 54f * u, n2Y),
                    alpha = noteAlpha
                )
            }

            // Act 3/4 scrolling .feedW skeleton cards + "hahaha" card on right
            if (feedWeight > 0.02f) {
                val feedX = ox + 225f * u
                val feedY = oy + 236f * u
                val feedW = 148f * u
                val feedH = 166f * u
                drawRoundRect(
                    color = cardShadow.copy(alpha = 0.24f * feedWeight),
                    topLeft = Offset(feedX + 3f * u, feedY + 5f * u),
                    size = Size(feedW, feedH),
                    cornerRadius = CornerRadius(18f * u)
                )
                drawRoundRect(
                    color = cardFill.copy(alpha = 0.96f * feedWeight),
                    topLeft = Offset(feedX, feedY),
                    size = Size(feedW, feedH),
                    cornerRadius = CornerRadius(18f * u)
                )
                drawRoundRect(
                    color = ink.copy(alpha = 0.7f * feedWeight),
                    topLeft = Offset(feedX, feedY),
                    size = Size(feedW, feedH),
                    cornerRadius = CornerRadius(18f * u),
                    style = Stroke(width = 2.4f * u)
                )

                val scrollOff = ((gatePulseSec * 42f) % 46f) * u
                for (row in 0..2) {
                    val itemY = feedY + 18f * u + row * 46f * u - scrollOff * 0.45f
                    if (itemY > feedY + 8f * u && itemY + 34f * u < feedY + feedH - 8f * u) {
                        if (row == 1 && laughWeight > 0.2f) {
                            drawRoundRect(
                                color = juiceColor.copy(alpha = 0.16f * laughWeight),
                                topLeft = Offset(feedX + 12f * u, itemY),
                                size = Size(feedW - 24f * u, 34f * u),
                                cornerRadius = CornerRadius(10f * u)
                            )
                            drawText(
                                textLayoutResult = hahaLayout,
                                topLeft = Offset(feedX + 24f * u, itemY + 6f * u),
                                alpha = laughWeight
                            )
                        } else {
                            drawRoundRect(
                                color = ink.copy(alpha = 0.18f * feedWeight),
                                topLeft = Offset(feedX + 12f * u, itemY),
                                size = Size(feedW - 24f * u, 32f * u),
                                cornerRadius = CornerRadius(10f * u)
                            )
                            drawRoundRect(
                                color = ink.copy(alpha = 0.34f * feedWeight),
                                topLeft = Offset(feedX + 22f * u, itemY + 10f * u),
                                size = Size((feedW - 44f * u) * 0.72f, 8f * u),
                                cornerRadius = CornerRadius(4f * u)
                            )
                        }
                    }
                }
            }

            // Speech-bubble mascot body with bottom-left tail
            val mw = 112f * u
            val mh = 94f * u
            val ml = mcX - mw * 0.5f
            val mt = mcY - mh * 0.5f
            val mrCorner = 30f * u
            mascotPath.reset()
            mascotPath.addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    rect = Rect(ml, mt, ml + mw, mt + mh),
                    cornerRadius = CornerRadius(mrCorner, mrCorner)
                )
            )
            // Tail on bottom-left
            mascotPath.moveTo(ml + 24f * u, mt + mh - 3f * u)
            mascotPath.lineTo(ml + 10f * u, mt + mh + 16f * u)
            mascotPath.lineTo(ml + 42f * u, mt + mh - 2f * u)
            mascotPath.close()

            drawPath(mascotPath, color = cardShadow.copy(alpha = 0.32f))
            drawPath(mascotPath, color = mascotFill)
            drawPath(
                mascotPath,
                color = ink,
                style = Stroke(width = 3.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Cheeks
            drawCircle(
                color = blushColor.copy(alpha = 0.72f),
                radius = 7.5f * u,
                center = Offset(mcX - 30f * u, mcY + 8f * u)
            )
            drawCircle(
                color = blushColor.copy(alpha = 0.72f),
                radius = 7.5f * u,
                center = Offset(mcX + 30f * u, mcY + 8f * u)
            )

            // Eyes with blink + gaze tracking during feed act
            val blinkCycle = gatePulseSec % 3.2f
            val eyeSquash = if (blinkCycle > 3.04f) 0.15f else 1f
            val gazeX = if (feedWeight > 0.1f) 3.5f * u * feedWeight else 0f
            val gazeY = if (feedWeight > 0.1f) sin(gatePulseSec * 2.8f) * 3f * u * feedWeight else 0f
            val eyeL = Offset(mcX - 20f * u + gazeX, mcY - 8f * u + gazeY)
            val eyeR = Offset(mcX + 20f * u + gazeX, mcY - 8f * u + gazeY)
            drawOval(
                color = ink,
                topLeft = Offset(eyeL.x - 5.5f * u, eyeL.y - 7f * u * eyeSquash),
                size = Size(11f * u, (14f * u * eyeSquash).coerceAtLeast(2f))
            )
            drawOval(
                color = ink,
                topLeft = Offset(eyeR.x - 5.5f * u, eyeR.y - 7f * u * eyeSquash),
                size = Size(11f * u, (14f * u * eyeSquash).coerceAtLeast(2f))
            )
            if (eyeSquash > 0.5f) {
                drawCircle(color = Color.White, radius = 2.2f * u, center = Offset(eyeL.x - 1.5f * u, eyeL.y - 2.5f * u))
                drawCircle(color = Color.White, radius = 2.2f * u, center = Offset(eyeR.x - 1.5f * u, eyeR.y - 2.5f * u))
            }

            // Mouth: O-sing in Act 1, sip in Act 2, wide giggle in Act 4, happy smile otherwise
            when {
                drinkWeight > 0.25f -> {
                    drawCircle(color = mouthColor, radius = 5f * u, center = Offset(mcX, mcY + 13f * u))
                }
                laughWeight > 0.2f -> {
                    drawArc(
                        color = mouthColor,
                        startAngle = 0f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = Offset(mcX - 13f * u, mcY + 4f * u),
                        size = Size(26f * u, 16f * u)
                    )
                }
                singPhase in 0.01f..0.95f -> {
                    val mRad = (5f + 2.5f * abs(sin(gatePulseSec * 6f))) * u
                    drawOval(
                        color = mouthColor,
                        topLeft = Offset(mcX - mRad * 0.8f, mcY + 6f * u),
                        size = Size(mRad * 1.6f, mRad * 2f)
                    )
                }
                else -> {
                    drawArc(
                        color = ink,
                        startAngle = 10f,
                        sweepAngle = 160f,
                        useCenter = false,
                        topLeft = Offset(mcX - 11f * u, mcY + 3f * u),
                        size = Size(22f * u, 12f * u),
                        style = Stroke(width = 3f * u, cap = StrokeCap.Round)
                    )
                }
            }

            // Giggle "ha ha ha!" above mascot
            if (laughWeight > 0.1f) {
                val giggleY = mt - 26f * u - 5f * u * abs(sin(gatePulseSec * 5f))
                drawText(
                    textLayoutResult = giggleLayout,
                    topLeft = Offset(mcX - giggleLayout.size.width * 0.5f, giggleY),
                    alpha = laughWeight
                )
            }

            // Act 2: Cup + diagonal striped straw + draining wavy juice
            if (drinkWeight > 0.02f) {
                val cupW = 54f * u
                val cupH = 66f * u
                val cupX = mcX + 66f * u
                val cupY = mcY + 18f * u
                val drainFraction = ((timelineT - 0.22f) / 0.20f).coerceIn(0f, 1f)
                val fillRatio = (0.82f * (1f - drainFraction * 0.72f)).coerceIn(0.15f, 0.85f)

                // Striped straw
                drawLine(
                    color = ink,
                    start = Offset(cupX + cupW * 0.55f, cupY + cupH * 0.4f),
                    end = Offset(mcX + 6f * u, mcY + 13f * u),
                    strokeWidth = 5.5f * u,
                    cap = StrokeCap.Round
                )

                cupPath.reset()
                cupPath.moveTo(cupX, cupY)
                cupPath.lineTo(cupX + cupW, cupY)
                cupPath.lineTo(cupX + cupW * 0.85f, cupY + cupH)
                cupPath.lineTo(cupX + cupW * 0.15f, cupY + cupH)
                cupPath.close()

                drawPath(cupPath, color = cardFill.copy(alpha = 0.85f * drinkWeight))

                // Wavy juice inside cup clipped to cupPath
                clipPath(cupPath) {
                    val fluidTop = cupY + cupH * (1f - fillRatio)
                    juicePath.reset()
                    juicePath.moveTo(cupX, cupY + cupH)
                    juicePath.lineTo(cupX, fluidTop)
                    val wAmp = 3.5f * u
                    juicePath.quadraticBezierTo(
                        cupX + cupW * 0.25f,
                        fluidTop + sin(gatePulseSec * 5f) * wAmp,
                        cupX + cupW * 0.5f,
                        fluidTop
                    )
                    juicePath.quadraticBezierTo(
                        cupX + cupW * 0.75f,
                        fluidTop - sin(gatePulseSec * 5f) * wAmp,
                        cupX + cupW,
                        fluidTop
                    )
                    juicePath.lineTo(cupX + cupW, cupY + cupH)
                    juicePath.close()
                    drawPath(juicePath, color = juiceColor.copy(alpha = 0.88f * drinkWeight))
                }
                drawPath(
                    cupPath,
                    color = ink.copy(alpha = drinkWeight),
                    style = Stroke(width = 3f * u, join = StrokeJoin.Round)
                )
            }

            // Act 5: Mini balloon inflating into ribbed balM balloon + concentric ripples + "wooh!"
            if (balloonWeight > 0.02f) {
                val popProgress = ((balloonWeight - 0.15f) / 0.85f).coerceIn(0f, 1f)
                val bScale = (0.35f + popProgress * 0.78f).coerceAtMost(1.15f)
                val bx = ox + 215f * u
                val by = oy + 190f * u - popProgress * 55f * u
                val brx = 40f * u * bScale
                val bry = 48f * u * bScale

                // Concentric ripples at peak
                if (popProgress > 0.35f) {
                    val rPhase = ((popProgress - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    for (ring in 1..2) {
                        val rr = (brx * 1.1f) + (rPhase + ring * 0.25f) * 44f * u
                        val ra = ((1f - rPhase) * 0.45f).coerceIn(0f, 0.45f)
                        drawCircle(
                            color = ink.copy(alpha = ra),
                            radius = rr,
                            center = Offset(bx, by),
                            style = Stroke(width = 2.2f * u)
                        )
                    }
                    drawText(
                        textLayoutResult = woohLayout,
                        topLeft = Offset(bx + brx + 12f * u, by - 14f * u),
                        alpha = (popProgress * 1.4f).coerceIn(0f, 1f)
                    )
                }

                // Balloon string
                drawLine(
                    color = ink.copy(alpha = balloonWeight),
                    start = Offset(bx, by + bry),
                    end = Offset(bx - 4f * u, by + bry + 42f * u),
                    strokeWidth = 2.4f * u,
                    cap = StrokeCap.Round
                )

                // Balloon body (ribbed purple oval)
                balloonPath.reset()
                balloonPath.addOval(Rect(bx - brx, by - bry, bx + brx, by + bry))
                drawPath(balloonPath, color = juiceColor.copy(alpha = balloonWeight))
                // Center highlight rib
                drawOval(
                    color = Color.White.copy(alpha = 0.22f * balloonWeight),
                    topLeft = Offset(bx - brx * 0.45f, by - bry * 0.92f),
                    size = Size(brx * 0.90f, bry * 1.84f)
                )
                drawPath(
                    balloonPath,
                    color = ink.copy(alpha = balloonWeight),
                    style = Stroke(width = 3f * u)
                )
            }

            // Bottom scalloped wavy cloth hem (#curtain .cbg::after)
            val waveCount = 6
            val waveStep = w / waveCount
            val baseY = h - hemH * 0.55f
            val amp = 14.dp.toPx()
            hemPath.reset()
            hemPath.moveTo(0f, h - hemH)
            hemPath.lineTo(w, h - hemH)
            hemPath.lineTo(w, baseY)
            for (i in waveCount - 1 downTo 0) {
                val xEnd = i * waveStep
                val xMid = xEnd + waveStep * 0.5f
                val ctrlY = if (i % 2 == 0) baseY + amp else baseY - amp * 0.7f
                hemPath.quadraticBezierTo(xMid, ctrlY, xEnd, baseY)
            }
            hemPath.close()
            drawPath(hemPath, color = hemFill)

            hemStrokePath.reset()
            hemStrokePath.moveTo(0f, baseY)
            for (i in 0 until waveCount) {
                val xNext = (i + 1) * waveStep
                val xMid = i * waveStep + waveStep * 0.5f
                val ctrlY = if (i % 2 == 0) baseY + amp else baseY - amp * 0.7f
                hemStrokePath.quadraticBezierTo(xMid, ctrlY, xNext, baseY)
            }
            drawPath(
                hemStrokePath,
                color = ink,
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        // Exact bottom #loader-status: 4.dp dot + status text only (NO % number, NO bar)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 22.dp, start = 20.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(4.dp)
                    .background(ink.copy(alpha = statusDotAlpha.coerceIn(0.3f, 1f)), CircleShape)
            )
            Text(
                text = statusText.ifBlank { "Connecting..." },
                color = statusColor,
                fontFamily = LatoFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

private fun DrawScope.drawFourPointStar(
    path: Path,
    center: Offset,
    radius: Float,
    color: Color
) {
    val inner = radius * 0.28f
    path.reset()
    path.moveTo(center.x, center.y - radius)
    path.quadraticBezierTo(center.x + inner * 0.35f, center.y - inner * 0.35f, center.x + radius, center.y)
    path.quadraticBezierTo(center.x + inner * 0.35f, center.y + inner * 0.35f, center.x, center.y + radius)
    path.quadraticBezierTo(center.x - inner * 0.35f, center.y + inner * 0.35f, center.x - radius, center.y)
    path.quadraticBezierTo(center.x - inner * 0.35f, center.y - inner * 0.35f, center.x, center.y - radius)
    path.close()
    drawPath(path, color = color)
}

private fun smoothPulse(x: Float, start: Float, fullIn: Float, fullOut: Float, end: Float): Float {
    return when {
        x <= start || x >= end -> 0f
        x < fullIn -> ((x - start) / (fullIn - start)).coerceIn(0f, 1f)
        x <= fullOut -> 1f
        else -> ((end - x) / (end - fullOut)).coerceIn(0f, 1f)
    }
}
