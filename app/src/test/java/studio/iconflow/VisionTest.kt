package studio.iconflow

import org.junit.*
import org.junit.Assert.*
import org.opencv.core.Core

class VisionTest {
    companion object {
        const val n=192
        @BeforeClass @JvmStatic fun native() { nu.pattern.OpenCV.loadLocally(); Core.setNumThreads(1) }
        fun fixture(f: (Int,Int)->Int) = IntArray(n*n){ f(it%n,it/n) }
        fun play() = fixture { x,y ->
            when {
                x<32 || x>160 || kotlin.math.abs(y-96)>(160-x)*.55 -> -1
                x-32<64-kotlin.math.abs(y-96) -> 0xff27a1de.toInt()
                x-96>kotlin.math.abs(y-96) -> 0xffffb13b.toInt()
                y<96 -> 0xff00ac41.toInt()
                else -> 0xffff1604.toInt()
            }
        }
    }
    @Test fun triangleHasEditableSeams() {
        val m=Vision.segment(play(),n)
        assertEquals(0,m.alpha[4].u())
        assertEquals(255,m.alpha[n*96+56].u())
        assertTrue(m.seams.count { it.u()==0 }>120)
        assertTrue(m.info.confidence>=REVIEW)
    }
    @Test fun holeAndSeparateUnderline() {
        val m=Vision.segment(fixture { x,y ->
            val d=kotlin.math.abs(x-96)
            if ((y in 26..132 && (kotlin.math.abs(d-(y-26)*.35)<7 || y in 90..100 && d<29))
                || (x in 40..152 && y in 151..155)) -1 else 0xff830015.toInt()
        },n)
        assertTrue(m.alpha[96+n*70].u()<5)
        assertTrue(m.alpha[96+n*96].u()>240)
        assertTrue(m.alpha[96+n*153].u()>240)
        assertTrue(m.seams.all { it.u()==255 })
    }
    @Test fun transparentLegacyAndBlackTile() {
        for(bg in listOf(0,0xff000000.toInt(),-1)) {
            val m=Vision.segment(fixture{x,y-> if (x in 40..151 && y in 61..130) 0xff5d95ea.toInt() else bg},n)
            assertEquals(0,m.alpha[0].u())
            assertEquals(255,m.alpha[n*90+75].u())
        }
    }
    @Test fun gradientPlateWithoutFalseSeams() {
        val m=Vision.segment(fixture{x,y->
            if(x in 74..110 && y in 35..160) -1 else
                (0xff000060.toInt() or ((30+x/2) shl 16) or ((30+y/2) shl 8))
        },n)
        assertTrue(m.info.confidence>=REVIEW)
        assertEquals(0,m.alpha[175*n+170].u())
        assertEquals(255,m.alpha[95*n+95].u())
        assertTrue(m.seams.all {it.u()==255})
    }
    @Test fun connectedWandVsAllAndBrush() {
        val a=ByteArray(n*n){-1}
        val p=fixture{x,_-> if(x==90) -1 else 0xff110033.toInt()}
        Brush.select(a,n,p,0,.1f,true,false)
        assertEquals(0,a[60].u()); assertEquals(255,a[91].u())
        Brush.select(a,n,p,0,.1f,false,false)
        assertEquals(0,a[91].u()); assertEquals(255,a[90].u())
        Brush.line(a,n,10,10,80,80,3,true)
        assertEquals(255,a[42*n+42].u());assertEquals(0,a[50*n+42].u())
    }
    @Test fun batchWithFineDetails() {
        var retained=0
        repeat(100){ seed->
            val pixels=fixture { x,y->
                if(x in 40..150 && y in 80..102 && (x+seed)%9<3) -1 else 0xff193648.toInt()
            }
            val mask=Vision.segment(pixels,n)
            if(mask.alpha.count { it.u()>135 } >600) retained++
        }
        assertEquals(100,retained)
    }
    @Test fun complexTextureNeedsReview() {
        val random=java.util.Random(108)
        val m=Vision.segment(IntArray(n*n){random.nextInt() or (255 shl 24)},n)
        assertTrue(m.info.confidence<REVIEW)
    }
}
