package moe.meorion.filebox

import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.meorion.filebox.ui.theme.*
import moe.meorion.filebox.ui.theme.Typography

private fun Modifier.air() = drawBehind {
    drawRect(Air)
    fun glow(x: Float, y: Float, color: Color) {
        drawRect(Brush.radialGradient(listOf(color, color.copy(alpha = 0f)),
            Offset(size.width * x, size.height * y), size.maxDimension * .66f))
    }
    glow(.12f, .04f, Color(0xFFE4ECF4))
    glow(1f, .6f, Color(0xFFF1EEEA))
    glow(0f, 1f, Color(0xFFE3F0EA))
}

private fun Modifier.glass() = shadow(10.dp, CircleShape, spotColor = Ink.copy(alpha = .28f),
    ambientColor = Ink.copy(alpha = .16f)).background(Color.White.copy(alpha = .76f))
    .border(1.dp, Color.White.copy(alpha = .84f), CircleShape)

internal class FeedActions {
    var busy by mutableStateOf(false)
    var upload: () -> Unit = {}
    var uploadText: (String, String) -> Unit = { _, _ -> }
}

private val labels = listOf("局域网", "远程")

@Composable
internal fun FilePager(initialPage: Int = 0, pageContent: @Composable (Int, Boolean, FeedActions) -> Unit) {
    val pager = rememberPagerState(initialPage) { labels.size }
    val actions = remember { List(labels.size) { FeedActions() } }
    val current = actions[pager.settledPage]
    val motion = remember { TabMotion(pager.currentPage) }
    val backdrop = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    var tabNavigation by remember { mutableStateOf(false) }
    var showUpload by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().air().safeDrawingPadding()) {
        HorizontalPager(
            state = pager,
            beyondViewportPageCount = 1,
            userScrollEnabled = !current.busy,
            modifier = Modifier.fillMaxSize().drawWithContent {
                backdrop.record { this@drawWithContent.drawContent() }
                drawLayer(backdrop)
            },
        ) { index ->
            pageContent(index, index == pager.settledPage, actions[index])
        }

        FloatingTabBar(motion, labels, current.busy || pager.isScrollInProgress, backdrop,
            onSwitch = { remote ->
                scope.launch {
                    tabNavigation = true
                    try { pager.animateScrollToPage(if (remote) 1 else 0) }
                    finally { tabNavigation = false }
                }
            },
            onUpload = { showUpload = true },
            modifier = Modifier.align(Alignment.BottomCenter),
            pager = pager,
            tabNavigation = { tabNavigation },
        )
    }
    if (showUpload) {
        UploadSheet(onDismiss = { showUpload = false },
            onFile = { showUpload = false; current.upload() },
            onText = { name, content -> showUpload = false; current.uploadText(name, content) })
    }
}

@Composable
internal fun FileFeed(
    remote: Boolean, caption: String, busy: Boolean, actions: FeedActions,
    onUpload: () -> Unit, onSettings: (() -> Unit)? = null,
    onUploadText: (String, String) -> Unit = { _, _ -> },
    content: LazyListScope.() -> Unit,
) {
    SideEffect {
        actions.busy = busy
        actions.upload = onUpload
        actions.uploadText = onUploadText
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp, 24.dp, 16.dp, 112.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Caption(caption)
                    Text(labels[if (remote) 1 else 0], style = Typography.headlineLarge)
                }
                if (onSettings != null) {
                    Action(Glyph.Settings, "连接设置", true, Modifier.glass(), onSettings)
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 8.dp))
        }
        content()
    }
}

@Composable
internal fun Caption(text: String) {
    Text(text, style = Typography.bodySmall, color = Titanium, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Action(icon: Glyph, label: String, enabled: Boolean, modifier: Modifier = Modifier, click: () -> Unit) {
    IconButton(onClick = click, enabled = enabled, modifier = modifier.size(44.dp)
        .semantics { contentDescription = label }) {
        Symbol(icon, Modifier.size(21.dp), if (enabled) Ink else Titanium.copy(alpha = .45f))
    }
}

@Composable
internal fun FileTile(entry: FileEntry, large: Boolean = false) {
    val icon = when {
        entry.mime.startsWith("image/") -> Glyph.Image
        entry.mime.startsWith("video/") -> Glyph.Video
        entry.mime.startsWith("audio/") -> Glyph.Audio
        entry.name.substringAfterLast('.').lowercase() in listOf("zip","rar","7z","gz","tar") -> Glyph.Box
        else -> Glyph.File
    }
    Box(Modifier.size(if (large) 88.dp else 48.dp)
        .background(Tile, RoundedCornerShape(if (large) 22.dp else 12.dp)), Alignment.Center) {
        Symbol(icon, Modifier.size(if (large) 42.dp else 25.dp), stroke = 1.5f)
    }
}

@Composable
internal fun FileEntry.metadata(source: String) =
    "${Formatter.formatFileSize(LocalContext.current, size)} · $source"

@Composable
internal fun FileCard(entry: FileEntry, source: String, busy: Boolean,
    preview: () -> Unit, delete: (() -> Unit)?, download: (() -> Unit)?) {
    val shape = RoundedCornerShape(26.dp)
    Row(Modifier.fillMaxWidth().shadow(8.dp, shape, spotColor = Ink.copy(alpha = .15f),
        ambientColor = Ink.copy(alpha = .09f)).background(Color.White.copy(alpha = .93f))
        .padding(start = 14.dp, end = 6.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(enabled = !busy, onClick = preview),
            verticalAlignment = Alignment.CenterVertically) {
            FileTile(entry)
            Column(Modifier.padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(entry.name, style = Typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Caption(entry.metadata(source))
            }
        }
        Action(Glyph.Preview, "预览", !busy, click = preview)
        if (delete != null) Action(Glyph.Trash, "删除", !busy, click = delete)
        Action(Glyph.Download, "下载", !busy && download != null) { download?.invoke() }
    }
}

@Composable
internal fun EmptyFiles(title: String, hint: String) {
    Column(Modifier.fillMaxWidth().padding(top = 100.dp).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(76.dp).background(Color.White.copy(alpha = .82f), RoundedCornerShape(24.dp)),
            Alignment.Center) { Symbol(Glyph.Box, Modifier.size(36.dp), stroke = 1.45f) }
        Spacer(Modifier.height(18.dp))
        Text(title, style = Typography.titleLarge)
        Text(hint, Modifier.padding(top = 7.dp).widthIn(max = 260.dp), style = Typography.bodyMedium,
            color = Titanium, textAlign = TextAlign.Center)
    }
}
