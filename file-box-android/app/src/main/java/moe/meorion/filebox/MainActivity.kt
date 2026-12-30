package moe.meorion.filebox

import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModelProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.meorion.filebox.ui.theme.FileboxTheme
import java.io.File

class FileBoxApplication : Application() {
    internal val repository by lazy { FileRepository(this) }
}

class MainActivity : ComponentActivity() {
    private val repository get() = (application as FileBoxApplication).repository
    private val localNetworkPermission = "android.permission.ACCESS_LOCAL_NETWORK"
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) repository.start()
    }

    private fun hasNetworkPermission() = Build.VERSION.SDK_INT < 37 ||
        checkSelfPermission(localNetworkPermission) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = androidx.activity.SystemBarStyle.light(0, 0),
            navigationBarStyle = androidx.activity.SystemBarStyle.light(0, 0))
        setContent {
            FileboxTheme {
                val serverModel = remember { ViewModelProvider(this)[ServerViewModel::class.java] }
                val profiles by serverModel.profiles.collectAsStateWithLifecycle()
                val selectedProfileId by serverModel.selectedProfileId.collectAsStateWithLifecycle()
                FilePager(servers = profiles, selectedServerId = selectedProfileId, onSelectServer = serverModel::selectProfile, settingsContent = { back -> WorkspaceSettings(serverModel, back) }) { page, active, actions ->
                    if (page == 1) ServerScreen(serverModel, active, actions)
                    else FileBoxScreen(repository, hasNetworkPermission(), active, actions) {
                        permission.launch(localNetworkPermission)
                    }
                }
            }
        }
        if (savedInstanceState == null && !hasNetworkPermission()) permission.launch(localNetworkPermission)
    }

    override fun onStart() {
        super.onStart()
        if (hasNetworkPermission()) repository.start()
    }

    override fun onStop() {
        repository.stop()
        super.onStop()
    }
}

@Composable
private fun FileBoxScreen(repository: FileRepository, initialPermission: Boolean, active: Boolean, actions: FeedActions, requestPermission: () -> Unit) {
    val state by repository.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var previewFile by remember { mutableStateOf<Pair<SharedFile, File>?>(null) }
    var fileActions by remember { mutableStateOf<SharedFile?>(null) }
    var pendingDelete by remember { mutableStateOf<SharedFile?>(null) }
    var pendingDownload by remember { mutableStateOf<Pair<SharedFile, File>?>(null) }

    fun perform(success: String? = null, action: suspend () -> Unit) {
        scope.launch {
            busy = true
            message = null
            try {
                action()
                message = success
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { message = e.message ?: "操作失败"
            } finally { busy = false }
        }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val selected = pendingDownload
        pendingDownload = null
        if (uri != null && selected != null) perform("已下载到所选位置") {
            val source = selected.second
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "w")?.use { output ->
                        source.inputStream().use { it.copyTo(output) }
                    } ?: error("无法写入所选位置")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.IO) { runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri) } }
                throw e
            }
        }
    }

    pendingDelete?.let { file ->
        ConfirmDeleteDialog(file.entry, Build.MODEL, "删除本机共享副本，原始文件不受影响。", !busy,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                perform("已删除共享文件") { repository.delete(file) }
            },
        )
    }

    fun openFile(file: SharedFile) {
        perform {
            val source = repository.materialize(file)
            if (previewKind(file.entry) == PreviewKind.External) openExternalFile(context, file.entry, source)
            else previewFile = file to source
        }
    }
    fun downloadFile(file: SharedFile) {
        if (pendingDownload == null) perform {
            pendingDownload = file to repository.materialize(file)
            save.launch(file.entry.name)
        }
    }
    fileActions?.let { file ->
        FileActionsSheet(file.entry, file.sourceLabel(), busy,
            onDismiss = { fileActions = null }, onOpen = { fileActions = null; openFile(file) },
            onDownload = { fileActions = null; downloadFile(file) },
            onDelete = if (file.peer == null) ({ fileActions = null; pendingDelete = file }) else null)
    }

    val ordered = remember(state.files) { state.files.sortedBy { it.sentAt } }
    LaunchedEffect(state.files) {
        previewFile?.first?.let { selected ->
            if (state.files.none { it.key == selected.key && it.entry == selected.entry }) previewFile = null
        }
    }
    val status = if (state.running) "${state.peers + 1} 台设备 ${state.files.size} 个文件" else "局域网共享已暂停"
    Box(Modifier.fillMaxSize()) {
        FileFeed(false, status, busy, actions, onSend = { text, uris, onSent ->
            perform("已发送并共享") {
                if (text.isNotBlank()) {
                    withTextUpload(context, "未命名.txt", text) { repository.upload(it) }
                    onSent(true, null)
                }
                uris.forEach { repository.upload(it); onSent(false, it) }
            }
        }, active = active, notice = message, error = state.error,
            onNoticeConsumed = { if (message == it) message = null }, onErrorConsumed = repository::clearError) {
            if (!initialPermission && !state.running) item { OutlinedButton(onClick = requestPermission) { Text("允许局域网访问") } }
            if (ordered.isEmpty()) item { EmptyFiles("发送第一个文件或消息", "连接同一 Wi-Fi，即可在设备间分享。共享时请保持应用打开。") }
            items(ordered.size, key = { ordered[it].key }) { index ->
                val file = ordered[index]
                ChatTime(file.sentAt, ordered.getOrNull(index - 1)?.sentAt)
                ChatFile(file.entry, file.sourceLabel(), file.peer == null, busy,
                    onActions = { fileActions = file }) { openFile(file) }
            }
        }
        val currentPreview = previewFile
        SideEffect {
            actions.preview = currentPreview?.let { (file, source) -> FeedPreview(file.key, file.entry, source, false) }
            actions.closePreview = { previewFile = null }
            actions.downloadPreview = { previewFile?.first?.let(::downloadFile) }
            actions.deletePreview = previewFile?.first?.takeIf { it.peer == null }?.let { file -> { pendingDelete = file } }
        }
    }
}

private fun SharedFile.sourceLabel(): String {
    if (peer == null) return Build.MODEL
    val label = deviceLabel(peerName ?: peer)
    return if (online) label else "$label · 离线 · ${if (cached) "已缓存" else "未缓存"}"
}
