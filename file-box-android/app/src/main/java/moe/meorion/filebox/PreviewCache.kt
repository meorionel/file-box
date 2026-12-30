package moe.meorion.filebox

import java.io.File

/** Camera attachments and unsent text drafts share this directory and must be retained. */
internal fun clearPreviewCache(cacheDirectory: File) {
    val previews = File(cacheDirectory, "previews")
    if (!previews.exists()) return
    val files = checkNotNull(previews.listFiles()) { "无法读取预览缓存，请重试" }
    files.filter { it.isFile && it.extension == "download" &&
        (it.name.startsWith("server-") || it.name.startsWith("filebox-")) }.forEach {
        check(it.delete() || !it.exists()) { "部分预览缓存清理失败，请重试" }
    }
}
