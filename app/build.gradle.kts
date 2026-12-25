import org.gradle.jvm.toolchain.JvmVendorSpec
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import javax.inject.Inject

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.buildconfig)
    alias(libs.plugins.kotlin.plugin.compose)
    alias(libs.plugins.compose.multiplatform)
}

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

tasks.test {
    // The keychain is called through FFM, and Skia's natives are loaded: both are restricted.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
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

tasks.withType<AbstractJPackageTask>().configureEach {
    dependsOn(macIcon)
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
        // The name of the application in the Dock and the application switcher when Gradle runs it (macOS only).
        jvmArgs += "-Xdock:name=KaID"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg)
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
