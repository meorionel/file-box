package moe.meorion.filebox

import androidx.annotation.Keep
import com.tinder.scarlet.Lifecycle
import com.tinder.scarlet.Message
import com.tinder.scarlet.Scarlet
import com.tinder.scarlet.Stream
import com.tinder.scarlet.WebSocket
import com.tinder.scarlet.lifecycle.LifecycleRegistry
import com.tinder.scarlet.retry.ExponentialWithJitterBackoffStrategy
import com.tinder.scarlet.ws.Receive
import com.tinder.scarlet.websocket.okhttp.newWebSocketFactory
import com.tinder.scarlet.websocket.okhttp.request.RequestFactory
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

@Keep
internal interface ServerEventService {
    @Receive fun events(): Stream<WebSocket.Event>
}

/** Scarlet owns connection attempts, reconnect backoff and lifecycle shutdown. */
internal class ServerRealtime(
    endpoint: ServerEndpoint,
    private val connectionChanged: (Boolean) -> Unit,
    private val invalidate: () -> Unit,
) {
    private val lifecycle = LifecycleRegistry()
    private var subscription: Stream.Disposable? = null
    private val service = Scarlet.Builder()
        .webSocketFactory(transport.newWebSocketFactory(object : RequestFactory {
            override fun createRequest(): Request = Request.Builder()
                .url(endpoint.eventsUrl)
                .header("Authorization", "Bearer ${endpoint.token}")
                .build()
        }))
        .lifecycle(lifecycle)
        .backoffStrategy(ExponentialWithJitterBackoffStrategy(1_000, 15_000))
        .build()
        .create(ServerEventService::class.java)

    fun start() {
        if (subscription != null) return
        subscription = service.events().start(object : Stream.Observer<WebSocket.Event> {
            override fun onNext(data: WebSocket.Event) {
                when (data) {
                    is WebSocket.Event.OnConnectionOpened<*> -> connectionChanged(true)
                    is WebSocket.Event.OnMessageReceived -> {
                        val text = (data.message as? Message.Text)?.value ?: return
                        val type = runCatching { JSONObject(text).optString("type") }.getOrNull()
                        if (type == "sync" || type == "files.changed") invalidate()
                    }
                    is WebSocket.Event.OnConnectionClosing,
                    is WebSocket.Event.OnConnectionClosed,
                    is WebSocket.Event.OnConnectionFailed -> connectionChanged(false)
                }
            }
            override fun onError(throwable: Throwable) = connectionChanged(false)
            override fun onComplete() = connectionChanged(false)
        })
        lifecycle.onNext(Lifecycle.State.Started)
    }

    fun close() {
        lifecycle.onNext(Lifecycle.State.Destroyed)
        subscription?.dispose()
        subscription = null
    }

    companion object {
        private val transport = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
}
