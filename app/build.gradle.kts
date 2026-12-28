import org.gradle.jvm.toolchain.JvmVendorSpec
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.buildconfig)
    alias(libs.plugins.kotlin.plugin.compose)
    alias(libs.plugins.compose.multiplatform)
}

// The system that builds: jpackage only packages for it, and some options and icons are its own.
val buildsOnWindows = System.getProperty("os.name").startsWith("Windows")
val buildsOnLinux = System.getProperty("os.name").startsWith("Linux")
val buildsOnMac = System.getProperty("os.name").startsWith("Mac")

buildConfig {
    packageName("app.kaid")
    // The version of the project, declared once in the root build script: the About window says it, and it is the bundle's `packageVersion`.
    buildConfigField("VERSION", project.version.toString())
    // The short hash of the commit it is built from, which tells two builds of the same version apart; "unknown" outside a git checkout.
    val commit = providers.exec {
        commandLine("git", "rev-parse", "--short", "HEAD")
        isIgnoreExitValue = true
    }.standardOutput.asText.map { it.trim().ifEmpty { "unknown" } }.orElse("unknown")
    buildConfigField("GIT_COMMIT", commit)
    // The branch it is built on, which the About window says when it is not main; empty for a detached HEAD and outside a git checkout.
    val branch = providers.exec {
        commandLine("git", "branch", "--show-current")
        isIgnoreExitValue = true
    }.standardOutput.asText.map { it.trim() }.orElse("")
    buildConfigField("GIT_BRANCH", branch)
    // When the commit it is built from was made, which the About window says: the committer's date, with its offset (`2026-11-03T19:43:42+01:00`),
    // the same for every build of the commit; empty outside a git checkout.
    val commitDate = providers.exec {
        commandLine("git", "log", "-1", "--format=%cI", "HEAD")
        isIgnoreExitValue = true
    }.standardOutput.asText.map { it.trim() }.orElse("")
    buildConfigField("GIT_COMMIT_DATE", commitDate)
}

val jvmToolchainVersion = findProperty("jvm.toolchain")!!.toString().toInt()

kotlin {
    // Jewel's decorated window draws the title bar of the window and needs the JetBrains Runtime for it (it is what gives the native buttons of
    // macOS a place in our title bar).
    jvmToolchain {
        languageVersion = JavaLanguageVersion.of(jvmToolchainVersion)
        vendor = JvmVendorSpec.JETBRAINS
    }
    // Jewel's tooltips and some of Compose's foundation (drag and drop of files) are experimental.
    compilerOptions.optIn.add("androidx.compose.foundation.ExperimentalFoundationApi")
    compilerOptions.optIn.add("androidx.compose.ui.ExperimentalComposeUiApi")
}

// Jewel's icons depend on IntelliJ's fork of kotlinx-coroutines, which has the same classes under another group: Gradle kept both jars, and which
// one is loaded depends on their order. The packaged application has them in alphabetical order, the fork first, and the code compiled against
// kotlinx-coroutines failed in it (KaTTY and KaSH saw it: the fork's Job has no `cancel$default`). The icons only use the API of
// kotlinx-coroutines itself, which replaces the fork.
val coroutinesFork = libs.kotlinx.coroutines.intellij.get().module.toString()
val coroutines = libs.kotlinx.coroutines.asProvider().get().let { "${it.module}:${it.versionConstraint.requiredVersion}" }
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module(coroutinesFork))
            .using(module(coroutines))
            .because("IntelliJ's fork has the classes of kotlinx-coroutines, and code compiled against kotlinx-coroutines fails with it")
    }
}

dependencies {
    implementation(projects.appCore)

    implementation(libs.compose.foundation)
    implementation(libs.compose.runtime)
    implementation(libs.compose.ui)

    // The desktop of Linux is asked through D-Bus, as KaSH and KaTTY ask it: its theme, its file chooser (the portals of freedesktop) and its file
    // manager. The transport is the JDK's own Unix domain sockets, with no native library.
    implementation(libs.dbus.java.core)
    implementation(libs.dbus.java.transport.native.unixsocket)

    implementation(libs.jewel.decorated.window)
    implementation(libs.jewel.int.ui)

    implementation(libs.kotlinx.coroutines.swing)

    implementation(libs.slf4j.api)

    // Prints the logs of the libraries that log with SLF4J.
    runtimeOnly(libs.slf4j.simple)

    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
}

// The tests of macOS's updates, which call its programs (codesign, hdiutil, spctl, defaults, a finisher in sh) or take its paths, as KaSH's.
val macUpdateTests = mapOf(
    "app.kaid.update.BundleSwapTest" to "macOS's renamex_np, and a finisher in sh",
    "app.kaid.update.ManagedPreferencesTest" to "the managed preferences of macOS (CFPreferences, defaults)",
    "app.kaid.update.RunningBundleTest" to "the paths of a bundle of macOS",
    "app.kaid.update.UpdateVerifierTest" to "codesign, hdiutil and spctl of macOS",
    "app.kaid.update.UpdaterTest.aNewerVersionIsDownloadedAndInstalledOnQuit" to "a bundle of macOS swapped by renamex_np",
)

// The tests that do not run on Windows, and why: macOS's updates (Windows has its own, WindowsInstallationTest), and the installation and the
// updates of Linux, as KaSH's.
val notOnWindows = macUpdateTests + mapOf(
    "app.kaid.update.LinuxInstallTest" to "the installation of Linux, its permissions, links and /bin/sh",
    "app.kaid.update.LinuxUpdateTest" to "the updates of Linux, which unpack with tar and keep permissions and links",
)

// The tests that do not run on Linux: macOS's updates (Linux has its own, LinuxUpdateTest and LinuxInstallTest).
val notOnLinux = macUpdateTests

tasks.test {
    // The keychain is called through FFM, and Skia's natives are loaded: both are restricted.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    val os = System.getProperty("os.name")
    if (os.startsWith("Windows")) filter { notOnWindows.keys.forEach(::excludeTestsMatching) }
    if (os.startsWith("Linux")) filter { notOnLinux.keys.forEach(::excludeTestsMatching) }
}

// The icon of the application is the logo of the repository on a rounded square of this colour, the shape that macOS wants: since macOS 26 it puts
// the icon of another shape on a grey one. The pale tint of the logo's orange, as KaTTY's and KaSH's.
val iconBackground = "#FDDDD6"
val appIconFile = layout.buildDirectory.file("icons/icon.png")
val appIcon = tasks.register<Exec>("appIcon") {
    group = "build"
    description = "Draws the icon of the application (icon.png): the logo on a rounded square."
    val logo = rootProject.file("logo.png")
    inputs.file(logo)
    inputs.file("make-icon.java")
    inputs.property("background", iconBackground)
    outputs.file(appIconFile)
    // In a Java process of its own, without a screen: AWT in the process of Gradle would give it an icon in the Dock.
    val java = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(jvmToolchainVersion)
        vendor = JvmVendorSpec.JETBRAINS
    }.get().executablePath.asFile.absolutePath
    commandLine(java, "-Djava.awt.headless=true", "make-icon.java", logo.absolutePath, iconBackground, appIconFile.get().asFile.absolutePath)
}

// The logo is the icon of the windows, and the icon of the application the one of the Dock while the application runs: they are resources of it.
tasks.processResources {
    from(rootProject.file("logo.png")) { into("app/kaid") }
    from(appIcon) { into("app/kaid") }
}

// The icon of the application that is packaged on macOS (the bundle and its disk image) is made from the same icon, with the tools of macOS.
val macIcon = tasks.register<Exec>("macIcon") {
    group = "build"
    description = "Makes the macOS icon (KaID.icns) of the packaged application from the icon of the application."
    val icns = layout.buildDirectory.file("icons/KaID.icns")
    inputs.files(appIcon)
    inputs.file("make-icns.sh")
    outputs.file(icns)
    commandLine("sh", "make-icns.sh", appIconFile.get().asFile.absolutePath, icns.get().asFile.absolutePath)
}

// The icon of the application that is packaged on Windows (its executable, its installer, its Start menu entry) is the logo as it is, on a
// transparent background, as the icons of Windows are: the rounded square is the shape of macOS (KaTTY's and KaSH's make-ico.java).
val windowsIcon = tasks.register<Exec>("windowsIcon") {
    group = "build"
    description = "Makes the Windows icon (KaID.ico) of the packaged application from the logo."
    val logo = rootProject.file("logo.png")
    val ico = layout.buildDirectory.file("icons/KaID.ico")
    inputs.file(logo)
    inputs.file("make-ico.java")
    outputs.file(ico)
    // In a Java process of its own, without a screen, as `appIcon`.
    val java = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(jvmToolchainVersion)
        vendor = JvmVendorSpec.JETBRAINS
    }.get().executablePath.asFile.absolutePath
    commandLine(java, "-Djava.awt.headless=true", "make-ico.java", logo.absolutePath, ico.get().asFile.absolutePath)
}

// The icon of the application that is packaged on Linux (the launcher's, and the one that the installation gives the menu entry) is the logo as it
// is, as on Windows, in one PNG of 256 pixels (KaTTY's and KaSH's make-png.java).
val linuxIconFile = layout.buildDirectory.file("icons/KaID.png")
val linuxIcon = tasks.register<Exec>("linuxIcon") {
    group = "build"
    description = "Makes the Linux icon (KaID.png, 256 pixels) of the packaged application from the logo."
    val logo = rootProject.file("logo.png")
    inputs.file(logo)
    inputs.file("make-png.java")
    outputs.file(linuxIconFile)
    // In a Java process of its own, without a screen, as `appIcon`.
    val java = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(jvmToolchainVersion)
        vendor = JvmVendorSpec.JETBRAINS
    }.get().executablePath.asFile.absolutePath
    commandLine(java, "-Djava.awt.headless=true", "make-png.java", logo.absolutePath, "256", linuxIconFile.get().asFile.absolutePath)
}

// Each system's icon only: the one of macOS is made with its own tools, which the others do not have.
tasks.withType<AbstractJPackageTask>().configureEach {
    dependsOn(
        when {
            buildsOnWindows -> windowsIcon
            buildsOnLinux -> linuxIcon
            else -> macIcon
        },
    )
}

// A JVM that gives back the memory it does not use: KaID holds big images while it decodes them, then little.
val heapJvmArgs = listOf("-Xms32m", "-XX:G1PeriodicGCInterval=15000", "-XX:MinHeapFreeRatio=10", "-XX:MaxHeapFreeRatio=30")

compose {
    desktop.application {
        mainClass = "app.kaid.MainKt"

        // The run task starts the JVM that runs Gradle unless it is told which one: it has to be the toolchain's, which is the JetBrains Runtime.
        javaHome = javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(jvmToolchainVersion)
            vendor = JvmVendorSpec.JETBRAINS
        }.get().metadata.installationPath.asFile.absolutePath

        // The keychain is called through FFM, which is restricted: the JVM warns on the first native call without this flag.
        jvmArgs += "--enable-native-access=ALL-UNNAMED"
        jvmArgs += heapJvmArgs
        // The name of the application in the Dock and the application switcher when Gradle runs it: a macOS option, which the JVM of another
        // system refuses.
        if (buildsOnMac) jvmArgs += "-Xdock:name=KaID"

        nativeDistributions {
            // A disk image on macOS and an installer on Windows: each is made on its own system (`packageDistributionForCurrentOS`), for the
            // processor that builds. Linux's archive is `packageTarGz`, of `createDistributable`.
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi)
            packageName = "KaID"
            // The project's: macOS does not accept a version whose first number is 0.
            packageVersion = project.version.toString()
            description = "Kodein agentic Image Development: images made and edited with Google's Nano Banana models"
            vendor = "Kodein Koders"
            jvmArgs += "--enable-native-access=ALL-UNNAMED"
            jvmArgs += heapJvmArgs
            // The Gemini API is called with java.net.http's HttpClient, which the runtime that Compose makes would not have; the others are what
            // `suggestRuntimeModules` finds in the libraries. HTTPS to the API was checked with these modules only (`--limit-modules`).
            modules("java.net.http", "jdk.unsupported", "java.instrument")
            // D-Bus on Linux (dbus-java): the user's id for the bus's EXTERNAL authentication is jdk.security.auth's `UnixSystem`, and the
            // credentials of the Unix domain socket are jdk.net's (KaTTY found them with jdeps). Without them the application could not talk to
            // the desktop.
            modules("jdk.security.auth", "jdk.net")
            windows {
                // For the user who installs it, in their profile (`%LOCALAPPDATA%\KaID`): no administrator is needed, and it updates itself there.
                perUserInstall = true
                // An entry in the Start menu, with the name of the application and in no folder of its own.
                menu = true
                menuGroup = ""
                // What tells Windows that an installer of a later version is the same application, which it replaces: never change it. KaID's own,
                // not KaSH's: the same one would replace KaSH. `KAID_UPGRADE_CODE` of the updates is the same.
                upgradeUuid = "ce154219-28ca-43ac-b09b-f299815e8101"
                iconFile.set(layout.buildDirectory.file("icons/KaID.ico"))
            }

            linux {
                // jpackage puts it in the application's folder (`lib/KaID.png`), where the installation takes it for the menu entry.
                iconFile.set(linuxIconFile)
            }

            macOS {
                bundleID = "app.kaid"
                dockName = "KaID"
                iconFile.set(layout.buildDirectory.file("icons/KaID.icns"))
            }
        }
    }
}

// The properties that turn Compose's signing on and name its identity (in ~/.gradle/gradle.properties or given with -P), read as Compose reads them:
// an identity without its prefix is a Developer ID. As KaTTY's and KaSH's: KaID has no executable in its jars to sign again (JNA's libraries are
// .jnilib, which Compose signs), and the entitlements of the JVM, which Compose gives when no file is set, are all it needs.
val macSigningIdentity = providers.gradleProperty("compose.desktop.mac.signing.identity").map { identity ->
    if (identity.startsWith("Developer ID Application: ")) identity else "Developer ID Application: $identity"
}
val macSigningKeychain = providers.gradleProperty("compose.desktop.mac.signing.keychain")

// A complete notarization (`notarize`): the application is notarized and stapled first, then put in the disk image, which is signed, notarized and
// stapled. Compose's `notarizeDmg` notarizes the disk image only, unsigned, so the application that is copied out of it had no ticket, and macOS
// asked Apple at its first launch (refused offline); it also only takes an Apple ID, and a CI wants an App Store Connect API key, which belongs to
// the team and not to a person. So both submissions are `notarize.sh`'s. Each takes minutes, the first ones of a team took more than an hour.
// The credentials are only read when a task runs: a build without them configures these tasks as any other (`./gradlew tasks`).
abstract class Notarize : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val script: RegularFileProperty

    /** The application (a folder) or the disk image. */
    @get:Internal
    abstract val target: Property<File>

    /** The path of the .p8 file of an App Store Connect API key, its key ID and its issuer ID: used when the path is given, before the Apple ID. */
    @get:Internal
    abstract val apiKey: Property<String>

    @get:Internal
    abstract val apiKeyId: Property<String>

    @get:Internal
    abstract val apiIssuer: Property<String>

    /** Else an Apple ID, its team and an app-specific password of it: Compose's properties. */
    @get:Internal
    abstract val appleId: Property<String>

    @get:Internal
    abstract val teamId: Property<String>

    @get:Internal
    abstract val password: Property<String>

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun notarize() {
        // An empty path is none, so that `-Pmacos.notarization.key=` takes the Apple ID when a key is set in ~/.gradle/gradle.properties.
        val key = apiKey.orNull?.takeIf { it.isNotBlank() }
        val credentials = if (key != null) {
            mapOf(
                "KAID_NOTARY_KEY" to key,
                "KAID_NOTARY_KEY_ID" to apiKeyId.required("macos.notarization.keyID"),
                "KAID_NOTARY_ISSUER" to apiIssuer.required("macos.notarization.issuerID"),
            )
        } else {
            mapOf(
                "KAID_NOTARY_APPLE_ID" to appleId.required("compose.desktop.mac.notarization.appleID", orKey = true),
                "KAID_NOTARY_TEAM_ID" to teamId.required("compose.desktop.mac.notarization.teamID", orKey = true),
                "KAID_NOTARY_PASSWORD" to password.required("compose.desktop.mac.notarization.password", orKey = true),
            )
        }
        exec.exec {
            commandLine("sh", script.get().asFile, target.get())
            // Not on the command line, which any process of the machine can read.
            environment(credentials)
        }
    }

    private fun Property<String>.required(name: String, orKey: Boolean = false): String = orNull ?: throw GradleException(
        "Notarizing needs the Gradle property $name" + if (orKey) ", or an API key: macos.notarization.key, .keyID and .issuerID" else ""
    )
}

// The disk image that jpackage makes is not signed (only the application in it is), which Apple recommends.
abstract class SignDmg : DefaultTask() {
    @get:Internal
    abstract val dmg: RegularFileProperty

    @get:Internal
    abstract val identity: Property<String>

    @get:Internal
    abstract val keychain: Property<String>

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun sign() {
        val identity = identity.orNull
            ?: throw GradleException("Signing needs the Gradle properties compose.desktop.mac.sign and compose.desktop.mac.signing.identity")
        exec.exec {
            commandLine(
                listOf("codesign", "--force", "--timestamp", "--sign", identity) +
                    (keychain.orNull?.let { listOf("--keychain", it) } ?: emptyList()) +
                    dmg.get().asFile.path
            )
        }
    }
}

val dmgFile = layout.buildDirectory.file("compose/binaries/main/dmg/KaID-${project.version}.dmg")

fun Notarize.credentials() {
    script = layout.projectDirectory.file("notarize.sh")
    apiKey = providers.gradleProperty("macos.notarization.key")
    apiKeyId = providers.gradleProperty("macos.notarization.keyID")
    apiIssuer = providers.gradleProperty("macos.notarization.issuerID")
    appleId = providers.gradleProperty("compose.desktop.mac.notarization.appleID")
    teamId = providers.gradleProperty("compose.desktop.mac.notarization.teamID")
    password = providers.gradleProperty("compose.desktop.mac.notarization.password")
}

// Submissions to Apple and signatures, whose results are not files that Gradle could compare: both are made each time they are asked for.
val notarizeApp = tasks.register<Notarize>("notarizeApp") {
    group = "compose desktop"
    description = "Notarizes the application that createDistributable makes, and staples the ticket to it."
    dependsOn("createDistributable")
    outputs.upToDateWhen { false }
    credentials()
    target = layout.buildDirectory.dir("compose/binaries/main/app/KaID.app").map { it.asFile }
}

val signDmg = tasks.register<SignDmg>("signDmg") {
    group = "compose desktop"
    description = "Signs the disk image that packageDmg makes, with the identity of the application."
    dependsOn("packageDmg")
    outputs.upToDateWhen { false }
    dmg = dmgFile
    identity = macSigningIdentity
    keychain = macSigningKeychain
}

val notarizeSignedDmg = tasks.register<Notarize>("notarizeSignedDmg") {
    group = "compose desktop"
    description = "Notarizes the disk image that signDmg signs, and staples the ticket to it."
    dependsOn(signDmg)
    outputs.upToDateWhen { false }
    credentials()
    target = dmgFile.map { it.asFile }
}

// The disk image is made of the application once it is stapled. Compose registers its tasks once this script has run, so they are taken as they come.
tasks.matching { it.name == "packageDmg" }.configureEach { mustRunAfter(notarizeApp) }

tasks.register("notarize") {
    group = "compose desktop"
    description = "Notarizes the application and the signed disk image that holds it, and staples a ticket to each."
    dependsOn(notarizeApp, notarizeSignedDmg)
}

// `./gradlew :app:run -Pkaid.support=<dir> -Pkaid.secrets=memory -Pkaid.keyFile=<file>`: a KaID that is tried, away from the user's files and
// keychain (see AGENTS.md).
afterEvaluate {
    tasks.named<JavaExec>("run") {
        for (name in listOf("kaid.support", "kaid.secrets", "kaid.keyFile")) {
            providers.gradleProperty(name).orNull?.let { systemProperty(name, it) }
        }
    }
}

// jsign, which signs the files of Windows (a jar that has what it needs in it), run in a Java process of its own: it is in Java, so it signs on an
// ARM64 machine as on an x64 one. The library that SignTool needs for Artifact Signing only exists for x64 and x86 and wants .NET 10 of the same
// processor (KaTTY's finding).
val jsign = configurations.register("jsign") {
    description = "jsign, which signs the executables, the libraries and the installer of Windows."
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    jsign(libs.jsign)
}

// The Gradle properties that turn the signing of Windows on (in ~/.gradle/gradle.properties or given with -P): jsign's keystore, its alias, and its
// type, Azure Artifact Signing's by default (the keystore is the host of the account's endpoint, `neu.codesigning.azure.net`, the alias the account
// and its certificate profile, `kodein-signing/kodein`). The password, which is an access token of Azure for Artifact Signing, is read from the
// environment when the files are signed (`KAID_WINDOWS_SIGNING_PASSWORD`), never from a property: it would be in the configuration cache.
val windowsSigningKeystore = providers.gradleProperty("kaid.windows.signing.keystore")
val windowsSigningAlias = providers.gradleProperty("kaid.windows.signing.alias")
val windowsSigningStoretype = providers.gradleProperty("kaid.windows.signing.storetype").orElse("TRUSTEDSIGNING")
val signsForWindows = buildsOnWindows && windowsSigningKeystore.isPresent

// Signs files of Windows with jsign, as KaTTY's and KaSH's: the executables and the libraries that have no signature (one of Microsoft or JetBrains
// is kept), those of the jars too, which are written to the disk when they are loaded (Skia's, JNA's: the jar is written again with them signed; not a signed jar, whose signature would no longer match, and none is), and the installers, which are signed
// again when they are asked again (`--replace`). Artifact Signing's certificates last three days, so jsign timestamps each signature (Microsoft's
// authority), which keeps it valid.
abstract class SignWindowsFiles : DefaultTask() {
    /** The files to sign, and the folders to look for them in, recursively. */
    @get:Internal
    abstract val targets: ConfigurableFileCollection

    @get:Classpath
    abstract val jsign: ConfigurableFileCollection

    @get:Internal
    abstract val storetype: Property<String>

    @get:Internal
    abstract val keystore: Property<String>

    @get:Internal
    abstract val alias: Property<String>

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun sign() {
        val keystore = keystore.orNull
            ?: throw GradleException("Signing for Windows needs the Gradle properties kaid.windows.signing.keystore and kaid.windows.signing.alias")
        if (System.getenv(PASSWORD_VARIABLE).isNullOrEmpty()) {
            throw GradleException("Signing for Windows needs the password of the keystore (an access token of Azure for Artifact Signing) in $PASSWORD_VARIABLE")
        }
        val all = targets.asFileTree.files
        val files = all.filter { file ->
            when (file.extension.lowercase()) {
                "msi" -> true
                "exe", "dll" -> isUnsignedPortableExecutable(file)
                else -> false
            }
        }
        val unpacked = Files.createTempDirectory("windows-libraries").toFile()
        try {
            // For each jar, its entries that are to sign, unpacked.
            val entries = all.filter { it.extension == "jar" }.associateWith { jar -> unsignedEntries(jar, File(unpacked, jar.name)) }.filterValues { it.isNotEmpty() }
            val signed = files + entries.values.flatMap { it.values }
            logger.lifecycle("Signing ${signed.size} files of Windows")
            if (signed.isEmpty()) return
            // Windows refused jsign's signature of the installer that jpackage makes (HashMismatch: the hash it computes is not jsign's), and
            // accepted it once Windows Installer had written the file again, without changing anything (measured on KaTTY; jsign's issue #169,
            // about MSI files that only verify once Orca or Windows Installer has rewritten them).
            files.filter { it.extension.lowercase() == "msi" }.forEach { msi ->
                exec.exec {
                    commandLine("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", REWRITE_MSI)
                    environment("KAID_MSI", msi.absolutePath)
                }
            }
            // jpackage makes the launcher read-only, and jsign writes the signature in the file.
            signed.forEach { it.setWritable(true) }
            exec.javaexec {
                classpath(jsign)
                mainClass = "net.jsign.JsignCLI"
                args("--storetype", storetype.get(), "--keystore", keystore, "--alias", alias.get(), "--storepass", "env:$PASSWORD_VARIABLE")
                // What Windows shows of the program that is signed (the publisher is the certificate's).
                args("--name", "KaID", "--url", "https://kodein-koders.com", "--replace")
                // In a file, rather than on a command line that could be too long for Windows, and in one run: each run asks the service again.
                val list = File(unpacked, "files.txt")
                list.writeText(signed.joinToString("\n") { it.absolutePath })
                args("@${list.absolutePath}")
            }
            entries.forEach { (jar, signedEntries) -> replaceEntries(jar, signedEntries) }
        } finally {
            unpacked.deleteRecursively()
        }
    }

    // The executables and libraries of a jar that have no signature, unpacked in a folder; none for a signed jar.
    private fun unsignedEntries(jar: File, folder: File): Map<String, File> = ZipFile(jar).use { zip ->
        if (zip.entries().asSequence().any { it.name.startsWith("META-INF/") && it.name.endsWith(".SF") }) return@use emptyMap<String, File>()
        zip.entries().asSequence()
            .filter { !it.isDirectory && it.name.substringAfterLast('.').lowercase() in setOf("dll", "exe") }
            .mapIndexed { index, entry ->
                val file = File(folder, "$index/${entry.name.substringAfterLast('/')}")
                file.parentFile.mkdirs()
                zip.getInputStream(entry).use { input -> file.outputStream().use { input.copyTo(it) } }
                entry.name to file
            }
            .filter { (_, file) -> isUnsignedPortableExecutable(file) }
            .toMap()
    }

    // Writes the jar again with the entries replaced, next to it, then moves it in its place.
    private fun replaceEntries(jar: File, replaced: Map<String, File>) {
        val written = File(jar.parentFile, "${jar.name}.signed")
        ZipFile(jar).use { zip ->
            ZipOutputStream(written.outputStream().buffered()).use { out ->
                for (entry in zip.entries()) {
                    out.putNextEntry(ZipEntry(entry.name).apply { time = entry.time })
                    val file = replaced[entry.name]
                    if (file != null) file.inputStream().use { it.copyTo(out) } else zip.getInputStream(entry).use { it.copyTo(out) }
                    out.closeEntry()
                }
            }
        }
        Files.move(written.toPath(), jar.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private companion object {
        const val PASSWORD_VARIABLE = "KAID_WINDOWS_SIGNING_PASSWORD"

        // Opens the installer named by KAID_MSI with Windows Installer and commits it, which writes it again.
        const val REWRITE_MSI = "\$installer = New-Object -ComObject WindowsInstaller.Installer; " +
            "\$installer.OpenDatabase(\$env:KAID_MSI, 1).Commit()"

        // Whether a file is a Windows executable or library (a PE file) with no Authenticode signature: the certificate table of its header (the
        // fifth data directory of its optional header) has no size. A file that is not a PE file is not one to sign.
        fun isUnsignedPortableExecutable(file: File): Boolean = RandomAccessFile(file, "r").use { pe ->
            fun u16(at: Long): Int = pe.run { seek(at); read() or (read() shl 8) }
            fun u32(at: Long): Long = u16(at).toLong() or (u16(at + 2).toLong() shl 16)
            if (pe.length() < 0x40 || u16(0) != 0x5A4D) return@use false
            val header = u32(0x3C)
            if (header + 24 > pe.length() || u32(header) != 0x4550L) return@use false
            val optional = header + 24
            val directories = when (u16(optional)) {
                0x10B -> optional + 96
                0x20B -> optional + 112
                else -> return@use false
            }
            val count = u32(directories - 4)
            count <= 4 || u32(directories + 4 * 8 + 4) == 0L
        }
    }
}

fun SignWindowsFiles.signer() {
    jsign.from(configurations.named("jsign"))
    storetype = windowsSigningStoretype
    keystore = windowsSigningKeystore
    alias = windowsSigningAlias
}

// The folder of the application that createDistributable makes, which the installer packages: Compose's packageMsi makes it again from the jars and
// the runtime otherwise, so the executable that is signed would not be the one that is installed.
val windowsAppImage = layout.buildDirectory.dir("compose/binaries/main/app/KaID")

// Signs what the installer installs: the launcher (KaID.exe) and the libraries of the runtime, which have no signature, and the ones of the jars
// (Skia's, JNA's).
val signAppImage = tasks.register<SignWindowsFiles>("signAppImage") {
    group = "compose desktop"
    description = "Signs the executables and the libraries of the application that createDistributable makes, for Windows."
    dependsOn("createDistributable")
    outputs.upToDateWhen { false }
    targets.from(windowsAppImage)
    signer()
}

// The installer is made from the folder of the application, signed or not, so that the build that is tested is the one that is signed.
tasks.withType<AbstractJPackageTask>().matching { it.name == "packageMsi" }.configureEach {
    appImage.set(windowsAppImage)
    dependsOn(if (signsForWindows) signAppImage else tasks.named("createDistributable"))
}

val signMsi = tasks.register<SignWindowsFiles>("signMsi") {
    group = "compose desktop"
    description = "Signs the installer that packageMsi makes, and what it installs."
    dependsOn("packageMsi")
    outputs.upToDateWhen { false }
    targets.from(layout.buildDirectory.file("compose/binaries/main/msi/KaID-${project.version}.msi"))
    signer()
}

// The archive of Linux, as KaSH's and KaTTY's: the folder of the application that createDistributable makes, in a folder named after the version
// (two archives unpacked side by side are two folders), with the permissions of its files, which make its launcher and the runtime's helper
// executable. The processor is the one that builds, which the runtime is for. The archive installs itself (LinuxInstall.kt) and is what the updates
// of Linux download.
val linuxArchitecture = when (val arch = System.getProperty("os.arch")) {
    "aarch64", "arm64" -> "arm64"
    "amd64", "x86_64" -> "x64"
    else -> arch
}
tasks.register<Tar>("packageTarGz") {
    group = "compose desktop"
    description = "Packages the application that createDistributable makes in a tar.gz archive, for Linux."
    // A value of the task, not of the script, which the configuration cache cannot keep.
    val onLinux = buildsOnLinux
    onlyIf("jpackage only makes the application of the system it runs on") { onLinux }
    dependsOn("createDistributable")
    // Gradle writes every file of an archive as 0644 by default: the launcher and the helpers would not run. What is executable in the folder is
    // 0755 in the archive, the rest 0644, whatever the umask of the machine that builds.
    eachFile {
        val executable = file.canExecute()
        permissions { unix(if (executable) "0755" else "0644") }
    }
    dirPermissions { unix("0755") }
    from(layout.buildDirectory.dir("compose/binaries/main/app/KaID")) { into("KaID-${project.version}") }
    archiveFileName = "KaID-${project.version}-linux-$linuxArchitecture.tar.gz"
    destinationDirectory = layout.buildDirectory.dir("compose/binaries/main/tar")
    compression = Compression.GZIP
    // The archive of a build is the same bytes whatever the times of its files, in an order that does not depend on the file system.
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
