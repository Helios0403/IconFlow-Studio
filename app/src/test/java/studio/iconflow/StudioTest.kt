package studio.iconflow

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="en-rUS-w411dp-h891dp-normal-notlong-notround-port-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StudioTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    fun snapshot(name:String) {
        ui.waitForIdle()
        val out=ui.onRoot().captureToImage().asAndroidBitmap()
        File("build/$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG,100,it) }
    }
    @Test fun screens() {
        ui.onNodeWithText("IconFlow").assertIsDisplayed()
        snapshot("home")
        ui.onNodeWithText("Style all apps").performClick()
        ui.onNodeWithText("Glass").performClick()
        snapshot("glass-settings")
        ui.onNodeWithText("Apply to all").performClick()
        ui.onNodeWithText("Export").performClick()
        ui.onNodeWithText("Installable icon pack").performClick()
        snapshot("export")
        ui.onNodeWithText("Xiaomi theme (MTZ)").performClick()
        ui.onNodeWithText("Xiaomi · Redmi · POCO").assertExists()
        ui.onNodeWithText("Samsung One UI").assertDoesNotExist()
        ui.onNodeWithText("Save · MTZ").assertExists()
        snapshot("export-mtz")
        ui.onNodeWithText("Presets").performClick()
        ui.onNodeWithText("Save current style").assertExists()
    }
}
