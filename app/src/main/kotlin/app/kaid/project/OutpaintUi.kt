package app.kaid.project

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kaid.core.Anchor
import app.kaid.core.Image
import app.kaid.core.ImageModels
import app.kaid.core.OutpaintPlan
import app.kaid.core.ProjectStore
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidColors
import app.kaid.ui.KaidMenu
import app.kaid.ui.Pills
import app.kaid.ui.ProjectImage
import app.kaid.ui.TextInput
import app.kaid.ui.menu
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.Tooltip
import kotlin.math.roundToInt

/**
 * The stage of an outpainting being set up, in place of the image and its line: the new frame, its new area hatched, and the image where it will
 * stay ([plan]); the image alone while nothing is added.
 */
@Composable
internal fun OutpaintStage(source: Image, plan: OutpaintPlan?, store: ProjectStore, modifier: Modifier) {
    val colors = Kaid.colors
    Box(modifier.fillMaxWidth().background(colors.stage).padding(24.dp).testTag(OUTPAINT_STAGE), contentAlignment = Alignment.Center) {
        // Nothing added: the image alone, laid out as in a frame of its own size (its checkerboard on it only, not on the whole stage).
        val frame = plan ?: OutpaintPlan(source.width, source.height, 0, 0, source.width, source.height)
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // The frame, as big as the stage lets it be.
            val ratio = frame.width.toFloat() / frame.height
            val frameWidth = minOf(maxWidth.value, maxHeight.value * ratio)
            val frameHeight = frameWidth / ratio
            val scale = frameWidth / frame.width
            val outline = if (plan != null) Modifier.border(1.dp, KaidColors.Accent) else Modifier
            Box(Modifier.size(frameWidth.dp, frameHeight.dp).clipToBounds().then(outline)) {
                if (plan != null) Canvas(Modifier.fillMaxSize()) {
                    drawRect(Color(0x33808080))
                    // Hatched: what the model will draw.
                    val step = 14.dp.toPx()
                    var x = -size.height
                    while (x < size.width) {
                        drawLine(Color(0x55A0A0A0), Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = 1f)
                        x += step
                    }
                }
                ProjectImage(
                    store.image(source.file),
                    Modifier.offset((frame.x * scale).dp, (frame.y * scale).dp).size((frame.imageWidth * scale).dp, (frame.imageHeight * scale).dp),
                    maxSize = 1600, contentScale = ContentScale.FillBounds,
                )
            }
        }
    }
}

/**
 * The settings of an outpainting, in its composer: what is added to the width and the height, in percents or pixels; the place of the image in the
 * new frame; a format to bring it to, by adding to one side only.
 */
@Composable
internal fun OutpaintSettings(ui: ProjectUi, source: Image) {
    val colors = Kaid.colors
    val s = strings
    val setup = ui.outpaint
    // Percents and pixels: the amounts follow, so that the frame does not change.
    fun unit(pixels: Boolean) {
        if (pixels == setup.pixels) return
        val added = setup.added(source.width, source.height)
        ui.outpaint = if (added == null) {
            setup.copy(pixels = pixels)
        } else if (pixels) {
            setup.copy(pixels = true, horizontal = added.first.toString(), vertical = added.second.toString())
        } else {
            fun percent(amount: Int, side: Int) = ((amount * 1000.0 / side).roundToInt() / 10.0).let { if (it == it.toInt().toDouble()) it.toInt().toString() else it.toString() }
            setup.copy(pixels = false, horizontal = percent(added.first, source.width), vertical = percent(added.second, source.height))
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val padding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
        Text("+ ${s.outpaintHorizontal}", color = colors.muted, fontSize = 12.sp)
        TextInput(setup.horizontal, { ui.outpaint = setup.copy(horizontal = it) }, Modifier.width(60.dp).testTag(OUTPAINT_WIDTH), contentPadding = padding)
        Text("+ ${s.outpaintVertical}", color = colors.muted, fontSize = 12.sp)
        TextInput(setup.vertical, { ui.outpaint = setup.copy(vertical = it) }, Modifier.width(60.dp).testTag(OUTPAINT_HEIGHT), contentPadding = padding)
        Pills(listOf(false, true), setup.pixels, onSelect = ::unit, label = { if (it) "px" else "%" })
        Tooltip(tooltip = { Text(s.outpaintAnchor) }) { AnchorGrid(setup.anchor) { ui.outpaint = setup.copy(anchor = it) } }
        var formats by remember { mutableStateOf(false) }
        Box {
            Row(
                Modifier.clickable { formats = true }.padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(s.outpaintToFormat, color = colors.text, fontSize = 12.sp)
                app.kaid.ui.Icon(Icons.ChevronDown, colors.muted, 10.dp)
            }
            if (formats) {
                val ratio = source.width.toDouble() / source.height
                // The formats that the image fits in by adding to it: wider ones when it is wide, and the others.
                val shapes = (ImageModels.shapes + ImageModels.shapes.map(ImageModels::flipped) + listOfNotNull(ui.customFormat, ImageModels.flipped(ui.customFormat)))
                    .distinct()
                    .filter { app.kaid.core.Formats.valueOf(it)?.let { value -> kotlin.math.abs(value / ratio - 1) > app.kaid.core.Formats.SAME_FORMAT } == true }
                    .sortedByDescending { app.kaid.core.Formats.valueOf(it) }
                KaidMenu(
                    menu { for (shape in shapes) action(shape) { ui.outpaint = setup.toFormat(source.width, source.height, shape) } },
                    onDismiss = { formats = false },
                )
            }
        }
    }
}

/** The nine places of the image in the new frame, as a grid of cells: the chosen one is filled. */
@Composable
private fun AnchorGrid(anchor: Anchor, onSelect: (Anchor) -> Unit) {
    val colors = Kaid.colors
    Column(Modifier.border(1.dp, colors.control, RoundedCornerShape(3.dp)).padding(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (row in Anchor.entries.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (place in row) {
                    val chosen = place == anchor
                    Box(
                        Modifier.size(9.dp)
                            .background(if (chosen) KaidColors.Accent else colors.control, RoundedCornerShape(1.dp))
                            .clickable { onSelect(place) }
                            .semantics { selected = chosen; contentDescription = "anchor-${place.name}" },
                    )
                }
            }
        }
    }
}

/** The tags of the outpainting's stage and fields, for the tests. */
internal const val OUTPAINT_STAGE = "outpaint-stage"
internal const val OUTPAINT_WIDTH = "outpaint-width"
internal const val OUTPAINT_HEIGHT = "outpaint-height"
