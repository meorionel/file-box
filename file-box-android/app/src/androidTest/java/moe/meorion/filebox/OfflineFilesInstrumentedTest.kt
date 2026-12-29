package moe.meorion.filebox

import android.content.ContextWrapper
import android.net.nsd.NsdServiceInfo
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.*
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Suppress("DEPRECATION")
class OfflineFilesInstrumentedTest {
    private val deviceA = "00000000-0000-4000-8000-000000000001"
    private val deviceB = "00000000-0000-4000-8000-000000000002"
    private val entry = FileEntry("file-1", "你好.txt", 5, "text/plain")

    private fun isolated(test: suspend (android.content.Context, FileRepository) -> Unit) = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(app.cacheDir, "offline-test-${UUID.randomUUID()}").apply { mkdirs() }
        val context = object : ContextWrapper(app) { override fun getFilesDir() = root }
        val repository = FileRepository(context)
        try { test(context, repository) } finally { repository.close(); root.deleteRecursively() }
    }

    private fun peer(port: Int = 1, id: String = deviceA, name: String = "Filebox-Test-$id") = NsdServiceInfo().apply {
        serviceName = name
        host = InetAddress.getByName("127.0.0.1")
        this.port = port
        setAttribute("device-id", id)
    }

    private fun catalog(repository: FileRepository, peer: NsdServiceInfo, entries: List<FileEntry>) {
        // Exercise the actual WATCH wire decoder before accepting the authoritative snapshot.
        val bytes = ByteArrayOutputStream()
        WireProtocol.writeCatalog(DataOutputStream(bytes), entries)
        repository.recordPeerCatalog(peer, WireProtocol.readCatalog(DataInputStream(ByteArrayInputStream(bytes.toByteArray()))))
    }

    private suspend fun cache(repository: FileRepository, file: FileEntry = entry, id: String = deviceA,
        body: Byte = 'a'.code.toByte()): File = coroutineScope {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            catalog(repository, peer(server.localPort, id), listOf(file))
            val response = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    val input = DataInputStream(socket.getInputStream())
                    assertEquals("GET", WireProtocol.command(input))
                    assertEquals(file.id, input.readUTF())
                    DataOutputStream(socket.getOutputStream()).apply {
                        writeLong(file.size); write(ByteArray(file.size.toInt()) { body }); flush()
                    }
                }
            }
            val result = repository.materialize(repository.state.value.files.single { it.peer == "device:$id" })
            response.await()
            result
        }
    }

    @Test fun disconnectAndRestartRetainUncachedCatalogAndIdentity() = isolated { context, repository ->
        val info = peer()
        catalog(repository, info, listOf(entry))
        val before = repository.state.value.files.single()
        repository.peerUnavailable(info.serviceName)
        assertFalse(repository.state.value.files.single().online)
        repository.stop()
        val reopened = FileRepository(context)
        try {
            val after = reopened.state.value.files.single()
            assertEquals(before.entry, after.entry)
            assertEquals(before.key, after.key)
            assertEquals(before.sentAt, after.sentAt)
            assertFalse(after.online)
            assertFalse(after.cached)
            assertEquals(repository.serviceName, reopened.serviceName)
            try { reopened.materialize(after); fail("Uncached offline file must fail") }
            catch (e: IllegalStateException) { assertTrue(e.message!!.contains("尚未缓存")) }
            assertEquals(1, reopened.state.value.files.size)
        } finally { reopened.close() }
    }

    @Test fun previewCacheSurvivesDisconnectAndRestartWithoutNetwork() = isolated { context, repository ->
        val source = cache(repository)
        assertEquals("aaaaa", source.readText())
        assertTrue(repository.state.value.files.single().cached)
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val providerFolder = File(app.filesDir, "peers/content").apply { mkdirs() }
        val providerFile = File.createTempFile("provider-test-", ".txt", providerFolder)
        try {
            source.copyTo(providerFile, overwrite = true)
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", providerFile)
            assertEquals("aaaaa", app.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
        } finally { providerFile.delete() }
        repository.stop()
        assertEquals(source, repository.materialize(repository.state.value.files.single()))
        val reopened = FileRepository(context)
        try {
            val file = reopened.state.value.files.single()
            assertTrue(file.cached)
            assertFalse(file.online)
            assertEquals("aaaaa", reopened.materialize(file).readText())
        } finally { reopened.close() }
    }

    @Test fun reconnectReplacesCatalogAndRemovesOnlyDeletedPeersCache() = isolated { context, repository ->
        val cached = cache(repository)
        val original = repository.state.value.files.single()
        val other = peer(id = deviceB)
        catalog(repository, other, listOf(entry))
        repository.peerUnavailable(peer().serviceName)
        val added = entry.copy(id = "file-2", name = "new.txt")
        // New address/name, same advertised device: update the same saved device.
        val renamed = peer(name = "Filebox-Renamed-$deviceA (2)")
        catalog(repository, renamed, listOf(entry, added))
        val kept = repository.state.value.files.first { it.key == original.key }
        assertEquals(original.sentAt, kept.sentAt)
        assertTrue(kept.cached)
        catalog(repository, renamed, listOf(added))
        assertFalse(cached.exists())
        assertEquals(setOf("file-1", "file-2"), repository.state.value.files.map { it.entry.id }.toSet())
        catalog(repository, renamed, emptyList())
        assertEquals(listOf(peerIdentity(other.serviceName, deviceB)), repository.state.value.files.map { it.peer })
        val reopened = FileRepository(context)
        try { assertEquals(repository.state.value.files.map { it.key }, reopened.state.value.files.map { it.key }) }
        finally { reopened.close() }
    }

    @Test fun metadataChangeInvalidatesCacheEvenForSameSize() = isolated { context, repository ->
        val cached = cache(repository)
        val changed = entry.copy(name = "renamed.txt")
        catalog(repository, peer(), listOf(changed))
        assertFalse(cached.exists())
        assertFalse(repository.state.value.files.single().cached)
        // Simulate a crash after metadata commit but before stale bytes were deleted.
        cached.writeText("aaaaa")
        val reopened = FileRepository(context)
        try {
            assertFalse(reopened.state.value.files.single().cached)
            assertFalse(cached.exists())
        } finally { reopened.close() }
    }

    @Test fun identicalFileIdsOnDifferentDevicesKeepSeparateCaches() = isolated { context, repository ->
        val first = cache(repository)
        val second = cache(repository, id = deviceB, body = 'b'.code.toByte())
        assertNotEquals(first, second)
        assertEquals("aaaaa", first.readText())
        assertEquals("bbbbb", second.readText())
        catalog(repository, peer(), emptyList())
        assertFalse(first.exists())
        repository.stop()
        val reopened = FileRepository(context)
        try { assertEquals("bbbbb", reopened.materialize(reopened.state.value.files.single()).readText()) }
        finally { reopened.close() }
    }

    @Test fun emptyFileCanBeCachedAndReadOffline() = isolated { _, repository ->
        val cached = cache(repository, entry.copy(size = 0))
        repository.stop()
        assertTrue(repository.state.value.files.single().cached)
        assertEquals(cached, repository.materialize(repository.state.value.files.single()))
        assertEquals(0L, cached.length())
    }

    @Test fun interruptedTransferNeverBecomesOfflineCache() = isolated { context, repository -> coroutineScope {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            val info = peer(server.localPort)
            catalog(repository, info, listOf(entry))
            val response = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    val input = DataInputStream(socket.getInputStream())
                    WireProtocol.command(input); input.readUTF()
                    DataOutputStream(socket.getOutputStream()).apply { writeLong(5); writeByte(97); flush() }
                }
            }
            try { repository.materialize(repository.state.value.files.single()); fail("Truncated transfer must fail") }
            catch (_: EOFException) { }
            response.await()
            repository.peerUnavailable(info.serviceName)
            assertFalse(repository.state.value.files.single().cached)
            assertTrue(File(context.filesDir, "peers/content").walkTopDown().filter { it.isFile }.toList().isEmpty())
        }
    } }

    @Test fun catalogRemovalDuringTransferCannotResurrectCache() = isolated { context, repository -> supervisorScope {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            val info = peer(server.localPort)
            catalog(repository, info, listOf(entry))
            val started = CountDownLatch(1)
            val finish = CountDownLatch(1)
            val response = async(Dispatchers.IO) {
                server.accept().use { socket ->
                    val input = DataInputStream(socket.getInputStream())
                    WireProtocol.command(input); input.readUTF()
                    DataOutputStream(socket.getOutputStream()).apply {
                        writeLong(5); writeByte(97); flush(); started.countDown()
                        check(finish.await(5, TimeUnit.SECONDS)); write("aaaa".toByteArray()); flush()
                    }
                }
            }
            val download = async(Dispatchers.IO) { runCatching { repository.materialize(repository.state.value.files.single()) } }
            try {
                assertTrue(withContext(Dispatchers.IO) { started.await(5, TimeUnit.SECONDS) })
                catalog(repository, info, emptyList())
                catalog(repository, info, listOf(entry)) // Same ID/metadata, new catalog generation.
            } finally { finish.countDown() }
            assertTrue(download.await().isFailure)
            response.await()
            assertFalse(repository.state.value.files.single().cached)
            assertTrue(File(context.filesDir, "peers/content").walkTopDown().filter { it.isFile }.toList().isEmpty())
        }
    } }

    @Test fun invalidOrUnwritableSnapshotPreservesLastCatalogAndCache() = isolated { context, repository ->
        val cached = cache(repository)
        val previous = repository.state.value.files.single()
        try { catalog(repository, peer(), listOf(entry, entry)); fail("Duplicate IDs must be rejected") }
        catch (_: IllegalArgumentException) { }
        val index = File(context.filesDir, "peers/catalogs.json")
        val backup = File(context.filesDir, "peers/backup.json")
        assertTrue(index.renameTo(backup)); assertTrue(index.mkdir())
        try {
            try { catalog(repository, peer(), emptyList()); fail("Failed persistence must reject snapshot") }
            catch (_: IllegalStateException) { }
            assertEquals(previous, repository.state.value.files.single())
            assertTrue(cached.isFile)
        } finally { index.delete(); assertTrue(backup.renameTo(index)) }
        val reopened = FileRepository(context)
        try { assertEquals("aaaaa", reopened.materialize(reopened.state.value.files.single()).readText()) }
        finally { reopened.close() }
    }
}
