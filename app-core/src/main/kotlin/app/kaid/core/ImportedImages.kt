package app.kaid.core

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam

/** An image that the user brought, copied into a project's `images/` ([ProjectStore.importImage]): its file, and its size in pixels. */
public data class ImportedImage(val file: String, val width: Int, val height: Int)

/** A file that is not an image that KaID reads, brought as one. */
public class NotAnImage(message: String) : IllegalArgumentException(message)

/**
 * An image file as KaID keeps it, which everything reads (the stage and the tools decode with ImageIO, the calls send it with the type of its
 * extension): its bytes and their extension.
 *
 * - A PNG stays as it is.
 * - A JPEG stays as it is, unless its EXIF says that it is to be turned (a photo taken upright, whose pixels lie on their side): it is then turned
 *   and written again, since ImageIO ignores the EXIF and the stage would show it lying.
 * - Another format that ImageIO reads (GIF, BMP) becomes a PNG; so does one that it does not read but [convert] does (WebP, by Skia, which the
 *   application has).
 *
 * @throws NotAnImage when neither reads it.
 */
internal fun normalizeImage(bytes: ByteArray, convert: (ByteArray) -> ByteArray?): Triple<ByteArray, String, BufferedImage> {
    val format = formatOf(bytes)
    val decoded = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull()
    if (decoded != null) {
        when (format) {
            "png" -> return Triple(bytes, "png", decoded)
            "jpeg" -> {
                val orientation = jpegOrientation(bytes)
                if (orientation == null || orientation !in 2..8) return Triple(bytes, "jpg", decoded)
                val upright = oriented(decoded, orientation)
                return Triple(jpeg(upright), "jpg", upright)
            }
            else -> return Triple(png(decoded), "png", decoded)
        }
    }
    val converted = convert(bytes)?.let { png -> runCatching { ImageIO.read(ByteArrayInputStream(png)) }.getOrNull()?.let { png to it } }
        ?: throw NotAnImage("Not an image that KaID reads")
    return Triple(converted.first, "png", converted.second)
}

/** The name of the format of [bytes] as ImageIO says it (`png`, `jpeg`, `gif`…), lowercased; null when it knows none. */
private fun formatOf(bytes: ByteArray): String? = ImageIO.createImageInputStream(ByteArrayInputStream(bytes))?.use { input ->
    ImageIO.getImageReaders(input).asSequence().firstOrNull()?.let { reader -> reader.formatName.lowercase().also { reader.dispose() } }
}

/**
 * The orientation that the EXIF of the JPEG [bytes] says (its tag 0x0112: 1 upright, 6 to be turned a quarter clockwise…), null without one.
 * Only the first IFD, where cameras write it, is read.
 */
internal fun jpegOrientation(bytes: ByteArray): Int? {
    fun u8(at: Int) = bytes[at].toInt() and 0xff
    if (bytes.size < 4 || u8(0) != 0xFF || u8(1) != 0xD8) return null
    var at = 2
    while (at + 4 <= bytes.size) {
        if (u8(at) != 0xFF) return null
        val marker = u8(at + 1)
        // The image's data starts: no EXIF came before it.
        if (marker == 0xDA || marker == 0xD9) return null
        val length = (u8(at + 2) shl 8) or u8(at + 3)
        val start = at + 4
        if (marker == 0xE1 && start + 14 <= bytes.size && String(bytes, start, 6, Charsets.ISO_8859_1) == "Exif\u0000\u0000") {
            val tiff = start + 6
            val little = u8(tiff) == 0x49
            fun u16(p: Int) = if (little) u8(p) or (u8(p + 1) shl 8) else (u8(p) shl 8) or u8(p + 1)
            fun u32(p: Int) = if (little) u16(p) or (u16(p + 2) shl 16) else (u16(p) shl 16) or u16(p + 2)
            val ifd = tiff + u32(tiff + 4)
            if (ifd + 2 > bytes.size) return null
            val entries = u16(ifd)
            for (i in 0 until entries) {
                val entry = ifd + 2 + i * 12
                if (entry + 12 > bytes.size) return null
                if (u16(entry) == 0x0112) return u16(entry + 8)
            }
            return null
        }
        at = start + length - 2
    }
    return null
}

/** [image] turned as the EXIF [orientation] (2 to 8) says, so that it stands as it was taken. */
internal fun oriented(image: BufferedImage, orientation: Int): BufferedImage {
    val w = image.width
    val h = image.height
    val swaps = orientation >= 5
    val out = BufferedImage(if (swaps) h else w, if (swaps) w else h, BufferedImage.TYPE_INT_RGB)
    val row = IntArray(w)
    for (y in 0 until h) {
        image.getRGB(0, y, w, 1, row, 0, w)
        for (x in 0 until w) {
            val (tx, ty) = when (orientation) {
                2 -> (w - 1 - x) to y
                3 -> (w - 1 - x) to (h - 1 - y)
                4 -> x to (h - 1 - y)
                5 -> y to x
                6 -> (h - 1 - y) to x
                7 -> (h - 1 - y) to (w - 1 - x)
                else -> y to (w - 1 - x)
            }
            out.setRGB(tx, ty, row[x])
        }
    }
    return out
}

private fun png(image: BufferedImage): ByteArray = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()

/** [image] as a JPEG of high quality: a photo stays a JPEG, of about its size, rather than a PNG several times bigger. */
private fun jpeg(image: BufferedImage): ByteArray {
    val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
    val out = ByteArrayOutputStream()
    try {
        ImageIO.createImageOutputStream(out).use { stream ->
            writer.output = stream
            val param = writer.defaultWriteParam.apply {
                compressionMode = ImageWriteParam.MODE_EXPLICIT
                compressionQuality = 0.95f
            }
            writer.write(null, IIOImage(image, null, null), param)
        }
    } finally {
        writer.dispose()
    }
    return out.toByteArray()
}
