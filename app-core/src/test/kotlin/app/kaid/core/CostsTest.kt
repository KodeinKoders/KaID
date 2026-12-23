package app.kaid.core

import kotlin.test.Test
import kotlin.test.assertEquals

class CostsTest {
    private fun image() = Image(ImageId.random(), "${shortId()}.png", 1024, 1024)

    @Test
    fun aCallCostsItsTokensAtThePricesOfItsModel() {
        // The recorded answer of Nano Banana 3: 13 tokens of prompt, 1647 of thoughts, a 1K image of 1120 tokens.
        val call = CallUsage(ImageModels.nanoBanana3.id, input = 13, textOutput = 1647, imageOutput = 1120)
        assertEquals(0.045972, call.cost.dollars, 1e-9)
        // A 1K image alone costs what Google's page says.
        assertEquals(0.0336, CallUsage(ImageModels.nanoBanana2Lite.id, imageOutput = 1120).cost.dollars, 1e-9)
        // A model that KaID does not know has no price.
        assertEquals(Cost.None, CallUsage("gemini-unknown", imageOutput = 1120).cost)
    }

    @Test
    fun aNodeCostsItsCallsAndThoseOfAllThatComesFromItButACopyCostsNothing() {
        val first = image()
        val root = Node(
            NodeId.random(), NodeKind.Root,
            turns = listOf(
                Turn(StepId.random(), "a lighthouse", Params(), images = listOf(first), calls = listOf(CallUsage(ImageModels.nanoBanana3.id, imageOutput = 1120, images = listOf(first.id)))),
            ),
        )
        val layers = listOf(image(), image())
        val strip = Node(
            NodeId.random(), NodeKind.Strip, parent = root.id, origin = first.id,
            frames = listOf(
                Frame(
                    StepId.random(), Operation.Layers, "Couches", "", Params(), versions = layers,
                    calls = listOf(CallUsage(ImageModels.nanoBanana3.id, imageOutput = 2240, images = layers.map { it.id })),
                ),
            ),
        )
        val project = Project(nodes = listOf(root, strip))
        assertEquals(0.0672, project.cost(strip.id).dollars, 1e-9)
        assertEquals(0.1008, project.cost(root.id).dollars, 1e-9)
        assertEquals(2, project.cost(root.id).calls)
        assertEquals(project.cost(root.id), project.cost())
        // The call that made both layers is found from either.
        assertEquals(strip.frames.single().calls.single(), strip.frames.single().calls.callOf(layers[1].id))
        // A copy made no call: the project costs what it did.
        val (copied, copy) = project.duplicate(root.id)
        assertEquals(Cost.None, copied.cost(copy))
        assertEquals(project.cost(), copied.cost())
    }
}
