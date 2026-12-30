package moe.meorion.filebox

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import moe.meorion.filebox.ui.theme.FileboxTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FeedScrollInstrumentedTest {
    @get:Rule val compose = createComposeRule()
    private var busy by mutableStateOf(false)
    private var cached by mutableStateOf(false)
    private var count by mutableIntStateOf(60)
    private var height by mutableFloatStateOf(1f)

    @Composable
    private fun History(actions: FeedActions) {
        FileFeed(false, "测试文件列表", busy, actions, onSend = { _, _, _ -> }) {
            items(count, key = { "file-$it" }) { index ->
                ChatFile(FileEntry("file-$index", "文件 $index.txt", 32, "text/plain"),
                    if (cached) "测试设备 · 已缓存" else "测试设备 · 未缓存", false, busy) {}
            }
        }
    }

    @Test fun firstPreviewLoadingAndCachingKeepOlderFilePositionInSharedPager() {
        compose.setContent {
            FileboxTheme {
                FilePager { page, _, actions -> if (page == 0) History(actions) }
            }
        }
        compose.onNodeWithTag("chat-history").performScrollToNode(hasText("文件 20.txt"))
        val position = compose.onNodeWithText("文件 20.txt").fetchSemanticsNode().boundsInRoot
        val history = compose.onNodeWithTag("chat-history").fetchSemanticsNode().boundsInRoot
        val header = compose.onNodeWithTag("feed-header").fetchSemanticsNode().boundsInRoot
        val composer = compose.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { busy = true }
        compose.onNodeWithTag("feed-progress").assertIsDisplayed()
        assertEquals(history, compose.onNodeWithTag("chat-history").fetchSemanticsNode().boundsInRoot)
        assertEquals(header, compose.onNodeWithTag("feed-header").fetchSemanticsNode().boundsInRoot)
        assertEquals(composer, compose.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot)
        assertEquals(position, compose.onNodeWithText("文件 20.txt").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithText("文件 20.txt").assertIsDisplayed()
        compose.onNodeWithText("文件 59.txt").assertDoesNotExist()
        compose.runOnIdle { cached = true }
        compose.onNodeWithText("文件 20.txt").assertIsDisplayed()
        compose.runOnIdle { busy = false }
        compose.onNodeWithTag("feed-progress").assertDoesNotExist()
        assertEquals(position, compose.onNodeWithText("文件 20.txt").fetchSemanticsNode().boundsInRoot)
        // Reopening a cached file must preserve the same position too.
        compose.runOnIdle { busy = true }
        compose.onNodeWithText("文件 20.txt").assertIsDisplayed()
        compose.runOnIdle { busy = false }
        assertEquals(position, compose.onNodeWithText("文件 20.txt").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun viewportResizeFollowsLatestOnlyWhenAlreadyAtBottom() {
        compose.setContent {
            FileboxTheme {
                Box(Modifier.fillMaxWidth().fillMaxHeight(height)) { History(remember { FeedActions() }) }
            }
        }
        compose.onNodeWithText("文件 59.txt").assertIsDisplayed()
        compose.runOnIdle { height = .7f }
        compose.onNodeWithText("文件 59.txt").assertIsDisplayed()
        compose.onNodeWithTag("chat-history").performScrollToNode(hasText("文件 20.txt"))
        compose.runOnIdle { height = .9f }
        compose.onNodeWithText("文件 20.txt").assertIsDisplayed()
        compose.onNodeWithText("文件 59.txt").assertDoesNotExist()
        val history = compose.onNodeWithTag("chat-history").fetchSemanticsNode().boundsInRoot
        val position = compose.onNodeWithText("文件 20.txt").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { busy = true }
        compose.onNodeWithTag("feed-progress").assertIsDisplayed()
        assertEquals(history, compose.onNodeWithTag("chat-history").fetchSemanticsNode().boundsInRoot)
        assertEquals(position, compose.onNodeWithText("文件 20.txt").fetchSemanticsNode().boundsInRoot)
    }

    @Test fun newFileStillScrollsToLatest() {
        compose.setContent { FileboxTheme { History(remember { FeedActions() }) } }
        compose.onNodeWithTag("chat-history").performScrollToNode(hasText("文件 20.txt"))
        compose.onNodeWithText("文件 20.txt").assertIsDisplayed()
        compose.runOnIdle { count++ }
        compose.onNodeWithText("文件 60.txt").assertIsDisplayed()
    }
}
