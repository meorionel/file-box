package moe.meorion.filebox

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.*
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Exercises Android's actual HTTP stack and streamed files against deterministic responses. */
@RunWith(AndroidJUnit4::class)
class ServerClientInstrumentedTest {
    private val id = "00000000-0000-4000-8000-000000000001"
    private val fileJson get() = """{"id":"$id","name":"测试.txt","size":3,"mime":"text/plain","uploadedAt":"2026-12-22T00:00:00Z"}"""

    private fun line(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte == -1 || byte == 10) return bytes.toString("UTF-8").trimEnd('\r')
            bytes.write(byte)
        }
    }
    private fun request(socket: Socket): Triple<String, Map<String, String>, ByteArray> {
        socket.soTimeout = 5_000
        val input = socket.getInputStream()
        val first = line(input)
        val headers = mutableMapOf<String, String>()
        while (true) {
            val header = line(input)
            if (header.isEmpty()) break
            headers[header.substringBefore(':').lowercase()] = header.substringAfter(':').trim()
        }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0)
        DataInputStream(input).readFully(body)
        return Triple(first, headers, body)
    }
    private fun respond(socket: Socket, body: String, code: String = "200 OK", declaredLength: Int? = null) {
        val bytes = body.toByteArray()
        socket.getOutputStream().apply {
            write("HTTP/1.1 $code\r\nContent-Type: application/json\r\nContent-Length: ${declaredLength ?: bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }
    private fun server(requests: Int = 1, handler: (Int, Socket) -> Unit, test: (ServerClient) -> Unit) {
        ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).use { listener ->
            listener.soTimeout = 10_000
            val executor = Executors.newSingleThreadExecutor()
            val future = executor.submit<Unit> {
                repeat(requests) { index -> listener.accept().use { handler(index, it) } }
            }
            try {
                test(ServerClient(ServerEndpoint.parse("http://127.0.0.1:${listener.localPort}", "test-token", true)))
                future.get(10, TimeUnit.SECONDS)
            } finally { executor.shutdownNow() }
        }
    }

    @Test fun paginationAndAuthorizationUseRealHttp() {
        server(2, { index, socket ->
            val (path, headers) = request(socket)
            assertEquals("Bearer test-token", headers["authorization"])
            if (index == 0) {
                assertTrue(path.startsWith("GET /api/files "))
                respond(socket, """{"files":[$fileJson],"cursor":"next page","maxUploadBytes":100000000}""")
            } else {
                assertTrue(path.startsWith("GET /api/files?cursor=next+page "))
                respond(socket, """{"files":[],"cursor":null,"maxUploadBytes":100000000}""")
            }
        }) { client ->
            val catalog = client.list()
            assertEquals(1, catalog.files.size)
            assertEquals("测试.txt", catalog.files.single().entry.name)
        }
    }

    @Test fun uploadHasKnownLengthAndPreservesBytes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("http-upload-", ".tmp", context.cacheDir)
        source.writeBytes(byteArrayOf(0, 1, -1))
        try {
            server(handler = { _, socket ->
                val (path, headers, body) = request(socket)
                assertTrue(path.startsWith("POST /api/files?name=%E6%B5%8B%E8%AF%95.txt "))
                assertEquals("3", headers["content-length"])
                assertEquals("application/octet-stream", headers["content-type"])
                assertArrayEquals(source.readBytes(), body)
                respond(socket, fileJson, "201 Created")
            }) {
                val uploaded = it.upload(source, "测试.txt", "application/octet-stream", 100_000_000)
                assertEquals("测试.txt", uploaded.entry.name)
                assertEquals("2026-12-22T00:00:00Z", uploaded.uploadedAt)
            }
        } finally { source.delete() }
    }

    @Test fun truncatedDownloadFails() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val target = File.createTempFile("http-download-", ".tmp", context.cacheDir)
        try {
            server(handler = { _, socket -> request(socket); respond(socket, "ab", declaredLength = 3) }) {
                try {
                    it.download(ServerFile(FileEntry(id, "测试.txt", 3, "text/plain"), ""), target)
                    fail("Truncated response must fail")
                } catch (_: IOException) { }
            }
        } finally { target.delete() }
    }

    @Test fun deleteUsesAuthenticatedHttpAndAcceptsEmpty204() {
        server(handler = { _, socket ->
            val (path, headers, body) = request(socket)
            assertTrue(path.startsWith("DELETE /api/files/$id "))
            assertEquals("Bearer test-token", headers["authorization"])
            assertTrue(body.isEmpty())
            respond(socket, "", "204 No Content")
        }) { it.delete(ServerFile(FileEntry(id, "测试.txt", 3, "text/plain"), "")) }
    }

    @Test fun deleteFailureIsReported() {
        server(handler = { _, socket -> request(socket); respond(socket, "", "403 Forbidden") }) {
            try {
                it.delete(ServerFile(FileEntry(id, "测试.txt", 3, "text/plain"), ""))
                fail("Denied deletion must fail")
            } catch (e: IllegalStateException) { assertTrue(e.message.orEmpty().contains("权限")) }
        }
    }

    @Test fun redirectsAreRejected() {
        server(handler = { _, socket -> request(socket); respond(socket, "", "302 Found") }) {
            try { it.list(); fail("Redirect must be rejected")
            } catch (e: IllegalStateException) { assertTrue(e.message.orEmpty().contains("重定向")) }
        }
    }
}
