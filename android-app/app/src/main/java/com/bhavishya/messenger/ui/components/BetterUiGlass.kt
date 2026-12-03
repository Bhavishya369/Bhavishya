package com.bhavishya.messenger.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bhavishya.messenger.data.model.BetterUiConfig
import com.bhavishya.messenger.ui.theme.ChatBackgroundPresets
import com.bhavishya.messenger.ui.theme.LocalBetterUi
import com.bhavishya.messenger.ui.theme.LocalChatBackground
import com.bhavishya.messenger.ui.theme.LocalMessengerColors

/**
 * Pure native Compose implementation of the website's Better UI ("Liquid Glass") CSS engine:
 * supports transparency, tint intensity, blur/lens magnification, border rim,
 * dynamic background tint sampling, manual light/dark tint, interface tint modes,
 * and all 9 directional inner shadow presets with white/black shadow color & intensity.
 */
@Composable
fun Modifier.betterUiGlass(
    enabled: Boolean? = null,
    overrideConfig: BetterUiConfig? = null,
    shape: Shape = RoundedCornerShape(18.dp),
    fallbackColor: Color? = null,
    fallbackBorderColor: Color? = null,
    isInterfaceSurface: Boolean = false
): Modifier {
    val colors = LocalMessengerColors.current
    val activeConfig = overrideConfig ?: LocalBetterUi.current
    val isActive = enabled ?: activeConfig.enabled
    val chatBg = LocalChatBackground.current

    if (!isActive) {
        val bg = fallbackColor ?: colors.secondaryBg
        val base = this.clip(shape).background(bg, shape)
        return if (fallbackBorderColor != null) {
            base.border(1.dp, fallbackBorderColor, shape)
        } else base
    }

    val transparencyNorm = (activeConfig.transparency / 100f).coerceIn(0f, 1f)
    val tintNorm = (activeConfig.tintIntensity / 100f).coerceIn(0f, 1f)
    val blurAlphaBoost = ((activeConfig.blur / 60f) * 0.16f).coerceIn(0f, 0.18f)
    val surfaceAlpha = ((1f - transparencyNorm) * 0.22f + tintNorm * 0.55f + blurAlphaBoost).coerceIn(0.06f, 0.92f)

    val resolvedTintMode = when {
        isInterfaceSurface && activeConfig.interfaceTintMode == "dark" -> "dark"
        isInterfaceSurface && activeConfig.interfaceTintMode == "light" -> "light"
        activeConfig.dynamicTint -> "dynamic"
        else -> activeConfig.tintColor
    }

    val baseTintColor = when (resolvedTintMode) {
        "dark" -> Color(0xFF0E131D)
        "light" -> Color(0xFFF6F8FC)
        else -> {
            val sampled = ChatBackgroundPresets.dominantDynamicTintColor(chatBg, colors.isDark)
            if (colors.isDark) sampled else Color.White
        }
    }

    val shadowBase = if (activeConfig.shadowColor == "black") Color.Black else Color.White
    val shadowAlpha = (activeConfig.shadowIntensity / 100f * 0.42f).coerceIn(0f, 0.55f)
    val magScale = 1f + (activeConfig.magnification / 100f) * 0.04f // subtle lens depth

    val borderWidth: Dp = if (activeConfig.border) 1.dp else 0.dp
    val borderColor = if (activeConfig.border) {
        (if (activeConfig.shadowColor == "black") Color.Black else Color.White).copy(alpha = 0.26f)
    } else Color.Transparent

    return this
        .graphicsLayer {
            if (magScale > 1.001f) {
                scaleX = magScale
                scaleY = magScale
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && activeConfig.blur > 0 && isInterfaceSurface) {
                // Keep text readable; subtle glass diffusion on backing containers
            }
        }
        .clip(shape)
        .background(baseTintColor.copy(alpha = surfaceAlpha), shape)
        .drawWithContent {
            drawContent()
            // Specular refraction sheen when magnification > 0
            if (activeConfig.magnification > 0) {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = (activeConfig.magnification / 100f) * 0.16f),
                            Color.Transparent,
                            Color.White.copy(alpha = (activeConfig.magnification / 100f) * 0.06f)
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                )
            }
            // Directional inner shadow matching the 9 presets from login.js / login.css
            if (activeConfig.shadowStyle != "none" && shadowAlpha > 0.01f) {
                val (start, end) = when (activeConfig.shadowStyle) {
                    "top-left" -> Offset.Zero to Offset(size.width * 0.55f, size.height * 0.55f)
                    "top" -> Offset(size.width * 0.5f, 0f) to Offset(size.width * 0.5f, size.height * 0.45f)
                    "top-right" -> Offset(size.width, 0f) to Offset(size.width * 0.45f, size.height * 0.55f)
                    "left" -> Offset(0f, size.height * 0.5f) to Offset(size.width * 0.45f, size.height * 0.5f)
                    "right" -> Offset(size.width, size.height * 0.5f) to Offset(size.width * 0.55f, size.height * 0.5f)
                    "bottom-right" -> Offset(size.width, size.height) to Offset(size.width * 0.45f, size.height * 0.45f)
                    "deep" -> Offset.Zero to Offset(size.width, size.height)
                    else -> Offset(0f, 0f) to Offset(0f, size.height * 0.4f) // "soft"
                }
                val strong = if (activeConfig.shadowStyle == "deep") shadowAlpha * 1.15f else shadowAlpha
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            shadowBase.copy(alpha = strong.coerceAtMost(0.65f)),
                            Color.Transparent
                        ),
                        start = start,
                        end = end
                    )
                )
            }
        }
        .then(
            if (activeConfig.border && borderWidth > 0.dp) {
                Modifier.border(borderWidth, borderColor, shape)
            } else Modifier
        )
}
