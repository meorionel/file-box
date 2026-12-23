package moe.meorion.filebox

import android.content.Context
import android.content.ContextWrapper
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Every repository uses its own test directory; user shared files are never touched. */
@RunWith(AndroidJUnit4::class)
class FileDeletionInstrumentedTest {
    private fun isolated(test: suspend (Context, FileRepository, MutableList<File>) -> Unit) = runBlocking {
        val application = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(application.cacheDir, "deletion-test-${UUID.randomUUID()}").apply { mkdirs() }
        val context = object : ContextWrapper(application) {
            override fun getFilesDir(): File = root
        }
        val sources = mutableListOf<File>()
        val repository = FileRepository(context)
        try { test(context, repository, sources)
        } finally {
            repository.close()
            sources.forEach { it.delete() }
            root.deleteRecursively()
        }
    }

    private suspend fun upload(context: Context, repository: FileRepository, sources: MutableList<File>): SharedFile {
        val folder = File(context.cacheDir, "previews").apply { mkdirs() }
        val source = File.createTempFile("delete-source-", ".txt", folder).apply { writeText("Deletion test ${UUID.randomUUID()}") }
        sources.add(source)
        val uri = FileProvider.getUriForFile(context.applicationContext, "${context.packageName}.files", source, "same-name.txt")
        repository.upload(uri)
        return repository.state.value.files.last()
    }

    @Test fun deletesOnlySharedCopyAndPersistsCatalog() = isolated { context, repository, sources ->
        val first = upload(context, repository, sources)
        val second = upload(context, repository, sources)
        val stored = repository.materialize(first)
        repository.delete(first)
        assertFalse(stored.exists())
        assertTrue(sources.all { it.exists() })
        assertEquals(listOf(second), repository.state.value.files)
        assertTrue(repository.materialize(second).isFile)
        val reopened = FileRepository(context)
        try { assertEquals(listOf(second), reopened.state.value.files) } finally { reopened.close() }
    }

    @Test fun rejectsDeletingAnotherDevicesFile() = isolated { context, repository, sources ->
        val first = upload(context, repository, sources)
        try { repository.delete(first.copy(peer = "another-phone")); fail("Remote delete must be rejected")
        } catch (_: IllegalArgumentException) { }
        assertEquals(listOf(first), repository.state.value.files)
        assertTrue(repository.materialize(first).isFile)
    }

    @Test fun indexWriteFailurePreservesSharedFile() = isolated { context, repository, sources ->
        val first = upload(context, repository, sources)
        File(context.filesDir, "shared/index.tmp").mkdir()
        try { repository.delete(first); fail("Index failure must fail the deletion")
        } catch (_: java.io.IOException) { }
        assertEquals(listOf(first), repository.state.value.files)
        assertTrue(repository.materialize(first).isFile)
    }
}
