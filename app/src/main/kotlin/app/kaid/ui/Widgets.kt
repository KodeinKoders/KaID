package app.kaid.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.Tooltip

/**
 * An icon of the design: SVG paths in a box of 20 × 20, stroked (the design's `stroke="currentColor"`). Circles are written as two arcs.
 */
internal class IconPath(vararg val paths: String, val strokeWidth: Float = 1.5f, val filled: Boolean = false) {
    val parsed: List<Path> by lazy { paths.map { PathParser().parsePathString(it).toPath() } }
}

private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

/** The icons of the design, its `<svg>`s. */
internal object Icons {
    val Moon = IconPath("M16 12.2A6.5 6.5 0 0 1 7.8 4a6.5 6.5 0 1 0 8.2 8.2z")
    val Sun = IconPath(circle(10f, 10f, 3.5f), "M10 2v2M10 16v2M2 10h2M16 10h2M4.3 4.3l1.4 1.4M14.3 14.3l1.4 1.4M4.3 15.7l1.4-1.4M14.3 5.7l1.4-1.4")
    val Sliders = IconPath("M3.5 6h8M15.5 6h1M3.5 14h2M9.5 14h7", circle(13.5f, 6f, 2f), circle(7.5f, 14f, 2f))
    val Plus = IconPath("M10 4v12M4 10h12", strokeWidth = 1.6f)
    val Minus = IconPath("M4 10h12", strokeWidth = 1.6f)
    val Chevron = IconPath("M7 4l6 6-6 6", strokeWidth = 2f)
    val ChevronDown = IconPath("M4 7l6 6 6-6", strokeWidth = 2f)
    val Fork = IconPath(circle(6f, 4.5f, 2f), circle(6f, 15.5f, 2f), circle(14.5f, 6f, 2f), "M6 6.5v7M14.5 8c0 4.5-8.5 2.5-8.5 5.5", strokeWidth = 1.6f)
    val Close = IconPath("M5 5l10 10M15 5L5 15", strokeWidth = 1.8f)
    val Eye = IconPath("M2 10s3-5.5 8-5.5S18 10 18 10s-3 5.5-8 5.5S2 10 2 10z", circle(10f, 10f, 2.5f))
    val EyeOff = IconPath("M2 10s3-5.5 8-5.5S18 10 18 10s-3 5.5-8 5.5S2 10 2 10z", circle(10f, 10f, 2.5f), "M3 3l14 14")
    val Check = IconPath("M4.5 10.5l3.5 3.5 7.5-8", strokeWidth = 2f)
    val Undo = IconPath("M7 5L3.5 8.5 7 12M4 8.5h8a4 4 0 0 1 0 8H8", strokeWidth = 1.6f)
    val Redo = IconPath("M13 5l3.5 3.5L13 12M16 8.5H8a4 4 0 0 0 0 8h4", strokeWidth = 1.6f)
    val Variation = IconPath("M7 7h9v9H7z M4 13V4h9")
    val Edit = IconPath("M4 16l.8-3.2L13 4.6l2.4 2.4-8.2 8.2z M11.5 6.2l2.3 2.3")
    val Layers = IconPath("M10 3l7 4-7 4-7-4z M3 10.5l7 4 7-4 M3 13.5l7 4 7-4")
    val Segment = IconPath("M4 4h4M12 4h4M4 16h4M12 16h4M4 4v4M4 12v4M16 4v4M16 12v4")
    val Export = IconPath("M10 3v9M6.5 6.5L10 3l3.5 3.5M4 12v4h12v-4", strokeWidth = 1.6f)
    val Attach = IconPath("M14.5 9.5l-5.3 5.3a3.2 3.2 0 0 1-4.5-4.5l6.2-6.2a2.1 2.1 0 0 1 3 3l-6.2 6.2a1 1 0 0 1-1.5-1.5l5.3-5.3")
    val File = IconPath("M5 2.5h6.5L15 6v11.5H5z", "M11.5 2.5V6H15")
    val Picture = IconPath("M3.5 4.5h13v11h-13z", "M3.5 13l4-4 3 3 2-2 4 4", circle(13f, 7.5f, 1.2f))
    val Upscale = IconPath("M12 4h4v4M8 16H4v-4M16 4l-5 5M4 16l5-5")
    val Outpaint = IconPath("M7.5 7.5h5v5h-5z", "M3 7V3h4M13 3h4v4M17 13v4h-4M7 17H3v-4")
    val Brush = IconPath("M15.5 4.5l-7 7M8.5 11.5c-2 0-3.5 1.5-3.5 3.5 0 .8-.4 1.5-1 2 2.5 0 5.5-.5 5.5-3.5M12 8l2 2")
    val Rectangle = IconPath("M4 5h12v10H4z")
    val Ellipse = IconPath("M10 4c3.5 0 6 2.7 6 6s-2.5 6-6 6-6-2.7-6-6 2.5-6 6-6z")
    val Lasso = IconPath("M10 4c3.8 0 7 1.6 7 3.6S13.8 11 10 11 3 9.6 3 7.6 6.2 4 10 4zM8 11c-.5 2 .5 3.5 2.5 4.5")
    val ObjectClick = IconPath("M4 4h4M12 4h4M4 16h4M12 16h4M4 4v4M4 12v4M16 4v4M16 12v4M9 9l3 7 1-3 3-1z")
    val Branch = IconPath("M6 4v8a4 4 0 0 0 4 4h6M13 13l3 3-3 3", strokeWidth = 1.8f)
    val Folder = IconPath("M3 6a1 1 0 0 1 1-1h4l2 2h6a1 1 0 0 1 1 1v7a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1z")
    val Warning = IconPath("M10 3l8 14H2z", "M10 8v4M10 14.5v.5", strokeWidth = 1.6f)
    val Info = IconPath(circle(10f, 10f, 7f), "M10 9v5M10 6.2v.3", strokeWidth = 1.6f)
}

/** An [IconPath] of [size], in [color]. */
@Composable
internal fun Icon(icon: IconPath, color: Color = Kaid.colors.text, size: Dp = 16.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val factor = this.size.minDimension / 20f
        scale(factor, factor, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            for (path in icon.parsed) {
                if (icon.filled) {
                    drawPath(path, color)
                } else {
                    drawPath(path, color, style = Stroke(icon.strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

/** The design's spinner: three quarters of a circle that turns, in the accent. */
@Composable
internal fun Spinner(size: Dp = 16.dp, color: Color = KaidColors.Accent, strokeWidth: Float = 2f) {
    val transition = rememberInfiniteTransition()
    val angle by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing), RepeatMode.Restart))
    Canvas(Modifier.size(size).rotate(angle)) {
        val factor = this.size.minDimension / 20f
        scale(factor, factor, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(SpinnerPath, color, style = Stroke(strokeWidth, cap = StrokeCap.Round))
        }
    }
}

private val SpinnerPath = PathParser().parsePathString("M10 3a7 7 0 1 1-7 7").toPath()

/** Whether the pointer is over what has [source]. */
@Composable
internal fun hovered(source: MutableInteractionSource): Boolean = source.collectIsHoveredAsState().value

/**
 * A button of the design: a bordered one (`--ctl`), or the primary one, in the accent. Disabled, it is at 45 % of its opacity.
 *
 * @param shortcut The keys that do what it does: its tooltip says them, and its label too with [shortcutInLabel].
 * @param fill Whether it fills the width that its [modifier] gives it (a weight), its label in the middle: the tooltip of a [shortcut] wraps it.
 */
@Composable
internal fun KaidButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    icon: IconPath? = null,
    danger: Boolean = false,
    color: Color? = null,
    height: Dp = 28.dp,
    fontSize: TextUnit = 13.sp,
    shortcut: String? = null,
    shortcutInLabel: Boolean = false,
    fill: Boolean = false,
    selected: Boolean = false,
) {
    val colors = Kaid.colors
    val source = remember { MutableInteractionSource() }
    val hover = hovered(source) && enabled
    val shape = RoundedCornerShape(4.dp)
    val content = when {
        primary -> Color.White
        color != null -> color
        danger -> colors.error
        else -> colors.text
    }
    val base = Modifier
        .alpha(if (enabled) 1f else 0.45f)
        .heightIn(min = height)
        .then(
            if (primary) {
                Modifier.background(if (hover) Color(0xFF2E66D9) else KaidColors.Accent, shape)
            } else if (selected) {
                // The action that is set up: the selection's color, with the accent around it.
                Modifier.background(colors.selection, shape).border(1.dp, KaidColors.Accent, shape)
            } else {
                Modifier.background(if (hover) colors.hover else Color.Transparent, shape).border(1.dp, color ?: if (danger) colors.error else colors.control, shape)
            },
        )
        .hoverable(source)
        .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
        .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
        .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
        .padding(horizontal = 12.dp)
    val button = @Composable { outer: Modifier ->
    Row(outer.then(base), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (icon != null) {
            Icon(icon, content, 15.dp)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = content, fontSize = fontSize, fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
        if (shortcut != null && shortcutInLabel) {
            Spacer(Modifier.width(8.dp))
            Text(systemKeys(shortcut), color = content.copy(alpha = 0.7f), fontSize = fontSize, maxLines = 1)
        }
    }
    }
    if (shortcut == null) {
        button(modifier)
    } else {
        // The caller's modifier places the tooltip's wrapper, which the button is in.
        Tooltip(tooltip = { ShortcutTooltip(text, shortcut) }, modifier = modifier) { button(if (fill) Modifier.fillMaxWidth() else Modifier) }
    }
}

/** The tooltip of a control that has a shortcut: what it does, then its keys. */
@Composable
internal fun ShortcutTooltip(label: String, shortcut: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label)
        Spacer(Modifier.width(12.dp))
        Text(systemKeys(shortcut), modifier = Modifier.alpha(0.65f))
    }
}

/** The keys that run a prompt from its field ([TextInput]'s `onSubmit`), shown on the button that does the same. */
internal const val SUBMIT_SHORTCUT: String = "⌘↩"

/** A square button of an icon, with a hover background and a tooltip, which says the keys of its [shortcut] when it has one. */
@Composable
internal fun IconButton(
    icon: IconPath,
    tooltip: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    iconSize: Dp = 16.dp,
    selected: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
    shortcut: String? = null,
) {
    val colors = Kaid.colors
    val source = remember { MutableInteractionSource() }
    val hover = hovered(source)
    // The modifier is the outer box's: an alignment given by the caller is for the place of the button in its parent, not in the tooltip.
    Box(modifier) {
        Tooltip(tooltip = { if (shortcut != null) ShortcutTooltip(tooltip, shortcut) else Text(tooltip) }) {
        Box(
            Modifier
                .size(size)
                .alpha(if (enabled) 1f else 0.45f)
                .background(
                    when {
                        selected -> colors.selection
                        hover && enabled -> colors.hover
                        else -> Color.Transparent
                    },
                    RoundedCornerShape(5.dp),
                )
                .then(if (selected) Modifier.border(1.dp, KaidColors.Accent, RoundedCornerShape(5.dp)) else Modifier)
                .hoverable(source)
                .clickable(source, null, enabled = enabled, role = Role.Button, onClick = onClick)
                // Its tooltip is its name, for VoiceOver: it has no text.
                .semantics { contentDescription = tooltip },
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, tint ?: if (selected) colors.text else colors.muted, iconSize)
        }
        }
    }
}

/**
 * A row of choices, each a bordered button (the design's Format and Résolution): the chosen one is in the selection's color with the accent's
 * border. A choice of [disabled] cannot be chosen, with [disabledHint] as its tooltip.
 */
@Composable
internal fun <T> ChoiceRow(
    options: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    label: (T) -> String = { it.toString() },
    fill: Boolean = false,
    disabled: Set<T> = emptySet(),
    disabledHint: String? = null,
    height: Dp = 26.dp,
    minWidth: Dp = 40.dp,
    padding: Dp = 8.dp,
) {
    val colors = Kaid.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (option in options) {
            val chosen = option == selected
            val enabled = option !in disabled
            val source = remember { MutableInteractionSource() }
            val hover = hovered(source)
            val shape = RoundedCornerShape(4.dp)
            val cell: @Composable (Modifier) -> Unit = { outer ->
                Box(
                    outer
                        .defaultMinSize(minWidth = minWidth)
                        .height(height)
                        .alpha(if (enabled) 1f else 0.45f)
                        .background(if (chosen) colors.selection else if (hover && enabled) colors.hover else Color.Transparent, shape)
                        .border(1.dp, if (chosen) KaidColors.Accent else colors.control, shape)
                        .hoverable(source)
                        .clickable(source, null, enabled = enabled, role = Role.RadioButton) { onSelect(option) }
                        .semantics { this.selected = chosen }
                        .padding(horizontal = padding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label(option), fontSize = 12.sp, color = colors.text, maxLines = 1)
                }
            }
            val place = if (fill) Modifier.weight(1f) else Modifier
            if (!enabled && disabledHint != null) {
                Box(place) { Tooltip(tooltip = { Text(disabledHint) }) { cell(if (fill) Modifier.fillMaxWidth() else Modifier) } }
            } else {
                cell(place)
            }
        }
    }
}

/**
 * The design's pills (Versions en parallèle, Ajouter / Soustraire): a group on the chip's color, where the chosen one is darker. With a
 * [shortcut], its tooltip says [tooltip] and the keys.
 */
@Composable
internal fun <T> Pills(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    label: (T) -> String = { it.toString() },
    tooltip: String? = null,
    shortcut: String? = null,
) {
    if (shortcut != null) {
        Tooltip(tooltip = { ShortcutTooltip(tooltip ?: options.joinToString(" / ") { label(it) }, shortcut) }, modifier = modifier) {
            Pills(options, selected, onSelect, Modifier, label)
        }
        return
    }
    val colors = Kaid.colors
    Row(
        modifier.background(colors.chip, RoundedCornerShape(6.dp)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (option in options) {
            val chosen = option == selected
            val source = remember { MutableInteractionSource() }
            val hover = hovered(source)
            Box(
                Modifier
                    .defaultMinSize(minWidth = 24.dp)
                    .height(24.dp)
                    .background(
                        when {
                            chosen -> colors.background
                            hover -> colors.hover
                            else -> Color.Transparent
                        },
                        RoundedCornerShape(4.dp),
                    )
                    .hoverable(source)
                    .clickable(source, null, role = Role.RadioButton) { onSelect(option) }
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(option), fontSize = 12.sp, color = if (chosen) colors.text else colors.muted, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

/** The design's switch: a pill, blue when on. */
@Composable
internal fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val colors = Kaid.colors
    Box(
        Modifier
            .size(36.dp, 20.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .background(if (checked) KaidColors.Accent else colors.control, CircleShape)
            .clickable(enabled = enabled, role = Role.Switch) { onChange(!checked) }
            .padding(2.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(16.dp).background(Color.White, CircleShape))
    }
}

/** A label and its sub-label on the left, a [Toggle] on the right (Afficher les pensées). */
@Composable
internal fun ToggleRow(label: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true, extra: String? = null) {
    val colors = Kaid.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            if (sub != null) Text(sub, color = colors.muted, fontSize = 11.sp)
            if (extra != null) Text(extra, color = colors.faint, fontSize = 11.sp)
        }
        Spacer(Modifier.width(8.dp))
        Toggle(checked, onChange, enabled)
    }
}

/** A small title over a group of fields (the design's "Modèle", "Format"). */
@Composable
internal fun FieldLabel(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, color = Kaid.colors.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        if (trailing != null) {
            Spacer(Modifier.width(6.dp))
            Text(trailing, color = Kaid.colors.faint, fontSize = 11.sp)
        }
    }
}

/**
 * A text field of the design, of one line or several: its border is the accent while it has the focus. ⌘↩ calls [onSubmit] when there is one.
 */
@Composable
internal fun TextInput(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
    monospace: Boolean = false,
    password: Boolean = false,
    enabled: Boolean = true,
    onSubmit: (() -> Unit)? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
    background: Color? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 7.dp),
    borderless: Boolean = false,
) {
    val colors = Kaid.colors
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    val style = TextStyle(
        color = colors.text,
        fontSize = 13.sp,
        fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
        lineHeight = 18.sp,
    )
    BasicTextField(
        value = value,
        onValueChange = onChange,
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        textStyle = style,
        cursorBrush = SolidColor(colors.text),
        interactionSource = source,
        visualTransformation = if (password) PasswordVisualTransformation('•') else VisualTransformation.None,
        keyboardOptions = KeyboardOptions.Default,
        modifier = modifier
            .onPreviewKeyEvent { event ->
                if (onSubmit != null && event.type == KeyEventType.KeyDown && event.key == Key.Enter && (event.isShortcutPressed || singleLine)) {
                    onSubmit()
                    true
                } else {
                    false
                }
            }
            // The keys of the text are the field's: a letter is typed as a character, and its key event would otherwise reach the window's
            // shortcuts (M, ↩, ⌫). Those with ⌘ or Ctrl, and Escape, still go on.
            .onKeyEvent { event -> !event.isMetaPressed && !event.isCtrlPressed && event.key != Key.Escape },
        decorationBox = { inner ->
            Row(
                Modifier
                    .background(background ?: colors.field, shape)
                    .then(if (borderless) Modifier else Modifier.border(1.dp, if (focused) KaidColors.Accent else colors.control, shape))
                    .padding(contentPadding),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            ) {
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, style = style.copy(color = colors.faint))
                    inner()
                }
                trailing?.invoke(this)
            }
        },
    )
}

/** A chip of text on the chip's color (the design's name of the node in the composer). */
@Composable
internal fun Chip(text: String, modifier: Modifier = Modifier, color: Color = Kaid.colors.chip, textColor: Color = Kaid.colors.text, bold: Boolean = true) {
    Box(modifier.background(color, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, color = textColor, fontSize = 12.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The number of an image, on its bottom left corner (the design's badges "1", "2"). */
@Composable
internal fun NumberBadge(text: String, modifier: Modifier = Modifier, small: Boolean = false) {
    Box(
        modifier.background(KaidColors.Badge, RoundedCornerShape(3.dp)).padding(horizontal = if (small) 5.dp else 7.dp, vertical = if (small) 0.dp else 1.dp),
    ) {
        Text(text, color = Color.White, fontSize = if (small) 10.sp else 11.sp, fontWeight = FontWeight.Bold)
    }
}

/** A thin line between parts of a panel. */
@Composable
internal fun Divider(modifier: Modifier = Modifier, vertical: Boolean = false) {
    val color = Kaid.colors.line
    Box(if (vertical) modifier.width(1.dp).background(color) else modifier.fillMaxWidth().height(1.dp).background(color))
}

/** A clickable link of the design: blue and underlined. */
@Composable
internal fun Link(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, fontSize: TextUnit = 13.sp) {
    Text(
        text,
        color = Kaid.colors.link,
        fontSize = fontSize,
        style = TextStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline),
        modifier = modifier.clickable(role = Role.Button, onClick = onClick).pointerHoverIcon(PointerIcon.Hand),
    )
}

/** A row that reacts to the pointer: the design's hover color, and the selection's when [selected]. */
@Composable
internal fun HoverRow(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(5.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val colors = Kaid.colors
    val source = remember { MutableInteractionSource() }
    val hover = hovered(source)
    Row(
        modifier
            .background(if (selected) colors.selection else if (hover) colors.hover else Color.Transparent, shape)
            .hoverable(source)
            .clickable(source, null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** A placeholder for content not yet loaded: the design's shimmer, without the animation. */
@Composable
internal fun Skeleton(modifier: Modifier = Modifier) {
    Box(modifier.background(Kaid.colors.panel))
}

/** Offsets a badge on its parent's corner. */
internal fun Modifier.corner(x: Dp, y: Dp): Modifier = this.offset(x, y)
