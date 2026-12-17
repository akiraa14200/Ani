package ryko.presentation.theme

import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.materialkolor.Contrast
import com.materialkolor.DynamicMaterialExpressiveTheme
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import eu.kanade.tachiyomi.data.preference.PreferencesHelper
import eu.kanade.tachiyomi.util.system.ThemeUtil
import uy.kohesive.injekt.injectLazy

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
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF242620),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF080A06),
    surfaceContainer = Color(0xFF0D100A),
    surfaceContainerHigh = Color(0xFF141710),
    surfaceContainerHighest = Color(0xFF1C2017),
)

@Composable
fun RykoTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferences: PreferencesHelper by injectLazy()
    val nightMode by preferences.nightMode().changes().collectAsState(initial = preferences.nightMode().get())
    val accentName by preferences.rykoAccent().changes().collectAsState(initial = preferences.rykoAccent().get())
    val dynamicEnabled by preferences.rykoDynamicColors().changes().collectAsState(initial = preferences.rykoDynamicColors().get())
    val contrastLevel by preferences.rykoContrast().changes().collectAsState(initial = preferences.rykoContrast().get())

    val isDark = when (nightMode) {
        AppCompatDelegate.MODE_NIGHT_YES -> true
        AppCompatDelegate.MODE_NIGHT_NO -> false
        else -> isSystemInDarkTheme()
    }
    val isAmoled = isDark && ThemeUtil.isPitchBlack(context)
    val palette = RykoPalette.fromId(accentName)
    val contrast = when (contrastLevel) {
        "MEDIUM" -> Contrast.Medium.value
        "HIGH" -> Contrast.High.value
        else -> Contrast.Default.value
    }

    val expressiveShapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(14.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(36.dp),
    )

    if (dynamicEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val systemScheme = if (isDark) {
            dynamicDarkColorScheme(context)
        } else {
            dynamicLightColorScheme(context)
        }
        val colorScheme = systemScheme
            .withContrast(contrastLevel, isDark)
            .let { if (isAmoled) it.amoled() else it }

        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            typography = Typography(),
            shapes = expressiveShapes,
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    } else {
        DynamicMaterialExpressiveTheme(
            seedColor = palette.seedColor,
            primary = palette.seedColor,
            secondary = palette.secondarySeed,
            tertiary = palette.tertiarySeed,
            neutral = Color(0xFF777A70),
            neutralVariant = Color(0xFF7C7F73),
            isDark = isDark,
            isAmoled = isAmoled,
            style = PaletteStyle.Expressive,
            contrastLevel = contrast,
            specVersion = ColorSpec.SpecVersion.SPEC_2025,
            shapes = expressiveShapes,
            typography = Typography(),
            motionScheme = MotionScheme.expressive(),
            animate = true,
            content = content,
        )
    }
}
