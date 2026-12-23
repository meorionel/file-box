package moe.meorion.filebox

import org.junit.Assert.*
import org.junit.Test

class ServerEndpointTest {
    @Test fun websocketUrlsPreserveBasePathsAndPorts() {
        assertEquals("ws://192.168.31.100:8787/api/events", ServerEndpoint.parse("http://192.168.31.100:8787", "token", true).eventsUrl)
        assertEquals("wss://example.com/filebox/api/events", ServerEndpoint.parse("https://example.com/filebox/", "token").eventsUrl)
    }
    @Test fun normalizesBaseUrl() {
        assertEquals("https://example.workers.dev", ServerEndpoint.parse(" https://example.workers.dev/ ", "token").url)
    }
    @Test(expected = IllegalArgumentException::class) fun refusesPlaintextInRelease() {
        ServerEndpoint.parse("http://127.0.0.1:8787", "token")
    }
    @Test fun permitsLoopbackForDebugTesting() {
        assertEquals("http://127.0.0.1:8787", ServerEndpoint.parse("http://127.0.0.1:8787/", "token", true).url)
    }
    @Test fun permitsLanHttpInDebug() {
        assertEquals("http://192.168.31.100:8787", ServerEndpoint.parse("http://192.168.31.100:8787/", "token", true).url)
    }
    @Test fun permitsHttpHostnamesInDebug() {
        assertEquals("http://filebox.local:8787", ServerEndpoint.parse("http://filebox.local:8787", "token", true).url)
    }
    @Test(expected = IllegalArgumentException::class) fun refusesLanHttpInRelease() {
        ServerEndpoint.parse("http://192.168.31.100:8787", "token")
    }
    @Test(expected = IllegalArgumentException::class) fun refusesOtherProtocols() {
        ServerEndpoint.parse("ftp://example.com", "token", true)
    }
    @Test(expected = IllegalArgumentException::class) fun refusesEmbeddedCredentials() {
        ServerEndpoint.parse("https://user:password@example.com", "token")
    }
    @Test(expected = IllegalArgumentException::class) fun refusesQueryInBaseUrl() {
        ServerEndpoint.parse("https://example.com?secret=token", "token")
    }
    @Test(expected = IllegalArgumentException::class) fun refusesHeaderInjection() {
        ServerEndpoint.parse("https://example.com", "token\r\nOther: secret")
    }
}
