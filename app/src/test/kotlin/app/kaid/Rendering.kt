@file:OptIn(ExperimentalComposeUiApi::class)

package app.kaid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import app.kaid.core.CallUsage
import app.kaid.core.Frame
import app.kaid.core.Image
import app.kaid.core.ImageId
import app.kaid.core.Node
import app.kaid.core.NodeId
import app.kaid.core.NodeKind
import app.kaid.core.Operation
import app.kaid.core.Params
import app.kaid.core.Project
import app.kaid.core.ProjectStore
import app.kaid.core.StepId
import app.kaid.core.Thought
import app.kaid.core.Turn
import app.kaid.ui.KaidTheme
import app.kaid.ui.LocalStrings
import app.kaid.ui.Strings
import app.kaid.ui.French
import org.jetbrains.skia.EncodedImageFormat
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Path

/**
 * Draws [content] in KaID's theme at a density of 1 (the design's size), several frames so that the images decoded off the UI thread are there,
 * and keeps the image in `build/renders`, to compare with `design/renders`.
 */
internal fun render(name: String, width: Int, height: Int, dark: Boolean, strings: Strings = French, content: @Composable () -> Unit): org.jetbrains.skia.Image {
    val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
        KaidTheme(dark) { CompositionLocalProvider(LocalStrings provides strings, content = content) }
    }
    try {
        var image = scene.render(0)
        for (frame in 1..6) {
            Thread.sleep(120)
            image = scene.render(frame * 16_000_000L)
        }
        File("build/renders").apply { mkdirs() }.resolve("$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        return image
    } finally {
        scene.close()
    }
}

/** The design's scenes: a lighthouse at dusk, at night, in a storm… drawn as the design draws them, to stand for generated images. */
internal enum class Scene(val sky1: Int, val sky2: Int, val sun: Int, val sea: Int, val clouds: Boolean = false) {
    Dusk(0x3B3A7A, 0xE8845A, 0xFFD38A, 0x2B4A7A),
    Dusk2(0x4A3A7A, 0xF0925A, 0xFFD38A, 0x2E4F7A),
    Dusk3(0x2F3A6E, 0xE36F5A, 0xFFC27A, 0x27436E),
    Dawn(0x6F86BF, 0xF5B58A, 0xFFE2A8, 0x456A9C),
    Dawn2(0x5E78B0, 0xF8C49A, 0xFFEDC0, 0x4E7298),
    Storm(0x2A2F45, 0x5C6480, 0x9AA3BD, 0x1F3350, clouds = true),
    Storm2(0x1D2133, 0x444B66, 0x7A839E, 0x18283F, clouds = true),
    Night(0x0B1030, 0x1B2A5A, 0xF4F1DE, 0x0F1E3F),
    Snow(0xB8C6D9, 0xE6EEF5, 0xFFFFFF, 0x7C93AD),
    Pastel(0xCDB4DB, 0xFFC8DD, 0xFFAFCC, 0xA2D2FF),
}

/** A picture of [scene], [width] × [height], as the design draws it in a box of 160 × 90. */
internal fun picture(scene: Scene, width: Int = 640, height: Int = 360): BufferedImage {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.scale(width / 160.0, height / 90.0)
    g.paint = GradientPaint(0f, 0f, Color(scene.sky1), 0f, 55f, Color(scene.sky2))
    g.fillRect(0, 0, 160, 55)
    g.color = Color(scene.sun)
    g.fillOval(109, 37, 18, 18)
    if (scene.clouds) {
        g.color = Color(0x11, 0x16, 0x2A, 140)
        g.fillOval(10, 7, 60, 14)
        g.fillOval(61, 14, 68, 16)
        g.fillOval(118, 6, 44, 12)
    }
    g.color = Color(scene.sea)
    g.fillRect(0, 55, 160, 35)
    g.color = Color(0x1F2A3D)
    g.fillPolygon(intArrayOf(22, 30, 52, 60), intArrayOf(72, 58, 58, 72), 4)
    g.color = Color(0xF4EDE4)
    g.fillPolygon(intArrayOf(37, 45, 48, 34), intArrayOf(30, 30, 58, 58), 4)
    g.color = Color(0xC8483C)
    g.fillRect(36, 38, 10, 3)
    g.fillRect(35, 47, 12, 3)
    g.color = Color(0xFFD38A)
    g.fillRect(36, 24, 10, 6)
    g.color = Color(0x2A2F45)
    g.fillPolygon(intArrayOf(35, 41, 47), intArrayOf(24, 18, 24), 3)
    g.dispose()
    return image
}

/** The design's project, "Phares de Bretagne": three discussions, a strip of three images with versions, and branches. */
internal class SampleProject(folder: Path) {
    val store: ProjectStore = ProjectStore.create(folder)
    private var time = 1_766_000_000_000L

    private fun image(scene: Scene, thoughts: List<Thought> = emptyList()): Image {
        val bytes = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(picture(scene), "png", it) }.toByteArray()
        val name = store.writeImage(bytes)
        return Image(ImageId.random(), name, 1920, 1080, createdAt = time++, thoughts = thoughts)
    }

    // The design's images are 16:9, at 2K, rather than the defaults of a new discussion.
    private val nb3 = Params(aspectRatio = "16:9", imageSize = "2K", thinkingLevel = "medium")

    val root = NodeId("root1")
    val strip = NodeId("strip2")
    val dusk = image(Scene.Dusk, listOf(Thought("**Analyse de la demande.** Phare isolé, lumière de fin de journée, mer calme.\n\n**Composition.** Phare au tiers gauche, soleil bas à droite.")))
    val dusk2 = image(Scene.Dusk2)
    val dusk3 = image(Scene.Dusk3)
    val dawn = image(Scene.Dawn)
    val dawn2 = image(Scene.Dawn2)
    val snow = image(Scene.Snow)
    val storm = image(Scene.Storm)
    val storm2 = image(Scene.Storm2)
    val stormB = image(Scene.Storm)
    val gullA = image(Scene.Storm2)
    val gullB = image(Scene.Storm)
    val night = image(Scene.Night)
    val pastel = image(Scene.Pastel)

    val frame3 = StepId("f3")

    /**
     * Three strips that go on from the last image of "Ciel orageux", each of one image, to add to the project: the end of its line is then their
     * grid of thumbnails.
     */
    fun branchesOfTheStorm(): List<Node> = listOf("Éclaircie" to dawn, "Nuit d'orage" to night, "Pastel" to pastel).mapIndexed { i, (name, last) ->
        Node(
            NodeId("storm-branch-$i"), NodeKind.Strip, parent = strip, origin = gullA.id, name = name,
            frames = listOf(Frame(StepId("storm-branch-$i-1"), Operation.Variation, name, name, nb3, listOf(last))),
        )
    }

    // Every image came with its call, billed as a 2K image of its model with a short prompt and some thoughts: the tree and the Infos tab say
    // what they cost.
    val project = paid(Project(
        nodes = listOf(
            Node(
                root, NodeKind.Root, name = "Phare au crépuscule",
                turns = listOf(
                    Turn(StepId("t1"), "Un phare breton au crépuscule, mer calme, lumière dorée", nb3, 3, listOf(dusk, dusk2, dusk3)),
                    Turn(StepId("t2"), "Un phare breton à l'aube, brume légère, lumière rose", nb3, 2, listOf(dawn, dawn2)),
                    // With files: an image and a brief, under its bubble.
                    Turn(
                        StepId("t3"), "Un phare breton sous la neige, style aquarelle",
                        nb3.copy(files = listOf(app.kaid.core.PromptFile(pastel.file, "palette.png", "image/png"), app.kaid.core.PromptFile("brief.pdf", "Cahier des charges.pdf", "application/pdf"))),
                        3, listOf(snow),
                    ),
                ),
            ),
            Node(
                strip, NodeKind.Strip, parent = root, origin = dusk.id,
                frames = listOf(
                    Frame(StepId("f1"), Operation.Variation, "Ciel orageux", "Même scène avec un ciel plus orageux, nuages lourds", nb3, listOf(storm)),
                    Frame(StepId("f2"), Operation.Variation, "Nuages plus lourds", "Assombris encore les nuages, plus de relief", nb3, listOf(stormB, storm2), retained = 1, count = 2),
                    Frame(frame3, Operation.MaskEdit, "Ajout d'une mouette", "Ajoute une mouette en vol devant le phare (zone masquée)", nb3, listOf(gullA, gullB), count = 3),
                ),
            ),
            Node(
                NodeId("strip3"), NodeKind.Strip, parent = root, origin = dawn.id,
                frames = listOf(Frame(StepId("f4"), Operation.Variation, "Version de nuit", "Même scène, de nuit, avec une lune", nb3, listOf(night))),
            ),
            Node(
                NodeId("strip4"), NodeKind.Strip, parent = root, origin = dusk.id,
                frames = listOf(Frame(StepId("f5"), Operation.Upscaling, "Upscale 4K", "", nb3, listOf(dusk2))),
            ),
            Node(
                NodeId("root2"), NodeKind.Root, model = "gemini-3.1-flash-lite-image", name = "Logo KaTTY pastel",
                turns = listOf(Turn(StepId("t4"), "Un logo de chat stylisé, palette pastel", Params(model = "gemini-3.1-flash-lite-image", aspectRatio = "16:9", imageSize = "1K"), 1, listOf(pastel))),
            ),
        ),
    ))

    private fun paid(project: Project): Project {
        fun call(model: String, image: Image) = CallUsage(model, input = 260, textOutput = 900, imageOutput = 1680, images = listOf(image.id))
        return project.copy(
            nodes = project.nodes.map { node ->
                node.copy(
                    turns = node.turns.map { turn -> turn.copy(calls = turn.images.map { call(turn.params.model, it) }) },
                    frames = node.frames.map { frame -> frame.copy(calls = frame.versions.map { call(frame.params.model, it) }) },
                )
            },
        )
    }

    init {
        store.save(project)
    }
}
