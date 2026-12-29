package moe.meorion.filebox

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.test.platform.app.InstrumentationRegistry
import moe.meorion.filebox.ui.theme.FileboxTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class ChatUiInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    private fun saveScreenshot(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            File(instrumentation.targetContext.cacheDir, name).outputStream().use {
                screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        } finally { screenshot.recycle() }
    }

    @Test fun designButtonsAndComposerRenderWhite() {
        compose.setContent {
            FileboxTheme {
                FileFeed(false, "1 台设备", false, remember { FeedActions() }, onSend = { _, _, _ -> }) {
                    item { EmptyFiles("暂无文件", "白色材质检查") }
                }
            }
        }
        compose.waitForIdle()
        val button = compose.onNodeWithContentDescription("添加附件").captureToImage().toPixelMap()
        val buttonFill = button[button.width / 4, button.height / 2]
        assertTrue("Button fill should be white: $buttonFill", buttonFill.red > .96f && buttonFill.green > .96f && buttonFill.blue > .96f)
        val composer = compose.onNodeWithTag("chat-composer").captureToImage().toPixelMap()
        val composerFill = composer[(composer.width * .83f).toInt(), (composer.height * .28f).toInt()]
        assertTrue("Composer fill should be white: $composerFill", composerFill.red > .96f && composerFill.green > .96f && composerFill.blue > .96f)
        saveScreenshot("chat-white-controls.png")
    }

    @Test fun canvasLayoutAndSidebarServerNavigation() {
        val profiles = listOf(
            ServerProfile("worker", "Cloudflare Worker", "https://worker.example.com", ""),
            ServerProfile("vps", "VPS", "https://vps.example.com", ""),
        )
        var selected by mutableStateOf<String?>(null)
        compose.setContent {
            FileboxTheme {
                FilePager(servers = profiles, selectedServerId = selected,
                    onSelectServer = { selected = it.id }, settingsContent = { androidx.compose.material3.Text("测试设置") }) { page, active, actions ->
                    if (page == (if (selected == null) 0 else 1)) FileFeed(page == 1, "4 台设备 3 个文件", false, actions, active = active, onSend = { _, _, _ -> }) {
                        item { ChatFile(FileEntry("pdf", "旅行计划.pdf", 2_400_000, "application/pdf"), "iPhone 16 Pro", false, false) {} }
                        item { ChatFile(FileEntry("zip", "项目素材.zip", 18_600_000, "application/zip"), "MacBook Air M3", true, false) {} }
                        item { ChatFile(FileEntry("jpg", "海边日落.jpg", 4_800_000, "image/jpeg"), "Xiaomi 15", false, false) {} }
                    }
                }
            }
        }
        compose.onNodeWithText("旅行计划.pdf").assertIsDisplayed()
        saveScreenshot("canvas-home.png")
        compose.onNodeWithContentDescription("添加附件").performClick()
        compose.onNodeWithText("拍照").assertIsDisplayed()
        saveScreenshot("canvas-attachments.png")
        compose.onNodeWithContentDescription("打开侧边栏").performClick()
        compose.onNodeWithText("Cloudflare Worker").assertIsDisplayed()
        saveScreenshot("canvas-sidebar.png")
        compose.onNodeWithText("VPS").performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals("vps", selected) }
        compose.onNodeWithText("VPS").assertIsDisplayed()
        compose.onNodeWithContentDescription("打开侧边栏").performClick()
        compose.onNodeWithContentDescription("设置").performClick()
        compose.onNodeWithText("测试设置").assertIsDisplayed()
    }

    @Test fun serverSettingsEditorAndDeletionFollowCanvas() {
        var profiles by mutableStateOf(listOf(
            ServerProfile("worker", "Cloudflare Worker", "https://filebox.example.com", "token"),
            ServerProfile("vps", "VPS", "https://file.example.com", "token"),
        ))
        compose.setContent {
            FileboxTheme {
                ServerSettingsContent(profiles, false, null,
                    onSave = { updated -> profiles = profiles.filterNot { it.id == updated.id } + updated },
                    onRemove = { removed -> profiles = profiles.filterNot { it.id == removed.id } }, onBack = {})
            }
        }
        compose.onNodeWithText("Cloudflare Worker").assertIsDisplayed()
        saveScreenshot("canvas-settings.png")
        compose.onNodeWithContentDescription("编辑 Cloudflare Worker").performClick()
        compose.onNodeWithContentDescription("名称").assertTextEquals("Cloudflare Worker")
        saveScreenshot("canvas-edit-server.png")
        compose.onNodeWithContentDescription("名称").performTextReplacement("已编辑服务器")
        compose.onNodeWithText("确认").performClick()
        compose.onNodeWithText("已编辑服务器").assertIsDisplayed()
        compose.runOnIdle { assertEquals(2, profiles.size); assertEquals("worker", profiles.last().id) }
        compose.onNodeWithContentDescription("删除 已编辑服务器").performClick()
        compose.onNodeWithText("是否删除 已编辑服务器 ？").assertIsDisplayed()
        saveScreenshot("canvas-delete-server.png")
        compose.onNodeWithContentDescription("关闭").performClick()
        compose.runOnIdle { assertEquals(2, profiles.size) }
        compose.onNodeWithContentDescription("删除 已编辑服务器").performClick()
        compose.onNodeWithText("确认").performClick()
        compose.runOnIdle { assertEquals(listOf("vps"), profiles.map { it.id }) }
        compose.onNodeWithText("添加新的服务器").performClick()
        compose.onNodeWithContentDescription("名称").performTextInput("新服务器")
        compose.onNodeWithContentDescription("地址").performTextInput("https://new.example.com")
        compose.onNodeWithContentDescription("密码").performTextInput("new-token")
        compose.onNodeWithText("确认").performClick()
        compose.runOnIdle { assertEquals("new-token", profiles.last().token); assertEquals(2, profiles.size) }
    }

    @Test fun closingPreviewKeepsTemporaryCopyUntilAnimationCompletes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("chat-transition-", ".txt", context.cacheDir).apply { writeText("动画期间保留预览") }
        var visible by mutableStateOf(true)
        compose.setContent {
            FileboxTheme {
                Box(Modifier.fillMaxSize()) {
                    PageOverlay(if (visible) source else null, key = { it.absolutePath }) {
                        FilePreviewScreen(FileEntry("animated", "动画.txt", it.length(), "text/plain"), it, true, false,
                            onBack = { visible = false }, onDownload = {}, onDelete = null)
                    }
                }
            }
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("动画期间保留预览").fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("返回").performClick()
        compose.mainClock.advanceTimeByFrame()
        assertTrue("Exit animation must retain its source", source.exists())
        compose.mainClock.advanceTimeBy(350)
        compose.waitForIdle()
        assertFalse("Animation completion must release the temporary copy", source.exists())
        compose.mainClock.autoAdvance = true
    }

    @Test fun attachmentPanelResizesHistoryAndKeepsDraft() {
        compose.setContent {
            FileboxTheme {
                FileFeed(false, "2 台设备", false, remember { FeedActions() }, onSend = { _, _, _ -> }) {
                    items(24) { index -> ChatFile(FileEntry("$index", "item$index.txt", 100, "text/plain"), "测试设备", index % 2 == 0, false) {} }
                }
            }
        }
        compose.waitForIdle()
        val history = compose.onNodeWithTag("chat-history").fetchSemanticsNode().boundsInRoot
        saveScreenshot("chat-history.png")
        compose.onNodeWithContentDescription("消息内容").performTextInput("未发送的草稿")
        compose.onNodeWithContentDescription("添加附件").performClick()
        compose.onNodeWithTag("attachment-panel").assertIsDisplayed()
        compose.onNodeWithText("拍照").assertIsDisplayed()
        compose.onNodeWithText("相册").assertIsDisplayed()
        compose.onNodeWithText("文件", useUnmergedTree = true).assertIsDisplayed()
        saveScreenshot("chat-attachments.png")
        val reduced = compose.onNodeWithTag("chat-history").fetchSemanticsNode().boundsInRoot
        val composer = compose.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot
        assertTrue(reduced.height < history.height)
        assertTrue(reduced.bottom <= composer.top + 1)
        compose.onNodeWithContentDescription("收起附件").performClick()
        compose.onNodeWithContentDescription("消息内容").assertTextEquals("未发送的草稿")
    }

    @Test fun draftClearsOnlyAfterSuccessfulSend() {
        var accept by mutableStateOf(false)
        var received = ""
        compose.setContent {
            FileboxTheme {
                FileFeed(false, "1 台设备", false, remember { FeedActions() }, onSend = { text, _, sent ->
                    received = text
                    if (accept) sent(true, null)
                }) { item { EmptyFiles("暂无文件", "发送测试") } }
            }
        }
        compose.onNodeWithContentDescription("消息内容").performTextInput("你好，File Box")
        compose.onNodeWithContentDescription("发送").performClick()
        compose.onNodeWithContentDescription("消息内容").assertTextEquals("你好，File Box")
        compose.runOnIdle { assertEquals("你好，File Box", received); accept = true }
        compose.onNodeWithContentDescription("发送").performClick()
        assertEquals("", compose.onNodeWithContentDescription("消息内容").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test fun textPreviewExposesActionsAndReleasesTemporaryCopy() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("chat-text-", ".txt", context.cacheDir).apply { writeText("代码预览：val answer = 42") }
        var visible by mutableStateOf(true)
        compose.setContent {
            FileboxTheme {
                Box(Modifier.fillMaxSize()) {
                    if (visible) FilePreviewScreen(FileEntry("preview", "示例.kt", source.length(), "text/plain"), source, true, false,
                        onBack = { visible = false }, onDownload = {}, onDelete = null)
                }
            }
        }
        compose.waitUntil(5000) { compose.onAllNodesWithText("代码预览：val answer = 42").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("代码预览：val answer = 42").assertIsDisplayed()
        saveScreenshot("chat-text-preview.png")
        compose.onNodeWithContentDescription("复制文本").assertIsDisplayed()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.runOnIdle { assertFalse(source.exists()) }
    }

    @Test fun unsupportedFilesUseSystemChooserWithReadOnlyGrant() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "previews").apply { mkdirs() }
        val source = File.createTempFile("chat-external-", ".pdf", directory).apply { writeText("PDF fixture") }
        var launched: android.content.Intent? = null
        val capture = object : android.content.ContextWrapper(context) {
            override fun startActivity(intent: android.content.Intent) { launched = intent }
        }
        try {
            openExternalFile(capture, FileEntry("external", "说明.pdf", source.length(), "application/octet-stream"), source)
            assertEquals(android.content.Intent.ACTION_CHOOSER, launched?.action)
            @Suppress("DEPRECATION")
            val target = launched!!.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!
            assertEquals(android.content.Intent.ACTION_VIEW, target.action)
            assertEquals("application/pdf", target.type)
            assertEquals("content", target.data?.scheme)
            assertTrue(target.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(0, target.flags and android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            assertEquals(target.data, target.clipData?.getItemAt(0)?.uri)
        } finally { source.delete() }
    }

    @Test fun imagePreviewDisplaysImageAndKeepsLocalOriginal() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("chat-image-", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(160, 100, Bitmap.Config.ARGB_8888)
        source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        var visible by mutableStateOf(true)
        try {
            compose.setContent {
                FileboxTheme {
                    Box(Modifier.fillMaxSize()) {
                        if (visible) FilePreviewScreen(FileEntry("image", "测试图片.png", source.length(), "image/png"), source, false, false,
                            onBack = { visible = false }, onDownload = {}, onDelete = null)
                    }
                }
            }
            compose.waitUntil(5000) { compose.onAllNodesWithContentDescription("测试图片.png").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithContentDescription("测试图片.png").assertIsDisplayed()
            saveScreenshot("chat-image-preview.png")
            compose.onNodeWithContentDescription("删除").assertDoesNotExist()
            compose.onNodeWithContentDescription("返回").performClick()
            compose.runOnIdle { assertTrue(source.exists()) }
        } finally { source.delete() }
    }
}
