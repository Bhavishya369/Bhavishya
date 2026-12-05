package com.bhavishya.messenger.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import com.bhavishya.messenger.data.model.BetterUiConfig
import com.bhavishya.messenger.ui.theme.ChatBackgroundPresets
import com.bhavishya.messenger.ui.theme.LocalBetterUi
import com.bhavishya.messenger.ui.theme.LocalChatBackground
import com.bhavishya.messenger.ui.theme.LocalMessengerColors

enum class BetterUiSurfaceRole {
    INTERFACE,
    SOFT,
    MESSAGE_RECEIVED,
    MESSAGE_SENT
}

/**
 * Pure native Compose implementation of login.css / login.js Better UI liquid-glass surfaces:
 * uses a single GPU-cached drawWithCache pass with rounded-rect fast path and zero per-bubble
 * RenderNode clip layers.
 */
@Composable
fun Modifier.betterUiGlass(
    enabled: Boolean? = null,
    overrideConfig: BetterUiConfig? = null,
    shape: Shape = RoundedCornerShape(18.dp),
    fallbackColor: Color? = null,
    fallbackBorderColor: Color? = null,
    isInterfaceSurface: Boolean = false,
    role: BetterUiSurfaceRole? = null,
    isOwnMessage: Boolean = false,
    isSoft: Boolean = false
): Modifier {
    val colors = LocalMessengerColors.current
    val activeConfig = overrideConfig ?: LocalBetterUi.current
    val active = enabled ?: activeConfig.enabled

    if (!active) {
        val bg = fallbackColor ?: colors.secondaryBg
        val base = this.background(bg, shape)
        return if (fallbackBorderColor != null) base.border(1.dp, fallbackBorderColor, shape) else base
    }

    val chatBg = LocalChatBackground.current
    val effectiveRole = role ?: when {
        isOwnMessage -> BetterUiSurfaceRole.MESSAGE_SENT
        isSoft -> BetterUiSurfaceRole.SOFT
        isInterfaceSurface -> BetterUiSurfaceRole.INTERFACE
        else -> BetterUiSurfaceRole.INTERFACE
    }

    val transparency = activeConfig.transparency.coerceIn(0, 100) / 100f
    val tintIntensity = activeConfig.tintIntensity.coerceIn(0, 100) / 100f
    val normalizedTintColor = activeConfig.normalizedTintColor()
    val tintRgb = if (activeConfig.dynamicTint) {
        ChatBackgroundPresets.dominantDynamicTintColor(chatBg, colors.isDark)
    } else {
        if (normalizedTintColor == "black") Color.Black else Color.White
    }
    val interfaceTintRgb = when (activeConfig.normalizedInterfaceTintMode()) {
        "dark" -> Color.Black
        "light" -> Color.White
        else -> tintRgb
    }

    val sentPurple = Color(0xFF7C3AED)
    val baseFillColor: Color
    val gradStartColor: Color
    val gradEndColor: Color

    when (effectiveRole) {
        BetterUiSurfaceRole.INTERFACE -> {
            baseFillColor = interfaceTintRgb.copy(alpha = (transparency * 0.90f).coerceIn(0.06f, 0.92f))
            gradStartColor = interfaceTintRgb.copy(alpha = (tintIntensity * 0.55f).coerceIn(0f, 0.72f))
            gradEndColor = interfaceTintRgb.copy(alpha = (tintIntensity * 0.14f).coerceIn(0f, 0.28f))
        }
        BetterUiSurfaceRole.SOFT -> {
            baseFillColor = Color.White.copy(alpha = (transparency * 0.11f).coerceIn(0.03f, 0.24f))
            gradStartColor = interfaceTintRgb.copy(alpha = (tintIntensity * 0.18f).coerceIn(0f, 0.30f))
            gradEndColor = interfaceTintRgb.copy(alpha = (tintIntensity * 0.04f).coerceIn(0f, 0.12f))
        }
        BetterUiSurfaceRole.MESSAGE_RECEIVED -> {
            baseFillColor = Color.White.copy(alpha = (transparency * 0.35f).coerceIn(0.06f, 0.45f))
            gradStartColor = tintRgb.copy(alpha = (tintIntensity * 0.50f).coerceIn(0f, 0.65f))
            gradEndColor = tintRgb.copy(alpha = (tintIntensity * 0.14f).coerceIn(0f, 0.24f))
        }
        BetterUiSurfaceRole.MESSAGE_SENT -> {
            baseFillColor = sentPurple.copy(alpha = (transparency * 0.40f).coerceIn(0.12f, 0.56f))
            gradStartColor = tintRgb.copy(alpha = (tintIntensity * 0.50f).coerceIn(0f, 0.65f))
            gradEndColor = tintRgb.copy(alpha = (tintIntensity * 0.14f).coerceIn(0f, 0.24f))
        }
    }

    val borderColor = if (activeConfig.border) Color.White.copy(alpha = 0.18f) else Color.Transparent
    val shadowStyle = activeConfig.normalizedShadowStyle()
    val shadowAlpha = (activeConfig.shadowIntensity / 100f).coerceIn(0f, 1f)
    val shadowBaseColor = if (activeConfig.shadowColor == "black") Color.Black else Color.White

    return this.drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val strokePx = 1.dp.toPx()
        val diagEnd = Offset(size.width, size.height)
        val tintBrush = Brush.linearGradient(
            colors = listOf(gradStartColor, gradEndColor),
            start = Offset.Zero,
            end = diagEnd
        )
        val topSheenBrush = Brush.verticalGradient(
            colors = listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
            startY = 0f,
            endY = size.height * 0.45f
        )

        val insetBandPx = when (shadowStyle) {
            "deep" -> 16.dp.toPx()
            "soft" -> 10.dp.toPx()
            "none" -> 0f
            else -> 12.dp.toPx()
        }
        val effectiveShadowAlpha = when (shadowStyle) {
            "none" -> 0f
            "soft" -> (shadowAlpha * 0.38f).coerceIn(0f, 0.55f)
            "deep" -> (shadowAlpha * 0.72f).coerceIn(0f, 0.85f)
            else -> (shadowAlpha * 0.55f).coerceIn(0f, 0.75f)
        }

        val isUniformRadius = outline is Outline.Rounded &&
            outline.roundRect.topLeftCornerRadius == outline.roundRect.topRightCornerRadius &&
            outline.roundRect.topLeftCornerRadius == outline.roundRect.bottomLeftCornerRadius &&
            outline.roundRect.topLeftCornerRadius == outline.roundRect.bottomRightCornerRadius
        val isZeroRadius = outline is Outline.Rounded &&
            outline.roundRect.topLeftCornerRadius == CornerRadius.Zero &&
            outline.roundRect.topRightCornerRadius == CornerRadius.Zero &&
            outline.roundRect.bottomLeftCornerRadius == CornerRadius.Zero &&
            outline.roundRect.bottomRightCornerRadius == CornerRadius.Zero
        val cachedRoundedPath: Path? = if (
            outline is Outline.Rounded &&
            (!isUniformRadius || (insetBandPx > 0f && !isZeroRadius))
        ) {
            Path().apply { addRoundRect(outline.roundRect) }
        } else null

        fun DrawScope.drawInsetDirectionalBands() {
            if (effectiveShadowAlpha <= 0.001f || insetBandPx <= 0f) return
            val sColor = shadowBaseColor.copy(alpha = effectiveShadowAlpha)
            val transp = Color.Transparent
            val band = insetBandPx.coerceAtMost(size.minDimension * 0.48f)

            when (shadowStyle) {
                "topLeft", "top_left" -> {
                    drawRect(
                        brush = Brush.verticalGradient(listOf(sColor, transp), startY = 0f, endY = band),
                        size = Size(size.width, band)
                    )
                    drawRect(
                        brush = Brush.horizontalGradient(listOf(sColor, transp), startX = 0f, endX = band),
                        size = Size(band, size.height)
                    )
                }
                "top" -> {
                    drawRect(
                        brush = Brush.verticalGradient(listOf(sColor, transp), startY = 0f, endY = band),
                        size = Size(size.width, band)
                    )
                }
                "topRight", "top_right" -> {
                    drawRect(
                        brush = Brush.verticalGradient(listOf(sColor, transp), startY = 0f, endY = band),
                        size = Size(size.width, band)
                    )
                    val sx = (size.width - band).coerceAtLeast(0f)
                    drawRect(
                        brush = Brush.horizontalGradient(listOf(transp, sColor), startX = sx, endX = size.width),
                        topLeft = Offset(sx, 0f),
                        size = Size(band, size.height)
                    )
                }
                "left" -> {
                    drawRect(
                        brush = Brush.horizontalGradient(listOf(sColor, transp), startX = 0f, endX = band),
                        size = Size(band, size.height)
                    )
                }
                "right" -> {
                    val sx = (size.width - band).coerceAtLeast(0f)
                    drawRect(
                        brush = Brush.horizontalGradient(listOf(transp, sColor), startX = sx, endX = size.width),
                        topLeft = Offset(sx, 0f),
                        size = Size(band, size.height)
                    )
                }
                "bottomRight", "bottom_right" -> {
                    val sy = (size.height - band).coerceAtLeast(0f)
                    drawRect(
                        brush = Brush.verticalGradient(listOf(transp, sColor), startY = sy, endY = size.height),
                        topLeft = Offset(0f, sy),
                        size = Size(size.width, band)
                    )
                    val sx = (size.width - band).coerceAtLeast(0f)
                    drawRect(
                        brush = Brush.horizontalGradient(listOf(transp, sColor), startX = sx, endX = size.width),
                        topLeft = Offset(sx, 0f),
                        size = Size(band, size.height)
                    )
                }
                "deep", "soft" -> {
                    drawRect(
                        brush = Brush.verticalGradient(listOf(sColor.copy(alpha = effectiveShadowAlpha * 0.7f), transp), startY = 0f, endY = band),
                        size = Size(size.width, band)
                    )
                    val sy = (size.height - band).coerceAtLeast(0f)
                    drawRect(
                        brush = Brush.verticalGradient(listOf(transp, sColor), startY = sy, endY = size.height),
                        topLeft = Offset(0f, sy),
                        size = Size(size.width, band)
                    )
                    drawRect(
                        brush = Brush.horizontalGradient(listOf(sColor.copy(alpha = effectiveShadowAlpha * 0.65f), transp), startX = 0f, endX = band),
                        size = Size(band, size.height)
                    )
                    val sx = (size.width - band).coerceAtLeast(0f)
                    drawRect(
                        brush = Brush.horizontalGradient(listOf(transp, sColor.copy(alpha = effectiveShadowAlpha * 0.65f)), startX = sx, endX = size.width),
                        topLeft = Offset(sx, 0f),
                        size = Size(band, size.height)
                    )
                }
            }
        }

        onDrawWithContent {
            when (outline) {
                is Outline.Rectangle -> {
                    drawRect(color = baseFillColor)
                    drawRect(brush = tintBrush)
                    drawRect(brush = topSheenBrush)
                    drawInsetDirectionalBands()
                    if (borderColor.alpha > 0f) {
                        drawRect(color = borderColor, style = Stroke(width = strokePx))
                    }
                }
                is Outline.Rounded -> {
                    val rr = outline.roundRect
                    if (isUniformRadius) {
                        val cr = CornerRadius(rr.topLeftCornerRadius.x, rr.topLeftCornerRadius.y)
                        drawRoundRect(color = baseFillColor, cornerRadius = cr)
                        drawRoundRect(brush = tintBrush, cornerRadius = cr)
                        drawRoundRect(brush = topSheenBrush, cornerRadius = cr)
                        if (insetBandPx > 0f) {
                            val clipP = cachedRoundedPath
                            if (clipP != null) {
                                clipPath(clipP) { drawInsetDirectionalBands() }
                            } else {
                                drawInsetDirectionalBands()
                            }
                        }
                        if (borderColor.alpha > 0f) {
                            drawRoundRect(color = borderColor, cornerRadius = cr, style = Stroke(width = strokePx))
                        }
                    } else {
                        val path = cachedRoundedPath!!
                        drawPath(path = path, color = baseFillColor)
                        drawPath(path = path, brush = tintBrush)
                        drawPath(path = path, brush = topSheenBrush)
                        if (insetBandPx > 0f) {
                            clipPath(path) {
                                drawInsetDirectionalBands()
                            }
                        }
                        if (borderColor.alpha > 0f) {
                            drawPath(path = path, color = borderColor, style = Stroke(width = strokePx))
                        }
                    }
                }
                is Outline.Generic -> {
                    val path = outline.path
                    drawPath(path = path, color = baseFillColor)
                    drawPath(path = path, brush = tintBrush)
                    drawPath(path = path, brush = topSheenBrush)
                    if (insetBandPx > 0f) {
                        clipPath(path) {
                            drawInsetDirectionalBands()
                        }
                    }
                    if (borderColor.alpha > 0f) {
                        drawPath(path = path, color = borderColor, style = Stroke(width = strokePx))
                    }
                }
            }
            drawContent()
        }
    }
}
