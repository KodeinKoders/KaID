package app.kaid.update

import app.kaid.core.UpdateUnavailable
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class RunningBundleTest {
    private val everything: (Path) -> Boolean = { true }

    @Test
    fun theBundleIsTheFolderAboveTheLauncher() {
        val location = locateBundle("/Applications/KaID.app/Contents/MacOS/KaID", everything)
        assertEquals(BundleLocation.Installed(Path.of("/Applications/KaID.app")), location)
        assertEquals(Path.of("/Applications/.KaID.app.update"), (location as BundleLocation.Installed).staged)
    }

    @Test
    fun anApplicationThatRunsFromGradleIsNotPackaged() {
        assertEquals(BundleLocation.Unavailable(UpdateUnavailable.NOT_PACKAGED), locateBundle(null, everything))
        assertEquals(BundleLocation.Unavailable(UpdateUnavailable.NOT_PACKAGED), locateBundle("", everything))
        assertEquals(BundleLocation.Unavailable(UpdateUnavailable.NOT_PACKAGED), locateBundle("/usr/local/bin/kash", everything))
    }

    @Test
    fun aCopyThatMacOsMovedAsideCannotBeUpdated() {
        val path = "/private/var/folders/x/T/AppTranslocation/1234-5678/d/KaID.app/Contents/MacOS/KaID"
        assertEquals(BundleLocation.Unavailable(UpdateUnavailable.TRANSLOCATED), locateBundle(path, everything))
    }

    @Test
    fun aFolderThatCannotBeWrittenCannotBeUpdated() {
        val path = "/Volumes/KaID/KaID.app/Contents/MacOS/KaID"
        assertEquals(BundleLocation.Unavailable(UpdateUnavailable.READ_ONLY), locateBundle(path) { false })
        assertEquals(BundleLocation.Unavailable(UpdateUnavailable.READ_ONLY), locateBundle(path) { it.fileName.toString() == "KaID.app" })
    }
}
