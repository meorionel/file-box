package moe.meorion.filebox

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.meorion.filebox.ui.theme.Rose

internal enum class DesignIcon(@param:DrawableRes val resource: Int) {
    Menu(R.drawable.design_menu), Attach(R.drawable.design_attach), Send(R.drawable.design_send),
    Pdf(R.drawable.design_pdf), Zip(R.drawable.design_zip), Jpg(R.drawable.design_jpg),
    Avatar(R.drawable.design_avatar), Album(R.drawable.design_album), Device(R.drawable.design_device), Settings(R.drawable.design_settings),
    Back(R.drawable.design_back), Trash(R.drawable.design_trash), Server(R.drawable.design_server),
    Edit(R.drawable.design_edit), AddServer(R.drawable.design_add_server), Close(R.drawable.design_close),
    BackLight(R.drawable.design_back_light), DownloadLight(R.drawable.design_download_light), Copy(R.drawable.design_copy)
}

@Composable
internal fun DesignSymbol(icon: DesignIcon, modifier: Modifier = Modifier) {
    Image(painterResource(icon.resource), null, modifier)
}

@Composable
internal fun DesignAction(icon: DesignIcon, label: String, enabled: Boolean = true,
    size: androidx.compose.ui.unit.Dp = 20.dp, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }.alpha(if (enabled) 1f else .35f), Alignment.Center) {
        DesignSymbol(icon, Modifier.size(size))
    }
}

@Composable
internal fun ConfirmButton(label: String = "确认", enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().height(51.dp), enabled = enabled,
        shape = RoundedCornerShape(24.dp), colors = ButtonDefaults.buttonColors(containerColor = Rose, contentColor = Color.White)) {
        Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp))
    }
}

@Composable
internal fun SheetHeading(title: String, onClose: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(58.dp)) {
        Text(title, Modifier.align(Alignment.Center), style = MaterialTheme.typography.titleLarge.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal))
        Box(Modifier.align(Alignment.CenterEnd)) { DesignAction(DesignIcon.Close, "关闭", size = 32.dp, onClick = onClose) }
    }
}
