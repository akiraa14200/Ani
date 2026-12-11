package ryko.presentation.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import com.google.accompanist.themeadapter.material3.createMdc3Theme

/**
 * Ryko's Compose design system. Material 3 colors continue to follow the user's
 * selected app theme, while the shape scale uses the more expressive M3 treatment.
 */
@Composable
fun RykoTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current

    val (colourScheme) =
        @Suppress("DEPRECATION")
        createMdc3Theme(
            context = context,
            layoutDirection = layoutDirection,
            setTextColors = true,
            readTypography = false,
        )

    val expressiveShapes = Shapes(
        extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(28.dp),
        extraLarge = RoundedCornerShape(36.dp),
    )

    MaterialTheme(
        colorScheme = colourScheme!!,
        typography = Typography(),
        shapes = expressiveShapes,
        motionScheme = MotionScheme.expressive(),
        content = content,
    )
}
