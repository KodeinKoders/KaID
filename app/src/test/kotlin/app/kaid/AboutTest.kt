package app.kaid

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import app.kaid.ui.English
import app.kaid.ui.French
import app.kaid.ui.KaidTheme
import app.kaid.ui.LocalStrings
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
class AboutTest {
    @Test
    fun theWindowShowsTheLogoTheNameWhatItStandsForTheVersionAndTheCredits() = runComposeUiTest {
        setContent { CompositionLocalProvider(LocalStrings provides French) { KaidTheme(false) { AboutContent() } } }
        onNodeWithContentDescription("Logo de KaID").assertIsDisplayed()
        onNodeWithText("KaID").assertIsDisplayed()
        onNodeWithText("Kodein agentic Image Development").assertIsDisplayed()
        onNodeWithText(French.versionText(BuildConfig.VERSION, BuildConfig.GIT_COMMIT)).assertIsDisplayed()
        commitDateText(French)?.let { onNodeWithText(it).assertIsDisplayed() }
        onNodeWithText("Fait avec amour par Kodein Koders").assertIsDisplayed()
    }

    @Test
    fun aBuildOfAnotherBranchThanMainSaysWhichOne() = runComposeUiTest {
        var branch by mutableStateOf("feature/layers")
        setContent { CompositionLocalProvider(LocalStrings provides English) { KaidTheme(false) { AboutContent(branch = branch) } } }
        onNodeWithText("Branch feature/layers").assertIsDisplayed()
        branch = "main"
        onNodeWithText("Branch", substring = true).assertDoesNotExist()
    }

    @Test
    fun theDateOfTheCommitIsSaidInTheUsersTimeZoneOrNotAtAll() {
        assertEquals("Commit du 2026-11-03 19:43", commitDateText(French, "2026-11-03T19:43:42+01:00", ZoneId.of("Europe/Paris")))
        assertEquals("Committed: 2026-11-03 18:43", commitDateText(English, "2026-11-03T19:43:42+01:00", ZoneId.of("UTC")))
        // Outside a git checkout, the build has no date.
        assertNull(commitDateText(French, ""))
    }
}
