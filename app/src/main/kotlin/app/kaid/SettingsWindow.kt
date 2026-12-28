package app.kaid

import app.kaid.ui.KaidTitleBar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import app.kaid.core.ImageModels
import app.kaid.core.Language
import app.kaid.core.Settings
import app.kaid.core.ThemeChoice
import app.kaid.core.gemini.GeminiClient
import app.kaid.project.browse
import app.kaid.project.chooseFolder
import app.kaid.project.reveal
import app.kaid.ui.isShortcutPressed
import app.kaid.ui.ChoiceRow
import app.kaid.ui.HoverRow
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.KaidColors
import app.kaid.ui.Link
import app.kaid.ui.TextInput
import app.kaid.ui.ToggleRow
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.VerticallyScrollableContainer
import org.jetbrains.jewel.window.DecoratedWindow
import java.nio.file.Path

/** The sections of the settings. */
internal enum class SettingsSection { Key, Models, Thoughts, Appearance, Storage, Updates }

/** The settings' window: a section at a time, chosen on the left. Escape or ⌘W closes it. */
@Composable
internal fun SettingsWindow(app: KaidApp, dark: Boolean, updates: app.kaid.update.UpdateControls, onClose: () -> Unit) {
    val s = strings
    val state = rememberWindowState(position = WindowPosition(Alignment.Center), size = DpSize(980.dp, 720.dp))
    val appState by app.state.collectAsState()
    val key by app.key.collectAsState()
    DecoratedWindow(
        onCloseRequest = onClose,
        title = s.settingsTitle,
        icon = remember { AppIcon.painter() },
        state = state,
        onPreviewKeyEvent = { event ->
            val close = event.type == KeyEventType.KeyDown && (event.key == Key.Escape || event.isShortcutPressed && event.key == Key.W)
            if (close) onClose()
            close
        },
    ) {
        KaidTitleBar { Text(s.settingsTitle, fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.CenterHorizontally)) }
        SettingsContent(
            settings = appState.settings,
            key = key,
            client = app.client,
            projectsFolder = app.projectsFolder,
            onChange = { change -> app.updateSettings(change) },
            onKey = app::saveKey,
            onAbout = { app.aboutOpen = true },
            updates = updates,
        )
    }
}

/** What the settings' window shows under its title bar. */
@Composable
internal fun SettingsContent(
    settings: Settings,
    key: String?,
    client: GeminiClient,
    projectsFolder: Path,
    onChange: ((Settings) -> Settings) -> Unit,
    onKey: (String?) -> Unit,
    initialSection: SettingsSection = SettingsSection.Key,
    initialTest: KeyTest? = null,
    onAbout: () -> Unit = {},
    updates: app.kaid.update.UpdateControls = app.kaid.update.UpdateControls.NONE,
) {
    val colors = Kaid.colors
    val s = strings
    var section by remember { mutableStateOf(initialSection) }
    Row(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.width(220.dp).fillMaxHeight().background(colors.panel).padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((value, label) in listOf(
                SettingsSection.Key to s.apiKey,
                SettingsSection.Models to s.models,
                SettingsSection.Thoughts to s.thoughtsAndContext,
                SettingsSection.Appearance to s.appearance,
                SettingsSection.Storage to s.storage,
                SettingsSection.Updates to s.updates,
            )) {
                HoverRow(section == value, onClick = { section = value }, modifier = Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 0.dp)) {
                    Text(label, color = colors.text, modifier = Modifier.padding(horizontal = 12.dp), fontWeight = if (section == value) FontWeight.Medium else FontWeight.Normal)
                }
            }
            // At the bottom of the column, discreet: the About window, as the application menu's About item opens it (as in KaSH and KaTTY).
            Spacer(Modifier.weight(1f))
            HoverRow(false, onClick = onAbout, modifier = Modifier.fillMaxWidth().height(28.dp)) {
                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    app.kaid.ui.Icon(app.kaid.ui.Icons.Info, colors.faint, size = 14.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(s.about, color = colors.muted, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.separator))
        val scroll = rememberScrollState()
        VerticallyScrollableContainer(scrollState = scroll, modifier = Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.widthIn(max = 720.dp).padding(horizontal = 32.dp, vertical = 28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                when (section) {
                    SettingsSection.Key -> KeySection(key, client, onKey, initialTest)
                    SettingsSection.Models -> ModelsSection(settings, onChange)
                    SettingsSection.Thoughts -> ThoughtsSection(settings, onChange)
                    SettingsSection.Appearance -> AppearanceSection(settings, onChange)
                    SettingsSection.Storage -> StorageSection(settings, projectsFolder, onChange)
                    SettingsSection.Updates -> {
                        SectionTitle(s.updates, s.versionText(BuildConfig.VERSION, BuildConfig.GIT_COMMIT))
                        // On Linux, whether this copy is installed: only the installed one updates itself.
                        InstallationSection(LocalInstall.current)
                        app.kaid.update.UpdatesSection(settings, updates, onChange)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, text: String?) {
    Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Kaid.colors.text)
    if (text != null) Text(text, color = Kaid.colors.muted)
}

@Composable
private fun KeySection(key: String?, client: GeminiClient, onKey: (String?) -> Unit, initialTest: KeyTest?) {
    val colors = Kaid.colors
    val s = strings
    var editing by remember { mutableStateOf(key == null) }
    var draft by remember { mutableStateOf("") }
    var test by remember { mutableStateOf(initialTest) }
    val scope = rememberCoroutineScope()
    SectionTitle(s.apiKey, s.apiKeyText)
    Text(if (editing) s.newApiKey else s.geminiApiKey, fontWeight = FontWeight.SemiBold, color = colors.text)
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (editing) {
            TextInput(draft, { draft = it.trim(); test = null }, Modifier.weight(1f), placeholder = s.keyPlaceholder, monospace = true, onSubmit = {
                if (draft.isNotBlank()) testKey(scope, client, draft) { result -> test = result; if (result is KeyTest.Valid) { onKey(draft); editing = false } }
            })
            Spacer(Modifier.width(8.dp))
            KaidButton(s.save, onClick = {
                testKey(scope, client, draft) { result -> test = result; if (result is KeyTest.Valid) { onKey(draft); editing = false } }
            }, primary = true, enabled = draft.isNotBlank(), height = 34.dp, shortcut = "↩")
            if (key != null) {
                Spacer(Modifier.width(8.dp))
                KaidButton(s.cancel, onClick = { editing = false; draft = ""; test = null }, height = 34.dp)
            }
        } else {
            Box(Modifier.weight(1f).height(34.dp).background(colors.panel, RoundedCornerShape(4.dp)).border(1.dp, colors.control, RoundedCornerShape(4.dp)).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                Text("•".repeat(36), color = colors.muted, fontSize = 12.sp)
            }
            Spacer(Modifier.width(8.dp))
            KaidButton(s.edit, onClick = { editing = true; draft = "" }, height = 34.dp)
        }
    }
    if (key == null && !editing) Text(s.keyNone, color = colors.muted)
    KeyTestLine(test, s)
    if (!editing && key != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KaidButton(s.testKey, onClick = { testKey(scope, client, key) { test = it } }, height = 30.dp)
            KaidButton(s.deleteKey, onClick = { onKey(null); editing = true; test = null }, height = 30.dp)
        }
    }
    Spacer(Modifier.height(6.dp))
    Link(s.manageKeys, onClick = { browse(AI_STUDIO_KEYS) })
}

@Composable
private fun ModelsSection(settings: Settings, onChange: ((Settings) -> Settings) -> Unit) {
    val colors = Kaid.colors
    val s = strings
    SectionTitle(s.models, s.modelsText)
    for (model in ImageModels.all) {
        // A model that KaID no longer offers is the default one.
        val selected = ImageModels.of(settings.defaultModel).id == model.id
        Column(
            Modifier.fillMaxWidth()
                .background(if (selected) colors.selection else colors.background, RoundedCornerShape(6.dp))
                .border(1.dp, if (selected) KaidColors.Accent else colors.control, RoundedCornerShape(6.dp))
                .clickable { onChange { it.copy(defaultModel = model.id) } }
                .padding(14.dp),
        ) {
            Text(model.label, fontWeight = FontWeight.SemiBold, color = colors.text)
            Text(model.id, color = colors.muted, fontSize = 11.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            Spacer(Modifier.height(4.dp))
            Text(s.modelCapabilities(model.id), color = colors.text, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ThoughtsSection(settings: Settings, onChange: ((Settings) -> Settings) -> Unit) {
    val s = strings
    SectionTitle(s.thoughtsAndContext, null)
    ToggleRow(s.showThoughtsDefault, s.showThoughtsDefaultSub, settings.showThoughts, { v -> onChange { it.copy(showThoughts = v) } }, extra = s.thoughtsOnlyHigh)
    ToggleRow(s.keepThoughts, s.keepThoughtsSub, settings.keepThoughts, { v -> onChange { it.copy(keepThoughts = v) } })
    Spacer(Modifier.height(6.dp))
    Text(s.childContext, fontWeight = FontWeight.SemiBold, color = Kaid.colors.text)
    Text(s.childContextText, color = Kaid.colors.muted)
}

@Composable
private fun AppearanceSection(settings: Settings, onChange: ((Settings) -> Settings) -> Unit) {
    val s = strings
    SectionTitle(s.appearance, null)
    Text(s.appearance, fontWeight = FontWeight.SemiBold, color = Kaid.colors.text, fontSize = 12.sp)
    ChoiceRow(
        listOf(ThemeChoice.Light, ThemeChoice.Dark, ThemeChoice.System), settings.theme, { v -> onChange { it.copy(theme = v) } },
        label = { when (it) { ThemeChoice.Light -> s.themeLight; ThemeChoice.Dark -> s.themeDark; ThemeChoice.System -> s.themeSystem } },
        height = 30.dp, minWidth = 90.dp,
    )
    Spacer(Modifier.height(6.dp))
    Text(s.languageLabel, fontWeight = FontWeight.SemiBold, color = Kaid.colors.text, fontSize = 12.sp)
    ChoiceRow(
        listOf<Language?>(Language.French, Language.English, null), settings.language, { v -> onChange { it.copy(language = v) } },
        label = { when (it) { Language.French -> "Français"; Language.English -> "English"; null -> s.languageSystem } },
        height = 30.dp, minWidth = 90.dp,
    )
}

@Composable
private fun StorageSection(settings: Settings, projectsFolder: Path, onChange: ((Settings) -> Settings) -> Unit) {
    val colors = Kaid.colors
    val s = strings
    SectionTitle(s.storage, s.storageText)
    Text(s.projectsFolder, fontWeight = FontWeight.SemiBold, color = colors.text)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(34.dp).background(colors.panel, RoundedCornerShape(4.dp)).border(1.dp, colors.control, RoundedCornerShape(4.dp)).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
            Text(projectsFolder.toString(), color = colors.text, fontSize = 12.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        KaidButton(s.change, onClick = {
            chooseFolder(s.projectsFolder, projectsFolder)?.let { folder -> onChange { it.copy(projectsFolder = folder.toString()) } }
        }, height = 34.dp)
        Spacer(Modifier.width(8.dp))
        KaidButton(s.open, onClick = { reveal(projectsFolder) }, height = 34.dp)
    }
}
