package studio.iconflow

import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import java.io.File
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.ZipFile
import javax.imageio.ImageIO
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream

class PackTest {
    @Test fun largeZipKeepsAllMappings() = runBlocking {
        val apps=(0 until 1000).map { AppIcon("sample.p$it/sample.p$it.Entry","App $it",1,1) }
        val pack=Pack(apps)
        val file=File("build/thousand.zip")
        val image=BufferedImage(48,48,BufferedImage.TYPE_INT_ARGB)
        val png=ByteArrayOutputStream().apply { ImageIO.write(image,"png",this) }.toByteArray()
        pack.write(file.outputStream(),false){png}
        ZipFile(file).use { zip ->
            assertEquals(1002,zip.size())
            val names=zip.getInputStream(zip.getEntry("appfilter.xml")).reader().readText()
            assertTrue(names.contains("ComponentInfo{sample.p999/sample.p999.Entry}"))
            assertTrue(names.contains("ic_0999"))
            assertNotNull(zip.getEntry("res/drawable/ic_0999.png"))
        }
    }

    @Test fun signedResourcePack() = runBlocking {
        val temp=File("build/pack-test").also { it.mkdirs() }
        val ks=File(temp,"fixture.p12")
        val keytool=File(System.getProperty("java.home"),"bin/keytool").absolutePath
        if(!ks.exists()) check(ProcessBuilder(keytool,"-genkeypair","-alias","test","-keystore",ks.absolutePath,
            "-storepass","testing","-storetype","PKCS12","-keyalg","RSA","-keysize","2048","-dname","CN=Fixture")
            .inheritIO().start().waitFor()==0)
        val store=KeyStore.getInstance("PKCS12")
        ks.inputStream().use { store.load(it,"testing".toCharArray()) }
        val pack=Pack(listOf(AppIcon("studio.iconflow/studio.iconflow.MainActivity","IconFlow",1,1),
            AppIcon("com.android.settings/com.android.settings.Settings","Settings",2,3)))
        val file=File(temp,"resources.apk")
        val out=File(temp,"signed.apk")
        val png=ByteArrayOutputStream().apply {
            ImageIO.write(BufferedImage(48,48,BufferedImage.TYPE_INT_ARGB).apply { setRGB(20,20,-1) },"png",this)
        }.toByteArray()
        pack.write(file.outputStream(),true,7){ png }
        Pack.sign(file,out,store.getKey("test","testing".toCharArray()) as PrivateKey,store.getCertificate("test") as X509Certificate)
        val update=File(temp,"updated.apk")
        pack.write(file.outputStream(),true,8){ png }
        Pack.sign(file,update,store.getKey("test","testing".toCharArray()) as PrivateKey,store.getCertificate("test") as X509Certificate)
        fun cert(f:File)=com.android.apksig.ApkVerifier.Builder(f).build().verify().signerCertificates.first()
        assertEquals(cert(out),cert(update))
        ZipFile(out).use { zip ->
            assertNotNull(zip.getEntry("res/xml/appfilter.xml"))
            assertTrue(zip.getInputStream(zip.getEntry("assets/appfilter.xml")).reader().readText().contains("ComponentInfo{studio.iconflow/studio.iconflow.MainActivity}"))
        }
    }
}
