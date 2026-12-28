package studio.iconflow

import android.graphics.Bitmap
import android.util.LruCache
import kotlin.math.*

// IDs are part of saved styles. The three IDs from 1.0 retain their meaning.
enum class IconShape(val id:Int, val en:String, val ru:String, val fit:Float=1f, val offsetY:Float=0f) {
    ONE_UI(2,"One UI","One UI"),
    CIRCLE(1,"Circle","Круг",.96f),
    ROUNDED(0,"Rounded","Скруглённый"),
    SQUARE(3,"Square","Квадрат"),
    DROP(4,"Teardrop","Капля",.96f),
    PILL(5,"Pill","Пилюля",.84f),
    HEXAGON(6,"Hexagon","Шестиугольник",.9f),
    DIAMOND(7,"Diamond","Ромб",.77f),
    FLOWER(8,"Flower","Цветок",.88f),
    STAR(9,"Star","Звезда",.58f),
    HEART(10,"Heart","Сердце",.74f,-.044f),
    SHIELD(11,"Shield","Щит",.86f,-.023f);

    companion object {
        fun fromId(id:Int)=entries.firstOrNull { it.id==id } ?: ONE_UI
    }
}

val Style.shape get() = IconShape.fromId(this["shape"].toInt())
val Style.geometry: Geometry get() = when(val type=shape) {
    IconShape.ROUNDED -> Geometry(type,radius=this["radius"].coerceIn(0f,.5f)*2)
    IconShape.DROP -> Geometry(type,direction=this["corner"].toInt().coerceIn(0,3))
    IconShape.PILL -> Geometry(type,direction=if(on("vertical")) 1 else 0)
    else -> Geometry(type)
}

// Samsung framework-res, config_icon_mask. The system uses a 100 × 100
// viewport, leaving one unit clear along each side. See the SVG and provenance
// in the test resources and DEVELOPMENT.md. Keep all four sets of handles.
private object OneUiTile {
    private const val HALF = 50.0
    private const val R = 49.0
    private const val STEPS = 2048

    // Lengths of the tangents at the top/bottom and left/right midpoints.
    private val topRight    = Corner(77.063 - HALF, HALF - 6.935)
    private val topLeft     = Corner(HALF - 22.935, HALF - 6.935)
    private val bottomLeft  = Corner(HALF - 22.935, 93.063 - HALF)
    private val bottomRight = Corner(77.063 - HALF, 93.063 - HALF)

    fun distance(x: Float, y: Float): Float {
        val corner = if (y < 0f) {
            if (x < 0f) topLeft else topRight
        } else {
            if (x < 0f) bottomLeft else bottomRight
        }
        return corner.distance(abs(x), abs(y))
    }

    private class Corner(hx: Double, hy: Double) {
        private val edge = FloatArray(STEPS + 1)
        private val normalScale = FloatArray(STEPS + 1)

        // Cubic from (R,0) to (0,R) with controls (R,hy) and (hx,R).
        private fun axis(t: Double, h: Double) = t * (3*h + t * (3*R - 6*h + t * (3*h - 2*R)))
        private fun derivative(t: Double, h: Double) = 3 * (1 - t) * (h * (1 - t) + 2 * (R - h) * t)

        init {
            // Index each quadrant by y/(x+y). Folding at 45 degrees would
            // discard the different horizontal and vertical curvature.
            for (i in 0..STEPS) {
                val ratio = i.toDouble() / STEPS
                var lo = 0.0
                var hi = 1.0
                repeat(28) {
                    val t = (lo + hi) / 2
                    val x = axis(1 - t, hx)
                    val y = axis(t, hy)
                    if (y < ratio * (x + y)) lo = t else hi = t
                }
                val t = (lo + hi) / 2
                val nx = derivative(t, hy)
                val ny = derivative(1 - t, hx)
                edge[i] = ((axis(1 - t, hx) + axis(t, hy)) / HALF).toFloat()
                normalScale[i] = (((1 - ratio) * nx + ratio * ny) / hypot(nx, ny)).toFloat()
            }
        }

        fun distance(u: Float, v: Float): Float {
            val sum = u + v
            if (sum == 0f) return -(R / HALF).toFloat()
            val index = v / sum * STEPS
            val i = min(index.toInt(), STEPS - 1)
            val t = index - i
            val boundary = edge[i] + t * (edge[i + 1] - edge[i])
            val scale = normalScale[i] + t * (normalScale[i + 1] - normalScale[i])
            return (sum - boundary) * scale
        }
    }
}

// Coordinates run from -1 to 1 across the plate. Negative distances are inside.
// Previews, CPU export, both lens backends and the picker share this geometry.
data class Geometry(val type:IconShape,val radius:Float=.40f,val direction:Int=0) {
    private fun length(x:Float,y:Float)=sqrt(x*x+y*y)
    private fun box(x:Float,y:Float,r:Float):Float {
        val a=x-1f+r; val b=y-1f+r
        return length(max(0f,a),max(0f,b))+min(max(a,b),0f)-r
    }
    private fun smoothMax(a:Float,b:Float,k:Float):Float {
        val d=max(k-abs(a-b),0f)
        return max(a,b)+d*d/(4*k)
    }

    fun distance(x:Float,y:Float):Float {
        val u=abs(x); val v=abs(y)
        return when(type) {
            IconShape.ONE_UI -> OneUiTile.distance(x,y)
            IconShape.CIRCLE -> length(x,y)-1f
            IconShape.ROUNDED -> box(u,v,radius)
            IconShape.SQUARE -> box(u,v,.018f)
            IconShape.DROP -> {
                val sharp=(x>=0f)==(direction==0 || direction==3) &&
                    (y>=0f)==(direction==0 || direction==1)
                if(sharp) box(u,v,.065f) else length(x,y)-1f
            }
            IconShape.PILL -> if(direction==0) length(max(0f,u-.29f),v)-.71f
                else length(u,max(0f,v-.29f))-.71f
            IconShape.HEXAGON -> {
                // Fold into a single sector of a regular, flat-topped hexagon.
                val t=max(0f,.8660254f*u-.5f*v)
                val a=(u-1.7320508f*t)*1.125f
                val b=(v+t)*1.125f-.8660254f
                val dx=max(0f,abs(a)-.5f)
                (length(dx,b)*sign(b)-.125f)/1.125f
            }
            IconShape.DIAMOND -> {
                val a=.7071068f*(u+v)
                val b=.7071068f*abs(u-v)
                val r=.145f
                val side=.7071068f*(1f-r)+r
                box(a/side,b/side,r/side)*side
            }
            IconShape.FLOWER -> {
                val r=length(x,y)
                if(r<.1f) return r-.91f
                // cos(8θ) via repeated double angles, avoiding trig in the pixel loop.
                val c2=(x*x-y*y)/(r*r)
                val c4=2*c2*c2-1
                val c8=2*c4*c4-1
                (r-.916f-.084f*c8)/sqrt(1f+.54f*(1f-c8*c8))
            }
            IconShape.STAR -> {
                // Four concave arcs, softening their intersections near the tips.
                val a=smoothMax(x,-x,.09f)
                val b=smoothMax(y,-y,.09f)
                smoothMax(1.258f-length(1.26f-a,1.26f-b),length(x,y)-1f,.045f)
            }
            IconShape.HEART -> {
                val a=smoothMax(x,-x,.105f)
                val dx=a-.445f; val dy=y+.375f
                // The two arcs transition into tangent sides towards the lower tip.
                if(.738f*dy<.675f*dx) length(dx,dy)-.555f
                else .738f*dx+.675f*dy-.555f
            }
            IconShape.SHIELD -> {
                val a=smoothMax(x,-x,.095f)
                val crown=-y-.987f+.276f*a*a
                val lower=length(a+.55f,max(0f,y+.40f))-1.51f
                smoothMax(crown,lower,.19f)
            }
        }
    }

    fun silhouette(n:Int):Bitmap {
        val inv=2f/n
        return bitmap(IntArray(n*n) {
            val d=distance((it%n+.5f)*inv-1,(it/n+.5f)*inv-1)
            val a=((.5f-d/inv)*255).roundToInt().coerceIn(0,255)
            (a shl 24) or 0xffffff
        },n)
    }

    // R/G store the outward unit normal, B stores the signed edge distance.
    // 255 indicates a fully interior pixel. The shader needs only the outer band.
    fun lensMap():Bitmap = synchronized(maps) {
        maps.get(this)?.let { return it }
        val n=MAP_SIZE
        val inv=1f/(.445f*n)
        val pixels=IntArray(n*n)
        for(i in pixels.indices) {
            val x=(i%n+.5f-n*.5f)*inv
            val y=(i/n+.5f-n*.5f)*inv
            val d=distance(x,y)
            val dx=distance(x+inv,y)-distance(x-inv,y)
            val dy=distance(x,y+inv)-distance(x,y-inv)
            val k=127f/max(length(dx,dy),.00001f)
            val red=128+(k*dx).roundToInt()
            val green=128+(k*dy).roundToInt()
            val blue=(32-d*420).roundToInt().coerceIn(0,255)
            pixels[i]=(255 shl 24) or (red shl 16) or (green shl 8) or blue
        }
        bitmap(pixels,n).also { maps.put(this,it) }
    }
    companion object {
        const val MAP_SIZE=256
        private val maps= LruCache<Geometry,Bitmap>(12)
    }
}
