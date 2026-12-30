package moe.meorion.filebox

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

internal fun writeAtomicText(target: File, text: String) {
    val parent = requireNotNull(target.parentFile)
    parent.mkdirs()
    check(parent.isDirectory) { "无法创建目录" }
    val pending = File.createTempFile(".${target.name}-", ".tmp", parent)
    try {
        FileOutputStream(pending).use { stream ->
            stream.write(text.toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
        check(pending.renameTo(target)) { "无法保存目录" }
    } finally { pending.delete() }
}

internal data class CatalogFile(val entry: FileEntry, val sentAt: Long, val cacheId: String = UUID.randomUUID().toString())
internal data class PeerCatalog(val id: String, val name: String, val files: List<CatalogFile>)

/** Full catalogs are authoritative; connection loss never mutates the saved catalog. */
internal class PeerCatalogStore(private val directory: File) {
    private val index = File(directory, "catalogs.json")
    private val content = File(directory, "content")
    private var catalogs = load()
    private var records = catalogs.mapValues { (_, peer) -> peer.files.associateBy { it.entry.id } }
    private val cachedEntries = mutableSetOf<Pair<String, String>>()

    init {
        catalogs.values.forEach { peer ->
            val byCacheName = peer.files.associateBy { cacheName(it) }
            folder(peer.id).listFiles()?.forEach { candidate ->
                val file = byCacheName[candidate.name]
                if (file != null && candidate.isFile && candidate.length() == file.entry.size)
                    cachedEntries += peer.id to file.entry.id
                else candidate.delete()
            }
        }
    }

    @Synchronized fun snapshots(): List<PeerCatalog> = catalogs.values.toList()

    @Synchronized fun update(peer: String, name: String, entries: List<FileEntry>) {
        require(peer.isNotBlank() && peer.toByteArray(Charsets.UTF_8).size <= 128)
        require(name.length <= 512)
        require(entries.size <= WireProtocol.MAX_FILES)
        require(entries.map { it.id }.toSet().size == entries.size) { "设备目录包含重复文件" }
        entries.forEach(WireProtocol::validateEntry)
        val old = catalogs[peer]
        val previous = records[peer].orEmpty()
        val now = System.currentTimeMillis()
        val next = PeerCatalog(peer, name, entries.map { entry ->
            val known = previous[entry.id]
            if (known?.entry == entry) known else CatalogFile(entry, known?.sentAt ?: now)
        })
        if (next == old) return
        val updated = catalogs + (peer to next)
        persist(updated)
        catalogs = updated
        records = records + (peer to next.files.associateBy { it.entry.id })
        // Only invalidate after the new catalog is durable. Old downloads cannot reinsert these files.
        old?.files?.filter { previousFile -> records[peer]?.get(previousFile.entry.id) !== previousFile }?.forEach {
            cachedEntries -= peer to it.entry.id
            target(peer, it).delete()
        }
    }

    @Synchronized fun find(peer: String, entry: FileEntry): CatalogFile? =
        records[peer]?.get(entry.id)?.takeIf { it.entry == entry }

    @Synchronized fun isCached(peer: String, file: CatalogFile): Boolean =
        isCurrent(peer, file) && (peer to file.entry.id) in cachedEntries

    @Synchronized fun cached(peer: String, file: CatalogFile): File? {
        if (!isCached(peer, file)) return null
        val result = target(peer, file).takeIf { it.isFile && it.length() == file.entry.size }
        if (result == null) cachedEntries -= peer to file.entry.id
        return result
    }

    @Synchronized fun newDownload(peer: String): File {
        val folder = folder(peer)
        folder.mkdirs()
        check(folder.isDirectory) { "无法创建文件缓存目录" }
        return File.createTempFile("download-", ".part", folder)
    }

    @Synchronized fun clearCache() {
        // Rotate the persisted cache generation first, so interrupted cleanup and old downloads
        // cannot restore cleared content. File metadata and first-seen times remain intact.
        val updated = catalogs.mapValues { (_, peer) ->
            peer.copy(files = peer.files.map { it.copy(cacheId = UUID.randomUUID().toString()) })
        }
        persist(updated)
        catalogs = updated
        records = updated.mapValues { (_, peer) -> peer.files.associateBy { it.entry.id } }
        cachedEntries.clear()
        check(!content.exists() || content.deleteRecursively()) { "部分缓存清理失败，请重试" }
    }

    @Synchronized fun commit(peer: String, file: CatalogFile, pending: File): File {
        check(isCurrent(peer, file)) { "文件目录已更新，该文件已不可用" }
        check(pending.isFile && pending.length() == file.entry.size) { "文件未完整传输" }
        val destination = target(peer, file)
        check(pending.renameTo(destination)) { "无法保存文件缓存" }
        cachedEntries += peer to file.entry.id
        return destination
    }

    private fun isCurrent(peer: String, file: CatalogFile) = records[peer]?.get(file.entry.id) === file
    private fun folder(peer: String) = File(content, Base64.encodeToString(peer.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
    private fun cacheName(file: CatalogFile) = "${file.entry.id}-${file.cacheId}"
    private fun target(peer: String, file: CatalogFile) = File(folder(peer), cacheName(file))

    private fun persist(values: Map<String, PeerCatalog>) {
        val json = JSONArray()
        values.values.forEach { peer ->
            val files = JSONArray()
            peer.files.forEach { file -> files.put(JSONObject().put("id", file.entry.id).put("name", file.entry.name)
                .put("size", file.entry.size).put("mime", file.entry.mime).put("sentAt", file.sentAt).put("cacheId", file.cacheId)) }
            json.put(JSONObject().put("id", peer.id).put("name", peer.name).put("files", files))
        }
        writeAtomicText(index, json.toString())
    }

    private fun load(): Map<String, PeerCatalog> = runCatching {
        if (!index.isFile) return emptyMap()
        val array = JSONArray(index.readText())
        buildMap {
            for (i in 0 until array.length()) {
                val value = array.getJSONObject(i)
                val id = value.getString("id")
                require(id.isNotBlank() && id.toByteArray(Charsets.UTF_8).size <= 128)
                val name = value.getString("name").also { require(it.length <= 512) }
                val files = value.getJSONArray("files")
                require(files.length() <= WireProtocol.MAX_FILES)
                val records = List(files.length()) { j ->
                    val file = files.getJSONObject(j)
                    val entry = FileEntry(file.getString("id"), file.getString("name"), file.getLong("size"), file.getString("mime"))
                    WireProtocol.validateEntry(entry)
                    val cacheId = file.getString("cacheId").also { require(UUID.fromString(it).toString() == it) }
                    CatalogFile(entry, file.getLong("sentAt"), cacheId)
                }
                require(records.map { it.entry.id }.toSet().size == records.size)
                put(id, PeerCatalog(id, name, records))
            }
        }
    }.getOrDefault(emptyMap())
}
