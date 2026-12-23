package moe.meorion.filebox

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import moe.meorion.filebox.ui.theme.FileboxTheme

private val examples = listOf(
    FileEntry("1", "海边日落.jpg", 3_820_000, "image/jpeg"),
    FileEntry("2", "旅行计划.pdf", 842_000, "application/pdf"),
    FileEntry("3", "现场录音.m4a", 16_500_000, "audio/mp4"),
)

@Composable
private fun SampleFeed(remote: Boolean, deleting: Boolean = false, count: Int = 3) {
    FileboxTheme {
        FilePager(if (remote) 1 else 0) { page, _, actions ->
            val remote = page == 1
            val status = if (remote) "实时同步中" else "当前局域网 2 台设备"
            FileFeed(remote, "$status · $count 个文件", false, actions, {},
                onSettings = if (remote) ({}) else null) {
                items(count) { index ->
                    val peer = !remote && index == 1
                    val source = if (remote) "远程" else if (peer) "局域网设备" else "本机"
                    FileCard(examples[index % examples.size], source, false, {}, if (peer) null else ({}), {})
                }
            }
        }
        if (deleting) {
            ConfirmDeleteDialog(examples[1], "远程", "将永久删除远程文件，所有在线设备都会同步此更改。", true, {}, {})
        }
    }
}

@Preview(name = "局域网", widthDp = 402, heightDp = 874)
@Composable private fun LocalPreview() = SampleFeed(false)

@Preview(name = "远程", widthDp = 402, heightDp = 874)
@Composable private fun RemotePreview() = SampleFeed(true)

@Preview(name = "删除文件", widthDp = 402, heightDp = 874)
@Composable private fun DeletePreview() = SampleFeed(true, deleting = true)

@Preview(name = "窄屏长列表", widthDp = 320, heightDp = 680)
@Composable private fun NarrowPreview() = SampleFeed(true, count = 10)

// Original five-second choreography, isolated from file navigation.
@Preview(name = "液态玻璃 · 交互预览", widthDp = 402, heightDp = 150)
@Composable
private fun MotionPreview() {
    val motion = androidx.compose.runtime.remember { TabMotion(count = 4) }
    val backdrop = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val demo = androidx.compose.runtime.remember {
        var time = 0.0
        var next = 0
        val cues = doubleArrayOf(.25, .38, .86, 1.7, 1.88, 3.02, 3.72, 3.86, 4.42)
        val advance: (Double) -> Unit = step@{ dt ->
            val previous = motion.idle
            motion.idle = if (motion.touching) 0.0 else previous + dt
            if (motion.idle < 2.2) return@step
            if (previous < 2.2) {
                time = 0.0
                next = 0
                motion.selected = 0
                motion.head.target = 0.0
                motion.lift.target = 0.0
                motion.glide = -1.0
            }
            time += dt
            while (next < cues.size && time >= cues[next]) {
                when (next++) {
                    0, 3, 6 -> motion.press()
                    2, 5, 8 -> motion.release()
                    1 -> { motion.selected = 1; motion.head.target = 1.0 }
                    4 -> { motion.selected = 3; motion.glide = 0.0 }
                    7 -> { motion.selected = 0; motion.head.target = 0.0 }
                }
            }
            if (time >= 5) { time -= 5; next = 0 }
        }
        advance
    }
    FileboxTheme {
        FloatingTabBar(motion, listOf("一", "二", "三", "四"), false, backdrop, {}, {}, demo = demo)
    }
}
