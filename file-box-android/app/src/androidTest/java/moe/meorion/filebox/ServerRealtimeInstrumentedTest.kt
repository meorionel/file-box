package moe.meorion.filebox

import androidx.test.ext.junit.runners.AndroidJUnit4
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ServerRealtimeInstrumentedTest {
    @Test fun receivesChangesAndAutomaticallyReconnectsWithAuthentication() {
        val server = MockWebServer()
        val serverSockets = LinkedBlockingQueue<WebSocket>()
        val allSockets = java.util.concurrent.CopyOnWriteArrayList<WebSocket>()
        val connected = LinkedBlockingQueue<Boolean>()
        val notifications = LinkedBlockingQueue<Unit>()
        val listener = object : WebSocketListener() {
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(code, reason)
            }
            override fun onOpen(webSocket: WebSocket, response: Response) {
                allSockets.add(webSocket)
                serverSockets.offer(webSocket)
                webSocket.send("""{"type":"sync"}""")
            }
        }
        server.enqueue(MockResponse().withWebSocketUpgrade(listener))
        server.enqueue(MockResponse().withWebSocketUpgrade(listener))
        server.start()
        val endpoint = ServerEndpoint.parse(server.url("/").toString(), "realtime-test-token", true)
        val connection = ServerRealtime(endpoint, { connected.offer(it) }, { notifications.offer(Unit) })
        try {
            connection.start()
            val first = serverSockets.poll(10, TimeUnit.SECONDS)
            assertNotNull("WebSocket did not connect", first)
            val request = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("/api/events", request.path)
            assertEquals("Bearer realtime-test-token", request.getHeader("Authorization"))
            assertEquals(true, connected.poll(5, TimeUnit.SECONDS))
            assertNotNull("Initial sync not received", notifications.poll(5, TimeUnit.SECONDS))

            first!!.send("""{"type":"files.changed"}""")
            assertNotNull("File change not delivered", notifications.poll(5, TimeUnit.SECONDS))
            first.close(1012, "Test server restart")
            assertNotNull("Scarlet did not automatically reconnect", serverSockets.poll(15, TimeUnit.SECONDS))
            val retry = server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("Bearer realtime-test-token", retry.getHeader("Authorization"))
            assertNotNull("Reconnected socket did not resync", notifications.poll(5, TimeUnit.SECONDS))
        } finally {
            connection.close()
            for (socket in allSockets) socket.close(1000, "Test completed")
            server.shutdown()
        }
    }
}
