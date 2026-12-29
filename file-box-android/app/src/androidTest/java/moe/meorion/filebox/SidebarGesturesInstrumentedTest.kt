package moe.meorion.filebox

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import moe.meorion.filebox.ui.theme.FileboxTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SidebarGesturesInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Composable
    private fun Workspace(busy: Boolean = false) {
        FileboxTheme {
            FilePager(settingsContent = { back ->
                Column {
                    Text("测试设置页")
                    TextButton(onClick = back) { Text("退出设置") }
                }
            }) { page, active, actions ->
                FileFeed(page == 1, if (page == 0) "局域网内容" else "远程内容", busy, actions,
                    active = active, onSend = { _, _, _ -> }) {
                    item { TextButton(onClick = actions.settings, enabled = !busy) { Text(if (page == 0) "本地设置" else "远程设置") } }
                    items(40) { index -> Text("记录 $page-$index") }
                }
            }
        }
    }

    private fun openFromEdge() = compose.onNodeWithTag("file-pager").performTouchInput {
        swipe(Offset(width * .06f, height * .4f), Offset(width * .86f, height * .4f), 500)
    }

    private fun closeWithSwipe() = compose.onNodeWithTag("file-pager").performTouchInput {
        swipe(Offset(width * .70f, height * .4f), Offset(width * .12f, height * .4f), 500)
    }

    @Test fun edgeDragFollowsFingerAndShortDragReturnsClosed() {
        compose.setContent { Workspace() }
        val screen = compose.onNodeWithTag("file-pager").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("file-pager").performTouchInput {
            down(Offset(width * .06f, height * .4f))
            moveTo(Offset(width * .36f, height * .4f), 500)
        }
        val displacedPage = compose.onNodeWithContentDescription("关闭侧边栏").fetchSemanticsNode().boundsInRoot
        assertTrue("Page should follow a partial drag", displacedPage.left > screen.width * .2f)
        assertTrue("Partial drag must not jump fully open", displacedPage.left < screen.width * .5f)
        compose.onNodeWithTag("file-pager").performTouchInput { advanceEventTime(250); up() }
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
        compose.onNodeWithText("局域网内容").assertIsDisplayed()
        openFromEdge()
        compose.onNodeWithTag("sidebar").assertIsDisplayed()
        closeWithSwipe()
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
    }

    @Test fun edgeOpeningWorksOnBothPagesWithoutStealingPagerSwipes() {
        compose.setContent { Workspace() }
        compose.onNodeWithTag("file-pager").performTouchInput {
            swipe(Offset(width * .8f, height * .4f), Offset(width * .2f, height * .4f), 500)
        }
        compose.onNodeWithText("远程内容").assertIsDisplayed()
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
        openFromEdge()
        compose.onNodeWithTag("sidebar").assertIsDisplayed()
        closeWithSwipe()
        compose.onNodeWithText("远程内容").assertIsDisplayed()
        compose.onNodeWithTag("file-pager").performTouchInput {
            swipe(Offset(width * .3f, height * .4f), Offset(width * .85f, height * .4f), 500)
        }
        compose.onNodeWithText("局域网内容").assertIsDisplayed()
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
        openFromEdge()
        compose.onNodeWithTag("sidebar").assertIsDisplayed()
    }

    @Test fun localContentRightSwipeOpensSidebarWithoutRequiringTheEdge() {
        compose.setContent { Workspace() }
        compose.onNodeWithTag("feed-pages").performTouchInput {
            swipe(Offset(width * .3f, height * .4f), Offset(width * .95f, height * .4f), 500)
        }
        compose.onNodeWithTag("sidebar").assertIsDisplayed()
        closeWithSwipe()
        compose.onNodeWithText("局域网内容").assertIsDisplayed()
    }

    @Test fun shortNaturalRightFlickOpensLocalSidebar() {
        compose.setContent { Workspace() }
        compose.onNodeWithTag("feed-pages").performTouchInput {
            swipe(Offset(width * .3f, height * .4f), Offset(width * .46f, height * .4f), 250)
        }
        compose.onNodeWithTag("sidebar").assertIsDisplayed()
        closeWithSwipe()
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
    }

    @Test fun sharedHeaderAndComposerStayStillAndSendToSettledPage() {
        val sent = mutableListOf<Pair<Int, String>>()
        compose.setContent {
            FileboxTheme {
                FilePager { page, active, actions ->
                    FileFeed(page == 1, if (page == 0) "局域网内容" else "远程内容", false, actions,
                        active = active, onSend = { text, _, complete -> sent += page to text; complete(true, null) }) {
                        items(20) { Text("页面 $page 记录 $it") }
                    }
                }
            }
        }
        compose.onAllNodesWithTag("feed-header").assertCountEquals(1)
        compose.onAllNodesWithTag("chat-composer").assertCountEquals(1)
        compose.onNodeWithContentDescription("添加附件").performClick()
        compose.onNodeWithContentDescription("消息内容").performTextInput("共享草稿")
        val header = compose.onNodeWithTag("feed-header").fetchSemanticsNode().boundsInRoot
        val composer = compose.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("feed-pages").performTouchInput {
            down(Offset(width * .85f, height * .5f))
            moveTo(Offset(width * .22f, height * .5f), 500)
        }
        assertEquals(header, compose.onNodeWithTag("feed-header").fetchSemanticsNode().boundsInRoot)
        assertEquals(composer, compose.onNodeWithTag("chat-composer").fetchSemanticsNode().boundsInRoot)
        compose.onAllNodesWithTag("feed-header").assertCountEquals(1)
        compose.onAllNodesWithTag("chat-composer").assertCountEquals(1)
        compose.onNodeWithTag("feed-pages").performTouchInput { up() }
        compose.onNodeWithText("远程内容").assertIsDisplayed()
        compose.onNodeWithContentDescription("消息内容").assertTextEquals("共享草稿")
        compose.onNodeWithTag("attachment-panel").assertIsDisplayed()
        compose.onNodeWithContentDescription("发送").performClick()
        compose.runOnIdle { assertEquals(listOf(1 to "共享草稿"), sent) }
        compose.onNodeWithTag("feed-pages").performTouchInput {
            swipe(Offset(width * .35f, height * .5f), Offset(width * .95f, height * .5f), 500)
        }
        compose.onNodeWithText("局域网内容").assertIsDisplayed()
        compose.onNodeWithContentDescription("消息内容").performTextInput("本地消息")
        compose.onNodeWithContentDescription("发送").performClick()
        compose.runOnIdle { assertEquals(0 to "本地消息", sent.last()) }
    }

    @Test fun verticalScrollBusyStateAndSettingsDoNotOpenSidebar() {
        var busy by mutableStateOf(false)
        compose.setContent { Workspace(busy) }
        compose.onNodeWithTag("file-pager").performTouchInput {
            swipe(Offset(width * .06f, height * .70f), Offset(width * .06f, height * .3f), 500)
        }
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
        val history = compose.onAllNodesWithTag("chat-history")[0].fetchSemanticsNode()
        assertTrue(history.config[SemanticsProperties.VerticalScrollAxisRange].value() > 0f)
        compose.runOnIdle { busy = true }
        openFromEdge()
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
        compose.runOnIdle { busy = false }
        compose.onAllNodesWithTag("chat-history")[0].performScrollToIndex(0)
        compose.onNodeWithText("本地设置").performClick()
        compose.onNodeWithText("测试设置页").assertIsDisplayed()
        openFromEdge()
        compose.onNodeWithTag("sidebar").assertDoesNotExist()
        compose.onNodeWithText("退出设置").performClick()
        openFromEdge()
        compose.onNodeWithTag("sidebar").assertIsDisplayed()
    }
}
