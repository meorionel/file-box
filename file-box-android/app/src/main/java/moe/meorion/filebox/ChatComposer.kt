package moe.meorion.filebox

import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.shadow
import moe.meorion.filebox.ui.theme.Titanium
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun ChatComposer(busy: Boolean, active: Boolean,
    onSend: (String, List<Uri>, (Boolean, Uri?) -> Unit) -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var draft by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var attachments by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var selected by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun add(uris: List<Uri>) {
        val values = uris.map { it.toString() }
        attachments = (attachments + values).distinct()
        selected = (selected + values).distinct()
        expanded = true
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { add(it) }
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { add(it) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) cameraUri?.let { add(listOf(Uri.parse(it))) } else cameraPath?.let { File(it).delete() }
        cameraUri = null; cameraPath = null
    }
    LaunchedEffect(active) { if (!active) focus.clearFocus() }
    BackHandler(active && expanded && !busy) { expanded = false }
    Column(Modifier.fillMaxWidth().testTag("chat-composer").padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.fillMaxWidth().heightIn(min = 100.dp)
            .shadow(3.dp, RoundedCornerShape(24.dp), ambientColor = Color(0x1F0F1726), spotColor = Color(0x1F0F1726))
            .background(Color.White, RoundedCornerShape(24.dp))
            .border(1.dp, Color(0x339CA3AF), RoundedCornerShape(24.dp))
            .padding(start = 14.dp, end = 4.dp, top = 14.dp, bottom = 2.dp)) {
            BasicTextField(value = draft, onValueChange = { draft = it }, enabled = !busy,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                minLines = 2, maxLines = 4,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "消息内容" },
                decorationBox = { field -> Box {
                    if (draft.isEmpty()) Text("发送文本或发送文件…", color = Color(0xFF9CA3AF), style = MaterialTheme.typography.bodyLarge)
                    field()
                } })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy((-14).dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (selected.isNotEmpty()) Caption("已选 ${selected.size} 个文件")
                Spacer(Modifier.weight(1f))
                DesignAction(DesignIcon.Attach, if (expanded) "收起附件" else "添加附件", !busy, size = 18.dp) {
                    focus.clearFocus(); expanded = !expanded
                }
                DesignAction(DesignIcon.Send, "发送", !busy && (draft.isNotBlank() || selected.isNotEmpty()), size = 18.dp) {
                    focus.clearFocus()
                    onSend(draft, selected.map(Uri::parse)) { textSent, fileSent ->
                        if (textSent) draft = ""
                        fileSent?.toString()?.let { sent -> attachments = attachments - sent; selected = selected - sent }
                        if (draft.isBlank() && selected.isEmpty()) { attachments = emptyList(); expanded = false }
                    }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        AnimatedVisibility(expanded) {
            Column(Modifier.testTag("attachment-panel"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (attachments.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(attachments, key = { it }) { value ->
                        AttachmentThumbnail(Uri.parse(value), value in selected, !busy) {
                            selected = if (value in selected) selected - value else selected + value
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AttachmentOption(null, "拍照", !busy, Modifier.weight(1f)) {
                        runCatching {
                            val folder = File(context.cacheDir, "previews").apply { mkdirs() }
                            val source = File.createTempFile("camera-", ".jpg", folder)
                            cameraPath = source.absolutePath
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", source)
                            cameraUri = uri.toString(); camera.launch(uri)
                        }.onFailure { cameraPath?.let { File(it).delete() }; cameraPath = null; cameraUri = null; error = "无法启动相机，请检查是否安装相机应用" }
                    }
                    AttachmentOption(DesignIcon.Album, "相册", !busy, Modifier.weight(1f)) {
                        photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    AttachmentOption(DesignIcon.Attach, "文件", !busy, Modifier.weight(1f)) { files.launch(arrayOf("*/*")) }
                }
            }
        }
    }
}

@Composable
private fun AttachmentOption(icon: DesignIcon?, label: String, enabled: Boolean,
    modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.height(80.dp).background(Color(0x1A9CA3AF), RoundedCornerShape(24.dp))
        .clickable(enabled = enabled, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        if (icon != null) DesignSymbol(icon, Modifier.size(18.dp))
        else Box(Modifier.size(18.dp)) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.design_camera_outline), null,
                Modifier.align(Alignment.Center).size(15.dp, 13.5.dp))
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.design_camera_lens), null,
                Modifier.align(Alignment.Center).offset(y = .75.dp).size(6.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun AttachmentThumbnail(uri: Uri, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val preview by produceState<Pair<android.graphics.Bitmap?, String>?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            var name = "文件"
            runCatching { context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0) ?: name
            } }
            val bitmap = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val options = BitmapFactory.Options().apply { inSampleSize = (maxOf(bounds.outWidth, bounds.outHeight) / 160).coerceAtLeast(1) }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            }.getOrNull()
            bitmap to name
        }
    }
    Surface(onClick = onClick, enabled = enabled, shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.size(80.dp).semantics { contentDescription = "${if (selected) "取消选择" else "选择"} ${preview?.second ?: "文件"}" }) {
        Box {
            val bitmap = preview?.first
            if (bitmap != null) Image(bitmap.asImageBitmap(), preview?.second, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Box(Modifier.fillMaxSize().padding(8.dp), Alignment.Center) {
                Text(preview?.second ?: "读取中…", style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
            Checkbox(selected, null, Modifier.align(Alignment.TopEnd).size(32.dp), enabled = enabled)
        }
    }
}
