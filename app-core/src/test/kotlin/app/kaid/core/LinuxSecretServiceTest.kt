package app.kaid.core

import org.junit.Assume.assumeTrue
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Writes, reads, replaces and deletes a password through the Secret Service of Linux, under a schema and an account of its own
 * (`app.kaid.test.ApiKey`, `test-<random>`), never KaID's, in the collection that the service keeps in memory (`session`): the FFM calls of
 * [LinuxSecretService] are only proven by running them.
 *
 * It only runs when `KAID_SECRET_SERVICE_TESTS=1` says that the session bus has a keyring of its own, that nobody uses: the user's would get the
 * test's items. The release runs it in a bus of its own with a keyring of its own (`dbus-run-session` and `gnome-keyring-daemon`, see AGENTS.md). The
 * default collection of a keyring just made asks the desktop for a password (a dialog that nobody answers, the run waits): the test does not use it.
 */
class LinuxSecretServiceTest {
    @Test
    fun aKeyGoesInAndOut() {
        assumeTrue(System.getProperty("os.name").startsWith("Linux") && System.getenv("KAID_SECRET_SERVICE_TESTS") == "1")
        val secrets = LinuxSecretService(schemaName = "app.kaid.test.ApiKey", account = "test-${UUID.randomUUID()}", collection = "session")
        try {
            assertNull(secrets.read())
            secrets.write("first-value")
            assertEquals("first-value", secrets.read())
            secrets.write("second value, é and 🍌")
            assertEquals("second value, é and 🍌", secrets.read())
        } finally {
            secrets.delete()
        }
        assertNull(secrets.read())
        secrets.delete()
    }
}
