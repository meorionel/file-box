package moe.meorion.filebox

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

internal data class ServerFile(val entry: FileEntry, val uploadedAt: String)
internal data class ServerCatalog(val files: List<ServerFile>, val maxUploadBytes: Long)

/** HTTP/HTTPS transport. Authentication stays in headers and redirects are never followed. */
internal class ServerClient(private val endpoint: ServerEndpoint) {
    private fun connection(path: String, method: String = "GET") =
        (URL(endpoint.url + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 60_000
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer ${endpoint.token}")
            setRequestProperty("Accept", "application/json")
        }

    private fun checked(connection: HttpURLConnection) {
        val code = connection.responseCode
        if (code in 200..299) return
        val detail = runCatching {
            connection.errorStream?.use { JSONObject(readText(it)).optString("error") }
        }.getOrNull().orEmpty()
        error(when (code) {
            401, 403 -> "访问令牌错误或没有权限"
            in 300..399 -> "服务端返回重定向，请填写最终的服务端地址"
            413 -> "文件超过服务端大小限制"
            else -> detail.ifBlank { "服务端请求失败（HTTP $code）" }
        })
    }

    private fun readText(input: InputStream): String {
        val bytes = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(bytes.size() + count <= 2 * 1024 * 1024) { "服务端响应过大" }
            bytes.write(buffer, 0, count)
        }
        return bytes.toString("UTF-8")
    }

    private fun entry(json: JSONObject): FileEntry = FileEntry(
        json.getString("id"), json.getString("name"), json.getLong("size"), json.getString("mime"),
    ).also {
        require(it.id.matches(Regex("[a-zA-Z0-9-]{1,80}")) && it.size >= 0 &&
            it.name.length <= 1024 && it.mime.length <= 255) { "无效的服务端文件信息" }
    }

    fun list(): ServerCatalog {
        val files = linkedMapOf<String, ServerFile>()
        var cursor: String? = null
        val cursors = mutableSetOf<String>()
        var maxUpload = 100_000_000L
        do {
            val path = "/api/files" + (cursor?.let { "?cursor=${encode(it)}" } ?: "")
            val connection = connection(path)
            val page = try {
                checked(connection)
                connection.inputStream.use { JSONObject(readText(it)) }
            } finally { connection.disconnect() }
            maxUpload = page.getLong("maxUploadBytes")
            require(maxUpload in 1..100_000_000L) { "服务端上传限制无效" }
            val array = page.getJSONArray("files")
            for (index in 0 until array.length()) {
                val json = array.getJSONObject(index)
                val entry = entry(json)
                files[entry.id] = ServerFile(entry, json.getString("uploadedAt"))
            }
            require(files.size <= 10_000) { "服务端文件过多，暂时无法完整显示" }
            cursor = if (page.isNull("cursor")) null else page.getString("cursor")
            if (cursor != null) require(cursor.length <= 4096 && cursors.add(cursor)) { "服务端分页异常" }
        } while (cursor != null)
        return ServerCatalog(files.values.sortedByDescending { it.uploadedAt }, maxUpload)
    }

    fun upload(source: File, name: String, mime: String, maxBytes: Long): ServerFile {
        require(source.length() <= maxBytes) { "文件超过服务端大小限制" }
        val connection = connection("/api/files?name=${encode(name)}", "POST")
        try {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", mime)
            connection.setFixedLengthStreamingMode(source.length())
            connection.outputStream.use { output -> source.inputStream().use { it.copyTo(output) } }
            checked(connection)
            return connection.inputStream.use {
                val json = JSONObject(readText(it))
                ServerFile(entry(json), json.getString("uploadedAt"))
            }
        } finally { connection.disconnect() }
    }

    fun delete(file: ServerFile) {
        val connection = connection("/api/files/${encode(file.entry.id)}", "DELETE")
        try { checked(connection) } finally { connection.disconnect() }
    }

    fun download(file: ServerFile, target: File) {
        val connection = connection("/api/files/${encode(file.entry.id)}")
        try {
            checked(connection)
            val length = connection.getHeaderFieldLong("Content-Length", -1)
            require(length < 0 || length == file.entry.size) { "服务端文件大小不一致，请刷新列表" }
            connection.inputStream.use { input ->
                target.outputStream().use { WireProtocol.copyExactly(input, it, file.entry.size) }
            }
        } finally { connection.disconnect() }
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
}
