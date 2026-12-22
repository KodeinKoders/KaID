package app.kaid.mask

import app.kaid.core.maskSize
import androidx.compose.ui.graphics.toPixelMap
import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MaskModelTest {
    @Test
    fun aFourKImageIsScaledToTheBudgetWithItsMaskAtTheSameSize() {
        val (w, h) = maskSize(5440, 3060)
        assertEquals(16.0 / 9.0, w.toDouble() / h, 0.01)
        val base = resized(BufferedImage(5440, 3060, BufferedImage.TYPE_INT_RGB), w, h)
        val model = MaskModel(w, h)
        model.shape(MaskTool.Rectangle, 0f, 0f, 10f, 10f, true)
        val mask = model.binaryMask(w, h)
        assertEquals(base.width to base.height, mask.width to mask.height)
    }

    @Test
    fun theMaskIsWhiteWhereASelectionIsAndBlackElsewhere() {
        val model = MaskModel(200, 100)
        assertTrue(model.isEmpty())
        model.shape(MaskTool.Rectangle, 10f, 10f, 50f, 50f, true)
        model.addSelection()
        model.shape(MaskTool.Ellipse, 120f, 20f, 180f, 80f, true)
        assertFalse(model.isEmpty())
        val mask = model.binaryMask()
        assertEquals(255, mask.raster.getSample(30, 30, 0))
        assertEquals(255, mask.raster.getSample(150, 50, 0))
        assertEquals(0, mask.raster.getSample(80, 50, 0))
        // Twice the size: the same places.
        val big = model.binaryMask(400, 200)
        assertEquals(255, big.raster.getSample(60, 60, 0))
        assertEquals(0, big.raster.getSample(160, 100, 0))
    }

    @Test
    fun aSelectionIsDeletedWithWhatUndoesItButNotTheLastOne() {
        val model = MaskModel(200, 100)
        model.checkpoint()
        model.shape(MaskTool.Rectangle, 10f, 10f, 50f, 50f, true)
        model.addSelection()
        model.checkpoint()
        model.shape(MaskTool.Rectangle, 80f, 10f, 120f, 50f, true)
        model.addSelection()
        model.checkpoint()
        model.shape(MaskTool.Rectangle, 150f, 10f, 190f, 50f, true)
        // The second goes, with its rectangle and what undid it.
        model.removeSelection(1)
        assertEquals(listOf(1, 3), model.selections.map { it.number })
        assertEquals(0, model.binaryMask().raster.getSample(100, 30, 0))
        assertEquals(1, model.current)
        // Undo now takes back the third's rectangle, then the first's: their indexes moved, not their strokes.
        model.undo()
        assertEquals(0, model.binaryMask().raster.getSample(170, 30, 0))
        assertEquals(255, model.binaryMask().raster.getSample(30, 30, 0))
        model.undo()
        assertTrue(model.isEmpty())
        assertFalse(model.canUndo)
        // The last one stays.
        model.removeSelection(0)
        model.removeSelection(0)
        assertEquals(1, model.selections.size)
    }

    @Test
    fun undoGivesBackWhatAStrokeChanged() {
        val model = MaskModel(100, 100)
        model.checkpoint()
        model.stroke(10f, 50f, 90f, 50f, 10f, 1f, true)
        assertFalse(model.isEmpty())
        model.undo()
        assertTrue(model.isEmpty())
        model.redo()
        assertFalse(model.isEmpty())
        model.checkpoint()
        model.invert()
        assertEquals(0, model.binaryMask().raster.getSample(50, 50, 0))
        assertEquals(255, model.binaryMask().raster.getSample(50, 10, 0))
    }

    @Test
    fun theBitmapOfASelectionHasItsColor() {
        val model = MaskModel(64, 32)
        model.shape(MaskTool.Rectangle, 0f, 0f, 32f, 32f, true)
        val pixels = model.selection.bitmap().toPixelMap()
        val color = model.selection.color
        val inside = pixels[10, 10]
        assertEquals(color.red / 255f, inside.red, 0.02f)
        assertEquals(color.green / 255f, inside.green, 0.02f)
        assertEquals(color.blue / 255f, inside.blue, 0.02f)
        assertEquals(1f, inside.alpha, 0.02f)
        assertEquals(0f, pixels[50, 10].alpha, 0.02f)
    }

    @Test
    fun aStrokeOnATwoKImageIsQuick() {
        val model = MaskModel(2720, 1530)
        model.addSelection()
        var worst = 0L
        repeat(10) { i ->
            val start = System.nanoTime()
            model.stroke(100f + i * 30, 100f, 130f + i * 30, 130f, 48f, 0.8f, true)
            model.selection.bitmap()
            model.isEmpty()
            if (i >= 3) worst = maxOf(worst, System.nanoTime() - start)
        }
        println("Worst stroke frame on 2720 × 1530: ${worst / 1_000_000} ms")
        // About 10 ms was measured (30 to 45 ms before the pictures were copied in one go): the bound only catches a gross slowdown, not a busy CI.
        assertTrue(worst < 200_000_000, "A stroke took ${worst / 1_000_000} ms")
    }
}
