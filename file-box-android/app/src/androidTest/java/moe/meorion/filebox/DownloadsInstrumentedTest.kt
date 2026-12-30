package moe.meorion.filebox

import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class DownloadsInstrumentedTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun isolated(test: suspend (File, MutableList<Uri>) -> Unit) = runBlocking {
        val source = File.createTempFile("download-test-", ".txt", context.cacheDir)
        val created = mutableListOf<Uri>()
        try { test(source, created) } finally {
            created.forEach { context.contentResolver.delete(it, null, null) }
            source.delete()
        }
    }

    private fun name(uri: Uri): String = context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)!!.use {
        assertTrue(it.moveToFirst()); it.getString(0)
    }

    @Test fun savesToPublicFileboxDirectoryWithCorrectBytesAndKeepsOriginal() = isolated { source, created ->
        val body = "Filebox 中文 😀\n".toByteArray()
        source.writeBytes(body)
        val entry = FileEntry("download", "filebox-test-${UUID.randomUUID()}.txt", body.size.toLong(), "text/plain")
        val uri = saveToDownloads(context, entry, source).also { created += it }
        assertArrayEquals(body, context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
        assertArrayEquals(body, source.readBytes())
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.IS_PENDING,
            MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE), null, null, null)!!.use {
            assertTrue(it.moveToFirst())
            assertEquals("Download/filebox/", it.getString(0))
            assertEquals(0, it.getInt(1))
            assertEquals(entry.name, it.getString(2))
            assertEquals("text/plain", it.getString(3))
        }
    }

    @Test fun duplicateNamesCreateIndependentFilesWithoutOverwriting() = isolated { source, created ->
        val entry = FileEntry("same", "filebox-duplicate-${UUID.randomUUID()}.txt", 3, "text/plain")
        source.writeText("one")
        val first = saveToDownloads(context, entry, source).also { created += it }
        source.writeText("two")
        val second = saveToDownloads(context, entry, source).also { created += it }
        assertNotEquals(first, second)
        assertNotEquals(name(first), name(second))
        assertEquals("one", context.contentResolver.openInputStream(first)!!.bufferedReader().use { it.readText() })
        assertEquals("two", context.contentResolver.openInputStream(second)!!.bufferedReader().use { it.readText() })
    }

    @Test fun emptyFileIsSavedAndInvalidSourceDoesNotCreateDownload() = isolated { source, created ->
        val filename = "filebox-empty-${UUID.randomUUID()}.txt"
        val entry = FileEntry("empty", filename, 0, "text/plain")
        val uri = saveToDownloads(context, entry, source).also { created += it }
        assertEquals(0, context.contentResolver.openInputStream(uri)!!.use { it.readBytes().size })
        try { saveToDownloads(context, entry.copy(name = "invalid-$filename", size = 5), source); fail("Incomplete source must fail") }
        catch (_: IllegalStateException) { }
        context.contentResolver.query(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.DISPLAY_NAME} = ?", arrayOf("invalid-$filename"), null)!!.use {
            assertEquals(0, it.count)
        }
    }

    @Suppress("DEPRECATION")
    @Test fun sourceDisappearingDuringSaveDoesNotLeavePendingDownload() = isolated { source, _ ->
        source.writeText("bytes")
        val entry = FileEntry("vanishing", "filebox-failed-${UUID.randomUUID()}.txt", 5, "text/plain")
        // Reproduce a source removed between validation and opening the stream.
        val vanishing = object : File(source.absolutePath) {
            override fun length(): Long = super.length().also { delete() }
        }
        try { saveToDownloads(context, entry, vanishing); fail("Missing source must fail the save") }
        catch (_: FileNotFoundException) { }
        val collection = MediaStore.setIncludePending(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY))
        context.contentResolver.query(collection, arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?", arrayOf(entry.name), null)!!.use {
            assertEquals("Failed save must delete the pending row", 0, it.count)
        }
    }
}
