package moe.meorion.filebox

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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

@Composable
internal fun ServerScreen(model: ServerViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var address by rememberSaveable { mutableStateOf(model.savedUrl) }
    var token by remember { mutableStateOf(model.savedToken) }
    var pendingDelete by remember { mutableStateOf<ServerFile?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(model.savedUrl.isBlank()) }
    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.upload(uri)
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*"), model::save)

    LaunchedEffect(model) {
        if (!state.connected && model.savedUrl.isNotBlank()) model.connect(model.savedUrl, model.savedToken)
    }
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            model.setRealtimeActive(true)
            try { awaitCancellation() } finally { model.setRealtimeActive(false) }
        }
    }

    pendingDelete?.let { file ->
        ConfirmDeleteDialog(file.entry.name, "将从服务端 R2 永久删除，所有在线设备的列表都会更新。", !state.busy,
            onDismiss = { pendingDelete = null },
            onConfirm = { pendingDelete = null; model.delete(file) },
        )
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("服务端文件（R2）")
        if (showSettings || !state.connected) {
            OutlinedTextField(value = address, onValueChange = { address = it }, enabled = !state.busy,
                singleLine = true, label = { Text("服务端地址（HTTP / HTTPS）") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = token, onValueChange = { token = it }, enabled = !state.busy,
                singleLine = true, label = { Text("访问令牌") }, visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth())
            Button(enabled = !state.busy, onClick = { model.connect(address, token) }) { Text("连接并保存") }
        }
        if (state.connected) {
            Text("已连接：${model.savedUrl}")
            Row {
                Button(enabled = !state.busy, onClick = { upload.launch(arrayOf("*/*")) }) { Text("上传文件") }
                TextButton(enabled = !state.busy, onClick = { model.refresh() }) { Text("刷新") }
                TextButton(enabled = !state.busy, onClick = { showSettings = !showSettings }) { Text("连接设置") }
            }
            Text(if (state.realtimeConnected) "实时同步已连接" else "实时连接已断开，正在自动重连")
            Text("单个文件最大 ${state.maxUploadBytes / 1_000_000} MB")
        }
        state.message?.let { Text(it) }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.connected && state.files.isEmpty() && !state.busy) Text("服务端暂无文件")
        LazyColumn(Modifier.weight(1f)) {
            items(state.files, key = { it.entry.id }) { file ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f).clickable(enabled = !state.busy) {
                        model.preview(file) { source ->
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", source, file.entry.name)
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, file.entry.mime)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                clipData = ClipData.newRawUri(file.entry.name, uri)
                            }
                            context.startActivity(Intent.createChooser(intent, "打开服务端文件"))
                        }
                    }.padding(vertical = 12.dp)) {
                        Text(file.entry.name)
                        Text(android.text.format.Formatter.formatFileSize(context, file.entry.size))
                    }
                    TextButton(enabled = !state.busy, onClick = { model.prepareSave(file) { save.launch(it) } }) {
                        Text("下载")
                    }
                    TextButton(enabled = !state.busy, onClick = { pendingDelete = file }) { Text("删除") }
                }
                HorizontalDivider()
            }
        }
    }
}
