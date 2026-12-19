package app.kaid.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

private val logger = LoggerFactory.getLogger("app.kaid.ui.Images")

/**
 * The images of the projects, decoded off the UI thread and kept while they are used: a 4K PNG takes a second to decode, and the tree shows the same
 * thumbnails again and again. A thumbnail is decoded at a size of its own ([maxSize]), which a whole image would make big.
 */
internal object ImageCache {
    private const val MAX_PIXELS = 160_000_000L

    private data class Key(val path: Path, val maxSize: Int, val modified: Long)

    private val cache = object : LinkedHashMap<Key, ImageBitmap>(64, 0.75f, true) {
        var pixels = 0L

        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, ImageBitmap>): Boolean {
            if (pixels <= MAX_PIXELS) return false
            pixels -= eldest.value.width.toLong() * eldest.value.height
            return true
        }
    }

    /** The image at [path], at most [maxSize] on its longer side (0: as it is); null when it cannot be read. Blocks: not on the UI thread. */
    fun load(path: Path, maxSize: Int = 0): ImageBitmap? {
        val modified = try {
            Files.getLastModifiedTime(path).toMillis()
        } catch (_: Exception) {
            return null
        }
        val key = Key(path, maxSize, modified)
        synchronized(cache) { cache[key] }?.let { return it }
        val image = try {
            read(path, maxSize)
        } catch (e: Exception) {
            logger.warn("Cannot read the image {}", path, e)
            null
        } ?: return null
        val bitmap = image.toComposeImageBitmap()
        synchronized(cache) {
            cache[key] = bitmap
            cache.pixels += bitmap.width.toLong() * bitmap.height
        }
        return bitmap
    }

    /** The image of [path], read at a smaller size by sampling its pixels when it is much bigger than [maxSize], then scaled down smoothly. */
    fun read(path: Path, maxSize: Int = 0): BufferedImage? {
        ImageIO.createImageInputStream(path.toFile()).use { input ->
            val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return null
            try {
                reader.input = input
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                val param = reader.defaultReadParam
                if (maxSize > 0) {
                    val step = (maxOf(width, height) / (maxSize * 2)).coerceAtLeast(1)
                    if (step > 1) param.setSourceSubsampling(step, step, 0, 0)
                }
                val image = reader.read(0, param)
                return if (maxSize > 0 && maxOf(image.width, image.height) > maxSize) scaled(image, maxSize) else image
            } finally {
                reader.dispose()
            }
        }
    }

    /** [image] scaled so that its longer side is [maxSize], smoothly. */
    fun scaled(image: BufferedImage, maxSize: Int): BufferedImage {
        val factor = maxSize.toDouble() / maxOf(image.width, image.height)
        val width = (image.width * factor).toInt().coerceAtLeast(1)
        val height = (image.height * factor).toInt().coerceAtLeast(1)
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(image, 0, 0, width, height, null)
        g.dispose()
        return out
    }
}

/** The image at [path], decoded off the UI thread: null until it is, or when it cannot be. */
@Composable
internal fun rememberImage(path: Path?, maxSize: Int = 0): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, path, maxSize) {
        value = path?.let { withContext(Dispatchers.IO) { ImageCache.load(it, maxSize) } }
    }
    return image
}

/**
 * The image at [path], fitted in its box ([contentScale]) over a checkerboard, which shows its transparency (a cutout, a layer). While it is
 * decoded, the box is the panel's color.
 */
@Composable
internal fun ProjectImage(
    path: Path?,
    modifier: Modifier = Modifier,
    maxSize: Int = 0,
    contentScale: ContentScale = ContentScale.Fit,
    description: String? = null,
    checkerboard: Boolean = true,
    colorFilter: androidx.compose.ui.graphics.ColorFilter? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val image = rememberImage(path, maxSize)
    Box(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        if (image == null) {
            if (colorFilter == null) Box(Modifier.fillMaxSize().background(Kaid.colors.panel))
        } else {
            if (checkerboard && image.hasAlpha()) Checkerboard(Modifier.fillMaxSize())
            Image(image, description, Modifier.fillMaxSize(), contentScale = contentScale, colorFilter = colorFilter)
        }
        overlay()
    }
}

private fun ImageBitmap.hasAlpha(): Boolean = config != androidx.compose.ui.graphics.ImageBitmapConfig.Rgb565 && hasAlpha

/** The grey squares under a transparent image. */
@Composable
internal fun Checkerboard(modifier: Modifier = Modifier, square: Float = 8f) {
    Canvas(modifier) {
        drawRect(Color(0xFF9A9CA3))
        val light = Color(0xFFC9CBD1)
        var y = 0f
        var row = 0
        while (y < size.height) {
            var x = if (row % 2 == 0) 0f else square
            while (x < size.width) {
                drawRect(light, Offset(x, y), Size(square, square))
                x += square * 2
            }
            y += square
            row++
        }
    }
}
