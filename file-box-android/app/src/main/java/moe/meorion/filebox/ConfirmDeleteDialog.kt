package moe.meorion.filebox

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import moe.meorion.filebox.ui.theme.*
import moe.meorion.filebox.ui.theme.Typography

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ConfirmDeleteDialog(
    entry: FileEntry,
    source: String,
    description: String,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            FileTile(entry, large = true)
            Spacer(Modifier.height(14.dp))
            Text(entry.name, style = Typography.titleMedium, textAlign = TextAlign.Center)
            Caption(entry.metadata(source))
            Spacer(Modifier.height(26.dp))
            Text(description, style = Typography.bodyMedium, color = Titanium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(18.dp))
            OutlinedButton(onClick = onConfirm, enabled = enabled,
                colors = ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.surface, contentColor = Ember),
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp)) { Text("确认删除") }
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    }
}
