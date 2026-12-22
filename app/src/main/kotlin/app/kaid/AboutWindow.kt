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
import androidx.compose.ui.window.rememberWindowState
import app.kaid.project.browse
import app.kaid.ui.Kaid
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.window.DecoratedWindow
import org.jetbrains.jewel.window.TitleBar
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

/** The About window: the logo, the name, the version, the commit and its date, and who made it, with love. Escape or ⌘W closes it. */
@Composable
internal fun AboutWindow(onClose: () -> Unit) {
    val s = strings
    val state = rememberWindowState(position = WindowPosition(Alignment.Center), size = DpSize(360.dp, 400.dp))
    DecoratedWindow(
        onCloseRequest = onClose,
        title = s.about,
        icon = remember { AppIcon.painter() },
        state = state,
        resizable = false,
        onPreviewKeyEvent = { event ->
            val close = event.type == KeyEventType.KeyDown && (event.key == Key.Escape || event.isMetaPressed && event.key == Key.W)
            if (close) onClose()
            close
        },
    ) {
        TitleBar { Text(s.about, fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.CenterHorizontally)) }
        AboutContent()
    }
}

/** What the About window shows under its title bar. */
@Composable
internal fun AboutContent() {
    val colors = Kaid.colors
    val s = strings
    val logo = remember { AppIcon.painter() }
    Column(
        Modifier.fillMaxSize().background(colors.panel).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (logo != null) Image(logo, "KaID", Modifier.size(120.dp))
        Spacer(Modifier.height(12.dp))
        Text(APP_NAME, color = colors.text, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(s.welcomeSubtitle, color = colors.muted, fontSize = 12.sp)
        // An empty line between what KaID is and its version.
        Spacer(Modifier.height(22.dp))
        Text(s.versionText(BuildConfig.VERSION, BuildConfig.GIT_COMMIT), color = colors.muted, fontSize = 13.sp)
        commitDateText(s)?.let { committed ->
            Spacer(Modifier.height(2.dp))
            Text(committed, color = colors.muted, fontSize = 13.sp)
        }
        Spacer(Modifier.height(20.dp))
        Text(
            buildAnnotatedString {
                append(s.madeBy)
                withLink(LinkAnnotation.Clickable("kodein", TextLinkStyles(SpanStyle(color = colors.link, textDecoration = TextDecoration.Underline))) {
                    browse(KODEIN_KODERS_URL)
                }) { append("Kodein Koders") }
            },
            color = colors.text,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
    }
}
