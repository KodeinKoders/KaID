package app.kaid.project

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kaid.core.Formats
import app.kaid.core.Image
import app.kaid.core.ImageModels
import app.kaid.core.Params
import app.kaid.core.Project
import app.kaid.core.ProjectStore
import app.kaid.core.RunningCall
import app.kaid.core.context
import app.kaid.core.callOf
import app.kaid.core.cost
import app.kaid.ui.ChoiceRow
import app.kaid.ui.FieldLabel
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidColors
import app.kaid.ui.KaidMenu
import app.kaid.ui.Pills
import app.kaid.ui.ProjectImage
import app.kaid.ui.TextInput
import app.kaid.ui.ToggleRow
import app.kaid.ui.menu
import app.kaid.ui.hovered
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.Tooltip
import org.jetbrains.jewel.ui.component.VerticallyScrollableContainer
import org.slf4j.LoggerFactory
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private val logger = LoggerFactory.getLogger("app.kaid.project.SidePanel")

/** The width of the right panel. */
internal val SidePanelWidth = 330.dp

/**
 * The right panel: the parameters of the next call, the thoughts of the selected image, its information. No action is set up here: they all are in
 * the composer (the user's choice).
 */
@Composable
internal fun SidePanel(project: Project, selection: Resolved?, ui: ProjectUi, store: ProjectStore, calls: List<RunningCall>, modifier: Modifier = Modifier) {
    val colors = Kaid.colors
    Column(modifier.width(SidePanelWidth).fillMaxHeight().background(colors.panel)) {
        Tabs(ui)
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.separator))
        val scroll = rememberScrollState()
        VerticallyScrollableContainer(scrollState = scroll, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                when (ui.tab) {
                    SideTab.Params -> {
                        // The parameters of the action set up: those it fixes greyed, with the value its call takes.
                        val action = ui.actionOn(selection)
                        val setup = ui.toolParams(action, selection?.image)
                        ParamsTab(
                            setup.params, onChange = { ui.changeToolParams(action, setup.params, it) },
                            fixed = setup.fixed, disabledSizes = setup.disabledSizes, sizesLimit = setup.sizesLimit,
                            customFormat = ui.customFormat, onCustomFormat = { ui.customFormat = it },
                        )
                    }
                    SideTab.Thoughts -> ThoughtsTab(selection, ui, store, calls)
                    SideTab.Info -> InfoTab(project, selection, ui)
                }
            }
        }
    }
}

@Composable
private fun Tabs(ui: ProjectUi) {
    val colors = Kaid.colors
    val s = strings
    Row(Modifier.fillMaxWidth().height(40.dp)) {
        for ((tab, label) in listOf(SideTab.Params to s.tabParams, SideTab.Thoughts to s.tabThoughts, SideTab.Info to s.tabInfo)) {
            val selected = ui.tab == tab
            val source = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val hover = hovered(source)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(if (hover && !selected) colors.hover else Color.Transparent)
                    .hoverable(source)
                    .clickable(source, null) { ui.tab = tab },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (selected) colors.text else colors.muted, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                if (selected) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(KaidColors.Accent))
            }
        }
    }
}

/**
 * The parameters of the next call (the design's panel): the model, the format, the resolution, the level of thinking, the thoughts and the
 * transparency, which a model offers or not; and, with the project's [store], the reference images.
 */
@Composable
internal fun ParamsTab(
    params: Params,
    onChange: (Params) -> Unit,
    compact: Boolean = false,
    fixed: Set<Param> = emptySet(),
    disabledSizes: Set<String>? = null,
    sizesLimit: SizesLimit = SizesLimit.Upscale,
    customFormat: String = DEFAULT_CUSTOM_FORMAT,
    onCustomFormat: (String) -> Unit = {},
) {
    val colors = Kaid.colors
    val s = strings
    val model = ImageModels.of(params.model)
    // What the action fixes is greyed, and cannot be chosen.
    fun shade(param: Param) = Modifier.alpha(if (param in fixed) 0.45f else 1f)
    FieldLabel(s.model)
    Column(shade(Param.Model), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (candidate in ImageModels.all) {
            val selected = candidate.id == model.id
            val shape = RoundedCornerShape(4.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(32.dp)
                    .background(if (selected) colors.selection else colors.background, shape)
                    .border(1.dp, if (selected) KaidColors.Accent else colors.control, shape)
                    .clickable(enabled = Param.Model !in fixed) { onChange(params.forModel(candidate)) }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(candidate.label, color = colors.text, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text(s.modelHint(candidate.id), color = colors.muted, fontSize = 11.sp)
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    // Each shape once, wide or high as the toggle says: 16:9 or 9:16. The toggle follows the format, but for the square, which is both.
    var portrait by remember { mutableStateOf(ImageModels.isPortrait(params.aspectRatio)) }
    LaunchedEffect(params.aspectRatio) {
        if (ImageModels.isPortrait(params.aspectRatio)) portrait = true else if (ImageModels.isLandscape(params.aspectRatio)) portrait = false
    }
    val shown = ImageModels.shapes.map { if (portrait) ImageModels.flipped(it) else it }
    Row(verticalAlignment = Alignment.CenterVertically) {
        FieldLabel(s.format, Modifier.weight(1f))
        Pills(
            listOf(false, true), portrait,
            onSelect = { high ->
                if (high != portrait && Param.Format !in fixed) {
                    portrait = high
                    // The same shape the other way round; 21:9, which has no high one, becomes the nearest, 9:16. A custom format turns too.
                    val custom = Formats.isCustom(params.aspectRatio)
                    val other = ImageModels.flipped(params.aspectRatio).takeIf { it in model.aspectRatios || custom }
                        ?: if (high) "9:16" else ImageModels.DEFAULT_ASPECT_RATIO
                    if (custom) onCustomFormat(other)
                    onChange(params.copy(aspectRatio = other))
                }
            },
            label = { if (it) s.portrait else s.landscape },
            modifier = shade(Param.Format).padding(bottom = 6.dp),
        )
    }
    ChoiceRow(
        shown, params.aspectRatio, { onChange(params.copy(aspectRatio = it)) }, Modifier.fillMaxWidth(),
        fill = true, minWidth = 0.dp, padding = 0.dp,
        disabled = if (Param.Format in fixed) shown.toSet() else shown.filter { it !in model.aspectRatios }.toSet(),
        disabledHint = if (Param.Format in fixed) s.formatOfImage else s.noSuchFormat,
    )
    Spacer(Modifier.height(6.dp))
    CustomFormatRow(params, onChange, portrait, customFormat, onCustomFormat, fixed = Param.Format in fixed)
    Spacer(Modifier.height(14.dp))
    FieldLabel(s.resolution)
    val sizes = listOf("1K", "2K", "4K", "8K")
    ChoiceRow(
        sizes, params.imageSize, { onChange(params.copy(imageSize = it)) }, fill = true, height = 28.dp,
        disabled = when {
            Param.Size in fixed -> sizes.toSet()
            disabledSizes != null -> disabledSizes
            else -> sizes.filter { it !in model.sizes }.toSet()
        },
        disabledHint = when {
            Param.Size in fixed -> s.setByTool
            disabledSizes != null -> if (sizesLimit == SizesLimit.Canvas) s.canvasSizes else s.upscaleSizes
            else -> s.modelRequired(ImageModels.nanoBanana3.label)
        },
    )
    if (model.thinkingLevels.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        FieldLabel(s.thinkingLevel)
        ChoiceRow(
            model.thinkingLevels, params.thinkingLevel, { onChange(params.copy(thinkingLevel = it)) }, fill = true, height = 28.dp,
            disabled = if (Param.Thinking in fixed) model.thinkingLevels.toSet() else emptySet(), disabledHint = s.setByTool,
        )
    }
    Spacer(Modifier.height(18.dp))
    Box(shade(Param.Thoughts)) {
        ToggleRow(
            s.showThoughts, s.showThoughtsSub, params.includeThoughts, { onChange(params.copy(includeThoughts = it)) },
            enabled = Param.Thoughts !in fixed,
            extra = if (Param.Thoughts !in fixed && params.includeThoughts && params.thinkingLevel != "high") s.thoughtsOnlyHigh else null,
        )
    }
    Spacer(Modifier.height(12.dp))
    Box(shade(Param.Transparent)) {
        ToggleRow(
            s.transparentBackground, s.transparentSub, params.transparent, { onChange(params.copy(transparent = it)) },
            enabled = model.transparent && Param.Transparent !in fixed,
            extra = if (model.transparent || Param.Transparent in fixed) null else s.modelRequired(ImageModels.nanoBanana3.label),
        )
    }
}

/** The custom formats of the panel's menu, each with its sides in millimetres. */
private val CustomPresets = listOf("poker" to "63:88", "bridge" to "57:89", "tarot" to "70:120", "a4" to "210:297")

/**
 * The custom format, under those of the API: a cell that chooses it, its width and height as the user writes them (only their proportion counts),
 * and a menu of common ones. The cell chooses the last one written ([customFormat]), turned as the panel's toggle says ([portrait]). With [fixed]
 * (an action that keeps the image's format), it only shows the image's format, when it is a custom one.
 */
@Composable
private fun CustomFormatRow(
    params: Params,
    onChange: (Params) -> Unit,
    portrait: Boolean,
    customFormat: String,
    onCustomFormat: (String) -> Unit,
    fixed: Boolean,
) {
    val colors = Kaid.colors
    val s = strings
    val custom = Formats.isCustom(params.aspectRatio)
    // The format turned as the toggle says; a square one is both.
    fun turned(format: String) =
        if (!ImageModels.isPortrait(format) && !ImageModels.isLandscape(format) || ImageModels.isPortrait(format) == portrait) format else ImageModels.flipped(format)
    val shown = if (custom) params.aspectRatio else turned(customFormat)
    // The sides as they are typed: a half-written one ("6", "", "2,") is kept until it makes a format.
    var width by remember(shown) { mutableStateOf(Formats.sidesOf(shown).first) }
    var height by remember(shown) { mutableStateOf(Formats.sidesOf(shown).second) }
    val written = Formats.of(width, height)
    fun choose(format: String) {
        if (Formats.isCustom(format)) onCustomFormat(format)
        onChange(params.copy(aspectRatio = format))
    }
    fun typed(w: String, h: String) {
        width = w
        height = h
        Formats.of(w, h)?.let(::choose)
    }
    var presets by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().alpha(if (fixed) 0.45f else 1f).testTag(CUSTOM_FORMAT),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Tooltip(tooltip = { Text(if (fixed) s.formatOfImage else s.customFormatHint) }) {
            ChoiceRow(listOf(shown), if (custom) shown else null, { if (!fixed) choose(it) }, label = { s.customFormat })
        }
        Spacer(Modifier.weight(1f))
        val field = Modifier.width(54.dp)
        val padding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
        TextInput(width, { typed(it, height) }, field, placeholder = s.customWidth, enabled = !fixed, contentPadding = padding)
        Text("×", color = colors.muted, fontSize = 12.sp)
        TextInput(height, { typed(width, it) }, field, placeholder = s.customHeight, enabled = !fixed, contentPadding = padding)
        Box {
            IconButton(Icons.ChevronDown, s.commonFormats, { presets = true }, size = 26.dp, iconSize = 12.dp, enabled = !fixed)
            if (presets) {
                KaidMenu(
                    menu {
                        header(s.commonFormats)
                        for ((key, format) in CustomPresets) {
                            val (w, h) = Formats.sidesOf(format)
                            action("${s.presetName(key)} · $w × $h mm") { choose(turned(format)) }
                        }
                    },
                    onDismiss = { presets = false },
                )
            }
        }
    }
    if (!fixed && written == null && (width.isNotBlank() || height.isNotBlank())) {
        Text(s.customInvalid, color = colors.error, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

/** The tag of the row of the custom format, for the tests. */
internal const val CUSTOM_FORMAT = "custom-format"

/** The thoughts of the selected image (a layer, an object: those of its call), or those that come while it is drawn. */
@Composable
private fun ThoughtsTab(selection: Resolved?, ui: ProjectUi, store: ProjectStore, calls: List<RunningCall>) {
    val colors = Kaid.colors
    val s = strings
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(s.showThoughts, color = colors.muted, fontSize = 12.sp)
        Text(" : " + if (ui.params.includeThoughts) s.thoughtsEnabled else s.thoughtsDisabled, color = colors.muted, fontSize = 12.sp)
    }
    Spacer(Modifier.height(12.dp))
    val running = calls.filter { call ->
        val step = selection?.frame?.id
        if (step != null) call.step == step else call.node == selection?.node?.id
    }
    if (running.isNotEmpty() && (selection?.image == null || selection.node.isRoot)) {
        Text(s.liveThoughts, color = colors.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        val text = running.joinToString("\n\n") { it.thoughts }.trim()
        ThoughtText(text.ifEmpty { "…" })
        return
    }
    val image = selection?.image
    if (image == null || image.thoughts.isEmpty()) {
        Text(if (!ui.params.includeThoughts) s.thoughtsHidden else s.noThoughts, color = colors.muted, fontSize = 12.sp)
        return
    }
    ThoughtList(image.thoughts, store)
}

/** The thoughts that came with an image, in their order: their text, and the interim images that the model drew while it thought. */
@Composable
internal fun ThoughtList(thoughts: List<app.kaid.core.Thought>, store: ProjectStore) {
    val colors = Kaid.colors
    val s = strings
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (thought in thoughts) {
            if (thought.text.isNotBlank()) ThoughtText(thought.text.trim())
            thought.image?.let { file ->
                Column {
                    Text(s.interimImage, color = colors.muted, fontSize = 11.sp)
                    Spacer(Modifier.height(4.dp))
                    ProjectImage(store.image(file), Modifier.width(120.dp).aspectRatio(16f / 9f), maxSize = 300)
                }
            }
        }
    }
}

/** What the selected image is: its kind, its model, its format and size, its context, when it was made, its prompt and the files given with it. */
@Composable
private fun InfoTab(project: Project, selection: Resolved?, ui: ProjectUi) {
    val colors = Kaid.colors
    val s = strings
    val image = selection?.image ?: selection?.node?.thumbnail
    if (selection == null || image == null) {
        Text(s.noImage, color = colors.muted, fontSize = 12.sp)
        return
    }
    val node = selection.node
    val frame = selection.frame
    val turn = selection.turnOf(image)
    // A version made again with other parameters says its own.
    val params = image.params ?: frame?.params ?: turn?.params ?: Params()
    val prompt = frame?.prompt ?: turn?.prompt ?: ""
    val created = image.createdAt.takeIf { it > 0 }?.let {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(Locale.forLanguageTag(s.language.tag))
            .format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
    }
    val rows = listOfNotNull(
        s.type to s.operation(frame?.operation ?: app.kaid.core.Operation.Generation),
        // An image that the user brought was made by no model: its file says where it comes from.
        if (frame?.operation == app.kaid.core.Operation.Import) s.importedFile to frame.title else s.model to ImageModels.known(params.model).label,
        s.format to params.aspectRatio,
        s.size to "${image.width} × ${image.height}",
        s.context to when {
            !node.isRoot -> s.contextValue(project.context(node.id, image.id).size)
            (turn?.history ?: 0) > 0 -> s.contextRootHistory(turn!!.history)
            else -> s.contextRoot
        },
        created?.let { s.created to it },
    ) + costRows(project, node, image, frame?.calls ?: turn?.calls.orEmpty(), isTurn = turn != null, s)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((label, value) in rows) {
            Row {
                Text(label, color = colors.muted, fontSize = 12.sp, modifier = Modifier.width(90.dp))
                Text(value, color = colors.text, fontSize = 12.sp)
            }
        }
        if (prompt.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            FieldLabel(s.prompt)
            Box(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(4.dp)).padding(10.dp)) {
                SelectionContainer { Text(prompt, color = colors.text, fontSize = 12.sp) }
            }
        }
        if (params.files.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            FieldLabel(s.promptFiles)
            PromptFilesList(params.files, ui)
        }
        image.caption?.takeIf { it.isNotBlank() }?.let { caption ->
            Spacer(Modifier.height(6.dp))
            Text(caption.trim(), color = colors.muted, fontSize = 12.sp)
        }
    }
}

/**
 * What the calls cost, for the Infos tab: the call that made [image] (a call of the layers or the objects made them all), its step's calls when
 * they are several (its versions, or the images of a prompt), and [node] with all that comes from it. Nothing that no call said.
 */
private fun costRows(project: Project, node: app.kaid.core.Node, image: Image, calls: List<app.kaid.core.CallUsage>, isTurn: Boolean, s: app.kaid.ui.Strings): List<Pair<String, String>> {
    val call = calls.callOf(image.id)
    val step = calls.fold(app.kaid.core.Cost.None) { total, it -> total + it.cost }
    val tree = project.cost(node.id)
    return listOfNotNull(
        call?.let { s.cost to s.money(it.cost.dollars).let { money -> if (it.images.size > 1) s.callOfImages(money, it.images.size) else money } },
        step.takeIf { it.calls > 1 }?.let { s.stepCost(isTurn) to s.costOfCalls(s.money(it.dollars), it.calls) },
        tree.takeIf { it.calls > step.calls }?.let { s.treeCost(node.isRoot) to s.costOfCalls(s.money(it.dollars), it.calls) },
    )
}

/** The thumbnail of an image, for the tool panels. */
@Composable
internal fun Thumbnail(image: Image, store: ProjectStore, modifier: Modifier = Modifier) {
    ProjectImage(store.image(image.file), modifier, maxSize = 240)
}
