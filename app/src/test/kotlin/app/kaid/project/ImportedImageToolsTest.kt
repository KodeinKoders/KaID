package app.kaid.project

import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the application adds to an image that the user brought: the WebPs that ImageIO does not read, and the sizes an upscale offers. */
class ImportedImageToolsTest {
    @Test
    fun aWebpBecomesAPngThatImageIoReads() {
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(8, 4)
        surface.canvas.clear(0xFFFF0000.toInt())
        val webp = surface.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.WEBP)!!.bytes
        // ImageIO does not read it: that is why.
        assertNull(ImageIO.read(ByteArrayInputStream(webp)))
        val png = assertNotNull(decodedAsPng(webp))
        val image = ImageIO.read(ByteArrayInputStream(png))
        assertEquals(8 to 4, image.width to image.height)
        assertNull(decodedAsPng("%PDF-1.7".toByteArray()))
    }

    @Test
    fun anUpscaleIsOfferedOnlyWhenItEnlargesTheImageEnough() {
        // A model's images, as before: a 1K to 2K, a 2K of Nano Banana 3 in 16:9 (2720 pixels) to 4K.
        assertEquals("2K", upscaleDefault(1024))
        assertEquals("4K", upscaleDefault(2720))
        assertTrue("4K" !in upscaleDisabled(2720))
        // A phone's photo of 4032 pixels: 4K would barely enlarge it; 8K does.
        assertTrue("4K" in upscaleDisabled(4032))
        assertEquals("8K", upscaleDefault(4032))
        assertTrue("8K" !in upscaleDisabled(4032))
        // Bigger than anything it makes: nothing is offered, and the composer's button is disabled.
        assertEquals(setOf("1K", "2K", "4K", "8K"), upscaleDisabled(9000))
    }
}
