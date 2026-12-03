package gsp

import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** The longest side (pixels) pictures are shrunk to when they are added; 0 keeps them as they are. */
object MediaOptions {
    @Volatile var maxSide: Int = 1600
}

object ImageTools {
    private val shrinkable = setOf("image/jpeg", "image/png", "image/bmp")

    fun canShrink(mime: String): Boolean = mime in shrinkable

    /** EXIF orientation (1 to 8) of a JPEG, or 1 when there is none. */
    private fun orientation(path: Path): Int = runCatching {
        Files.newInputStream(path).use { input ->
            val head = input.readNBytes(131072)
            if (head.size < 4 || head[0] != 0xFF.toByte() || head[1] != 0xD8.toByte()) return@use 1
            var pos = 2
            while (pos + 4 < head.size) {
                if (head[pos] != 0xFF.toByte()) return@use 1
                val marker = head[pos + 1].toInt() and 0xFF
                val length = ((head[pos + 2].toInt() and 0xFF) shl 8) or (head[pos + 3].toInt() and 0xFF)
                if (marker == 0xE1 && String(head, pos + 4, 4, Charsets.ISO_8859_1) == "Exif") {
                    val tiff = pos + 10
                    val little = head[tiff] == 'I'.code.toByte()
                    fun u16(at: Int): Int =
                        if (little) (head[at].toInt() and 0xFF) or ((head[at + 1].toInt() and 0xFF) shl 8)
                        else ((head[at].toInt() and 0xFF) shl 8) or (head[at + 1].toInt() and 0xFF)
                    fun u32(at: Int): Int =
                        if (little) u16(at) or (u16(at + 2) shl 16) else (u16(at) shl 16) or u16(at + 2)
                    val ifd = tiff + u32(tiff + 4)
                    val count = u16(ifd)
                    for (i in 0 until count) {
                        val entry = ifd + 2 + i * 12
                        if (u16(entry) == 0x0112) return@use u16(entry + 8)
                    }
                    return@use 1
                }
                if (marker == 0xDA) return@use 1
                pos += 2 + length
            }
            1
        }
    }.getOrDefault(1)

    private fun rotate(image: BufferedImage, orientation: Int): BufferedImage {
        if (orientation !in 2..8) return image
        val w = image.width
        val h = image.height
        val swap = orientation in 5..8
        val out = BufferedImage(if (swap) h else w, if (swap) w else h, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        val t = java.awt.geom.AffineTransform()
        when (orientation) {
            2 -> { t.translate(w.toDouble(), 0.0); t.scale(-1.0, 1.0) }
            3 -> { t.translate(w.toDouble(), h.toDouble()); t.rotate(Math.PI) }
            4 -> { t.translate(0.0, h.toDouble()); t.scale(1.0, -1.0) }
            5 -> { t.rotate(-Math.PI / 2); t.scale(-1.0, 1.0) }
            6 -> { t.translate(h.toDouble(), 0.0); t.rotate(Math.PI / 2) }
            7 -> { t.translate(h.toDouble(), w.toDouble()); t.rotate(Math.PI / 2); t.scale(-1.0, 1.0) }
            8 -> { t.translate(0.0, w.toDouble()); t.rotate(-Math.PI / 2) }
        }
        g.drawImage(image, t, null)
        g.dispose()
        return out
    }

    /** The picture turned upright, or null when it cannot be read. */
    fun loadUpright(path: Path): BufferedImage? = runCatching {
        val image = ImageIO.read(path.toFile()) ?: return null
        rotate(image, orientation(path))
    }.getOrNull()

    fun scaled(image: BufferedImage, maxSide: Int): BufferedImage {
        val largest = maxOf(image.width, image.height)
        if (maxSide <= 0 || largest <= maxSide) return image
        val scale = maxSide.toDouble() / largest
        val w = (image.width * scale).toInt().coerceAtLeast(1)
        val h = (image.height * scale).toInt().coerceAtLeast(1)
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(image, 0, 0, w, h, null)
        g.dispose()
        return out
    }

    /** Writes [image] as a JPEG (white behind transparent parts). */
    fun writeJpeg(image: BufferedImage, target: Path, quality: Float) {
        val rgb = if (image.type == BufferedImage.TYPE_INT_RGB) image else {
            val copy = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB)
            val g = copy.createGraphics()
            g.color = java.awt.Color.WHITE
            g.fillRect(0, 0, image.width, image.height)
            g.drawImage(image, 0, 0, null)
            g.dispose()
            copy
        }
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val params = writer.defaultWriteParam.apply {
            compressionMode = ImageWriteParam.MODE_EXPLICIT
            compressionQuality = quality
        }
        Files.newOutputStream(target).use { out ->
            javax.imageio.stream.MemoryCacheImageOutputStream(out).use { stream ->
                writer.output = stream
                writer.write(null, IIOImage(rgb, null, null), params)
            }
        }
        writer.dispose()
    }

    /**
     * A smaller JPEG copy of the picture (longest side at most [maxSide], upright), in a temporary file,
     * or null when shrinking would not help or the picture cannot be read.
     */
    fun shrink(source: Path, maxSide: Int): Path? = runCatching {
        val original = Files.size(source)
        val image = loadUpright(source) ?: return null
        val small = scaled(image, maxSide)
        val dir = Files.createTempDirectory("gsp-small")
        val base = source.fileName.toString().substringBeforeLast('.')
        val target = dir.resolve("$base.jpg")
        writeJpeg(small, target, 0.78f)
        target.toFile().deleteOnExit()
        dir.toFile().deleteOnExit()
        if (Files.size(target) >= original) { Files.deleteIfExists(target); null } else target
    }.getOrNull()
}
