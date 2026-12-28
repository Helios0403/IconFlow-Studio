package studio.iconflow

import android.graphics.*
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
class ShapeTest {
    private val play: Artwork by lazy {
        nu.pattern.OpenCV.loadLocally()
        val p=VisionTest.play()
        val src=bitmap(p,192)
        Vision.extract(AppIcon("com.android.vending/com.android.vending.Main","Play",1,1),Layers(src))
    }
    private fun Bitmap.save(name:String) {
        File("build/$name.png").outputStream().use {check(compress(Bitmap.CompressFormat.PNG,100,it))}
    }

    @Test fun playWidthFollowsGlyphAndCanBeDisabled() {
        val mask=play.mask
        val s=Style()
        assertTrue(AppIcon("com.android.vending/x","",1,1).isPlayStore)
        assertFalse(AppIcon("com.android.vending.other/x","",1,1).isPlayStore)
        fun retained(style:Style,store:Boolean)=Renderer.inkMask(mask,style,store).count {it.u()>127}
        val old=retained(s,false)
        val current=retained(s,true)
        val full=mask.alpha.count {it.u()>127}
        assertTrue("before $old after $current",full-current>(full-old)*1.6f)
        assertTrue(current>full*.68f)
        assertTrue(retained(s.set("playGap",.08f),true)<current)
        assertEquals(old,retained(s.set("playGap",.08f),false))
        assertArrayEquals(mask.alpha,Renderer.inkMask(mask,s.set("playGap",0),true))
        assertArrayEquals(mask.alpha,Renderer.inkMask(mask,s.set("gap",0),true))
        val mono=mask.copy(seams=ByteArray(mask.alpha.size){-1},info=Quality(Method.MONO,1f,""))
        assertTrue(Renderer.inkMask(mono,s,true).count { it.u()>127 }<full*.9f)
        val padded=Mask(384,ByteArray(384*384),ByteArray(384*384){-1},mono.info)
        for(y in 0 until 192) mono.alpha.copyInto(padded.alpha,(y+96)*384+96,y*192,y*192+192)
        val cropped=Renderer.inkMask(mono,s,true)
        val output=Renderer.inkMask(padded,s,true)
        for(y in 0 until 192) for(x in 0 until 192) assertEquals(cropped[y*192+x],output[(y+96)*384+x+96])
    }

    @Test fun shapesAreDistinctAndAgreeWithLens() {
        val n=Geometry.MAP_SIZE
        val hashes=mutableSetOf<Int>()
        val clear=play.copy(mask=play.mask.copy(alpha=ByteArray(192*192)))
        for(shape in IconShape.entries) {
            val s=Style.preset(Finish.FLAT).set("shape",shape.id)
            assertEquals(shape,Style.parse(s.json()).shape)
            val cpu=Renderer.render(clear,s,n).pixels()
            val map=s.geometry.lensMap().pixels()
            assertTrue(hashes.add(cpu.contentHashCode()))
            val area=cpu.count {it.a()>127}.toFloat()/cpu.size
            assertTrue("$shape $area",area in .20f.. .81f)
            assertEquals(255,cpu[n*n/2+n/2].a())
            assertEquals(0,cpu[0].a())
            var errors=0
            for(i in cpu.indices) {
                val depth=map[i] and 255
                if(abs(depth-32)>2 && (depth>32)!=(cpu[i].a()>127)) errors++
            }
            assertEquals(shape.name,0,errors)
            val overflow=Renderer.render(play,s.set("scale",1.3).set("rotate",28).set("x",.22f),n)
            for((i,c) in overflow.pixels().withIndex()) if(cpu[i].a()==0) assertEquals(0,c.a())
        }
        assertEquals(12,hashes.size)
    }

    @Test fun orientationsOriginalAndLegacyIds() {
        val s=Style()
        assertEquals(IconShape.ONE_UI,s.shape)
        assertEquals(IconShape.ROUNDED,Style.parse("""{"radius":0.21}""").shape)
        assertEquals(IconShape.CIRCLE,s.set("shape",1).shape)
        val drop=s.set("shape",IconShape.DROP.id)
        val corners=listOf(1f to 1f,-1f to 1f,-1f to -1f,1f to -1f)
        for((i,corner) in corners.withIndex()) {
            val g=drop.set("corner",i).geometry
            for(pt in corners) assertEquals(corner==pt,g.distance(.88f*pt.first,.88f*pt.second)<0f)
        }
        val pill=s.set("shape",IconShape.PILL.id)
        assertTrue(pill.geometry.distance(.87f,0f)<0f)
        assertTrue(pill.set("vertical",1).geometry.distance(.87f,0f)>0f)
        val original=Style.preset(Finish.ORIGINAL)
        assertTrue(play.original.sameAs(Renderer.render(play,original,192)))
        val heart=original.set("shape",IconShape.HEART.id).set("reshape",1)
        assertEquals(0,Renderer.render(play,heart,512).getPixel(0,0).a())
    }

    @Test fun iconPackEmbedsTheChosenContours() = kotlinx.coroutines.runBlocking {
        val shapes=IconShape.entries
        val apps=shapes.map { AppIcon("com.android.vending/test.Icon${it.id}",it.en,1,1) }
        val pack=Pack(apps)
        val file=File("build/contour-test.apk")
        val n=192
        pack.write(file.outputStream(),true) { i ->
            val s=Style.preset(Finish.FLAT).set("shape",shapes[i].id)
            val out=Renderer.render(play,s,n,apps[i].isPlayStore)
            java.io.ByteArrayOutputStream().apply {out.compress(Bitmap.CompressFormat.PNG,100,this)}.toByteArray()
        }
        java.util.zip.ZipFile(file).use { zip ->
            for((i,shape) in shapes.withIndex()) {
                val entry=zip.getEntry("res/drawable/${pack.keys[i]}.png")
                val tile=zip.getInputStream(entry).use {BitmapFactory.decodeStream(it)}
                val geometry=Style().set("shape",shape.id).geometry
                for(y in 0 until n step 4) for(x in 0 until n step 4) {
                    val d=geometry.distance((x+.5f-n*.5f)/(.445f*n),(y+.5f-n*.5f)/(.445f*n))
                    if(abs(d)>.03f) assertEquals(shape.name,d<0,tile.getPixel(x,y).a()>127)
                }
            }
        }
    }

    @Test fun visualCatalog() {
        val sheet=Bitmap.createBitmap(1000,846,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(sheet)
        val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader=LinearGradient(0f,0f,1000f,846f,0xff293a51.toInt(),0xff101521.toInt(),Shader.TileMode.CLAMP)
        }
        canvas.drawPaint(ink)
        ink.shader=null
        ink.textAlign=Paint.Align.CENTER
        ink.textSize=23f
        ink.color=0xffd5e0ed.toInt()
        for((index,shape) in IconShape.entries.withIndex()) {
            val style=Style.preset(Finish.LIQUID).set("shape",shape.id)
            val tile=Renderer.render(play,style,200,true)
            val x=(index%4)*250f+125
            val y=(index/4)*270f+24
            canvas.drawBitmap(tile,x-100f,y,null)
            canvas.drawText(shape.ru,x,y+228f,ink)
        }
        sheet.save("shapes")
        val dark=Style.preset(Finish.DARK)
        Renderer.render(play,dark,512,true).save("play-store")
        val comparison=Bitmap.createBitmap(640,320,Bitmap.Config.ARGB_8888)
        val c=Canvas(comparison)
        c.drawColor(0xff273449.toInt())
        for(i in 0..1) {
            val style=if(i==0) dark.set("shape",0).set("radius",.27f) else dark
            val tile=Renderer.render(play,style,244,i==1)
            c.drawBitmap(tile,38f+i*320f,12f,null)
            c.drawText(if(i==0) "1.0" else "1.1",160f+i*320f,287f,ink)
        }
        comparison.save("separators")
    }
}
