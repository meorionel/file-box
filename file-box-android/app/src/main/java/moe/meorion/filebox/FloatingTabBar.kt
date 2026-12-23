package moe.meorion.filebox

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import moe.meorion.filebox.ui.theme.Ink
import moe.meorion.filebox.ui.theme.Typography

@RequiresApi(33)
private class GlassFilters(private val resources: android.content.res.Resources) {
    private fun shader(id: Int) = RuntimeShader(resources.openRawResource(id).bufferedReader().use { it.readText() })
    private val base = shader(R.raw.tab_glass)
    private val drop = shader(R.raw.tab_drop)

    fun apply(g: TabGeometry, density: Float, glass: GraphicsLayer, lens: GraphicsLayer) {
        base.setFloatUniform("u_pd", density)
        base.setFloatUniform("u_bar", g.bar)
        base.setFloatUniform("u_btn", g.button)
        drop.setFloatUniform("u_pd", density)
        drop.setFloatUniform("u_ab", g.ends)
        drop.setFloatUniform("u_rr", g.radii)
        glass.renderEffect = android.graphics.RenderEffect.createRuntimeShaderEffect(base, "src").asComposeRenderEffect()
        lens.renderEffect = android.graphics.RenderEffect.createRuntimeShaderEffect(drop, "src").asComposeRenderEffect()
    }
}

@Composable
internal fun FloatingTabBar(
    motion: TabMotion, labels: List<String>, busy: Boolean, backdrop: GraphicsLayer,
    onSwitch: (Boolean) -> Unit, onUpload: () -> Unit, modifier: Modifier = Modifier,
    demo: ((Double) -> Unit)? = null,
    pager: PagerState? = null,
    tabNavigation: () -> Boolean = { false },
) {
    val resources = LocalContext.current.resources
    val preview = LocalInspectionMode.current
    val filters = remember(resources, preview) {
        if (Build.VERSION.SDK_INT >= 33 && !preview) GlassFilters(resources) else null
    }
    val glass = rememberGraphicsLayer()
    val lens = rememberGraphicsLayer()
    val haptic = LocalHapticFeedback.current
    val switch by rememberUpdatedState(onSwitch)
    var running by remember { mutableStateOf(true) }
    var frame by remember { mutableIntStateOf(0) }
    // Tab taps already drive the springs. Only feed page gestures back into them.
    if (pager != null) LaunchedEffect(pager, motion) {
        var following = false
        snapshotFlow {
            if (pager.isScrollInProgress && !tabNavigation())
                pager.currentPage + pager.currentPageOffsetFraction
            else null
        }.collect { position ->
            if (position != null) {
                following = true
                motion.drag(position.toDouble())
                running = true
            } else if (following) {
                following = false
                motion.selected = pager.currentPage
                motion.release()
                running = true
            }
        }
    }
    if (running) LaunchedEffect(motion) {
        var previous = withFrameNanos { it }
        do {
            val now = withFrameNanos { it }
            val dt = ((now - previous) / 1e9).coerceIn(0.0, .05)
            previous = now
            demo?.invoke(dt)
            val moving = motion.advance(dt)
            frame++
        } while (moving || demo != null)
        running = false
    }

    Box(modifier.widthIn(max = 480.dp).fillMaxWidth().height(124.dp).drawWithContent {
        frame
        val g = motion.geometry(size.width / density, size.height / density)
        if (Build.VERSION.SDK_INT >= 33 && filters != null && drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
            filters.apply(g, density, glass, lens)
            glass.record {
                translate((size.width - backdrop.size.width) / 2, size.height - backdrop.size.height) {
                    drawLayer(backdrop)
                }
            }
            lens.record {
                drawLayer(glass)
                this@drawWithContent.drawContent()
            }
            drawLayer(lens)
        } else {
            scale(density, pivot = Offset.Zero) { drawFallback(g) }
            drawContent()
        }
    }) {
        Row(Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 99.dp, bottom = 22.dp)
            .fillMaxWidth().height(84.dp)
            .pointerInput(motion, busy) {
                if (busy) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val before = motion.selected
                    val tabWidth = (size.width - 12.dp.toPx()) / labels.size
                    fun drag(x: Float) {
                        if (motion.drag((x - 6.dp.toPx()) / tabWidth - .5)) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        running = true
                    }
                    motion.idle = 0.0
                    drag(down.position.x)
                    var commit = false
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            if (!change.pressed) { commit = true; change.consume(); break }
                            drag(change.position.x)
                            change.consume()
                        }
                    } finally {
                        if (!commit) motion.selected = before
                        motion.release()
                    }
                    if (commit && before != motion.selected) switch(motion.selected == 1)
                }
            }.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { index, label ->
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {
                    role = Role.Tab
                    selected = motion.selected == index
                    if (busy) disabled()
                    onClick {
                        if (!busy) {
                            motion.drag(index.toDouble())
                            motion.release()
                            running = true
                            switch(index == 1)
                        }
                        !busy
                    }
                }.graphicsLayer {
                    frame
                    translationX = motion.bump.x.toFloat() * density
                    translationY = motion.sag.x.toFloat() * .6f * density
                    val amount = motion.icons[index].x.toFloat()
                    alpha = .72f + .28f * amount.coerceIn(0f, 1f)
                    scaleX = 1 + .15f * amount
                    scaleY = scaleX
                }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Symbol(if (index % 2 == 0) Glyph.Wifi else Glyph.Cloud, Modifier.size(21.dp))
                    Text(label, style = Typography.labelMedium, color = Ink, maxLines = 1)
                }
            }
        }
        IconButton(enabled = !busy, onClick = {
            motion.idle = 0.0
            motion.button.v += 24
            running = true
            onUpload()
        }, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 30.dp)
            .size(68.dp).semantics { contentDescription = "上传文件" }.graphicsLayer {
                frame
                translationX = motion.bump.x.toFloat() * .55f * density
                translationY = motion.sag.x.toFloat() * .6f * density
                scaleX = 1 - .1f * motion.button.x.toFloat()
                scaleY = scaleX
            }) {
            Symbol(Glyph.Upload, Modifier.size(27.dp), Color.White)
        }
    }
}

private fun DrawScope.drawFallback(g: TabGeometry) {
    val (x, y, w, h) = g.bar
    drawRoundRect(Color.White.copy(alpha = .9f), Offset(x-w, y-h), Size(2*w, 2*h), CornerRadius(h))
    drawCircle(Ink.copy(alpha = .9f), g.button[2], Offset(g.button[0], g.button[1]))
    val (a, cy, b) = g.ends
    val (r, s) = g.radii
    val path = Path()
    for (i in 0..32) {
        val t = i / 32f
        val radius = r + (s-r) * t*t*(3-2*t)
        path.addOval(Rect(Offset(a + (b-a)*t, cy), radius))
    }
    drawPath(path, Ink.copy(alpha = .1f))
}
