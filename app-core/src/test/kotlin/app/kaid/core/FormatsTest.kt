package app.kaid.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FormatsTest {
    @Test
    fun aFormatIsWrittenAsTheUserGivesItAndBecomesTheAPIsWhenItIsOne() {
        assertEquals("63:88", Formats.of("63", "88"))
        assertEquals("2.5:3.5", Formats.of("2,5", "3.50"))
        // 6:8 is 3:4, which the API has.
        assertEquals("3:4", Formats.of("6", "8"))
        assertEquals("16:9", Formats.of("1920", "1080"))
        assertNull(Formats.of("63", ""))
        assertNull(Formats.of("0", "88"))
        assertNull(Formats.of("-3", "4"))
        assertNull(Formats.of("1", "9"), "more elongated than 8:1")
        assertEquals("1:8", Formats.of("1", "8"))
    }

    @Test
    fun aCustomFormatIsOneThatTheAPIDoesNotHave() {
        assertTrue(Formats.isCustom("63:88"))
        assertFalse(Formats.isCustom("3:4"))
        assertFalse(Formats.isCustom("1:9"))
        assertFalse(Formats.isCustom("nonsense"))
    }

    @Test
    fun theSizesAreWholePatchesWithinTheBudgetAndTheTolerance() {
        fun size(ratio: String, size: String) = Formats.canvasSize(ratio, size)
        assertEquals(800 to 1120, size("63:88", "1K"), "no size within 0.1 % in 1K: the nearest, the biggest of them")
        assertEquals(1696 to 2368, size("63:88", "2K"))
        assertEquals(800 to 1248, size("57:89", "1K"))
        assertEquals(1600 to 2496, size("57:89", "2K"))
        assertEquals(672 to 1152, size("70:120", "1K"))
        assertEquals(1344 to 2304, size("70:120", "2K"))
        assertEquals(576 to 1728, size("1:3", "1K"))
        assertEquals(1152 to 3456, size("1:3", "2K"))
        // A base image is 2K at most: 4K is drawn as 2K.
        assertEquals(1696 to 2368, size("63:88", "4K"))
        // 512 pixels at least on each side: 8:1 takes 16 × 128 patches, more than 1K.
        assertNull(size("8:1", "1K"))
        assertEquals(5632 to 704, size("8:1", "2K"))
    }

    @Test
    fun aFirstImageOfACustomFormatIsMadeAt2KAtMost() {
        assertEquals(listOf("1K", "2K"), Formats.canvasSizes("63:88", listOf("1K", "2K", "4K", "8K")))
        assertEquals(listOf("2K"), Formats.canvasSizes("1:7", listOf("1K", "2K", "4K", "8K")))
        val card = Params(aspectRatio = "63:88", imageSize = "4K")
        assertEquals("2K", card.forSource(null).imageSize)
        // An image of the format keeps it by itself, at any size.
        val ofIt = Image(ImageId.random(), "a.png", 1696, 2368)
        assertFalse(card.drawsOverCanvas(ofIt))
        assertEquals("4K", card.forSource(ofIt).imageSize)
        val other = Image(ImageId.random(), "b.png", 864, 1152)
        assertTrue(card.drawsOverCanvas(other))
        assertEquals("2K", card.forSource(other).imageSize)
        assertEquals("4K", Params(aspectRatio = "3:4", imageSize = "4K").forSource(null).imageSize)
        // Nano Banana 2 Lite makes 1K only: it stays.
        assertEquals("1K", card.copy(model = ImageModels.nanoBanana2Lite.id, imageSize = "1K").forSource(null).imageSize)
    }

    @Test
    fun anImageIsOfAFormatWithinOnePercent() {
        assertTrue(Formats.matches(1696, 2368, "63:88"))
        assertTrue(Formats.matches(3436, 4800, "63:88"))
        // What Nano Banana 2 Lite made of a 63:88 canvas: 0.75 % off.
        assertTrue(Formats.matches(864, 1216, "63:88"))
        assertFalse(Formats.matches(864, 1152, "63:88"))
    }

    @Test
    fun anImageIsBroughtToWholePatchesBeforeAnUpscale() {
        assertEquals(1696 to 2368, Formats.snapped(1696, 2368))
        // 1008 is 31.5 patches: the API would stretch it.
        val (w, h) = Formats.snapped(1008, 1408)
        assertEquals(0, w % 32)
        assertEquals(0, h % 32)
        // None of its patches is within 0.1 % of it: the nearest, 0.23 % off rather than the 2 % of the stretch.
        assertTrue(kotlin.math.abs(w.toDouble() / h / (1008.0 / 1408) - 1) <= 0.003, "$w × $h")
        assertTrue((w / 32) * (h / 32) <= 32 * 44)
        val (w4, h4) = Formats.snapped(3436, 4800)
        assertTrue(w4 % 32 == 0 && h4 % 32 == 0 && kotlin.math.abs(w4.toDouble() / h4 / (3436.0 / 4800) - 1) <= Formats.TOLERANCE, "$w4 × $h4")
    }

    @Test
    fun aCustomFormatStaysForEveryModel() {
        assertEquals("63:88", Params(aspectRatio = "63:88").forModel(ImageModels.nanoBanana2Lite).aspectRatio)
        assertEquals(ImageModels.DEFAULT_ASPECT_RATIO, Params(aspectRatio = "1:9").forModel(ImageModels.nanoBanana3).aspectRatio)
    }
}
