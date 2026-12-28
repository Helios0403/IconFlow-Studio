package studio.iconflow

import android.content.Context
import android.graphics.*
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.CheckedOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A Xiaomi theme with one component. The component is itself a ZIP without a suffix. */
internal object Mtz {
    private val packageName = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)*")
    private const val title = "IconFlow Glass"

    private fun description(count: Int, notice: String?): ByteArray {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <MIUI-Theme>
                <version>1.4</version>
                <uiVersion>15</uiVersion>
                <author>IconFlow Studio</author>
                <designer>IconFlow Studio</designer>
                <title>$title</title>
                <description>$count app packages · Static icons only</description>
            </MIUI-Theme>
        """.trimIndent()
        // The standalone sample includes attribution without introducing another theme component.
        val credits = notice?.let { "\n<!--\n" + it.replace(Regex("-{2,}"), "—") + "\n-->\n" }.orEmpty()
        return (xml + credits).toByteArray()
    }

    private inline fun ZipOutputStream.stored(name: String, size: Long, crc: Long, content: () -> Unit) {
        putNextEntry(ZipEntry(name).apply {
            method = ZipEntry.STORED
            this.size = size
            this.compressedSize = size
            this.crc = crc
        })
        content()
        closeEntry()
    }

    private fun ZipOutputStream.add(name: String, bytes: ByteArray) {
        stored(name, bytes.size.toLong(), CRC32().apply { update(bytes) }.value) { write(bytes) }
    }

    suspend fun write(
        context: Context,
        apps: List<AppIcon>,
        output: () -> OutputStream,
        notice: String? = null,
        png: suspend (Int) -> ByteArray
    ) {
        require(apps.isNotEmpty())
        val indices = apps.indices.distinctBy { apps[it].pkg }
        val preview = Preview(context)
        val module = File.createTempFile("iconflow-", ".icons", context.cacheDir)
        try {
            // Keep at most one encoded PNG plus the preview bitmap in memory.
            val checksum = CRC32()
            ZipOutputStream(CheckedOutputStream(module.outputStream().buffered(), checksum)).use { zip ->
                for (i in indices) {
                    currentCoroutineContext().ensureActive()
                    val pkg = apps[i].pkg
                    require(packageName.matches(pkg)) { "Invalid package name: $pkg" }
                    val data = png(i)
                    zip.add("res/drawable-xxhdpi/$pkg.png", data)
                    preview.include(data)
                }
            }
            currentCoroutineContext().ensureActive()
            val jpeg = preview.jpeg()
            ZipOutputStream(output().buffered()).use { zip ->
                zip.add("description.xml", description(indices.size, notice))
                zip.stored("icons", module.length(), checksum.value) {
                    module.inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            zip.write(buffer, 0, n)
                        }
                    }
                }
                zip.add("preview/preview_icons_0.jpg", jpeg)
            }
        } finally {
            module.delete()
        }
    }

    private class Preview(context: Context) {
        private val sheet = createBitmap(720, 1280)
        private val canvas = Canvas(sheet)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val seen = mutableSetOf<Int>()

        init {
            val bg = BitmapFactory.decodeResource(context.resources, R.drawable.alpine,
                BitmapFactory.Options().apply { inScaled = false })
            val w = bg.height * sheet.width / sheet.height
            val x = (bg.width - w) / 2
            canvas.drawBitmap(bg, Rect(x, 0, x + w, bg.height), Rect(0, 0, 720, 1280), paint)
            bg.recycle()
            paint.shader = LinearGradient(0f, 0f, 0f, 1280f, 0x590c1328, 0x20142032, Shader.TileMode.CLAMP)
            canvas.drawPaint(paint)
            paint.shader = null
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            paint.textSize = 55f
            canvas.drawText(title, 360f, 136f, paint)
        }

        fun include(png: ByteArray) {
            if (seen.size >= 24 || !seen.add(png.contentHashCode())) return
            val tile = requireNotNull(BitmapFactory.decodeByteArray(png, 0, png.size))
            val i = seen.size - 1
            val x = 43 + 166 * (i % 4)
            val y = 206 + 173 * (i / 4)
            canvas.drawBitmap(tile, null, Rect(x, y, x + 136, y + 136), paint)
            tile.recycle()
        }

        fun jpeg() = ByteArrayOutputStream().apply {
            check(sheet.compress(Bitmap.CompressFormat.JPEG, 95, this))
        }.toByteArray()
    }
}
