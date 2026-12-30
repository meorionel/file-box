package moe.meorion.filebox

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import moe.meorion.filebox.ui.theme.FileboxTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class SnackbarInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun snackbarDoesNotMoveContentAndSameMessageCanBeShownAgain() {
        val actions = FeedActions()
        var notice by mutableStateOf<String?>(null)
        compose.setContent {
            FileboxTheme {
                FileFeed(false, "测试局域网", false, actions, onSend = { _, _, _ -> }, notice = notice,
                    onNoticeConsumed = { if (notice == it) notice = null }) {
                    item { Text("文件内容") }
                }
            }
        }
        val composer = compose.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot
        val history = compose.onNodeWithTag("chat-history").fetchSemanticsNode().boundsInRoot
        repeat(2) {
            compose.runOnIdle { notice = "已发送并共享" }
            compose.onNodeWithText("已发送并共享").assertIsDisplayed()
                .assert(hasAnyAncestor(hasTestTag("feed-snackbar")))
            assertEquals(composer, compose.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot)
            assertEquals(history, compose.onNodeWithTag("chat-history").fetchSemanticsNode().boundsInRoot)
            val snackbar = compose.onNodeWithTag("feed-snackbar").fetchSemanticsNode().boundsInRoot
            assertTrue("Snackbar must stay above the composer", snackbar.bottom <= composer.top)
            compose.runOnIdle { actions.snackbar.currentSnackbarData!!.dismiss() }
            compose.waitUntil { notice == null }
            compose.onNodeWithText("已发送并共享").assertDoesNotExist()
        }
    }

    @Test fun pageSwitchDismissesErrorAndDoesNotReplayItOnReturn() {
        val actions = arrayOfNulls<FeedActions>(2)
        var error by mutableStateOf<String?>(null)
        compose.setContent {
            FileboxTheme {
                FilePager { page, active, feed ->
                    SideEffect { actions[page] = feed }
                    FileFeed(page == 1, if (page == 0) "本地内容" else "远程内容", false, feed,
                        onSend = { _, _, _ -> }, active = active, error = if (page == 0) error else null,
                        onErrorConsumed = { if (error == it) error = null }) {
                        item { Text("页面 $page") }
                    }
                }
            }
        }
        compose.runOnIdle { error = "对方已离线，文件尚未缓存，请在对方上线后重试" }
        compose.onNodeWithText(error!!).assertIsDisplayed().assert(hasAnyAncestor(hasTestTag("feed-snackbar")))
        compose.runOnIdle { actions[0]!!.switchPage() }
        compose.onNodeWithText("远程内容").assertIsDisplayed()
        compose.waitUntil { error == null }
        compose.runOnIdle { actions[1]!!.switchPage() }
        compose.onNodeWithText("本地内容").assertIsDisplayed()
        compose.runOnIdle { assertNull(actions[0]!!.snackbar.currentSnackbarData) }
        compose.onNodeWithText("对方已离线，文件尚未缓存，请在对方上线后重试").assertDoesNotExist()
    }

    @Test fun operationMessageIsVisibleAbovePreviewOverlay() {
        val source = File.createTempFile("snackbar-preview-", ".txt", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
            .apply { writeText("预览内容") }
        val actions = arrayOfNulls<FeedActions>(2)
        var notice by mutableStateOf<String?>(null)
        try {
            compose.setContent {
                FileboxTheme {
                    FilePager { page, active, feed ->
                        SideEffect { actions[page] = feed }
                        FileFeed(page == 1, "测试页面", false, feed, onSend = { _, _, _ -> }, active = active,
                            notice = if (page == 0) notice else null) { item { Text("文件列表") } }
                    }
                }
            }
            compose.runOnIdle {
                actions[0]!!.preview = FeedPreview("preview", FileEntry("preview", "预览.txt", source.length(), "text/plain"), source, false)
            }
            compose.onNodeWithContentDescription("复制文本").assertIsDisplayed()
            compose.runOnIdle { notice = "文件已保存" }
            compose.onNodeWithText("文件已保存").assertIsDisplayed().assert(hasAnyAncestor(hasTestTag("feed-snackbar")))
            compose.runOnIdle { actions[0]!!.snackbar.currentSnackbarData!!.dismiss(); actions[0]!!.preview = null }
        } finally { source.delete() }
    }
}
