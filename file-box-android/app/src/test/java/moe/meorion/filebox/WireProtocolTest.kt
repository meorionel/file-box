package moe.meorion.filebox

import org.junit.Assert.*
import org.junit.Test
import java.io.*

class WireProtocolTest {
    @Test fun catalogPreservesUnicodeAndLargeFileSize() {
        val expected = listOf(FileEntry("abc-123", "测试 文档.pdf", 5_000_000_000L, "application/pdf"))
        val bytes = ByteArrayOutputStream()
        WireProtocol.writeCatalog(DataOutputStream(bytes), expected)
        assertEquals(expected, WireProtocol.readCatalog(DataInputStream(ByteArrayInputStream(bytes.toByteArray()))))
    }

    @Test fun emptyCatalogClearsRemoteList() {
        val bytes = ByteArrayOutputStream()
        WireProtocol.writeCatalog(DataOutputStream(bytes), emptyList())
        assertTrue(WireProtocol.readCatalog(DataInputStream(ByteArrayInputStream(bytes.toByteArray()))).isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnboundedCatalog() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).writeInt(Int.MAX_VALUE)
        WireProtocol.readCatalog(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPathAsFileId() {
        val bytes = ByteArrayOutputStream()
        WireProtocol.writeCatalog(DataOutputStream(bytes), listOf(FileEntry("../index.json", "bad", 1, "text/plain")))
        WireProtocol.readCatalog(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))
    }

    @Test(expected = EOFException::class)
    fun incompleteDownloadFails() {
        WireProtocol.copyExactly(ByteArrayInputStream(byteArrayOf(1, 2)), ByteArrayOutputStream(), 3)
    }

    @Test fun transferStopsAtDeclaredLength() {
        val source = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4))
        val output = ByteArrayOutputStream()
        WireProtocol.copyExactly(source, output, 3)
        assertArrayEquals(byteArrayOf(1, 2, 3), output.toByteArray())
        assertEquals(4, source.read())
    }

    @Test fun commandsAreVersioned() {
        val bytes = ByteArrayOutputStream()
        WireProtocol.request(DataOutputStream(bytes), "WATCH")
        assertEquals("WATCH", WireProtocol.command(DataInputStream(ByteArrayInputStream(bytes.toByteArray()))))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOtherProtocolVersion() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply { writeUTF("FILEBOX/2"); writeUTF("WATCH") }
        WireProtocol.command(DataInputStream(ByteArrayInputStream(bytes.toByteArray())))
    }
}
