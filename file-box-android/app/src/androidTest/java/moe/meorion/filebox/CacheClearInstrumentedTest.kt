package moe.meorion.filebox

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CacheClearInstrumentedTest {
    private val peer = "device:00000000-0000-4000-8000-000000000001"
    private val entry = FileEntry("file-1", "cached.txt", 5, "text/plain")

    private fun isolated(test: suspend (ContextWrapper, PeerCatalogStore) -> Unit) = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(app.cacheDir, "cache-clear-test-${UUID.randomUUID()}").apply { mkdirs() }
        val context = object : ContextWrapper(app) {
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        }
        try { test(context, PeerCatalogStore(File(context.filesDir, "peers"))) }
        finally { root.deleteRecursively() }
    }

    private fun cache(store: PeerCatalogStore): File {
        store.update(peer, "Filebox-Test", listOf(entry))
        val pending = store.newDownload(peer).apply { writeText("bytes") }
        return store.commit(peer, requireNotNull(store.find(peer, entry)), pending)
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun clearsCachedBytesButRetainsCatalogSharedFilesDownloadsAndDrafts() = isolated { context, store ->
        val cached = cache(store)
        val shared = File(context.filesDir, "shared").apply { mkdirs() }
        val local = File(shared, "local-1").apply { writeText("local") }
        File(shared, "index.json").writeText("""[{"id":"local-1","name":"local.txt","size":5,"mime":"text/plain"}]""")
        val previews = File(context.cacheDir, "previews").apply { mkdirs() }
        val remotePreview = File(previews, "server-test.download").apply { writeText("preview") }
        val legacyPreview = File(previews, "filebox-test.download").apply { writeText("legacy") }
        val camera = File(previews, "camera-test.jpg").apply { writeText("unsent camera") }
        val draft = File(previews, "text-upload-test.txt").apply { writeText("unsent text") }
        val staging = File(context.cacheDir, "server-upload-test.part").apply { writeText("upload") }
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val saved = saveToDownloads(app, entry.copy(name = "filebox-cache-test-${UUID.randomUUID()}.txt"), cached)
        val repository = FileRepository(context)
        try {
            val before = repository.state.value.files.single { it.peer != null }
            assertTrue(before.cached)
            repository.clearCache()
            assertFalse(cached.exists())
            assertFalse(remotePreview.exists())
            assertFalse(legacyPreview.exists())
            assertEquals("unsent camera", camera.readText())
            assertEquals("unsent text", draft.readText())
            assertEquals("upload", staging.readText())
            assertEquals("local", local.readText())
            assertEquals("bytes", app.contentResolver.openInputStream(saved)!!.bufferedReader().use { it.readText() })
            val after = repository.state.value.files.single { it.peer != null }
            assertEquals(before.entry, after.entry)
            assertEquals(before.sentAt, after.sentAt)
            assertFalse(after.cached)
            try { repository.materialize(after); fail("Cleared offline file must require reconnection") }
            catch (e: IllegalStateException) { assertTrue(e.message!!.contains("尚未缓存")) }
            val reopened = FileRepository(context)
            try {
                assertEquals(repository.serviceName, reopened.serviceName)
                assertEquals(2, reopened.state.value.files.size)
                assertFalse(reopened.state.value.files.single { it.peer != null }.cached)
                assertEquals("local", reopened.materialize(reopened.state.value.files.single { it.peer == null }).readText())
            } finally { reopened.close() }
        } finally { repository.close(); app.contentResolver.delete(saved, null, null) }
    }

    @Test fun oldDownloadCannotRestoreCacheAfterClearOrRestart() = isolated { context, store ->
        val cached = cache(store)
        val old = requireNotNull(store.find(peer, entry))
        store.clearCache()
        val pending = store.newDownload(peer).apply { writeText("bytes") }
        try {
            try { store.commit(peer, old, pending); fail("Old download must not restore a cleared cache") }
            catch (_: IllegalStateException) { }
        } finally { pending.delete() }
        // Simulate old cache bytes surviving an interrupted deletion.
        cached.parentFile!!.mkdirs(); cached.writeText("bytes")
        val reopened = PeerCatalogStore(File(context.filesDir, "peers"))
        assertEquals(old.sentAt, reopened.find(peer, entry)!!.sentAt)
        assertFalse(reopened.isCached(peer, reopened.find(peer, entry)!!))
        assertFalse(cached.exists())
        val fresh = reopened.find(peer, entry)!!
        val replacement = reopened.newDownload(peer).apply { writeText("fresh") }
        assertEquals("fresh", reopened.commit(peer, fresh, replacement).readText())
    }

    @Test fun failedMetadataWriteLeavesExistingCacheUsable() = isolated { context, store ->
        val cached = cache(store)
        val record = requireNotNull(store.find(peer, entry))
        val index = File(context.filesDir, "peers/catalogs.json")
        val backup = File(context.filesDir, "peers/backup.json")
        assertTrue(index.renameTo(backup)); assertTrue(index.mkdir())
        try {
            try { store.clearCache(); fail("Failed metadata update must abort cache clearing") }
            catch (_: IllegalStateException) { }
            assertEquals(cached, store.cached(peer, record))
            assertEquals("bytes", cached.readText())
        } finally { index.delete(); assertTrue(backup.renameTo(index)) }
    }
}
