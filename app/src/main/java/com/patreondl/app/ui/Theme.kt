package com.patreondl.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.patreondl.app.R

val Cobalt = Color(0xFF1F3BD6)
val Ink = Color(0xFF10163A)
private val Paper = Color(0xFFF4F5F7)
private val Muted = Color(0xFF454B6B)
val MutedOnInk = Color(0xFFC8CEEB)
val LineOnInk = Color(0xFF454B6B)
private val DarkPaper = Color(0xFF0A0E26)
private val Danger = Color(0xFFB3261E)
private val DangerOnDark = Color(0xFFFFB4AB)

@OptIn(ExperimentalTextApi::class)
private fun bricolage(weight: Int) = Font(
    R.font.bricolage_grotesque,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private val Bricolage = FontFamily(bricolage(400), bricolage(600), bricolage(800))

private val DockTypography = Typography(
    displaySmall = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(800), fontSize = 30.sp, lineHeight = 33.sp),
    headlineSmall = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(800), fontSize = 24.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(600), fontSize = 17.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(400), fontSize = 15.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(400), fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(600), fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight(600), fontSize = 13.sp, lineHeight = 18.sp),
)

@Immutable
data class DockColors(val muted: Color, val line: Color)

val LocalDockColors = staticCompositionLocalOf { DockColors(Muted, Color(0xFFD7DAE5)) }

@Composable
fun DockTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) {
        darkColorScheme(
            primary = Cobalt, onPrimary = Color.White,
            background = DarkPaper, onBackground = Paper,
            surface = DarkPaper, onSurface = Paper,
            surfaceVariant = Ink, onSurfaceVariant = MutedOnInk,
            surfaceContainer = Ink, surfaceContainerHigh = Ink, surfaceContainerHighest = LineOnInk,
            error = DangerOnDark, outline = LineOnInk,
        )
    } else {
        lightColorScheme(
            primary = Cobalt, onPrimary = Color.White,
            background = Paper, onBackground = Ink,
            surface = Paper, onSurface = Ink,
            surfaceVariant = Color.White, onSurfaceVariant = Muted,
            surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFD7DAE5),
            error = Danger, outline = Ink,
        )
    }
    val extra = if (dark) DockColors(MutedOnInk, LineOnInk) else DockColors(Muted, Color(0xFFD7DAE5))
    CompositionLocalProvider(LocalDockColors provides extra, LocalContentColor provides scheme.onBackground) {
        MaterialTheme(colorScheme = scheme, typography = DockTypography, content = content)
    }
}
