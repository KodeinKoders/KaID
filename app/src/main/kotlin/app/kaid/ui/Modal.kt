package app.kaid.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent

/**
 * Keeps [window] in front of [owner], which its own window disables while [window] is open (Jewel's decorated windows cannot be dialogs: see
 * `ProjectWindow`): a click on [owner] brings [window] back.
 */
@Composable
internal fun ModalTo(owner: Window, window: Window) {
    DisposableEffect(owner, window) {
        val back = object : WindowAdapter() {
            override fun windowActivated(e: WindowEvent) {
                window.toFront()
                window.requestFocus()
            }
        }
        owner.addWindowListener(back)
        onDispose { owner.removeWindowListener(back) }
    }
}
