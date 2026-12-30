package moe.meorion.filebox

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import android.os.Build
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import moe.meorion.filebox.ui.theme.*
import java.text.DateFormat
import java.util.Date
import java.io.File
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged

internal typealias SendMessage = (String, List<Uri>, (Boolean, Uri?) -> Unit) -> Unit

internal data class FeedPreview(val key: String, val entry: FileEntry, val source: File, val temporary: Boolean)

internal class FeedActions {
    val busy: Boolean get() = sendingBusy || preview != null
    var sendingBusy by mutableStateOf(false)
    var caption by mutableStateOf("")
    val snackbar = SnackbarHostState()
    var showSettings by mutableStateOf(false)
    var preview by mutableStateOf<FeedPreview?>(null)
    var previewUsesDarkBackground by mutableStateOf(false)
    var switchPage: () -> Unit = {}
    var settings: () -> Unit = {}
    var menu: () -> Unit = {}
    var send: SendMessage = { _, _, _ -> }
    var openSettings: (() -> Unit)? = null
    var closePreview: () -> Unit = {}
    var downloadPreview: () -> Unit = {}
    var deletePreview: (() -> Unit)? = null
    var title by mutableStateOf<String?>(null)
}

private val LocalSharedFeed = staticCompositionLocalOf { false }

@Composable
internal fun FilePager(initialPage: Int = 0,
    settingsContent: (@Composable (() -> Unit) -> Unit)? = null,
    servers: List<ServerProfile> = emptyList(), selectedServerId: String? = null,
    onSelectServer: (ServerProfile) -> Unit = {},
    pageContent: @Composable (Int, Boolean, FeedActions) -> Unit) {
    val pager = rememberPagerState(initialPage) { 2 }
    val actions = remember { List(2) { FeedActions() } }
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(false) }
    val sidebar = remember(scope) { SidebarState(scope) }
    val menu = sidebar.isVisible
    val reveal = sidebar.fraction
    var composerBounds by remember { mutableStateOf(Rect.Zero) }
    BackHandler(menu && !settings) { sidebar.settle(false) }
    SideEffect {
        actions.forEach { action ->
            action.settings = { sidebar.settle(false); settings = true }
            action.menu = { sidebar.settle(true) }
            action.title = if (action === actions[1]) servers.find { it.id == selectedServerId }?.name else null
            action.switchPage = { scope.launch { pager.animateScrollToPage(1 - pager.settledPage, animationSpec = tween(300, easing = FastOutSlowInEasing)) } }
        }
    }
    SystemBarAppearance(darkBackground = !settings && !menu && actions[pager.settledPage].previewUsesDarkBackground)
    Box(Modifier.fillMaxSize().background(Air).testTag("file-pager")
        .sidebarGestures(sidebar, enabled = !settings && !actions[pager.settledPage].busy,
            openFromContent = pager.settledPage == 0, excludedBounds = composerBounds)) {
        if (reveal > 0f) Column(Modifier.fillMaxHeight().fillMaxWidth(.83f).background(Air).testTag("sidebar").safeDrawingPadding().padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(32.dp))
            fun navigate(page: Int) { sidebar.settle(false); scope.launch { pager.animateScrollToPage(page) } }
            SidebarItem("局域网", pager.settledPage == 0, !actions[pager.settledPage].busy) { navigate(0) }
            Text("远程", Modifier.padding(start = 17.dp, top = 18.dp, bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = Titanium)
            if (servers.isEmpty()) SidebarItem("添加服务器", false, !actions[pager.settledPage].busy) { actions[0].settings() }
            servers.forEach { server ->
                SidebarItem(server.name, pager.settledPage == 1 && server.id == selectedServerId, !actions[pager.settledPage].busy) {
                    onSelectServer(server); navigate(1)
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(bottom = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp), Alignment.Center) {
                    DesignSymbol(DesignIcon.Avatar, Modifier.requiredSize(64.dp))
                    DesignSymbol(DesignIcon.Device, Modifier.size(24.dp))
                }
                Text(Build.MODEL, Modifier.weight(1f).padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                DesignAction(DesignIcon.Settings, "设置", size = 24.dp) { actions[0].settings() }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val offset = maxWidth * .83f * reveal
            val current = actions[pager.settledPage]
            Box(Modifier.fillMaxSize().testTag("workspace-pages").offset(x = offset).graphicsLayer {
                scaleX = 1f - .05f * reveal; scaleY = 1f - .05f * reveal
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, .5f)
                shape = RoundedCornerShape((24f * reveal).dp); clip = reveal > 0f
            }.then(if (settings || menu) Modifier.clearAndSetSemantics {} else Modifier)) {
                Column(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding().imePadding()) {
                    FeedHeader(pager.settledPage == 1, current.caption, current.busy, current,
                        if (current.showSettings) current.openSettings else null)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        HorizontalPager(state = pager, beyondViewportPageCount = 1,
                            userScrollEnabled = !settings && !menu && !current.busy,
                            modifier = Modifier.fillMaxSize().testTag("feed-pages")) { index ->
                            CompositionLocalProvider(LocalSharedFeed provides true) {
                                pageContent(index, !settings && !menu && index == pager.settledPage, actions[index])
                            }
                        }
                        if (current.sendingBusy) LinearProgressIndicator(Modifier.fillMaxWidth()
                            .align(Alignment.TopCenter).testTag("feed-progress"))
                    }
                    Box(Modifier.onGloballyPositioned { composerBounds = it.boundsInRoot() }) {
                        ChatComposer(current.sendingBusy, !settings && !menu && current.preview == null,
                            onSend = { text, uris, sent ->
                                if (!pager.isScrollInProgress) current.send(text, uris, sent)
                            })
                    }
                }
                val previewBackground = remember(current) { { dark: Boolean -> current.previewUsesDarkBackground = dark } }
                CompositionLocalProvider(LocalPreviewBackground provides previewBackground) {
                    PageOverlay(current.preview, key = { it.key }) { preview ->
                        FilePreviewScreen(preview.entry, preview.source, preview.temporary, current.sendingBusy,
                            onBack = { current.closePreview() }, onDownload = { current.downloadPreview() },
                            onDelete = current.deletePreview)
                    }
                }
            }
            if (menu) Box(Modifier.fillMaxSize().offset(x = offset).graphicsLayer {
                scaleX = 1f - .05f * reveal; scaleY = 1f - .05f * reveal
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, .5f)
                shape = RoundedCornerShape((24f * reveal).dp); clip = true
            }.background(Color.White.copy(alpha = .5f * reveal))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { sidebar.settle(false) }
                .semantics { contentDescription = "关闭侧边栏" })
        }
        PageOverlay(if (settings) "settings" else null, key = { it }) {
            BackHandler(enabled = settings) { settings = false }
            settingsContent?.invoke { settings = false }
        }
        if (!settings && !menu) {
            val current = actions[pager.settledPage]
            val bottom = if (current.preview == null) with(LocalDensity.current) { composerBounds.height.toDp() } else 0.dp
            FeedSnackbarHost(current.snackbar, Modifier.align(Alignment.BottomCenter)
                .safeDrawingPadding().imePadding().padding(bottom = bottom))
        }
    }
}

@Composable
internal fun FileFeed(remote: Boolean, caption: String, busy: Boolean, actions: FeedActions,
    onSend: SendMessage,
    onSettings: (() -> Unit)? = null, active: Boolean = true, notice: String? = null, error: String? = null,
    onNoticeConsumed: (String) -> Unit = {}, onErrorConsumed: (String) -> Unit = {},
    content: LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    val shared = LocalSharedFeed.current
    SideEffect {
        actions.sendingBusy = busy
        actions.caption = caption
        actions.showSettings = onSettings != null
        actions.openSettings = onSettings
        actions.send = onSend
    }
    val consumeNotice by rememberUpdatedState(onNoticeConsumed)
    val consumeError by rememberUpdatedState(onErrorConsumed)
    val isActive by rememberUpdatedState(active)
    LaunchedEffect(error) {
        if (error != null && isActive) {
            actions.snackbar.currentSnackbarData?.dismiss()
            actions.snackbar.showSnackbar(error, withDismissAction = true, duration = SnackbarDuration.Long)
            consumeError(error)
        }
    }
    LaunchedEffect(notice) {
        if (notice != null && isActive) {
            actions.snackbar.currentSnackbarData?.dismiss()
            actions.snackbar.showSnackbar(notice, withDismissAction = true, duration = SnackbarDuration.Short)
            consumeNotice(notice)
        }
    }
    LaunchedEffect(active) { if (!active) actions.snackbar.currentSnackbarData?.dismiss() }
    LaunchedEffect(list) {
        var previousCount = -1
        var previousViewport = -1
        var wasAtBottom = true
        snapshotFlow { Triple(list.layoutInfo.totalItemsCount, list.layoutInfo.viewportEndOffset, !list.canScrollForward) }
            .distinctUntilChanged().collect { (count, viewport, atBottom) ->
                val itemsChanged = count != previousCount
                val followResize = viewport != previousViewport && wasAtBottom
                previousCount = count
                previousViewport = viewport
                wasAtBottom = atBottom
                // Loading indicators and the keyboard resize the viewport. Follow those changes
                // only when the reader was already at the bottom, preserving older file positions.
                if (count > 0 && (itemsChanged || followResize)) list.scrollToItem(count - 1)
            }
    }
    @Composable fun History(modifier: Modifier) {
        LazyColumn(modifier.fillMaxWidth().testTag("chat-history").background(Color.White), state = list,
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp), content = content)
    }
    if (shared) {
        History(Modifier.fillMaxSize())
    } else {
        var composerHeight by remember { mutableIntStateOf(0) }
        Box(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding().imePadding()) {
            Column(Modifier.fillMaxSize()) {
                FeedHeader(remote, caption, busy, actions, onSettings)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    History(Modifier.fillMaxSize())
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()
                        .align(Alignment.TopCenter).testTag("feed-progress"))
                }
                Box(Modifier.onSizeChanged { composerHeight = it.height }) { ChatComposer(busy, active, onSend) }
            }
            FeedSnackbarHost(actions.snackbar, Modifier.align(Alignment.BottomCenter)
                .padding(bottom = with(LocalDensity.current) { composerHeight.toDp() }))
        }
    }
}

@Composable
private fun FeedHeader(remote: Boolean, caption: String, busy: Boolean, actions: FeedActions, onSettings: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().testTag("feed-header")
        .padding(start = 10.dp, end = 20.dp, top = 22.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        DesignAction(DesignIcon.Menu, "打开侧边栏", !busy, size = 24.dp, onClick = actions.menu)
        Column(Modifier.weight(1f)) {
            Text(if (remote) actions.title ?: "远程" else "局域网", style = MaterialTheme.typography.titleLarge)
            Text(caption, style = MaterialTheme.typography.bodySmall, color = Color(0xFF6B6B6B),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onSettings != null) DesignAction(DesignIcon.Settings, "设置", !busy, onClick = onSettings)
    }
}

@Composable
private fun FeedSnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp).testTag("feed-snackbar")) {
        Snackbar(it, shape = RoundedCornerShape(16.dp))
    }
}

@Composable
internal fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = Titanium,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun ChatTime(time: Long, previous: Long?) {
    if (showChatTime(time, previous)) Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time)),
        Modifier.fillMaxWidth().padding(vertical = 6.dp), color = Titanium,
        style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
}

@Composable
internal fun FileTile(entry: FileEntry, large: Boolean = false) {
    val extension = entry.name.substringAfterLast('.').lowercase()
    val (icon, background) = when {
        entry.mime.startsWith("image/") -> DesignIcon.Jpg to Color(0xFFE6F4EE)
        extension in listOf("zip", "rar", "7z", "gz", "tar") -> DesignIcon.Zip to Color(0xFFFFF1DA)
        else -> DesignIcon.Pdf to Color(0xFFFCECEF)
    }
    Box(Modifier.size(if (large) 80.dp else 40.dp).background(background, RoundedCornerShape(11.dp)), Alignment.Center) {
        DesignSymbol(icon, Modifier.size(if (large) 44.dp else 22.dp))
    }
}

@Composable
internal fun FileEntry.metadata(source: String) = "${Formatter.formatFileSize(LocalContext.current, size)} · $source"

@Composable
internal fun ChatFile(entry: FileEntry, source: String, own: Boolean, busy: Boolean, onActions: (() -> Unit)? = null, preview: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (own) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(source, style = MaterialTheme.typography.bodySmall, color = Color(0xFF525B68),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Surface(shape = RoundedCornerShape(topStart = if (own) 16.dp else 5.dp, topEnd = if (own) 5.dp else 16.dp, bottomStart = 16.dp, bottomEnd = 16.dp),
            border = BorderStroke(1.dp, if (own) Color(0xFFDFE8FA) else Color(0xFFE8EBEF)),
            color = if (own) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.width(246.dp).heightIn(min = 64.dp)
                .combinedClickable(enabled = !busy, role = Role.Button, onLongClickLabel = "文件操作", onLongClick = onActions, onClick = preview)
                .semantics { contentDescription = "预览 ${entry.name}" }) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FileTile(entry)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(entry.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Caption(Formatter.formatFileSize(LocalContext.current, entry.size))
                }
            }
        }
    }
}

@Composable
internal fun EmptyFiles(title: String, hint: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Symbol(Glyph.Attach, Modifier.size(32.dp), Titanium)
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(hint, style = MaterialTheme.typography.bodyMedium, color = Titanium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SidebarItem(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(label, Modifier.fillMaxWidth().background(if (selected) Color(0x26EBBCBA) else Color.Transparent, RoundedCornerShape(14.dp))
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 17.dp, vertical = 9.dp),
        color = if (selected) Ember else Ink, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp))
}
