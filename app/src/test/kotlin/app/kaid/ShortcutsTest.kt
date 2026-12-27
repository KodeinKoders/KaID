package app.kaid

import app.kaid.ui.English
import app.kaid.ui.French
import app.kaid.ui.systemKeys
import kotlin.test.Test
import kotlin.test.assertEquals

/** The keys of the shortcuts as each system writes them, whatever system runs the tests. */
class ShortcutsTest {
    @Test
    fun macOsKeepsTheDesignsSymbols() {
        assertEquals("⌘⇧Z", systemKeys("⌘⇧Z", French, mac = true))
        assertEquals("⌫", systemKeys("⌫", English, mac = true))
    }

    @Test
    fun windowsAndLinuxWriteCtrlAndTheNamesOfTheKeysInTheLanguageOfTheUi() {
        assertEquals("Ctrl+N", systemKeys("⌘N", French, mac = false))
        assertEquals("Ctrl+Maj+Z", systemKeys("⌘⇧Z", French, mac = false))
        assertEquals("Ctrl+Shift+Z", systemKeys("⌘⇧Z", English, mac = false))
        assertEquals("Ctrl+Entrée", systemKeys("⌘↩", French, mac = false))
        assertEquals("Suppr", systemKeys("⌫", French, mac = false))
        assertEquals("Del", systemKeys("⌫", English, mac = false))
        assertEquals("Ctrl+,", systemKeys("⌘,", English, mac = false))
        assertEquals("X", systemKeys("X", English, mac = false))
    }
}
