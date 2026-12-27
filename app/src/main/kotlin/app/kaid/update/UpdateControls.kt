package app.kaid.update

import app.kaid.core.AppVersion
import app.kaid.core.ManagedUpdates
import app.kaid.core.Settings
import app.kaid.core.UpdateAction
import app.kaid.core.UpdateCheck
import app.kaid.core.UpdateFailure
import app.kaid.core.UpdatePolicy
import app.kaid.core.UpdateState
import app.kaid.core.UpdateUnavailable
import app.kaid.core.updatePolicy
import app.kaid.ui.Strings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.URI
import java.time.Instant
import java.time.ZoneId

/**
 * What the windows show of the updates and what they can do with them: the state of the [Updater], its policy (read when it is shown: the
 * managed preferences are read each time), and the actions of the title bar, Settings and the About window.
 */
internal class UpdateControls(
    val current: String,
    val state: StateFlow<UpdateState>,
    val policy: () -> UpdatePolicy,
    val onCheck: () -> Unit,
    val onDownload: () -> Unit,
    val onRestart: () -> Unit,
    val onOpen: (URI) -> Unit,
) {
    companion object {
        /** What a test and an application that runs from Gradle have: nothing to update. */
        val NONE = UpdateControls(
            current = "",
            state = MutableStateFlow(UpdateState.Unavailable(UpdateUnavailable.NOT_PACKAGED)),
            policy = { updatePolicy(Settings(), ManagedUpdates.NONE) },
            onCheck = {}, onDownload = {}, onRestart = {}, onOpen = {},
        )
    }
}

/** Whether a look can be asked for in [state]: not while one runs, nor when the application cannot be updated. */
internal fun canCheck(state: UpdateState): Boolean =
    state !is UpdateState.Checking && state !is UpdateState.Downloading && state !is UpdateState.Unavailable

/** The version that the title bar offers to download or to install, `null` when there is none. */
internal fun offeredVersion(state: UpdateState): AppVersion? = when (state) {
    is UpdateState.Available -> state.manifest.version
    is UpdateState.Ready -> state.version
    else -> null
}

/** What the settings and the About window say of [state], in a sentence of [strings]. */
internal fun updateStatus(
    strings: Strings,
    state: UpdateState,
    action: UpdateAction,
    zone: ZoneId = ZoneId.systemDefault(),
    now: Instant = Instant.now(),
): String = when (state) {
    UpdateState.Idle -> strings.updatesNotChecked
    UpdateState.Checking -> strings.checkingForUpdates
    is UpdateState.UpToDate -> strings.upToDate(checkedAt(strings, state.checkedAt, zone, now))
    is UpdateState.Available -> strings.updateAvailable(state.manifest.version.toString())
    is UpdateState.Downloading -> strings.downloadingUpdate(state.version.toString(), (state.fraction * 100).toInt())
    is UpdateState.Ready ->
        if (action == UpdateAction.INSTALL_ON_QUIT) strings.updateReadyOnQuit(state.version.toString())
        else strings.updateReady(state.version.toString())
    is UpdateState.Failed -> strings.updateFailed(failureText(strings, state.reason))
    is UpdateState.Unavailable -> when (state.reason) {
        UpdateUnavailable.NOT_PACKAGED -> strings.updatesNotPackaged
        UpdateUnavailable.TRANSLOCATED -> strings.updatesTranslocated
        UpdateUnavailable.READ_ONLY -> strings.updatesReadOnly
        UpdateUnavailable.DISABLED_BY_ADMIN -> strings.updatesDisabled
    }
}

/** When the last look was, in words of [strings]: today at a time, or on a day at a time. */
private fun checkedAt(strings: Strings, at: Instant, zone: ZoneId, now: Instant): String {
    val time = at.atZone(zone)
    val hour = time.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
    return if (time.toLocalDate() == now.atZone(zone).toLocalDate()) strings.checkedToday(hour)
    else strings.checkedOn(time.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE), hour)
}

/** Why an update failed, in words of [strings]. */
internal fun failureText(strings: Strings, failure: UpdateFailure): String = when (failure) {
    UpdateFailure.Unreachable -> strings.updateUnreachable
    is UpdateFailure.InstallFailed -> strings.updateInstallFailed(failure.version?.toString(), failure.code, failure.log)
    is UpdateFailure.InvalidManifest -> strings.updateInvalidManifest(failure.detail)
    is UpdateFailure.Refused -> strings.updateRefused(failure.detail)
    is UpdateFailure.Download -> strings.updateDownloadFailed(failure.detail)
    is UpdateFailure.Other -> strings.updateOtherFailure(failure.detail)
    is UpdateFailure.NotInstalled -> strings.updateNotInstalled(failure.version.toString())
}

/** The short labels of the choices, as Settings shows them. */
internal fun UpdateCheck.label(strings: Strings): String = when (this) {
    UpdateCheck.HOURLY -> strings.hourly
    UpdateCheck.DAILY -> strings.daily
    UpdateCheck.WEEKLY -> strings.weekly
    UpdateCheck.MANUALLY -> strings.manually
}

internal fun UpdateAction.label(strings: Strings): String = when (this) {
    UpdateAction.NOTIFY -> strings.notifyUpdate
    UpdateAction.DOWNLOAD -> strings.downloadUpdate
    UpdateAction.INSTALL_ON_QUIT -> strings.installOnQuit
}
