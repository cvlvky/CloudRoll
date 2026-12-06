package com.cvlvky.cloudroll.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cvlvky.cloudroll.data.Prefs

/**
 * The colours, as plain ARGB numbers.
 *
 * They are kept as ints rather than Compose colours so the contrast rules that make this theme
 * readable can be checked in a plain unit test, without a phone and without drawing anything.
 */
object Brand {
    // Neutral ladder. The dark ladder is deliberately deep: the app is for watching, not reading.
    const val Ink = 0xFF0E1116.toInt()          // dark background
    const val InkLowest = 0xFF090B0F.toInt()
    const val InkLow = 0xFF12151B.toInt()
    const val InkMid = 0xFF161A21.toInt()
    const val InkHigh = 0xFF1B2028.toInt()
    const val InkHighest = 0xFF212731.toInt()
    const val Paper = 0xFFFAFBFF.toInt()        // light background
    const val PaperLow = 0xFFFFFFFF.toInt()
    const val PaperMid = 0xFFF1F3F9.toInt()
    const val PaperHigh = 0xFFE7EAF2.toInt()

    const val TextDark = 0xFFE6E9EF.toInt()     // on dark surfaces
    const val TextDarkSoft = 0xFFA8B0BE.toInt()
    const val TextLight = 0xFF10141A.toInt()    // on light surfaces
    const val TextLightSoft = 0xFF4A5361.toInt()

    const val OutlineDark = 0xFF6E7887.toInt()
    const val OutlineDarkSoft = 0xFF2A313B.toInt()
    const val OutlineLight = 0xFF76808F.toInt()
    const val OutlineLightSoft = 0xFFD2D7E2.toInt()

    const val ErrorDark = 0xFFFFB4AB.toInt()
    const val OnErrorDark = 0xFF690005.toInt()
    const val ErrorContainerDark = 0xFF93000A.toInt()
    const val OnErrorContainerDark = 0xFFFFDAD6.toInt()
    const val ErrorLight = 0xFFBA1A1A.toInt()
    const val OnErrorLight = 0xFFFFFFFF.toInt()
    const val ErrorContainerLight = 0xFFFFDAD6.toInt()
    const val OnErrorContainerLight = 0xFF410002.toInt()

    /** AMOLED: true black, so an OLED panel switches those pixels off entirely. */
    const val Amoled = 0xFF000000.toInt()
    const val AmoledRaised = 0xFF07090C.toInt()
}

/**
 * An accent colour: the primary and container slots it needs in both themes, and nothing else.
 * Everything else in the scheme comes from the neutral ladder, so an accent cannot make the app
 * unreadable by accident: the contrast test checks every pair below.
 */
data class Accent(
    val name: String,
    val darkPrimary: Int,
    val darkOnPrimary: Int,
    val darkContainer: Int,
    val darkOnContainer: Int,
    val lightPrimary: Int,
    val lightOnPrimary: Int,
    val lightContainer: Int,
    val lightOnContainer: Int,
    val darkSecondary: Int,
    val lightSecondary: Int,
)

object Accents {
    val Azure = Accent(
        name = "Azure",
        darkPrimary = 0xFF9EC5FF.toInt(), darkOnPrimary = 0xFF002F63.toInt(),
        darkContainer = 0xFF0B4C8C.toInt(), darkOnContainer = 0xFFD6E3FF.toInt(),
        lightPrimary = 0xFF1565C0.toInt(), lightOnPrimary = 0xFFFFFFFF.toInt(),
        lightContainer = 0xFFD8E6FF.toInt(), lightOnContainer = 0xFF001B3E.toInt(),
        darkSecondary = 0xFF7FC8C0.toInt(), lightSecondary = 0xFF00695C.toInt(),
    )
    val Violet = Accent(
        name = "Violet",
        darkPrimary = 0xFFC9BEFF.toInt(), darkOnPrimary = 0xFF2B1A6B.toInt(),
        darkContainer = 0xFF43308F.toInt(), darkOnContainer = 0xFFE7DEFF.toInt(),
        lightPrimary = 0xFF5B43C4.toInt(), lightOnPrimary = 0xFFFFFFFF.toInt(),
        lightContainer = 0xFFE7DEFF.toInt(), lightOnContainer = 0xFF1B0B5C.toInt(),
        darkSecondary = 0xFFC0C1FF.toInt(), lightSecondary = 0xFF5B43C4.toInt(),
    )
    val Emerald = Accent(
        name = "Emerald",
        darkPrimary = 0xFF7DDBA0.toInt(), darkOnPrimary = 0xFF00391D.toInt(),
        darkContainer = 0xFF0F5533.toInt(), darkOnContainer = 0xFF9BF8BC.toInt(),
        lightPrimary = 0xFF1B6E45.toInt(), lightOnPrimary = 0xFFFFFFFF.toInt(),
        lightContainer = 0xFF9BF8BC.toInt(), lightOnContainer = 0xFF00210F.toInt(),
        darkSecondary = 0xFFA9D6B8.toInt(), lightSecondary = 0xFF1B6E45.toInt(),
    )
    val Amber = Accent(
        name = "Amber",
        darkPrimary = 0xFFFFCF7A.toInt(), darkOnPrimary = 0xFF3E2A00.toInt(),
        darkContainer = 0xFF5C4100.toInt(), darkOnContainer = 0xFFFFE3AE.toInt(),
        lightPrimary = 0xFF7C5800.toInt(), lightOnPrimary = 0xFFFFFFFF.toInt(),
        lightContainer = 0xFFFFE3AE.toInt(), lightOnContainer = 0xFF271900.toInt(),
        darkSecondary = 0xFFE8C27A.toInt(), lightSecondary = 0xFF7C5800.toInt(),
    )
    val Rose = Accent(
        name = "Rose",
        darkPrimary = 0xFFFFB1C6.toInt(), darkOnPrimary = 0xFF5E0F2C.toInt(),
        darkContainer = 0xFF8A2B49.toInt(), darkOnContainer = 0xFFFFD9E2.toInt(),
        lightPrimary = 0xFFA33053.toInt(), lightOnPrimary = 0xFFFFFFFF.toInt(),
        lightContainer = 0xFFFFD9E2.toInt(), lightOnContainer = 0xFF3F0016.toInt(),
        darkSecondary = 0xFFF0B6C4.toInt(), lightSecondary = 0xFFA33053.toInt(),
    )

    val all = listOf(Azure, Violet, Emerald, Amber, Rose)

    fun byIndex(index: Int): Accent = all.getOrElse(index) { Azure }
}

/** Dark surfaces, from deepest to highest, with true black when AMOLED is on. */
fun darkScheme(accent: Accent, amoled: Boolean = false) = darkColorScheme(
    primary = Color(accent.darkPrimary),
    onPrimary = Color(accent.darkOnPrimary),
    primaryContainer = Color(accent.darkContainer),
    onPrimaryContainer = Color(accent.darkOnContainer),
    inversePrimary = Color(accent.lightPrimary),
    secondary = Color(accent.darkSecondary),
    onSecondary = Color(0xFF003731),
    secondaryContainer = Color(0xFF243039),
    onSecondaryContainer = Color(0xFFD5E3EA),
    tertiary = Color(0xFFE3C88A),
    onTertiary = Color(0xFF3A2E00),
    background = Color(if (amoled) Brand.Amoled else Brand.Ink),
    onBackground = Color(Brand.TextDark),
    surface = Color(if (amoled) Brand.Amoled else Brand.Ink),
    onSurface = Color(Brand.TextDark),
    surfaceVariant = Color(if (amoled) Brand.AmoledRaised else Brand.InkHigh),
    onSurfaceVariant = Color(Brand.TextDarkSoft),
    surfaceContainerLowest = Color(if (amoled) Brand.Amoled else Brand.InkLowest),
    surfaceContainerLow = Color(if (amoled) Brand.Amoled else Brand.InkLow),
    surfaceContainer = Color(if (amoled) Brand.AmoledRaised else Brand.InkMid),
    surfaceContainerHigh = Color(if (amoled) Brand.AmoledRaised else Brand.InkHigh),
    surfaceContainerHighest = Color(if (amoled) Brand.AmoledRaised else Brand.InkHighest),
    outline = Color(Brand.OutlineDark),
    outlineVariant = Color(Brand.OutlineDarkSoft),
    error = Color(Brand.ErrorDark),
    onError = Color(Brand.OnErrorDark),
    errorContainer = Color(Brand.ErrorContainerDark),
    onErrorContainer = Color(Brand.OnErrorContainerDark),
    inverseSurface = Color(Brand.TextDark),
    inverseOnSurface = Color(0xFF1A1F26),
    scrim = Color(0xCC000000),
    surfaceTint = Color(accent.darkPrimary),
)

fun lightScheme(accent: Accent) = lightColorScheme(
    primary = Color(accent.lightPrimary),
    onPrimary = Color(accent.lightOnPrimary),
    primaryContainer = Color(accent.lightContainer),
    onPrimaryContainer = Color(accent.lightOnContainer),
    inversePrimary = Color(accent.darkPrimary),
    secondary = Color(accent.lightSecondary),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDCE8EC),
    onSecondaryContainer = Color(0xFF1A2A2F),
    tertiary = Color(0xFF7C5800),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(Brand.Paper),
    onBackground = Color(Brand.TextLight),
    surface = Color(Brand.Paper),
    onSurface = Color(Brand.TextLight),
    surfaceVariant = Color(Brand.PaperHigh),
    onSurfaceVariant = Color(Brand.TextLightSoft),
    surfaceContainerLowest = Color(Brand.PaperLow),
    surfaceContainerLow = Color(Brand.Paper),
    surfaceContainer = Color(Brand.PaperMid),
    surfaceContainerHigh = Color(Brand.PaperHigh),
    surfaceContainerHighest = Color(0xFFDFE3EC),
    outline = Color(Brand.OutlineLight),
    outlineVariant = Color(Brand.OutlineLightSoft),
    error = Color(Brand.ErrorLight),
    onError = Color(Brand.OnErrorLight),
    errorContainer = Color(Brand.ErrorContainerLight),
    onErrorContainer = Color(Brand.OnErrorContainerLight),
    inverseSurface = Color(0xFF1A1F26),
    inverseOnSurface = Color(Brand.Paper),
    scrim = Color(0x99000000),
    surfaceTint = Color(accent.lightPrimary),
)

/**
 * Type: one family, four weights, tight tracking on the big sizes and open tracking on the small
 * ones. Titles are for artwork and section headers; labels are for the small caps above a row.
 */
private val Type = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.6).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 23.sp, lineHeight = 29.sp, letterSpacing = (-0.3).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 21.sp, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp, letterSpacing = 0.15.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp, letterSpacing = 0.2.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.25.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.3.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.5.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Medium, fontSize = 10.sp, lineHeight = 13.sp, letterSpacing = 0.8.sp),
)

/** Corners: generous on cards and sheets, tight on chips, so the app reads as one surface family. */
private val Corners = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun isDark(): Boolean {
    val theme by Prefs.theme.flow.collectAsState()
    return when (theme) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
}

@Composable
fun CloudRollTheme(content: @Composable () -> Unit) {
    val dark = isDark()
    val dynamic by Prefs.dynamicColor.flow.collectAsState()
    val amoled by Prefs.amoled.flow.collectAsState()
    val accentIndex by Prefs.accent.flow.collectAsState()
    val context = LocalContext.current
    val accent = Accents.byIndex(accentIndex)
    val scheme = when {
        // Wallpaper colours are a light/dark pair; they never produce true black, so AMOLED wins.
        dynamic && Build.VERSION.SDK_INT >= 31 && !(dark && amoled) ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkScheme(accent, amoled)
        else -> lightScheme(accent)
    }
    MaterialTheme(colorScheme = scheme, typography = Type, shapes = Corners, content = content)
}

/** The app's own colours, without reading Settings: used by the screenshot tests. */
@Composable
fun PreviewTheme(dark: Boolean, amoled: Boolean = false, accent: Int = 0, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) darkScheme(Accents.byIndex(accent), amoled) else lightScheme(Accents.byIndex(accent)),
        typography = Type,
        shapes = Corners,
        content = content,
    )
}
