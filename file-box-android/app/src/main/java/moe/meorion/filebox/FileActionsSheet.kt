package moe.meorion.filebox

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Long press keeps download/delete available for formats opened by another app. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileActionsSheet(entry: FileEntry, source: String, busy: Boolean, onDismiss: () -> Unit,
    onOpen: () -> Unit, onDownload: () -> Unit, onDelete: (() -> Unit)?) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(entry.name, style = MaterialTheme.typography.titleMedium)
            Caption(entry.metadata(source))
            TextButton(onClick = onOpen, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("打开文件") }
            TextButton(onClick = onDownload, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("下载") }
            if (onDelete != null) TextButton(onClick = onDelete, enabled = !busy,
                modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("删除") }
        }
    }
}
