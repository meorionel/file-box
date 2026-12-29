package moe.meorion.filebox.ui.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode

private val palette = lightColorScheme(
    primary = Ink, onPrimary = Color.White, secondary = Titanium,
    secondaryContainer = Color(0xFFF0F5FF), onSecondaryContainer = Ink,
    background = Color.White, surface = Color.White, surfaceContainerLow = Color(0xFFF7F8FA), surfaceContainer = Color.White, surfaceTint = Color.Transparent,
    outline = Color(0xFFD9D9DE), outlineVariant = Color(0xFFE8EBEF),
    onBackground = Ink, onSurface = Ink, onSurfaceVariant = Titanium, error = Ember,
)

private object NoClickIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode =
        object : Modifier.Node(), DrawModifierNode {
            override fun ContentDrawScope.draw() = drawContent()
        }

    override fun equals(other: Any?) = other === this
    override fun hashCode() = System.identityHashCode(this)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileboxTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = palette, typography = Typography) {
        CompositionLocalProvider(
            LocalIndication provides NoClickIndication,
            LocalRippleConfiguration provides null,
            content = content,
        )
    }
}
