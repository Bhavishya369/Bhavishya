package com.bhavishya.messenger.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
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
    val inputBg: Color,
    val replyBg: Color,
    val dateSeparatorBg: Color,
    val modalBg: Color,
    val searchBg: Color,
    val searchInputBg: Color,
    val emojiSearchBg: Color,
    val onlineColor: Color,
    val recordingBg: Color
)

// Exact :root variables from login.css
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
    inputBg = Color(0xFF1F2426),
    replyBg = Color(0x267C3AED),
    dateSeparatorBg = Color(0x337C3AED),
    modalBg = Color(0xFF1A1D1E),
    searchBg = Color(0x14FFFFFF),
    searchInputBg = Color(0x1AFFFFFF),
    emojiSearchBg = Color(0xFF2D3748),
    onlineColor = Color(0xFF10B981),
    recordingBg = Color(0xFF2D3748)
)

// Exact :root[data-theme="light"] variables from login.css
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
    inputBg = Color(0xFFF0F2F5),
    replyBg = Color(0x1A007BFF),
    dateSeparatorBg = Color(0x26007BFF),
    modalBg = Color(0xFFFFFFFF),
    searchBg = Color(0x0D000000),
    searchInputBg = Color(0x14000000),
    emojiSearchBg = Color(0xFFF0F2F5),
    onlineColor = Color(0xFF28A745),
    recordingBg = Color(0xFFE9ECEF)
)

// Exact :root.better-ui overrides layered over current theme
fun MessengerColors.withBetterUiOverrides(): MessengerColors = copy(
    accent = Color(0xFFD8B4FE),
    accentHover = Color(0xFFC084FC),
    textPrimary = Color(0xFFF7F7FB),
    textSecondary = Color(0xFFD1D5DB),
    primaryBg = Color(0xF20F172A),
    secondaryBg = Color(0xE6141928),
    messageBg = Color(0x14FFFFFF),
    ownMessageBg = Color(0x2E7C3AED),
    border = Color(0x1FFFFFFF),
    headerBg = Color(0xF2141928),
    menuBg = Color(0xF2121826),
    inputBg = Color(0x14FFFFFF),
    replyBg = Color(0x17FFFFFF),
    dateSeparatorBg = Color(0x1FFFFFFF),
    modalBg = Color(0xE60A0F1E),
    searchBg = Color(0x0FFFFFFF),
    searchInputBg = Color(0xD61A1919),
    emojiSearchBg = Color(0x24FFFFFF)
)

val LocalMessengerColors = staticCompositionLocalOf { DarkMessengerColors }
val LocalBetterUi = staticCompositionLocalOf { BetterUiConfig() }
val LocalBetterUiConfig = LocalBetterUi
val LocalChatBackground = staticCompositionLocalOf { "default" }

@Composable
fun BhavishyaMessengerTheme(
    isDark: Boolean,
    betterUi: BetterUiConfig = BetterUiConfig(),
    chatBackground: String = "default",
    content: @Composable () -> Unit
) {
    val basePalette = if (isDark) DarkMessengerColors else LightMessengerColors
    val palette = if (betterUi.enabled) basePalette.withBetterUiOverrides() else basePalette
    val colorScheme = if (isDark || betterUi.enabled) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            secondary = palette.accentHover,
            background = palette.primaryBg,
            surface = palette.secondaryBg,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            error = palette.danger,
            outline = palette.border
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            secondary = palette.accentHover,
            background = palette.primaryBg,
            surface = palette.secondaryBg,
            onBackground = palette.textPrimary,
            onSurface = palette.textPrimary,
            error = palette.danger,
            outline = palette.border
        )
    }
    val scale = (1f + (betterUi.magnification.coerceIn(0, 100) / 200f)).coerceIn(1f, 1.5f)
    val typography = remember(scale) {
        Typography(
            bodyLarge = TextStyle(fontFamily = LatoFontFamily, fontSize = (15f * scale).sp, lineHeight = (20f * scale).sp),
            bodyMedium = TextStyle(fontFamily = LatoFontFamily, fontSize = (14f * scale).sp, lineHeight = (19f * scale).sp),
            bodySmall = TextStyle(fontFamily = LatoFontFamily, fontSize = (12f * scale).sp, lineHeight = (16f * scale).sp),
            titleMedium = TextStyle(fontFamily = LatoFontFamily, fontWeight = FontWeight.SemiBold, fontSize = (18f * scale).sp),
            titleLarge = TextStyle(fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold, fontSize = (20f * scale).sp)
        )
    }

    CompositionLocalProvider(
        LocalMessengerColors provides palette,
        LocalBetterUi provides betterUi,
        LocalChatBackground provides chatBackground
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}

object ChatBackgroundPresets {
    val PRESET_IDS = listOf("default", "gradient1", "gradient2", "gradient3", "gradient4", "gradient5")

    fun brushFor(id: String, isDark: Boolean): Brush {
        val diagonal = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        return when (id) {
            "gradient1" -> Brush.linearGradient(
                colors = listOf(Color(0xFF667EEA), Color(0xFF764BA2)),
                start = Offset.Zero,
                end = diagonal
            )
            "gradient2" -> Brush.linearGradient(
                colors = listOf(Color(0xFF1A2980), Color(0xFF26D0CE)),
                start = Offset.Zero,
                end = diagonal
            )
            "gradient3" -> Brush.linearGradient(
                colors = listOf(Color(0xFF134E5E), Color(0xFF71B280)),
                start = Offset.Zero,
                end = diagonal
            )
            "gradient4" -> Brush.linearGradient(
                colors = listOf(Color(0xFFFF5F6D), Color(0xFFFFC371)),
                start = Offset.Zero,
                end = diagonal
            )
            "gradient5" -> Brush.linearGradient(
                colors = listOf(Color(0xFF0F2027), Color(0xFF203A43), Color(0xFF2C5364)),
                start = Offset.Zero,
                end = diagonal
            )
            else -> SolidColor(if (isDark) DarkMessengerColors.secondaryBg else LightMessengerColors.secondaryBg)
        }
    }

    fun labelFor(id: String): String = when (id) {
        "default" -> "Default"
        "gradient1" -> "Purple"
        "gradient2" -> "Blue"
        "gradient3" -> "Green"
        "gradient4" -> "Warm"
        "gradient5" -> "Dark"
        "custom" -> "Custom"
        else -> id
    }

    fun dominantDynamicTintColor(id: String, isDark: Boolean): Color {
        return when (id) {
            "gradient4" -> Color.White
            "gradient1", "gradient2", "gradient3", "gradient5" -> Color.Black
            else -> if (isDark) Color.Black else Color.White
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
    val context = LocalContext.current
    val isCustom = chatBackground == "custom" && customImageUrl.isNotBlank()

    Box(modifier = modifier.fillMaxSize()) {
        if (isCustom) {
            val bgRequest = remember(customImageUrl, context) {
                ImageRequest.Builder(context)
                    .data(customImageUrl)
                    .size(1280, 1280)
                    .build()
            }
            AsyncImage(
                model = bgRequest,
                contentDescription = "Chat background",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {}
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ChatBackgroundPresets.brushFor(chatBackground, isDark))
            )
        }
        content()
    }
}
