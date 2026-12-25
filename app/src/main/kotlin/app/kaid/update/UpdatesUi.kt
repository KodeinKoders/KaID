package app.kaid.update

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kaid.core.Settings
import app.kaid.core.UpdateAction
import app.kaid.core.UpdateCheck
import app.kaid.core.UpdateState
import app.kaid.core.UpdateUnavailable
import app.kaid.ui.ChoiceRow
import app.kaid.ui.Icon
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.Tooltip

/**
 * The button of the title bar when there is a new version of KaID, as KaSH's: found and only said (Prévenir), downloaded when it is clicked; ready,
 * installed by a restart. Nothing otherwise.
 */
@Composable
internal fun UpdateButton(updates: UpdateControls) {
    val s = strings
    when (val state = updates.state.collectAsState().value) {
        is UpdateState.Available -> UpdatePill(s.downloadKaid(state.manifest.version.toString()), s.downloadNow, updates.onDownload)
        is UpdateState.Ready -> UpdatePill(s.restartToInstall(state.version.toString()), s.restartToUpdate, updates.onRestart)
        else -> Unit
    }
}

@Composable
private fun UpdatePill(description: String, label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(4.dp)
    Tooltip({ Text(description) }) {
        Row(
            Modifier.heightIn(min = 24.dp)
                .background(Kaid.colors.accent, shape)
                .clickable(onClick = onClick)
                .semantics {
                    contentDescription = description
                    role = Role.Button
                }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Export, Color.White, 12.dp)
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/**
 * The settings' Mises à jour, as KaSH's: the version that runs, where its updates are (with what can be done at once: look now, download what was
 * found, restart on what is ready, read its notes), how often they are looked for and what is done with what is found. What the organization
 * imposes is shown and greyed.
 */
@Composable
internal fun UpdatesSection(settings: Settings, updates: UpdateControls, onChange: ((Settings) -> Settings) -> Unit) {
    val colors = Kaid.colors
    val s = strings
    val state = updates.state.collectAsState().value
    // The managed preferences are read again for a new state or new settings, not at every frame.
    val policy = remember(settings, state) { updates.policy() }
    val unavailable = state as? UpdateState.Unavailable
    val off = unavailable?.reason == UpdateUnavailable.DISABLED_BY_ADMIN
    val check = if (policy.checkManaged) policy.check else settings.updateCheck
    val action = if (policy.actionManaged) policy.action else settings.updateAction
    Text(updateStatus(s, state, action), color = colors.text)
    val canLook = unavailable == null || unavailable.reason != UpdateUnavailable.NOT_PACKAGED && !off
    val notes = when (state) {
        is UpdateState.Available -> state.manifest.notes
        is UpdateState.Ready -> state.notes
        is UpdateState.Unavailable -> state.releases
        else -> null
    }
    // No row when it would be empty (a KaID that is not installed).
    if (canLook || notes != null || state is UpdateState.Available || state is UpdateState.Ready) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        when (state) {
            is UpdateState.Available -> KaidButton(s.downloadNow, onClick = updates.onDownload, primary = true, height = 30.dp)
            is UpdateState.Ready -> KaidButton(s.restartToUpdate, onClick = updates.onRestart, primary = true, height = 30.dp)
            else -> Unit
        }
        if (canLook) KaidButton(s.checkNow, onClick = updates.onCheck, enabled = canCheck(state), height = 30.dp)
        notes?.let { uri -> KaidButton(if (state is UpdateState.Unavailable) s.releasesPage else s.releaseNotes, onClick = { updates.onOpen(uri) }, height = 30.dp) }
    }
    Spacer(Modifier.height(6.dp))
    Text(s.checkForUpdates, fontWeight = FontWeight.SemiBold, color = colors.text, fontSize = 12.sp)
    ChoiceRow(
        UpdateCheck.entries, check, { v -> onChange { it.copy(updateCheck = v) } },
        label = { it.label(s) }, height = 30.dp, minWidth = 90.dp,
        disabled = if (policy.checkManaged || off) UpdateCheck.entries.toSet() else emptySet(),
    )
    Text(if (policy.checkManaged) s.setByOrganization else s.updateCheckHint, color = colors.muted, fontSize = 12.sp)
    Spacer(Modifier.height(6.dp))
    Text(s.whenUpdateFound, fontWeight = FontWeight.SemiBold, color = colors.text, fontSize = 12.sp)
    ChoiceRow(
        UpdateAction.entries, action, { v -> onChange { it.copy(updateAction = v) } },
        label = { it.label(s) }, height = 30.dp, minWidth = 90.dp,
        disabled = if (policy.actionManaged || off) UpdateAction.entries.toSet() else emptySet(),
    )
    Text(if (policy.actionManaged) s.setByOrganization else s.updateActionHint, color = colors.muted, fontSize = 12.sp)
}

/** What the About window says of the updates, as KaSH's: where they are, and a link that looks now. Nothing for a KaID that is not installed. */
@Composable
internal fun AboutUpdates(updates: UpdateControls) {
    val colors = Kaid.colors
    val s = strings
    val state = updates.state.collectAsState().value
    if ((state as? UpdateState.Unavailable)?.reason == UpdateUnavailable.NOT_PACKAGED) return
    val action = remember(state) { updates.policy().action }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(10.dp))
        Text(updateStatus(s, state, action), color = colors.muted, fontSize = 12.sp, textAlign = TextAlign.Center)
        if (canCheck(state)) {
            Text(
                s.checkForUpdates, color = colors.link, fontSize = 12.sp, textAlign = TextAlign.Center,
                modifier = Modifier.clickable(onClick = updates.onCheck),
            )
        }
    }
}
