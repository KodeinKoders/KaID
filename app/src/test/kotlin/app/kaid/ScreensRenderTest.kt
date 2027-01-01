package app.kaid

import app.kaid.core.Generator
import app.kaid.core.Params
import app.kaid.core.ProjectSession
import app.kaid.core.Settings
import app.kaid.core.gemini.GeminiClient
import app.kaid.mask.MaskEditorState
import app.kaid.mask.MaskModel
import app.kaid.mask.MaskTool
import app.kaid.project.ProjectScreen
import app.kaid.project.ProjectUi
import app.kaid.ui.English
import app.kaid.ui.ImageCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Draws KaID's screens with the design's sample project, in both themes, into `build/renders`: what is compared with `design/renders`. The checks
 * are few (the window has its parts); the pictures are what is looked at.
 */
@OptIn(ExperimentalPathApi::class)
class ScreensRenderTest {
    private val folder = Files.createTempDirectory("kaid-render").resolve("Phares de Bretagne")
    private val sample = SampleProject(folder)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client = GeminiClient({ null }, baseUrl = "http://127.0.0.1:9/v1beta")
    private val session = ProjectSession(sample.store, Generator(client, sample.store), scope)

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        // A save that was on its way may still write while the folder goes: it is a temporary one, what is left of it does not matter.
        runCatching { folder.parent.deleteRecursively() }
    }

    private fun warm() {
        Files.list(sample.store.images).use { files -> files.forEach { ImageCache.load(it, 0); ImageCache.load(it, 220) } }
    }

    private fun ui(): ProjectUi = ProjectUi(session).apply {
        params = Params(thinkingLevel = "medium")
        expanded = setOf(sample.root)
    }

    @Test
    fun theStripOfTheDesign() {
        warm()
        for (dark in listOf(true, false)) {
            val ui = ui()
            ui.select(sample.strip)
            ui.selectFrame(sample.frame3, 0)
            ui.versions = 3
            val image = render("project-strip-${if (dark) "dark" else "light"}", 1440, 920, dark) { ProjectScreen(ui, "Phares de Bretagne", {}) }
            assertTrue(image.width == 1440)
        }
    }

    @Test
    fun aCutFromTheFirstImage() {
        warm()
        val ui = ui()
        ui.select(sample.strip)
        ui.selectFrame(app.kaid.core.StepId("f1"))
        ui.versions = 3
        render("project-cut-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
    }

    @Test
    fun aSiblingBranchFromAVersion() {
        warm()
        val ui = ui()
        ui.select(sample.strip)
        ui.selectFrame(app.kaid.core.StepId("f2"), 0)
        render("project-sibling-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
    }

    @Test
    fun theRootOfTheDesign() {
        warm()
        for (dark in listOf(true, false)) {
            val ui = ui()
            ui.select(sample.root)
            render("project-root-${if (dark) "dark" else "light"}", 1440, 920, dark) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        }
        // An image of the root is the first image of a strip: the one that starts from it, or one to come.
        for ((name, image) in listOf("strip" to sample.dusk.id, "new" to sample.snow.id)) {
            val ui = ui()
            ui.select(sample.root)
            ui.selectRootImage(image)
            render("project-root-image-$name-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        }
        val ui = ui()
        ui.select(sample.root)
        render("project-root-english", 1440, 920, true, English) { ProjectScreen(ui, "Phares de Bretagne", {}) }
    }

    @Test
    fun aPortraitFormat() {
        warm()
        val ui = ui()
        ui.select(sample.strip)
        ui.params = ui.params.copy(aspectRatio = "9:16")
        render("project-portrait-light", 1440, 920, false) { ProjectScreen(ui, "Phares de Bretagne", {}) }
    }

    @Test
    fun severalNodesChosenInTheTree() {
        warm()
        val ui = ui()
        val project = session.project.value
        ui.select(sample.strip)
        ui.mark(project.nodes.first { it.displayName == "Upscale 4K" }.id, project.nodes.map { it.id }, range = false)
        render("project-marked-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
    }

    @Test
    fun theBranchesAtTheEndOfAStrip() {
        warm()
        session.update { it.copy(nodes = it.nodes + sample.branchesOfTheStorm()) }
        val ui = ui()
        ui.select(sample.strip)
        render("project-strip-branches-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
    }

    @Test
    fun theFirstImageOfAStripFromAStrip() {
        warm()
        val parent = session.project.value.node(sample.strip)
        val branch = app.kaid.core.Node(
            app.kaid.core.NodeId("clearing"), app.kaid.core.NodeKind.Strip, parent = sample.strip, origin = parent.frames[1].shown!!.id, name = "Éclaircie",
            model = parent.model,
            frames = listOf(app.kaid.core.Frame(app.kaid.core.StepId("c1"), app.kaid.core.Operation.Variation, "Éclaircie", "Une éclaircie", Params(), listOf(sample.dawn))),
        )
        session.update { it.copy(nodes = it.nodes + branch) }
        val ui = ui()
        ui.expanded = ui.expanded + sample.strip
        ui.selectOrigin(branch)
        render("project-strip-origin-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
    }

    @Test
    fun theThoughtsAndTheInformation() {
        warm()
        val ui = ui()
        ui.select(sample.root)
        ui.selectRootImage(sample.dusk.id)
        ui.tab = app.kaid.project.SideTab.Thoughts
        render("project-thoughts-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        ui.tab = app.kaid.project.SideTab.Info
        render("project-info-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
    }

    @Test
    fun theWelcomeAndTheSettings() {
        for (dark in listOf(true, false)) {
            val t = if (dark) "dark" else "light"
            render("welcome-$t", 760, 560, dark) { WelcomeContent("", client, onStart = {}) }
            render("about-$t", 360, 412, dark) { AboutContent() }
            render("welcome-valid-$t", 760, 560, dark) {
                WelcomeContent("AIzaSyFAKE", client, onStart = {}, initialTest = KeyTest.Valid(listOf("Nano Banana 3", "Nano Banana 2 Lite")))
            }
            for (section in SettingsSection.entries) {
                render("settings-${section.name.lowercase()}-$t", 980, 680, dark) {
                    SettingsContent(Settings(), "AIzaSyFAKE", client, Path.of("/Users/someone/Pictures/KaID"), {}, {}, section, KeyTest.Valid(listOf("a", "b", "c")))
                }
            }
        }
    }

    @Test
    fun theNewDiscussion() {
        warm()
        for (dark in listOf(true, false)) {
            val ui = ui()
            val files = listOf(
                app.kaid.core.PromptFile(sample.pastel.file, "palette pastel.png", "image/png"),
                app.kaid.core.PromptFile(sample.dawn.file, "aube.png", "image/png"),
                app.kaid.core.PromptFile("brief.pdf", "Cahier des charges.pdf", "application/pdf"),
            )
            ui.newDiscussionParams = { Params(thinkingLevel = "medium", files = files) }
            ui.startNewDiscussion()
            ui.prompt = "Un phare breton au crépuscule, mer calme, lumière dorée"
            render("new-discussion-${if (dark) "dark" else "light"}", 1440, 920, dark) { ProjectScreen(ui, "Phares de Bretagne", {}) }
            if (dark) {
                // A sound, which Nano Banana 3 does not hear: in red, and the button waits.
                ui.params = ui.params.copy(files = files + app.kaid.core.PromptFile("voix.wav", "consigne.wav", "audio/wav"))
                render("new-discussion-file-not-taken-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
                // Files dragged over the window: the prompt says it takes them.
                ui.params = ui.params.copy(files = files)
                ui.draggingFiles = true
                render("new-discussion-dropping-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
                ui.draggingFiles = false
            }
            // A custom format, a poker card: a first image of it is 2K at most.
            ui.params = ui.params.copy(files = emptyList(), aspectRatio = "63:88", imageSize = "4K")
            render("new-discussion-custom-format-${if (dark) "dark" else "light"}", 1440, 920, dark) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        }
    }

    @Test
    fun theToolsInTheComposer() {
        warm()
        for (tool in listOf(app.kaid.core.Tool.Segmentation, app.kaid.core.Tool.Upscaling, app.kaid.core.Tool.Layers, app.kaid.core.Tool.Outpaint)) {
            val ui = ui()
            ui.select(sample.strip)
            val image = ui.resolve(session.project.value)!!.image!!
            ui.action = app.kaid.project.ImageAction(tool, app.kaid.project.ImageRef(sample.strip, image.id))
            render("composer-${tool.name.lowercase()}-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
            if (tool == app.kaid.core.Tool.Outpaint) {
                // Nothing added: the image alone, not a checkerboard over the whole stage.
                ui.outpaint = ui.outpaint.copy(horizontal = "0", vertical = "0")
                render("composer-outpaint-nothing-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
            }
        }
    }

    @Test
    fun theMaskEditor() {
        val picture = picture(Scene.Storm, 1920, 1080)
        val model = MaskModel(1920, 1080)
        model.shape(MaskTool.Ellipse, 640f, 640f, 940f, 820f, true)
        model.addSelection()
        model.shape(MaskTool.Rectangle, 1150f, 1000f, 1450f, 1150f, true)
        warm()
        for (dark in listOf(true, false)) {
            // In the project's window: the mask on the stage, its prompt in the composer.
            val ui = ui()
            ui.select(sample.strip)
            val image = ui.resolve(session.project.value)!!.image!!
            ui.action = app.kaid.project.ImageAction(app.kaid.core.Tool.MaskEdit, app.kaid.project.ImageRef(sample.strip, image.id))
            ui.mask = MaskEditorState(image.copy(width = 1920, height = 1080), picture, model)
            ui.prompt = "Ajoute une mouette en vol devant le phare"
            ui.versions = 3
            render("mask-editor-${if (dark) "dark" else "light"}", 1440, 920, dark) { ProjectScreen(ui, "Phares de Bretagne", {}) }
            if (dark) {
                // A smaller window, with a model that takes no mask: the composer at its tallest.
                ui.params = ui.params.copy(model = app.kaid.core.ImageModels.nanoBanana2Lite.id)
                render("mask-editor-small-dark", 1200, 760, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
            }
        }
    }

    @Test
    fun anEmptyProject() {
        // Nothing in it yet: the tree and the stage say how to start, from a prompt or from an image.
        session.update { app.kaid.core.Project() }
        val ui = ProjectUi(session)
        for (dark in listOf(true, false)) {
            render("project-empty-${if (dark) "dark" else "light"}", 1440, 920, dark) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        }
    }
}
