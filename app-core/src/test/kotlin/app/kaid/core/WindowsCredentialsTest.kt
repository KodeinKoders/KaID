package app.kaid.core

import org.junit.Assume.assumeTrue
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Writes, reads, replaces and deletes a credential in the real Credential Manager of Windows, under a name of its own (`KaID-test/<random>`), never
 * KaID's: the FFM calls of [WindowsCredentials] are only proven by running them.
 */
class WindowsCredentialsTest {
    @Test
    fun aKeyGoesInAndOut() {
        assumeTrue(System.getProperty("os.name").lowercase().contains("win"))
        val credentials = WindowsCredentials(target = "KaID-test/${UUID.randomUUID()}")
        try {
            assertNull(credentials.read())
            credentials.write("first-value")
            assertEquals("first-value", credentials.read())
            credentials.write("second value, é and 🍌")
            assertEquals("second value, é and 🍌", credentials.read())
        } finally {
            credentials.delete()
        }
        assertNull(credentials.read())
        credentials.delete()
    }
}
