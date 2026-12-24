package moe.meorion.filebox

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServerScreen(model: ServerViewModel, active: Boolean, actions: FeedActions) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var address by rememberSaveable { mutableStateOf(model.savedUrl) }
    var token by remember { mutableStateOf(model.savedToken) }
    var pendingDelete by remember { mutableStateOf<ServerFile?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.upload(uri)
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*"), model::save)

    LaunchedEffect(model, active) {
        if (!active) return@LaunchedEffect
        if (!state.connected && model.savedUrl.isNotBlank()) model.connect(model.savedUrl, model.savedToken)
    }
    LaunchedEffect(model, lifecycle, active) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            model.setRealtimeActive(true)
            try { awaitCancellation() } finally { model.setRealtimeActive(false) }
        }
    }

    pendingDelete?.let { file ->
        ConfirmDeleteDialog(file.entry, "远程", "将永久删除远程文件，所有在线设备都会同步此更改。", !state.busy,
            onDismiss = { pendingDelete = null },
            onConfirm = { pendingDelete = null; model.delete(file) },
        )
    }

    val status = when {
        !state.connected -> if (state.busy) "正在连接" else "尚未连接"
        state.realtimeConnected -> "实时同步中"
        else -> "实时同步正在重连"
    }
    FileFeed(true, "$status · ${state.files.size} 个文件", state.busy, actions,
        onUpload = { if (state.connected) upload.launch(arrayOf("*/*")) else showSettings = true },
        onUploadText = { name, content -> if (state.connected) model.uploadText(name, content) else showSettings = true },
        onSettings = { showSettings = true }) {
        state.message?.takeUnless { it == "已连接服务端" }?.let { item { Caption(it) } }
        if (state.files.isEmpty() && !state.busy) {
            item {
                if (state.connected) EmptyFiles("暂无远程文件", "轻点右下角的箭头上传文件。")
                else EmptyFiles("连接远程服务", "轻点右上角的设置，填写服务端地址和访问令牌。")
            }
        }
        items(state.files, key = { it.entry.id }) { file ->
            FileCard(file.entry, "远程", state.busy,
                preview = {
                    model.preview(file) { source ->
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", source, file.entry.name)
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, file.entry.mime)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            clipData = ClipData.newRawUri(file.entry.name, uri)
                        }
                        context.startActivity(Intent.createChooser(intent, "打开服务端文件"))
                    }
                },
                delete = { pendingDelete = file },
                download = { model.prepareSave(file) { save.launch(it) } },
            )
        }
    }

    if (showSettings) {
        ModalBottomSheet(onDismissRequest = { showSettings = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                .padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("连接设置", style = MaterialTheme.typography.titleLarge)
                if (state.connected) {
                    Caption("已连接 ${model.savedUrl} · 单个文件最大 ${state.maxUploadBytes / 1_000_000} MB")
                    TextButton(enabled = !state.busy, onClick = { model.refresh(); showSettings = false }) {
                        Text("刷新文件列表")
                    }
                }
                OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
                    singleLine = true, label = { Text("服务端地址（HTTP / HTTPS）") }, shape = RoundedCornerShape(16.dp))
                OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), enabled = !state.busy,
                    singleLine = true, label = { Text("访问令牌") }, shape = RoundedCornerShape(16.dp),
                    visualTransformation = PasswordVisualTransformation())
                Button(enabled = !state.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                    onClick = { model.connect(address, token); showSettings = false }) { Text("连接并保存") }
            }
        }
    }
}
