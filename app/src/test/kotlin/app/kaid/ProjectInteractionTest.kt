@file:OptIn(ExperimentalTestApi::class)

package app.kaid

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.geometry.Offset
import app.kaid.core.Generator
import app.kaid.core.Params
import app.kaid.core.ProjectSession
import app.kaid.core.gemini.GeminiClient
import app.kaid.mask.MaskEditorState
import app.kaid.mask.MaskModel
import app.kaid.project.ProjectScreen
import app.kaid.project.ProjectUi
import app.kaid.project.attachFiles
import app.kaid.ui.French
import app.kaid.ui.KaidTheme
import app.kaid.ui.LocalStrings
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import app.kaid.core.addResults
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import app.kaid.core.abandon
import kotlin.test.assertTrue

/** The shortcuts' modifier of the system that runs the tests: ⌘ on macOS, Ctrl elsewhere. */
private val SHORTCUT_KEY = if (app.kaid.ui.usesCommandKey) Key.MetaLeft else Key.CtrlLeft

/**
 * Drives the project screen as the user does (typing, clicking, right-clicking, dragging), against a local server that answers as the Gemini
 * API does: what the renders cannot tell, that the buttons do what they say.
 */
@OptIn(ExperimentalPathApi::class)
class ProjectInteractionTest {
    private val folder = Files.createTempDirectory("kaid-ui").resolve("Phares de Bretagne")
    private val sample = SampleProject(folder)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val requests = AtomicInteger()
    private val bodies = java.util.Collections.synchronizedList(mutableListOf<String>())
    private val sse = javaClass.getResource("/gemini/stream-thoughts.sse")!!.readText()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        server.createContext("/") { exchange ->
            bodies += exchange.requestBody.readAllBytes().decodeToString()
            requests.incrementAndGet()
            val bytes = sse.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    private val client = GeminiClient({ "k" }, baseUrl = "http://127.0.0.1:${server.address.port}/v1beta")
    private val session = ProjectSession(sample.store, Generator(client, sample.store), scope, saveDelayMillis = 10)
    private val ui = ProjectUi(session).apply {
        params = Params(thinkingLevel = "medium")
        expanded = setOf(sample.root)
    }

    @AfterTest
    fun stop() {
        scope.cancel()
        server.stop(0)
        // A save that was on its way may still write while the folder goes: it is a temporary one, what is left of it does not matter.
        runCatching { folder.parent.deleteRecursively() }
    }

    /** The choice of a ChoiceRow that is chosen: its cell says it is selected. */
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertIsSelectedChoice() = assert(
        androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isSelected()) or androidx.compose.ui.test.isSelected(),
    )

    private fun screen(test: androidx.compose.ui.test.ComposeUiTest) = test.setContent {
        KaidTheme(dark = true) {
            CompositionLocalProvider(LocalStrings provides French) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        }
    }

    /** The screen with the keys of its window, as ProjectWindow gives them: a mask edit's before the control that has the focus, the others after. */
    private fun windowScreen(test: androidx.compose.ui.test.ComposeUiTest) = test.setContent {
        KaidTheme(dark = true) {
            CompositionLocalProvider(LocalStrings provides French) {
                androidx.compose.foundation.layout.Box(
                    androidx.compose.ui.Modifier
                        .onPreviewKeyEvent { app.kaid.project.handleMaskKey(ui, it) }
                        .onKeyEvent { app.kaid.project.handleProjectKey(ui, it) },
                ) {
                    ProjectScreen(ui, "Phares de Bretagne", {})
                }
            }
        }
    }

    @Test
    fun aPromptTypedAndGeneratedGivesItsImages() = runComposeUiTest {
        ui.select(sample.root)
        ui.parallel = 2
        screen(this)
        val before = session.project.value[sample.root]!!.turns.size
        onAllNodes(hasSetTextAction()).onFirst().performTextInput("Un phare sous la pluie")
        onNodeWithText(French.generateImages(2)).performClick()
        waitUntil(timeoutMillis = 10_000) {
            session.project.value[sample.root]!!.turns.let { it.size == before + 1 && it.last().images.size == 2 }
        }
        val turn = session.project.value[sample.root]!!.turns.last()
        assertEquals("Un phare sous la pluie", turn.prompt)
        assertEquals(2, requests.get())
        waitForIdle()
        // The new turn is shown: its prompt is in the conversation.
        onAllNodesWithText("Un phare sous la pluie").onFirst().assertExists()
    }

    @Test
    fun theButtonPlusStartsADiscussionInTheWindow() = runComposeUiTest {
        ui.select(sample.strip)
        ui.newDiscussionParams = { Params(model = "gemini-3.1-flash-lite-image", imageSize = "1K") }
        screen(this)
        val roots = session.project.value.roots.size
        onNodeWithContentDescription(French.newDiscussion).performClick()
        waitForIdle()
        // Nothing is selected, the panel has the parameters of a new discussion, and the composer makes a root.
        assertEquals(null, ui.node)
        assertEquals("gemini-3.1-flash-lite-image", ui.params.model)
        onAllNodesWithText(French.newDiscussionHint).onFirst().assertExists()
        onNodeWithText("3").performClick()
        onAllNodes(hasSetTextAction()).onFirst().performTextInput("Un phare sous la neige")
        onNodeWithText(French.generateImages(3)).performClick()
        waitUntil(timeoutMillis = 10_000) {
            session.project.value.roots.size == roots + 1 && session.project.value.roots.last().turns.single().images.size == 3
        }
        val root = session.project.value.roots.last()
        assertEquals("Un phare sous la neige", root.turns.single().prompt)
        assertEquals("gemini-3.1-flash-lite-image", root.turns.single().params.model)
        assertEquals(root.id, ui.node)
        assertFalse(ui.drafting)
        assertEquals(3, requests.get())
    }

    @Test
    fun aProjectWithoutDiscussionStartsOneFromItsComposer() = runComposeUiTest {
        val empty = app.kaid.core.ProjectStore.create(folder.resolveSibling("Vide"))
        val session = ProjectSession(empty, Generator(client, empty), scope, saveDelayMillis = 10)
        val ui = ProjectUi(session).apply { params = Params(model = "gemini-3.1-flash-lite-image", imageSize = "1K") }
        setContent {
            KaidTheme(dark = true) {
                CompositionLocalProvider(LocalStrings provides French) { ProjectScreen(ui, "Vide", {}) }
            }
        }
        // One image by default.
        onAllNodes(hasSetTextAction()).onFirst().performTextInput("Un phare")
        onNodeWithText(French.generateImages(1)).performClick()
        waitUntil(timeoutMillis = 10_000) { session.project.value.roots.singleOrNull()?.turns?.single()?.images?.size == 1 }
    }

    @Test
    fun aPromptIsSelectedAndCopied() = runComposeUiTest {
        ui.select(sample.root)
        // A clipboard of the test's own: the system's is the user's, who may copy something while the tests run.
        var copied: androidx.compose.ui.platform.ClipEntry? = null
        val clipboard = object : androidx.compose.ui.platform.Clipboard {
            override suspend fun getClipEntry() = copied
            override suspend fun setClipEntry(clipEntry: androidx.compose.ui.platform.ClipEntry?) { copied = clipEntry }
        }
        setContent {
            KaidTheme(dark = true) {
                CompositionLocalProvider(LocalStrings provides French, androidx.compose.ui.platform.LocalClipboard provides clipboard) {
                    ProjectScreen(ui, "Phares de Bretagne", {})
                }
            }
        }
        val prompt = "Un phare breton sous la neige, style aquarelle"
        // A drag across the prompt selects it, ⌘C copies it.
        onNodeWithText(prompt).performMouseInput {
            moveTo(Offset(1f, centerY))
            press()
            for (step in 1..10) moveTo(Offset(width * step / 10f - 1f, centerY))
            release()
        }
        waitForIdle()
        onNodeWithText(prompt).performKeyInput {
            keyDown(SHORTCUT_KEY)
            pressKey(Key.C)
            keyUp(SHORTCUT_KEY)
        }
        waitForIdle()
        val text = (copied?.nativeClipEntry as? java.awt.datatransfer.Transferable)?.getTransferData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String
        assertTrue(!text.isNullOrEmpty() && prompt.contains(text), "The selected prompt is copied: '$text'")
    }

    @Test
    fun thePromptUnderTheImageIsCopiedByAClick() = runComposeUiTest {
        val strip = session.project.value.node(sample.strip)
        ui.select(sample.strip)
        ui.selectFrame(strip.frames[1].id)
        var copied: androidx.compose.ui.platform.ClipEntry? = null
        val clipboard = object : androidx.compose.ui.platform.Clipboard {
            override suspend fun getClipEntry() = copied
            override suspend fun setClipEntry(clipEntry: androidx.compose.ui.platform.ClipEntry?) { copied = clipEntry }
        }
        setContent {
            KaidTheme(dark = true) {
                CompositionLocalProvider(LocalStrings provides French, androidx.compose.ui.platform.LocalClipboard provides clipboard) {
                    ProjectScreen(ui, "Phares de Bretagne", {})
                }
            }
        }
        val prompt = strip.frames[1].prompt
        onNode(androidx.compose.ui.test.hasText(prompt) and androidx.compose.ui.test.hasClickAction()).performClick()
        waitForIdle()
        val text = (copied?.nativeClipEntry as? java.awt.datatransfer.Transferable)?.getTransferData(java.awt.datatransfer.DataFlavor.stringFlavor) as? String
        assertEquals(prompt, text)
        assertEquals("✓ ${French.promptCopied}", ui.toast)
    }

    @Test
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    fun anImageOfTheRootOpensAsAStripToComeAndItsFirstCallMakesIt() = runComposeUiTest {
        ui.select(sample.root)
        screen(this)
        val nodes = session.project.value.nodes.size
        val snow = session.project.value.node(sample.root).rootImages.indexOfFirst { it.id == sample.snow.id } + 1
        onNodeWithContentDescription(French.discussionImage(snow)).performClick()
        waitForIdle()
        // Shown as the first image of a strip to come: nothing is made.
        assertEquals(sample.root, ui.node)
        assertEquals(sample.snow.id, ui.rootImage)
        assertEquals(nodes, session.project.value.nodes.size)
        onNodeWithText(French.nextImage(1)).assertExists()
        onAllNodes(hasSetTextAction()).onFirst().performTextInput("Ajoute un bonhomme de neige")
        onNodeWithText(French.createChild(1)).performClick()
        waitUntil(timeoutMillis = 10_000) { session.project.value.nodes.size == nodes + 1 }
        val strip = session.project.value.childrenOf(sample.root, sample.snow.id).single()
        assertEquals(strip.id, ui.node)
        waitUntil(timeoutMillis = 10_000) { session.project.value.node(strip.id).frames.single().versions.size == 1 }
        // Before the strip's first image, the way back to the discussion.
        onNodeWithContentDescription(French.backToDiscussion(session.project.value.node(sample.root).displayName)).performClick()
        waitForIdle()
        assertEquals(sample.root, ui.node)
        assertEquals(null, ui.rootImage)
        assertEquals(sample.root, ui.shownNode(session.project.value))
        // From the strip's first image, Escape goes back to the conversation too.
        ui.selectOrigin(session.project.value.node(strip.id))
        waitForIdle()
        assertEquals(sample.snow.id, ui.rootImage)
        assertEquals(strip.id, ui.shownNode(session.project.value))
        // (A text field keeps Escape, as any does: the window has it when no field has the focus.)
        assertTrue(app.kaid.project.handleProjectKey(ui, androidx.compose.ui.input.key.KeyEvent(Key.Escape, androidx.compose.ui.input.key.KeyEventType.KeyDown)))
        waitForIdle()
        assertEquals(null, ui.rootImage)
    }

    @Test
    fun anImageOfTheRootWithAStripOpensThatStrip() = runComposeUiTest {
        ui.select(sample.root)
        screen(this)
        val project = session.project.value
        val dawn = project.node(sample.root).rootImages.indexOfFirst { it.id == sample.dawn.id } + 1
        val strip = project.childrenOf(sample.root, sample.dawn.id).first()
        onNodeWithContentDescription(French.discussionImage(dawn)).performClick()
        waitForIdle()
        assertEquals(sample.dawn.id, ui.rootImage)
        assertEquals(strip.id, ui.shownNode(project))
        assertEquals(project.nodes.size, session.project.value.nodes.size)
        // A new branch from it goes beside the strip, which does not change: the scissors before its first image say so, in their tooltip only.
        val note = French.originBranchNote(strip.displayName)
        onNodeWithText(note).assertDoesNotExist()
        onNodeWithContentDescription(note).performMouseInput { moveTo(center) }
        mainClock.advanceTimeBy(2_000)
        waitForIdle()
        onAllNodesWithText(note).onFirst().assertExists()
        onAllNodes(androidx.compose.ui.test.isRoot()).onFirst().performMouseInput { moveTo(Offset(1f, 1f)) }
        mainClock.advanceTimeBy(2_000)
        waitForIdle()
        // Its frames are in the film, after the image: one of them opens the strip there.
        onAllNodesWithText(strip.frames.first().title).onLast().performClick()
        waitForIdle()
        assertEquals(strip.id, ui.node)
        assertEquals(strip.frames.first().id, ui.frame, "The film's frame was clicked, not the tree's row")
        assertEquals(null, ui.rootImage)
    }

    @Test
    fun theKeysOfThePromptAreNotTheWindowsShortcuts() = runComposeUiTest {
        ui.select(sample.strip)
        // The keys that nothing took go to the window's shortcuts, as ProjectWindow does.
        setContent {
            KaidTheme(dark = true) {
                CompositionLocalProvider(LocalStrings provides French) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.onKeyEvent { app.kaid.project.handleProjectKey(ui, it) }) {
                        ProjectScreen(ui, "Phares de Bretagne", {})
                    }
                }
            }
        }
        val nodes = session.project.value.nodes.size
        val field = onAllNodes(hasSetTextAction()).onFirst()
        // Focused without a click: in the test's narrow window, the middle of the field may be under its buttons (the clip opens the system's dialog).
        field.requestFocus()
        // M opens the mask editor, ↩ makes a variation, ⌫ deletes the node: not while the user types a prompt.
        field.performKeyInput {
            for (key in listOf(Key.M, Key.Enter, Key.Backspace, Key.Delete)) pressKey(key)
        }
        waitForIdle()
        assertEquals(null, ui.action)
        assertEquals(null, ui.confirm)
        assertEquals(nodes, session.project.value.nodes.size)
    }

    @Test
    fun aButtonWithAShortcutSaysItsKeysInItsTooltip() = runComposeUiTest {
        ui.select(sample.strip)
        screen(this)
        for ((button, keys) in listOf(French.maskEdit to "M", French.variation to app.kaid.ui.systemKeys("↩", French))) {
            onNodeWithText(button).performMouseInput { moveTo(center) }
            mainClock.advanceTimeBy(2_000)
            waitForIdle()
            onAllNodesWithText(keys).onFirst().assertExists("The tooltip of $button says $keys")
            onAllNodes(androidx.compose.ui.test.isRoot()).onFirst().performMouseInput { moveTo(Offset(1f, 1f)) }
            mainClock.advanceTimeBy(2_000)
            waitForIdle()
        }
        // An icon's button too: its name, then its keys.
        onNodeWithText(French.upscale).performClick()
        waitForIdle()
        onNodeWithContentDescription(French.backToVariation).performMouseInput { moveTo(center) }
        mainClock.advanceTimeBy(2_000)
        waitForIdle()
        onAllNodesWithText(French.escapeKey).onFirst().assertExists("The close button's tooltip says Échap")
    }

    @Test
    fun theFirstImageOfAStripFromAStripIsShownInThatStrip() = runComposeUiTest {
        // A strip that starts from the retained version of the second image of "Ciel orageux".
        val parent = session.project.value.node(sample.strip)
        val origin = parent.frames[1].shown!!
        val branch = app.kaid.core.Node(
            app.kaid.core.NodeId("clearing"), app.kaid.core.NodeKind.Strip, parent = sample.strip, origin = origin.id, name = "Éclaircie",
            model = parent.model,
            frames = listOf(app.kaid.core.Frame(app.kaid.core.StepId("c1"), app.kaid.core.Operation.Variation, "Éclaircie", "Une éclaircie", Params(), listOf(sample.dawn))),
        )
        session.update { it.copy(nodes = it.nodes + branch) }
        ui.select(branch.id)
        screen(this)
        onNodeWithText(parent.frames[1].title).performClick()
        waitForIdle()
        // The selection is the image where it is, in "Ciel orageux"; the window stays on "Éclaircie", the image first of its film.
        assertEquals(sample.strip, ui.node)
        assertEquals(origin.id, ui.resolve(session.project.value)?.image?.id)
        assertEquals(branch.id, ui.shownNode(session.project.value))
        onNodeWithText(French.versionsOf(2)).assertDoesNotExist()
        onAllNodesWithText("Éclaircie").onLast().performClick()
        waitForIdle()
        assertEquals(branch.id, ui.node)
        assertEquals(branch.frames.single().id, ui.frame)
        // Before its first image, the way back to "Ciel orageux", at the image that "Éclaircie" starts from.
        onNodeWithContentDescription(French.backToParentStrip(parent.displayName)).performClick()
        waitForIdle()
        assertEquals(sample.strip, ui.node)
        assertEquals(parent.frames[1].id, ui.frame)
        assertEquals(sample.strip, ui.shownNode(session.project.value))
    }

    @Test
    fun theMenuOfANodeDuplicatesItsBranch() = runComposeUiTest {
        ui.select(sample.root)
        screen(this)
        val before = session.project.value.nodes.size
        onAllNodesWithText("Version de nuit").onFirst().performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText(French.duplicateBranch).performClick()
        waitUntil(timeoutMillis = 5_000) { session.project.value.nodes.size == before + 1 }
    }

    @Test
    fun severalNodesChosenWithCommandAndShiftAreDeletedTogether() = runComposeUiTest {
        val project = session.project.value
        fun id(name: String) = project.nodes.first { it.displayName == name }.id
        val night = id("Version de nuit")
        val upscale = id("Upscale 4K")
        ui.select(sample.strip)
        screen(this)
        fun clickWith(key: Key, name: String) {
            onRoot().performKeyInput { keyDown(key) }
            onAllNodesWithText(name).onFirst().performMouseInput { click() }
            onRoot().performKeyInput { keyUp(key) }
            waitForIdle()
        }
        // ⌘ adds a node to the one shown; ⇧ takes the rows from the last one ⌘-clicked.
        clickWith(SHORTCUT_KEY, "Version de nuit")
        assertEquals(setOf(sample.strip, night), ui.marked)
        assertEquals(sample.strip, ui.node)
        clickWith(Key.ShiftLeft, "Upscale 4K")
        assertEquals(setOf(night, upscale), ui.marked)
        // The menu of a chosen row is the one of them all.
        onAllNodesWithText("Upscale 4K").onFirst().performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText(French.exportImages(2)).assertExists()
        onNodeWithText(French.deleteNodes(2)).performClick()
        waitForIdle()
        assertEquals(French.confirmDeleteNodes(2), ui.confirm?.text)
        runOnIdle { ui.confirm!!.onConfirm() }
        waitForIdle()
        val after = session.project.value
        assertEquals(null, after[night])
        assertEquals(null, after[upscale])
        assertNotNull(after[sample.strip])
        assertTrue(ui.marked.isEmpty())
    }

    @Test
    // A window as big as the renders': the result's panel is beside its image on the stage.
    fun aFrameOfLayersHasItsThoughtsInTheRightPanelAndItsExportsUnderItsList() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.root)
        ui.selectRootImage(sample.dusk.id)
        val target = session.start(app.kaid.core.Action.Layers(sample.root, sample.dusk.id, "", Params(transparent = true)), 1, title = French.layersFrame)!!
        waitUntil(timeoutMillis = 10_000) { session.calls.value.isEmpty() }
        ui.selectTarget(target)
        screen(this)
        val thought = "Synthesizing minimalist coastal scene"
        onAllNodesWithText(thought, substring = true).assertCountEquals(0)
        onNodeWithText(French.tabThoughts).performClick()
        waitForIdle()
        onAllNodesWithText(thought, substring = true).assertCountEquals(1)
        // The layers are exported by the buttons under their list, not from the menu of the image.
        val layers = session.project.value[target.node]!!.frames.single().versions.size
        onNodeWithText(French.exportLayersSvg(layers)).assertExists()
        onNodeWithText(French.exportPngsCount(layers)).assertExists()
        // The image of the layers stacked has no menu.
        onNodeWithContentDescription(French.layersFrame).performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText(French.exportImage).assertDoesNotExist()
        onNodeWithText(French.exportLayeredSvg).assertDoesNotExist()
    }

    @Test
    // A window as big as the renders': the list of the layers is beside the stage.
    fun aFrameOfLayersIsShownWholeWithAnEyeForEachLayerOrOneLayerAsAVersion() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        val target = session.start(app.kaid.core.Action.Layers(sample.root, sample.dusk.id, "", Params(transparent = true)), 1, title = French.layersFrame)!!
        waitUntil(timeoutMillis = 10_000) { session.calls.value.isEmpty() }
        ui.selectTarget(target)
        screen(this)
        // The frame as a whole, as a click on it in the line shows it: its layers stacked, each with its eye.
        val background = French.layerBackground
        val layers = session.project.value[target.node]!!.frames.single().versions.size
        onNodeWithText(French.exportPngsCount(layers)).assertExists()
        onNodeWithContentDescription("${French.showHide} · $background").performClick()
        waitForIdle()
        assertEquals(setOf(0), ui.hiddenParts[target.frame])
        // The exports are of the layers that are shown.
        onNodeWithText(French.exportPngsCount(layers - 1)).assertExists()
        onNodeWithText(French.exportLayersSvg(layers - 1)).assertExists()
        // A layer of the row of versions is shown alone, without the list.
        onNodeWithContentDescription(background).performClick()
        waitForIdle()
        assertEquals(0, ui.version)
        onNodeWithContentDescription("${French.showHide} · $background").assertDoesNotExist()
        // The frame again: whole, the layer still hidden.
        runOnIdle { ui.selectFrame(target.frame) }
        waitForIdle()
        onNodeWithContentDescription("${French.showHide} · $background").assertExists()
        assertEquals(setOf(0), ui.hiddenParts[target.frame])
    }

    @Test
    // A window as big as the renders': the stage has room for the comparison.
    fun anUpscaledImageIsShownBigByAClick() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        val last = session.project.value[sample.strip]!!.frames.last().shown!!
        val target = session.start(app.kaid.core.Action.Upscale(sample.strip, last.id, Params(imageSize = "4K")), 1)!!
        waitUntil(timeoutMillis = 10_000) { session.calls.value.isEmpty() }
        ui.selectTarget(target)
        screen(this)
        val frame = session.project.value[target.node]!!.frames.last()
        onNodeWithContentDescription(frame.title).performClick()
        waitForIdle()
        assertEquals(frame.shown, ui.zoomed)
    }

    @Test
    // A window as big as the renders': the list of the layers is beside the stage.
    fun aLayerOfTheListIsExportedShownOrDeletedFromItsMenu() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        val target = session.start(app.kaid.core.Action.Layers(sample.root, sample.dusk.id, "", Params(transparent = true)), 1, title = French.layersFrame)!!
        waitUntil(timeoutMillis = 10_000) { session.calls.value.isEmpty() }
        // The recorded answer has one image: three more layers, as the model would name them.
        session.update { p ->
            val first = p[target.node]!!.frames.single().versions.single()
            p.addResults(target.frame, listOf("Soleil", "Rocher", "Phare").map { first.copy(id = app.kaid.core.ImageId.random(), caption = it) })
        }
        ui.selectTarget(target)
        screen(this)
        fun frame() = session.project.value[target.node]!!.frames.single()
        val count = frame().versions.size
        assertEquals(4, count)
        fun row(v: Int): androidx.compose.ui.test.SemanticsNodeInteraction {
            val name = app.kaid.project.versionName(frame(), v, French)
            return onNode(hasText(name) and androidx.compose.ui.test.hasAnySibling(androidx.compose.ui.test.hasContentDescription("${French.showHide} · $name")))
        }
        // The last layer hidden, then the second deleted: the last one stays hidden, one place lower.
        onNodeWithContentDescription("${French.showHide} · ${app.kaid.project.versionName(frame(), count - 1, French)}").performClick()
        waitForIdle()
        val deleted = frame().versions[1].id
        row(1).performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText(French.exportImage).assertExists()
        onNodeWithText(French.showLayer).assertExists()
        onNodeWithText(French.deleteLayer).performClick()
        waitForIdle()
        assertEquals(French.deleteLayer, ui.confirm?.title)
        onNodeWithText(French.delete).performClick()
        waitForIdle()
        assertEquals(null, ui.confirm)
        assertEquals(count - 1, frame().versions.size)
        assertTrue(frame().versions.none { it.id == deleted })
        assertEquals(setOf(count - 2), ui.hiddenParts[target.frame])
        // A layer shown alone, as a version.
        row(0).performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText(French.showLayer).performClick()
        waitForIdle()
        assertEquals(0, ui.version)
    }

    @Test
    // A window as big as the renders': the button is beside the choice of how many images.
    fun theLastPromptOfADiscussionIsMadeAgainWithTheParametersOfThePanel() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.root)
        screen(this)
        val before = session.project.value.node(sample.root).turns
        val last = before.last()
        // The pill "3" (the badge of the third image says it too).
        onNode(hasText("3") and androidx.compose.ui.test.SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton)).performClick()
        onNodeWithText("4K").performClick()
        ui.prompt = "Un brouillon"
        waitForIdle()
        bodies.clear()
        onNodeWithText(French.generateAgain(3)).performClick()
        waitUntil(timeoutMillis = 10_000) { session.project.value.node(sample.root).turns.size == before.size + 1 && session.calls.value.isEmpty() }
        val turn = session.project.value.node(sample.root).turns.last()
        assertEquals(last.prompt, turn.prompt)
        assertEquals(3, turn.images.size)
        assertEquals("4K", turn.params.imageSize)
        // The prompts before it (the sample's turns, as of an older KaID, do not say theirs).
        assertEquals(before.size - 1, turn.history)
        // The prompt is said once in each request: the history it had, then itself.
        assertEquals(3, bodies.size)
        bodies.forEach { assertEquals(1, Regex(Regex.escape(last.prompt)).findAll(it).count(), it.take(400)) }
        // The prompt being written stays.
        assertEquals("Un brouillon", ui.prompt)
        // The conversation does not say the prompt again: one bubble, then what the new images were made with.
        onAllNodesWithText(last.prompt).assertCountEquals(1)
        onNodeWithText("Nano Banana 3 · 16:9 · 4K · ${French.parallelCallsPreview(3).removePrefix("× ")}").assertExists()
    }

    @Test
    // A window as big as the renders': the button is beside the choice of how many versions.
    fun anImageOfAStripIsMadeAgainIntoNewVersionsWithTheParametersOfThePanel() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        val f2 = app.kaid.core.StepId("f2")
        ui.select(sample.strip)
        ui.selectFrame(f2)
        screen(this)
        val before = session.project.value.node(sample.strip)
        val frame = before.frames[1]
        runOnIdle { ui.versions = 2 }
        onNodeWithText("4K").performClick()
        ui.prompt = "Un brouillon"
        waitForIdle()
        bodies.clear()
        onNodeWithText(French.generateVersions(2)).performClick()
        waitUntil(timeoutMillis = 10_000) { session.project.value.node(sample.strip).frames[1].versions.size == frame.versions.size + 2 && session.calls.value.isEmpty() }
        val after = session.project.value.node(sample.strip)
        // No new image in the strip: two more versions of this one, which say what they were made with.
        assertEquals(before.frames.size, after.frames.size)
        assertEquals(listOf("4K", "4K"), after.frames[1].versions.drop(frame.versions.size).map { it.params?.imageSize })
        // Each request is the frame's: its prompt once (the sample's images have no signature: the context starts from the source image).
        assertEquals(2, bodies.size)
        bodies.forEach { body ->
            assertEquals(1, Regex(Regex.escape(frame.prompt)).findAll(body).count())
            assertTrue(body.contains("\"imageSize\":\"4K\""), body.take(300))
        }
        assertEquals("Un brouillon", ui.prompt)
        assertEquals(f2, ui.frame)
    }

    @Test
    // A window as big as the renders': the tool's panel is on the right of the stage.
    fun theThinkingLevelOfASegmentationIsChosenInTheRightPanel() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.strip)
        screen(this)
        onNodeWithText(French.segment).performClick()
        waitForIdle()
        // The panel's, which shows the segmentation's own level, minimal by default.
        onNodeWithText(French.thinkingLevel).assertExists()
        onNodeWithText("minimal").assertIsSelectedChoice()
        onNodeWithText("high").performClick()
        waitForIdle()
        assertEquals("high", ui.segmentationThinking)
        bodies.clear()
        onNodeWithText(French.run).performClick()
        waitUntil(timeoutMillis = 10_000) { bodies.isNotEmpty() && session.calls.value.isEmpty() }
        assertTrue(bodies.single().contains("\"thinkingLevel\":\"HIGH\""))
        assertEquals("high", session.project.value[sample.strip]!!.frames.last().params.thinkingLevel)
    }

    @Test
    // The window as big as the renders'.
    fun theFilesOfAPromptGoWithItThenLeaveTheComposerAndAreListedUnderItsBubble() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.root)
        ui.params = ui.params.forModel(app.kaid.core.ImageModels.nanoBanana3)
        screen(this)
        val folder = java.nio.file.Files.createTempDirectory("kaid-files")
        val notes = folder.resolve("notes.md").also { java.nio.file.Files.writeString(it, "Un phare breton, granit rose") }
        val brief = folder.resolve("brief.pdf").also { java.nio.file.Files.write(it, byteArrayOf(1, 2, 3)) }
        val sound = folder.resolve("consigne.wav").also { java.nio.file.Files.write(it, byteArrayOf(4)) }
        kotlinx.coroutines.runBlocking { ui.attachFiles(listOf(notes, brief, sound)) }
        waitForIdle()
        for (name in listOf("notes.md", "brief.pdf", "consigne.wav")) onNodeWithText(name).assertExists()
        // Copied in the project, under their names.
        assertEquals(listOf("notes.md", "brief.pdf", "consigne.wav"), ui.params.files.map { it.name })
        assertTrue(ui.params.files.all { sample.store.image(it.file).toFile().exists() })
        // Nano Banana 3 does not hear a sound: the prompt waits until it leaves.
        onNodeWithText(French.filesNotTaken(app.kaid.core.ImageModels.nanoBanana3.label)).assertExists()
        val field = onAllNodes(hasSetTextAction()).onFirst()
        field.performTextInput("Le même en hiver")
        bodies.clear()
        field.performKeyInput { withKeyDown(SHORTCUT_KEY) { pressKey(Key.Enter) } }
        waitForIdle()
        assertTrue(bodies.isEmpty())
        onNodeWithContentDescription(French.removeFile("consigne.wav")).performClick()
        waitForIdle()
        onNodeWithText(French.filesNotTaken(app.kaid.core.ImageModels.nanoBanana3.label)).assertDoesNotExist()
        val turns = session.project.value[sample.root]!!.turns.size
        // The cross took the focus: back in the field.
        onNode(hasSetTextAction() and hasText("Le même en hiver", substring = true)).performClick()
        onNode(hasSetTextAction() and hasText("Le même en hiver", substring = true)).performKeyInput { withKeyDown(SHORTCUT_KEY) { pressKey(Key.Enter) } }
        waitUntil(timeoutMillis = 10_000) { session.project.value[sample.root]!!.turns.size == turns + 1 && session.calls.value.isEmpty() }
        waitForIdle()
        // The text as text, the PDF as data, before the prompt.
        val body = bodies.single()
        assertTrue(body.contains("notes.md") && body.contains("Un phare breton, granit rose"), body.take(600))
        assertTrue(body.contains("application/pdf"), body.take(600))
        // They went with this prompt: the turn keeps them, the composer is empty, its bubble lists them.
        assertEquals(listOf("notes.md", "brief.pdf"), session.project.value[sample.root]!!.turns.last().params.files.map { it.name })
        assertTrue(ui.params.files.isEmpty())
        onNodeWithText("notes.md").assertExists()
        // Opened from a copy that has its name.
        val kept = session.project.value[sample.root]!!.turns.last().params.files.first()
        val copy = app.kaid.project.copyToOpen(sample.store, kept, java.nio.file.Files.createTempDirectory("kaid-open"))
        assertEquals("notes.md", copy.fileName.toString())
        assertEquals("Un phare breton, granit rose", java.nio.file.Files.readString(copy))
        // More than a call sends: the prompt waits.
        ui.params = ui.params.copy(files = listOf(kept.copy(size = app.kaid.core.Generator.MAX_BYTES + 1)))
        waitForIdle()
        onNodeWithText(French.filesTooBig(app.kaid.core.Generator.MAX_BYTES / (1024 * 1024))).assertExists()
        ui.params = ui.params.copy(files = emptyList())
        // The layers, the objects, an upscale take no file: their composer has no clip.
        onNodeWithContentDescription(French.attachFiles).assertExists()
        ui.select(sample.strip)
        waitForIdle()
        onNodeWithText(French.layers).performClick()
        waitForIdle()
        onNodeWithContentDescription(French.attachFiles).assertDoesNotExist()
    }

    @Test
    // The window as big as the renders'.
    fun theRightPanelShowsTheParametersOfTheToolAndGreysThoseItSets() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.strip)
        screen(this)
        // After the image's parameters, which the panel takes when it is shown.
        ui.params = ui.params.copy(thinkingLevel = "minimal")
        waitForIdle()
        onNodeWithText("high").assertIsEnabled()
        // The layers think at the highest, on Nano Banana 3: greyed, with what the call takes.
        onNodeWithText(French.layers).performClick()
        waitForIdle()
        onNodeWithText("high").assertIsNotEnabled()
        onNodeWithText("high").assertIsSelectedChoice()
        assertEquals("minimal", ui.params.thinkingLevel, "The panel's level stays for the variations")
        // An upscale: its size is chosen in the panel, among those that enlarge the image enough (1920 × 1080: 4K; 2K would barely enlarge it).
        onNodeWithText(French.upscale).performClick()
        waitForIdle()
        onNodeWithText(French.runUpscale("4K")).assertExists()
        onNodeWithText("1K").assertIsNotEnabled()
        onNodeWithText("2K").assertIsNotEnabled()
        onNodeWithText("8K").assertIsNotEnabled()
        onNodeWithText("4K").performClick()
        waitForIdle()
        assertEquals("4K", ui.upscaleTarget)
        bodies.clear()
        onNodeWithText(French.runUpscale("4K")).performClick()
        waitUntil(timeoutMillis = 10_000) { bodies.isNotEmpty() && session.calls.value.isEmpty() }
        assertTrue(bodies.single().contains("\"imageSize\":\"4K\""), bodies.single().takeLast(300))
        // Back to a variation, the panel is the panel's again.
        waitForIdle()
        assertEquals(null, ui.action)
        onNodeWithText("high").assertIsEnabled()
    }

    @Test
    fun anOutpaintingShowsItsFrameOnTheStageAndDrawsWhatIsOutOfIt() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.strip)
        ui.params = ui.params.forModel(app.kaid.core.ImageModels.nanoBanana3)
        screen(this)
        val source = ui.resolve(session.project.value)!!.image!!
        onNodeWithText(French.outpaint).performClick()
        waitForIdle()
        onNode(androidx.compose.ui.test.hasTestTag(app.kaid.project.OUTPAINT_STAGE)).assertExists()
        // Half its width again, by default: the new frame, and its format greyed in the panel.
        onNodeWithText(French.outpaintSize(source.width, source.height, source.width * 3 / 2, source.height)).assertExists()
        // In pixels, the amounts follow.
        onNodeWithText("px").performClick()
        waitForIdle()
        assertEquals((source.width / 2).toString(), ui.outpaint.horizontal)
        // Up to a square, from a wide image: added to its height only.
        onNodeWithText(French.outpaintToFormat).performClick()
        waitForIdle()
        // The panel has a 1:1 too, greyed: the menu's is the last one.
        onAllNodesWithText("1:1").onLast().performClick()
        waitForIdle()
        assertEquals("0", ui.outpaint.horizontal)
        assertEquals((source.width - source.height).toString(), ui.outpaint.vertical)
        onNodeWithContentDescription("anchor-Bottom").performClick()
        waitForIdle()
        assertEquals(app.kaid.core.Anchor.Bottom, ui.outpaint.anchor)
        val plan = ui.outpaint.plan(source.width, source.height)!!
        assertEquals(plan.height - plan.imageHeight, plan.y, "the image at the bottom of the frame")
        // Nothing added: it waits.
        onNode(androidx.compose.ui.test.hasTestTag(app.kaid.project.OUTPAINT_HEIGHT)).performTextReplacement("0")
        waitForIdle()
        onNodeWithText(French.outpaintNothing).assertExists()
        onNode(androidx.compose.ui.test.hasTestTag(app.kaid.project.OUTPAINT_HEIGHT)).performTextReplacement((source.width - source.height).toString())
        waitForIdle()
        // Run with no prompt: the canvas and its mask, no format; the frame keeps its plan, the image is its size.
        val field = onNode(hasSetTextAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(app.kaid.project.ACTION_COMPOSER)) and hasText(French.outpaintPlaceholder))
        // Focused without a click: in the test's narrow window, the middle of the field may be under its buttons (the clip opens the system's dialog).
        field.requestFocus()
        bodies.clear()
        field.performKeyInput { withKeyDown(SHORTCUT_KEY) { pressKey(Key.Enter) } }
        waitUntil(timeoutMillis = 10_000) { bodies.isNotEmpty() && session.calls.value.isEmpty() }
        waitForIdle()
        val body = bodies.single()
        assertTrue(!body.contains("aspectRatio") && body.contains("BASE_IMAGE") && body.contains("\"MASK\""), body.takeLast(400))
        val frame = session.project.value.nodes.flatMap { it.frames }.single { it.operation == app.kaid.core.Operation.Outpaint }
        assertEquals(plan, frame.outpaint)
        assertEquals(plan.width to plan.height, frame.versions.single().let { it.width to it.height })
        assertEquals(null, ui.action)
        // The panel takes the format of the image shown: the new frame's, then, back on the strip's first image, its own.
        waitForIdle()
        assertEquals("1:1", ui.params.aspectRatio)
        val strip = session.project.value[sample.strip]!!
        ui.select(strip.id)
        ui.selectFrame(strip.frames.first().id)
        waitForIdle()
        val first = ui.resolve(session.project.value)!!.image!!
        assertEquals(app.kaid.project.formatOf(first.width, first.height), ui.params.aspectRatio)
    }

    @Test
    fun thePanelTakesTheParametersOfTheImageShownItsFormatWrittenAsACustomOneWhenTheApiHasNone() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        // An image of 880 × 1200, a 63:88 card with a bleed: 11:15.
        val bytes = java.io.ByteArrayOutputStream().also {
            javax.imageio.ImageIO.write(java.awt.image.BufferedImage(880, 1200, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", it)
        }.toByteArray()
        val file = kotlinx.coroutines.runBlocking { session.writeFile(bytes) }
        val card = app.kaid.core.Image(app.kaid.core.ImageId.random(), file, 880, 1200)
        // NB2 Lite's 1:8, 3.8 % off: of the format it was asked at.
        val tall = app.kaid.core.Image(app.kaid.core.ImageId.random(), file, 352, 2928)
        val root = session.project.value.roots.first().id
        session.update { project ->
            project.copy(nodes = project.nodes.map { node ->
                if (node.id != root) node else node.copy(turns = node.turns + app.kaid.core.Turn(app.kaid.core.StepId.random(), "a card", app.kaid.core.Params(model = app.kaid.core.ImageModels.nanoBanana3.id, aspectRatio = "63:88", imageSize = "2K", thinkingLevel = "high", includeThoughts = true, transparent = true), 1, listOf(card)) +
                    app.kaid.core.Turn(app.kaid.core.StepId.random(), "a ribbon", app.kaid.core.Params(model = app.kaid.core.ImageModels.nanoBanana2Lite.id, aspectRatio = "1:8", imageSize = "1K", includeThoughts = false), 1, listOf(tall)))
            })
        }
        ui.select(root)
        ui.params = ui.params.copy(aspectRatio = "63:88")
        screen(this)
        ui.selectRootImage(card.id)
        waitForIdle()
        assertEquals("11:15", ui.params.aspectRatio)
        assertEquals("11:15", ui.customFormat)
        assertEquals(app.kaid.core.ImageModels.nanoBanana3.id, ui.params.model)
        assertEquals("2K", ui.params.imageSize)
        assertEquals("high", ui.params.thinkingLevel)
        assertTrue(ui.params.includeThoughts && ui.params.transparent)
        // The parameters chosen by hand stay while the image stays.
        ui.params = ui.params.copy(imageSize = "4K")
        waitForIdle()
        assertEquals("4K", ui.params.imageSize)
        ui.selectRootImage(tall.id)
        waitForIdle()
        assertEquals("1:8", ui.params.aspectRatio)
        assertEquals(app.kaid.core.ImageModels.nanoBanana2Lite.id, ui.params.model)
        assertEquals("1K", ui.params.imageSize)
        assertTrue(!ui.params.includeThoughts && !ui.params.transparent)
        assertEquals("11:15", ui.customFormat, "the custom format written stays")
    }

    @Test
    fun aCustomFormatIsWrittenInThePanelAndAFirstImageIsDrawnOverItsCanvas() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.root)
        ui.params = ui.params.forModel(app.kaid.core.ImageModels.nanoBanana3).copy(aspectRatio = "3:4", imageSize = "4K")
        screen(this)
        val custom = androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(app.kaid.project.CUSTOM_FORMAT))
        // Its cell chooses the last one written: a poker card until then, high as the panel's toggle says.
        onNode(hasText(French.customFormat) and custom).performClick()
        waitForIdle()
        assertEquals("63:88", ui.params.aspectRatio)
        // A first image of it is 2K at most: the panel says the size its call takes.
        onNodeWithText("4K").assertIsNotEnabled()
        onNodeWithText("2K").assertIsSelectedChoice()
        assertEquals("4K", ui.params.imageSize, "The size chosen stays for an image of the format")
        // Written: only its proportion counts.
        val (width, height) = onAllNodes(hasSetTextAction() and custom).let { it[0] to it[1] }
        width.performTextReplacement("57")
        height.performTextReplacement("89")
        waitForIdle()
        assertEquals("57:89", ui.params.aspectRatio)
        assertEquals("57:89", ui.customFormat)
        // A format that is not one says so, and changes nothing.
        height.performTextReplacement("")
        waitForIdle()
        onNodeWithText(French.customInvalid).assertExists()
        assertEquals("57:89", ui.params.aspectRatio)
        height.performTextReplacement("89")
        // The toggle turns it.
        onNodeWithText(French.landscape).performClick()
        waitForIdle()
        assertEquals("89:57", ui.params.aspectRatio)
        onNodeWithText(French.portrait).performClick()
        waitForIdle()
        assertEquals("57:89", ui.params.aspectRatio)
        // Inches, with a comma: only the proportion counts.
        width.performTextReplacement("2,5")
        height.performTextReplacement("3,5")
        waitForIdle()
        assertEquals("2.5:3.5", ui.params.aspectRatio)
        // The menu of the common formats.
        onNodeWithContentDescription(French.commonFormats).performClick()
        waitForIdle()
        onNodeWithText("${French.presetName("tarot")} · 70 × 120 mm").performClick()
        waitForIdle()
        assertEquals("70:120", ui.params.aspectRatio)
        width.performTextReplacement("57")
        height.performTextReplacement("89")
        waitForIdle()
        // A size changed in the panel, then another parameter: the size chosen for an image of the format stays.
        onNodeWithText("high").performClick()
        waitForIdle()
        assertEquals("4K", ui.params.imageSize)
        // A format of the API chosen, then the cell again: the last one written.
        onNodeWithText("3:4").performClick()
        onNode(hasText(French.customFormat) and custom).performClick()
        waitForIdle()
        assertEquals("57:89", ui.params.aspectRatio)
        // The call: no format, the canvas of the format as its base image, the whole of it masked.
        val field = onAllNodes(hasSetTextAction()).onFirst()
        field.performTextInput("Le roi de cœur")
        bodies.clear()
        field.performKeyInput { withKeyDown(SHORTCUT_KEY) { pressKey(Key.Enter) } }
        waitUntil(timeoutMillis = 10_000) { bodies.isNotEmpty() && session.calls.value.isEmpty() }
        val body = bodies.single()
        assertTrue(!body.contains("aspectRatio"), body.takeLast(400))
        assertTrue(body.contains("BASE_IMAGE") && body.contains("\"MASK\""), body.take(300))
        assertTrue(body.contains("\"imageSize\":\"2K\""), body.takeLast(400))
        assertEquals("57:89", session.project.value[sample.root]!!.turns.last().params.aspectRatio)
        assertEquals("2K", session.project.value[sample.root]!!.turns.last().params.imageSize)
        // More elongated than 4:1, a format needs a 2K canvas, which Nano Banana 2 Lite does not make: the composer says so.
        val lite = app.kaid.core.ImageModels.nanoBanana2Lite
        ui.params = ui.params.forModel(lite).copy(aspectRatio = "1:6")
        waitForIdle()
        onNodeWithText(French.formatNeeds2K(lite.label)).assertExists()
    }

    @Test
    // The window as big as the renders': the image is in its viewport, under the bar of the actions.
    fun theImageWindowZoomsWithTheWheelAndTheButtonsMovesByADragAndActsInTheProjectsWindow() =
        androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
            ui.select(sample.strip)
            val project = session.project.value
            val selection = ui.resolve(project)!!
            val image = selection.image!!
            ui.zoomed = image
            val zoom = app.kaid.project.ZoomState(image.width, image.height)
            val actions = app.kaid.project.ClosingImageActions(app.kaid.project.WindowImageActions(ui), ui)
            setContent {
                KaidTheme(dark = true) {
                    CompositionLocalProvider(LocalStrings provides French) {
                        app.kaid.project.ImageWindowContent(project, selection, image, ui, zoom, actions)
                    }
                }
            }
            waitForIdle()
            val fit = zoom.fit
            assertEquals(fit, zoom.scale)
            // The wheel, towards the user: closer.
            onNodeWithContentDescription(French.zoomTitle).performMouseInput { moveTo(center); scroll(-2f) }
            waitForIdle()
            assertTrue(zoom.scale > fit * 1.5f, "${zoom.scale} after the wheel, from $fit")
            // A drag moves the zoomed image.
            val before = zoom.center
            onNodeWithContentDescription(French.zoomTitle).performMouseInput {
                moveTo(center)
                press()
                repeat(5) { moveBy(Offset(-40f, 0f)) }
                release()
            }
            waitForIdle()
            assertTrue(zoom.center.x > before.x, "${zoom.center} after the drag, from $before")
            // The buttons: the whole image, then bigger.
            onNodeWithText(French.zoomFit).performClick()
            waitForIdle()
            assertEquals(fit, zoom.scale)
            onNodeWithContentDescription(French.zoomIn, substring = true).performClick()
            waitForIdle()
            assertEquals(fit * app.kaid.project.ZoomState.STEP, zoom.scale, 0.001f)
            // The bar of the actions: a variation closes the window and goes on in the project's, its composer.
            val focus = ui.focusPrompt
            onNodeWithText(French.variation).performClick()
            waitForIdle()
            assertEquals(null, ui.zoomed)
            assertEquals(focus + 1, ui.focusPrompt)
        }

    @Test
    fun theSettingsOpenTheAboutWindow() = runComposeUiTest {
        var about = false
        setContent {
            KaidTheme(dark = true) {
                CompositionLocalProvider(LocalStrings provides French) {
                    SettingsContent(
                        app.kaid.core.Settings(), null, app.kaid.core.gemini.GeminiClient({ "k" }), java.nio.file.Path.of("/tmp/KaID"), {}, {},
                        onAbout = { about = true },
                    )
                }
            }
        }
        onNodeWithText(French.about).performClick()
        assertTrue(about)
    }

    @Test
    fun theActionsOnAnImageExportItButNotWithoutAnImage() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.strip)
        screen(this)
        onNodeWithText(French.export).assertIsEnabled()
        // A discussion without one of its images chosen has nothing to export.
        runOnIdle { ui.select(sample.root) }
        waitForIdle()
        onNodeWithText(French.export).assertIsNotEnabled()
    }

    @Test
    fun aClickWithoutKeysChoosesOneNodeAgain() = runComposeUiTest {
        ui.select(sample.strip)
        screen(this)
        onRoot().performKeyInput { keyDown(SHORTCUT_KEY) }
        onAllNodesWithText("Version de nuit").onFirst().performMouseInput { click() }
        onRoot().performKeyInput { keyUp(SHORTCUT_KEY) }
        waitForIdle()
        assertEquals(2, ui.marked.size)
        onAllNodesWithText("Upscale 4K").onFirst().performClick()
        waitForIdle()
        assertTrue(ui.marked.isEmpty())
        assertEquals("Upscale 4K", session.project.value[ui.node!!]!!.displayName)
    }

    @Test
    // A window as big as the renders': in the default one, the line, the versions and the composer leave the stage no height.
    fun theImageOnTheStageHasNoMenuButIsShownBigByAClick() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        val frame = session.project.value.node(sample.strip).frames[1]
        ui.select(sample.strip)
        ui.selectFrame(frame.id, 0)
        screen(this)
        // Export is in the bar of the actions, a click on the prompt copies it, the rest is in the menus of the line and of the versions.
        onNodeWithContentDescription(frame.title).performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText(French.exportImage).assertDoesNotExist()
        onNodeWithText(French.deleteImageAndAfter).assertDoesNotExist()
        onNodeWithContentDescription(frame.title).performClick()
        waitForIdle()
        assertEquals(frame.versions[0], ui.zoomed)
    }

    @Test
    // In the default window, the end of the line is beyond its width.
    fun aBranchAtTheEndOfAStripIsShownByAClickOnItsThumbnail() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        val branches = sample.branchesOfTheStorm()
        session.update { it.copy(nodes = it.nodes + branches) }
        ui.select(sample.strip)
        screen(this)
        onNodeWithContentDescription(branches[1].displayName).performClick()
        waitForIdle()
        assertEquals(branches[1].id, ui.node)
    }

    @Test
    fun aFormatIsShownWideOrHighAsTheToggleSays() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.strip)
        assertEquals("16:9", ui.params.aspectRatio)
        screen(this)
        onNodeWithText("9:16").assertDoesNotExist()
        // Portrait: the same shapes, high, the format with them.
        onNodeWithText(French.portrait).performClick()
        waitForIdle()
        assertEquals("9:16", ui.params.aspectRatio)
        onNodeWithText("16:9").assertDoesNotExist()
        onNodeWithText("2:3").performClick()
        waitForIdle()
        assertEquals("2:3", ui.params.aspectRatio)
        // And back.
        onNodeWithText(French.landscape).performClick()
        waitForIdle()
        assertEquals("3:2", ui.params.aspectRatio)
        onNodeWithText("2:3").assertDoesNotExist()
    }

    @Test
    // A window as big as the renders': the result's panel is beside its image on the stage.
    fun aSegmentationIsAFrameOfTheStripWithItsObjectsAsVersions() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.strip)
        ui.selectFrame(sample.frame3, 0)
        screen(this)
        val before = session.project.value.nodes.size
        val frames = session.project.value[sample.strip]!!.frames.size
        onNodeWithText(French.segment).performClick()
        waitForIdle()
        // Its thinking level is its own, minimal by default.
        assertEquals("minimal", ui.segmentationThinking)
        bodies.clear()
        onNodeWithText(French.run).performClick()
        waitForIdle()
        waitUntil(timeoutMillis = 10_000) { bodies.isNotEmpty() }
        assertTrue(bodies.single().contains("\"thinkingLevel\":\"MINIMAL\""), bodies.single().takeLast(400))
        // The composer is a variation's again: from the last image of the strip, the objects are its next frame, each a version, shown on the stage.
        assertEquals(null, ui.action)
        waitUntil(timeoutMillis = 10_000) { session.project.value[sample.strip]!!.frames.size == frames + 1 && session.calls.value.isEmpty() }
        waitForIdle()
        val frame = session.project.value[sample.strip]!!.frames.last()
        assertEquals(app.kaid.core.Operation.Segmentation, frame.operation)
        assertEquals(French.objectsFrame, frame.title)
        assertTrue(frame.versions.isNotEmpty())
        assertEquals(frame.id, ui.frame)
        // Over the list of the objects, beside the frame shown whole, and on the row of its versions, which speaks of objects.
        onAllNodesWithText(French.objectsOf(frames + 1)).assertCountEquals(2)
        onNodeWithText(French.waitingPartsHint(layers = false)).assertExists()
        onNodeWithText(French.waitingVersionsHint).assertDoesNotExist()
        // The composer names the object it goes on from.
        onNodeWithText(French.newImageAfterPart(false, app.kaid.project.versionName(frame, frame.retained, French))).assertExists()
        assertEquals(before, session.project.value.nodes.size)
        assertTrue(bodies.last().contains("Segment"), "The request asks for a segmentation")
    }

    @Test
    // A window as big as the renders'.
    fun commandEnterInTheInstructionsOfLayersRunsThem() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.strip)
        screen(this)
        val frames = session.project.value[sample.strip]!!.frames.size
        onNodeWithText(French.layers).performClick()
        waitForIdle()
        // The composer sets the layers up, not the right panel, which keeps its tabs.
        onNodeWithText(French.layersTitle).assertExists()
        onNodeWithText(French.tabParams).assertExists()
        // The button says its keys.
        onAllNodesWithText(app.kaid.ui.systemKeys(app.kaid.ui.SUBMIT_SHORTCUT, French), substring = true).onFirst().assertExists()
        val field = onNode(hasSetTextAction() and hasText(French.instructionsPlaceholder, substring = true))
        // Focused without a click: in the test's narrow window, the middle of the field may be under its buttons (the clip opens the system's dialog).
        field.requestFocus()
        field.performTextInput("Le phare seul au premier plan")
        // The placeholder went with the first letter: the field is found by its text.
        onNode(hasSetTextAction() and hasText("Le phare seul", substring = true)).performKeyInput { withKeyDown(SHORTCUT_KEY) { pressKey(Key.Enter) } }
        waitForIdle()
        assertEquals(null, ui.action)
        waitUntil(timeoutMillis = 10_000) { session.project.value[sample.strip]!!.frames.size == frames + 1 && session.calls.value.isEmpty() }
        assertTrue(bodies.last().contains("Le phare seul au premier plan"), "The instructions go with the request")
    }

    @Test
    // A window as big as the renders': the mask is drawn on the stage, its prompt is the composer's.
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    fun aMaskIsPaintedOnTheStageAndApplied() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.strip)
        windowScreen(this)
        val nodes = session.project.value.nodes.size
        val frames = session.project.value[sample.strip]!!.frames.size
        onAllNodesWithText(French.maskEdit).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { ui.mask != null }
        waitForIdle()
        val editor = ui.mask!!
        val model = editor.model
        assertTrue(model.isEmpty())
        // No window of its own: the right panel keeps its tabs, the composer says what it does.
        onNodeWithText(French.tabParams).assertExists()
        onNode(hasText(French.maskEditorTitle) and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(app.kaid.project.ACTION_COMPOSER))).assertExists()
        onNodeWithText(French.maskEmpty).assertExists()
        // A stroke across the middle of the image.
        onNodeWithTag(app.kaid.mask.MASK_CANVAS).performMouseInput {
            moveTo(Offset(width * 0.4f, height * 0.5f))
            press()
            repeat(10) { moveBy(Offset(width * 0.01f, 0f)) }
            release()
        }
        waitForIdle()
        assertFalse(model.isEmpty(), "The stroke painted the selection")
        // The window's keys are the mask's, before the button last clicked, which has the focus: Space moves the image rather than pressing it
        // (which would end the mask edit), ⌫ deletes neither the node nor the selection, ⌘Z undoes the stroke, ⌘⇧Z does it again, R and B are tools.
        val focused = onNode(androidx.compose.ui.test.isFocused())
        focused.performKeyInput { pressKey(Key.Spacebar) }
        waitForIdle()
        assertEquals(app.kaid.core.Tool.MaskEdit, ui.action?.tool)
        assertFalse(model.isEmpty())
        focused.performKeyInput { pressKey(Key.Backspace) }
        waitForIdle()
        assertEquals(null, ui.confirm)
        assertEquals(nodes, session.project.value.nodes.size)
        assertFalse(model.isEmpty())
        focused.performKeyInput { withKeyDown(SHORTCUT_KEY) { pressKey(Key.Z) } }
        assertTrue(model.isEmpty())
        focused.performKeyInput { withKeyDown(SHORTCUT_KEY) { withKeyDown(Key.ShiftLeft) { pressKey(Key.Z) } } }
        assertFalse(model.isEmpty())
        // After a click on a tool, its button has the focus: the keys are still the mask's.
        onNodeWithContentDescription(French.rectangle, substring = true).performClick()
        focused.performKeyInput { pressKey(Key.Spacebar); pressKey(Key.B) }
        waitForIdle()
        assertEquals(app.kaid.mask.MaskTool.Brush, editor.tool)
        assertEquals(app.kaid.core.Tool.MaskEdit, ui.action?.tool)
        focused.performKeyInput { pressKey(Key.R) }
        assertEquals(app.kaid.mask.MaskTool.Rectangle, editor.tool)
        focused.performKeyInput { pressKey(Key.B) }
        waitForIdle()
        // The only selection has no menu; a second one has, and goes.
        onNodeWithText(French.selectionName(1)).performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText(French.deleteSelection).assertDoesNotExist()
        onNodeWithText("+ " + French.newSelection).performClick()
        waitForIdle()
        onNodeWithText(French.selectionName(2)).performMouseInput { rightClick() }
        waitForIdle()
        onNodeWithText(French.deleteSelection).performClick()
        waitForIdle()
        assertEquals(1, model.selections.size)
        onNodeWithText(French.selectionName(2)).assertDoesNotExist()
        assertFalse(model.isEmpty(), "The stroke of the first selection stays")
        // The brush's settings are the brush's; the object tool's thinking level is the segmentation's, minimal unless chosen otherwise.
        onNodeWithText(French.brushSize).assertExists()
        onNodeWithContentDescription(French.objectClick, substring = true).performClick()
        waitForIdle()
        onNodeWithText(French.brushSize).assertDoesNotExist()
        assertEquals("minimal", ui.segmentationThinking)
        onNode(hasText("medium") and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(app.kaid.mask.MASK_STAGE))).performClick()
        waitForIdle()
        assertEquals("medium", ui.segmentationThinking)
        // The prompt and Apply are the composer's: the mask edit is the strip's next frame, and the composer a variation's again.
        onNodeWithText(French.applyVersions(1)).assertIsNotEnabled()
        onAllNodes(hasSetTextAction()).onFirst().performTextInput("Ajoute une mouette")
        bodies.clear()
        onNodeWithText(French.applyVersions(1)).performClick()
        waitUntil(timeoutMillis = 10_000) { session.project.value[sample.strip]!!.frames.size == frames + 1 && session.calls.value.isEmpty() }
        waitForIdle()
        val frame = session.project.value[sample.strip]!!.frames.last()
        assertEquals(app.kaid.core.Operation.MaskEdit, frame.operation)
        assertEquals("Ajoute une mouette", frame.prompt)
        assertNotNull(frame.mask)
        assertEquals(null, ui.action)
        assertEquals(null, ui.mask)
        assertTrue(bodies.single().contains("Ajoute une mouette"))
    }

    @Test
    // The mask edit lasts while its image is selected; Escape, or another image, ends it.
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    fun escapeOrAnotherImageEndsTheMaskEdit() = androidx.compose.ui.test.runDesktopComposeUiTest(1440, 920) {
        ui.select(sample.strip)
        screen(this)
        onAllNodesWithText(French.maskEdit).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { ui.mask != null }
        assertTrue(app.kaid.project.handleProjectKey(ui, androidx.compose.ui.input.key.KeyEvent(Key.Escape, androidx.compose.ui.input.key.KeyEventType.KeyDown)))
        waitForIdle()
        assertEquals(null, ui.action)
        assertEquals(null, ui.mask)
        onNodeWithTag(app.kaid.mask.MASK_CANVAS).assertDoesNotExist()
        // A click on the active button ends it too.
        onAllNodesWithText(French.maskEdit).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { ui.mask != null }
        onAllNodesWithText(French.maskEdit).onFirst().performClick()
        waitForIdle()
        assertEquals(null, ui.action)
        // Another image of the strip.
        onAllNodesWithText(French.maskEdit).onFirst().performClick()
        waitUntil(timeoutMillis = 10_000) { ui.mask != null }
        ui.selectFrame(session.project.value.node(sample.strip).frames.first().id)
        waitForIdle()
        assertEquals(null, ui.action)
        onNodeWithTag(app.kaid.mask.MASK_CANVAS).assertDoesNotExist()
    }

    @Test
    fun applyingAMaskSendsTheImageAndTheMaskAndKeepsTheMask() = kotlinx.coroutines.runBlocking {
        for ((width, height) in listOf(1920 to 1080, 5440 to 3060)) {
            bodies.clear()
            val (w, h) = app.kaid.core.maskSize(width, height)
            val model = MaskModel(w, h)
            model.shape(app.kaid.mask.MaskTool.Rectangle, w / 2f, 0f, w.toFloat(), h / 2f, true)
            val editor = MaskEditorState(sample.storm.copy(width = width, height = height), picture(Scene.Storm, w, h), model)
            val ref = app.kaid.project.ImageRef(sample.strip, sample.storm.id)
            app.kaid.mask.applyMask(editor, ui, ref, Params(thinkingLevel = "medium"), "Ajoute une mouette", 2)
            kotlinx.coroutines.withTimeout(10_000) { while (bodies.size < 2 || session.calls.value.isNotEmpty()) kotlinx.coroutines.delay(20) }
            // Nano Banana 3: the image and the mask, each marked, in every call.
            assertTrue(bodies.all { "BASE_IMAGE" in it && "\"MASK\"" in it }, "The calls mark the base image and the mask")
            val frame = session.project.value.nodes.flatMap { it.frames }.last { it.operation == app.kaid.core.Operation.MaskEdit && it.prompt == "Ajoute une mouette" }
            val maskFile = assertNotNull(frame.mask)
            val sent = javax.imageio.ImageIO.read(sample.store.image(maskFile).toFile())
            assertEquals(w to h, sent.width to sent.height, "The mask is at the size that is sent")
            assertEquals(2, frame.versions.size)
            session.update { project -> project.nodes.firstOrNull { node -> node.frames.any { it.id == frame.id } }?.let { project.abandon(frame.id) } ?: project }
        }
    }
}
