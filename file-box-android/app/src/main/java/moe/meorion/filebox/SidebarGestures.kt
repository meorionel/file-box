package moe.meorion.filebox

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

@Stable
internal class SidebarState(private val scope: CoroutineScope) {
    var fraction by mutableFloatStateOf(0f)
        private set
    var isOpen by mutableStateOf(false)
        private set
    var isDragging by mutableStateOf(false)
        private set
    val isVisible: Boolean get() = isOpen || isDragging || fraction > 0f
    private var animation: Job? = null

    fun settle(open: Boolean) {
        animation?.cancel()
        isOpen = open
        isDragging = false
        animation = scope.launch {
            animate(fraction, if (open) 1f else 0f, animationSpec = tween(240, easing = FastOutSlowInEasing)) { value, _ ->
                fraction = value
            }
        }
    }

    fun dragBy(pixels: Float, drawerWidth: Float) {
        animation?.cancel()
        isDragging = true
        fraction = (fraction + pixels / drawerWidth).coerceIn(0f, 1f)
    }
}

/** Local history opens to the right; remote history reserves a wider left-edge opening area. */
@Composable
internal fun Modifier.sidebarGestures(state: SidebarState, enabled: Boolean,
    openFromContent: Boolean = false, excludedBounds: Rect = Rect.Zero): Modifier {
    val canDrag by rememberUpdatedState(enabled)
    val contentOpensDrawer by rememberUpdatedState(openFromContent)
    val excludedArea by rememberUpdatedState(excludedBounds)
    return pointerInput(state) {
        val edgeWidth = minOf(96.dp.toPx(), size.width * .25f)
        val flingThreshold = 200.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!canDrag) return@awaitEachGesture
            if (!state.isVisible && (excludedArea.contains(down.position) ||
                    (!contentOpensDrawer && down.position.x > edgeWidth))) return@awaitEachGesture
            val wasOpen = state.isOpen
            val startedVisible = state.isVisible
            val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
            val drawerWidth = size.width * .83f
            var dragging = false
            var released = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.count { it.pressed } > 1 || change.isConsumed || !canDrag) break
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!change.pressed) {
                        if (dragging) {
                            change.consume()
                            val velocity = tracker.calculateVelocity().x
                            state.settle(when {
                                velocity > flingThreshold -> true
                                velocity < -flingThreshold -> false
                                else -> state.fraction >= .5f
                            })
                            released = true
                        }
                        break
                    }
                    if (!dragging) {
                        val delta = change.position - down.position
                        if (abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) >= abs(delta.x)) break
                        if (abs(delta.x) <= viewConfiguration.touchSlop) continue
                        if (!startedVisible && delta.x < 0f) break
                        dragging = true
                        state.dragBy(delta.x - sign(delta.x) * viewConfiguration.touchSlop, drawerWidth)
                    } else {
                        state.dragBy(change.positionChange().x, drawerWidth)
                    }
                    // Initial pass claims the drag before the horizontal pager can consume it.
                    change.consume()
                }
            } finally {
                if (dragging && !released) state.settle(wasOpen)
            }
        }
    }
}
