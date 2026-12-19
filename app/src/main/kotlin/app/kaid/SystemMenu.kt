package app.kaid

import org.slf4j.LoggerFactory
import java.awt.Desktop
import java.awt.EventQueue

private val logger = LoggerFactory.getLogger("app.kaid.SystemMenu")

/**
 * Makes the About item of the application menu of macOS (the menu that the system draws next to the apple: KaID has no menu bar of its own) call
 * [onAbout], which opens the About window. Nothing is done elsewhere.
 */
internal fun takeAboutItem(onAbout: () -> Unit) {
    if (!System.getProperty("os.name").startsWith("Mac")) return
    try {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_ABOUT)) {
            Desktop.getDesktop().setAboutHandler { onAbout() }
        }
    } catch (e: Throwable) {
        logger.warn("Could not take the About item of the application menu", e)
    }
}

/**
 * Makes the Settings item of the application menu of macOS (⌘, there) call [onSettings], which opens the settings window. Nothing is done elsewhere,
 * and a failure leaves the item disabled, as it was.
 */
internal fun takeSettingsItem(onSettings: () -> Unit) {
    if (!System.getProperty("os.name").startsWith("Mac")) return
    try {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_PREFERENCES)) {
            Desktop.getDesktop().setPreferencesHandler { EventQueue.invokeLater(onSettings) }
        }
    } catch (e: Throwable) {
        logger.warn("Could not take the Settings item of the application menu", e)
    }
}

/**
 * Makes the Quit item of the application menu of macOS, ⌘Q, the Dock's Quit and logging out go through [onQuitRequest] before the process ends,
 * which otherwise exits at once, without writing what the application keeps or asking anything. [onQuitRequest] runs on the thread that draws, as
 * a click on the window's close button does, and calls `answer` once, later if it asks the user: `true` lets the process end (after it has done
 * what quitting does), `false` cancels the quit.
 * Nothing is done elsewhere.
 */
internal fun takeQuitItem(onQuitRequest: (answer: (Boolean) -> Unit) -> Unit) {
    if (!System.getProperty("os.name").startsWith("Mac")) return
    try {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_QUIT_HANDLER)) {
            Desktop.getDesktop().setQuitHandler { _, response ->
                EventQueue.invokeLater {
                    try {
                        onQuitRequest { quit -> if (quit) response.performQuit() else response.cancelQuit() }
                    } catch (e: Throwable) {
                        logger.warn("Asking whether to quit failed: quitting", e)
                        response.performQuit()
                    }
                }
            }
        }
    } catch (e: Throwable) {
        logger.warn("Could not take the Quit item of the application menu", e)
    }
}

