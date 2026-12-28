package studio.iconflow

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.*
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.*

private const val PACKAGE = "studio.iconflow.pack"
private const val URI = "http://schemas.android.com/apk/res/android"
private class Bytes:ByteArrayOutputStream() {
    fun short(v:Int) { write(v); write(v ushr 8) }
    fun int(v:Int) { short(v); short(v ushr 16) }
    fun zeros(n:Int) { repeat(n){write(0)} }
    fun align() { zeros((-size()) and 3) }
    fun chunk(type:Int, header:Int, body:Bytes.()->Unit) {
        val data=Bytes().apply(body)
        short(type); short(header); int(data.size()+8); data.writeTo(this)
    }
    fun pool(strings:List<String>)=chunk(1,28) {
        int(strings.size); int(0); int(0); int(28+4*strings.size); int(0)
        val data=Bytes()
        for(value in strings) {
            require(value.length<32768)
            int(data.size()); data.short(value.length)
            value.forEach { data.short(it.code) }; data.short(0)
        }
        data.align(); data.writeTo(this)
    }
    fun value(type:Int,v:Int) { short(8); write(0); write(type); int(v) }
}

private data class Attr(val name:String,val value:Any,val type:Int=3)
private data class Node(val name:String,val attrs:List<Attr> = emptyList(),val children:List<Node> = emptyList())

// Minimal Android binary XML writer. Attribute IDs must be sorted and their names
// must occupy the initial slots in the string pool for the resource-map chunk.
private fun binary(root:Node,manifest:Boolean=false):ByteArray {
    val ids=if(manifest) linkedMapOf("label" to 0x01010001,"icon" to 0x01010002,
        "name" to 0x01010003,"hasCode" to 0x0101000c,"exported" to 0x01010010,
        "minSdkVersion" to 0x0101020c,"versionCode" to 0x0101021b,"versionName" to 0x0101021c,
        "targetSdkVersion" to 0x01010270) else emptyMap()
    val strings=linkedMapOf<String,Int>()
    fun idx(s:String)=strings.getOrPut(s){strings.size}
    ids.keys.forEach { idx(it) }
    val nodes=Bytes()
    fun element(type:Int,body:Bytes.()->Unit)=nodes.chunk(type,16) {
        int(1); int(-1); body()
    }
    fun ns(type:Int) { if(manifest) element(type){int(idx("android")); int(idx(URI))} }
    fun visit(node:Node) {
        element(0x102) {
            int(-1); int(idx(node.name)); short(20); short(20); short(node.attrs.size); zeros(6)
            for(a in node.attrs.sortedBy { ids[it.name] ?: 0 }) {
                int(if(a.name in ids) idx(URI) else -1); int(idx(a.name))
                val v=if(a.value is String) idx(a.value) else a.value as Int
                int(if(a.type==3) v else -1); value(a.type,v)
            }
        }
        node.children.forEach(::visit)
        element(0x103){int(-1);int(idx(node.name))}
    }
    ns(0x100); visit(root); ns(0x101)
    return Bytes().apply {
        chunk(3,8) {
            pool(strings.keys.toList())
            if(manifest) chunk(0x180,8) { ids.values.forEach { int(it) } }
            nodes.writeTo(this)
        }
    }.toByteArray()
}

private fun manifest(version:Int):ByteArray {
    val intents=listOf("org.adw.launcher.THEMES","com.novalauncher.THEME",
        "com.anddoes.launcher.THEME","com.teslacoilsw.launcher.THEME",
        "com.gau.go.launcherex.theme","com.smartlauncher3.THEME").map {
        Node("intent-filter",children=listOf(Node("action",listOf(Attr("name",it))),
            Node("category",listOf(Attr("name","android.intent.category.DEFAULT")))))
    }
    val activity=Node("activity",listOf(Attr("name","android.app.Activity"),Attr("exported",-1,18)),intents)
    return binary(Node("manifest",listOf(Attr("package",PACKAGE),Attr("versionCode",version,16),
        Attr("versionName","1.$version")), listOf(
        Node("uses-sdk",listOf(Attr("minSdkVersion",26,16),Attr("targetSdkVersion",37,16))),
        Node("application",listOf(Attr("label","IconFlow Glass"),Attr("icon",0x7f010000,1),
            Attr("hasCode",0,18)),listOf(activity)))),true)
}

// Only two resource types are needed. All drawable and XML values point at ZIP paths.
private fun resources(keys:List<String>):ByteArray {
    val xml=listOf("appfilter","drawable")
    val paths=keys.map { "res/drawable/$it.png" }+xml.map { "res/xml/$it.xml" }
    val types=Bytes().apply { pool(listOf("drawable","xml")) }
    return Bytes().apply {
        chunk(2,12) {
            int(1); pool(paths)
            chunk(0x200,288) {
                int(0x7f); PACKAGE.forEach { short(it.code) }; zeros(256-2*PACKAGE.length)
                int(288); int(2); int(288+types.size()); int(paths.size); int(0)
                types.writeTo(this); pool(keys+xml)
                fun entries(type:Int,count:Int,start:Int) {
                    chunk(0x202,16) { int(type); int(count); zeros(count*4) }
                    chunk(0x201,84) {
                        int(type); int(count); int(84+4*count)
                        int(64); zeros(60)
                        repeat(count) { int(16*it) }
                        repeat(count) { int(8); int(start+it); value(3,start+it) }
                    }
                }
                entries(1,keys.size,0); entries(2,xml.size,keys.size)
            }
        }
    }.toByteArray()
}

class Pack(val apps:List<AppIcon>) {
    init { require(apps.isNotEmpty()) }
    val keys=apps.indices.map { "ic_"+it.toString().padStart(4,'0') }
    private fun mapping(filter:Boolean)=Node("resources",children=apps.mapIndexed { i,a ->
        Node("item",buildList {
            if(filter) add(Attr("component","ComponentInfo{${a.id}}"))
            add(Attr("drawable",keys[i]))
        })
    })
    fun xml(filter:Boolean)=buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n")
        for(item in mapping(filter).children) {
            append("  <item")
            for(a in item.attrs) {
                val value=a.value.toString().replace("&","&amp;").replace("\"","&quot;").replace("<","&lt;")
                append(" ${a.name}=\"$value\"")
            }
            append(" />\n")
        }
        append("</resources>\n")
    }.toByteArray()

    suspend fun write(output:OutputStream,apk:Boolean,version:Int=1,png:suspend (Int)->ByteArray) {
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            fun add(name:String,data:ByteArray) {
                zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
            }
            if(apk) {
                // Stored first at a 4-byte aligned offset, as required on Android 11+.
                val table=resources(keys)
                val entry=ZipEntry("resources.arsc").apply {
                    method=ZipEntry.STORED; size=table.size.toLong(); compressedSize=size
                    crc=CRC32().apply { update(table) }.value
                    check((30+name.length)%4==0)
                }
                zip.putNextEntry(entry); zip.write(table); zip.closeEntry()
                add("AndroidManifest.xml",manifest(version))
                add("res/xml/appfilter.xml",binary(mapping(true)))
                add("res/xml/drawable.xml",binary(mapping(false)))
            }
            val prefix=if(apk) "assets/" else ""
            add(prefix+"appfilter.xml",xml(true)); add(prefix+"drawable.xml",xml(false))
            keys.forEachIndexed { i,k -> add("res/drawable/$k.png",png(i)) }
        }
    }

    companion object {
        fun sign(input:File,output:File,key:PrivateKey,certificate:X509Certificate) {
            val signer=ApkSigner.SignerConfig.Builder("ICONFLOW",key,listOf(certificate)).build()
            ApkSigner.Builder(listOf(signer)).setInputApk(input).setOutputApk(output)
                .setMinSdkVersion(26).setV1SigningEnabled(false).setV2SigningEnabled(true)
                .setV3SigningEnabled(true).setV4SigningEnabled(false).build().sign()
            val result=ApkVerifier.Builder(output).setMinCheckedPlatformVersion(26).build().verify()
            check(result.isVerified) { result.errors.joinToString() }
        }
    }
}
