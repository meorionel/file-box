package moe.meorion.filebox

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import moe.meorion.filebox.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UploadSheet(onDismiss: () -> Unit, onFile: () -> Unit, onText: (String, String) -> Unit) {
    var textMode by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("未命名.txt") }
    var content by rememberSaveable { mutableStateOf("") }
    val validName = runCatching { textUploadName(name) }.isSuccess

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = Air,
        scrimColor = Ink.copy(alpha = .24f),
        dragHandle = {
            Box(Modifier.padding(top = 12.dp, bottom = 20.dp).size(32.dp, 3.dp)
                .background(Titanium.copy(alpha = .35f), RoundedCornerShape(2.dp)))
        },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
            .navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (!textMode) {
                Box(Modifier.size(88.dp),
                    contentAlignment = Alignment.Center) {
                    Symbol(Glyph.Upload, Modifier.size(48.dp), stroke = 1.7f)
                }
                Spacer(Modifier.height(28.dp))
                UploadOption("上传文本") { textMode = true }
                Spacer(Modifier.height(12.dp))
                UploadOption("上传文件", onFile)
            } else {
                Text("上传文本", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(20.dp))
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text("文件名") },
                    isError = !validName, shape = RoundedCornerShape(16.dp),
                    supportingText = if (!validName) ({ Text("请输入有效文件名，不能包含路径或控制字符") }) else null)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(content, { content = it }, Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 320.dp),
                    minLines = 6, label = { Text("文本内容") }, shape = RoundedCornerShape(20.dp))
                Spacer(Modifier.height(20.dp))
                Button(onClick = { onText(textUploadName(name), content) }, enabled = validName && content.isNotBlank(),
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text("上传文本") }
                TextButton(onClick = { textMode = false }, shape = CircleShape) { Text("返回") }
            }
        }
    }
}

@Composable
private fun UploadOption(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = CircleShape, border = BorderStroke(1.dp, Ink.copy(alpha = .1f)),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White.copy(alpha = .9f), contentColor = Ink)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}
