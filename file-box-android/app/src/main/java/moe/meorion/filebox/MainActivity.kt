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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
        setContent {
            FileboxTheme {
                val serverModel = remember { ViewModelProvider(this)[ServerViewModel::class.java] }
                var page by rememberSaveable { mutableStateOf(0) }
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    Row {
                        TextButton(onClick = { page = 0 }) { Text("局域网") }
                        TextButton(onClick = { page = 1 }) { Text("服务端") }
                    }
                    Box(Modifier.weight(1f)) {
                        if (page == 0) FileBoxScreen(repository, hasNetworkPermission()) { permission.launch(localNetworkPermission) }
                        else ServerScreen(serverModel)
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
private fun FileBoxScreen(repository: FileRepository, initialPermission: Boolean, requestPermission: () -> Unit) {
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
        ConfirmDeleteDialog(file.entry.name, "删除本机共享副本，原始文件不受影响。", !busy,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                perform("已删除共享文件") { repository.delete(file) }
            },
        )
    }

    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            Button(enabled = !busy, onClick = { upload.launch(arrayOf("*/*")) }) { Text("上传文件") }
            Text(if (state.running) "已连接 ${state.peers} 台设备 · 文件列表自动同步" else "局域网共享已暂停")
            if (!initialPermission && !state.running) {
                Button(onClick = requestPermission) { Text("允许局域网访问") }
            }
            Text("请让两台手机连接同一 Wi-Fi，并保持此页面打开")
            state.error?.let { Text(it) }
            message?.let { Text(it) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.files.isEmpty()) Text("暂无文件，点击上传后即可共享")
            LazyColumn(Modifier.weight(1f)) {
                items(state.files, key = { it.key }) { file ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f).clickable(enabled = !busy) {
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
                        }.padding(vertical = 12.dp)) {
                            Text(file.entry.name)
                            Text("${android.text.format.Formatter.formatFileSize(context, file.entry.size)} · ${if (file.peer == null) "本机" else "局域网设备"}")
                        }
                        TextButton(enabled = !busy && pendingDownload == null, onClick = {
                            perform {
                                val source = repository.materialize(file)
                                pendingDownload = file to source
                                save.launch(file.entry.name)
                            }
                        }) { Text("下载") }
                        if (file.peer == null) {
                            TextButton(enabled = !busy, onClick = { pendingDelete = file }) { Text("删除") }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
