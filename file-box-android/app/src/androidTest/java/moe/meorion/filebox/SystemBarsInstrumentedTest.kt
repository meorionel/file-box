package moe.meorion.filebox

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.view.WindowCompat
import androidx.test.platform.app.InstrumentationRegistry
import moe.meorion.filebox.ui.theme.FileboxTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class SystemBarsInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    private fun Context.activity(): Activity = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.activity()
        else -> error("No activity")
    }

    private fun assertBarBackground(expected: Int, name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        val screenshot = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            // Sample away from status icons, the camera cutout and the home indicator.
            assertEquals("Status bar background", expected, screenshot.getPixel(screenshot.width / 4, 8))
            assertEquals("Navigation bar background", expected, screenshot.getPixel(screenshot.width / 4, screenshot.height - 8))
            File(instrumentation.targetContext.cacheDir, name).outputStream().use {
                screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        } finally { screenshot.recycle() }
    }

    @Test fun previewAndSidebarDrawBehindBarsAndRestoreIconContrast() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = File.createTempFile("system-bars-", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(160, 100, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(80, 120, 160))
        source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        lateinit var activity: Activity
        var preview by mutableStateOf(false)
        try {
            compose.setContent {
                activity = LocalContext.current.activity()
                DisposableEffect(activity) {
                    (activity as ComponentActivity).enableEdgeToEdge(
                        statusBarStyle = SystemBarStyle.light(0, 0), navigationBarStyle = SystemBarStyle.light(0, 0))
                    onDispose {}
                }
                FileboxTheme {
                    FilePager { page, active, actions ->
                        if (page == 0) Box(Modifier.fillMaxSize()) {
                            FileFeed(false, "系统栏检查", false, actions, active = active, onSend = { _, _, _ -> }) {
                                item { TextButton(onClick = { preview = true }) { Text("查看测试图片") } }
                            }
                            val currentPreview = if (preview) FeedPreview("bars", FileEntry("bars", "系统栏测试.png", source.length(), "image/png"), source, false) else null
                            SideEffect {
                                actions.preview = currentPreview
                                actions.closePreview = { preview = false }
                            }
                        }
                    }
                }
            }
            fun assertLightBackground(light: Boolean) = compose.runOnIdle {
                val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                assertEquals(light, controller.isAppearanceLightStatusBars)
                if (Build.VERSION.SDK_INT >= 26) assertEquals(light, controller.isAppearanceLightNavigationBars)
            }
            assertLightBackground(true)
            compose.onNodeWithText("查看测试图片").performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithContentDescription("系统栏测试.png").fetchSemanticsNodes().isNotEmpty() }
            assertLightBackground(false)
            assertBarBackground(Color.rgb(30, 39, 51), "system-bars-image.png")
            compose.mainClock.autoAdvance = false
            compose.onNodeWithContentDescription("返回").performClick()
            compose.mainClock.advanceTimeBy(100)
            assertLightBackground(false)
            compose.mainClock.advanceTimeBy(300)
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertLightBackground(true)
            compose.onNodeWithContentDescription("打开侧边栏").performClick()
            compose.onNodeWithContentDescription("关闭侧边栏").assertExists()
            assertLightBackground(true)
            assertBarBackground(Color.rgb(243, 244, 246), "system-bars-sidebar.png")
            compose.onNodeWithContentDescription("关闭侧边栏").performClick()
            assertBarBackground(Color.WHITE, "system-bars-home.png")
        } finally { source.delete() }
    }
}
