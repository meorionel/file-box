package moe.meorion.filebox

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import moe.meorion.filebox.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkspaceSettings(model: ServerViewModel, repository: FileRepository, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val servers by model.profiles.collectAsStateWithLifecycle()
    ServerSettingsContent(servers, state.busy, state.message, model::saveProfile, model::removeProfile, onBack,
        clearingCache = state.clearingCache, onClearCache = { model.clearCache(repository) }, onMessageConsumed = model::clearMessage)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServerSettingsContent(servers: List<ServerProfile>, busy: Boolean, message: String?,
    onSave: (ServerProfile) -> Unit, onRemove: (ServerProfile) -> Unit, onBack: () -> Unit,
    clearingCache: Boolean = false, onClearCache: (() -> Unit)? = null, onMessageConsumed: (String) -> Unit = {}) {
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val consumeMessage by rememberUpdatedState(onMessageConsumed)
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message, withDismissAction = true)
            consumeMessage(message)
        }
    }
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().background(Air).safeDrawingPadding().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(76.dp).padding(horizontal = 10.dp)) {
                Box(Modifier.align(Alignment.CenterStart)) { DesignAction(DesignIcon.Back, "返回", size = 32.dp, onClick = onBack) }
                Text("设置", Modifier.align(Alignment.Center), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp))
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Text("服务器", Modifier.padding(start = 17.dp, top = 7.dp, bottom = 3.dp), color = Color(0xFF737373), style = MaterialTheme.typography.bodySmall)
                Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(24.dp)).padding(vertical = 12.dp)) {
                    servers.forEach { server ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(start = 17.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            DesignSymbol(DesignIcon.Server, Modifier.size(24.dp))
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(server.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(server.url, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy((-14).dp)) {
                                DesignAction(DesignIcon.Edit, "编辑 ${server.name}", !busy) { editingId = server.id; editing = true }
                                DesignAction(DesignIcon.Trash, "删除 ${server.name}", !busy) { deletingId = server.id }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().height(62.dp).clickable(enabled = !busy) { editingId = null; editing = true }
                        .padding(start = 53.dp, end = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("添加新的服务器", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        DesignSymbol(DesignIcon.AddServer, Modifier.size(20.dp))
                    }
                }
                if (onClearCache != null) {
                    Text("存储", Modifier.padding(start = 17.dp, top = 24.dp, bottom = 8.dp),
                        color = Color(0xFF737373), style = MaterialTheme.typography.bodySmall)
                    Row(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(24.dp))
                        .clickable(enabled = !busy && !clearingCache) { confirmClear = true }
                        .padding(horizontal = 17.dp, vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(if (clearingCache) "正在清理…" else "清空缓存", style = MaterialTheme.typography.bodyLarge)
                            Text("清理预览副本，保留文件列表", style = MaterialTheme.typography.bodySmall, color = Titanium)
                        }
                        if (clearingCache) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        else DesignSymbol(DesignIcon.Trash, Modifier.size(24.dp))
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(20.dp)) {
            Snackbar(it, shape = RoundedCornerShape(16.dp))
        }
    }
    if (confirmClear) {
        ModalBottomSheet(onDismissRequest = { confirmClear = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), containerColor = Color.White,
            scrimColor = Color.Black.copy(alpha = .3f), dragHandle = null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 17.dp)) {
                SheetHeading("清空缓存") { confirmClear = false }
                Text("清理后，远端文件需要重新联网预览。本机共享文件、文件列表和已下载文件会保留。",
                    Modifier.padding(vertical = 20.dp), style = MaterialTheme.typography.bodyLarge)
                ConfirmButton(enabled = !busy && !clearingCache) { confirmClear = false; onClearCache?.invoke() }
            }
        }
    }
    if (editing) ServerEditor(servers.find { it.id == editingId }, onDismiss = { editing = false }) { profile ->
        onSave(profile)
        editing = false
    }
    servers.find { it.id == deletingId }?.let { profile ->
        ModalBottomSheet(onDismissRequest = { deletingId = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), containerColor = Color.White,
            scrimColor = Color.Black.copy(alpha = .3f), dragHandle = null) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 17.dp)) {
                SheetHeading("删除服务器") { deletingId = null }
                Text("是否删除 ${profile.name} ？", Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp, bottom = 25.dp),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp))
                ConfirmButton(enabled = !busy) { onRemove(profile); deletingId = null }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServerEditor(profile: ServerProfile?, onDismiss: () -> Unit, onSave: (ServerProfile) -> Unit) {
    var name by rememberSaveable(profile?.id) { mutableStateOf(profile?.name.orEmpty()) }
    var address by rememberSaveable(profile?.id) { mutableStateOf(profile?.url.orEmpty()) }
    var token by rememberSaveable(profile?.id) { mutableStateOf(profile?.token.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), containerColor = Color.White,
        scrimColor = Color.Black.copy(alpha = .3f), dragHandle = null) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp).padding(bottom = 17.dp)) {
            SheetHeading(if (profile == null) "添加服务器" else "编辑服务器", onDismiss)
            Spacer(Modifier.height(20.dp))
            ServerField("名称", name, { name = it })
            ServerField("地址", address, { address = it }, keyboardType = KeyboardType.Uri)
            ServerField("密码", token, { token = it }, password = true)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(16.dp))
            ConfirmButton(enabled = name.isNotBlank() && address.isNotBlank()) {
                runCatching { onSave(ServerProfile(profile?.id ?: java.util.UUID.randomUUID().toString(), name, address, token)) }
                    .onFailure { error = it.message ?: "请检查服务器信息" }
            }
        }
    }
}

@Composable
private fun ServerField(label: String, value: String, onChange: (String) -> Unit, password: Boolean = false, keyboardType: KeyboardType = KeyboardType.Text) {
    Text(label, Modifier.padding(start = 23.dp), color = Color(0xFF737373), style = MaterialTheme.typography.bodySmall)
    Box(Modifier.fillMaxWidth().height(51.dp).border(1.dp, Color(0x669CA3AF), RoundedCornerShape(24.dp)).padding(horizontal = 23.dp), Alignment.CenterStart) {
        BasicTextField(value, onChange, Modifier.fillMaxWidth().semantics { contentDescription = label }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink, fontSize = 16.sp),
            keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType),
            visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None)
    }
    Spacer(Modifier.height(5.dp))
}
