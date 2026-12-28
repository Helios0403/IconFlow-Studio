package studio.iconflow

import android.graphics.*
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.createBitmap
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OneUiTest {
    private val tile = Geometry(IconShape.ONE_UI)
    private fun reference(name: String): Path {
        val xml = File("src/test/resources/iconflow/$name.svg").readText()
        val data = xml.substringAfter(" d=\"").substringBefore('"')
        return PathParser().parsePathString(data).toPath().asAndroidPath()
    }

    @Test fun contourMatchesAllFourSamsungCubics() {
        // Absolute controls converted from config_icon_mask. In particular,
        // the lower left segment uses a relative 'c' command in the resource.
        val segments = listOf(
            doubleArrayOf(99.0,50.0, 99.0,6.935, 77.063,1.0, 50.0,1.0),
            doubleArrayOf(50.0,1.0, 22.935,1.0, 1.0,6.935, 1.0,50.0),
            doubleArrayOf(1.0,50.0, 1.0,93.063, 22.935,99.0, 50.0,99.0),
            doubleArrayOf(50.0,99.0, 77.063,99.0, 99.0,93.063, 99.0,50.0)
        )
        var maxError = 0f
        for (p in segments) for (i in 0..8192) {
            val t = i / 8192.0
            val a = 1 - t
            fun position(j:Int):Float {
                val point = a*a*a*p[j] + 3*a*a*t*p[j+2] + 3*a*t*t*p[j+4] + t*t*t*p[j+6]
                return ((point-50)/50).toFloat()
            }
            val u = position(0)
            val v = position(1)
            maxError = max(maxError, abs(tile.distance(u,v))*512)
            assertTrue(tile.distance(u*.999f,v*.999f)<0)
            assertTrue(tile.distance(u*1.001f,v*1.001f)>0)
        }
        println("Max sampled Samsung edge error for a 1024 px plate = $maxError px")
        assertTrue(maxError < .001f)
        assertEquals(-.98f,tile.distance(0f,0f),0f)
        assertEquals(.02f,tile.distance(1f,0f),.000001f)
        assertEquals(.02f,tile.distance(0f,-1f),.000001f)
    }

    @Test fun pickerAndExportsMatchTheReferenceAtTheirActualSize() {
        val path = reference("samsung-one-ui-mask")
        val n = 48
        val blank = createBitmap(n,n)
        val mask = Mask(n,ByteArray(n*n),ByteArray(n*n){-1},Quality(Method.MONO,1f,""))
        val art = Artwork(blank,blank,mask)
        val style = Style.preset(Finish.FLAT)
        for (size in listOf(56,96,192,216,512,1024)) {
            val picker = size <= 96
            val width = if (picker) size.toFloat() else .89f*size
            val expected = createBitmap(size,size)
            Canvas(expected).apply {
                translate((size-width)/2,(size-width)/2)
                scale(width/100,width/100)
                drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG))
            }
            val pixels = if (picker) tile.silhouette(size).pixels()
                else Renderer.render(art,style,size).pixels()
            val ref = expected.pixels()
            // Different rasterizers have different AA at the very edge.
            val maxDelta = ref.indices.maxOf { abs(pixels[it].a()-ref[it].a()) }
            val area = ref.indices.sumOf { abs(pixels[it].a()-ref[it].a()) } / 255.0
            println("$size px, peak alpha difference $maxDelta, coverage difference $area px²")
            assertTrue("size=$size, maxDelta=$maxDelta",maxDelta < 128)
            assertTrue("size=$size, area=$area",area < .55*width)
        }
    }

    @Test fun actionEndsMatchSvgAndStayFixedForLongLabels() {
        val path = reference("one-ui-button-200x52")
        fun raster(p:Path,w:Int) = createBitmap(w,52).apply {
            Canvas(this).drawPath(p,Paint(Paint.ANTI_ALIAS_FLAG))
        }
        val ref = raster(path,200)
        for (width in listOf(200,340)) {
            val outline = actionShape.createOutline(Size(width.toFloat(),52f),LayoutDirection.Ltr,Density(1f))
            val b = raster((outline as Outline.Generic).path.asAndroidPath(),width)
            for (x in 0 until width) for (y in 0 until 52) {
                val src = if (x < 100) x else max(100,x-width+200)
                assertEquals(ref.getPixel(src,y),b.getPixel(x,y))
            }
        }
    }

    @Test fun compareWithPreviousShape() {
        val n = 232
        val result = createBitmap(960,360)
        val c = Canvas(result)
        c.drawColor(0xff111c2c.toInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL)
            textSize = 25f
        }
        val old = 0xfff5ac68.toInt()
        val fresh = 0xff82e3d8.toInt()
        val previous = reference("one-ui-tile-56")
        for ((i,label) in listOf("1.3", "1.4  ·  Samsung", "Наложение ×4").withIndex()) {
            val center = 160f + i*320f
            val side = if (i==2) n*4 else n
            val left = center - n/2 - (side-n)
            c.save()
            c.clipRect(center-n/2,36f,center+n/2,36f+n)
            if (i!=1) {
                c.save()
                c.translate(left,36f)
                c.scale(side/56f,side/56f)
                paint.color=old
                c.drawPath(previous,paint)
                c.restore()
            }
            if (i!=0) {
                paint.colorFilter = PorterDuffColorFilter(fresh,PorterDuff.Mode.SRC_IN)
                c.drawBitmap(tile.silhouette(side),left,36f,paint)
                paint.colorFilter=null
            }
            c.restore()
            paint.color = Color.WHITE
            c.drawText(label,center,320f,paint)
        }
        File("build/one-ui-comparison.png").outputStream().use {
            check(result.compress(Bitmap.CompressFormat.PNG,100,it))
        }
    }

    @Test fun measureRadialChangeFrom13() {
        // Evaluate the old 56 px curve and find the intersection of each
        // centre ray with the new outline. Include all signs and the 1% inset.
        var maxShift = 0.0
        var maxShapeOnly = 0.0
        for (i in 0..8192) {
            val t = i / 8192.0
            val a = 1-t
            val u = (3*20.5*a*a*t + 3*28*a*t*t + 28*t*t*t)/28
            val v = (3*20.5*t*t*a + 3*28*t*a*a + 28*a*a*a)/28
            val radius = hypot(u,v)*50
            for (sx in intArrayOf(-1,1)) for (sy in intArrayOf(-1,1)) {
                var lo = 0.9
                var hi = 1.1
                repeat(25) {
                    val r = (lo+hi)/2
                    if (tile.distance((sx*r*u).toFloat(),(sy*r*v).toFloat())<0) lo=r else hi=r
                }
                maxShift = max(maxShift,radius*(1-lo))
                maxShapeOnly = max(maxShapeOnly,radius*abs(1-lo/.98))
            }
        }
        println("Max radial change on a 100 px grid = $maxShift px, equal visible widths = $maxShapeOnly px")
        assertEquals(1.3635,maxShift,.0001)
        assertEquals(.2841,maxShapeOnly,.0001)
    }
}
