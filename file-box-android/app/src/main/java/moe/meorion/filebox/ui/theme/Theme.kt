package moe.meorion.filebox.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val palette = lightColorScheme(
    primary = Ink, onPrimary = Color.White, secondary = Titanium,
    background = Air, surface = Air, surfaceContainerLow = Air,
    onBackground = Ink, onSurface = Ink, onSurfaceVariant = Titanium, error = Ember,
)

@Composable
fun FileboxTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = palette, typography = Typography, content = content)
}
