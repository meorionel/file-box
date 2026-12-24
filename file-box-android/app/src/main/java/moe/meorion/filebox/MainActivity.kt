package moe.meorion.filebox

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModelProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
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
                FilePager { page, active, actions ->
                    if (page == 1) ServerScreen(serverModel, active, actions)
                    else FileBoxScreen(repository, hasNetworkPermission(), actions) {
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
private fun FileBoxScreen(repository: FileRepository, initialPermission: Boolean, actions: FeedActions, requestPermission: () -> Unit) {
    val state by repository.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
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

    val upload = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform("已上传并共享") { repository.upload(uri) }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val selected = pendingDownload
        pendingDownload = null
        if (uri == null && selected?.first?.peer != null) selected.second.delete()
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
            } finally { if (selected.first.peer != null) source.delete() }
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

    val status = if (state.running) "当前局域网 ${state.peers + 1} 台设备" else "局域网共享已暂停"
    FileFeed(false, "$status · ${state.files.size} 个文件", busy, actions,
        onUpload = { upload.launch(arrayOf("*/*")) },
        onUploadText = { name, content ->
            perform("已上传并共享") { withTextUpload(context, name, content) { repository.upload(it) } }
        }) {
        if (!initialPermission && !state.running) {
            item { Button(onClick = requestPermission) { Text("允许局域网访问") } }
        }
        state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
        message?.let { item { Caption(it) } }
        if (state.files.isEmpty()) {
            item { EmptyFiles("暂无共享文件", "连接同一 Wi-Fi，轻点右下角的箭头上传文件。共享时请保持应用打开。") }
        }
        items(state.files, key = { it.key }) { file ->
            FileCard(file.entry, if (file.peer == null) Build.MODEL else "局域网设备", busy,
                preview = {
                    perform {
                        val source = repository.materialize(file)
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", source, file.entry.name)
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, file.entry.mime)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            clipData = android.content.ClipData.newRawUri(file.entry.name, uri)
                        }
                        try { context.startActivity(Intent.createChooser(intent, "打开文件"))
                        } catch (_: ActivityNotFoundException) { error("没有可以打开此文件的应用，请先下载") }
                    }
                },
                delete = if (file.peer == null) ({ pendingDelete = file }) else null,
                download = if (pendingDownload != null) null else ({
                    perform {
                        val source = repository.materialize(file)
                        pendingDownload = file to source
                        save.launch(file.entry.name)
                    }
                }),
            )
        }
    }
}
