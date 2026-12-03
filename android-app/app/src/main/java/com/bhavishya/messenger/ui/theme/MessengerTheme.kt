package com.bhavishya.messenger.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import coil3.compose.AsyncImage
import com.bhavishya.messenger.R
import com.bhavishya.messenger.data.model.BetterUiConfig

val LatoFontFamily = FontFamily(
    Font(R.font.lato_light, FontWeight.Light),
    Font(R.font.lato_regular, FontWeight.Normal),
    Font(R.font.lato_bold, FontWeight.Bold)
)

val NightcoreFontFamily = FontFamily(
    Font(R.font.nightcore_demo, FontWeight.Normal)
)

val HelpMeFontFamily = FontFamily(
    Font(R.font.help_me, FontWeight.Normal)
)

@Immutable
data class MessengerColors(
    val isDark: Boolean,
    val primaryBg: Color,
    val secondaryBg: Color,
    val messageBg: Color,
    val ownMessageBg: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val accentHover: Color,
    val border: Color,
    val headerBg: Color,
    val success: Color,
    val danger: Color,
    val warning: Color,
    val typing: Color,
    val menuBg: Color,
    val inputBg: Color
)

val DarkMessengerColors = MessengerColors(
    isDark = true,
    primaryBg = Color(0xFF0E1112),
    secondaryBg = Color(0xFF1A1D1E),
    messageBg = Color(0xFF1F2426),
    ownMessageBg = Color(0xFF2A3B5A),
    textPrimary = Color(0xFFF0F0F0),
    textSecondary = Color(0xFFA0A0A0),
    accent = Color(0xFF7C3AED),
    accentHover = Color(0xFF6D28D9),
    border = Color(0xFF2A2F32),
    headerBg = Color(0xFF1A1D1E),
    success = Color(0xFF10B981),
    danger = Color(0xFFEF4444),
    warning = Color(0xFFF59E0B),
    typing = Color(0xFF3B82F6),
    menuBg = Color(0xFF2D3748),
    inputBg = Color(0xFF1F2426)
)

val LightMessengerColors = MessengerColors(
    isDark = false,
    primaryBg = Color(0xFFF5F7FA),
    secondaryBg = Color(0xFFFFFFFF),
    messageBg = Color(0xFFF0F2F5),
    ownMessageBg = Color(0xFF007BFF),
    textPrimary = Color(0xFF333333),
    textSecondary = Color(0xFF666666),
    accent = Color(0xFF007BFF),
    accentHover = Color(0xFF0056CC),
    border = Color(0xFFE0E0E0),
    headerBg = Color(0xFFFFFFFF),
    success = Color(0xFF28A745),
    danger = Color(0xFFDC3545),
    warning = Color(0xFFFFC107),
    typing = Color(0xFF007BFF),
    menuBg = Color(0xFFFFFFFF),
    inputBg = Color(0xFFF0F2F5)
)

val LocalMessengerColors = staticCompositionLocalOf { DarkMessengerColors }
val LocalBetterUi = staticCompositionLocalOf { BetterUiConfig() }
val LocalChatBackground = staticCompositionLocalOf { "default" }

@Composable
fun BhavishyaMessengerTheme(
    isDark: Boolean,
    betterUi: BetterUiConfig = BetterUiConfig(),
    chatBackground: String = "default",
    content: @Composable () -> Unit
) {
    val palette = if (isDark) DarkMessengerColors else LightMessengerColors
    CompositionLocalProvider(
        LocalMessengerColors provides palette,
        LocalBetterUi provides betterUi,
        LocalChatBackground provides chatBackground
    ) {
        content()
    }
}

object ChatBackgroundPresets {
    val PRESET_IDS = listOf("default", "gradient1", "gradient2", "gradient3", "gradient4", "gradient5")

    fun labelFor(id: String): String = when (id) {
        "default" -> "Default"
        "gradient1" -> "Purple Mist"
        "gradient2" -> "Ocean Teal"
        "gradient3" -> "Emerald Mint"
        "gradient4" -> "Cyber Aura"
        "gradient5" -> "Midnight Slate"
        "custom" -> "Custom Image"
        else -> "Default"
    }

    fun brushFor(id: String, isDark: Boolean): Brush {
        return when (id) {
            "gradient1" -> Brush.linearGradient(
                listOf(Color(0xFF667EEA), Color(0xFF764BA2)),
                start = Offset.Zero,
                end = Offset(1200f, 1600f)
            )
            "gradient2" -> Brush.linearGradient(
                listOf(Color(0xFF0093E9), Color(0xFF80D0C1)),
                start = Offset.Zero,
                end = Offset(1200f, 1600f)
            )
            "gradient3" -> Brush.linearGradient(
                listOf(Color(0xFF11998E), Color(0xFF38EF7D)),
                start = Offset.Zero,
                end = Offset(1200f, 1600f)
            )
            "gradient4" -> Brush.linearGradient(
                listOf(Color(0xFFFA8BFF), Color(0xFF2BD2FF), Color(0xFF2BFF88)),
                start = Offset.Zero,
                end = Offset(1200f, 1600f)
            )
            "gradient5" -> Brush.linearGradient(
                listOf(Color(0xFF1E1E2E), Color(0xFF333344)),
                start = Offset.Zero,
                end = Offset(1200f, 1600f)
            )
            else -> {
                val c = if (isDark) DarkMessengerColors.primaryBg else LightMessengerColors.primaryBg
                Brush.verticalGradient(listOf(c, c))
            }
        }
    }

    fun dominantDynamicTintColor(id: String, isDark: Boolean): Color {
        return when (id) {
            "gradient1" -> Color(0xFF7062C2)
            "gradient2" -> Color(0xFF40B2D5)
            "gradient3" -> Color(0xFF24C485)
            "gradient4" -> Color(0xFF7CCDF4)
            "gradient5" -> Color(0xFF282838)
            else -> if (isDark) Color(0xFF1A1E24) else Color(0xFFFFFFFF)
        }
    }
}

@Composable
fun ChatBackgroundSurface(
    chatBackground: String,
    customImageUrl: String,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ChatBackgroundPresets.brushFor(chatBackground, isDark))
    ) {
        if (chatBackground == "custom" && customImageUrl.isNotBlank()) {
            AsyncImage(
                model = customImageUrl,
                contentDescription = "Chat background",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = if (isDark) 0.35f else 0.12f))
            )
        }
        content()
    }
}
