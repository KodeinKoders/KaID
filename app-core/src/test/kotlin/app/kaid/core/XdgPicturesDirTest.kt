package app.kaid.core

import java.nio.file.Paths
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The folder of pictures that `user-dirs.dirs` names, where the projects of KaID are by default on Linux. */
class XdgPicturesDirTest {
    private val home = Paths.get("/home/claude")

    @Test
    fun theFolderIsTheOneTheDesktopNames() {
        val text = """
            # This file is written by xdg-user-dirs-update
            XDG_DESKTOP_DIR="${'$'}HOME/Bureau"
            XDG_PICTURES_DIR="${'$'}HOME/Images"
        """.trimIndent()
        assertEquals(home.resolve("Images"), xdgPicturesDir(home, text))
        assertEquals(Paths.get("/data/photos"), xdgPicturesDir(home, "XDG_PICTURES_DIR=\"/data/photos/\""))
    }

    @Test
    fun noneWhenItNamesNoneOrTheHome() {
        assertNull(xdgPicturesDir(home, "XDG_MUSIC_DIR=\"${'$'}HOME/Musique\""))
        // The home itself turns the folder off.
        assertNull(xdgPicturesDir(home, "XDG_PICTURES_DIR=\"${'$'}HOME/\""))
        assertNull(xdgPicturesDir(home, ""))
    }
}
