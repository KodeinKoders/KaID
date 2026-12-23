package app.kaid.project

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kaid.core.Action
import app.kaid.core.Image
import app.kaid.core.ImageModels
import app.kaid.core.Operation
import app.kaid.core.Project
import app.kaid.core.ProjectStore
import app.kaid.core.position
import app.kaid.ui.ChoiceRow
import app.kaid.ui.FieldLabel
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.ProjectImage
import app.kaid.ui.SUBMIT_SHORTCUT
import app.kaid.ui.TextInput
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.VerticallyScrollableContainer

/** The upscaling's targets: the longer side of each size. */
internal val UpscaleSides = mapOf("2K" to 2048, "4K" to 4096, "8K" to 8192)

/**
 * Writes each of [images] (layers, objects) as a PNG file of a folder that the user chooses, named after [names] and numbered in their order
 * ("01 Arrière-plan.png"…): layers keep their stacking, the background first, objects the order of their list.
 */
internal fun exportPngs(images: List<Image>, names: List<String>, store: ProjectStore, ui: ProjectUi) {
    val folder = chooseFolder(ui.strings.exportPngs) ?: return
    val used = HashSet<String>()
    val digits = images.size.toString().length.coerceAtLeast(2)
    try {
        images.forEachIndexed { i, image ->
            val number = (i + 1).toString().padStart(digits, '0')
            val name = freeFileName(folder, "$number ${safeFileName(names.getOrElse(i) { "" }, "${i + 1}")}", "png", used)
            val source = store.image(image.file)
            if (image.file.endsWith(".png", ignoreCase = true)) {
                java.nio.file.Files.copy(source, folder.resolve(name))
            } else {
                // An image the model gave in another format is written as a PNG all the same.
                val picture = javax.imageio.ImageIO.read(source.toFile()) ?: error(image.file)
                javax.imageio.ImageIO.write(picture, "png", folder.resolve(name).toFile())
            }
        }
        ui.toast = "✓ ${ui.strings.imagesExported(images.size)}"
    } catch (e: Exception) {
        ui.toast = e.message
    }
}

/** The design's comparator: the source on the left of [split], the result on its right, with a line between. */
@Composable
internal fun BeforeAfter(store: ProjectStore, before: Image, after: Image, split: Float) {
    val s = strings
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(before.width.toFloat() / before.height.coerceAtLeast(1)).clipToBounds()) {
        ProjectImage(store.image(before.file), Modifier.fillMaxSize(), maxSize = 800)
        ProjectImage(
            store.image(after.file),
            Modifier.fillMaxSize().drawWithContent { clipRect(left = size.width * split) { this@drawWithContent.drawContent() } },
            maxSize = 1600,
        )
        Box(Modifier.offset(x = maxWidth * split).width(1.5.dp).fillMaxHeight().background(Color.White))
        Label(s.before, Modifier.align(Alignment.TopStart).padding(8.dp))
        Label(s.after, Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}

@Composable
private fun Label(text: String, modifier: Modifier) {
    Box(modifier.background(Color(0xD90F1014), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 1.dp)) {
        Text(text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Writes [layers] as one SVG, a group of an image for each, named, in their order: what an editor opens as layers. */
internal fun exportLayeredSvg(layers: List<Image>, names: List<String>, store: ProjectStore, ui: ProjectUi) {
    val file = chooseSaveFile(ui.strings.exportLayeredSvg, "layers.svg") ?: return
    val width = layers.maxOf { it.width }
    val height = layers.maxOf { it.height }
    val svg = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="$width" height="$height" viewBox="0 0 $width $height">""").append('\n')
        layers.forEachIndexed { i, layer ->
            val data = java.util.Base64.getEncoder().encodeToString(java.nio.file.Files.readAllBytes(store.image(layer.file)))
            val name = names.getOrElse(i) { "Layer ${i + 1}" }.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
            append("""  <g id="layer-${i + 1}" inkscape:label="$name" xmlns:inkscape="http://www.inkscape.org/namespaces/inkscape" inkscape:groupmode="layer">""").append('\n')
            append("""    <image width="$width" height="$height" xlink:href="data:image/png;base64,$data"/>""").append('\n')
            append("  </g>\n")
        }
        append("</svg>\n")
    }
    try {
        java.nio.file.Files.writeString(file, svg)
    } catch (e: Exception) {
        ui.toast = e.message
    }
}

/** A binary mask of [source]'s size, white where [objects] (cutouts on a transparent ground) are opaque. */
internal fun maskOf(objects: List<Image>, store: ProjectStore, source: Image): java.awt.image.BufferedImage {
    val mask = java.awt.image.BufferedImage(source.width, source.height, java.awt.image.BufferedImage.TYPE_BYTE_GRAY)
    for (image in objects) {
        val cut = runCatching { javax.imageio.ImageIO.read(store.image(image.file).toFile()) }.getOrNull() ?: continue
        val scaled = if (cut.width != source.width || cut.height != source.height) {
            val s = java.awt.image.BufferedImage(source.width, source.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            s.createGraphics().apply { drawImage(cut, 0, 0, source.width, source.height, null); dispose() }
            s
        } else {
            cut
        }
        for (y in 0 until source.height) {
            for (x in 0 until source.width) {
                if ((scaled.getRGB(x, y) ushr 24) > 127) mask.raster.setSample(x, y, 0, 255)
            }
        }
    }
    return mask
}
