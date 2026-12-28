package app.kaid.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import app.kaid.platform.linux.portalDarkAppearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.intui.standalone.theme.IntUiTheme
import org.jetbrains.jewel.intui.standalone.theme.darkThemeDefinition
import org.jetbrains.jewel.intui.standalone.theme.default
import org.jetbrains.jewel.intui.standalone.theme.lightThemeDefinition
import org.jetbrains.jewel.intui.window.decoratedWindow
import org.jetbrains.jewel.intui.window.styling.dark
import org.jetbrains.jewel.intui.window.styling.lightWithLightHeader
import org.jetbrains.jewel.ui.ComponentStyling
import org.jetbrains.jewel.window.styling.TitleBarStyle
import org.jetbrains.skiko.SystemTheme
import org.jetbrains.skiko.currentSystemTheme

/**
 * The colors of the design (its CSS variables, `--bg`, `--panel`…), next to Jewel's: the panels, the lines, the stage of the viewer, the notes.
 */
@Immutable
internal data class KaidColors(
    val background: Color,
    val panel: Color,
    val separator: Color,
    val line: Color,
    val hover: Color,
    val chip: Color,
    val control: Color,
    val text: Color,
    val muted: Color,
    val faint: Color,
    val selection: Color,
    val link: Color,
    val field: Color,
    val stage: Color,
    val ok: Color,
    val error: Color,
    val errorBackground: Color,
    val warning: Color,
    val warningBackground: Color,
) {
    /** The accent: the focused field, the selected item's border, the primary button. */
    val accent: Color get() = Accent

    companion object {
        val Accent = Color(0xFF3574F0)

        /** The film strip is dark in both themes, as film is. */

        /** The badge of an image's number, on the image. */
        val Badge = Color(0xBF0F1014)

        val Dark = KaidColors(
            background = Color(0xFF1E1F22),
            panel = Color(0xFF2B2D30),
            separator = Color(0xFF1E1F22),
            line = Color(0xFF393B40),
            hover = Color(0xFF393B40),
            chip = Color(0xFF43454A),
            control = Color(0xFF4E5157),
            text = Color(0xFFDFE1E5),
            muted = Color(0xFF9DA0A8),
            faint = Color(0xFF868A91),
            selection = Color(0xFF2E436E),
            link = Color(0xFF548AF7),
            field = Color(0xFF2B2D30),
            stage = Color(0xFF17181A),
            ok = Color(0xFF5FB865),
            error = Color(0xFFF0707A),
            errorBackground = Color(0xFF3A2528),
            warning = Color(0xFFE5B64A),
            warningBackground = Color(0xFF38301D),
        )

        val Light = KaidColors(
            background = Color(0xFFFFFFFF),
            panel = Color(0xFFF7F8FA),
            separator = Color(0xFFEBECF0),
            line = Color(0xFFEBECF0),
            hover = Color(0xFFDFE1E5),
            chip = Color(0xFFEBECF0),
            control = Color(0xFFC9CCD6),
            text = Color(0xFF1E1F22),
            muted = Color(0xFF6C707E),
            faint = Color(0xFF6C707E),
            selection = Color(0xFFD4E2FF),
            link = Color(0xFF2F64D6),
            field = Color(0xFFFFFFFF),
            stage = Color(0xFFE9EAEE),
            ok = Color(0xFF1E7A34),
            error = Color(0xFFC4252F),
            errorBackground = Color(0xFFFCEBEC),
            warning = Color(0xFF8A5A00),
            warningBackground = Color(0xFFFFF4D6),
        )
    }
}

internal val LocalKaidColors = staticCompositionLocalOf { KaidColors.Dark }

/** The design's colors of the theme around. */
internal object Kaid {
    val colors: KaidColors
        @Composable get() = LocalKaidColors.current
}

/**
 * Jewel's Int UI theme, light or dark, with the colors of the design next to it. The title bar's style is Jewel's, which the decorated window reads:
 * the light one has a light header, as the design draws it.
 */
@Composable
internal fun KaidTheme(dark: Boolean, content: @Composable () -> Unit) {
    IntUiTheme(
        theme = if (dark) JewelTheme.darkThemeDefinition() else JewelTheme.lightThemeDefinition(),
        styling = ComponentStyling.default().decoratedWindow(titleBarStyle = if (dark) TitleBarStyle.dark() else TitleBarStyle.lightWithLightHeader()),
    ) {
        CompositionLocalProvider(LocalKaidColors provides if (dark) KaidColors.Dark else KaidColors.Light, content = content)
    }
}

/**
 * Whether the system is dark now, read before the first window is drawn. On Linux, the settings portal says it (Skiko reads nothing there), asked
 * for 2 s at most (KaSH's `readSystemDarkAtStart`).
 */
internal fun readSystemDarkAtStart(): Boolean {
    if (onLinux) runBlocking { withTimeoutOrNull(2_000) { portalDarkAppearance().firstOrNull() } }?.let { return it }
    return readSystemDark()
}

/** What Skiko says of the system's theme: macOS' and Windows' (dark when it cannot be read). */
private fun readSystemDark(): Boolean = try {
    currentSystemTheme == SystemTheme.DARK
} catch (_: Throwable) {
    true
}

private val onLinux = System.getProperty("os.name").startsWith("Linux")

/**
 * Whether the system is dark, read again every second while [follow] is true. Compose's `isSystemInDarkTheme()` reads it only inside a window, and
 * the theme is decided outside the windows. On Linux, the settings portal says each change, and the theme is read every second only without it.
 */
@Composable
internal fun rememberSystemDark(follow: Boolean, initial: Boolean): State<Boolean> = produceState(initial, follow) {
    if (!follow) return@produceState
    if (onLinux) {
        var said = false
        withContext(Dispatchers.IO) { portalDarkAppearance().collect { said = true; value = it } }
        if (said) return@produceState
    }
    while (true) {
        value = withContext(Dispatchers.IO) { readSystemDark() }
        delay(1_000)
    }
}
