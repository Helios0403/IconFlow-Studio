package studio.iconflow

import android.graphics.*
import androidx.core.graphics.createBitmap
import com.caverock.androidsvg.SVG
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MtzTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val library = File("src/test/resources/iconflow")
    private val destination = File("build/xiaomi")
    private val sample = File(destination, "IconFlow-Glass.mtz")
    private data class Mark(val name:String, val title:String, val ids:List<String>, val data:String)

    // Original vector additions for this edition. The remaining paths come from catalog.txt.
    private val paths = mapOf(
        "@play" to "M3 3 Q3 .1 5.6 1.6 L21.8 10.6 Q24.2 12 21.8 13.4 L5.6 22.4 Q3 23.9 3 21Z",
        "@alfa" to "M2 23V21H22V23Z M4.3 17.2L10.3 1H13.7L19.7 17.2H16.6L15 12.9H9L7.4 17.2Z M9.8 10.5H14.2L12 4.1Z",
        "@sber" to "M21.5 9.2A10 10 0 1 1 17.7 3.8L15.3 5.6A7.3 7.3 0 1 0 19.2 11Z M7 8.3L12 11.6L21.5 4.6L23 6.7L12 14.8L7 11.5Z",
        "@t" to "M2 2H22V13Q22 18 12 23Q2 18 2 13Z M6 6V10H7L8 9H10.4V16H13.6V9H16L17 10H18V6Z",
        "@vtb" to "M5 4H23L21.5 8H3.5Z M3.5 10H21.5L20 14H2Z M2 16H20L18.5 20H.5Z",
        "@yb" to "M2 4Q1 2 3 2H21Q23 2 22 4L13 22Q12 24 11 22Z M7 6L12 16L17 6Z",
        "@max" to "M3 22Q1 22 2 19L2.2 16A10.7 10.7 0 1 1 9 22L7 21Z M7 17L10 16.4A5.2 5.2 0 1 0 7 13Z",
        "@rutube" to "M1 4H15Q20 4 20 9Q20 13 16 14L21 20H15L10 14H6V20H1Z M6 8V11H14Q16 11 16 9.5Q16 8 14 8Z M19 3A2.5 2.5 0 1 0 24 3A2.5 2.5 0 1 0 19 3Z",
        "@cut" to "M1 1L23 14V18L1 5Z M23 1V5L1 18V14Z M1 4H23V7H1Z M1 17H23V20H1Z M1 23V19L6 16L9 18Z M23 23L15 18L18 16L23 19Z",
        "@ali" to "M3 8H21L23 23H1Z M8 8V6A4 4 0 0 1 16 6V8H18V6A6 6 0 0 0 6 6V8Z M6 20H8.6L9.4 18H14.6L15.4 20H18L13.5 10H10.5Z M10.3 16L12 12L13.7 16Z"
    )
    private val labels = mapOf("@ya" to "Я", "@go" to "Go", "@ozon" to "OZON", "@wb" to "WB")

    private fun draw(mark:Mark): Bitmap {
        val n = 384
        val b = createBitmap(n,n)
        val c = Canvas(b)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.WHITE}
        val key = mark.data
        val letters = labels[key]
        when {
            letters != null -> {
                paint.typeface = Typeface.create("sans-serif-black",Typeface.BOLD)
                paint.textSize = 340f
                paint.textSize *= minOf(1f, 357f/paint.measureText(letters))
                paint.textAlign = Paint.Align.CENTER
                c.drawText(letters,192f,192f-(paint.descent()+paint.ascent())/2,paint)
            }
            key=="@avito" -> {
                c.drawCircle(84f,234f,75f,paint)
                c.drawCircle(251f,119f,107f,paint)
                c.drawCircle(262f,309f,65f,paint)
                c.drawCircle(66f,89f,44f,paint)
            }
            else -> {
                val d = if (key.startsWith("@")) paths.getValue(key) else key
                val svg = SVG.getFromString("""<svg xmlns="http://www.w3.org/2000/svg" width="384" height="384" viewBox="0 0 24 24"><path fill="white" d="$d"/></svg>""")
                svg.renderToCanvas(c)
            }
        }
        return b
    }

    private fun render(mark:Mark): Bitmap {
        val b=draw(mark)
        val p=b.pixels()
        val alpha=ByteArray(p.size) { p[it].a().toByte() }
        assertTrue(mark.name,alpha.count { it.u()>128 } > 3000)
        val play=mark.data=="@play"
        val mask=Mask(b.width,alpha,ByteArray(p.size){-1},Quality(if(play) Method.MONO else Method.LIBRARY,1f,mark.title))
        val s=Style.preset(Finish.LIQUID).set("opacity",.21f).set("scale",.55f)
            .set("logoShadow",.35f).set("playGap",.062f)
        return Renderer.render(Artwork(b,b,mask),s,216,play)
    }

    private fun Bitmap.asPng() = ByteArrayOutputStream().apply {
        check(compress(Bitmap.CompressFormat.PNG,100,this))
    }.toByteArray()

    @Test fun buildStarterEdition() = runBlocking {
        destination.mkdirs()
        val marks=File(library,"catalog.txt").readLines().map { line ->
            val (key,title,ids,data)=line.split('|')
            Mark(key,title,ids.split(','),data)
        }
        val grouped=marks.flatMap { m-> m.ids.map { AppIcon("$it/.Main",m.title,1,1) to m } }
        val apps=grouped.map {it.first}
        assertEquals(apps.size,apps.distinctBy { it.pkg }.size)
        val grid=createBitmap(12*100,((marks.size+11)/12)*100)
        val canvas=Canvas(grid)
        canvas.drawColor(0xff24354c.toInt())
        var previous:Mark?=null
        var encoded=byteArrayOf()
        var tile=0
        Mtz.write(context,apps,{sample.outputStream()},File(library,"NOTICES.txt").readText()) { i->
            val mark=grouped[i].second
            if (previous!==mark) {
                val b=render(mark)
                val x=(tile%12)*100
                val y=(tile/12)*100
                canvas.drawBitmap(b,null,Rect(x,y,x+100,y+100),Paint(Paint.FILTER_BITMAP_FLAG))
                encoded=b.asPng()
                previous=mark
                tile++
            }
            encoded
        }
        assertEquals(marks.size,tile)
        File(destination,"catalog.png").writeBytes(grid.asPng())
        File(destination,"packages.txt").printWriter().use { out ->
            out.println("IconFlow Glass  •  ${marks.size} значка  •  ${apps.size} пакетов Android")
            out.println("Названия и идентификаторы для поиска. Несколько версий приложения могут использовать один значок.\n")
            marks.sortedBy { it.title.lowercase() }.forEach { m ->
                out.println(m.title.padEnd(27)+"  "+m.ids.joinToString(", "))
            }
        }
        ZipFile(sample).use { theme ->
            assertEquals(3,theme.size())
            val description=theme.getInputStream(theme.getEntry("description.xml")).use {
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it)
            }
            assertEquals("MIUI-Theme",description.documentElement.tagName)
            val jpeg=theme.getInputStream(theme.getEntry("preview/preview_icons_0.jpg")).use { it.readBytes() }
            File(destination,"preview.jpg").writeBytes(jpeg)
            assertEquals(1280,BitmapFactory.decodeByteArray(jpeg,0,jpeg.size).height)
            ZipInputStream(theme.getInputStream(theme.getEntry("icons"))).use { zip ->
                apps.forEach { a ->
                    assertEquals("res/drawable-xxhdpi/${a.pkg}.png",zip.nextEntry.name)
                    val png=zip.readBytes()
                    val b=BitmapFactory.decodeByteArray(png,0,png.size)
                    assertEquals(216,b.width)
                    assertEquals(216,b.height)
                    assertEquals(0,b.getPixel(0,0).a())
                    // The stock Samsung mask crosses the diagonal at 35.31 px
                    // and the centre line at 13.80 px including IconFlow padding.
                    assertTrue(a.pkg,b.getPixel(33,33).a()<40)
                    assertTrue(a.pkg,b.getPixel(36,36).a()>50)
                    assertTrue(a.pkg,b.getPixel(12,108).a()<40)
                    assertTrue(a.pkg,b.getPixel(14,108).a()>50)
                    assertTrue(a.pkg,b.pixels().any { it.a()>220 })
                }
                assertNull(zip.nextEntry)
            }
        }
    }

    @Test fun oneFilePerPackageAndCancelledExportsCleanUp() = runBlocking {
        val a=AppIcon("com.example.app/.First","App",1,1)
        val data=createBitmap(64,64).asPng()
        val calls=mutableListOf<Int>()
        Mtz.write(context,listOf(a,a.copy(id="com.example.app/.Other")),{ByteArrayOutputStream()}) { i->
            calls.add(i)
            data
        }
        assertEquals(listOf(0),calls)
        val before=context.cacheDir.listFiles()!!.filter {it.extension=="icons"}
        val result=runCatching {
            Mtz.write(context,listOf(a),{error("Opened output too early")}) {
                throw kotlinx.coroutines.CancellationException()
            }
        }
        assertTrue(result.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertEquals(before,context.cacheDir.listFiles()!!.filter {it.extension=="icons"})
    }
}
