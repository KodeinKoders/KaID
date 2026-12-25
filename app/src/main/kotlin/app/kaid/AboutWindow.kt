package app.kaid

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberDialogState
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.DialogModalityType
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.style.TextOverflow
import app.kaid.ui.KaidColors
import app.kaid.ui.Kaid
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import app.kaid.ui.Strings
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** Where the credits of the About window link to, as KaSH's and KaTTY's do. */
internal const val KODEIN_KODERS_URL = "https://kodein-koders.com"

/**
 * What the About window says of when the commit it was built from was made (see `buildConfig` in `app/build.gradle.kts`), in the user's time zone,
 * written the same in every language (`2026-11-03 19:43`); `null` when the date cannot be read, and it is not shown.
 */
internal fun commitDateText(strings: Strings, date: String = BuildConfig.GIT_COMMIT_DATE, zone: ZoneId = ZoneId.systemDefault()): String? = try {
    strings.committed(COMMIT_DATE_FORMAT.format(OffsetDateTime.parse(date).atZoneSameInstant(zone)))
} catch (e: DateTimeParseException) {
    null
}

private val COMMIT_DATE_FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")

/**
 * The About window: the logo, the name and what it stands for, the version, the commit and its date, and who made it, with love and a link. A
 * dialog that is modal for the whole application, as KaSH's and KaTTY's: no other window of KaID takes a click or a key while it is open. It is
 * closed with its button, Escape or ⌘W, and keeps nothing.
 *
 * It is not a `DecoratedWindow` of Jewel, which is a frame, and a frame cannot be modal: its title bar is the system's. On macOS that bar is
 * transparent, with the content under it, as macOS's own About panels are, in the appearance of KaID's theme.
 */
// The modality of a dialog is experimental in Compose.
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun AboutWindow(updates: app.kaid.update.UpdateControls, onClose: () -> Unit) {
    val state = rememberDialogState(position = WindowPosition(Alignment.Center), size = DpSize(ABOUT_SIZE.width, ABOUT_SIZE.height + TITLE_BAR_HEIGHT))
    val dark = Kaid.colors == KaidColors.Dark
    DialogWindow(
        onCloseRequest = onClose,
        state = state,
        title = strings.about,
        icon = remember { AppIcon.painter() },
        resizable = false,
        modalityType = DialogModalityType.ApplicationModal,
        onPreviewKeyEvent = { event ->
            val close = event.type == KeyEventType.KeyDown && (event.key == Key.Escape || event.isMetaPressed && event.key == Key.W)
            if (close) onClose()
            close
        },
    ) {
        if (MAC) {
            // The JetBrains Runtime reads these properties of the root pane when they change, so they apply to the dialog that is already shown.
            LaunchedEffect(dark) {
                window.rootPane.putClientProperty("apple.awt.fullWindowContent", true)
                window.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
                window.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
                window.rootPane.putClientProperty("apple.awt.windowAppearance", if (dark) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua")
            }
        }
        AboutContent(updates = updates)
    }
}

private val MAC = System.getProperty("os.name").startsWith("Mac")

/** The size of what the About window shows under its title bar. */
internal val ABOUT_SIZE = DpSize(360.dp, 412.dp)

/** What [APP_NAME] stands for: its capitals are its letters. A name, the same in every language. */
internal const val APP_NAME_MEANING = "Kodein agentic Image Development"

// The height of a title bar of the system, at most: the content is centered in what is left.
private val TITLE_BAR_HEIGHT = 40.dp

/**
 * What the About window shows, apart from the window; [branch] is the one it was built on, said when it is not main (which is what is distributed),
 * as KaSH and KaTTY do.
 */
@Composable
internal fun AboutContent(
    modifier: Modifier = Modifier,
    branch: String = BuildConfig.GIT_BRANCH,
    updates: app.kaid.update.UpdateControls = app.kaid.update.UpdateControls.NONE,
) {
    val colors = Kaid.colors
    val s = strings
    val logo = remember { AppIcon.painter() }
    Column(
        modifier.fillMaxSize().background(colors.panel).padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (logo != null) Image(logo, contentDescription = s.logo(APP_NAME), modifier = Modifier.size(120.dp))
        Spacer(Modifier.height(12.dp))
        Text(APP_NAME, color = colors.text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        // What the name stands for: its capitals are its letters.
        Text(APP_NAME_MEANING, color = colors.text, fontSize = 14.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(s.versionText(BuildConfig.VERSION, BuildConfig.GIT_COMMIT), color = colors.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        if (branch.isNotEmpty() && branch != "main") {
            Spacer(Modifier.height(2.dp))
            // A branch can have a name of any length: it does not push what follows out of the window.
            Text(s.branch(branch), color = colors.muted, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        commitDateText(s)?.let { committed ->
            Spacer(Modifier.height(2.dp))
            Text(committed, color = colors.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        app.kaid.update.AboutUpdates(updates)
        Spacer(Modifier.height(20.dp))
        Text(
            buildAnnotatedString {
                append(s.madeBy)
                withLink(LinkAnnotation.Url(KODEIN_KODERS_URL, TextLinkStyles(SpanStyle(color = colors.link, textDecoration = TextDecoration.Underline)))) {
                    append("Kodein Koders")
                }
            },
            color = colors.text,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
    }
}
