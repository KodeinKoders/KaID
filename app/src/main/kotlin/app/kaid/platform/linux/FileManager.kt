package app.kaid.platform.linux

import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.interfaces.DBusInterface
import org.slf4j.LoggerFactory
import java.nio.file.Path

/**
 * Shows [path] chosen in its folder, in the file manager of the desktop (Files of GNOME, Dolphin of KDE…), through the interface that they share
 * (`org.freedesktop.FileManager1.ShowItems`); false when it cannot be asked (no bus, no such file manager), and the caller opens the folder instead.
 */
internal fun showInFileManager(path: Path, connect: () -> DBusConnection = ::sessionBus): Boolean = try {
    connect().use { connection ->
        connection.getRemoteObject(FILE_MANAGER, FILE_MANAGER_PATH, FileManager1::class.java)
            .ShowItems(listOf(path.toAbsolutePath().toUri().toString()), "")
    }
    true
} catch (e: Throwable) {
    LoggerFactory.getLogger("app.kaid.platform.linux.FileManager").info("The file manager could not be asked to show {} ({})", path, e.toString())
    false
}

private const val FILE_MANAGER = "org.freedesktop.FileManager1"
private const val FILE_MANAGER_PATH = "/org/freedesktop/FileManager1"

/** The file manager's interface, of which only what is called here. */
@DBusInterfaceName("org.freedesktop.FileManager1")
@Suppress("FunctionName") // D-Bus's names.
internal interface FileManager1 : DBusInterface {
    fun ShowItems(uris: List<String>, startupId: String)
}
