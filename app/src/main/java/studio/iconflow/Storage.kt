package studio.iconflow

import android.content.Context
import android.graphics.*
import androidx.core.graphics.createBitmap
import androidx.core.content.edit
import android.net.Uri
import android.util.LruCache
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import com.caverock.androidsvg.SVG
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.opencv.android.OpenCVLoader
import org.opencv.core.Core
import java.io.*
import java.security.MessageDigest
import java.util.zip.*

@Entity data class Preset(@PrimaryKey val name: String, val json: String)
@Entity data class Custom(@PrimaryKey val id: String, val overrides: String, val mask: ByteArray?, val revision: Long)
data class Link(val id: String,val overrides: String,val revision: Long,val painted: Boolean) {
    val style by lazy { Style.parse(overrides) }
}
@Dao interface StudioDao {
    @Query("SELECT * FROM Preset ORDER BY name") fun presets(): Flow<List<Preset>>
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun save(p: Preset)
    @Delete suspend fun remove(p: Preset)
    @Query("SELECT id, overrides, revision, mask IS NOT NULL AS painted FROM Custom") fun links(): Flow<List<Link>>
    @Query("SELECT mask FROM Custom WHERE id=:id AND revision=:rev") suspend fun mask(id:String,rev:Long):ByteArray?
    @Insert(onConflict=OnConflictStrategy.REPLACE) suspend fun save(edit:Custom)
    @Query("DELETE FROM Custom WHERE id=:id") suspend fun reset(id:String)
}
@Database(entities=[Preset::class,Custom::class],version=1)
abstract class StudioDb:RoomDatabase() { abstract fun dao():StudioDao }
val Context.preferences by preferencesDataStore("studio")
val styleKey=stringPreferencesKey("style")
val themeKey=stringPreferencesKey("theme")
val langKey=stringPreferencesKey("lang")
val paperKey=stringPreferencesKey("paper")
val resolutionKey=intPreferencesKey("export")

object Images {
    fun decode(context:Context,uri:Uri,maxSide:Int,logo:Boolean=false):Bitmap {
        fun input()=requireNotNull(context.contentResolver.openInputStream(uri)).buffered()
        val svg=input().use { String(it.readNBytesCompat(512)).contains("<svg",true) }
        val picture=if(svg && logo) {
            val vector=input().use { SVG.getFromInputStream(it) }
            createBitmap(maxSide,maxSide).also {
                vector.setDocumentWidth("100%"); vector.setDocumentHeight("100%")
                vector.renderToCanvas(Canvas(it))
            }
        } else {
            val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
            input().use { BitmapFactory.decodeStream(it,null,opts) }
            require(opts.outWidth>0 && opts.outHeight>0)
            opts.inJustDecodeBounds=false
            opts.inSampleSize=1
            while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>maxSide*1.35)
                opts.inSampleSize*=2
            input().use { requireNotNull(BitmapFactory.decodeStream(it,null,opts)) }
        }
        if(!logo || picture.width==maxSide && picture.height==maxSide) return picture
        val scale=maxSide.toFloat()/maxOf(picture.width,picture.height)
        val x=(maxSide-picture.width*scale)/2
        val y=(maxSide-picture.height*scale)/2
        return createBitmap(maxSide,maxSide).also {
            Canvas(it).drawBitmap(picture,null,RectF(x,y,maxSide-x,maxSide-y),Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    private fun InputStream.readNBytesCompat(n:Int):ByteArray {
        val b=ByteArray(n)
        val count=read(b)
        return b.copyOf(count.coerceAtLeast(0))
    }

    fun pack(art:Artwork):ByteArray {
        val buffer=ByteArrayOutputStream()
        DataOutputStream(DeflaterOutputStream(buffer)).use { out ->
            with(art.mask) {
                out.writeInt(n); out.writeUTF(info.method.name); out.writeFloat(info.confidence)
                out.writeUTF(info.detail); out.write(alpha); out.write(seams)
            }
            check(art.color.compress(Bitmap.CompressFormat.PNG,100,out))
        }
        return buffer.toByteArray()
    }
    fun unpack(data:ByteArray,original:Bitmap):Artwork {
        DataInputStream(InflaterInputStream(data.inputStream())).use {
            val n=it.readInt()
            require(n in 32..1024)
            val info=Quality(Method.valueOf(it.readUTF()),it.readFloat(),it.readUTF())
            val mask=Mask(n,ByteArray(n*n).also(it::readFully),ByteArray(n*n).also(it::readFully),info)
            val color=requireNotNull(BitmapFactory.decodeStream(it))
            require(color.width==n && color.height==n)
            return Artwork(original,color,mask)
        }
    }
}

class Engine(private val context:Context, private val dao:StudioDao,
             val catalog: IconSource=Catalog(context),
             private val segmenter: LocalSegmenter?=null,
             cvLoader:()->Boolean = { OpenCVLoader.initLocal() }) {
    val workers=Dispatchers.Default.limitedParallelism(if(Runtime.getRuntime().maxMemory()>256L*1024*1024) 3 else 2)
    private val cache=File(context.cacheDir,"cut-v2").apply { mkdirs() }
    private val cv by lazy { cvLoader().also { if(it) Core.setNumThreads(1) } }
    private val budget=(Runtime.getRuntime().maxMemory()/10).coerceAtMost(36L*1024*1024).toInt()
    private val cuts=object:LruCache<String,Artwork>(budget) {
        override fun sizeOf(key:String,value:Artwork) = value.original.byteCount+value.color.byteCount+value.mask.alpha.size*2
    }
    private val thumbs=object:LruCache<Pair<String,Style>,Bitmap>(budget) {
        override fun sizeOf(key:Pair<String,Style>,value:Bitmap)=value.byteCount
    }
    private val versions=context.getSharedPreferences("library",Context.MODE_PRIVATE)
    var libraryVersion=versions.getLong("revision",0L)
        private set

    suspend fun addMasks(uris:List<Uri>,apps:List<AppIcon>)=withContext(Dispatchers.IO) {
        val keys=apps.flatMap { listOf(it.id.replace('/','_'),it.pkg) }.toSet()
        val dir=File(context.filesDir,"masks").apply { mkdirs() }
        var count=0
        for(uri in uris) {
            ensureActive()
            runCatching {
                val name=context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                    null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null } ?: return@runCatching
                val id=name.substringBeforeLast(".")
                val ext=name.substringAfterLast(".").lowercase()
                if(id !in keys || ext !in listOf("png","svg")) return@runCatching
                Images.decode(context,uri,128,true)
                val temp=File.createTempFile("logo",".tmp",dir)
                try {
                    requireNotNull(context.contentResolver.openInputStream(uri)).use { src->
                        temp.outputStream().use { out->
                            val data=ByteArray(8192)
                            var bytes=0
                            while(true) {
                                val len=src.read(data)
                                if(len<=0) break
                                bytes+=len
                                require(bytes<8*1024*1024)
                                out.write(data,0,len)
                            }
                        }
                    }
                    check(temp.renameTo(File(dir,"$id.$ext")))
                    File(dir,"$id."+if(ext=="svg") "png" else "svg").delete()
                    count++
                } finally { temp.delete() }
            }
        }
        if(count>0) {
            libraryVersion=System.currentTimeMillis()
            versions.edit { putLong("revision",libraryVersion) }
        }
        count
    }

    fun library(app:AppIcon,n:Int):Bitmap? {
        val dir=File(context.filesDir,"masks")
        for (key in listOf(app.id.replace('/','_'),app.pkg)) for(ext in listOf("png","svg")) {
            val file=File(dir,"$key.$ext")
            if(file.isFile) return Images.decode(context,Uri.fromFile(file),n,true)
        }
        return null
    }
    fun trim() {
        val list=cache.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        var total=0L
        list.forEach { total+=it.length(); if(total>140L*1024*1024) it.delete() }
    }
    private fun key(app:AppIcon,link:Link?,n:Int) = "$libraryVersion:${app.stamp}:${link?.takeIf { it.painted }?.revision}:$n"
    suspend fun art(app:AppIcon,link:Link?,n:Int=256,method:Method=Method.AUTO,force:Boolean=false):Artwork =
        withContext(workers) {
            val id=key(app,link,n)
            val normal=method==Method.AUTO && !force
            if(normal) cuts.get(id)?.let { return@withContext it }
            val layers=catalog.layers(app,n)
            if(!cv) {
                val fallback=Vision.extract(app,layers,Method.ALPHA)
                return@withContext fallback.copy(mask=fallback.mask.copy(
                    info=Quality(Method.ALPHA,0f,"OpenCV unavailable")))
            }
            val file=File(cache,MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
                .joinToString("") { "%02x".format(it) })
            if(normal) {
                if(link?.painted==true) dao.mask(app.id,link.revision)?.let {
                    return@withContext Images.unpack(it,layers.original).also { a-> cuts.put(id,a) }
                }
                if(file.isFile) runCatching { Images.unpack(file.readBytes(),layers.original) }.getOrNull()?.let {
                    cuts.put(id,it); return@withContext it
                }
            }
            ensureActive()
            val result=Vision.extract(app,layers,method,{library(app,n)},segmenter)
            if(normal) {
                if(n<=512) runCatching {
                    val tmp=File.createTempFile("cut",".tmp",cache)
                    try { tmp.writeBytes(Images.pack(result)); tmp.renameTo(file) } finally { tmp.delete() }
                }
                cuts.put(id,result)
            }
            result
        }
    suspend fun preview(app:AppIcon,link:Link?,s:Style):Bitmap=withContext(workers) {
        val key=key(app,link,256) to s
        thumbs.get(key) ?: Renderer.render(art(app,link),s,192,app.isPlayStore).also { thumbs.put(key,it) }
    }
}
