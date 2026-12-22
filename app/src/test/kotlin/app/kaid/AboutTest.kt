package app.kaid

import app.kaid.ui.English
import app.kaid.ui.French
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AboutTest {
    @Test
    fun theDateOfTheCommitIsSaidInTheUsersTimeZoneOrNotAtAll() {
        assertEquals("Commit du 2026-11-03 19:43", commitDateText(French, "2026-11-03T19:43:42+01:00", ZoneId.of("Europe/Paris")))
        assertEquals("Committed: 2026-11-03 18:43", commitDateText(English, "2026-11-03T19:43:42+01:00", ZoneId.of("UTC")))
        // Outside a git checkout, the build has no date.
        assertNull(commitDateText(French, ""))
    }
}
