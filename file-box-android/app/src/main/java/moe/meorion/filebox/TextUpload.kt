package moe.meorion.filebox

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal fun textUploadName(value: String): String {
    val name = value.trim()
    require(name.isNotEmpty() && name.length <= 512 && name != "." && name != ".." &&
        name.none { it == '/' || it == '\\' || it.isISOControl() }) { "请输入有效的文件名" }
    val filename = if ('.' in name) name else "$name.txt"
    require(filename.length <= 512) { "文件名过长" }
    return filename
}

/** Reuse the existing URI upload paths; the draft staging file is always removed. */
internal suspend fun withTextUpload(context: Context, name: String, content: String, upload: suspend (Uri) -> Unit) =
    withContext(Dispatchers.IO) {
        val filename = textUploadName(name)
        val directory = File(context.cacheDir, "previews").apply { mkdirs() }
        val source = File.createTempFile("text-upload-", ".txt", directory)
        try {
            source.writeText(content, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", source, filename)
            upload(uri)
        } finally { source.delete() }
    }
