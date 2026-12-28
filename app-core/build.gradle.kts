plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.plugin.serialization)
}

kotlin {
    // The JetBrains Runtime, which the application ships with: what is tested is what runs.
    jvmToolchain {
        languageVersion = JavaLanguageVersion.of(findProperty("jvm.toolchain")!!.toString().toInt())
        vendor = JvmVendorSpec.JETBRAINS
    }
    explicitApi()
}

tasks.test {
    // The keychain is called through FFM, which is restricted.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    // KAID_LIVE_TESTS=1 runs the tests that call the real Gemini API, with the key of `.nano-banana-test.env` (paid calls: never by default).
    inputs.property("liveTests", providers.environmentVariable("KAID_LIVE_TESTS").orElse(""))
    environment("KAID_TEST_ENV_FILE", rootProject.file(".nano-banana-test.env").absolutePath)
    // KAID_SECRET_SERVICE_TESTS=1 runs the test of the Secret Service of Linux, on the session bus that DBUS_SESSION_BUS_ADDRESS says (a bus of its
    // own, with a keyring of its own: see AGENTS.md). Both are given as they are now: the configuration cache would give the test the environment of
    // the run that made it, and a bus of an earlier run is gone.
    for (variable in listOf("KAID_SECRET_SERVICE_TESTS", "DBUS_SESSION_BUS_ADDRESS")) {
        val value = providers.environmentVariable(variable).orElse("")
        inputs.property(variable, value)
        environment(variable, value.get())
    }
}

dependencies {
    // The generations' state flows and the suspending calls of the Gemini client are part of the API.
    api(libs.kotlinx.coroutines)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.slf4j.api)

    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    testRuntimeOnly(libs.slf4j.simple)
}
