package app.kaid.core

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** How an image that the user brought is kept in a project ([normalizeImage], [ProjectStore.importImage]). */
class ImportedImagesTest {
    /** A picture of [width] × [height], red on its left half and blue on its right. */
    private fun picture(width: Int = 64, height: Int = 32): BufferedImage {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Color.RED
        g.fillRect(0, 0, width / 2, height)
        g.color = Color.BLUE
        g.fillRect(width / 2, 0, width - width / 2, height)
        g.dispose()
        return image
    }

    private fun encoded(image: BufferedImage, format: String): ByteArray = ByteArrayOutputStream().also { ImageIO.write(image, format, it) }.toByteArray()

    /**
     * [jpeg] with an EXIF whose orientation is [orientation], as a camera writes it right after the start of the file: big-endian (`MM`), or
     * little-endian (`II`) as most phones write it.
     */
    private fun withOrientation(jpeg: ByteArray, orientation: Int, little: Boolean = false): ByteArray {
        val tiff = if (little) {
            byteArrayOf(
                0x49, 0x49, 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00, // "II", 42, the first IFD at 8
                0x01, 0x00, // one entry
                0x12, 0x01, 0x03, 0x00, 0x01, 0x00, 0x00, 0x00, orientation.toByte(), 0x00, 0x00, 0x00, // Orientation, a SHORT
                0x00, 0x00, 0x00, 0x00, // no next IFD
            )
        } else {
            byteArrayOf(
                0x4D, 0x4D, 0x00, 0x2A, 0x00, 0x00, 0x00, 0x08, // "MM", 42, the first IFD at 8
                0x00, 0x01, // one entry
                0x01, 0x12, 0x00, 0x03, 0x00, 0x00, 0x00, 0x01, 0x00, orientation.toByte(), 0x00, 0x00, // Orientation, a SHORT
                0x00, 0x00, 0x00, 0x00, // no next IFD
            )
        }
        val payload = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff
        val length = payload.size + 2
        val app1 = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + payload
        return jpeg.copyOfRange(0, 2) + app1 + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun isRed(rgb: Int) = Color(rgb).let { it.red > 180 && it.blue < 80 }

    private fun isBlue(rgb: Int) = Color(rgb).let { it.blue > 180 && it.red < 80 }

    @Test
    fun aPngAndAnUprightJpegStayAsTheyAre() {
        val png = encoded(picture(), "png")
        val (pngBytes, pngExtension) = normalizeImage(png) { null }
        assertContentEquals(png, pngBytes)
        assertEquals("png", pngExtension)
        val jpeg = withOrientation(encoded(picture(), "jpeg"), 1)
        val (jpegBytes, jpegExtension, decoded) = normalizeImage(jpeg) { null }
        assertContentEquals(jpeg, jpegBytes)
        assertEquals("jpg", jpegExtension)
        assertEquals(64 to 32, decoded.width to decoded.height)
    }

    @Test
    fun aJpegThatLiesOnItsSideIsTurnedUpright() {
        val jpeg = withOrientation(encoded(picture(), "jpeg"), 6)
        assertEquals(6, jpegOrientation(jpeg))
        val (bytes, extension) = normalizeImage(jpeg) { null }
        assertEquals("jpg", extension)
        // Turned a quarter clockwise: its left side, red, is now at the top.
        val upright = ImageIO.read(ByteArrayInputStream(bytes))
        assertEquals(32 to 64, upright.width to upright.height)
        assertTrue(isRed(upright.getRGB(16, 8)))
        assertTrue(isBlue(upright.getRGB(16, 56)))
        assertEquals(null, jpegOrientation(bytes))
        // A phone's EXIF, little-endian: turned a quarter counterclockwise (8), the left side, red, is at the bottom.
        val phone = withOrientation(encoded(picture(), "jpeg"), 8, little = true)
        assertEquals(8, jpegOrientation(phone))
        val turned = ImageIO.read(ByteArrayInputStream(normalizeImage(phone) { null }.first))
        assertEquals(32 to 64, turned.width to turned.height)
        assertTrue(isBlue(turned.getRGB(16, 8)))
        assertTrue(isRed(turned.getRGB(16, 56)))
    }

    @Test
    fun otherFormatsBecomePngs() {
        val (bytes, extension, decoded) = normalizeImage(encoded(picture(), "gif")) { null }
        assertEquals("png", extension)
        assertEquals("png", ImageIO.getImageReaders(ImageIO.createImageInputStream(ByteArrayInputStream(bytes))).next().formatName.lowercase())
        assertEquals(64 to 32, decoded.width to decoded.height)
        // What ImageIO does not read, the application converts (Skia reads WebP).
        val png = encoded(picture(8, 4), "png")
        val (converted, convertedExtension, image) = normalizeImage("RIFF....WEBP".toByteArray()) { png }
        assertContentEquals(png, converted)
        assertEquals("png", convertedExtension)
        assertEquals(8, image.width)
    }

    @Test
    fun aFileThatIsNotAnImageIsRefused() {
        assertFailsWith<NotAnImage> { normalizeImage("%PDF-1.7".toByteArray()) { null } }
        assertFailsWith<NotAnImage> { normalizeImage("%PDF-1.7".toByteArray()) { "not a png either".toByteArray() } }
    }

    @Test
    fun theStoreKeepsTheImageWithTheExtensionOfItsFormat() {
        val folder = Files.createTempDirectory("kaid-import")
        try {
            val store = ProjectStore.create(folder)
            // A PNG named as a JPEG is kept as what it is.
            val source = folder.resolve("misnamed.jpg")
            Files.write(source, encoded(picture(), "png"))
            val imported = store.importImage(source)
            assertTrue(imported.file.endsWith(".png"))
            assertEquals(64 to 32, imported.width to imported.height)
            assertTrue(Files.isRegularFile(store.image(imported.file)))
        } finally {
            folder.toFile().deleteRecursively()
        }
    }
}
