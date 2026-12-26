package tv.cleanyour.ui.design.component

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnPhotoTest {
    @Test
    fun landscapeCropCoversWholeFrame() {
        val r = OwnPhoto.crop(1920, 1080, 1f, 0f, 0f)
        assertEquals(0, r.left)
        assertEquals(0, r.top)
        assertEquals(1920, r.width())
        assertEquals(1080, r.height())
    }

    @Test
    fun portraitCropIsSixteenByNineAndInsideBounds() {
        val r = OwnPhoto.crop(1080, 1920, 1f, 0f, 0f)
        assertEquals(1080, r.width())
        assertEquals(608, r.height())
        assertTrue(r.top > 0)
        assertTrue(r.top + r.height() <= 1920)
        val zoomed = OwnPhoto.crop(1920, 1080, 2f, 1f, -1f)
        assertTrue(zoomed.width() < 1920)
        assertTrue(zoomed.left >= 0 && zoomed.top >= 0)
        assertTrue(zoomed.left + zoomed.width() <= 1920)
        assertTrue(zoomed.top + zoomed.height() <= 1080)
    }

    @Test
    fun makeWritesFreshJpegWithinBudget() {
        val src = BufferedImage(1920, 1080, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until src.height) for (x in 0 until src.width) {
            src.setRGB(x, y, ((x * 255 / src.width) shl 16) or ((y * 255 / src.height) shl 8) or 64)
        }
        val bytes = OwnPhoto.make(src, OwnPhoto.crop(src.width, src.height, 1f, 0f, 0f))
        assertNotNull(bytes)
        assertTrue(bytes!!.size <= OwnPhoto.MAX_BYTES)
        assertEquals(0xFF.toByte(), bytes[0])
        assertEquals(0xD8.toByte(), bytes[1])
        val decoded = ImageIO.read(ByteArrayInputStream(bytes))
        assertEquals(1920, decoded.width)
        assertEquals(1080, decoded.height)
    }
}
