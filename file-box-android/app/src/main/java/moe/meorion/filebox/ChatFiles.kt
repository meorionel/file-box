package moe.meorion.filebox

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

internal enum class PreviewKind { Text, Image, External }

internal fun previewKind(entry: FileEntry): PreviewKind {
    val extension = entry.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    val mime = entry.mime.substringBefore(';').lowercase(Locale.ROOT)
    if (mime.startsWith("image/") || extension in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "avif")) return PreviewKind.Image
    if (mime.startsWith("text/") || mime in setOf("application/json", "application/xml", "application/javascript", "application/x-yaml") ||
        extension in setOf("txt", "md", "csv", "json", "log", "xml", "yaml", "yml", "toml", "ini", "js", "jsx", "ts", "tsx", "css", "html", "py", "java", "sh", "sql", "kt", "kts", "go", "rs", "c", "h", "cpp", "vue", "svelte", "conf", "gradle", "properties")) return PreviewKind.Text
    return PreviewKind.External
}

internal fun showChatTime(current: Long, previous: Long?) = current > 0 && (previous == null || previous <= 0 || current - previous > 5 * 60_000)

internal fun serverTimestamp(value: String): Long = sequenceOf("yyyy-MM-dd'T'HH:mm:ss.SSSX", "yyyy-MM-dd'T'HH:mm:ssX")
    .mapNotNull { pattern -> runCatching { SimpleDateFormat(pattern, Locale.US).parse(value)?.time }.getOrNull() }.firstOrNull() ?: 0L

internal fun deviceLabel(name: String): String = name.removePrefix("Filebox-").removePrefix("Web-")
    .replace(Regex("-?[0-9a-f]{8}-[0-9a-f-]{27}$", RegexOption.IGNORE_CASE), "")
    .ifBlank { "局域网设备" }

internal fun openExternalFile(context: Context, entry: FileEntry, source: File) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", source, entry.name)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        val declared = entry.mime.substringBefore(';')
        val inferred = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(entry.name.substringAfterLast('.', "").lowercase(Locale.ROOT))
        setDataAndType(uri, if (declared.isBlank() || declared == "application/octet-stream") inferred ?: "application/octet-stream" else declared)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = ClipData.newRawUri(entry.name, uri)
    }
    try { context.startActivity(Intent.createChooser(intent, "选择应用打开"))
    } catch (_: ActivityNotFoundException) { error("没有可以打开此文件的应用，请先下载或安装支持此格式的应用") }
}
