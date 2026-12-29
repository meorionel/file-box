package moe.meorion.filebox

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import moe.meorion.filebox.ui.theme.FileboxTheme

private val examples = listOf(
    FileEntry("1", "旅行计划.pdf", 2_400_000, "application/pdf"),
    FileEntry("2", "项目素材.zip", 18_600_000, "application/zip"),
    FileEntry("3", "海边日落.jpg", 4_800_000, "image/jpeg"),
)

@Composable
private fun SampleFeed(remote: Boolean, count: Int = 3) {
    FileboxTheme {
        FilePager(if (remote) 1 else 0) { page, _, actions ->
            FileFeed(page == 1, "4 台设备 $count 个文件", false, actions, onSend = { _, _, sent -> sent(true, null) }) {
                items(count) { index ->
                    ChatFile(examples[index % examples.size], listOf("iPhone 16 Pro", "MacBook Air M3", "Xiaomi 15")[index % 3], index % 3 == 1, false) {}
                }
            }
        }
    }
}

@Preview(name = "局域网聊天", widthDp = 402, heightDp = 874)
@Composable private fun LocalPreview() = SampleFeed(false)

@Preview(name = "远程聊天", widthDp = 402, heightDp = 874)
@Composable private fun RemotePreview() = SampleFeed(true)

@Preview(name = "窄屏长列表", widthDp = 320, heightDp = 680)
@Composable private fun NarrowPreview() = SampleFeed(true, count = 10)
