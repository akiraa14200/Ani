package ryko.presentation.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.appcompat.app.AppCompatDelegate
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.ThemeUtil
import uy.kohesive.injekt.injectLazy

private val RykoLightColors = lightColorScheme(
    primary = Color(0xFF4C662B), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDEDA3), onPrimaryContainer = Color(0xFF354E16),
    secondary = Color(0xFF586249), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE7C8), onSecondaryContainer = Color(0xFF404A33),
    tertiary = Color(0xFF386663), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFBCECE7), onTertiaryContainer = Color(0xFF1F4E4B),
    background = Color(0xFFF9FAEF), onBackground = Color(0xFF1A1C16),
    surface = Color(0xFFF9FAEF), onSurface = Color(0xFF1A1C16),
    surfaceVariant = Color(0xFFE1E4D5), onSurfaceVariant = Color(0xFF44483D),
    surfaceTint = Color(0xFF4C662B), inverseSurface = Color(0xFF2F312A),
    inverseOnSurface = Color(0xFFF1F1E7), inversePrimary = Color(0xFFB1D18A),
    outline = Color(0xFF75796C), outlineVariant = Color(0xFFC5C8BA),
    surfaceDim = Color(0xFFDADBD0), surfaceBright = Color(0xFFF9FAEF),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF3F4E9),
    surfaceContainer = Color(0xFFEEEFE3), surfaceContainerHigh = Color(0xFFE8E9DE),
    surfaceContainerHighest = Color(0xFFE2E3D8),
)

private val RykoDarkColors = darkColorScheme(
    primary = Color(0xFFB1D18A), onPrimary = Color(0xFF1F3701),
    primaryContainer = Color(0xFF354E16), onPrimaryContainer = Color(0xFFCDEDA3),
    secondary = Color(0xFFBFCBAD), onSecondary = Color(0xFF29321E),
    secondaryContainer = Color(0xFF404A33), onSecondaryContainer = Color(0xFFDCE7C8),
    tertiary = Color(0xFFA0D0CB), onTertiary = Color(0xFF003735),
    tertiaryContainer = Color(0xFF1F4E4B), onTertiaryContainer = Color(0xFFBCECE7),
    background = Color(0xFF12140E), onBackground = Color(0xFFE2E3D8),
    surface = Color(0xFF12140E), onSurface = Color(0xFFE2E3D8),
    surfaceVariant = Color(0xFF44483D), onSurfaceVariant = Color(0xFFC5C8BA),
    surfaceTint = Color(0xFFB1D18A), inverseSurface = Color(0xFFE2E3D8),
    inverseOnSurface = Color(0xFF2F312A), inversePrimary = Color(0xFF4C662B),
    outline = Color(0xFF8F9285), outlineVariant = Color(0xFF44483D),
    surfaceDim = Color(0xFF12140E), surfaceBright = Color(0xFF383A32),
    surfaceContainerLowest = Color(0xFF0C0F09), surfaceContainerLow = Color(0xFF1A1C16),
    surfaceContainer = Color(0xFF1E201A), surfaceContainerHigh = Color(0xFF282B24),
    surfaceContainerHighest = Color(0xFF33362E),
)

private data class AccentPalette(
    val light: Color, val lightOn: Color, val lightContainer: Color, val lightOnContainer: Color,
    val dark: Color, val darkOn: Color, val darkContainer: Color, val darkOnContainer: Color,
)

private val AccentPalettes = mapOf(
    "OLIVE" to AccentPalette(Color(0xFF4C662B), Color.White, Color(0xFFCDEDA3), Color(0xFF354E16), Color(0xFFB1D18A), Color(0xFF1F3701), Color(0xFF354E16), Color(0xFFCDEDA3)),
    "PINK" to AccentPalette(Color(0xFFB00050), Color.White, Color(0xFFFFD9E3), Color(0xFF3E0019), Color(0xFFFFB1C8), Color(0xFF65002B), Color(0xFF8F003D), Color(0xFFFFD9E3)),
    "BLUE" to AccentPalette(Color(0xFF005AC1), Color.White, Color(0xFFD8E2FF), Color(0xFF001A41), Color(0xFFADC6FF), Color(0xFF002F67), Color(0xFF004494), Color(0xFFD8E2FF)),
    "GREEN" to AccentPalette(Color(0xFF006D3A), Color.White, Color(0xFF9CF6B0), Color(0xFF00210D), Color(0xFF80D99A), Color(0xFF00391A), Color(0xFF00522A), Color(0xFF9CF6B0)),
    "PURPLE" to AccentPalette(Color(0xFF6750A4), Color.White, Color(0xFFE9DDFF), Color(0xFF22005D), Color(0xFFD0BCFF), Color(0xFF381E72), Color(0xFF4F378B), Color(0xFFE9DDFF)),
    "ORANGE" to AccentPalette(Color(0xFF8B5000), Color.White, Color(0xFFFFDDB8), Color(0xFF2D1600), Color(0xFFFFB95F), Color(0xFF482900), Color(0xFF673D00), Color(0xFFFFDDB8)),
    "TEAL" to AccentPalette(Color(0xFF006A60), Color.White, Color(0xFF9CF1E5), Color(0xFF00201C), Color(0xFF80D5C9), Color(0xFF003731), Color(0xFF005048), Color(0xFF9CF1E5)),
    "RED" to AccentPalette(Color(0xFFBA1A1A), Color.White, Color(0xFFFFDAD6), Color(0xFF410002), Color(0xFFFFB4AB), Color(0xFF690005), Color(0xFF93000A), Color(0xFFFFDAD6)),
    "INDIGO" to AccentPalette(Color(0xFF4F46A5), Color.White, Color(0xFFE2DFFF), Color(0xFF170F5C), Color(0xFFC4C0FF), Color(0xFF2D267D), Color(0xFF443B91), Color(0xFFE2DFFF)),
    "AMBER" to AccentPalette(Color(0xFF765B00), Color.White, Color(0xFFFFE08A), Color(0xFF251A00), Color(0xFFE9C349), Color(0xFF3D2F00), Color(0xFF594400), Color(0xFFFFE08A)),
    "CYAN" to AccentPalette(Color(0xFF006874), Color.White, Color(0xFF9EEFFD), Color(0xFF001F24), Color(0xFF4FD8EB), Color(0xFF00363D), Color(0xFF004F58), Color(0xFF9EEFFD)),
)

private fun ColorScheme.withAccent(accent: AccentPalette, dark: Boolean): ColorScheme = copy(
    primary = if (dark) accent.dark else accent.light,
    onPrimary = if (dark) accent.darkOn else accent.lightOn,
    primaryContainer = if (dark) accent.darkContainer else accent.lightContainer,
    onPrimaryContainer = if (dark) accent.darkOnContainer else accent.lightOnContainer,
    inversePrimary = if (dark) accent.light else accent.dark,
    surfaceTint = if (dark) accent.dark else accent.light,
)


private fun ColorScheme.withContrast(level: String, dark: Boolean): ColorScheme = when (level) {
    "MEDIUM" -> copy(
        onSurface = if (dark) Color(0xFFF4F4F4) else Color(0xFF111111),
        onSurfaceVariant = if (dark) Color(0xFFE0E0E0) else Color(0xFF303030),
        outline = if (dark) Color(0xFFB8B8B8) else Color(0xFF555555),
        outlineVariant = if (dark) Color(0xFF777777) else Color(0xFF888888),
    )
    "HIGH" -> copy(
        onSurface = if (dark) Color.White else Color.Black,
        onSurfaceVariant = if (dark) Color.White else Color(0xFF171717),
        outline = if (dark) Color(0xFFE0E0E0) else Color(0xFF303030),
        outlineVariant = if (dark) Color(0xFFAAAAAA) else Color(0xFF666666),
    )
    else -> this
}

private fun ColorScheme.amoled(): ColorScheme = copy(
    background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
    surfaceBright = Color(0xFF242620), surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF080A06), surfaceContainer = Color(0xFF0D100A),
    surfaceContainerHigh = Color(0xFF141710), surfaceContainerHighest = Color(0xFF1C2017),
)

@Composable
fun RykoTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferences: PreferencesHelper by injectLazy()
    val nightMode by preferences.nightMode().changes().collectAsState(initial = preferences.nightMode().get())
    val accentName by preferences.rykoAccent().changes().collectAsState(initial = preferences.rykoAccent().get())
    val dynamicEnabled by preferences.rykoDynamicColors().changes().collectAsState(initial = preferences.rykoDynamicColors().get())
    val contrastLevel by preferences.rykoContrast().changes().collectAsState(initial = preferences.rykoContrast().get())
    val systemDark = isSystemInDarkTheme()
    val isDark = when (nightMode) {
        AppCompatDelegate.MODE_NIGHT_YES -> true
        AppCompatDelegate.MODE_NIGHT_NO -> false
        else -> systemDark
    }
    val dynamicAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val baseScheme = when {
        dynamicEnabled && dynamicAvailable && isDark -> dynamicDarkColorScheme(context)
        dynamicEnabled && dynamicAvailable -> dynamicLightColorScheme(context)
        isDark -> RykoDarkColors
        else -> RykoLightColors
    }
    val accent = AccentPalettes[accentName] ?: AccentPalettes.getValue("OLIVE")
    val colourScheme = (if (dynamicEnabled && dynamicAvailable) baseScheme else baseScheme.withAccent(accent, isDark))
        .withContrast(contrastLevel, isDark)
        .let { if (isDark && ThemeUtil.isPitchBlack(context)) it.amoled() else it }

    val expressiveShapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(14.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(36.dp),
    )

    MaterialExpressiveTheme(
        colorScheme = colourScheme,
        typography = Typography(),
        shapes = expressiveShapes,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
