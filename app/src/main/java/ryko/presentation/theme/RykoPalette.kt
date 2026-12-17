package ryko.presentation.theme

import androidx.annotation.StyleRes
import androidx.compose.ui.graphics.Color
import eu.kanade.tachiyomi.R

/**
 * The single palette catalogue used by Compose and the Android View theme adapter.
 * Seed colours are fed into MaterialKolor; View overlays keep native Mihon screens
 * visually aligned with the selected palette.
 */
enum class RykoPalette(
    val title: String,
    val seedColor: Color,
    val secondarySeed: Color,
    val tertiarySeed: Color,
    @StyleRes val viewThemeOverlayRes: Int,
) {
    SAKURA(
        "Sakura",
        Color(0xFFB52B68),
        Color(0xFF79515E),
        Color(0xFF775A32),
        R.style.ThemeOverlay_Ryko_Palette_Sakura,
    ),
    OCEAN(
        "Ocean",
        Color(0xFF005AC1),
        Color(0xFF536078),
        Color(0xFF006B60),
        R.style.ThemeOverlay_Ryko_Palette_Ocean,
    ),
    LAVENDER(
        "Lavender",
        Color(0xFF6B4FA1),
        Color(0xFF635B71),
        Color(0xFF7B5260),
        R.style.ThemeOverlay_Ryko_Palette_Lavender,
    ),
    EMERALD(
        "Emerald",
        Color(0xFF006B45),
        Color(0xFF506352),
        Color(0xFF52617D),
        R.style.ThemeOverlay_Ryko_Palette_Emerald,
    ),
    SUNSET(
        "Sunset",
        Color(0xFFA64B16),
        Color(0xFF765A4B),
        Color(0xFF6A5F32),
        R.style.ThemeOverlay_Ryko_Palette_Sunset,
    ),
    ROSEWOOD(
        "Rosewood",
        Color(0xFFA12F4F),
        Color(0xFF75565C),
        Color(0xFF755A3F),
        R.style.ThemeOverlay_Ryko_Palette_Rosewood,
    ),
    ARCTIC(
        "Arctic",
        Color(0xFF006A75),
        Color(0xFF4E6265),
        Color(0xFF52617D),
        R.style.ThemeOverlay_Ryko_Palette_Arctic,
    ),
    AMETHYST(
        "Amethyst",
        Color(0xFF6545A3),
        Color(0xFF655B78),
        Color(0xFF80536F),
        R.style.ThemeOverlay_Ryko_Palette_Amethyst,
    ),
    GRAPHITE(
        "Graphite",
        Color(0xFF52545A),
        Color(0xFF5D5F66),
        Color(0xFF6A5D4D),
        R.style.ThemeOverlay_Ryko_Palette_Graphite,
    ),
    OLIVE(
        "Ryko Olive",
        Color(0xFF4C662B),
        Color(0xFF586249),
        Color(0xFF386663),
        R.style.ThemeOverlay_Ryko_Palette_Olive,
    );

    companion object {
        fun fromId(id: String): RykoPalette {
            val normalized = when (id.uppercase()) {
                "PINK" -> SAKURA
                "BLUE" -> OCEAN
                "PURPLE" -> LAVENDER
                "GREEN" -> EMERALD
                "ORANGE", "AMBER" -> SUNSET
                "RED" -> ROSEWOOD
                "TEAL", "CYAN" -> ARCTIC
                "INDIGO" -> AMETHYST
                else -> entries.firstOrNull { it.name == id.uppercase() } ?: OLIVE
            }
            return normalized
        }
    }
}
