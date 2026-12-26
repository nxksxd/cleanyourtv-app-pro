package tv.cleanyour.ui.design.component

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Desktop "Your photo": decode JPEG/PNG/WebP with ImageIO, crop the 16:9 frame, then emit a fresh
 * JPEG with no original metadata, at the largest of the launcher's sizes that fits MAX_BYTES.
 */
object OwnPhoto {
    const val MAX_BYTES = 280_000
    const val WORKING_LONG_SIDE = 3200
    val sizes = listOf(1920 to 1080, 1600 to 900, 1280 to 720)
    val qualities = (85 downTo 60 step 5).toList()

    data class CropRect(val left: Int, val top: Int, val w: Int, val h: Int) {
        fun width(): Int = w
        fun height(): Int = h
    }

    fun decode(path: String): BufferedImage? = runCatching {
        val src = ImageIO.read(File(path)) ?: return null
        val long = max(src.width, src.height)
        if (long <= WORKING_LONG_SIDE) src else {
            val s = WORKING_LONG_SIDE.toDouble() / long
            val w = max(1, (src.width * s).roundToInt())
            val h = max(1, (src.height * s).roundToInt())
            scale(src, w, h)
        }
    }.getOrNull()

    fun make(photo: BufferedImage, crop: CropRect): ByteArray? {
        val left = crop.left.coerceIn(0, photo.width - 1)
        val top = crop.top.coerceIn(0, photo.height - 1)
        val cw = crop.w.coerceAtLeast(1).coerceAtMost(photo.width - left)
        val ch = crop.h.coerceAtLeast(1).coerceAtMost(photo.height - top)
        // Drawing through a fresh canvas drops every metadata tag of the source file.
        val part = BufferedImage(cw, ch, BufferedImage.TYPE_INT_RGB)
        part.createGraphics().apply { drawImage(photo, 0, 0, cw, ch, left, top, left + cw, top + ch, null); dispose() }
        return fit(sizes, qualities, MAX_BYTES) { w, h, q -> jpeg(scaled(part, w, h), q) }
    }

    fun fit(sizes: List<Pair<Int, Int>>, qualities: List<Int>, max: Int, encode: (Int, Int, Int) -> ByteArray): ByteArray? {
        for ((w, h) in sizes) for (q in qualities) {
            val b = encode(w, h, q)
            if (b.size <= max) return b
        }
        return null
    }

    fun scaled(src: BufferedImage, w: Int, h: Int): BufferedImage {
        var b = src
        while (b.width > w * 2 && b.height > h * 2) b = scale(b, b.width / 2, b.height / 2)
        return if (b.width == w && b.height == h) b else scale(b, w, h)
    }

    private fun scale(src: BufferedImage, w: Int, h: Int): BufferedImage {
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(java.awt.RenderingHints.KEY_RENDERING, java.awt.RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(src, 0, 0, w, h, null)
        g.dispose()
        return out
    }

    private fun jpeg(image: BufferedImage, quality: Int): ByteArray {
        val writers = ImageIO.getImageWritersByFormatName("jpeg")
        val writer = writers.next()
        val out = ByteArrayOutputStream()
        ImageIO.createImageOutputStream(out).use { stream ->
            writer.output = stream
            val param = writer.defaultWriteParam
            param.compressionMode = ImageWriteParam.MODE_EXPLICIT
            param.compressionQuality = quality / 100f
            writer.write(null, IIOImage(image, null, null), param)
        }
        writer.dispose()
        return out.toByteArray()
    }

    fun crop(w: Int, h: Int, zoom: Float, panX: Float, panY: Float): CropRect {
        val coverW = minOf(w.toFloat(), h * 16f / 9f)
        val cw = coverW / zoom.coerceAtLeast(1f)
        val ch = cw * 9f / 16f
        val left = (w - cw) / 2f * (1f + panX.coerceIn(-1f, 1f))
        val top = (h - ch) / 2f * (1f + panY.coerceIn(-1f, 1f))
        val l = left.roundToInt().coerceIn(0, max(0, w - 1))
        val t = top.roundToInt().coerceIn(0, max(0, h - 1))
        val rw = cw.roundToInt().coerceAtLeast(1).coerceAtMost(w - l)
        val rh = ch.roundToInt().coerceAtLeast(1).coerceAtMost(h - t)
        return CropRect(l, t, rw, rh)
    }
}
