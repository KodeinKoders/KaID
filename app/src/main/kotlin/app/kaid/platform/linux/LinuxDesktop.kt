package app.kaid.platform.linux

import app.kaid.ui.WindowButtonLayout
import app.kaid.ui.parseButtonLayout
import app.kaid.update.withoutLauncherVariables
import org.slf4j.LoggerFactory
import java.io.File
import java.util.concurrent.TimeUnit

/** GNOME's layout of the buttons of the windows (`button-layout`), read with `gsettings`, as KaSH reads it; the three on the right when it says nothing. */
internal fun windowButtonLayout(): WindowButtonLayout {
    val output = try {
        val builder = ProcessBuilder("gsettings", "get", "org.gnome.desktop.wm.preferences", "button-layout")
            .redirectErrorStream(true).redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
        withoutLauncherVariables(builder.environment())
        val process = builder.start()
        val text = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(GSETTINGS_TIMEOUT_S, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            null
        } else {
            text.takeIf { process.exitValue() == 0 }
        }
    } catch (_: Exception) {
        null
    }
    if (output == null) {
        LoggerFactory.getLogger("app.kaid.platform.linux.LinuxDesktop").debug("No button layout from gsettings: the buttons of the windows are on the right")
        return WindowButtonLayout.DEFAULT
    }
    return parseButtonLayout(output)
}

private const val GSETTINGS_TIMEOUT_S = 2L
