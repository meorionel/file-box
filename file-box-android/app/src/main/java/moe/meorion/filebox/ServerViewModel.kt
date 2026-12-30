package moe.meorion.filebox

import android.app.Application
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

internal data class ServerState(
    val connected: Boolean = false,
    val realtimeConnected: Boolean = false,
    val busy: Boolean = false,
    val files: List<ServerFile> = emptyList(),
    val sentFileIds: Set<String> = emptySet(),
    val message: String? = null,
    val maxUploadBytes: Long = 100_000_000,
)

internal class ServerViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("cloud_server", 0)
    val savedUrl: String get() = preferences.getString("url", "").orEmpty()
    val savedToken: String get() = preferences.getString("token", "").orEmpty()
    private val profileStore = ServerProfileStore(preferences)
    private val mutableProfiles = MutableStateFlow(profileStore.load(savedUrl, savedToken))
    val profiles = mutableProfiles.asStateFlow()
    private val mutableSelectedProfile = MutableStateFlow(preferences.getString("selected_profile", null)
        ?: mutableProfiles.value.firstOrNull()?.id)
    val selectedProfileId = mutableSelectedProfile.asStateFlow()

    fun saveProfile(profile: ServerProfile) {
        val debug = getApplication<Application>().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val parsed = ServerEndpoint.parse(profile.url, profile.token, debug)
        val valid = profile.copy(name = profile.name.trim(), url = parsed.url, token = parsed.token)
        require(valid.name.isNotBlank()) { "请输入服务器名称" }
        mutableProfiles.value = if (mutableProfiles.value.any { it.id == valid.id })
            mutableProfiles.value.map { if (it.id == valid.id) valid else it }
        else mutableProfiles.value + valid
        profileStore.save(mutableProfiles.value)
        selectProfile(valid)
    }

    fun selectProfile(profile: ServerProfile) {
        mutableSelectedProfile.value = profile.id
        preferences.edit().putString("selected_profile", profile.id).putString("url", profile.url).putString("token", profile.token).apply()
        connect(profile.url, profile.token)
    }

    fun removeProfile(profile: ServerProfile) {
        mutableProfiles.value = mutableProfiles.value.filterNot { it.id == profile.id }
        profileStore.save(mutableProfiles.value)
        if (mutableSelectedProfile.value == profile.id) {
            stopRealtime()
            client = null
            endpoint = null
            mutableSelectedProfile.value = null
            preferences.edit().remove("url").remove("token").remove("selected_profile").apply()
            mutableState.value = ServerState()
        }
    }

    private var client: ServerClient? = null
    private var endpoint: ServerEndpoint? = null
    private var realtime: ServerRealtime? = null
    private var realtimeActive = false
    private val operations = Mutex()
    private val invalidations = Channel<Unit>(Channel.CONFLATED)
    private val mutableState = MutableStateFlow(ServerState())
    val state = mutableState.asStateFlow()

    fun clearMessage(message: String) {
        if (mutableState.value.message == message) mutableState.value = mutableState.value.copy(message = null)
    }
    private var pendingSave: File? = null

    init {
        viewModelScope.launch {
            for (ignored in invalidations) {
                operations.withLock {
                    val current = client ?: return@withLock
                    try {
                        val catalog = withContext(Dispatchers.IO) { current.list() }
                        mutableState.value = mutableState.value.copy(files = catalog.files, maxUploadBytes = catalog.maxUploadBytes)
                    } catch (e: CancellationException) { throw e
                    } catch (e: Exception) {
                        mutableState.value = mutableState.value.copy(message = "列表同步失败：${e.message}，可手动刷新")
                    }
                }
            }
        }
    }

    private fun operation(action: suspend () -> Unit) {
        viewModelScope.launch {
            operations.withLock {
                mutableState.value = mutableState.value.copy(busy = true, message = null)
                try { action()
                } catch (e: CancellationException) { throw e
                } catch (e: Exception) {
                    mutableState.value = mutableState.value.copy(message = e.message ?: "请求失败，请检查网络和服务端地址")
                } finally { mutableState.value = mutableState.value.copy(busy = false) }
            }
        }
    }

    fun setRealtimeActive(active: Boolean) {
        realtimeActive = active
        if (active) startRealtime() else stopRealtime()
    }

    private fun startRealtime() {
        val current = endpoint ?: return
        if (!realtimeActive || realtime != null) return
        lateinit var connection: ServerRealtime
        connection = ServerRealtime(current,
            connectionChanged = { connected ->
                viewModelScope.launch {
                    if (realtime === connection) mutableState.value = mutableState.value.copy(realtimeConnected = connected)
                }
            },
            invalidate = {
                viewModelScope.launch {
                    if (realtime === connection) invalidations.trySend(Unit)
                }
            },
        )
        realtime = connection
        connection.start()
    }

    private fun stopRealtime() {
        val old = realtime
        realtime = null
        old?.close()
        mutableState.value = mutableState.value.copy(realtimeConnected = false)
    }

    fun connect(url: String, token: String) = operation {
        val debug = getApplication<Application>().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val endpoint = ServerEndpoint.parse(url, token.trim(), debug)
        stopRealtime()
        client = null
        this.endpoint = null
        mutableState.value = ServerState(busy = true)
        val nextClient = ServerClient(endpoint)
        val catalog = withContext(Dispatchers.IO) { nextClient.list() }
        stopRealtime()
        client = nextClient
        this.endpoint = endpoint
        preferences.edit().putString("url", endpoint.url).putString("token", endpoint.token).apply()
        mutableState.value = ServerState(connected = true, busy = true, files = catalog.files,
            sentFileIds = preferences.getStringSet("sent:${endpoint.url}", emptySet()).orEmpty().toSet(),
            message = "已连接服务端", maxUploadBytes = catalog.maxUploadBytes)
        startRealtime()
    }

    fun refresh() = operation {
        val catalog = withContext(Dispatchers.IO) { requireNotNull(client).list() }
        mutableState.value = mutableState.value.copy(files = catalog.files, maxUploadBytes = catalog.maxUploadBytes)
    }

    fun sendMessage(content: String, uris: List<Uri>, onSent: (Boolean, Uri?) -> Unit) = operation {
        if (content.isNotBlank()) {
            withTextUpload(getApplication(), "未命名.txt", content) { uploadFile(it) }
            onSent(true, null)
        }
        uris.forEach { uploadFile(it); onSent(false, it) }
    }

    fun upload(uri: Uri) = operation { uploadFile(uri) }

    fun uploadText(name: String, content: String) = operation {
        withTextUpload(getApplication(), name, content) { uploadFile(it) }
    }

    private suspend fun uploadFile(uri: Uri) {
        val currentClient = requireNotNull(client) { "请先连接服务端" }
        val limit = mutableState.value.maxUploadBytes
        val uploaded = withContext(Dispatchers.IO) {
            val context = getApplication<Application>()
            var name = "文件"
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0) ?: name
            }
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val staging = File.createTempFile("server-upload-", ".part", context.cacheDir)
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    staging.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= limit) { "文件大小不能超过 ${limit / 1_000_000} MB" }
                            output.write(buffer, 0, count)
                        }
                    }
                } ?: error("无法读取所选文件")
                currentClient.upload(staging, name, mime, limit)
            } finally { staging.delete() }
        }
        mutableState.value = mutableState.value.copy(message = "已发送到远程",
            sentFileIds = mutableState.value.sentFileIds + uploaded.entry.id,
            files = listOf(uploaded) + mutableState.value.files.filterNot { it.entry.id == uploaded.entry.id })
        endpoint?.let { preferences.edit().putStringSet("sent:${it.url}", mutableState.value.sentFileIds).apply() }
        // Retain upload success if a subsequent list request fails.
        try {
            val catalog = withContext(Dispatchers.IO) { currentClient.list() }
            mutableState.value = mutableState.value.copy(files = catalog.files)
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) {
            mutableState.value = mutableState.value.copy(message = "已发送，目录刷新失败，请稍后刷新")
        }
    }

    fun delete(file: ServerFile) = operation {
        val current = requireNotNull(client) { "请先连接服务端" }
        withContext(Dispatchers.IO) { current.delete(file) }
        mutableState.value = mutableState.value.copy(
            files = mutableState.value.files.filterNot { it.entry.id == file.entry.id },
            message = "已从服务端删除",
        )
    }

    private suspend fun download(file: ServerFile): File = withContext(Dispatchers.IO) {
        val folder = File(getApplication<Application>().cacheDir, "previews").apply { mkdirs() }
        val temporary = File.createTempFile("server-", ".download", folder)
        try { requireNotNull(client).download(file, temporary); temporary
        } catch (e: Exception) { temporary.delete(); throw e }
    }

    fun preview(file: ServerFile, open: (File) -> Unit) = operation {
        val source = download(file)
        try { open(source)
        } catch (e: Exception) { source.delete(); throw e }
    }

    fun prepareSave(file: ServerFile, choose: (String) -> Unit) = operation {
        check(pendingSave == null) { "请先完成当前保存操作" }
        pendingSave = download(file)
        try { choose(file.entry.name)
        } catch (e: Exception) { pendingSave?.delete(); pendingSave = null; throw e }
    }

    fun save(uri: Uri?) {
        val source = pendingSave ?: return
        pendingSave = null
        if (uri == null) { source.delete(); return }
        operation {
            try {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    try {
                        resolver.openOutputStream(uri, "w")?.use { output ->
                            source.inputStream().use { it.copyTo(output) }
                        } ?: error("无法写入所选位置")
                    } catch (e: Exception) {
                        runCatching { android.provider.DocumentsContract.deleteDocument(resolver, uri) }
                        throw e
                    }
                }
                mutableState.value = mutableState.value.copy(message = "文件已保存")
            } finally { source.delete() }
        }
    }

    override fun onCleared() { stopRealtime(); invalidations.close(); pendingSave?.delete() }
}
