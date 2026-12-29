package com.backrooms.vhs.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

object VhsColors {
    val BgVoid = Color(0xFF0B0D0C)
    val PanelBg = Color(0xCC0E110F)
    val PanelSolid = Color(0xF0111412)
    val BorderMuted = Color(0x66C7C3A3)
    val BorderBright = Color(0xCCF2E499)
    val RecRed = Color(0xFFE53935)
    val PhosphorWhite = Color(0xFFF2F4EF)
    val MustardYellow = Color(0xFFD9C35F)
    val AmberWarn = Color(0xFFF5B041)
    val GlitchMint = Color(0xFF39D9A9)
    val HealthGreen = Color(0xFF8BC34A)
    val SanityBlue = Color(0xFF64B5F6)
    val MutedText = Color(0xFFA8ADA2)
}

val VhsDisplayFont = FontFamily(
    Font(R.font.vt323, FontWeight.Normal)
)

val VhsMonoFont = FontFamily(
    Font(R.font.ibm_plex_mono, FontWeight.Normal)
)

object BackroomsUiTheme {
    // Shared colors
    val BgVoid = VhsColors.BgVoid
    val PanelBg = Color(0xD90E1210)
    val PanelSolid = Color(0xF5111513)
    val PanelCrt = Color(0xF507120D)
    val SurfaceDark = Color(0xCC090C0B)
    val BorderMuted = Color(0x66C7C3A3)
    val BorderBright = Color(0xCCF2E499)
    val AccentMustard = VhsColors.MustardYellow
    val AccentAmber = VhsColors.AmberWarn
    val AccentMint = VhsColors.GlitchMint
    val AccentRed = VhsColors.RecRed
    val AccentGreen = VhsColors.HealthGreen
    val AccentBlue = VhsColors.SanityBlue
    val TextPrimary = VhsColors.PhosphorWhite
    val TextMuted = VhsColors.MutedText

    // Category accent colors for InventorySlotBox
    val CatResource = Color(0xFFD2A679)
    val CatStructure = Color(0xFFF5B041)
    val CatConsumable = Color(0xFF88D49E)
    val CatTactical = Color(0xFF7EC8E3)
    val CatTool = Color(0xFFE5989B)

    // Shapes (unified 8.dp panels, 6.dp slots/buttons)
    val PanelShape = RoundedCornerShape(8.dp)
    val SlotShape = RoundedCornerShape(6.dp)
    val ChipShape = RoundedCornerShape(4.dp)

    // Spacing tokens
    val PanelPadding = 12.dp
    val PanelGap = 8.dp
    val SlotGap = 6.dp
    val ButtonHeight = 48.dp

    // Typography references
    val DisplayFont = VhsDisplayFont
    val MonoFont = VhsMonoFont
}

private val VhsColorScheme = darkColorScheme(
    primary = VhsColors.MustardYellow,
    onPrimary = VhsColors.BgVoid,
    secondary = VhsColors.AmberWarn,
    onSecondary = VhsColors.BgVoid,
    tertiary = VhsColors.GlitchMint,
    background = VhsColors.BgVoid,
    onBackground = VhsColors.PhosphorWhite,
    surface = VhsColors.PanelSolid,
    onSurface = VhsColors.PhosphorWhite,
    error = VhsColors.RecRed,
    onError = VhsColors.PhosphorWhite
)

private val VhsTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = VhsDisplayFont,
        fontWeight = FontWeight.Normal,
        fontSize = 48.sp,
        lineHeight = 48.sp,
        letterSpacing = 2.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = VhsDisplayFont,
        fontWeight = FontWeight.Normal,
        fontSize = 30.sp,
        lineHeight = 32.sp,
        letterSpacing = 1.5.sp
    ),
    titleMedium = TextStyle(
        fontFamily = VhsMonoFont,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.8.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = VhsMonoFont,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = VhsMonoFont,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.5.sp
    )
)

@Composable
fun BackroomsVhsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VhsColorScheme,
        typography = VhsTypography,
        content = content
    )
}
