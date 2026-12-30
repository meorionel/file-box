package moe.meorion.filebox

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext

internal const val DOWNLOAD_SUCCESS = "已保存到 Download/filebox"

/** Modern Android needs no storage permission to create our own downloads. */
@Composable
internal fun rememberDownloadAction(actions: FeedActions): (() -> Unit) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pending
        pending = null
        if (granted) action?.invoke() else scope.launch {
            actions.snackbar.currentSnackbarData?.dismiss()
            actions.snackbar.showSnackbar("需要存储权限才能保存到 Download/filebox", withDismissAction = true)
        }
    }
    return { action ->
        if (Build.VERSION.SDK_INT >= 29 || ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED)
            action()
        else if (pending == null) {
            pending = action
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
}

internal suspend fun saveToDownloads(context: Context, entry: FileEntry, source: File): Uri = withContext(Dispatchers.IO) {
    check(source.isFile && source.length() == entry.size) { "文件不完整，无法保存" }
    val name = downloadFileName(entry.name)
    if (Build.VERSION.SDK_INT >= 29) saveMediaDownload(context, entry, name, source)
    else saveLegacyDownload(context, entry, name, source)
}

@RequiresApi(29)
private suspend fun saveMediaDownload(context: Context, entry: FileEntry, name: String, source: File): Uri {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, entry.mime.ifBlank { "application/octet-stream" })
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/filebox/")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        ?: error("无法创建下载文件，请检查存储空间")
    try {
        resolver.openOutputStream(uri, "w")?.use { output ->
            source.inputStream().use { check(it.copyTo(output) == entry.size) { "文件不完整，无法保存" } }
        } ?: error("无法写入下载文件")
        coroutineContext.ensureActive()
        check(resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) == 1) {
            "无法完成文件保存"
        }
        return uri
    } catch (e: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        throw e
    }
}

@Suppress("DEPRECATION")
private suspend fun saveLegacyDownload(context: Context, entry: FileEntry, name: String, source: File): Uri {
    check(ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
        "需要存储权限才能保存到 Download/filebox"
    }
    val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "filebox")
    folder.mkdirs()
    check(folder.isDirectory) { "无法创建 Download/filebox，请检查存储空间" }
    val pending = File.createTempFile(".filebox-", ".part", folder)
    var target: File? = null
    try {
        FileOutputStream(pending).use { output ->
            source.inputStream().use { check(it.copyTo(output) == entry.size) { "文件不完整，无法保存" } }
            output.fd.sync()
        }
        coroutineContext.ensureActive()
        var suffix = 0
        while (true) {
            val candidate = File(folder, numberedDownloadName(name, suffix++))
            if (candidate.createNewFile()) { target = candidate; break }
        }
        check(pending.renameTo(target)) { "无法保存下载文件" }
    } catch (e: Exception) {
        target?.delete()
        throw e
    } finally { pending.delete() }
    val saved = requireNotNull(target)
    MediaScannerConnection.scanFile(context, arrayOf(saved.absolutePath), arrayOf(entry.mime), null)
    return Uri.fromFile(saved)
}

internal fun downloadFileName(name: String): String {
    val clean = name.replace(Regex("[\\\\/\\x00-\\x1f\\x7f]"), "_").trim()
        .takeUnless { it.isBlank() || it == "." || it == ".." } ?: "file"
    val extension = clean.substringAfterLast('.', "").takeIf { it.toByteArray(Charsets.UTF_8).size in 1..32 }
    val ending = extension?.let { ".$it" }.orEmpty()
    var stem = if (extension == null) clean else clean.dropLast(ending.length)
    while ((stem + ending).toByteArray(Charsets.UTF_8).size > 220) {
        stem = stem.substring(0, stem.offsetByCodePoints(stem.length, -1))
    }
    return stem + ending
}

internal fun numberedDownloadName(name: String, number: Int): String {
    if (number == 0) return name
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    return "${name.take(dot)} ($number)${name.substring(dot)}"
}
