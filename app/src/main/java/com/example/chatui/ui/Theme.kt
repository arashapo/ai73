package com.example.chatui.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.LocalTextStyle
import com.example.chatui.R

/** رابط فارسی راست‌به‌چپ. برای چیدمان انگلیسی false کن. */
const val RTL_UI = true

@Immutable
data class ChatColors(
    val background: Color,
    val surface: Color,
    val text: Color,
    val subtext: Color,
    val userBubble: Color,
    val border: Color,
    val accent: Color,
    val onAccent: Color,
    val disabled: Color,
)

val LightChatColors = ChatColors(
    background = Color(0xFFFAF9F5),
    surface = Color(0xFFFFFFFF),
    text = Color(0xFF1F1E1D),
    subtext = Color(0xFF73726C),
    userBubble = Color(0xFFF0EEE6),
    border = Color(0xFFE5E3DA),
    accent = Color(0xFFD97757),
    onAccent = Color(0xFFFFFFFF),
    disabled = Color(0xFFE5E3DA),
)

val DarkChatColors = ChatColors(
    background = Color(0xFF262624),
    surface = Color(0xFF30302E),
    text = Color(0xFFF5F4ED),
    subtext = Color(0xFFA8A69E),
    userBubble = Color(0xFF3A3A37),
    border = Color(0xFF4A4A46),
    accent = Color(0xFFD97757),
    onAccent = Color(0xFFFFFFFF),
    disabled = Color(0xFF4A4A46),
)

val LocalChatColors = staticCompositionLocalOf { LightChatColors }

val VazirmatnFontFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

object ChatTheme {
    val colors: ChatColors
        @Composable @ReadOnlyComposable get() = LocalChatColors.current
}

@Composable
fun ChatUITheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) DarkChatColors else LightChatColors
    val scheme = if (dark) {
        darkColorScheme(primary = c.accent, background = c.background, surface = c.background,
            onBackground = c.text, onSurface = c.text)
    } else {
        lightColorScheme(primary = c.accent, background = c.background, surface = c.background,
            onBackground = c.text, onSurface = c.text)
    }
    CompositionLocalProvider(
        LocalChatColors provides c,
        LocalTextStyle provides TextStyle(fontFamily = VazirmatnFontFamily),
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** جرقه‌ی چهارپر ساده (آیکن تزئینی، بدون هیچ لوگوی برند). */
@Composable
fun Spark(modifier: Modifier = Modifier, color: Color = ChatTheme.colors.accent) {
    Canvas(modifier) {
        val c = center
        val r = size.minDimension / 2f
        val k = r * 0.2f
        val p = Path().apply {
            moveTo(c.x, c.y - r)
            quadraticBezierTo(c.x + k, c.y - k, c.x + r, c.y)
            quadraticBezierTo(c.x + k, c.y + k, c.x, c.y + r)
            quadraticBezierTo(c.x - k, c.y + k, c.x - r, c.y)
            quadraticBezierTo(c.x - k, c.y - k, c.x, c.y - r)
            close()
        }
        drawPath(p, color)
    }
}
