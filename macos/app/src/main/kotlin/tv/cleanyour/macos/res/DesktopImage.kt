package tv.cleanyour.macos.res

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO

fun decodeImageBytes(bytes: ByteArray, maxSide: Int = 1920): ImageBitmap? = runCatching {
    val img = ImageIO.read(ByteArrayInputStream(bytes)) ?: return null
    val longer = maxOf(img.width, img.height)
    val scaled = if (longer > maxSide) {
        val s = maxSide.toDouble() / longer
        val w = maxOf(1, (img.width * s).toInt()); val h = maxOf(1, (img.height * s).toInt())
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        out.createGraphics().apply { drawImage(img, 0, 0, w, h, null); dispose() }
        out
    } else img
    scaled.toComposeImageBitmap()
}.getOrNull()

fun decodeImageFile(path: String, maxSide: Int = 1920): ImageBitmap? = runCatching {
    decodeImageBytes(File(path).readBytes(), maxSide)
}.getOrNull()
