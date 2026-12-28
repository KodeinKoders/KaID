package app.kaid

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.application
import app.kaid.core.AppStateFile
import app.kaid.core.AppVersion
import app.kaid.core.KaidDirectories
import app.kaid.core.ProjectStore
import app.kaid.core.SecretStore
import app.kaid.core.ThemeChoice
import app.kaid.ui.KaidTheme
import app.kaid.ui.LocalStrings
import app.kaid.ui.readSystemDarkAtStart
import app.kaid.ui.rememberSystemDark
import app.kaid.ui.stringsOf
import app.kaid.update.LinuxInstaller
import app.kaid.update.asksToInstallAtLaunch
import app.kaid.update.UpdateControls
import app.kaid.update.UpdateHttp
import app.kaid.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

private val logger = LoggerFactory.getLogger("app.kaid.Main")

fun main() {
    // Before anything uses AWT: the menu bar of macOS is named by what this says when it starts.
    nameApplication()
    // Before anything goes on the network: the Gemini API is called through the proxy that the system is set to, as its browser does.
    System.setProperty("java.net.useSystemProxies", "true")
    AppIcon.installInDock()
    val directories = KaidDirectories.ofUser()
    Files.createDirectories(directories.support)
    // One KaID per support directory: a second one would write the same projects' list. It brings the first one to the front, and goes.
    if (!lockSupport(directories.support)) {
        if (SingleInstance.activateRunning(directories)) exitProcess(0)
        logger.error("KaID already runs with {}", directories.support)
        exitProcess(1)
    }
    logToFile(directories.logs)
    logger.info("KaID {} ({}) runs on {} {}", BuildConfig.VERSION, BuildConfig.GIT_COMMIT, System.getProperty("java.vendor"), System.getProperty("java.runtime.version"))
    val stateFile = AppStateFile(directories.stateFile)
    val state = stateFile.load()
    val secrets = SecretStore.ofSystem()
    val key = try {
        secrets.read()
    } catch (e: Exception) {
        logger.error("Cannot read the API key from the keychain", e)
        null
    }
    val app = KaidApp(directories, stateFile, secrets, state, key)
    // The first window is drawn in the theme of the system when it follows it, which is asked before it is drawn.
    val systemDark = readSystemDarkAtStart()
    application { Kaid(app, systemDark) }
}

/** The lock of the support directory, held as long as the process runs: the system releases it when it ends, however it ends. */
private var supportLock: FileLock? = null

/** Takes the lock of the support directory: false when another KaID holds it. */
private fun lockSupport(support: Path): Boolean {
    val channel = FileChannel.open(support.resolve("kaid.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
    supportLock = try {
        channel.tryLock()
    } catch (_: OverlappingFileLockException) {
        null
    }
    if (supportLock == null) channel.close()
    return supportLock != null
}

/**
 * KaID's windows: the welcome window until there is a key, then a window for each open project (the ones open at the last quit, or a new
 * "Sans titre" one), the settings and the About window when they are asked. Closing the last project's window quits, keeping it to open again.
 */
@Composable
private fun ApplicationScope.Kaid(app: KaidApp, systemDarkAtStart: Boolean) {
    val state by app.state.collectAsState()
    val key by app.key.collectAsState()
    val settings = state.settings
    val systemDark by rememberSystemDark(follow = settings.theme == ThemeChoice.System, initial = systemDarkAtStart)
    val dark = when (settings.theme) {
        ThemeChoice.Light -> false
        ThemeChoice.Dark -> true
        ThemeChoice.System -> systemDark
    }
    // The new versions of KaID, as KaSH's: looked for, downloaded and checked off the UI thread, and installed when it quits.
    val scope = rememberCoroutineScope()
    val updater = remember {
        Updater(app.directories, AppVersion.parse(BuildConfig.VERSION), { app.settings }, scope, UpdateHttp(BuildConfig.VERSION)).also { it.start() }
    }
    val quitting = remember { AtomicBoolean(false) }
    // The quit below, for what is made before it.
    val quitLater = remember { arrayOfNulls<(Boolean) -> Unit>(1) }
    // On Linux, the copy that runs installs itself (or is uninstalled), then quits so that what was asked is finished once it exited, as KaSH's.
    val installer = remember {
        if (System.getProperty("os.name").startsWith("Linux")) LinuxInstaller.current(app.directories, scope, null) { quitLater[0]?.invoke(false) } else null
    }
    // [relaunch]: "Redémarrer pour mettre à jour", which installs the version that is ready and opens it.
    val quit: (relaunch: Boolean) -> Unit = { relaunch ->
        if (quitting.compareAndSet(false, true)) {
            app.flush()
            updater.stop()
            // Once everything is written: the version that is ready takes the place of this one, which goes on until it exits.
            val installUpdate = {
                runCatching { if (updater.installsAtExit(relaunch)) updater.installAtExit(relaunch) }
                    .onFailure { logger.error("The new version could not be installed", it) }
                Unit
            }
            // On Linux, what the user asked of the installation comes instead (the copy that was installed opens, or the one that is uninstalled
            // is removed, once this one exited): never an update too, which would exchange the folders first.
            runCatching { if (installer != null) installer.finishAtExit(otherwise = installUpdate) else installUpdate() }
                .onFailure { logger.error("The installation could not be finished", it) }
            exitApplication()
        }
    }
    quitLater[0] = quit
    // On Linux, the questions that install or uninstall the copy that runs: a copy that is not installed asks at its start, unless the installed one
    // is as recent (KaSH's and KaTTY's choice).
    var installQuestion by remember { mutableStateOf(false) }
    var uninstallQuestion by remember { mutableStateOf(false) }
    LaunchedEffect(installer) { if (installer != null && asksToInstallAtLaunch(installer.status.value.place)) installQuestion = true }
    val install = remember(installer) {
        installer?.let { InstallUi(it.controls, askInstall = { installQuestion = true }, askUninstall = { uninstallQuestion = true }) } ?: InstallUi.NONE
    }
    val updates = remember {
        UpdateControls(
            current = BuildConfig.VERSION,
            state = updater.state,
            policy = updater::policy,
            onCheck = updater::checkNow,
            onDownload = updater::downloadAvailable,
            onRestart = { quit(true) },
            onOpen = { uri -> scope.launch(Dispatchers.IO) { runCatching { java.awt.Desktop.getDesktop().browse(uri) } } },
        )
    }
    DisposableEffect(Unit) {
        takeQuitItem { answer ->
            quit(false)
            answer(true)
        }
        takeAboutItem { app.aboutOpen = true }
        takeSettingsItem { app.settingsOpen = true }
        val hook = Thread({
            if (quitting.compareAndSet(false, true)) {
                logger.info("Ended by the system: saving what quitting saves")
                runCatching { app.flush() }
            }
        }, "kaid-shutdown")
        Runtime.getRuntime().addShutdownHook(hook)
        val activations = SingleInstance.listen(app.directories.support) { app.projects.lastOrNull()?.let { it.focusRequests++ } }
        onDispose {
            updater.stop()
            activations?.close()
            runCatching { Runtime.getRuntime().removeShutdownHook(hook) }
        }
    }
    var welcomed by remember { mutableStateOf(key != null && settings.welcomed) }
    // The projects that were open open again; with none, a new one, "Sans titre".
    LaunchedEffect(welcomed) {
        if (!welcomed || app.projects.isNotEmpty()) return@LaunchedEffect
        val previous = state.open.map { Path.of(it) }.filter { ProjectStore.isProject(it) }
        previous.forEach { app.open(it) }
        if (app.projects.isEmpty()) {
            val untitled = app.projectsFolder.resolve(stringsOf(settings.effectiveLanguage).untitledProject)
            if (ProjectStore.isProject(untitled)) app.open(untitled) else app.newProject(stringsOf(settings.effectiveLanguage).untitledProject)
        }
    }
    KaidTheme(dark) {
        CompositionLocalProvider(LocalStrings provides stringsOf(settings.effectiveLanguage), LocalInstall provides install) {
            if (!welcomed) {
                WelcomeWindow(app, onStart = {
                    app.updateSettings { it.copy(welcomed = true) }
                    welcomed = true
                }, onClose = { quit(false) })
            }
            for (project in app.projects.toList()) {
                key(project.folder) {
                    ProjectWindow(app, project, dark, updates = updates, onClose = {
                        if (app.projects.size == 1) {
                            // The last window: KaID quits, and opens it again next time.
                            app.close(project, quitting = true)
                            quit(false)
                        } else {
                            app.close(project)
                        }
                    })
                }
            }
            if (app.settingsOpen) SettingsWindow(app, dark, updates, onClose = { app.settingsOpen = false })
            if (app.aboutOpen) AboutWindow(updates, onClose = { app.aboutOpen = false })
            if (installQuestion) InstallDialog(install.controls, onDismiss = { installQuestion = false })
            if (uninstallQuestion) UninstallDialog(install.controls, onDismiss = { uninstallQuestion = false })
        }
    }
}
