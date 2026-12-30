package moe.meorion.filebox

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.provider.OpenableColumns
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore

internal data class SharedFile(val entry: FileEntry, val peer: String? = null, val sentAt: Long = 0,
    val peerName: String? = null, val online: Boolean = true, val cached: Boolean = peer == null) {
    val key get() = "${peer ?: "local"}/${entry.id}"
}
internal data class FileBoxState(
    val files: List<SharedFile> = emptyList(),
    val peers: Int = 0,
    val devices: List<String> = emptyList(),
    val running: Boolean = false,
    val error: String? = null,
)

/** Each phone advertises its own server and subscribes directly to every discovered peer. */
@Suppress("DEPRECATION")
internal class FileRepository(private val context: Context) {
    private val directory = File(context.filesDir, "shared").apply { mkdirs() }
    private val index = File(directory, "index.json")
    private val local = MutableStateFlow(loadIndex())
    private val catalogStore = PeerCatalogStore(File(context.filesDir, "peers"))
    private val mutableState = MutableStateFlow(FileBoxState())
    val state = mutableState.asStateFlow()
    private data class OnlinePeer(val info: NsdServiceInfo, val id: String, val socket: Socket?)
    private val peers = ConcurrentHashMap<String, OnlinePeer>()
    private val downloads = ConcurrentHashMap<String, Mutex>()
    private val jobs = ConcurrentHashMap<String, Job>()
    private val peerSockets = ConcurrentHashMap<String, Socket>()
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val resolveLock = Semaphore(1)
    private val notification = Object()
    private val deviceId = persistentDeviceId(directory)
    internal val serviceName = "Filebox-${android.os.Build.MODEL.replace(Regex("[^a-zA-Z0-9 _.-]"), "").take(16)}-$deviceId"
    @Volatile private var running = false
    private var server: ServerSocket? = null
    private var multicast: WifiManager.MulticastLock? = null
    private var discovery: NsdManager.DiscoveryListener? = null
    private var registration: NsdManager.RegistrationListener? = null

    private fun localFile(entry: FileEntry) = SharedFile(entry, sentAt = File(directory, entry.id).lastModified())

    init { publish(null) }

    private fun publish(error: String? = mutableState.value.error) = synchronized(this) {
        val online = peers.values.associateBy { it.id }
        mutableState.value = FileBoxState(
            files = local.value.map { localFile(it) } + catalogStore.snapshots().flatMap { peer ->
                peer.files.map { file -> SharedFile(file.entry, peer.id, file.sentAt, peer.name,
                    online = peer.id in online, cached = catalogStore.isCached(peer.id, file)) }
            }, peers = online.size, devices = online.values.map { it.info.serviceName }.sorted(), running = running, error = error,
        )
    }

    /** Called only after a complete WATCH catalog has been decoded. */
    internal fun recordPeerCatalog(info: NsdServiceInfo, entries: List<FileEntry>, connection: Socket? = null,
        alias: String = info.serviceName) = synchronized(this) {
        if (connection != null && (!running || peerSockets[alias] !== connection)) return@synchronized
        val id = peerIdentity(info.serviceName, info.attributes["device-id"]?.toString(Charsets.UTF_8))
        try {
            catalogStore.update(id, info.serviceName, entries)
        } catch (e: Exception) {
            publish("无法保存设备文件目录，请检查存储空间")
            throw e
        }
        peers[alias] = OnlinePeer(info, id, connection)
        publish(null)
    }

    internal fun peerUnavailable(name: String, connection: Socket? = null) = synchronized(this) {
        if (connection == null || peers[name]?.socket === connection) peers.remove(name)
        publish()
    }

    @Synchronized fun clearError(message: String) {
        if (mutableState.value.error == message) publish(null)
    }

    suspend fun clearCache() = withContext(Dispatchers.IO) {
        try {
            catalogStore.clearCache()
            clearPreviewCache(context.cacheDir)
        } finally { publish() }
    }

    private fun loadIndex(): List<FileEntry> = runCatching {
        if (!index.exists()) return emptyList()
        val array = JSONArray(index.readText())
        List(array.length()) { i ->
            val item = array.getJSONObject(i)
            FileEntry(item.getString("id"), item.getString("name"), item.getLong("size"), item.getString("mime"))
        }.filter { File(directory, it.id).isFile }
    }.getOrDefault(emptyList())

    suspend fun upload(uri: Uri) = withContext(Dispatchers.IO) {
        var name = "文件"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0) ?: name
        }
        val id = UUID.randomUUID().toString()
        val temporary = File(directory, "$id.part")
        val target = File(directory, id)
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temporary.outputStream().use { input.copyTo(it) }
            } ?: error("无法读取文件")
            check(temporary.renameTo(target)) { "无法保存文件" }
            val entry = FileEntry(id, name.take(512), target.length(),
                (context.contentResolver.getType(uri) ?: "application/octet-stream").take(255))
            synchronized(this@FileRepository) {
                check(local.value.size < WireProtocol.MAX_FILES) { "共享文件数量已达上限" }
                val next = local.value + entry
                persistIndex(next)
                local.value = next
                publish(null)
            }
            synchronized(notification) { notification.notifyAll() }
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally { temporary.delete() }
    }

    private fun persistIndex(files: List<FileEntry>) {
        val json = JSONArray().apply {
            files.forEach { put(JSONObject().put("id", it.id).put("name", it.name)
                .put("size", it.size).put("mime", it.mime)) }
        }
        val pending = File(directory, "index.tmp")
        pending.writeText(json.toString())
        check(pending.renameTo(index)) { "无法保存文件目录" }
    }

    suspend fun delete(file: SharedFile) = withContext(Dispatchers.IO) {
        require(file.peer == null) { "只能删除本机共享的文件" }
        synchronized(this@FileRepository) {
            val entry = local.value.find { it.id == file.entry.id } ?: error("文件已不存在")
            val previous = local.value
            val next = previous.filterNot { it.id == entry.id }
            // Commit metadata first so an index-write failure leaves the file intact.
            persistIndex(next)
            val stored = File(directory, entry.id)
            if (stored.exists() && !stored.delete()) {
                persistIndex(previous)
                error("无法删除文件")
            }
            local.value = next
            publish(null)
        }
        synchronized(notification) { notification.notifyAll() }
    }

    suspend fun materialize(file: SharedFile): File = withContext(Dispatchers.IO) {
        if (file.peer == null) return@withContext File(directory, file.entry.id).also {
            check(it.isFile) { "文件不存在" }
        }
        downloads.getOrPut(file.key) { Mutex() }.withLock {
            val record = catalogStore.find(file.peer, file.entry) ?: error("文件目录已更新，该文件已不可用")
            catalogStore.cached(file.peer, record)?.let { return@withLock it }
            val peer = peers.values.firstOrNull { it.id == file.peer }?.info
                ?: error("对方已离线，文件尚未缓存，请在对方上线后重试")
            val pending = catalogStore.newDownload(file.peer)
            try {
                connect(peer).use { socket ->
                    val out = DataOutputStream(socket.getOutputStream())
                    WireProtocol.request(out, "GET")
                    out.writeUTF(file.entry.id)
                    out.flush()
                    val input = DataInputStream(socket.getInputStream())
                    val size = input.readLong()
                    check(size == file.entry.size) { "文件已不可用" }
                    FileOutputStream(pending).use { output ->
                        WireProtocol.copyExactly(input, output, size)
                        output.fd.sync()
                    }
                }
                ensureActive()
                catalogStore.commit(file.peer, record, pending).also { publish(null) }
            } finally { pending.delete() }
        }
    }

    private fun connect(info: NsdServiceInfo): Socket = Socket().also { socket ->
        try {
            socket.connect(InetSocketAddress(info.host, info.port), 5_000)
            socket.soTimeout = 20_000
        } catch (e: Exception) { socket.close(); throw e }
    }

    @Synchronized fun start() {
        if (running) return
        try {
            val listener = ServerSocket(0)
            server = listener
            running = true
            multicast = context.getSystemService(WifiManager::class.java)
                .createMulticastLock("filebox-discovery").apply { setReferenceCounted(false); acquire() }
            scope.launch {
                while (running) {
                    val client = try { listener.accept() } catch (_: IOException) { break }
                    if (sockets.size >= 32) { client.close(); continue }
                    sockets.add(client)
                    launch { serve(client) }
                }
            }
            registration = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(info: NsdServiceInfo) = Unit
                override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
                override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) { publish("局域网服务注册失败：$code") }
                override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) = Unit
            }.also {
                nsd.registerService(NsdServiceInfo().apply {
                    serviceName = this@FileRepository.serviceName
                    serviceType = WireProtocol.SERVICE
                    port = listener.localPort
                    setAttribute("device-id", deviceId)
                }, NsdManager.PROTOCOL_DNS_SD, it)
            }
            discovery = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(type: String) = Unit
                override fun onDiscoveryStopped(type: String) = Unit
                override fun onStartDiscoveryFailed(type: String, code: Int) { publish("设备发现失败：$code") }
                override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
                override fun onServiceFound(info: NsdServiceInfo) {
                    if (!info.serviceName.startsWith(serviceName)) subscribe(info)
                }
                override fun onServiceLost(info: NsdServiceInfo) = synchronized(this@FileRepository) {
                    jobs.remove(info.serviceName)?.cancel()
                    runCatching { peerSockets.remove(info.serviceName)?.close() }
                    peerUnavailable(info.serviceName)
                }
            }.also { nsd.discoverServices(WireProtocol.SERVICE, NsdManager.PROTOCOL_DNS_SD, it) }
            publish(null)
        } catch (e: Exception) { stop(); publish("启动失败：${e.message}") }
    }

    private suspend fun resolve(info: NsdServiceInfo): NsdServiceInfo {
        resolveLock.acquire()
        return suspendCancellableCoroutine { continuation ->
            try {
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(service: NsdServiceInfo, code: Int) {
                        resolveLock.release()
                        continuation.resumeWith(Result.failure(IOException("设备解析失败：$code")))
                    }
                    override fun onServiceResolved(service: NsdServiceInfo) {
                        resolveLock.release()
                        continuation.resumeWith(Result.success(service))
                    }
                })
            } catch (e: Exception) {
                resolveLock.release()
                continuation.resumeWith(Result.failure(e))
            }
        }
    }

    @Synchronized private fun subscribe(info: NsdServiceInfo) {
        if (!running) return
        val job = jobs.computeIfAbsent(info.serviceName) {
            scope.launch(start = CoroutineStart.LAZY) {
                val owner = currentCoroutineContext().job
                while (isActive && running) {
                    var socket: Socket? = null
                    try {
                        val resolved = resolve(info)
                        ensureActive()
                        socket = connect(resolved)
                        ensureActive()
                        val connection = socket
                        synchronized(this@FileRepository) {
                            if (!running || jobs[info.serviceName] !== owner) throw CancellationException("订阅已停止")
                            peerSockets[info.serviceName] = connection
                        }
                        val out = DataOutputStream(connection.getOutputStream())
                        WireProtocol.request(out, "WATCH")
                        val input = DataInputStream(BufferedInputStream(connection.getInputStream()))
                        while (isActive && running) {
                            val catalog = WireProtocol.readCatalog(input)
                            ensureActive()
                            recordPeerCatalog(resolved, catalog, connection, info.serviceName)
                        }
                    } catch (e: CancellationException) { throw e
                    } catch (_: Exception) { // The durable catalog is retained until a newer full catalog arrives.
                    } finally {
                        val connection = socket
                        if (connection != null) synchronized(this@FileRepository) {
                            peerSockets.remove(info.serviceName, connection)
                            peerUnavailable(info.serviceName, connection)
                        }
                        runCatching { socket?.close() }
                    }
                    delay(2_000)
                }
            }
        }
        job.start()
    }

    private fun serve(socket: Socket) {
        try {
            socket.use {
                socket.soTimeout = 10_000
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                when (WireProtocol.command(input)) {
                    "WATCH" -> {
                        var sent: List<FileEntry>? = null
                        while (running && !socket.isClosed) {
                            val current = synchronized(notification) {
                                if (sent == local.value) notification.wait(5_000)
                                local.value
                            }
                            WireProtocol.writeCatalog(out, current)
                            sent = current
                        }
                    }
                    "GET" -> {
                        val id = input.readUTF()
                        val entry = local.value.find { entry -> entry.id == id }
                        if (entry == null) { out.writeLong(-1); out.flush(); return }
                        val file = File(directory, entry.id)
                        out.writeLong(file.length())
                        file.inputStream().use { source -> WireProtocol.copyExactly(source, out, file.length()) }
                        out.flush()
                    }
                }
            }
        } catch (_: Exception) { /* Disconnected clients are expected. */
        } finally { sockets.remove(socket) }
    }

    @Synchronized fun stop() {
        running = false
        discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        registration?.let { runCatching { nsd.unregisterService(it) } }
        discovery = null
        registration = null
        runCatching { server?.close() }
        server = null
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        peerSockets.values.forEach { runCatching { it.close() } }
        peerSockets.clear()
        sockets.forEach { runCatching { it.close() } }
        sockets.clear()
        synchronized(notification) { notification.notifyAll() }
        peers.clear()
        multicast?.let { if (it.isHeld) it.release() }
        multicast = null
        publish()
    }

    fun close() { stop(); scope.cancel() }
}
