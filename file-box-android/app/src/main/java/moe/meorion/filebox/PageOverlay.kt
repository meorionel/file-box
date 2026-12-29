package moe.meorion.filebox

import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Keep the outgoing page alive until exit completes, including its preview cache. */
@Composable
internal fun <T> PageOverlay(value: T?, key: (T) -> String, content: @Composable (T) -> Unit) {
    AnimatedContent(targetState = value, modifier = Modifier.fillMaxSize(),
        contentKey = { it?.let(key) }, label = "Page overlay",
        transitionSpec = {
            val enter = fadeIn(tween(220)) + slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it / 10 }
            val exit = fadeOut(tween(180)) + slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 10 }
            enter togetherWith exit using SizeTransform(clip = false)
        }) { page -> page?.let { content(it) } }
}
