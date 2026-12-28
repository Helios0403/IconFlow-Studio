package studio.iconflow

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Backdrop(val image:Bitmap,val rect:Rect)
val LocalPaper=staticCompositionLocalOf<Backdrop?> { null }

@Composable fun Wallpaper(image:Bitmap,modifier:Modifier,content:@Composable BoxScope.()->Unit) {
    var frame by remember { mutableStateOf(Rect.Zero) }
    Box(modifier.onGloballyPositioned { frame=Rect(it.positionInRoot(),it.size.toSize()) }) {
        Image(image.asImageBitmap(),null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
        CompositionLocalProvider(LocalPaper provides Backdrop(image,frame)) { content() }
    }
}

private const val shaderCode="""
uniform shader wallpaper;
uniform shader field;
uniform float fieldSize;
uniform float2 origin;
uniform float scale;
uniform float size;
uniform float4 optical;
uniform float4 geometry;
uniform float2 lightDir;

half4 main(float2 xy) {
    float2 p=(xy/size-0.5)/0.445;
    float3 sampleData=float3(field.eval(xy*(fieldSize/size)).rgb)*255.0;
    float d=(32.0-sampleData.b)/420.0;
    if(d>0.0) return half4(0.0);
    float2 normal=(sampleData.rg-128.0)/127.0;
    float lens=smoothstep(-0.09-geometry.z*0.42,0.0,d);
    float fresnel=pow(lens,3.0);
    float2 bend=normal*(lens*optical.x*0.14+fresnel*optical.y*0.06)+p*optical.x*0.025;
    float2 uv=origin+(xy-bend*size)*scale;
    float blur=size*scale*optical.z*0.085;
    half4 col=wallpaper.eval(uv)*0.20;
    for(int i=0;i<8;i++){
        float a=float(i)*2.399963;
        float2 delta=float2(cos(a),sin(a))*blur*sqrt((float(i)+1.0)/8.0);
        col+=wallpaper.eval(uv+delta)*0.10;
    }
    float2 fringe=normal*optical.w*fresnel*size*scale*0.018;
    col.r=mix(col.r,wallpaper.eval(uv+fringe).r,half(optical.w*lens));
    col.b=mix(col.b,wallpaper.eval(uv-fringe).b,half(optical.w*lens));
    float l=clamp(dot(normal,lightDir),0.0,1.0);
    col.rgb*=half(1.0-geometry.w*lens*(1.0-l)*0.2);
    col.rgb+=half3(fresnel*l*l*0.17);
    return col*half(clamp(-d*size*0.445,0.0,1.0));
}
"""

@RequiresApi(33)
internal class Lens(wallpaper:Bitmap,s:Style,field:Bitmap=s.geometry.lensMap()) {
    private val shader=RuntimeShader(shaderCode).apply {
        setInputShader("wallpaper",BitmapShader(wallpaper,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP))
        setInputBuffer("field",BitmapShader(field,Shader.TileMode.CLAMP,Shader.TileMode.CLAMP).apply {
            filterMode=BitmapShader.FILTER_MODE_LINEAR
        })
        setFloatUniform("fieldSize",field.width.toFloat())
        setFloatUniform("geometry",0f,0f,s["depth"],s["inside"])
        setFloatUniform("optical",s["bend"],s["distort"],s["blur"],s["aberration"])
        val angle=Math.toRadians(s["angle"].toDouble())
        setFloatUniform("lightDir",kotlin.math.cos(angle).toFloat(),kotlin.math.sin(angle).toFloat())
    }
    private val paint=Paint().also { it.shader=shader }
    fun draw(c:android.graphics.Canvas,at:Offset,b:Backdrop,size:Float) {
        if(b.rect.isEmpty) return
        val scale=max(b.rect.width/b.image.width,b.rect.height/b.image.height)
        shader.setFloatUniform("scale",1/scale)
        shader.setFloatUniform("origin",(at.x-b.rect.center.x)/scale+b.image.width/2f,
            (at.y-b.rect.center.y)/scale+b.image.height/2f)
        shader.setFloatUniform("size",size)
        c.drawRect(0f,0f,size,size,paint)
    }
}

@Composable fun Modifier.liquid(s:Style):Modifier {
    val b=LocalPaper.current
    if(b==null || !s.finish.glass || !s.on("plate") ) return this
    if(Build.VERSION.SDK_INT<33) return key(s.geometry) { legacyLens(b,s) }
    val shape=s.geometry
    val map by key(shape) {
        produceState<Bitmap?>(null) { value=withContext(Dispatchers.Default){ shape.lensMap() } }
    }
    val field=map ?: return this
    val lens=remember(b.image,s,field) { runCatching { Lens(b.image,s,field) }.getOrNull() }
    var position by remember { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { position=it.positionInRoot() }.drawBehind {
        if(drawContext.canvas.nativeCanvas.isHardwareAccelerated)
            lens?.draw(drawContext.canvas.nativeCanvas,position,b,size.width)
    }
}
