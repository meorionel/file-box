package moe.meorion.filebox

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** A preview keeps its request until its exit animation has actually left composition. */
internal val LocalPreviewBackground = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

private fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Only the pager owns the activity window, so offscreen pages cannot change its bars. */
@Composable
internal fun SystemBarAppearance(darkBackground: Boolean) {
    val view = LocalView.current
    val window = view.context.activity()?.window ?: return
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    DisposableEffect(window, controller) {
        val statusWasLight = controller.isAppearanceLightStatusBars
        val navigationWasLight = controller.isAppearanceLightNavigationBars
        val navigationContrast = if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced else false
        onDispose {
            controller.isAppearanceLightStatusBars = statusWasLight
            controller.isAppearanceLightNavigationBars = navigationWasLight
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = navigationContrast
        }
    }
    SideEffect {
        controller.isAppearanceLightStatusBars = !darkBackground
        controller.isAppearanceLightNavigationBars = !darkBackground
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
    }
}

@Composable
internal fun PreviewSystemBars(darkBackground: Boolean) {
    val request = LocalPreviewBackground.current
    DisposableEffect(request, darkBackground) {
        request(darkBackground)
        onDispose { request(false) }
    }
}
