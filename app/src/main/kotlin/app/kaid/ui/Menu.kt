package app.kaid.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupPositionProvider
import org.jetbrains.jewel.ui.component.MenuScope
import org.jetbrains.jewel.ui.component.PopupMenu
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.separator

/** An entry of a menu. */
internal sealed interface MenuEntry

/**
 * An item that does something.
 *
 * @param shortcut The keys of its shortcut, as the design writes them: `⌘N`.
 * @param danger Whether it destroys something: it is red.
 * @param hint A line under the label, muted: why it is disabled ("Nano Banana 3 requis"), or where it is.
 */
internal data class MenuAction(
    val label: String,
    val shortcut: String? = null,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    val hint: String? = null,
    val checked: Boolean? = null,
    val onClick: () -> Unit,
) : MenuEntry

/** A line between groups of items. */
internal data object MenuDivider : MenuEntry

/** A title over a group of items, which is not an item. */
internal data class MenuHeader(val label: String) : MenuEntry

/** An item that opens a menu of its own. */
internal data class MenuSubmenu(val label: String, val entries: List<MenuEntry>) : MenuEntry

/** Builds a list of entries: `menu { action("Renommer", "F2") { … }; divider(); … }`. */
internal class MenuBuilder {
    private val entries = ArrayList<MenuEntry>()

    fun action(
        label: String,
        shortcut: String? = null,
        danger: Boolean = false,
        enabled: Boolean = true,
        hint: String? = null,
        checked: Boolean? = null,
        onClick: () -> Unit,
    ) {
        entries += MenuAction(label, shortcut, danger, enabled, hint, checked, onClick)
    }

    fun header(label: String) {
        entries += MenuHeader(label)
    }

    fun divider() {
        // Two lines in a row, or one at the ends, say nothing.
        if (entries.isNotEmpty() && entries.last() != MenuDivider) entries += MenuDivider
    }

    fun submenu(label: String, build: MenuBuilder.() -> Unit) {
        val sub = menu(build)
        if (sub.isNotEmpty()) entries += MenuSubmenu(label, sub)
    }

    fun build(): List<MenuEntry> = entries.toList().dropLastWhile { it == MenuDivider }
}

internal fun menu(build: MenuBuilder.() -> Unit): List<MenuEntry> = MenuBuilder().apply(build).build()

/**
 * Jewel's popup menu of the [entries]: at [offset] from the top left of the place where it is composed (a right click), or under it. It closes when
 * something is chosen, or on a click outside.
 */
@Composable
internal fun KaidMenu(entries: List<MenuEntry>, onDismiss: () -> Unit, offset: IntOffset? = null) {
    // Jewel makes a new controller for a menu whenever its callback is a new object, which forgets that a click was on an item (KaTTY saw it):
    // the callback is made once, and calls the latest one.
    val latest by rememberUpdatedState(onDismiss)
    val dismiss = remember { { _: InputMode -> latest(); true } }
    val close = remember { { latest() } }
    val s = strings
    val content: MenuScope.() -> Unit = { entries(entries, close, s) }
    if (offset != null) {
        val position = remember(offset) { AtOffset(offset) }
        PopupMenu(onDismissRequest = dismiss, popupPositionProvider = position, content = content)
    } else {
        PopupMenu(onDismissRequest = dismiss, horizontalAlignment = Alignment.Start, content = content)
    }
}

private fun MenuScope.entries(entries: List<MenuEntry>, close: () -> Unit, strings: Strings) {
    for (entry in entries) {
        when (entry) {
            is MenuAction -> selectableItem(
                selected = false,
                keybinding = entry.shortcut?.let { setOf(systemKeys(it, strings)) },
                onClick = { close(); entry.onClick() },
                enabled = entry.enabled,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (entry.checked != null) {
                        Box(Modifier.width(18.dp), contentAlignment = Alignment.CenterStart) {
                            if (entry.checked) Text("✓", fontSize = 12.sp)
                        }
                    }
                    Column {
                        Text(entry.label, color = if (entry.danger) Kaid.colors.error else Color.Unspecified)
                        if (entry.hint != null) Text(entry.hint, color = Kaid.colors.faint, fontSize = 10.sp)
                    }
                }
            }
            is MenuHeader -> passiveItem {
                Text(entry.label, color = Kaid.colors.muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth())
            }
            MenuDivider -> separator()
            is MenuSubmenu -> submenu(submenu = { entries(entry.entries, close, strings) }) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.label)
                    Spacer(Modifier.width(12.dp))
                }
            }
        }
    }
}

// Puts a popup at a point of the window that it is composed in, and keeps it inside the window.
private class AtOffset(private val offset: IntOffset) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchorBounds.left + offset.x).coerceAtMost(windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val y = (anchorBounds.top + offset.y).coerceAtMost(windowSize.height - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}
