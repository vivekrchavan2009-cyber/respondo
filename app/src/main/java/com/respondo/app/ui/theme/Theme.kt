package com.respondo.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.respondo.app.data.AppTheme

data class RC(
    val bg: Color, val bg2: Color, val accent: Color, val accent2: Color,
    val text: Color, val dim: Color, val warn: Color, val danger: Color, val ok: Color,
)

fun paletteFor(t: AppTheme): RC {
    val base = RC(
        bg = Color(0xFF060B18), bg2 = Color(0xFF0D1B3A), accent = Color(0xFF22D3EE), accent2 = Color(0xFF3B82F6),
        text = Color(0xFFEAF2FF), dim = Color(0xFF8CA0C4), warn = Color(0xFFFBBF24), danger = Color(0xFFFB4B6B), ok = Color(0xFF34D399),
    )
    return when (t) {
        AppTheme.CYAN -> base
        AppTheme.VIOLET -> base.copy(bg = Color(0xFF0A0716), bg2 = Color(0xFF1B1240), accent = Color(0xFFA78BFA), accent2 = Color(0xFF6366F1))
        AppTheme.EMERALD -> base.copy(bg = Color(0xFF05100E), bg2 = Color(0xFF0A2A24), accent = Color(0xFF34D399), accent2 = Color(0xFF14B8A6), ok = Color(0xFF22D3EE))
    }
}

val LocalRC = staticCompositionLocalOf { paletteFor(AppTheme.CYAN) }

/** animate=false while the app is in the background or in Power Saver: no infinite animations are composed. */
data class UiPower(val animate: Boolean)
val LocalUiPower = staticCompositionLocalOf { UiPower(true) }

@Composable
fun RespondoTheme(theme: AppTheme, content: @Composable () -> Unit) {
    val rc = paletteFor(theme)
    val scheme = darkColorScheme(
        primary = rc.accent, onPrimary = rc.bg, secondary = rc.accent2, background = rc.bg, surface = rc.bg2,
        onBackground = rc.text, onSurface = rc.text, error = rc.danger,
    )
    CompositionLocalProvider(LocalRC provides rc) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
