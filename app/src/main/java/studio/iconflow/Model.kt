package studio.iconflow

import android.graphics.Bitmap
import org.json.JSONObject

data class AppIcon(val id: String, val label: String, val version: Long, val updated: Long) {
    val pkg get() = id.substringBefore('/')
    val isPlayStore get() = pkg=="com.android.vending"
    val stamp get() = "$id:$version:$updated"
}

data class Layers(val original: Bitmap, val front: Bitmap? = null,
                  val back: Bitmap? = null, val mono: Bitmap? = null)

enum class Method { AUTO, MONO, FOREGROUND, VISION, ALPHA, LIBRARY, ML, MANUAL }
const val REVIEW = .72f
data class Quality(val method: Method, val confidence: Float, val detail: String)
data class Mask(val n: Int, val alpha: ByteArray, val seams: ByteArray, val info: Quality) {
    init { require(alpha.size == n*n && seams.size == n*n) }
    internal val playSeparators by lazy { PlaySeparators.from(this) }
}
data class Artwork(val original: Bitmap, val color: Bitmap, val mask: Mask)

enum class Finish(val title: String, val ru: String) {
    LIQUID("Liquid Glass","Liquid Glass"), CLEAR("Clear Glass","Чистое стекло"),
    FROST("Frosted Glass","Матовое стекло"), DARK("Dark Glass","Тёмное стекло"),
    TINT("Tinted Glass","Цветное стекло"), MONO("Monochrome","Монохром"),
    MATERIAL("Material You","Material You"), GRADIENT("Gradient","Градиент"),
    FLAT("Flat","Сплошной цвет"), ORIGINAL("Original","Оригинал");
    val glass get() = ordinal <= TINT.ordinal
}

// Colors are exact 24-bit RGB integers. Sliders and toggles share the same sparse
// value map so an override can be removed without copying unrelated global fields.
data class Style(val values: Map<String, Float> = emptyMap()) {
    operator fun get(k: String):Float = if(k=="playGap") playGap else values[k] ?: defaults[k] ?: 0f
    fun on(k: String) = get(k) > .5f
    fun rgb(k: String) = get(k).toInt() or (255 shl 24)
    val playGap get() = values["playGap"] ?: if (get("gap")==0f) 0f else .056f
    val finish get() = Finish.entries.getOrElse(get("finish").toInt()) { Finish.LIQUID }
    fun set(k: String, x: Number) = Style(values + (k to x.toFloat()))
    fun merge(local: Style) = Style(values + local.values)
    fun json() = JSONObject(values).toString()
    companion object {
        val defaults = mapOf("plate" to 1f, "base" to 0xd8efff.toFloat(), "end" to 0x5942db.toFloat(),
            "opacity" to .19f, "shape" to 2f, "radius" to .2f, "lightness" to 1f, "saturation" to 1f,
            "contrast" to 1f, "ink" to 0xffffff.toFloat(), "alpha" to .97f, "scale" to .57f,
            "gap" to .014f, "logoShadow" to .2f, "blur" to .36f, "bend" to .56f,
            "distort" to .42f, "depth" to .57f, "rim" to .011f, "shine" to .84f,
            "angle" to 235f, "reflect" to .48f, "inside" to .28f, "outside" to .42f,
            "frost" to .14f, "noise" to .05f)
        fun parse(json: String?): Style {
            if (json.isNullOrBlank()) return Style()
            val obj = JSONObject(json)
            val values=obj.keys().asSequence().associateWith { obj.getDouble(it).toFloat() }
            // In 1.0, a custom radius without an explicit shape meant a rounded square.
            return if ("radius" in values && "shape" !in values) Style(values+("shape" to 0f)) else Style(values)
        }
        fun preset(f: Finish, accent: Int = 0x93d8ff, onAccent: Int = 0x102336): Style {
            val s = Style().set("finish", f.ordinal)
            return when(f) {
                Finish.CLEAR -> s.set("opacity", .05).set("blur", .05).set("frost",0).set("shine",.97)
                Finish.FROST -> s.set("opacity", .32).set("blur", .96).set("frost", .68).set("noise",.23)
                Finish.DARK -> s.set("base",0x081024).set("opacity",.67).set("shine",.66)
                Finish.TINT -> s.set("base",0x8561fa).set("opacity",.49).set("aberration",.32)
                Finish.MONO -> s.set("base",0x090a0d).set("opacity",1)
                Finish.MATERIAL -> s.set("base",accent and 0xffffff).set("ink",onAccent and 0xffffff)
                    .set("opacity",1).set("shape",1).set("logoShadow",0)
                Finish.GRADIENT -> s.set("base",0x2ad9dd).set("opacity",1).set("gradient",1)
                Finish.FLAT -> s.set("base",0x2353ae).set("opacity",1).set("logoShadow",0).set("outside",0)
                else -> s
            }
        }
    }
}

fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it,0,width,0,0,width,height) }
fun Byte.u() = toInt() and 255
fun Int.a() = this ushr 24
fun bitmap(pixels: IntArray, n: Int) = Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
