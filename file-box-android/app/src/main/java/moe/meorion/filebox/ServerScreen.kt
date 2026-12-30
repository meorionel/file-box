package moe.meorion.filebox

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import java.io.File

@Composable
internal fun ServerScreen(model: ServerViewModel, active: Boolean, actions: FeedActions) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var fileActions by remember { mutableStateOf<ServerFile?>(null) }
    var pendingDelete by remember { mutableStateOf<ServerFile?>(null) }
    var previewFile by remember { mutableStateOf<Pair<ServerFile, File>?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*"), model::save)

    LaunchedEffect(model, active) {
        if (active && !state.connected && !state.busy && model.savedUrl.isNotBlank()) model.connect(model.savedUrl, model.savedToken)
    }
    LaunchedEffect(model, lifecycle, active) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            model.setRealtimeActive(true)
            try { awaitCancellation() } finally { model.setRealtimeActive(false) }
        }
    }
    LaunchedEffect(state.files) {
        if (previewFile?.first?.entry?.id?.let { id -> state.files.none { it.entry.id == id } } == true) previewFile = null
    }
    pendingDelete?.let { file ->
        ConfirmDeleteDialog(file.entry, "远程", "将永久删除远程文件，所有在线设备都会同步此更改。", !state.busy,
            onDismiss = { pendingDelete = null },
            onConfirm = { pendingDelete = null; model.delete(file) })
    }
    fun openFile(file: ServerFile) {
        model.preview(file) { source ->
            if (previewKind(file.entry) == PreviewKind.External) openExternalFile(context, file.entry, source)
            else previewFile = file to source
        }
    }
    fileActions?.let { file ->
        FileActionsSheet(file.entry, "远程", state.busy,
            onDismiss = { fileActions = null }, onOpen = { fileActions = null; openFile(file) },
            onDownload = { fileActions = null; model.prepareSave(file) { save.launch(it) } },
            onDelete = { fileActions = null; pendingDelete = file })
    }
    val status = when {
        !state.connected -> if (state.busy) "正在连接" else "尚未连接"
        state.realtimeConnected -> "实时同步中"
        else -> "实时同步正在重连"
    }
    val times = remember(state.files) { state.files.associate { it.entry.id to serverTimestamp(it.uploadedAt) } }
    val ordered = remember(state.files) { state.files.sortedBy { times[it.entry.id] } }
    Box(Modifier.fillMaxSize()) {
        FileFeed(true, "$status · ${state.files.size} 个文件", state.busy, actions,
            onSend = { text, uris, onSent ->
                if (state.connected) model.sendMessage(text, uris, onSent) else actions.settings()
            }, active = active, notice = state.message?.takeUnless { it == "已连接服务端" },
            onNoticeConsumed = model::clearMessage) {
            if (ordered.isEmpty() && !state.busy) item {
                if (state.connected) EmptyFiles("发送第一个文件或消息", "远程文件会在设备间自动同步。")
                else EmptyFiles("连接远程服务", "打开左上角菜单，在设置中添加服务器。")
            }
            items(ordered.size, key = { ordered[it].entry.id }) { index ->
                val file = ordered[index]
                val own = file.entry.id in state.sentFileIds
                ChatTime(times[file.entry.id] ?: 0, ordered.getOrNull(index - 1)?.let { times[it.entry.id] })
                ChatFile(file.entry, if (own) Build.MODEL else "远程设备", own, state.busy,
                    onActions = { fileActions = file }) { openFile(file) }
            }
        }
        val currentPreview = previewFile
        SideEffect {
            actions.preview = currentPreview?.let { (file, source) -> FeedPreview(file.entry.id, file.entry, source, true) }
            actions.closePreview = { previewFile = null }
            actions.downloadPreview = { previewFile?.first?.let { file -> model.prepareSave(file) { save.launch(it) } } }
            actions.deletePreview = previewFile?.first?.let { file -> { pendingDelete = file } }
        }
    }
}
