package studio.iconflow

import android.graphics.Bitmap
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.*

fun interface LocalSegmenter { fun segment(app: AppIcon, image: Bitmap): Mask? }

object Vision {
    fun extract(app: AppIcon, layers: Layers, method: Method = Method.AUTO,
                library: () -> Bitmap? = { null }, ml: LocalSegmenter? = null): Artwork {
        val n = layers.original.width
        val base = layers.original
        fun fromAlpha(image: Bitmap, kind: Method): Artwork {
            val p = image.pixels()
            val a = ByteArray(p.size) { p[it].a().toByte() }
            val ratio = a.count { it.u() > 100 }.toFloat()/a.size
            val rim = (0 until n).count { a[it].u()>100 || a[n*n-1-it].u()>100 ||
                a[it*n].u()>100 || a[it*n+n-1].u()>100 }
            val confidence = when {
                ratio < .008 || ratio > .81 -> .19f
                kind == Method.MONO || kind == Method.LIBRARY -> .99f
                ratio > .59 || rim > n/5 -> .49f
                else -> .93f
            }
            val info = Quality(kind,confidence,"α ${(ratio*100).roundToInt()}% · $rim/$n")
            val mask = if (kind == Method.FOREGROUND && confidence >= REVIEW)
                segment(p,n,true).copy(info=info) else Mask(n,a,ByteArray(a.size){ -1 },info)
            return Artwork(base, if(kind == Method.MONO) layers.front ?: base else image, mask)
        }
        if (method == Method.ALPHA) return fromAlpha(base,method)
        if (method == Method.MONO || method == Method.AUTO) layers.mono?.let {
            val native = fromAlpha(it,Method.MONO)
            if (method == Method.MONO || (native.mask.info.confidence >= REVIEW &&
                app.pkg != "com.android.vending")) return native
        }
        if (method == Method.FOREGROUND || method == Method.AUTO) layers.front?.let {
            val fg = fromAlpha(it,Method.FOREGROUND)
            if (method == Method.FOREGROUND || fg.mask.info.confidence >= REVIEW) return fg
        }
        if (method == Method.LIBRARY) return fromAlpha(requireNotNull(library()), method)
        if (method == Method.ML) return Artwork(base,base,requireNotNull(ml?.segment(app,base)))
        val vision = segment(base.pixels(),n)
        if (method==Method.AUTO && vision.info.confidence<REVIEW && app.pkg=="com.android.vending") {
            layers.mono?.let { return fromAlpha(it,Method.MONO) }
        }
        if (method == Method.AUTO && vision.info.confidence < REVIEW) {
            library()?.let { return fromAlpha(it,Method.LIBRARY) }
            ml?.segment(app,base)?.takeIf { it.info.confidence > vision.info.confidence }?.let {
                return Artwork(base,base,it)
            }
        }
        return Artwork(base,base,vision)
    }

    fun segment(p: IntArray, n: Int, alphaOnly: Boolean = false): Mask =
        Segmentation(p,n).use { it.run(alphaOnly) }
}

// Each worker owns native allocations only for one pass. No Mat escapes to the cache.
private class Segmentation(val p: IntArray,val n: Int) : AutoCloseable {
    private val owned = mutableListOf<Mat>()
    private fun Mat.keep() = also { owned.add(it) }
    private fun mat() = Mat().keep()
    private fun Mat.bytes() = ByteArray(n*n).also { get(0,0,it) }
    private val colors = ByteArray(p.size*3)
    override fun close() { owned.asReversed().forEach { it.release() } }
    private fun distance(i: Int,j: Int): Int {
        val l = colors[i*3].u()-colors[j*3].u()
        val a = colors[i*3+1].u()-colors[j*3+1].u()
        val b = colors[i*3+2].u()-colors[j*3+2].u()
        return l*l+a*a+b*b
    }

    fun run(alphaOnly: Boolean): Mask {
        require(p.size == n*n && n >= 32)
        val rgb = Mat(n,n,CvType.CV_8UC3).keep()
        rgb.put(0,0,ByteArray(p.size*3) { (p[it/3] ushr (16-it%3*8)).toByte() })
        val lab = mat()
        Imgproc.cvtColor(rgb,lab,Imgproc.COLOR_RGB2Lab)
        lab.get(0,0,colors)
        val gray = mat()
        Imgproc.cvtColor(rgb,gray,Imgproc.COLOR_RGB2GRAY)
        val edge = mat()
        Imgproc.Canny(gray,edge,52.0,126.0)
        val canny = edge.bytes()
        val threshold = mat()
        Imgproc.adaptiveThreshold(gray,threshold,255.0,Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
            Imgproc.THRESH_BINARY_INV, (n/12) or 1, 6.0)
        val detail = threshold.bytes()
        val outer = ArrayList<Int>()
        fun scan(start: Int, step: Int) {
            for (j in 0 until n) {
                val i = start+j*step
                if (p[i].a() >= 210) { outer.add(i); return }
            }
        }
        for (x in 0 until n) {
            scan(x,n); scan(p.size-n+x,-n); scan(x*n,1); scan(x*n+n-1,-1)
        }
        val opaque = p.count { it.a() > 100 }.toFloat()/p.size
        val bg = outer.groupBy { p[it] and 0xf0f0f0 }.maxByOrNull { it.value.size }?.value?.first() ?: 0
        var uniform = outer.count { distance(it,bg) < 32*32 }.toFloat()/max(1,outer.size)
        val useAlpha = alphaOnly || opaque < .54f
        // Use the four corners only when the interpolated background explains
        // almost the entire border. This rejects photos and colored edge logos.
        fun gradientDistance(i:Int):Int {
            val x=(i%n).toFloat()/(n-1)
            val y=(i/n).toFloat()/(n-1)
            var d=0f
            for(k in 0..2) {
                val top=colors[k].u()*(1-x)+colors[3*(n-1)+k].u()*x
                val bottom=colors[3*(p.size-n)+k].u()*(1-x)+colors[3*(p.size-1)+k].u()*x
                val v=colors[3*i+k].u()-top*(1-y)-bottom*y
                d+=v*v
            }
            return d.roundToInt()
        }
        val gradient=!useAlpha && opaque>.97f && uniform<.99f &&
            outer.count { gradientDistance(it)<18*18 } > outer.size*.96
        if(gradient) uniform=.91f
        val alpha = ByteArray(p.size)
        var activity = 0
        for (i in p.indices) {
            val d = if(gradient) gradientDistance(i) else distance(i,bg)
            if (detail[i].u()>0 && canny[i].u()>0) activity++
            val fg = when {
                useAlpha -> 1f
                d < 13*13 -> 0f
                d > 42*42 -> 1f
                else -> (sqrt(d.toFloat())-13f)/29f
            }
            alpha[i] = (p[i].a()*fg).roundToInt().toByte()
        }
        val bin = Mat(n,n,CvType.CV_8UC1).keep()
        bin.put(0,0,ByteArray(p.size){ if(alpha[it].u()>90) -1 else 0 })
        // A padded fill reaches all exterior edges. Keep background-colored
        // enclosed counters transparent even after morphological cleaning.
        val flood = mat()
        Core.copyMakeBorder(bin,flood,1,1,1,1,Core.BORDER_CONSTANT,Scalar(0.0))
        Imgproc.floodFill(flood,mat(),Point(0.0,0.0),Scalar(128.0))
        val bgMap = flood.submat(1,n+1,1,n+1).keep().bytes()
        var holes = 0
        for (i in p.indices) {
            if (bgMap[i].u()==0 && p[i].a()>100) holes++
            if (bgMap[i].u()==128 && alpha[i].u()<52) alpha[i]=0
        }
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE,Size(3.0,3.0)).keep()
        Imgproc.morphologyEx(bin,bin,Imgproc.MORPH_CLOSE,kernel)
        val labels = mat()
        val stats = mat()
        val count = Imgproc.connectedComponentsWithStats(bin,labels,stats,mat())
        val component = IntArray(p.size)
        labels.get(0,0,component)
        val counts = IntArray(count) { stats.get(it,Imgproc.CC_STAT_AREA)[0].toInt() }
        val minArea = max(2,p.size/18000)
        for (i in component.indices) {
            val k = component[i]
            if (k>0 && counts[k]<minArea) alpha[i]=0
        }
        val contours = ArrayList<MatOfPoint>()
        Imgproc.findContours(bin,contours,mat(),Imgproc.RETR_CCOMP,Imgproc.CHAIN_APPROX_SIMPLE)
        contours.forEach { it.release() }
        val area = alpha.count { it.u()>90 }.toFloat()/p.size
        val texture = activity.toFloat()/p.size
        val score = when {
            area < .008f || area > .81f -> .21f
            texture > .042f || count > 45 || contours.size > 72 -> .37f
            useAlpha -> .86f
            uniform < .48f || area > .64f -> .52f
            else -> min(.96f,.66f+uniform*.3f)
        }
        val quality = Quality(if (useAlpha) Method.ALPHA else Method.VISION,score,
            "α ${(area*100).roundToInt()}% · LAB ${(uniform*100).roundToInt()}% · CC ${count-1} · ◯ ${contours.size} · ∅ $holes")
        val seams = ByteArray(p.size){-1}
        if (area<.008f) return Mask(n,ByteArray(p.size){ p[it].a().toByte() },seams,quality)
        if (texture<.042f && count<45) separate(alpha,seams,area)
        if (!useAlpha) {
            bin.put(0,0,alpha)
            Imgproc.GaussianBlur(bin,bin,Size(3.0,3.0),.55)
            bin.get(0,0,alpha)
        }
        return Mask(n,alpha,seams,quality)
    }

    // Only hard boundaries between sizeable color clusters can become seams.
    // The mask is never cut here. Distance in eighth-pixels supports live adjustment.
    private fun separate(alpha: ByteArray, seams: ByteArray, area: Float) {
        val samples = ArrayList<Int>()
        for (y in 1 until n step max(1,n/56))
            for (x in 1 until n step max(1,n/56)) if (alpha[y*n+x].u()>216) samples.add(y*n+x)
        if (samples.size < 16) return
        val matrix = Mat(samples.size,3,CvType.CV_32F).keep()
        matrix.put(0,0, FloatArray(3*samples.size) { colors[3*samples[it/3]+it%3].u().toFloat() })
        val centers = mat()
        val k = 6
        Core.kmeans(matrix,k,mat(),TermCriteria(TermCriteria.COUNT+TermCriteria.EPS,12,1.0),
            1,Core.KMEANS_PP_CENTERS,centers)
        val palette = FloatArray(k*3)
        centers.get(0,0,palette)
        val tags = IntArray(p.size){-1}
        val freq = IntArray(k)
        for (i in p.indices) if (alpha[i].u()>160) {
            var best = Float.MAX_VALUE
            for (j in 0 until k) {
                val dl = colors[i*3].u()-palette[j*3]
                val da = colors[i*3+1].u()-palette[j*3+1]
                val db = colors[i*3+2].u()-palette[j*3+2]
                val d = dl*dl+da*da+db*db
                if (d<best) { best=d; tags[i]=j }
            }
            freq[tags[i]]++
        }
        val line = ByteArray(p.size){-1}
        fun boundary(i: Int,j: Int) {
            val a=tags[i]; val b=tags[j]
            if (a<0 || b<0 || a==b || min(freq[a],freq[b]) < p.size*area*.023f) return
            val da=palette[3*a+1]-palette[3*b+1]
            val db=palette[3*a+2]-palette[3*b+2]
            // Brightness-only changes are usually bevels or drop shadows.
            if (da*da+db*db>29*29 && distance(i,j)>42*42) line[(i+j)/2]=0
        }
        for (y in 1 until n-1) for (x in 1 until n-1) {
            val i=y*n+x
            boundary(i-1,i+1); boundary(i-n,i+n)
        }
        if (line.none { it.toInt()==0 }) return
        val field=Mat(n,n,CvType.CV_8UC1).keep()
        field.put(0,0,line)
        val dist=mat()
        Imgproc.distanceTransform(field,dist,Imgproc.DIST_L2,3)
        val f=FloatArray(p.size)
        dist.get(0,0,f)
        for (i in f.indices) seams[i]=(f[i]*8).roundToInt().coerceAtMost(255).toByte()
    }
}
