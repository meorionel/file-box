package moe.meorion.filebox

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import moe.meorion.filebox.ui.theme.FileboxTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class CacheSettingsInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cacheClearRequiresConfirmationAndShowsBusyState() {
        var calls = 0
        var clearing by mutableStateOf(false)
        compose.setContent {
            FileboxTheme {
                ServerSettingsContent(emptyList(), clearing, null, {}, {}, {}, clearingCache = clearing,
                    onClearCache = { calls++; clearing = true })
            }
        }
        compose.onNodeWithText("清空缓存").performClick()
        compose.runOnIdle { assertEquals(0, calls) }
        compose.onNodeWithContentDescription("关闭").performClick()
        compose.runOnIdle { assertEquals(0, calls) }
        compose.onNodeWithText("清空缓存").performClick()
        compose.onNodeWithText("确认").performClick()
        compose.runOnIdle { assertEquals(1, calls) }
        compose.onNodeWithText("正在清理…").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test fun completedCacheClearUsesSnackbarFeedback() {
        var message by mutableStateOf<String?>(null)
        compose.setContent {
            FileboxTheme {
                ServerSettingsContent(emptyList(), false, message, {}, {}, {},
                    onClearCache = { message = "缓存已清空" }, onMessageConsumed = { if (message == it) message = null })
            }
        }
        compose.onNodeWithText("清空缓存").performClick()
        compose.onNodeWithText("确认").performClick()
        compose.onNodeWithText("缓存已清空").assertIsDisplayed()
        compose.onNodeWithText("清理预览副本，保留文件列表").assertIsDisplayed()
    }
}
