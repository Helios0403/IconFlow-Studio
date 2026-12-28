package studio.iconflow

import android.graphics.*
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import androidx.core.graphics.scale
import android.util.LruCache
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.*

private fun Float.unit() = coerceIn(0f,1f)
private fun Float.byte() = roundToInt().coerceIn(0,255)
private fun mix(a: Int,b: Int,t: Float): Int {
    fun channel(k:Int):Int {
        val x=(a shr k) and 255
        return (x+(((b shr k) and 255)-x)*t).byte()
    }
    return Color.rgb(channel(16),channel(8),channel(0))
}

object Renderer {
    private val plates = object : LruCache<Pair<Int,Style>,Bitmap>(10*1024*1024) {
        override fun sizeOf(key:Pair<Int,Style>,value:Bitmap) = value.byteCount
    }
    private val plateKeys=setOf("finish","shape","radius","corner","vertical","base","end","opacity","lightness",
        "contrast","saturation","gradient","texture","rim","shine","inside","outside","angle",
        "reflect","depth","noise","frost","blur","bend","distort","aberration")

    private val clips=object:LruCache<Pair<Int,Geometry>,Bitmap>(7*1024*1024) {
        override fun sizeOf(key:Pair<Int,Geometry>,value:Bitmap)=value.byteCount
    }

    fun render(art: Artwork,s:Style,n:Int,playStore:Boolean=false):Bitmap {
        val original=s.finish==Finish.ORIGINAL
        if(original && (!s.on("reshape") || !s.on("plate"))) return art.original.scale(n,n)
        val output=createBitmap(n,n)
        val canvas=Canvas(output)
        if(original) {
            // Recover the background at transparent corners of a source masked by Android.
            canvas.drawColor(borderColor(art.original,s.rgb("base")))
            val inset=.055f*n
            canvas.drawBitmap(art.original,null,RectF(inset,inset,n-inset,n-inset),Paint(Paint.FILTER_BITMAP_FLAG))
        } else logo(canvas,art,s,n,playStore)
        if(s.on("plate")) {
            val shape=s.geometry
            val key=n to shape
            val clip=clips.get(key) ?: run {
                val inv=1f/(.445f*n)
                val data=IntArray(n*n) {
                    val d=shape.distance((it%n+.5f-n*.5f)*inv,(it/n+.5f-n*.5f)*inv)
                    ((.5f-d/inv).unit()*255).byte() shl 24
                }
                bitmap(data,n).also { clips.put(key,it) }
            }
            // Clip the transformed logo too. Only the intentional outer shadow can
            // extend past the shape, even with large rotation, scale or glow.
            val dest=Rect(0,0,n,n) // Cached rasters are in pixels, independent of display density.
            val blend=Paint()
            blend.xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            canvas.drawBitmap(clip,null,dest,blend)
            if(!original) {
                val plateKey=n to Style(s.values.filterKeys { it in plateKeys })
                val plate=plates.get(plateKey) ?: plate(s,n).also { plates.put(plateKey,it) }
                blend.xfermode=PorterDuffXfermode(PorterDuff.Mode.DST_OVER)
                canvas.drawBitmap(plate,null,dest,blend)
            }
        }
        return output
    }

    private fun borderColor(image:Bitmap,fallback:Int):Int {
        val p=image.pixels()
        val n=image.width
        val samples=ArrayList<Int>()
        for(i in 0 until n step max(1,n/32)) {
            for(j in 0 until n/4) {
                val c=p[i*n+j]
                if(c.a()>245) {samples.add(c);break}
            }
        }
        return samples.groupBy { it and 0xf0f0f0 }.maxByOrNull { it.value.size }?.value?.first() ?: fallback
    }

    private fun adjust(c:Int,s:Style):Int {
        val grey=Color.red(c)*.299f+Color.green(c)*.587f+Color.blue(c)*.114f
        fun f(x:Int)=(((grey+(x-grey)*s["saturation"]-128)*s["contrast"]+128)*s["lightness"]).byte()
        return Color.rgb(f(Color.red(c)),f(Color.green(c)),f(Color.blue(c)))
    }

    private fun plate(s:Style,n:Int):Bitmap {
        val p=IntArray(n*n)
        val shape=s.geometry
        val inv=1f/(.445f*n)
        val angle=Math.toRadians(s["angle"].toDouble())
        val lx=cos(angle).toFloat(); val ly=sin(angle).toFloat()
        val start=adjust(s.rgb("base"),s)
        val end=adjust(s.rgb("end"),s)
        val gradient=s.on("gradient")
        val glass=s.finish.glass
        val width=s["rim"]*2
        val depth=.06f+s["depth"]*.21f
        val shine=s["shine"]; val reflect=s["reflect"]
        val shadow=s["outside"]; val inner=s["inside"]
        val opacity=s["opacity"]
        val frost=if(glass) s["frost"] else 0f
        val grain=s["texture"]+if(glass) s["noise"] else 0f
        var seed=8431
        for(i in p.indices) {
            val x=(i%n+.5f-n*.5f)*inv; val y=(i/n+.5f-n*.5f)*inv
            val d=-shape.distance(x,y)
            val coverage=(d/inv+.5f).unit()
            val shade=(1f-shape.distance(x,y-.04f)/.12f).unit()
            val cast=shadow*shade*shade*.46f
            if (coverage==0f) {
                p[i]=(cast*255).byte() shl 24
                continue
            }
            var tint=if(gradient) mix(start,end,((x+y+2f)*.25f).unit()) else start
            var a=opacity
            if (glass) {
                val dx=shape.distance(x+inv,y)+d
                val dy=shape.distance(x,y+inv)+d
                val dot=(dx*lx+dy*ly)/max(inv*.01f,sqrt(dx*dx+dy*dy))
                val edge=(1f-d/depth).unit()
                val rim=if(width==0f) 0f else ((width-d)/inv+.5f).unit()
                val spec=max(dot,0f)
                val bounce=max(-dot,0f)
                val facing=(x*lx+y*ly).unit()
                val reflection=reflect*(bounce*bounce*edge*edge*.46f+max(y-.76f,0f)*.26f)
                val fresnel=edge*edge*edge
                val key=shine*(spec*spec*(fresnel*.42f+rim*.57f)+rim*.23f+
                    facing*facing*.19f+(1f-abs(y+.76f)/.22f).unit()*.065f)
                val light=(key+reflection+frost*.36f).unit()
                val dark=inner*(edge*(1f-rim)*(.46f+.5f*bounce)+.16f*(y+.9f).unit())
                tint=mix(tint,0xff071024.toInt(),dark/max(.001f,a+dark))
                a+=dark*(1f-a)
                tint=mix(tint,Color.WHITE,light/max(.001f,a+light*(1f-a)))
                a+=light*(1f-a)
            }
            seed=1664525*seed+1013904223
            val noise=grain*((seed ushr 24)-128)*.32f
            val finalA=a*coverage+cast*(1f-coverage)
            val k=a*coverage/max(.001f,finalA)
            p[i]=Color.argb((255*finalA).byte(),((Color.red(tint)+noise)*k).byte(),
                ((Color.green(tint)+noise)*k).byte(),((Color.blue(tint)+noise)*k).byte())
        }
        return bitmap(p,n)
    }

    fun inkMask(m:Mask,s:Style,playStore:Boolean=false):ByteArray {
        var a=m.alpha
        fun grow(input:ByteArray,r:Int):ByteArray {
            if(r==0) return input
            val src=try { Mat(m.n,m.n,CvType.CV_8UC1) } catch(_:UnsatisfiedLinkError){ return input }
            val dst=Mat()
            val size=abs(r)*2.0+1
            val kernel=Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE,Size(size,size))
            try {
                src.put(0,0,input)
                if(r>0) Imgproc.dilate(src,dst,kernel) else Imgproc.erode(src,dst,kernel)
                return ByteArray(input.size).also { dst.get(0,0,it) }
            } finally { src.release(); dst.release(); kernel.release() }
        }
        a=grow(a,(s["weight"]*m.n).roundToInt())
        val w=(s["stroke"]*m.n).roundToInt()
        if(s.on("outline") || w>0) {
            val thick=max(1,if(w==0) m.n/140 else w)
            val outer=grow(a,thick)
            a=if(s.on("outline")) {
                val hole=grow(a,-thick)
                ByteArray(a.size){(outer[it].u()-hole[it].u()).coerceAtLeast(0).toByte()}
            } else outer
        }
        val play=if(playStore) m.playSeparators else null
        val seams=play?.distances ?: m.seams
        val gap=if(play!=null) s.playGap*play.span*.5f else s["gap"]*m.n*.5f
        val edge=if(play!=null) .5f else 1f
        return if(gap==0f) a else ByteArray(a.size) {
            (a[it].u()*(seams[it].u()/8f-gap+edge).unit()).roundToInt().toByte()
        }
    }

    private fun logo(canvas:Canvas,art:Artwork,s:Style,n:Int,playStore:Boolean) {
        val m=art.mask
        val a=inkMask(m,s,playStore)
        var left=m.n; var top=m.n; var right=0; var bottom=0
        var sx=0.0; var sy=0.0; var weight=0.0
        val base=s.rgb("base")
        val color=if(s.on("auto")) {
            if(Color.luminance(base)>.36f && s["opacity"]>.55f) 0xff101426.toInt() else Color.WHITE
        } else s.rgb("ink")
        val source=if (s.on("originalColors")) art.color.pixels() else null
        val data=IntArray(a.size)
        val invert=if(s.on("invert")) 0xffffff else 0
        for(i in a.indices) {
            val v=a[i].u()
            if(v>32) {
                val x=i%m.n; val y=i/m.n
                left=min(left,x); top=min(top,y); right=max(right,x); bottom=max(bottom,y)
                sx+=x*v; sy+=y*v; weight+=v
            }
            val rgb=source?.get(i) ?: color
            data[i]=(v shl 24) or ((rgb xor invert) and 0xffffff)
        }
        if(weight==0.0) return
        val x=((left+right)*.4+.2*sx/weight+.5).toFloat()
        val y=((top+bottom)*.4+.2*sy/weight+.5).toFloat()
        val span=max(right-left+1,bottom-top+1)
        val shape=s.shape.takeIf {s.on("plate")}
        val scale=n*s["scale"]*(shape?.fit ?: 1f)/span
        val paint=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.alpha=(s["alpha"]*255).byte()
        val logo=bitmap(data,m.n)
        canvas.withTranslation(n*(.5f+s["x"]),n*(.5f+s["y"]+(shape?.offsetY ?: 0f))) {
            canvas.rotate(s["rotate"])
            canvas.scale(scale,scale)
            canvas.translate(-x,-y)
            fun shadow(power:Float,radius:Float,dy:Float,c:Int) {
                if(power<=0f) return
                val glow=Paint(paint)
                glow.colorFilter=PorterDuffColorFilter(c,PorterDuff.Mode.SRC_IN)
                glow.alpha=(paint.alpha*power).byte()
                glow.maskFilter=BlurMaskFilter(max(.5f,span*radius),BlurMaskFilter.Blur.NORMAL)
                canvas.drawBitmap(logo,0f,span*dy,glow)
            }
            shadow(s["logoShadow"],.038f,.032f,Color.BLACK)
            shadow(s["glow"],.086f,0f,color)
            canvas.drawBitmap(logo,0f,0f,paint)
        }
    }
}
