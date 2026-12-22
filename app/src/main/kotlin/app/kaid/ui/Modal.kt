package app.kaid.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent

/**
 * Makes [window] modal over [owner] while it is in the composition: Jewel's decorated windows cannot be dialogs, so [owner] is disabled (it takes
 * neither a click nor a key), and brings [window] back to the front when it is clicked. It is enabled again, and in front, once [window] goes.
 */
@Composable
internal fun ModalTo(owner: Window, window: Window) {
    DisposableEffect(owner, window) {
        owner.isEnabled = false
        val back = object : WindowAdapter() {
            override fun windowActivated(e: WindowEvent) {
                window.toFront()
                window.requestFocus()
            }
        }
        owner.addWindowListener(back)
        onDispose {
            owner.removeWindowListener(back)
            owner.isEnabled = true
            owner.toFront()
        }
    }
}
