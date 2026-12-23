package moe.meorion.filebox

import java.net.URI

internal data class ServerEndpoint(val url: String, val token: String) {
    val eventsUrl: String get() = url.replaceFirst(Regex("^http"), "ws") + "/api/events"

    companion object {
        fun parse(address: String, token: String, allowHttp: Boolean = false): ServerEndpoint {
            val uri = try { URI(address.trim()) } catch (_: Exception) { error("请输入有效的服务端地址") }
            require(uri.scheme == "https" || (allowHttp && uri.scheme == "http")) {
                if (allowHttp) "请输入 HTTP 或 HTTPS 地址，例如 http://192.168.1.100:8787"
                else "请输入 HTTPS 地址，例如 https://file-box.example.workers.dev"
            }
            require(!uri.host.isNullOrBlank() && uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null) {
                "服务端地址不能包含账号、查询参数或片段"
            }
            require(uri.port == -1 || uri.port in 1..65535) { "服务端端口无效" }
            require(token.isNotBlank() && token.length <= 4096 && token.all { it.code in 33..126 }) { "请输入有效的访问令牌" }
            return ServerEndpoint(uri.toASCIIString().trimEnd('/'), token)
        }
    }
}
