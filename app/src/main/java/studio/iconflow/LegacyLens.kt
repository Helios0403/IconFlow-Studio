package studio.iconflow

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES20.*
import android.opengl.GLUtils
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.max

// Pre-33 devices share one offscreen GL context. Reading pixels happens on
// the GL thread. The transparent Canvas plate remains usable if EGL is unavailable.
private const val SIDE=160
private const val VERTEX="""
attribute vec2 vertex;
varying vec2 coord;
void main() {
    coord=vertex*0.5+0.5;
    gl_Position=vec4(vertex,0.0,1.0);
}
"""
private object LegacyGl {
    val thread=Executors.newSingleThreadExecutor { Thread(it,"IconFlow-GL").apply { isDaemon=true } }.asCoroutineDispatcher()
    private val scope=CoroutineScope(thread+SupervisorJob())
    private var cleanup:Job?=null
    private var display=EGL_NO_DISPLAY
    private var surface=EGL_NO_SURFACE
    private var ctx=EGL_NO_CONTEXT
    private var program=0
    private var source:Bitmap?=null
    private var shape:Geometry?=null
    private val pixels=ByteBuffer.allocateDirect(SIDE*SIDE*4).order(ByteOrder.nativeOrder())
    private val vertices=ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f,-1f,1f,-1f,-1f,1f,1f,1f));position(0)
    }
    private fun shader(type:Int,code:String):Int {
        val id=glCreateShader(type)
        glShaderSource(id,code);glCompileShader(id)
        val state=IntArray(1)
        glGetShaderiv(id,GL_COMPILE_STATUS,state,0)
        check(state[0]==GL_TRUE){glGetShaderInfoLog(id)}
        return id
    }
    private fun initialize(fragment:String) {
        display=eglGetDisplay(EGL_DEFAULT_DISPLAY)
        check(eglInitialize(display,null,0,null,0))
        val configs=arrayOfNulls<EGLConfig>(1)
        val attrs=intArrayOf(EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE)
        check(eglChooseConfig(display,attrs,0,configs,0,1,IntArray(1),0))
        val config=requireNotNull(configs[0])
        ctx=eglCreateContext(display,config,EGL_NO_CONTEXT,intArrayOf(EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE),0)
        surface=eglCreatePbufferSurface(display,config,intArrayOf(EGL_WIDTH,SIDE,EGL_HEIGHT,SIDE,EGL_NONE),0)
        check(ctx!=EGL_NO_CONTEXT && surface!=EGL_NO_SURFACE && eglMakeCurrent(display,surface,surface,ctx))
        program=glCreateProgram()
        glAttachShader(program,shader(GL_VERTEX_SHADER,VERTEX))
        glAttachShader(program,shader(GL_FRAGMENT_SHADER,fragment))
        glBindAttribLocation(program,0,"vertex")
        glLinkProgram(program)
        val state=IntArray(1)
        glGetProgramiv(program,GL_LINK_STATUS,state,0)
        check(state[0]==GL_TRUE){glGetProgramInfoLog(program)}
        glUseProgram(program)
        val textures=IntArray(2)
        glGenTextures(2,textures,0)
        for(unit in textures.indices) {
            glActiveTexture(GL_TEXTURE0+unit)
            glBindTexture(GL_TEXTURE_2D,textures[unit])
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE)
        }
        glUniform1i(glGetUniformLocation(program,"wallpaper"),0)
        glUniform1i(glGetUniformLocation(program,"field"),1)
        glViewport(0,0,SIDE,SIDE)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0,2,GL_FLOAT,false,0,vertices)
    }
    private fun release() {
        if(display!=EGL_NO_DISPLAY) {
            eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT)
            if(surface!=EGL_NO_SURFACE) eglDestroySurface(display,surface)
            if(ctx!=EGL_NO_CONTEXT) eglDestroyContext(display,ctx)
            eglTerminate(display)
        }
        display=EGL_NO_DISPLAY;ctx=EGL_NO_CONTEXT;surface=EGL_NO_SURFACE;source=null;shape=null;program=0
    }
    fun render(fragment:String,b:Backdrop,at:Offset,size:Float,s:Style):Bitmap? {
        cleanup?.cancel()
        cleanup=scope.launch {delay(4500);release()}
        return try {
            if(program==0) initialize(fragment)
            if(shape!=s.geometry) {
                glActiveTexture(GL_TEXTURE1)
                GLUtils.texImage2D(GL_TEXTURE_2D,0,s.geometry.lensMap(),0)
                check(glGetError()==GL_NO_ERROR)
                shape=s.geometry
            }
            if(source!==b.image) {
                glActiveTexture(GL_TEXTURE0)
                GLUtils.texImage2D(GL_TEXTURE_2D,0,b.image,0)
                check(glGetError()==GL_NO_ERROR)
                source=b.image
            }
            val scale=max(b.rect.width/b.image.width,b.rect.height/b.image.height)
            val w=b.image.width*scale; val h=b.image.height*scale
            fun loc(name:String)=glGetUniformLocation(program,name)
            glUniform2f(loc("origin"),(at.x-b.rect.center.x)/w+.5f,(at.y-b.rect.center.y)/h+.5f)
            glUniform2f(loc("extent"),size/w,size/h)
            glUniform4f(loc("geometry"),0f,0f,s["depth"],s["inside"])
            glUniform4f(loc("optical"),s["bend"],s["distort"],s["blur"],s["aberration"])
            glDrawArrays(GL_TRIANGLE_STRIP,0,4)
            pixels.rewind()
            glReadPixels(0,0,SIDE,SIDE,GL_RGBA,GL_UNSIGNED_BYTE,pixels)
            check(glGetError()==GL_NO_ERROR)
            pixels.rewind()
            createBitmap(SIDE,SIDE).apply {copyPixelsFromBuffer(pixels)}
        } catch(e:Exception) {
            release()
            android.util.Log.w("IconFlow","Using Canvas glass",e)
            null
        }
    }
}

@Composable internal fun Modifier.legacyLens(b:Backdrop,s:Style):Modifier {
    val resources=LocalResources.current
    val code=remember(resources){ resources.openRawResource(R.raw.legacy_lens).bufferedReader().use {it.readText()} }
    var at by remember {mutableStateOf(Offset.Zero)}
    var side by remember {mutableFloatStateOf(0f)}
    val image by produceState<Bitmap?>(null,b,at,side,s) {
        if(side>0 && !b.rect.isEmpty) {
            delay(24)
            value=withContext(LegacyGl.thread) { LegacyGl.render(code,b,at,side,s) }
        }
    }
    return onGloballyPositioned { at=it.positionInRoot();side=it.size.width.toFloat() }.drawBehind {
        image?.let { drawImage(it.asImageBitmap(),dstSize=IntSize(size.width.toInt(),size.height.toInt())) }
    }
}
