package app.kaid.core

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutpaintTest {
    private fun png(width: Int, height: Int, color: Color): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply { this.color = color; fillRect(0, 0, width, height); dispose() }
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    private fun read(bytes: ByteArray) = ImageIO.read(ByteArrayInputStream(bytes))

    @Test
    fun theFrameIsTheImageAndWhatIsAddedPlacedAtItsAnchor() {
        val plan = Outpainting.plan(864, 1152, 648, 0, Anchor.Left)!!
        assertEquals(OutpaintPlan(1512, 1152, 0, 0, 864, 1152), plan)
        assertEquals(OutpaintPlan(1512, 1152, 648, 0, 864, 1152), Outpainting.plan(864, 1152, 648, 0, Anchor.Right))
        assertEquals(OutpaintPlan(1512, 1352, 324, 100, 864, 1152), Outpainting.plan(864, 1152, 648, 200, Anchor.Center))
        assertNull(Outpainting.plan(864, 1152, 0, 0, Anchor.Center), "nothing added")
        assertNull(Outpainting.plan(1000, 1000, 8000, 0, Anchor.Center), "more elongated than 8:1")
        assertNull(Outpainting.plan(1000, 1000, -10, 0, Anchor.Center))
    }

    @Test
    fun aFrameOverTheBudgetOfABaseImageIsSentSmaller() {
        // 1696 × 2368 made twice as wide: over 2K, brought down with the image.
        val plan = Outpainting.plan(1696, 2368, 1696, 0, Anchor.Left)!!
        assertTrue(maskSize(plan.width, plan.height) == plan.width to plan.height, "$plan is in the budget")
        assertTrue(kotlin.math.abs(plan.width.toDouble() / plan.height - 3392.0 / 2368) < 0.01)
        assertEquals(plan.width / 2, plan.imageWidth, "the image is half the frame, as it was")
    }

    @Test
    fun theModelDrawsTheNewAreaAndABandOfTheImageWhichKeepsItsOwnPixels() {
        val plan = Outpainting.plan(600, 600, 300, 0, Anchor.Left)!!
        val composition = Outpainting.compose(png(600, 600, Color.RED), plan)
        val base = read(composition.base)
        val mask = read(composition.mask)
        assertEquals(900 to 600, base.width to base.height)
        assertEquals(Color.RED.rgb, base.getRGB(10, 10))
        assertEquals(Color(128, 128, 128).rgb, base.getRGB(800, 10))
        // Black where the model keeps the image, white in the new area and in the band along the image's right side, where they meet.
        assertEquals(0, mask.raster.getSample(10, 10, 0))
        assertEquals(255, mask.raster.getSample(800, 10, 0))
        assertEquals(255, mask.raster.getSample(600 - plan.band / 2, 300, 0))
        assertEquals(0, mask.raster.getSample(600 - plan.band - 2, 300, 0))

        // The model's image, all blue: the image goes back over it, faded into the band.
        val out = read(Outpainting.recompose(png(900, 600, Color.BLUE), composition.image, plan))
        assertEquals(900 to 600, out.width to out.height)
        assertEquals(Color.RED.rgb, out.getRGB(10, 10) or (0xff shl 24))
        assertEquals(Color.BLUE.rgb, out.getRGB(800, 10) or (0xff shl 24))
        val seam = Color(out.getRGB(600 - plan.band / 2, 300))
        assertTrue(seam.red in 60..200 && seam.blue in 60..200, "faded in the band: $seam")
        // A model's image of another size is brought to the frame's.
        assertEquals(900 to 600, read(Outpainting.recompose(png(450, 300, Color.BLUE), composition.image, plan)).let { it.width to it.height })
    }

    @Test
    fun whereTheImageIsTransparentTheModelsImageShows() {
        // A layer: red on its left half, transparent on its right half.
        val layer = BufferedImage(600, 600, BufferedImage.TYPE_INT_ARGB)
        layer.createGraphics().apply { color = Color.RED; fillRect(0, 0, 300, 600); dispose() }
        val bytes = ByteArrayOutputStream().also { ImageIO.write(layer, "png", it) }.toByteArray()
        val plan = Outpainting.plan(600, 600, 300, 0, Anchor.Left)!!
        val composition = Outpainting.compose(bytes, plan)
        assertEquals(Color(128, 128, 128).rgb, read(composition.base).getRGB(450, 300), "the model sees it over the grey")
        val out = read(Outpainting.recompose(png(900, 600, Color.BLUE), composition.image, plan))
        assertEquals(Color.RED.rgb, out.getRGB(100, 300) or (0xff shl 24))
        assertEquals(Color.BLUE.rgb, out.getRGB(450, 300) or (0xff shl 24))
    }

    @Test
    fun theContextOfALaterCallSaysWhatWasAskedNotTheMask() {
        val image = Image(ImageId.random(), "a.png", 1296, 1152)
        val frame = Frame(StepId.random(), Operation.Outpaint, "", "a beach", Params(), listOf(image), mask = "m.png", outpaint = OutpaintPlan(1296, 1152, 0, 0, 864, 1152))
        val exchange = Exchange(Outpainting.historyPrompt(frame.prompt), frame.params.files, image)
        assertTrue(exchange.prompt.startsWith("Extend the picture") && exchange.prompt.endsWith("a beach"))
    }

    @Test
    fun aFrameBroughtDownToTheBudgetStaysInIt() {
        // A phone's photo made half as wide again, and a 2K image of Nano Banana 3 in 16:9: rounded, their heights took a row of patches more.
        for ((width, height) in listOf(4032 to 3024, 2720 to 1530)) {
            val plan = Outpainting.plan(width, height, width / 2, 0, Anchor.Left)!!
            assertEquals(plan.width to plan.height, maskSize(plan.width, plan.height), "$width × $height")
        }
    }
}
