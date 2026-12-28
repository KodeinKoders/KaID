package app.kaid

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.DialogWindowScope
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberDialogState
import app.kaid.ui.Kaid
import app.kaid.ui.Strings
import app.kaid.ui.strings
import app.kaid.update.InstallControls
import app.kaid.update.InstallFailureReason
import app.kaid.update.LinuxInstallPlace
import app.kaid.update.displayPath
import org.jetbrains.jewel.ui.component.DefaultButton
import org.jetbrains.jewel.ui.component.OutlinedButton
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.VerticallyScrollableContainer
import androidx.compose.ui.window.DialogModalityType

/**
 * The installation on Linux as the windows see it (KaSH's): its [controls], and the questions that install or uninstall the copy that runs, asked in
 * dialogs of their own ([InstallDialog], [UninstallDialog]). Nothing on the other systems, nor for a copy that runs from Gradle.
 */
internal class InstallUi(val controls: InstallControls, val askInstall: () -> Unit, val askUninstall: () -> Unit) {
    companion object {
        val NONE = InstallUi(InstallControls.NONE, {}, {})
    }
}

/** What the settings show of the installation (Mises à jour), given to every window. */
internal val LocalInstall = staticCompositionLocalOf { InstallUi.NONE }

/** Why the installation or the uninstallation failed, in a sentence of [strings]. */
internal fun installFailureText(strings: Strings, reason: InstallFailureReason, uninstalling: Boolean = false): String = when (reason) {
    is InstallFailureReason.NotKaid -> strings.installNotKaid(displayPath(reason.path))
    is InstallFailureReason.Running -> if (uninstalling) strings.uninstallRunning(displayPath(reason.path)) else strings.installRunning(displayPath(reason.path))
    is InstallFailureReason.CopyFailed -> strings.installCopyFailed(displayPath(reason.path), reason.detail)
}

/**
 * The question that a copy that is not installed asks (at its start, as KaTTY's, or from Settings): install it, or replace the copy that is
 * installed. Its answer copies it, which the dialog says until KaID quits to open the installed one, or says why it could not.
 */
@Composable
internal fun InstallDialog(controls: InstallControls, onDismiss: () -> Unit) {
    val s = strings
    val status = controls.status.collectAsState().value
    val place = status.place as? LinuxInstallPlace.NotInstalled ?: return
    // A failure of an earlier answer is Settings' to say: this dialog says the one of its own.
    var answered by remember { mutableStateOf(false) }
    val app = displayPath(controls.app)
    val failure = status.failure.takeIf { answered }
    when {
        status.working || status.installed -> MessageDialog(s.installingTitle, s.installingBody(app), onDismiss = {}) {}
        failure != null -> MessageDialog(s.installFailedTitle, installFailureText(s, failure), onDismiss) {
            DefaultButton(onClick = onDismiss) { Text(s.ok) }
        }
        else -> {
            val replacing = place.installed != null
            val title = if (replacing) s.replaceTitle else s.installTitle
            val body = if (replacing) {
                s.replaceBody(place.installed?.version?.toString(), place.running.version?.toString(), app)
            } else {
                s.installBody(displayPath(place.running.folder), app)
            }
            MessageDialog(title, body, onDismiss) {
                OutlinedButton(onClick = onDismiss) { Text(s.notNow) }
                DefaultButton(onClick = { answered = true; controls.onInstall() }) { Text(if (replacing) s.replace else s.install) }
            }
        }
    }
}

/** The confirmation of uninstalling the installed copy, which quits KaID; or why it cannot be (another KaID runs from it). */
@Composable
internal fun UninstallDialog(controls: InstallControls, onDismiss: () -> Unit) {
    val s = strings
    val status = controls.status.collectAsState().value
    if (status.place !is LinuxInstallPlace.Installed) return
    var answered by remember { mutableStateOf(false) }
    val failure = status.failure.takeIf { answered }
    if (failure != null) {
        MessageDialog(s.uninstallTitle, installFailureText(s, failure, uninstalling = true), onDismiss) {
            DefaultButton(onClick = onDismiss) { Text(s.ok) }
        }
        return
    }
    MessageDialog(s.uninstallTitle, s.uninstallBody(displayPath(controls.app), controls.data?.let(::displayPath)), onDismiss) {
        OutlinedButton(onClick = onDismiss) { Text(s.cancel) }
        DefaultButton(onClick = { answered = true; controls.onUninstall() }) { Text(s.uninstallConfirm) }
    }
}

/**
 * The settings' Installation, at the top of Mises à jour on Linux: where the copy that runs is installed, with the button that uninstalls it; or that
 * it is not, with the one that installs it (or replaces the copy that is installed). Nothing on the other systems, nor for a copy that runs from
 * Gradle.
 */
@Composable
internal fun InstallationSection(install: InstallUi) {
    val s = strings
    val status = install.controls.status.collectAsState().value
    val place = status.place
    if (place == LinuxInstallPlace.None) return
    val app = displayPath(install.controls.app)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(s.installation, fontWeight = FontWeight.Medium, color = Kaid.colors.text)
        val text = when {
            status.working || status.installed -> s.installingBody(app)
            place is LinuxInstallPlace.Installed -> s.installedIn(app)
            place is LinuxInstallPlace.NotInstalled -> s.notInstalled(displayPath(place.running.folder))
            else -> ""
        }
        Text(text, color = Kaid.colors.muted)
        status.failure?.let { Text(installFailureText(s, it, uninstalling = place is LinuxInstallPlace.Installed), color = Kaid.colors.error) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            when (place) {
                is LinuxInstallPlace.Installed -> OutlinedButton(onClick = install.askUninstall) { Text(s.uninstallKaid) }
                is LinuxInstallPlace.NotInstalled -> if (!status.installed) {
                    DefaultButton(onClick = install.askInstall, enabled = !status.working) { Text(if (place.installed == null) s.installKaid else s.replaceKaid) }
                }
                LinuxInstallPlace.None -> Unit
            }
        }
        if (place is LinuxInstallPlace.NotInstalled && place.installed != null) {
            Text(s.replaceBody(place.installed.version?.toString(), place.running.version?.toString(), app), color = Kaid.colors.muted, fontSize = 12.sp)
        }
    }
}

/** The size of a message's dialog. */
private val MESSAGE_DIALOG_SIZE = DpSize(460.dp, 240.dp)

/**
 * A question or a message in a dialog of its own, modal for the whole application as the About window is (KaSH's `MessageDialog`): its [title],
 * its [body], which scrolls when it is long, and its [buttons] at the bottom. The window's close button dismisses it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun MessageDialog(title: String, body: String, onDismiss: () -> Unit, buttons: @Composable () -> Unit) {
    DialogWindow(
        onCloseRequest = onDismiss,
        state = rememberDialogState(position = WindowPosition(Alignment.Center), size = MESSAGE_DIALOG_SIZE),
        title = title,
        icon = remember { AppIcon.painter() },
        resizable = false,
        modalityType = DialogModalityType.ApplicationModal,
    ) { MessageContent(title, body, buttons) }
}

@Composable
private fun DialogWindowScope.MessageContent(title: String, body: String, buttons: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Kaid.colors.panel).padding(20.dp)) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Kaid.colors.text)
            VerticallyScrollableContainer(scrollState = rememberScrollState(), modifier = Modifier.weight(1f).fillMaxWidth()) {
                Text(body, color = Kaid.colors.muted)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { buttons() }
        }
    }
}
