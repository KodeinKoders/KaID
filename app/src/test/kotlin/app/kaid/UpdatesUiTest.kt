@file:OptIn(ExperimentalTestApi::class)

package app.kaid

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import app.kaid.core.AppVersion
import app.kaid.core.ManagedUpdates
import app.kaid.core.Settings
import app.kaid.core.UpdateAction
import app.kaid.core.UpdateCheck
import app.kaid.core.UpdateFailure
import app.kaid.core.UpdateManifest
import app.kaid.core.UpdateState
import app.kaid.core.UpdateUnavailable
import app.kaid.core.updatePolicy
import app.kaid.ui.English
import app.kaid.ui.French
import app.kaid.ui.Kaid
import app.kaid.ui.KaidTheme
import app.kaid.ui.LocalStrings
import app.kaid.ui.Strings
import app.kaid.update.UpdateButton
import app.kaid.update.UpdateControls
import app.kaid.update.UpdatesSection
import app.kaid.update.updateStatus
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.net.URI
import java.time.Instant
import java.time.ZoneOffset
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** The updates as the windows show them, as KaSH's test: the status in both languages, the settings' section, the title bar's button. */
class UpdatesUiTest {
    private val v = AppVersion.parse("1.0.42")!!
    private val notes = URI("https://github.com/KodeinKoders/KaID/releases/tag/v1.0.42")
    private val manifest = UpdateManifest(v, URI("https://github.com/KodeinKoders/KaID/releases/download/v1.0.42/KaID-1.0.42.dmg"), 1, "a".repeat(64), notes)

    private fun controls(
        state: UpdateState,
        managed: ManagedUpdates = ManagedUpdates.NONE,
        onCheck: () -> Unit = {},
        onDownload: () -> Unit = {},
        onRestart: () -> Unit = {},
        onOpen: (URI) -> Unit = {},
    ) = UpdateControls("1.0.41", MutableStateFlow(state), { updatePolicy(Settings(), managed) }, onCheck, onDownload, onRestart, onOpen)

    @Test
    fun theStatusIsSaidInKaidsLanguage() {
        val zone = ZoneOffset.UTC
        val now = Instant.parse("2026-12-03T15:00:00Z")
        val checked = UpdateState.UpToDate(Instant.parse("2026-12-03T14:05:00Z"))
        assertEquals("KaID is up to date (checked today at 14:05).", updateStatus(English, checked, UpdateAction.INSTALL_ON_QUIT, zone, now))
        assertEquals("KaID est à jour (vérifié aujourd'hui à 14:05).", updateStatus(French, checked, UpdateAction.INSTALL_ON_QUIT, zone, now))
        assertEquals(
            "KaID est à jour (vérifié le 2026-12-01 à 09:30).",
            updateStatus(French, UpdateState.UpToDate(Instant.parse("2026-12-01T09:30:00Z")), UpdateAction.INSTALL_ON_QUIT, zone, now),
        )
        assertEquals(
            "KaID 1.0.42 est prêt : il sera installé quand vous quitterez KaID, ou redémarrez maintenant.",
            updateStatus(French, UpdateState.Ready(v, notes), UpdateAction.INSTALL_ON_QUIT),
        )
        assertEquals("KaID 1.0.42 is ready: restart KaID to install it.", updateStatus(English, UpdateState.Ready(v, notes), UpdateAction.DOWNLOAD))
        assertEquals(
            "La mise à jour a échoué : le serveur des mises à jour est injoignable.",
            updateStatus(French, UpdateState.Failed(UpdateFailure.Unreachable), UpdateAction.DOWNLOAD),
        )
        assertEquals(
            "The update failed: the new version was refused (the disk image is not signed by Kodein).",
            updateStatus(English, UpdateState.Failed(UpdateFailure.Refused("the disk image is not signed by Kodein")), UpdateAction.DOWNLOAD),
        )
    }

    @Test
    fun aVersionThatWasFoundIsDownloadedWhenAsked() = runComposeUiTest {
        var downloads = 0
        var opened: URI? = null
        val updates = controls(UpdateState.Available(manifest), onDownload = { downloads++ }, onOpen = { opened = it })
        setContent { KaidTheme(false) { Column { UpdatesSection(Settings(updateAction = UpdateAction.NOTIFY), updates) {} } } }

        onNodeWithText("KaID 1.0.42 est disponible.").assertExists()
        // The button, before the choice of the same name ("Quand une mise à jour est trouvée").
        onAllNodes(hasText("Télécharger") and hasClickAction())[0].performClick()
        assertEquals(1, downloads)
        onNodeWithText("Notes de version").performClick()
        assertEquals(notes, opened)
    }

    @Test
    fun aVersionThatIsReadyIsInstalledByARestartFromTheSettingsOrTheTitleBar() = runComposeUiTest {
        var restarts = 0
        val updates = controls(UpdateState.Ready(v, notes), onRestart = { restarts++ })
        setContent { KaidTheme(false) { Column { UpdateButton(updates); UpdatesSection(Settings(), updates) {} } } }

        onAllNodesWithText("Redémarrer pour mettre à jour").assertCountEquals(2)
        onAllNodesWithText("Redémarrer pour mettre à jour")[0].performClick()
        onAllNodesWithText("Redémarrer pour mettre à jour")[1].performClick()
        assertEquals(2, restarts)
    }

    @Test
    fun theTitleBarShowsNothingWhenThereIsNoNewVersion() = runComposeUiTest {
        setContent { KaidTheme(false) { UpdateButton(controls(UpdateState.UpToDate(Instant.now()))) } }
        onAllNodesWithText("Redémarrer pour mettre à jour").assertCountEquals(0)
        onAllNodesWithText("Télécharger").assertCountEquals(0)
    }

    @Test
    fun theFrequencyAndTheActionAreKeptInTheSettings() = runComposeUiTest {
        var settings by mutableStateOf(Settings())
        setContent { KaidTheme(false) { Column { UpdatesSection(settings, controls(UpdateState.Idle)) { change -> settings = change(settings) } } } }

        onNodeWithText("Toutes les semaines").performClick()
        onNodeWithText("Prévenir").performClick()
        assertEquals(UpdateCheck.WEEKLY, settings.updateCheck)
        assertEquals(UpdateAction.NOTIFY, settings.updateAction)
    }

    @Test
    fun whatTheOrganizationImposesIsShownAndCannotBeChanged() = runComposeUiTest {
        var settings by mutableStateOf(Settings())
        val updates = controls(UpdateState.Idle, ManagedUpdates(check = UpdateCheck.WEEKLY, action = UpdateAction.NOTIFY))
        setContent { KaidTheme(false) { Column { UpdatesSection(settings, updates) { change -> settings = change(settings) } } } }

        onAllNodesWithText("Défini par votre organisation.").assertCountEquals(2)
        onNode(hasText("Toutes les semaines") and hasClickAction()).assertIsNotEnabled()
        onNode(hasText("Prévenir") and hasClickAction()).assertIsNotEnabled()
        onNodeWithText("Rechercher maintenant").assertIsEnabled()
    }

    @Test
    fun aKaidThatDoesNotUpdateItselfSaysWhereToDownloadIt() = runComposeUiTest {
        val releases = URI("https://github.com/KodeinKoders/KaID/releases/latest")
        var opened: URI? = null
        val updates = controls(UpdateState.Unavailable(UpdateUnavailable.TRANSLOCATED, releases), onOpen = { opened = it })
        setContent { KaidTheme(false) { Column { UpdatesSection(Settings(), updates) {} } } }

        onNodeWithText("Déplacez KaID dans le dossier Applications pour recevoir les mises à jour.").assertExists()
        onNodeWithText("Rechercher maintenant").assertIsNotEnabled()
        onNodeWithText("Page des versions").performClick()
        assertEquals(releases, opened)
    }

    @Test
    fun theSectionIsDrawnInBothLanguagesAndThemes() {
        val states = mapOf("available" to UpdateState.Available(manifest), "ready" to UpdateState.Ready(v, notes))
        for ((name, state) in states) for ((language, strings) in listOf<Pair<String, Strings>>("en" to English, "fr" to French)) for (dark in listOf(false, true)) {
            runComposeUiTest {
                setContent {
                    CompositionLocalProvider(LocalStrings provides strings) {
                        KaidTheme(dark) {
                            // At the width of the settings' page.
                            Column(Modifier.width(720.dp).background(Kaid.colors.background).padding(32.dp)) {
                                UpdateButton(controls(state))
                                UpdatesSection(Settings(), controls(state)) {}
                            }
                        }
                    }
                }
                // To look at: build/renders/settings-updates-<state>-<language>-<theme>.png.
                File("build/renders").mkdirs()
                val file = File("build/renders/settings-updates-$name-$language-${if (dark) "dark" else "light"}.png")
                ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", file)
            }
        }
    }
}
