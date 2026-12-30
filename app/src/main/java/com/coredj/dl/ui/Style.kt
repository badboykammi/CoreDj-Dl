package com.coredj.dl.ui

import android.graphics.Typeface
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coredj.dl.Theme

/** Condensed type, so long remix titles fit on one or two lines. */
val Narrow = FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))

// Black for a dark booth. Colour is kept for one job: saying which format a file is, everywhere it appears.
private val Dark = darkColorScheme(
    primary = Color(0xFFF1F3F5), onPrimary = Color.Black,
    background = Color.Black, onBackground = Color(0xFFF1F3F5),
    surface = Color.Black, onSurface = Color(0xFFF1F3F5),
    surfaceVariant = Color(0xFF1B1F24), onSurfaceVariant = Color(0xFFA3ABB5),
    surfaceContainer = Color(0xFF101317), surfaceContainerHigh = Color(0xFF181C21), surfaceContainerHighest = Color(0xFF1F242A),
    surfaceContainerLow = Color(0xFF0C0E11),
    secondaryContainer = Color(0xFF262C33), onSecondaryContainer = Color(0xFFF1F3F5),
    outline = Color(0xFF4A535D), outlineVariant = Color(0xFF22272D), error = Color(0xFFFF7A70), onError = Color.Black,
)

private val Light = lightColorScheme(
    primary = Color(0xFF14181C), onPrimary = Color.White,
    background = Color.White, onBackground = Color(0xFF14181C),
    surface = Color.White, onSurface = Color(0xFF14181C),
    surfaceVariant = Color(0xFFEDF0F3), onSurfaceVariant = Color(0xFF56606B),
    surfaceContainer = Color(0xFFF4F6F8), surfaceContainerHigh = Color(0xFFECEFF2), surfaceContainerHighest = Color(0xFFE4E8EC),
    surfaceContainerLow = Color(0xFFF8F9FA),
    secondaryContainer = Color(0xFFDFE4E9), onSecondaryContainer = Color(0xFF14181C),
    outline = Color(0xFF8A949E), outlineVariant = Color(0xFFDDE2E7), error = Color(0xFFB3261E), onError = Color.White,
)

/** Blue for FLAC, violet for AIFF, amber for MP3. The format's name always appears beside it. */
@Composable fun formatColor(format: Int): Color {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return when (format) {
        1 -> if (dark) Color(0xFF38C6F4) else Color(0xFF0077A3)
        2 -> if (dark) Color(0xFFB79CFF) else Color(0xFF6A47C9)
        else -> if (dark) Color(0xFFF7B23B) else Color(0xFF9A6200)
    }
}

private val base = TextStyle(fontFamily = FontFamily.SansSerif)

@Composable fun Look(theme: Theme, content: @Composable () -> Unit) {
    val dark = theme == Theme.Dark || theme == Theme.System && isSystemInDarkTheme()
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        shapes = Shapes(RoundedCornerShape(3.dp), RoundedCornerShape(4.dp), RoundedCornerShape(6.dp), RoundedCornerShape(10.dp), RoundedCornerShape(12.dp)),
        typography = Typography(
            headlineLarge = base.copy(fontFamily = Narrow, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 42.sp, letterSpacing = (-0.5).sp),
            titleLarge = base.copy(fontFamily = Narrow, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 28.sp),
            titleMedium = base.copy(fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp),
            bodyLarge = base.copy(fontSize = 16.sp, lineHeight = 23.sp),
            bodyMedium = base.copy(fontSize = 14.sp, lineHeight = 20.sp),
            bodySmall = base.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
            labelLarge = base.copy(fontWeight = FontWeight.Medium, fontSize = 14.sp),
            labelMedium = base.copy(fontWeight = FontWeight.Medium, fontSize = 12.sp),
        ),
        content = content,
    )
}
