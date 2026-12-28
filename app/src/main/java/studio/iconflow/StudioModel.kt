package studio.iconflow

import android.app.Application
import androidx.core.content.edit
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.*
import java.security.*
import java.security.cert.X509Certificate
import java.util.Date

enum class Export(val mime:String,val suffix:String) {
    PNG("image/png","png"), BATCH("image/png","png"), ZIP("application/zip","zip"),
    MTZ("application/octet-stream","mtz"), JSON("application/json","json"), APK("application/vnd.android.package-archive","apk")
}
data class JobState(val done:Int,val total:Int,val label:String)

private object Databases {
    @Volatile private var instance:StudioDb?=null
    fun open(app:Context) = instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(app,StudioDb::class.java,"iconflow.db").build().also{ instance=it }
    }
}

class StudioModel internal constructor(private val app:Application, source:IconSource,
    loader:()->Boolean): AndroidViewModel(app) {
    constructor(app:Application):this(app,Catalog(app),{ org.opencv.android.OpenCVLoader.initLocal() })
    private val dao = Databases.open(app).dao()
    val engine=Engine(app,dao,source,cvLoader=loader)
    var apps by mutableStateOf<List<AppIcon>>(emptyList())
    var results by mutableStateOf<Map<String,Quality>>(emptyMap())
    var scanning by mutableStateOf(true)
    var style by mutableStateOf(Style())
        private set
    var links by mutableStateOf<Map<String,Link>>(emptyMap())
    var presets by mutableStateOf(emptyList<Preset>())
    var preferences by mutableStateOf(emptyPreferences())
    var error by mutableStateOf<String?>(null)
    var progress by mutableStateOf<JobState?>(null)
    var saved by mutableStateOf(false)
    var libraryRevision by mutableLongStateOf(engine.libraryVersion)
    var imported by mutableStateOf<Int?>(null)
    private var catalogStamps=emptyMap<String,String>()
    private var scan:Job?=null
    private var exportJob:Job?=null
    private var saveJob:Job?=null
    private val handler=CoroutineExceptionHandler { _,e-> error=e.localizedMessage ?: e.javaClass.simpleName }
    init {
        viewModelScope.launch(handler) {
            var first=true
            app.preferences.data.collect {
                preferences=it
                if(first){ style=Style.parse(it[styleKey]); first=false }
            }
        }
        viewModelScope.launch(handler) { dao.presets().collect { presets=it } }
        viewModelScope.launch(handler) {
            dao.links().collect { list ->
                val updated=list.associateBy { it.id }
                if(links!=updated) { links=updated; refresh() }
            }
        }
        viewModelScope.launch(handler) { engine.catalog.changes.collect { refresh() } }
    }
    fun <T> pref(key:Preferences.Key<T>,value:T) {
        viewModelScope.launch(handler) { app.preferences.edit { it[key]=value } }
    }
    fun applyStyle(next:Style) {
        style=next
        saveJob?.cancel()
        saveJob=viewModelScope.launch(handler) {
            delay(180)
            app.preferences.edit { it[styleKey]=next.json() }
        }
    }
    fun savePreset(name:String) {
        if(name.isNotBlank()) viewModelScope.launch(handler) { dao.save(Preset(name.trim(),style.json())) }
    }
    fun removePreset(p:Preset) { viewModelScope.launch(handler){dao.remove(p)} }
    fun importMasks(uris:List<Uri>) {
        viewModelScope.launch(handler) {
            imported=engine.addMasks(uris,apps)
            libraryRevision=engine.libraryVersion
            refresh()
        }
    }
    fun cancelScan(){scan?.cancel(); scanning=false}
    fun refresh() {
        scan?.cancel()
        scan=viewModelScope.launch(handler) {
            scanning=true
            try {
                val list=withContext(Dispatchers.IO){ engine.catalog.list() }
                apps=list
                val current=links
                val stamps=list.associate { it.id to "${it.stamp}:${current[it.id]?.revision}:$libraryRevision" }
                val status=results.filter { (id,q)-> stamps[id]==catalogStamps[id] &&
                    id in stamps && q.confidence>0f }.toMutableMap()
                catalogStamps=stamps
                results=status.toMap()
                list.filterNot { it.id in status }.chunked(6).forEach { group ->
                    val batch=group.map { icon -> async {
                        try {
                            icon.id to engine.art(icon,current[icon.id]).mask.info
                        } catch(e:CancellationException){ throw e }
                        catch(e:Exception){icon.id to Quality(Method.AUTO,0f,e.message.orEmpty())}
                    } }.awaitAll()
                    status.putAll(batch)
                    results=status.toMap()
                }
                withContext(Dispatchers.IO){ engine.trim() }
            } finally { if(isActive) scanning=false }
        }
    }
    suspend fun saveIcon(icon:AppIcon,style:Style,art:Artwork?) {
        if(style.values.isEmpty() && art==null) dao.reset(icon.id)
        else {
            val mask=art?.let { withContext(engine.workers){Images.pack(it)} }
            dao.save(Custom(icon.id,style.json(),mask,System.currentTimeMillis()))
        }
    }
    fun cancelExport(){ exportJob?.cancel() }
    fun export(uri:Uri,type:Export,icon:AppIcon?=null,selection:Style?=null,edited:Artwork?=null) {
        if(exportJob?.isActive==true) return
        val selected=if(icon==null) apps else listOf(icon)
        val list=if(type==Export.MTZ) selected.distinctBy { it.pkg } else selected
        val global=style
        val locals=links
        val n=if(type==Export.MTZ) 216 else preferences[resolutionKey] ?: 512
        val resolver=app.contentResolver
        saved=false
        exportJob=viewModelScope.launch(handler) {
            progress=JobState(0,list.size,type.name)
            try {
                withContext(Dispatchers.IO) {
                    suspend fun png(i:Int):ByteArray {
                        currentCoroutineContext().ensureActive()
                        val a=list[i]
                        val link=locals[a.id]
                        val style=selection ?: global.merge(link?.style ?: Style())
                        val art=edited ?: engine.art(a,link,512)
                        val bytes=withContext(engine.workers) {
                            val out=ByteArrayOutputStream()
                            check(Renderer.render(art,style,n,a.isPlayStore).compress(Bitmap.CompressFormat.PNG,100,out))
                            out.toByteArray()
                        }
                        withContext(Dispatchers.Main){progress=JobState(i+1,list.size,a.label)}
                        return bytes
                    }
                    fun stream(dest:Uri=uri)=requireNotNull(resolver.openOutputStream(dest,"wt"))
                    when(type) {
                        Export.JSON -> stream().bufferedWriter().use {it.write(global.json())}
                        Export.PNG -> { val data=png(0); stream().use { it.write(data) } }
                        Export.BATCH -> {
                            val folder=DocumentsContract.buildDocumentUriUsingTree(uri,DocumentsContract.getTreeDocumentId(uri))
                            for((i,app) in list.withIndex()) {
                                val data=png(i)
                                val file=requireNotNull(DocumentsContract.createDocument(resolver,folder,
                                    type.mime,"${app.pkg}_$i.png"))
                                stream(file).use { it.write(data) }
                            }
                        }
                        Export.MTZ -> Mtz.write(app,list,{stream()},png=::png)
                        Export.ZIP -> Pack(list).write(stream(),false,png=::png)
                        Export.APK -> {
                            val tmp=File.createTempFile("unsigned",".apk",app.cacheDir)
                            val signed=File.createTempFile("signed",".apk",app.cacheDir)
                            try {
                                val prefs=app.getSharedPreferences("pack",Context.MODE_PRIVATE)
                                val version=prefs.getInt("version",0)+1
                                Pack(list).write(tmp.outputStream(),true,version,::png)
                                currentCoroutineContext().ensureActive()
                                sign(tmp,signed)
                                stream().use { out->signed.inputStream().use { it.copyTo(out) } }
                                prefs.edit { putInt("version",version) }
                            } finally { tmp.delete(); signed.delete() }
                        }
                    }
                }
                saved=true
            } finally { progress=null }
        }
    }
    private fun sign(input:File,output:File) {
        val alias="iconflow-local-pack-v1"
        val store=KeyStore.getInstance("AndroidKeyStore").apply {load(null)}
        if(!store.containsAlias(alias)) {
            val spec=KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA512)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                .setCertificateNotAfter(Date(System.currentTimeMillis()+30L*365*86400000)).build()
            KeyPairGenerator.getInstance("RSA","AndroidKeyStore").apply { initialize(spec) }.generateKeyPair()
        }
        Pack.sign(input,output,store.getKey(alias,null) as PrivateKey,store.getCertificate(alias) as X509Certificate)
    }
}
