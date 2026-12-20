package app.kaid

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import app.kaid.core.ImageModels
import app.kaid.core.gemini.GeminiClient
import app.kaid.core.gemini.GeminiException
import app.kaid.project.browse
import app.kaid.ui.Icon
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.Link
import app.kaid.ui.Spinner
import app.kaid.ui.Strings
import app.kaid.ui.TextInput
import app.kaid.ui.strings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.window.DecoratedWindow
import org.jetbrains.jewel.window.TitleBar

/** Where Google gives keys. */
internal const val AI_STUDIO_KEYS = "https://aistudio.google.com/apikey"

/** What a test of a key said. */
internal sealed interface KeyTest {
    data object Testing : KeyTest
    /** The key works: the models of KaID that it reaches. */
    data class Valid(val models: List<String>) : KeyTest
    data object Refused : KeyTest
    data object Offline : KeyTest
    data class Failed(val message: String) : KeyTest
}

/** Tests [key] by listing the models that it reaches (a call that costs nothing), and gives what it said to [onResult]. */
internal fun testKey(scope: CoroutineScope, client: GeminiClient, key: String, onResult: (KeyTest) -> Unit): Job = scope.launch {
    onResult(KeyTest.Testing)
    val result = try {
        val ids = client.listModels(key).map { it.id.removePrefix("models/") }.toSet()
        KeyTest.Valid(ImageModels.all.filter { it.id in ids }.map { it.label })
    } catch (_: GeminiException.InvalidKey) {
        KeyTest.Refused
    } catch (_: GeminiException.Offline) {
        KeyTest.Offline
    } catch (e: GeminiException) {
        KeyTest.Failed(e.message ?: e.toString())
    }
    onResult(result)
}

/** What a test said, in a line: a check in green for a valid key, red for a refused one. */
@Composable
internal fun KeyTestLine(test: KeyTest?, s: Strings) {
    val colors = Kaid.colors
    when (test) {
        null -> Unit
        KeyTest.Testing -> Row(verticalAlignment = Alignment.CenterVertically) {
            Spinner(14.dp)
            Spacer(Modifier.width(8.dp))
            Text(s.keyTesting, color = colors.muted)
        }
        is KeyTest.Valid -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Check, colors.ok, 14.dp)
            Spacer(Modifier.width(8.dp))
            Text(s.keyValidModels(test.models.size), color = colors.ok)
        }
        KeyTest.Refused -> Text(s.keyRefused, color = colors.error)
        KeyTest.Offline -> Text(s.keyOffline, color = colors.error)
        is KeyTest.Failed -> Text(test.message, color = colors.error)
    }
}

/**
 * The window of the first launch: what KaID needs (a Gemini API key), its field, the test of the key, and Commencer once it is valid. The key
 * goes to the keychain then.
 */
@Composable
internal fun WelcomeWindow(app: KaidApp, onStart: () -> Unit, onClose: () -> Unit) {
    val s = strings
    val state = rememberWindowState(position = WindowPosition(Alignment.Center), size = DpSize(760.dp, 600.dp))
    DecoratedWindow(onCloseRequest = onClose, title = "KaID", icon = remember { AppIcon.painter() }, state = state, resizable = false) {
        TitleBar { Text("KaID", fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.CenterHorizontally)) }
        WelcomeContent(app.key.value.orEmpty(), app.client, onStart = { key ->
            app.saveKey(key)
            onStart()
        })
    }
}

/** What the welcome window shows under its title bar. */
@Composable
internal fun WelcomeContent(initialKey: String, client: GeminiClient, onStart: (String) -> Unit, initialTest: KeyTest? = null) {
    val colors = Kaid.colors
    val s = strings
    var key by remember { mutableStateOf(initialKey) }
    var visible by remember { mutableStateOf(false) }
    var test by remember { mutableStateOf(initialTest) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().background(colors.background), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val logo = remember { AppIcon.painter() }
                if (logo != null) Image(logo, null, Modifier.size(56.dp))
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(s.welcomeTitle, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                    Spacer(Modifier.height(2.dp))
                    Text(s.welcomeSubtitle, color = colors.muted)
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(s.welcomeText, color = colors.text)
            Spacer(Modifier.height(20.dp))
            Text(s.geminiApiKey, fontWeight = FontWeight.SemiBold, color = colors.text)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextInput(
                    key,
                    { key = it.trim(); test = null },
                    Modifier.weight(1f),
                    placeholder = s.keyPlaceholder,
                    monospace = true,
                    password = !visible,
                    onSubmit = { if (key.isNotBlank()) testKey(scope, client, key) { test = it } },
                    trailing = { IconButton(if (visible) Icons.EyeOff else Icons.Eye, if (visible) s.hideKey else s.showKey, onClick = { visible = !visible }, size = 22.dp) },
                )
                Spacer(Modifier.width(8.dp))
                KaidButton(s.testKey, onClick = { testKey(scope, client, key) { test = it } }, enabled = key.isNotBlank() && test != KeyTest.Testing, height = 34.dp, shortcut = "↩")
            }
            Spacer(Modifier.height(8.dp))
            if (test == null) Text(s.pasteKeyHint, color = colors.muted) else KeyTestLine(test, s)
            (test as? KeyTest.Valid)?.let { valid ->
                Spacer(Modifier.height(10.dp))
                Text(s.modelsWithKey, color = colors.muted, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
                Text(valid.models.joinToString(" · "), color = colors.text, fontSize = 12.sp)
            }
            Spacer(Modifier.height(20.dp))
            Text(s.keyStaysHere, color = colors.muted, fontSize = 12.sp)
            Link(s.getKey, onClick = { browse(AI_STUDIO_KEYS) }, fontSize = 12.sp)
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                KaidButton(s.start, onClick = { onStart(key) }, primary = true, enabled = test is KeyTest.Valid, height = 34.dp, modifier = Modifier.width(118.dp))
            }
        }
    }
}
