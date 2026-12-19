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
import app.kaid.ui.Link
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.window.DecoratedWindow
import org.jetbrains.jewel.window.TitleBar

/** The About window: the logo, the name, the version and the commit, and who made it. Escape or ⌘W closes it. */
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
        Spacer(Modifier.height(6.dp))
        Text(s.versionText(BuildConfig.VERSION, BuildConfig.GIT_COMMIT), color = colors.muted, fontSize = 13.sp)
        Spacer(Modifier.height(20.dp))
        Link("Kodein Koders", onClick = { browse("https://kodein.net") })
    }
}
