package app.kaid.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed

/** Whether the shortcuts are ⌘'s (macOS) rather than Ctrl's (Windows, Linux). */
internal val usesCommandKey: Boolean = System.getProperty("os.name").startsWith("Mac")

/**
 * Whether the shortcuts' modifier is pressed: ⌘ on macOS, Ctrl elsewhere, but not AltGr there (Ctrl and Alt on Windows), which types characters
 * (`@`, `[` on an AZERTY keyboard).
 */
internal val KeyEvent.isShortcutPressed: Boolean get() = if (usesCommandKey) isMetaPressed else isCtrlPressed && !isAltPressed

/** The same for a click: ⌘-click on macOS, Ctrl-click elsewhere (to choose one more node, a selection of the mask more). */
internal val PointerKeyboardModifiers.isShortcutPressed: Boolean get() = if (usesCommandKey) isMetaPressed else isCtrlPressed

/**
 * The keys of a shortcut as this system writes them, from the way the design writes them (macOS's: `⌘N`, `⌘⇧Z`, `⌫`): the same on macOS,
 * `Ctrl+N`, `Ctrl+Maj+Z`, `Suppr` on Windows and Linux, in the language of [strings].
 */
internal fun systemKeys(keys: String, strings: Strings, mac: Boolean = usesCommandKey): String {
    if (mac) return keys
    val modifiers = buildList {
        if ('⌘' in keys) add("Ctrl")
        if ('⌥' in keys) add("Alt")
        if ('⇧' in keys) add(strings.shiftKey)
    }
    val key = keys.filterNot { it in "⌘⌥⇧" }.let {
        when (it) {
            "↩" -> strings.enterKey
            "⌫" -> strings.backspaceKey
            else -> it
        }
    }
    return (modifiers + key).joinToString("+")
}

/** [systemKeys] in the language of the UI. */
@Composable
internal fun systemKeys(keys: String): String = systemKeys(keys, strings)
