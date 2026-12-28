package studio.iconflow

import android.graphics.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RenderTest {
    @Test fun agslCompiles() {
        Lens(Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888),Style())
    }
    @Test fun lowConfidenceUsesLocalLibraryThenOptionalModel() {
        nu.pattern.OpenCV.loadLocally()
        val n=96
        val image=bitmap(IntArray(n*n){-1},n)
        val library=bitmap(IntArray(n*n){if(it%n in 30..60 && it/n in 20..75) -1 else 0},n)
        val sample=AppIcon("test/test.App","App",1,1)
        val fromLibrary=Vision.extract(sample,Layers(image),library={library})
        assertEquals(Method.LIBRARY,fromLibrary.mask.info.method)
        val model=LocalSegmenter { _,_ -> fromLibrary.mask.copy(info=Quality(Method.ML,.94f,"fixture")) }
        val fromModel=Vision.extract(sample,Layers(image),ml=model)
        assertEquals(Method.ML,fromModel.mask.info.method)
        assertSame(image,fromModel.original)
    }
    @Test fun masksAndStyleRoundTrip() {
        val n=192
        val image=bitmap(VisionTest.play(),n)
        val a=ByteArray(n*n){(it%256).toByte()}
        val mask=Mask(n,a,ByteArray(a.size){-1},Quality(Method.MANUAL,1f,"α"))
        val restored=Images.unpack(Images.pack(Artwork(image,image,mask)),image)
        assertArrayEquals(a,restored.mask.alpha)
        assertTrue(image.sameAs(restored.color))
        val s=Style.preset(Finish.FROST).set("ink",0xFAEFA8)
        val local=Style().set("gap",.03f)
        assertEquals(s,Style.parse(s.json()))
        assertEquals(.03f,s.merge(local)["gap"],.0001f)
        assertEquals(s["ink"],s.merge(local)["ink"],.0001f)
    }
    @Test fun goldenPlayAndTransparentExport() {
        nu.pattern.OpenCV.loadLocally()
        val n=192
        val p=VisionTest.play()
        val image=bitmap(p,n)
        val mask=Vision.segment(p,n)
        val art=Artwork(image,image,mask)
        // The archived 1.0 golden uses the earlier round-rect radius.
        val s=Style.preset(Finish.DARK).set("gap",.022f).set("shape",0).set("radius",.27f)
        assertArrayEquals(mask.alpha,Renderer.inkMask(mask,s.set("gap",0)))
        val out=Renderer.render(art,s,512)
        val actual=File("build/play.png")
        actual.outputStream().use { out.compress(Bitmap.CompressFormat.PNG,100,it) }
        val expected=File("src/test/golden/play.png")
        assertTrue(expected.isFile)
        run {
            val golden=BitmapFactory.decodeFile(expected.absolutePath).pixels()
            val pixels=out.pixels()
            val differences=pixels.indices.count { i->
                (0..24 step 8).any { k-> kotlin.math.abs(((pixels[i] shr k) and 255)-((golden[i] shr k) and 255))>8 }
            }
            assertTrue("Differs at $differences pixels",differences<pixels.size/100)
        }
        val big=Renderer.render(art,s.set("plate",0).set("logoShadow",0),1024)
        assertEquals(1024,big.width)
        assertEquals(0,big.getPixel(10,10).a())
        assertTrue(big.pixels().filter {it.a()>100}.all { it and 0xffffff == 0xffffff })
        assertTrue(big.pixels().count {it.a() in 1..220}>100)
    }
    @Test fun staticGlass() {
        val n=192
        val p=VisionTest.play()
        val image=bitmap(p,n)
        val mask=Mask(n, ByteArray(p.size){ if(p[it]==-1) 0 else -1 },
            ByteArray(p.size){-1}, Quality(Method.VISION,1f,"fixture"))
        val art=Artwork(image,image,mask)
        val out=Renderer.render(art,Style(),512)
        assertEquals(0,out.getPixel(0,0).a())
        assertTrue(out.getPixel(240,250).a()>230)
        val file=File("build/glass.png")
        file.outputStream().use { out.compress(Bitmap.CompressFormat.PNG,100,it) }
    }
}
