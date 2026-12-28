package studio.iconflow

import android.graphics.*
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import kotlinx.coroutines.flow.flowOf
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private class SampleApps(val context:Context):IconSource {
    val icons=with(android.R.drawable::class.java) {
        listOf("ic_menu_camera","ic_menu_call","ic_menu_send","ic_menu_compass","ic_menu_myplaces",
            "ic_menu_gallery","ic_menu_search","ic_menu_edit","ic_menu_manage","ic_menu_mapmode",
            "ic_menu_agenda","ic_menu_directions","ic_menu_share","ic_menu_today","ic_menu_save",
            "ic_menu_view","ic_menu_slideshow","ic_menu_mylocation","ic_menu_month","ic_menu_help",
            "ic_menu_rotate","ic_menu_crop","ic_menu_upload","ic_menu_sort_by_size","ic_menu_zoom")
            .map { getField(it).getInt(null) }
    }
    override val changes=flowOf(Unit)
    override fun list()=icons.indices.map { AppIcon("fixture.$it/fixture.$it.Main","Icon $it",1,1) }
    override fun layers(app:AppIcon,n:Int):Layers {
        val i=app.label.substringAfter(" ").toInt()
        val src=context.getDrawable(icons[i])!!
        val image=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888)
        src.setBounds(n/6,n/6,n-n/6,n-n/6)
        src.draw(Canvas(image))
        val orig=Bitmap.createBitmap(n,n,Bitmap.Config.ARGB_8888)
        orig.eraseColor(Color.HSVToColor(floatArrayOf(i*78f%360,.65f,.7f)))
        Canvas(orig).drawBitmap(image,0f,0f,null)
        return when(i%3) {
            0->Layers(orig,image,null,image)
            1->Layers(orig,image)
            else->Layers(orig)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ru-rRU-w412dp-h894dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GalleryTest {
    @get:Rule val ui=createAndroidComposeRule<ComponentActivity>()
    fun snapshot(name:String) {
        ui.waitForIdle()
        val out=ui.onRoot().captureToImage().asAndroidBitmap()
        File("build/$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG,100,it) }
    }
    @Test fun galleryAndMask() {
        nu.pattern.OpenCV.loadLocally()
        org.opencv.core.Core.setNumThreads(1)
        val m=StudioModel(ui.activity.application,SampleApps(ui.activity)){true}
        ui.setContent { Studio(m) }
        repeat(120) {
            if(m.results.size!=25) {
                Thread.sleep(60)
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                ui.waitForIdle()
            }
        }
        check(m.results.size==25) { "apps="+m.apps.size+" results="+m.results.size+" error="+m.error+" scanning="+m.scanning }
        Thread.sleep(400);ui.waitForIdle()
        snapshot("gallery")
        ui.onNodeWithText("Стиль для всех").performClick()
        ui.onNodeWithText("Форма").performClick()
        ui.onNodeWithText("Цветок").performClick()
        repeat(5) {
            Thread.sleep(120)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            ui.waitForIdle()
        }
        snapshot("shape-picker")
        ui.onNodeWithText("Применить ко всем").performClick()
        assertEquals(IconShape.FLOWER,m.style.shape)
        assertEquals(Method.MONO,m.results.values.first().method)
        assertEquals(Method.FOREGROUND,m.results.values.drop(1).first().method)
        ui.onNodeWithContentDescription("Icon 0").performClick()
        ui.waitUntil(5000){ui.onAllNodesWithText("Маска").fetchSemanticsNodes().isNotEmpty()}
        ui.onNodeWithText("Маска").performClick()
        ui.onNodeWithText("Ластик").performClick()
        snapshot("mask-editor")
        ui.onNodeWithContentDescription("Icon 0").performTouchInput { click(center) }
        ui.onNodeWithContentDescription("Отменить").performClick()
        ui.onNodeWithContentDescription("Повторить").performClick()
        ui.onNodeWithText("Стиль").performClick()
        ui.onNodeWithText("Форма").performClick()
        ui.onNodeWithText("Капля").performClick()
        ui.onNodeWithContentDescription("Слева вверху").assertIsDisplayed().performClick()
        repeat(5) {
            Thread.sleep(120)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            ui.waitForIdle()
        }
        snapshot("corner-picker")
        ui.onNodeWithContentDescription("Слева вверху").assertIsSelected()
        ui.onNodeWithText("Логотип").performClick()
        snapshot("logo-editor")
        ui.onNodeWithText("Сохранить иконку").performClick()
        repeat(80) {
            if(m.links.isEmpty()) {
                Thread.sleep(50)
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                ui.waitForIdle()
            }
        }
        val link=m.links.values.first()
        assertTrue(link.painted)
        assertEquals(IconShape.DROP,link.style.shape)
        assertEquals(2,link.style.geometry.direction)
        assertEquals(IconShape.FLOWER,m.style.shape)
    }
}
