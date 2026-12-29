package moe.meorion.filebox

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.format.Formatter
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.meorion.filebox.ui.theme.Ember
import java.io.File

private sealed interface PreviewContent {
    data object Loading : PreviewContent
    data class Text(val content: String) : PreviewContent
    data class Image(val bitmap: Bitmap) : PreviewContent
    data class Error(val message: String) : PreviewContent
}

@Composable
internal fun FilePreviewScreen(entry: FileEntry, source: File, temporary: Boolean, busy: Boolean,
    onBack: () -> Unit, onDownload: () -> Unit, onDelete: (() -> Unit)?) {
    val context = LocalContext.current
    var externalError by remember { mutableStateOf<String?>(null) }
    val image = previewKind(entry) == PreviewKind.Image
    PreviewSystemBars(image)
    val content by produceState<PreviewContent>(PreviewContent.Loading, source) {
        value = withContext(Dispatchers.IO) {
            try {
                if (!image) {
                    require(source.length() <= 2_000_000) { "文本超过 2 MB，请下载后查看" }
                    val bytes = source.inputStream().use { it.readBytes() }
                    val text = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
                    require('\u0000' !in text) { "此文件不是可预览的文本" }
                    PreviewContent.Text(text)
                } else {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(source.absolutePath, bounds)
                    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "无法读取此图片，请使用其他应用打开" }
                    var sample = 1
                    while (bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096 ||
                        (bounds.outWidth.toLong() / sample) * (bounds.outHeight / sample) > 8_000_000) sample *= 2
                    val bitmap = if (android.os.Build.VERSION.SDK_INT >= 28) {
                        android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(source)) { decoder, _, _ ->
                            decoder.setTargetSampleSize(sample)
                            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
                        }
                    } else {
                        val decoded = requireNotNull(BitmapFactory.decodeFile(source.absolutePath,
                            BitmapFactory.Options().apply { inSampleSize = sample })) { "图片解码失败" }
                        val orientation = android.media.ExifInterface(source.absolutePath).getAttributeInt(
                            android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
                        val matrix = android.graphics.Matrix().apply {
                            when (orientation) {
                                2 -> setScale(-1f, 1f)
                                3 -> setRotate(180f)
                                4 -> setScale(1f, -1f)
                                5 -> { setRotate(90f); postScale(-1f, 1f) }
                                6 -> setRotate(90f)
                                7 -> { setRotate(-90f); postScale(-1f, 1f) }
                                8 -> setRotate(-90f)
                            }
                        }
                        if (matrix.isIdentity) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                    }
                    PreviewContent.Image(bitmap)
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { PreviewContent.Error(e.message ?: "预览失败") }
        }
    }
    DisposableEffect(source) { onDispose { if (temporary) source.delete() } }
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().background(if (image) Color(0xFF1E2733) else MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.fillMaxSize()
            .background(if (image) Color(0xFF1E2733) else MaterialTheme.colorScheme.background)
            .padding(top = if (image) 0.dp else 56.dp)) {
            when (val result = content) {
                PreviewContent.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is PreviewContent.Text -> SelectionContainer {
                    Text(result.content, Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = if (entry.name.substringAfterLast('.').lowercase() in listOf("txt", "md", "log")) FontFamily.Default else FontFamily.Monospace)
                }
                is PreviewContent.Image -> Image(result.bitmap.asImageBitmap(), entry.name,
                    Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                is PreviewContent.Error -> Column(Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(result.message, color = if (image) Color.White else MaterialTheme.colorScheme.onSurface)
                    externalError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    OutlinedButton(onClick = { runCatching { openExternalFile(context, entry, source) }.onFailure { externalError = it.message } }) { Text("选择其他应用打开") }
                }
            }
        }
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 10.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically) {
            DesignAction(if (image) DesignIcon.BackLight else DesignIcon.Back, "返回", !busy, size = 32.dp, onClick = onBack)
            Spacer(Modifier.weight(1f))
            if (!image) DesignAction(DesignIcon.Copy, "复制文本", !busy && content is PreviewContent.Text, size = 32.dp) {
                val text = (content as? PreviewContent.Text)?.content
                if (text != null) (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText(entry.name, text))
            }
            else DesignAction(DesignIcon.DownloadLight, "下载", !busy, size = 32.dp, onClick = onDownload)
        }
        if (image) Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(entry.name, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(Formatter.formatFileSize(context, entry.size), color = Color.White, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp))
        }
        }
    }
}
