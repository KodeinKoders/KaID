package app.kaid.core

import org.junit.Assume.assumeTrue
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Writes, reads, replaces and deletes a password in the real login keychain, under a service of its own (`KaID-test-<random>`), never KaID's: the
 * FFM calls of [MacKeychain] are only proven by running them.
 */
class MacKeychainTest {
    @Test
    fun aPasswordGoesInAndOut() {
        assumeTrue(System.getProperty("os.name").lowercase().contains("mac"))
        val keychain = MacKeychain(service = "KaID-test-${UUID.randomUUID()}")
        try {
            assertNull(keychain.read())
            keychain.write("first-value")
            assertEquals("first-value", keychain.read())
            keychain.write("second value, é and 🍌")
            assertEquals("second value, é and 🍌", keychain.read())
        } finally {
            keychain.delete()
        }
        assertNull(keychain.read())
        keychain.delete()
    }
}
