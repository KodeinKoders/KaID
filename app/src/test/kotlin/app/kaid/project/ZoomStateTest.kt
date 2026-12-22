package app.kaid.project

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ZoomStateTest {
    /** A 2000 × 1000 image in a 1000 × 800 viewport: fitted at half its size, 1000 × 500, centred. */
    private fun zoom() = ZoomState(2000, 1000).also { it.resize(IntSize(1000, 800)) }

    @Test
    fun theImageStartsWholeAndCentred() {
        val zoom = zoom()
        assertEquals(0.5f, zoom.scale)
        assertFalse(zoom.zoomed)
        val (topLeft, size) = zoom.placement()
        assertEquals(Offset(0f, 150f), topLeft)
        assertEquals(1000f, size.width)
    }

    @Test
    fun theWheelZoomsWhereThePointerIs() {
        val zoom = zoom()
        // The pointer on the image's point (400, 300) of the viewport: (800, 300) of the image.
        zoom.zoomBy(2f, Offset(400f, 300f))
        assertEquals(1f, zoom.scale)
        val (topLeft, _) = zoom.placement()
        assertEquals(Offset(400f, 300f), topLeft + Offset(800f, 300f) * zoom.scale)
        assertTrue(zoom.zoomed)
    }

    @Test
    fun itNeverGoesUnderTheWholeImageNorOverTheMaximum() {
        val zoom = zoom()
        zoom.zoomBy(0.1f)
        assertEquals(0.5f, zoom.scale)
        zoom.zoomTo(100f)
        assertEquals(ZoomState.MAX_SCALE, zoom.scale)
        zoom.fitToViewport()
        assertEquals(0.5f, zoom.scale)
        assertEquals(Offset(1000f, 500f), zoom.center)
    }

    @Test
    fun aDragMovesTheZoomedImageWithoutAnEmptyMargin() {
        val zoom = zoom()
        // Fitted, the image does not move.
        zoom.pan(Offset(300f, 300f))
        assertEquals(Offset(1000f, 500f), zoom.center)
        zoom.zoomTo(1f)
        zoom.pan(Offset(-200f, -100f))
        assertEquals(Offset(1200f, 600f), zoom.center)
        // Its edge stops at the viewport's.
        zoom.pan(Offset(-5000f, -5000f))
        val (topLeft, size) = zoom.placement()
        assertEquals(1000f, topLeft.x + size.width)
        // Its height (1000) is over the viewport's (800): it stops at the bottom too.
        assertEquals(800f, topLeft.y + size.height)
    }

    @Test
    fun anImageSmallerThanTheViewportGoesDownToItsRealSize() {
        // 500 × 250 in 1000 × 800: fitted at twice its size, it goes down to 100 %, centred, and no further.
        val zoom = ZoomState(500, 250).also { it.resize(IntSize(1000, 800)) }
        assertEquals(2f, zoom.scale)
        zoom.zoomBy(1 / 1.5f)
        assertEquals(4f / 3f, zoom.scale, 0.001f)
        zoom.zoomBy(0.1f, Offset(100f, 100f))
        assertEquals(1f, zoom.scale)
        assertFalse(zoom.fitted)
        val (topLeft, size) = zoom.placement()
        assertEquals(Offset(250f, 275f), topLeft)
        assertEquals(500f, size.width)
        // It does not move: it is in the viewport.
        zoom.pan(Offset(100f, 100f))
        assertEquals(Offset(250f, 125f), zoom.center)
        zoom.fitToViewport()
        assertEquals(2f, zoom.scale)
        assertTrue(zoom.fitted)
    }

    @Test
    fun aFittedImageStaysFittedWhenTheViewportChanges() {
        val zoom = zoom()
        zoom.resize(IntSize(2000, 1600))
        assertEquals(1f, zoom.scale)
    }
}
