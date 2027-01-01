package app.kaid.ui

import app.kaid.APP_NAME_MEANING
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import app.kaid.core.Language
import app.kaid.core.Operation
import java.util.Locale

/**
 * The texts of KaID's interface, in each of its languages ([French], [English]): one property or function per text, grouped by screen. A text that
 * says a number is a function, which knows the language's plural.
 */
internal interface Strings {
    val language: Language

    // The title bar and the project's menu.
    val toggleTheme: String
    val settings: String
    val projectMenu: String
    val newProject: String
    val openProject: String
    val renameProject: String
    val recentProjects: String
    val projectsInFolder: String
    val revealProject: String
    val closeWindow: String
    val untitledProject: String
    val projectName: String
    val create: String
    val rename: String
    val cancel: String
    val close: String
    val ok: String
    fun projectExists(name: String): String

    // The tree.
    val tree: String
    val newDiscussion: String
    fun expandCollapse(name: String): String
    fun prompts(count: Int): String
    fun images(count: Int): String
    fun discussions(count: Int): String
    fun strips(count: Int): String
    fun fromImage(number: Int): String
    val noDiscussion: String
    val noDiscussionHint: String
    val noDiscussionTreeHint: String
    fun operation(operation: Operation): String
    val stripFromImage: String
    val stripFromImageButton: String
    val chooseImages: String
    fun notImages(names: List<String>): String
    val importedFile: String

    // The viewer.
    val actionsOnImage: String
    val actionsFromRootImage: String
    val escapeKey: String
    fun discussionImage(number: Int): String
    val variation: String
    val maskEdit: String
    val layers: String
    val segment: String
    val upscale: String
    fun requires(tool: String, model: String): String
    fun imageOf(number: Int, count: Int): String
    fun version(letter: Char): String
    val showSegmentation: String
    val generating: String
    val discussion: String
    fun nextImage(number: Int): String
    val branchPoint: String
    fun versionsOf(number: Int): String
    val continuation: String
    fun retainedHint(letter: Char): String
    val waitingVersionsHint: String
    fun waitingPartsHint(layers: Boolean): String
    fun retainedPartHint(layers: Boolean, name: String): String
    val imagesOfStrip: String
    val generatedFromScratch: String
    val noImage: String
    val deleteVersion: String
    val deleteLayer: String
    val deleteObject: String
    val showLayer: String
    val showObject: String
    val deleteImageAndAfter: String
    val deleteRootImage: String
    val exportImage: String
    val zoomTitle: String
    val zoomIn: String
    val zoomOut: String
    val zoomFit: String
    val zoomActual: String
    val export: String
    val copyPrompt: String
    val retainThisVersion: String

    // The composer.
    val generationType: String
    val parallelImages: String
    fun generateAgain(count: Int): String
    fun generateVersions(count: Int): String
    val parallelVersions: String
    val newPromptFromScratch: String
    fun independentCalls(count: Int): String
    val singleCallNoContext: String
    fun previousPrompts(count: Int): String
    fun parallelCalls(count: Int): String
    fun contextRootHistory(count: Int): String
    fun generateImages(count: Int): String
    val generate: String
    val newBranchFrom: String
    val newChildContext: String
    fun createChild(versions: Int): String
    val newImageAfter: String
    fun newImageAfterVersion(letter: Char): String
    fun newBranchFromVersion(letter: Char): String
    fun newImageAfterPart(layers: Boolean, name: String): String
    fun newBranchFromPart(layers: Boolean, name: String): String
    fun siblingPartNote(number: Int, layers: Boolean, retained: String, chosen: String, under: Int?): String
    val createBranch: String
    val cutAndGenerate: String
    val createSiblingBranch: String
    fun withVersions(label: String, versions: Int): String
    fun contextExchanges(count: Int): String
    fun cutNote(next: Int, last: Int, title: String): String
    fun originBranchNote(strip: String): String
    fun backToParentStrip(strip: String): String
    val clickToCopyPrompt: String
    val promptCopied: String
    fun backToDiscussion(discussion: String): String
    fun siblingNote(number: Int, retained: Char, chosen: Char, under: Int?): String
    val promptPlaceholderRoot: String
    val promptPlaceholderChild: String
    val promptPlaceholderStrip: String
    val prompt: String

    // The right panel.
    val nodePanel: String
    val tabParams: String
    val tabThoughts: String
    val tabInfo: String
    val model: String
    val format: String
    val landscape: String
    val portrait: String
    val noSuchFormat: String
    val customFormat: String
    val customFormatHint: String
    val customWidth: String
    val customHeight: String
    val customInvalid: String
    val commonFormats: String
    fun presetName(key: String): String
    val canvasSizes: String
    fun formatNeeds2K(model: String): String
    val resolution: String
    val thinkingLevel: String
    val showThoughts: String
    val showThoughtsSub: String
    val thoughtsOnlyHigh: String
    val transparentBackground: String
    val transparentSub: String
    fun modelRequired(model: String): String
    val browse: String
    val thoughtsEnabled: String
    val thoughtsDisabled: String
    val thoughtsHidden: String
    val noThoughts: String
    val interimImage: String
    val type: String
    val context: String
    fun contextValue(count: Int): String
    val contextRoot: String
    val size: String
    val created: String
    // What the calls cost (Costs.kt).
    fun money(dollars: Double): String
    val cost: String
    fun callOfImages(cost: String, images: Int): String
    fun stepCost(prompt: Boolean): String
    fun treeCost(root: Boolean): String
    fun costOfCalls(cost: String, calls: Int): String
    val costTooltip: String
    fun modelHint(id: String): String
    fun modelCapabilities(id: String): String

    // The node's menu.
    val createVariation: String
    val editWithMask: String
    val decomposeLayers: String
    val segmentObjects: String
    val duplicateBranch: String
    val renameNode: String
    val deleteNode: String
    val deleteDiscussion: String
    val copyName: String
    fun confirmDelete(name: String): String
    val delete: String

    /** The menu of several nodes chosen together in the tree (⌘-click, ⇧-click), [count] being 2 or more. */
    fun exportImages(count: Int): String
    fun deleteNodes(count: Int): String
    fun confirmDeleteNodes(count: Int): String
    fun imagesExported(count: Int): String
    fun copyOf(name: String): String

    // The generation.
    fun thinkingAndDrawing(model: String): String
    val liveThoughts: String
    fun seconds(count: Long): String

    // The errors.
    val errorInvalidKey: String
    val errorInvalidKeyText: String
    val openSettings: String
    val errorRateLimit: String
    val errorRateLimitText: String
    fun retryIn(seconds: Long): String
    val errorNoImage: String
    fun errorNoImageText(reason: String?): String
    val editPrompt: String
    val errorOffline: String
    val errorOfflineText: String
    val retry: String
    val errorCredit: String
    val errorCreditText: String
    val errorOther: String
    fun failedCalls(failed: Int, count: Int): String
    val dismiss: String

    // The new discussion's window.
    val newDiscussionHint: String
    val newDiscussionPlaceholder: String
    fun parallelCallsPreview(count: Int): String

    // The mask editor.
    val maskEditorTitle: String
    val maskEditText: String
    val backToVariation: String
    val attachFiles: String
    val dropFiles: String
    val promptFiles: String
    fun openFile(name: String): String
    fun removeFile(name: String): String
    fun cannotOpenFile(name: String): String
    fun fileNotTaken(model: String): String
    fun filesNotTaken(model: String): String
    fun tooManyImages(model: String, max: Int): String
    fun filesTooBig(megabytes: Long): String
    val setByTool: String
    val formatOfImage: String
    val upscaleSizes: String
    val brush: String
    val rectangle: String
    val ellipse: String
    val lasso: String
    val objectClick: String
    val add: String
    val subtract: String
    val invertSelection: String
    val clearAll: String
    val undo: String
    val redo: String
    val viewImageAndMask: String
    val viewBinaryMask: String
    val brushSize: String
    val hardness: String
    val selections: String
    fun selectionName(number: Int): String
    val newSelection: String
    val deleteSelection: String
    val showHide: String
    fun baseImageOk(width: Int, height: Int): String
    fun baseImageTooBig(width: Int, height: Int, toWidth: Int, toHeight: Int): String
    fun baseImageTooSmall(width: Int, height: Int): String
    val whatToChange: String
    val apply: String
    fun applyVersions(versions: Int): String
    val maskEmpty: String
    val maskNotNative: String
    fun zoom(percent: Int): String
    val panHint: String
    val clickAnObject: String
    val findingObject: String
    fun objectFound(name: String): String

    // The results' panels.
    val segmentationTitle: String
    val segmentationText: String
    val segmentationHint: String
    val markObject: String
    val useAsMask: String
    fun createNodes(count: Int): String
    val addToStrip: String
    val layersTitle: String
    val layersText: String
    val layerBackground: String
    val layerRgba: String
    val exportLayeredSvg: String
    val exportPngs: String
    fun exportLayersSvg(count: Int): String
    fun exportPngsCount(count: Int): String
    val layersFrame: String
    val objectsFrame: String
    fun layersOf(number: Int): String
    fun objectsOf(number: Int): String
    val upscaleTitle: String
    val outpaint: String
    val outpaintText: String
    val outpaintFrame: String
    val outpaintHorizontal: String
    val outpaintVertical: String
    val outpaintAnchor: String
    val outpaintToFormat: String
    fun outpaintSize(width: Int, height: Int, newWidth: Int, newHeight: Int): String
    fun outpaintSent(width: Int, height: Int): String
    val outpaintNothing: String
    val outpaintTooElongated: String
    val outpaintPlaceholder: String
    fun runOutpaint(versions: Int): String
    val upscaleText: String
    val before: String
    val after: String
    val compare: String
    fun upscaleNote(fromW: Int, fromH: Int, toW: Int, toH: Int): String
    val upscale8kNeeds2k: String
    fun runUpscale(target: String): String
    val running: String
    val instructions: String
    val instructionsPlaceholder: String
    val run: String
    fun objectNumber(number: Int): String
    fun layerNumber(number: Int): String
    val selectAll: String

    // The settings.
    val settingsTitle: String
    val apiKey: String
    val apiKeyText: String
    val geminiApiKey: String
    val newApiKey: String
    val edit: String
    val save: String
    val testKey: String
    val deleteKey: String
    val manageKeys: String
    val keyValid: String
    fun keyValidModels(count: Int): String
    val keyRefused: String
    val keyTesting: String
    val keyNone: String
    val keyOffline: String
    val models: String
    val modelsText: String
    val thoughtsAndContext: String
    val showThoughtsDefault: String
    val showThoughtsDefaultSub: String
    val keepThoughts: String
    val keepThoughtsSub: String
    val childContext: String
    val childContextText: String
    val appearance: String
    val themeLight: String
    val themeDark: String
    val themeSystem: String
    val languageLabel: String
    val languageSystem: String
    val storage: String
    val storageText: String
    val projectsFolder: String
    val change: String
    val open: String

    // The welcome window.
    val welcomeTitle: String
    val welcomeSubtitle: String
    val welcomeText: String
    val pasteKeyHint: String
    val keyPlaceholder: String
    val showKey: String
    val hideKey: String
    val modelsWithKey: String
    val keyStaysHere: String
    val getKey: String
    val start: String

    // The About window.
    val about: String
    fun versionText(version: String, commit: String): String
    fun committed(date: String): String
    fun branch(name: String): String
    fun logo(name: String): String
    val madeBy: String

    /** The keys of the shortcuts on Windows and Linux, as their keyboards write them (`systemKeys`). */
    val shiftKey: String
    val enterKey: String
    val backspaceKey: String

    // The updates of KaID (the settings' Mises à jour, the title bar, About), as KaSH's
    val updates: String
    val checkNow: String
    val downloadNow: String
    val restartToUpdate: String
    val releaseNotes: String
    val releasesPage: String
    val checkForUpdates: String
    val hourly: String
    val daily: String
    val weekly: String
    val manually: String
    val updateCheckHint: String
    val whenUpdateFound: String
    val notifyUpdate: String
    val downloadUpdate: String
    val installOnQuit: String
    val updateActionHint: String
    val setByOrganization: String
    val updatesNotChecked: String
    val checkingForUpdates: String

    /** KaID is up to date, [checked] being when it looked ([checkedToday], [checkedOn]). */
    fun upToDate(checked: String): String
    fun checkedToday(time: String): String
    fun checkedOn(date: String, time: String): String
    fun updateAvailable(version: String): String
    fun downloadingUpdate(version: String, percent: Int): String
    fun updateReadyOnQuit(version: String): String
    fun updateReady(version: String): String
    fun updateFailed(reason: String): String
    val updateUnreachable: String
    fun updateInvalidManifest(detail: String): String
    fun updateRefused(detail: String): String
    fun updateDownloadFailed(detail: String?): String
    fun updateOtherFailure(detail: String): String
    fun updateNotInstalled(version: String): String
    fun updateInstallFailed(version: String?, code: String?, log: String): String
    val updatesNotPackaged: String
    val updatesTranslocated: String
    val updatesReadOnly: String
    val updatesDisabled: String
    fun downloadKaid(version: String): String
    fun restartToInstall(version: String): String

    // The installation on Linux (KaSH's): an unpacked archive installs itself, and the installed copy is uninstalled from the settings.
    val installation: String
    val installTitle: String
    fun installBody(running: String, app: String): String
    val replaceTitle: String
    fun replaceBody(installed: String?, version: String?, app: String): String
    val notNow: String
    val install: String
    val replace: String
    val installingTitle: String
    fun installingBody(app: String): String
    val installFailedTitle: String
    fun installNotKaid(path: String): String
    fun installRunning(path: String): String
    fun installCopyFailed(path: String, detail: String): String
    fun installedIn(app: String): String
    fun notInstalled(running: String): String
    val installKaid: String
    val replaceKaid: String
    val uninstallKaid: String
    val uninstallTitle: String
    fun uninstallBody(app: String, data: String?): String
    val uninstallConfirm: String
    fun uninstallRunning(path: String): String
}

/** The language's plural: one, or more. */
private fun plural(count: Int, one: String, many: String, french: Boolean): String =
    "$count " + if (french && count < 2 || !french && count == 1) one else many

/** The system that KaID runs on, for the few texts that name its parts (the Finder, the keychain). */
private val onMac = System.getProperty("os.name").startsWith("Mac")
private val onWindows = System.getProperty("os.name").startsWith("Windows")
private val onLinux = System.getProperty("os.name").startsWith("Linux")

internal object French : Strings {
    override val language = Language.French

    override val toggleTheme = "Basculer le thème clair ou sombre"
    override val settings = "Réglages"
    override val projectMenu = "Projets"
    override val newProject = "Nouveau projet…"
    override val openProject = "Ouvrir un projet…"
    override val renameProject = "Renommer le projet…"
    override val recentProjects = "Récents"
    override val projectsInFolder = "Dans le dossier des projets"
    override val revealProject = when {
        onMac -> "Afficher dans le Finder"
        onWindows -> "Afficher dans l'Explorateur"
        else -> "Afficher dans le gestionnaire de fichiers"
    }
    override val closeWindow = "Fermer la fenêtre"
    override val untitledProject = "Sans titre"
    override val projectName = "Nom du projet"
    override val create = "Créer"
    override val rename = "Renommer"
    override val cancel = "Annuler"
    override val close = "Fermer"
    override val ok = "OK"
    override fun projectExists(name: String) = "Un dossier « $name » existe déjà."

    override val tree = "Arborescence des bandes"
    override val newDiscussion = "Nouvelle discussion"
    override fun expandCollapse(name: String) = "Déplier ou replier $name"
    override fun prompts(count: Int) = plural(count, "prompt", "prompts", true)
    override fun images(count: Int) = plural(count, "image", "images", true)
    override fun discussions(count: Int) = plural(count, "discussion", "discussions", true)
    override fun strips(count: Int) = plural(count, "bande", "bandes", true)
    override fun fromImage(number: Int) = "↳ image $number"
    override val noDiscussion = "Aucune discussion"
    override val noDiscussionHint = "Crée une discussion avec le bouton +, ou écris un prompt ci-dessous."
    override val noDiscussionTreeHint = "Crée une discussion avec le bouton +, ou écris un prompt ci-dessous. Le bouton de l'image part d'une image à toi, dans une nouvelle bande."
    override val stripFromImage = "Nouvelle bande depuis une image…"
    override val stripFromImageButton = "Partir d'une image…"
    override val chooseImages = "Choisis les images des nouvelles bandes"
    override fun notImages(names: List<String>) =
        if (names.size == 1) "${names.single()} n'est pas une image que KaID sait lire." else "Ce ne sont pas des images que KaID sait lire : ${names.joinToString()}."
    override val importedFile = "Fichier"
    override fun operation(operation: Operation) = when (operation) {
        Operation.Generation -> "Génération"
        Operation.Variation -> "Variation"
        Operation.MaskEdit -> "Édition par masque"
        Operation.Layers -> "Couches"
        Operation.Segmentation -> "Segmentation"
        Operation.Upscaling -> "Upscaling"
        Operation.Outpaint -> "Extension du cadre"
        Operation.Import -> "Image importée"
    }

    override val actionsOnImage = "Actions sur cette image"
    override val actionsFromRootImage = "Depuis cette image (nœud enfant) :"
    override val escapeKey = "Échap"
    override fun discussionImage(number: Int) = "Image $number de la discussion"
    override val variation = "Variation"
    override val maskEdit = "Éditer avec un masque"
    override val layers = "Couches"
    override val segment = "Segmenter"
    override val upscale = "Upscaler"
    override fun requires(tool: String, model: String) = "$tool : indisponible avec $model (Nano Banana 3 requis)"
    override fun imageOf(number: Int, count: Int) = "Image $number sur $count"
    override fun version(letter: Char) = "version $letter"
    override val showSegmentation = "Afficher la segmentation"
    override val generating = "Génération en cours…"
    override val discussion = "Discussion"
    override fun nextImage(number: Int) = "+ image $number"
    override val branchPoint = "La prochaine image part d'ici, en branche"
    override fun versionsOf(number: Int) = "Versions de l'image $number"
    override val continuation = "suite"
    override fun retainedHint(letter: Char) =
        "La version $letter est celle de la suite : c'est elle qui s'affiche dans la bande. Partir d'une autre version crée un nœud frère."
    override val waitingVersionsHint = "Les versions attendent. Celle que tu prolonges devient l'image de la bande, les autres restent consultables ici."
    override fun waitingPartsHint(layers: Boolean) = if (layers) {
        "Les couches attendent. Celle que tu prolonges devient l'image de la bande, les autres restent consultables ici."
    } else {
        "Les objets attendent. Celui que tu prolonges devient l'image de la bande, les autres restent consultables ici."
    }
    override fun retainedPartHint(layers: Boolean, name: String) = if (layers) {
        "La couche « $name » est celle de la suite : c'est elle qui s'affiche dans la bande. Partir d'une autre couche crée un nœud frère."
    } else {
        "L'objet « $name » est celui de la suite : c'est lui qui s'affiche dans la bande. Partir d'un autre objet crée un nœud frère."
    }
    override val imagesOfStrip = "Images de la bande"
    override val generatedFromScratch = "générées de zéro"
    override val noImage = "Aucune image"
    override val deleteVersion = "Supprimer cette version"
    override val deleteLayer = "Supprimer cette couche"
    override val deleteObject = "Supprimer cet objet"
    override val showLayer = "Afficher cette couche"
    override val showObject = "Afficher cet objet"
    override val deleteImageAndAfter = "Supprimer cette image et la suite"
    override val deleteRootImage = "Supprimer cette image et ses branches"
    override val exportImage = "Exporter l'image…"
    override val zoomTitle = "Image"
    override val zoomIn = "Zoomer"
    override val zoomOut = "Dézoomer"
    override val zoomFit = "Ajuster"
    override val zoomActual = "Taille réelle"
    override val export = "Exporter"
    override val copyPrompt = "Copier le prompt"
    override val retainThisVersion = "Afficher cette version dans la bande"

    override val generationType = "Type de génération"
    override val parallelImages = "Images en parallèle"
    override fun generateAgain(count: Int) = if (count == 1) "Générer 1 nouvelle image" else "Générer $count nouvelles images"
    override fun generateVersions(count: Int) = if (count == 1) "Générer 1 nouvelle version" else "Générer $count nouvelles versions"
    override val parallelVersions = "Versions en parallèle"
    override val newPromptFromScratch = "Nouveau prompt, à partir de zéro"
    override fun independentCalls(count: Int) = "$count appels indépendants, lancés en parallèle, même prompt et mêmes paramètres"
    override val singleCallNoContext = "Un seul appel, sans contexte : seul le prompt compte"
    override fun previousPrompts(count: Int) =
        if (count == 1) "Contexte : le prompt précédent et ses pièces jointes, sans son image" else "Contexte : les $count prompts précédents et leurs pièces jointes, sans leurs images"
    override fun parallelCalls(count: Int) = "$count appels en parallèle"
    override fun contextRootHistory(count: Int) =
        if (count == 1) "Le prompt, après le précédent (sans image)" else "Le prompt, après les $count précédents (sans images)"
    override fun generateImages(count: Int) = if (count > 1) "Générer $count images" else "Générer"
    override val generate = "Générer"
    override val newBranchFrom = "Nouvelle branche depuis cette image"
    override val newChildContext = "Crée un nœud enfant, la discussion ne change pas"
    override fun createChild(versions: Int) = withVersions("Éditer", versions)
    override val newImageAfter = "Nouvelle image à la suite de cette image"
    override fun newImageAfterVersion(letter: Char) = "Nouvelle image à la suite de la version $letter de cette image"
    override fun newBranchFromVersion(letter: Char) = "Nouvelle branche depuis la version $letter de cette image"
    override fun newImageAfterPart(layers: Boolean, name: String) =
        "Nouvelle image à la suite de " + (if (layers) "la couche" else "l'objet") + " « $name » de cette image"
    override fun newBranchFromPart(layers: Boolean, name: String) =
        "Nouvelle branche depuis " + (if (layers) "la couche" else "l'objet") + " « $name » de cette image"
    override fun siblingPartNote(number: Int, layers: Boolean, retained: String, chosen: String, under: Int?) =
        (if (layers) "Cette couche n'est pas celle" else "Cet objet n'est pas celui") + " de la suite de la bande. Générer coupe la bande avant " +
            "l'image $number : " + (if (layers) "les couches" else "les objets") + " « $retained » et « $chosen » deviennent la première image de " +
            "deux nœuds frères, sous " + (under?.let { "l'image $it" } ?: "le nœud parent") + "."
    override val createBranch = "Créer une branche"
    override val cutAndGenerate = "Couper et générer"
    override val createSiblingBranch = "Créer une branche sœur"
    override fun withVersions(label: String, versions: Int) = if (versions > 1) "$label · $versions versions" else label
    override fun contextExchanges(count: Int) = "Contexte : historique de la branche, ${plural(count, "échange", "échanges", true)}"
    override val clickToCopyPrompt = "Cliquer pour copier le prompt"
    override val promptCopied = "Prompt copié"
    override fun backToParentStrip(strip: String) = "Revenir à « $strip », à l'image d'où part cette bande"
    override fun backToDiscussion(discussion: String) = "Revenir à la discussion « $discussion »"
    override fun originBranchNote(strip: String) =
        "La bande n'est pas modifiée : ta nouvelle branche part de la même image, à côté de « $strip »."
    override fun cutNote(next: Int, last: Int, title: String) =
        "Cette image n'est pas la dernière de la bande. La bande sera coupée : " +
            (if (last > next) "les images $next à $last deviennent" else "l'image $next devient") +
            " un nœud « $title », frère de ta nouvelle branche."
    override fun siblingNote(number: Int, retained: Char, chosen: Char, under: Int?) =
        "Cette version n'est pas celle de la suite de la bande. Générer coupe la bande avant l'image $number : les versions $retained et $chosen " +
            "deviennent la première image de deux nœuds frères, sous " + (under?.let { "l'image $it" } ?: "le nœud parent") + "."
    override val promptPlaceholderRoot = "Écris un prompt. Les images partent de zéro…"
    override val promptPlaceholderChild = "Décris la variation ou la modification à générer à partir de cette image…"
    override val promptPlaceholderStrip = "Décris la modification ou la variation à générer à partir de cette image…"
    override val prompt = "Prompt"

    override val nodePanel = "Panneau du nœud"
    override val tabParams = "Paramètres"
    override val tabThoughts = "Pensées"
    override val tabInfo = "Infos"
    override val model = "Modèle"
    override val format = "Format"
    override val landscape = "Paysage"
    override val portrait = "Portrait"
    override val noSuchFormat = "L'API n'a pas ce format"
    override val customFormat = "Personnalisé"
    override val customFormatHint =
        "Un format que l'API n'a pas, comme 63 × 88 pour une carte de poker : seules ses proportions comptent (millimètres, pouces ou pixels)"
    override val customWidth = "L"
    override val customHeight = "H"
    override val customInvalid = "Deux nombres positifs, d'un format d'au plus 8:1"
    override val commonFormats = "Formats courants"
    override fun presetName(key: String) = when (key) {
        "poker" -> "Carte de poker"
        "bridge" -> "Carte de bridge"
        "tarot" -> "Carte de tarot"
        "a4" -> "Feuille A4"
        else -> key
    }
    override val canvasSizes = "Une première image d'un format personnalisé va jusqu'à 2K ; ses variations vont plus haut"
    override fun formatNeeds2K(model: String) = "Un format plus allongé que 4:1 se dessine en 2K, que $model ne fait pas"
    override val resolution = "Résolution (image_size)"
    override val thinkingLevel = "Niveau de réflexion (thinking_level)"
    override val showThoughts = "Afficher les pensées"
    override val showThoughtsSub = "include_thoughts : résumés de réflexion"
    override val thoughtsOnlyHigh = "Le modèle n'en donne qu'au niveau high"
    override val transparentBackground = "Fond transparent"
    override val transparentSub = "background : transparent (PNG RGBA)"
    override fun modelRequired(model: String) = "$model requis"
    override val browse = "Parcourir…"
    override val thoughtsEnabled = "activé pour ce nœud"
    override val thoughtsDisabled = "désactivé"
    override val thoughtsHidden = "Les pensées sont masquées. Active « Afficher les pensées » dans l'onglet Paramètres avant de lancer une génération."
    override val noThoughts = "Le modèle n'a pas donné de pensées pour cette image. Il n'en donne qu'au niveau de réflexion high."
    override val interimImage = "Image intermédiaire"
    override val type = "Type"
    override val context = "Contexte"
    override fun contextValue(count: Int) = "Historique de la branche, ${plural(count, "échange", "échanges", true)}"
    override val contextRoot = "Le prompt seul"
    override val size = "Taille"
    override val created = "Créée"
    override fun money(dollars: Double) = String.format(Locale.FRANCE, if (dollars < 1) "%.3f $" else "%.2f $", dollars)
    override val cost = "Coût"
    override fun callOfImages(cost: String, images: Int) = "$cost, un appel pour $images images"
    override fun stepCost(prompt: Boolean) = if (prompt) "Ce prompt" else "Cette étape"
    override fun treeCost(root: Boolean) = if (root) "Discussion" else "Avec la suite"
    override fun costOfCalls(cost: String, calls: Int) = "$cost · " + plural(calls, "appel", "appels", true)
    override val costTooltip = "Coût des appels de ce nœud et de tout ce qui en part, aux prix actuels de Google"
    override fun modelHint(id: String) = when (id) {
        "gemini-nano-banana-3" -> "couches, objets, 8K"
        else -> "le plus rapide"
    }
    override fun modelCapabilities(id: String) = when (id) {
        "gemini-nano-banana-3" -> "Génération, édition, couches, segmentation, upscaling jusqu'à 8K"
        else -> "Génération et édition rapides, 1K"
    }

    override val createVariation = "Créer une variation"
    override val editWithMask = "Éditer avec un masque…"
    override val decomposeLayers = "Décomposer en couches"
    override val segmentObjects = "Segmenter les objets"
    override val duplicateBranch = "Dupliquer la branche"
    override val renameNode = "Renommer"
    override val deleteNode = "Supprimer le nœud et ses enfants"
    override val deleteDiscussion = "Supprimer la discussion"
    override val copyName = "Nom du nœud"
    override fun confirmDelete(name: String) = "Supprimer « $name » et tout ce qui en part ? Ses images seront effacées du projet."
    override val delete = "Supprimer"
    override fun exportImages(count: Int) = "Exporter les $count images…"
    override fun deleteNodes(count: Int) = "Supprimer les $count nœuds"
    override fun confirmDeleteNodes(count: Int) = "Supprimer ces $count nœuds et tout ce qui en part ? Leurs images seront effacées du projet."
    override fun imagesExported(count: Int) = if (count == 1) "1 image exportée" else "$count images exportées"
    override fun copyOf(name: String) = "$name (copie)"

    override fun thinkingAndDrawing(model: String) = "$model réfléchit et dessine…"
    override val liveThoughts = "Pensées, en direct"
    override fun seconds(count: Long) = "$count s"

    override val errorInvalidKey = "Clé d'API refusée"
    override val errorInvalidKeyText = "Google a rejeté la clé enregistrée. Elle a peut-être été révoquée ou appartient à un projet désactivé."
    override val openSettings = "Ouvrir les réglages"
    override val errorRateLimit = "Limite de requêtes atteinte"
    override val errorRateLimitText = "Trop de générations en peu de temps. KaID peut relancer l'appel automatiquement."
    override fun retryIn(seconds: Long) = "Réessayer dans $seconds s"
    override val errorNoImage = "Image non générée"
    override fun errorNoImageText(reason: String?) =
        "Le modèle n'a pas renvoyé d'image pour ce prompt" + (reason?.let { " ($it)" } ?: "") + "."
    override val editPrompt = "Modifier le prompt"
    override val errorOffline = "Hors ligne"
    override val errorOfflineText = "Impossible de joindre l'API Gemini. Les nœuds existants restent consultables."
    override val retry = "Réessayer"
    override val errorCredit = "Crédit épuisé"
    override val errorCreditText = "Le crédit prépayé du projet Google est épuisé. Recharge-le dans Google AI Studio avant de relancer."
    override val errorOther = "Erreur de l'API"
    override fun failedCalls(failed: Int, count: Int) = if (count > 1) "$failed appel(s) sur $count ont échoué." else ""
    override val dismiss = "Fermer"

    override val newDiscussionHint = "Écris son premier prompt ci-dessous : ses paramètres et ses images de référence sont dans le panneau de droite."
    override val newDiscussionPlaceholder = "Un phare breton au crépuscule, mer calme, lumière dorée"
    override fun parallelCallsPreview(count: Int) =
        if (count > 1) "× $count appels indépendants, lancés en parallèle" else "1 appel"

    override val maskEditorTitle = "Éditer avec un masque"
    override val maskEditText = "Dessine la zone sur l'image, puis dis ce qui doit y changer."
    override val backToVariation = "Revenir à une variation"
    override val attachFiles = "Ajouter des fichiers au prompt"
    override val dropFiles = "Dépose les fichiers ici : ils partiront avec le prompt"
    override val promptFiles = "Fichiers"
    override fun openFile(name: String) = "Ouvrir « $name »"
    override fun removeFile(name: String) = "Retirer « $name »"
    override fun cannotOpenFile(name: String) = "Impossible d'ouvrir « $name »"
    override fun fileNotTaken(model: String) = "$model ne lit pas ce type de fichier"
    override fun filesNotTaken(model: String) = "$model ne lit pas les fichiers en rouge : retire-les, ou choisis un autre modèle."
    override fun tooManyImages(model: String, max: Int) = "$model prend au plus $max images avec un prompt."
    override fun filesTooBig(megabytes: Long) = "Les fichiers dépassent $megabytes Mo, ce qu'un appel envoie au plus : retires-en."
    override val setByTool = "Fixé par l'outil"
    override val formatOfImage = "L'outil garde le format de l'image"
    override val upscaleSizes = "Plus grande que l'image seulement, et 8K depuis une image d'au moins 2K"
    override val brush = "Pinceau"
    override val rectangle = "Rectangle"
    override val ellipse = "Ellipse"
    override val lasso = "Lasso"
    override val objectClick = "Objet (segmentation IA)"
    override val add = "Ajouter"
    override val subtract = "Soustraire"
    override val invertSelection = "Inverser la sélection"
    override val clearAll = "Tout effacer"
    override val undo = "Annuler"
    override val redo = "Rétablir"
    override val viewImageAndMask = "Image et masque"
    override val viewBinaryMask = "Masque binaire"
    override val brushSize = "Taille"
    override val hardness = "Dureté"
    override val selections = "Sélections"
    override fun selectionName(number: Int) = "Sélection $number"
    override val newSelection = "Nouvelle sélection"
    override val deleteSelection = "Supprimer la sélection"
    override val showHide = "Masquer ou afficher"
    override fun baseImageOk(width: Int, height: Int) = "Image de base, $width × $height : sous la limite de 2K des éditions par masque."
    override fun baseImageTooBig(width: Int, height: Int, toWidth: Int, toHeight: Int) =
        "Image de base de $width × $height, au-delà de la limite de 2K des éditions par masque : elle sera envoyée en $toWidth × $toHeight."
    override fun baseImageTooSmall(width: Int, height: Int) = "Image de base de $width × $height : l'API demande au moins 512 × 512."
    override val whatToChange = "Que faut-il changer dans la zone ?"
    override val apply = "Appliquer"
    override fun applyVersions(versions: Int) = if (versions > 1) "Appliquer · $versions versions" else "Appliquer"
    override val maskEmpty = "Sélectionne au moins une zone."
    override val maskNotNative = "Ce modèle ne prend pas de masque : il le reçoit comme une seconde image, avec une consigne. Nano Banana 3 est plus fiable."
    override fun zoom(percent: Int) = "Zoom $percent %"
    override val panHint = "Espace + glisser pour déplacer"
    override val clickAnObject = "Clique sur un objet pour le sélectionner"
    override val findingObject = "Nano Banana 3 détoure l'objet…"
    override fun objectFound(name: String) = "Objet sélectionné : $name"

    override val segmentationTitle = "Segmentation d'objets"
    override val segmentationText = "Chaque objet devient un détourage PNG RGBA sur fond transparent."
    override val segmentationHint = "Scène chargée ? Entoure ou pointe l'objet avec une boîte ou une flèche rouge, le modèle utilisera ce repère."
    override val markObject = "Marquer l'objet…"
    override val useAsMask = "Utiliser comme masque"
    override fun createNodes(count: Int) = if (count == 1) "Ajouter à la bande" else "Créer $count nœuds enfants"
    override val addToStrip = "Ajouter à la bande"
    override val layersTitle = "Décomposition en couches"
    override val layersText = "Un fond et plusieurs couches RGBA, pleine taille, de 3 à 6 au total."
    override val layerBackground = "Arrière-plan"
    override val layerRgba = "RGBA, pleine taille"
    override val exportLayeredSvg = "Exporter en SVG en couches…"
    override val exportPngs = "Exporter en PNG dans un dossier…"
    override fun exportLayersSvg(count: Int) = "Exporter ${if (count == 1) "1 couche" else "$count couches"} en SVG…"
    override fun exportPngsCount(count: Int) = "Exporter $count PNG dans un dossier…"
    override val layersFrame = "Couches"
    override val objectsFrame = "Objets"
    override fun layersOf(number: Int) = "Couches de l'image $number"
    override fun objectsOf(number: Int) = "Objets de l'image $number"
    override val upscaleTitle = "Upscaling"
    override val outpaint = "Étendre le cadre"
    override val outpaintText = "Le modèle dessine ce qui est hors du cadre ; l'image reste telle qu'elle est"
    override val outpaintFrame = "Cadre étendu"
    override val outpaintHorizontal = "Largeur"
    override val outpaintVertical = "Hauteur"
    override val outpaintAnchor = "Place de l'image dans le nouveau cadre"
    override val outpaintToFormat = "Jusqu'au format"
    override fun outpaintSize(width: Int, height: Int, newWidth: Int, newHeight: Int) = "$width × $height → $newWidth × $newHeight"
    override fun outpaintSent(width: Int, height: Int) = "réduit à $width × $height, l'image avec : une image de base fait 2K au plus"
    override val outpaintNothing = "Ajoute de la largeur ou de la hauteur"
    override val outpaintTooElongated = "Plus allongé que 8:1 : l'API ne le prend pas"
    override val outpaintPlaceholder = "Ce qu'il y a hors du cadre (facultatif)"
    override fun runOutpaint(versions: Int) = if (versions == 1) "Étendre" else "Étendre · $versions versions"
    override val upscaleText = "Agrandit l'image sans prompt, jusqu'en 8K."
    override val before = "Avant"
    override val after = "Après"
    override val compare = "Comparer"
    override fun upscaleNote(fromW: Int, fromH: Int, toW: Int, toH: Int) = "Source $fromW × $fromH vers environ $toW × $toH."
    override val upscale8kNeeds2k = "8K demande une image source d'au moins 2K."
    override fun runUpscale(target: String) = "Upscaler en $target"
    override val running = "En cours…"
    override val instructions = "Précisions (facultatif)"
    override val instructionsPlaceholder = "Par exemple : sépare le phare, le rocher et la mouette"
    override val run = "Lancer"
    override fun objectNumber(number: Int) = "Objet $number"
    override fun layerNumber(number: Int) = "Couche $number"
    override val selectAll = "Tout sélectionner"

    override val settingsTitle = "Réglages"
    override val apiKey = "Clé d'API"
    override val apiKeyText = "KaID appelle l'API Gemini avec cette clé. Elle est stockée dans " +
        if (onWindows) "le Gestionnaire d'identifiants de Windows." else if (onLinux) "le trousseau de clés du bureau." else "le trousseau du système."
    override val geminiApiKey = "Clé d'API Gemini"
    override val newApiKey = "Nouvelle clé d'API"
    override val edit = "Modifier"
    override val save = "Enregistrer"
    override val testKey = "Tester la clé"
    override val deleteKey = "Supprimer la clé"
    override val manageKeys = "Gérer mes clés dans Google AI Studio"
    override val keyValid = "Clé valide. Les modèles ci-dessous sont disponibles."
    override fun keyValidModels(count: Int) =
        "Clé valide, vérifiée à l'instant. " + when (count) {
            0 -> "Aucun modèle de KaID accessible."
            1 -> "Un modèle accessible."
            2 -> "Deux modèles accessibles."
            3 -> "Trois modèles accessibles."
            else -> "$count modèles accessibles."
        }
    override val keyRefused = "La clé a été refusée par l'API. Vérifie qu'elle est complète et que le projet Google est actif."
    override val keyTesting = "Test de la clé…"
    override val keyNone = "Aucune clé enregistrée."
    override val keyOffline = "Impossible de joindre l'API Gemini pour tester la clé."
    override val models = "Modèles"
    override val modelsText = "Choisis le modèle proposé par défaut pour une nouvelle discussion. Les actions non prises en charge sont grisées dans l'interface."
    override val thoughtsAndContext = "Pensées et contexte"
    override val showThoughtsDefault = "Afficher les pensées par défaut"
    override val showThoughtsDefaultSub = "include_thoughts : résumés de réflexion du modèle, dans l'onglet Pensées"
    override val keepThoughts = "Conserver les pensées dans le projet"
    override val keepThoughtsSub = "Les pensées restent consultables après la génération"
    override val childContext = "Contexte des nœuds enfants"
    override val childContextText =
        "Historique de la branche : chaque modification prolonge la conversation du nœud parent, pensées comprises. " +
            "KaID envoie les échanges les plus proches, dans la limite de 14 images par appel."
    override val appearance = "Apparence"
    override val themeLight = "Clair"
    override val themeDark = "Sombre"
    override val themeSystem = "Système"
    override val languageLabel = "Langue"
    override val languageSystem = "Celle du système"
    override val storage = "Stockage"
    override val storageText = "Chaque projet est un dossier sur disque : un fichier project.json pour l'arbre et les images en PNG."
    override val projectsFolder = "Dossier des projets"
    override val change = "Changer…"
    override val open = "Ouvrir"

    override val welcomeTitle = "Bienvenue dans KaID"
    override val welcomeSubtitle = APP_NAME_MEANING
    override val welcomeText = "Pour générer et modifier des images, KaID appelle les modèles Nano Banana de Google. Il lui faut une clé d'API Gemini."
    override val pasteKeyHint = "Colle ta clé, puis teste-la avant de continuer."
    override val keyPlaceholder = "Colle ta clé ici"
    override val showKey = "Afficher la clé"
    override val hideKey = "Masquer la clé"
    override val modelsWithKey = "Modèles accessibles avec cette clé"
    override val keyStaysHere = "La clé reste sur cet ordinateur, dans " +
        (if (onWindows) "le Gestionnaire d'identifiants de Windows" else if (onLinux) "le trousseau de clés du bureau" else "le trousseau du système") +
        ". Tu pourras la modifier plus tard dans les réglages."
    override val getKey = "Obtenir une clé dans Google AI Studio"
    override val start = "Commencer"

    override val about = "À propos de KaID"
    override fun versionText(version: String, commit: String) = "Version $version ($commit)"
    override fun committed(date: String) = "Commit du $date"
    override fun branch(name: String) = "Branche $name"
    override fun logo(name: String) = "Logo de $name"
    override val madeBy = "Fait avec amour par "
    override val shiftKey = "Maj"
    override val enterKey = "Entrée"
    override val backspaceKey = "Suppr"

    override val updates = "Mises à jour"
    override val checkNow = "Rechercher maintenant"
    override val downloadNow = "Télécharger"
    override val restartToUpdate = "Redémarrer pour mettre à jour"
    override val releaseNotes = "Notes de version"
    override val releasesPage = "Page des versions"
    override val checkForUpdates = "Rechercher les mises à jour"
    override val hourly = "Toutes les heures"
    override val daily = "Tous les jours"
    override val weekly = "Toutes les semaines"
    override val manually = "Manuellement"
    override val updateCheckHint = "À quelle fréquence KaID cherche une nouvelle version. Manuellement : seulement avec Rechercher maintenant."
    override val whenUpdateFound = "Quand une mise à jour est trouvée"
    override val notifyUpdate = "Prévenir"
    override val downloadUpdate = "Télécharger"
    override val installOnQuit = "Installer en quittant"
    override val updateActionHint = "Prévenir : KaID le dit, et la télécharge quand tu le demandes. Télécharger : il la télécharge, et l'installe " +
        "quand tu redémarres KaID depuis le bouton de mise à jour. Installer en quittant : il l'installe aussi quand tu quittes KaID."
    override val setByOrganization = "Défini par ton organisation."
    override val updatesNotChecked = "Les mises à jour n'ont pas encore été recherchées."
    override val checkingForUpdates = "Recherche des mises à jour…"
    override fun upToDate(checked: String) = "KaID est à jour (vérifié $checked)."
    override fun checkedToday(time: String) = "aujourd'hui à $time"
    override fun checkedOn(date: String, time: String) = "le $date à $time"
    override fun updateAvailable(version: String) = "KaID $version est disponible."
    override fun downloadingUpdate(version: String, percent: Int) = "Téléchargement de KaID $version… $percent %"
    override fun updateReadyOnQuit(version: String) = "KaID $version est prêt : il sera installé quand tu quitteras KaID, ou redémarre maintenant."
    override fun updateReady(version: String) = "KaID $version est prêt : redémarre KaID pour l'installer."
    override fun updateFailed(reason: String) = "La mise à jour a échoué : $reason."
    override val updateUnreachable = "le serveur des mises à jour est injoignable"
    override fun updateInvalidManifest(detail: String) = "le serveur des mises à jour a donné un manifeste non valide ($detail)"
    override fun updateRefused(detail: String) = "la nouvelle version a été refusée ($detail)"
    override fun updateDownloadFailed(detail: String?) = "la nouvelle version n'a pas pu être téléchargée" + (detail?.let { " ($it)" } ?: "")
    override fun updateOtherFailure(detail: String) = "erreur inattendue ($detail)"
    override fun updateNotInstalled(version: String) = "KaID $version n'a pas pu être installé"
    override fun updateInstallFailed(version: String?, code: String?, log: String) =
        "${version?.let { "KaID $it" } ?: "la nouvelle version"} n'a pas pu être installé (msiexec a renvoyé ${code ?: "une erreur"}) : $log dit pourquoi"
    override val updatesNotPackaged = "Seule l'application installée se met à jour."
    override val updatesTranslocated = "Déplace KaID dans le dossier Applications pour recevoir les mises à jour."
    override val updatesReadOnly = "KaID ne peut pas se remplacer dans son dossier : télécharge les nouvelles versions depuis la page des versions."
    override val updatesDisabled = "Les mises à jour sont désactivées par ton organisation."
    override fun downloadKaid(version: String) = "Télécharger KaID $version"
    override fun restartToInstall(version: String) = "Redémarrer KaID pour installer $version"

    override val installation = "Installation"
    override val installTitle = "Installer KaID ?"
    override fun installBody(running: String, app: String) =
        "Ce KaID s'exécute depuis $running. L'installer le copie dans $app, l'ajoute au menu des applications et lui permet de se mettre à jour, " +
            "puis l'ouvre depuis là. Tes projets, ta clé et tes réglages sont conservés."
    override val replaceTitle = "Remplacer le KaID installé ?"
    override fun replaceBody(installed: String?, version: String?, app: String) =
        "${installed?.let { "KaID $it est installé" } ?: "Un KaID est installé"} dans $app. Le remplacer y installe ${version?.let { "KaID $it" } ?: "ce KaID"} à la place, " +
            "puis l'ouvre depuis là. Tes projets, ta clé et tes réglages sont conservés."
    override val notNow = "Pas maintenant"
    override val install = "Installer"
    override val replace = "Remplacer"
    override val installingTitle = "Installation de KaID"
    override fun installingBody(app: String) = "Copie de KaID dans $app…"
    override val installFailedTitle = "KaID n'a pas pu être installé"
    override fun installNotKaid(path: String) = "$path n'est pas une copie de KaID : déplace-le ailleurs, puis installe KaID."
    override fun installRunning(path: String) = "Un KaID s'exécute depuis $path : quitte-le, puis installe celui-ci."
    override fun installCopyFailed(path: String, detail: String) = "KaID n'a pas pu être copié dans $path : $detail"
    override fun installedIn(app: String) = "Installé dans $app."
    override fun notInstalled(running: String) =
        "Ce KaID s'exécute depuis $running, sans être installé : il ne se met pas à jour et n'est pas dans le menu des applications."
    override val installKaid = "Installer KaID…"
    override val replaceKaid = "Remplacer le KaID installé…"
    override val uninstallKaid = "Désinstaller KaID…"
    override val uninstallTitle = "Désinstaller KaID ?"
    override fun uninstallBody(app: String, data: String?) =
        "KaID se ferme, puis $app et son entrée du menu des applications sont supprimés. Tes projets, ta clé et tes réglages restent${data?.let { " (les réglages dans $it)" }.orEmpty()}."
    override val uninstallConfirm = "Désinstaller"
    override fun uninstallRunning(path: String) = "Un autre KaID s'exécute depuis $path : quitte-le, puis désinstalle KaID."
}

internal object English : Strings {
    override val language = Language.English

    override val toggleTheme = "Switch between light and dark theme"
    override val settings = "Settings"
    override val projectMenu = "Projects"
    override val newProject = "New project…"
    override val openProject = "Open a project…"
    override val renameProject = "Rename the project…"
    override val recentProjects = "Recent"
    override val projectsInFolder = "In the projects folder"
    override val revealProject = when {
        onMac -> "Show in Finder"
        onWindows -> "Show in File Explorer"
        else -> "Show in the file manager"
    }
    override val closeWindow = "Close the window"
    override val untitledProject = "Untitled"
    override val projectName = "Project name"
    override val create = "Create"
    override val rename = "Rename"
    override val cancel = "Cancel"
    override val close = "Close"
    override val ok = "OK"
    override fun projectExists(name: String) = "A folder “$name” already exists."

    override val tree = "Tree of strips"
    override val newDiscussion = "New discussion"
    override fun expandCollapse(name: String) = "Expand or collapse $name"
    override fun prompts(count: Int) = plural(count, "prompt", "prompts", false)
    override fun images(count: Int) = plural(count, "image", "images", false)
    override fun discussions(count: Int) = plural(count, "discussion", "discussions", false)
    override fun strips(count: Int) = plural(count, "strip", "strips", false)
    override fun fromImage(number: Int) = "↳ image $number"
    override val noDiscussion = "No discussion"
    override val noDiscussionHint = "Start a discussion with the + button, or write a prompt below."
    override val noDiscussionTreeHint = "Start a discussion with the + button, or write a prompt below. The picture button starts a new strip from an image of yours."
    override val stripFromImage = "New strip from an image…"
    override val stripFromImageButton = "Start from an image…"
    override val chooseImages = "Choose the images of the new strips"
    override fun notImages(names: List<String>) =
        if (names.size == 1) "${names.single()} is not an image that KaID reads." else "These are not images that KaID reads: ${names.joinToString()}."
    override val importedFile = "File"
    override fun operation(operation: Operation) = when (operation) {
        Operation.Generation -> "Generation"
        Operation.Variation -> "Variation"
        Operation.MaskEdit -> "Mask edit"
        Operation.Layers -> "Layers"
        Operation.Segmentation -> "Segmentation"
        Operation.Upscaling -> "Upscaling"
        Operation.Outpaint -> "Frame extension"
        Operation.Import -> "Imported image"
    }

    override val actionsOnImage = "Actions on this image"
    override val actionsFromRootImage = "From this image (child node):"
    override val escapeKey = "Esc"
    override fun discussionImage(number: Int) = "Image $number of the discussion"
    override val variation = "Variation"
    override val maskEdit = "Edit with a mask"
    override val layers = "Layers"
    override val segment = "Segment"
    override val upscale = "Upscale"
    override fun requires(tool: String, model: String) = "$tool: not available with $model (Nano Banana 3 required)"
    override fun imageOf(number: Int, count: Int) = "Image $number of $count"
    override fun version(letter: Char) = "version $letter"
    override val showSegmentation = "Show the segmentation"
    override val generating = "Generating…"
    override val discussion = "Discussion"
    override fun nextImage(number: Int) = "+ image $number"
    override val branchPoint = "The next image starts from here, as a branch"
    override fun versionsOf(number: Int) = "Versions of image $number"
    override val continuation = "next"
    override fun retainedHint(letter: Char) =
        "Version $letter is the one the strip goes on from: the strip shows it. Starting from another version makes a sibling node."
    override val waitingVersionsHint = "The versions wait. The one you go on from becomes the strip's image, the others stay here."
    override fun waitingPartsHint(layers: Boolean) = if (layers) {
        "The layers wait. The one you go on from becomes the strip's image, the others stay here."
    } else {
        "The objects wait. The one you go on from becomes the strip's image, the others stay here."
    }
    override fun retainedPartHint(layers: Boolean, name: String) = if (layers) {
        "The layer “$name” is the one the strip goes on from: the strip shows it. Starting from another layer makes a sibling node."
    } else {
        "The object “$name” is the one the strip goes on from: the strip shows it. Starting from another object makes a sibling node."
    }
    override val imagesOfStrip = "Images of the strip"
    override val generatedFromScratch = "generated from scratch"
    override val noImage = "No image"
    override val deleteVersion = "Delete this version"
    override val deleteLayer = "Delete this layer"
    override val deleteObject = "Delete this object"
    override val showLayer = "Show this layer"
    override val showObject = "Show this object"
    override val deleteImageAndAfter = "Delete this image and what follows"
    override val deleteRootImage = "Delete this image and its branches"
    override val exportImage = "Export the image…"
    override val zoomTitle = "Image"
    override val zoomIn = "Zoom in"
    override val zoomOut = "Zoom out"
    override val zoomFit = "Fit"
    override val zoomActual = "Actual size"
    override val export = "Export"
    override val copyPrompt = "Copy the prompt"
    override val retainThisVersion = "Show this version in the strip"

    override val generationType = "Kind of generation"
    override val parallelImages = "Images in parallel"
    override fun generateAgain(count: Int) = if (count == 1) "Generate 1 new image" else "Generate $count new images"
    override fun generateVersions(count: Int) = if (count == 1) "Generate 1 new version" else "Generate $count new versions"
    override val parallelVersions = "Versions in parallel"
    override val newPromptFromScratch = "New prompt, from scratch"
    override fun independentCalls(count: Int) = "$count independent calls, in parallel, same prompt and same parameters"
    override val singleCallNoContext = "One call, without context: only the prompt counts"
    override fun previousPrompts(count: Int) =
        if (count == 1) "Context: the previous prompt and its files, without its image" else "Context: the $count previous prompts and their files, without their images"
    override fun parallelCalls(count: Int) = "$count calls in parallel"
    override fun contextRootHistory(count: Int) =
        if (count == 1) "The prompt, after the previous one (no image)" else "The prompt, after the $count previous ones (no images)"
    override fun generateImages(count: Int) = if (count > 1) "Generate $count images" else "Generate"
    override val generate = "Generate"
    override val newBranchFrom = "New branch from this image"
    override val newChildContext = "Makes a child node, the discussion does not change"
    override fun createChild(versions: Int) = withVersions("Edit", versions)
    override val newImageAfter = "New image after this image"
    override fun newImageAfterVersion(letter: Char) = "New image after version $letter of this image"
    override fun newBranchFromVersion(letter: Char) = "New branch from version $letter of this image"
    override fun newImageAfterPart(layers: Boolean, name: String) = "New image after the " + (if (layers) "layer" else "object") + " “$name” of this image"
    override fun newBranchFromPart(layers: Boolean, name: String) = "New branch from the " + (if (layers) "layer" else "object") + " “$name” of this image"
    override fun siblingPartNote(number: Int, layers: Boolean, retained: String, chosen: String, under: Int?) =
        "This " + (if (layers) "layer" else "object") + " is not the one the strip goes on from. Generating cuts the strip before image $number: " +
            "the " + (if (layers) "layers" else "objects") + " “$retained” and “$chosen” become the first image of two sibling nodes, under " +
            (under?.let { "image $it" } ?: "the parent node") + "."
    override val createBranch = "Create a branch"
    override val cutAndGenerate = "Cut and generate"
    override val createSiblingBranch = "Create a sibling branch"
    override fun withVersions(label: String, versions: Int) = if (versions > 1) "$label · $versions versions" else label
    override fun contextExchanges(count: Int) = "Context: the branch's history, ${plural(count, "exchange", "exchanges", false)}"
    override val clickToCopyPrompt = "Click to copy the prompt"
    override val promptCopied = "Prompt copied"
    override fun backToParentStrip(strip: String) = "Back to “$strip”, at the image this strip starts from"
    override fun backToDiscussion(discussion: String) = "Back to the discussion “$discussion”"
    override fun originBranchNote(strip: String) =
        "The strip does not change: your new branch starts from the same image, beside “$strip”."
    override fun cutNote(next: Int, last: Int, title: String) =
        "This image is not the strip's last. The strip will be cut: " +
            (if (last > next) "images $next to $last become" else "image $next becomes") +
            " a node “$title”, sibling of your new branch."
    override fun siblingNote(number: Int, retained: Char, chosen: Char, under: Int?) =
        "This version is not the one the strip goes on from. Generating cuts the strip before image $number: versions $retained and $chosen " +
            "become the first image of two sibling nodes, under " + (under?.let { "image $it" } ?: "the parent node") + "."
    override val promptPlaceholderRoot = "Write a prompt. The images start from scratch…"
    override val promptPlaceholderChild = "Describe the variation or the change to make from this image…"
    override val promptPlaceholderStrip = "Describe the change or the variation to make from this image…"
    override val prompt = "Prompt"

    override val nodePanel = "Node panel"
    override val tabParams = "Parameters"
    override val tabThoughts = "Thoughts"
    override val tabInfo = "Info"
    override val model = "Model"
    override val format = "Format"
    override val landscape = "Landscape"
    override val portrait = "Portrait"
    override val noSuchFormat = "The API has no such format"
    override val customFormat = "Custom"
    override val customFormatHint =
        "A format that the API does not have, such as 63 × 88 for a poker card: only its proportions count (millimetres, inches or pixels)"
    override val customWidth = "W"
    override val customHeight = "H"
    override val customInvalid = "Two positive numbers, of a format of 8:1 at most"
    override val commonFormats = "Common formats"
    override fun presetName(key: String) = when (key) {
        "poker" -> "Poker card"
        "bridge" -> "Bridge card"
        "tarot" -> "Tarot card"
        "a4" -> "A4 sheet"
        else -> key
    }
    override val canvasSizes = "A first image of a custom format goes up to 2K; its variations go higher"
    override fun formatNeeds2K(model: String) = "A format more elongated than 4:1 is drawn in 2K, which $model does not make"
    override val resolution = "Resolution (image_size)"
    override val thinkingLevel = "Thinking level (thinking_level)"
    override val showThoughts = "Show the thoughts"
    override val showThoughtsSub = "include_thoughts: reasoning summaries"
    override val thoughtsOnlyHigh = "The model only gives them at the high level"
    override val transparentBackground = "Transparent background"
    override val transparentSub = "background: transparent (PNG RGBA)"
    override fun modelRequired(model: String) = "$model required"
    override val browse = "Browse…"
    override val thoughtsEnabled = "on for this node"
    override val thoughtsDisabled = "off"
    override val thoughtsHidden = "The thoughts are hidden. Turn on “Show the thoughts” in the Parameters tab before a generation."
    override val noThoughts = "The model gave no thoughts for this image. It only gives them at the high thinking level."
    override val interimImage = "Interim image"
    override val type = "Type"
    override val context = "Context"
    override fun contextValue(count: Int) = "The branch's history, ${plural(count, "exchange", "exchanges", false)}"
    override val contextRoot = "The prompt alone"
    override val size = "Size"
    override val created = "Created"
    override fun money(dollars: Double) = String.format(Locale.US, if (dollars < 1) "$%.3f" else "$%.2f", dollars)
    override val cost = "Cost"
    override fun callOfImages(cost: String, images: Int) = "$cost, one call for $images images"
    override fun stepCost(prompt: Boolean) = if (prompt) "This prompt" else "This step"
    override fun treeCost(root: Boolean) = if (root) "Discussion" else "With branches"
    override fun costOfCalls(cost: String, calls: Int) = "$cost · " + plural(calls, "call", "calls", false)
    override val costTooltip = "What the calls of this node and of all that comes from it cost, at Google's current prices"
    override fun modelHint(id: String) = when (id) {
        "gemini-nano-banana-3" -> "layers, objects, 8K"
        else -> "the fastest"
    }
    override fun modelCapabilities(id: String) = when (id) {
        "gemini-nano-banana-3" -> "Generation, editing, layers, segmentation, upscaling up to 8K"
        else -> "Fast generation and editing, 1K"
    }

    override val createVariation = "Create a variation"
    override val editWithMask = "Edit with a mask…"
    override val decomposeLayers = "Decompose in layers"
    override val segmentObjects = "Segment the objects"
    override val duplicateBranch = "Duplicate the branch"
    override val renameNode = "Rename"
    override val deleteNode = "Delete the node and its children"
    override val deleteDiscussion = "Delete the discussion"
    override val copyName = "Node name"
    override fun confirmDelete(name: String) = "Delete “$name” and everything that starts from it? Its images will be removed from the project."
    override val delete = "Delete"
    override fun exportImages(count: Int) = "Export the $count images…"
    override fun deleteNodes(count: Int) = "Delete the $count nodes"
    override fun confirmDeleteNodes(count: Int) = "Delete these $count nodes and everything that starts from them? Their images will be removed from the project."
    override fun imagesExported(count: Int) = if (count == 1) "1 image exported" else "$count images exported"
    override fun copyOf(name: String) = "$name (copy)"

    override fun thinkingAndDrawing(model: String) = "$model is thinking and drawing…"
    override val liveThoughts = "Thoughts, live"
    override fun seconds(count: Long) = "$count s"

    override val errorInvalidKey = "API key refused"
    override val errorInvalidKeyText = "Google rejected the saved key. It may have been revoked, or belong to a disabled project."
    override val openSettings = "Open the settings"
    override val errorRateLimit = "Rate limit reached"
    override val errorRateLimitText = "Too many generations in a short time. KaID can retry the call by itself."
    override fun retryIn(seconds: Long) = "Retry in $seconds s"
    override val errorNoImage = "No image generated"
    override fun errorNoImageText(reason: String?) = "The model returned no image for this prompt" + (reason?.let { " ($it)" } ?: "") + "."
    override val editPrompt = "Edit the prompt"
    override val errorOffline = "Offline"
    override val errorOfflineText = "The Gemini API cannot be reached. The existing nodes can still be viewed."
    override val retry = "Retry"
    override val errorCredit = "Credit used up"
    override val errorCreditText = "The prepaid credit of the Google project is used up. Top it up in Google AI Studio before trying again."
    override val errorOther = "API error"
    override fun failedCalls(failed: Int, count: Int) = if (count > 1) "$failed of $count calls failed." else ""
    override val dismiss = "Dismiss"

    override val newDiscussionHint = "Write its first prompt below: its parameters and reference images are in the right panel."
    override val newDiscussionPlaceholder = "A lighthouse in Brittany at dusk, calm sea, golden light"
    override fun parallelCallsPreview(count: Int) = if (count > 1) "× $count independent calls, in parallel" else "1 call"

    override val maskEditorTitle = "Edit with a mask"
    override val maskEditText = "Draw the zone on the image, then say what should change in it."
    override val backToVariation = "Back to a variation"
    override val attachFiles = "Add files to the prompt"
    override val dropFiles = "Drop the files here: they will go with the prompt"
    override val promptFiles = "Files"
    override fun openFile(name: String) = "Open “$name”"
    override fun removeFile(name: String) = "Remove “$name”"
    override fun cannotOpenFile(name: String) = "Cannot open “$name”"
    override fun fileNotTaken(model: String) = "$model does not read this kind of file"
    override fun filesNotTaken(model: String) = "$model does not read the files in red: remove them, or choose another model."
    override fun tooManyImages(model: String, max: Int) = "$model takes $max images at most with a prompt."
    override fun filesTooBig(megabytes: Long) = "The files are over $megabytes MB, the most that a call sends: remove some."
    override val setByTool = "Set by the tool"
    override val formatOfImage = "The tool keeps the format of the image"
    override val upscaleSizes = "Larger than the image only, and 8K from an image of 2K at least"
    override val brush = "Brush"
    override val rectangle = "Rectangle"
    override val ellipse = "Ellipse"
    override val lasso = "Lasso"
    override val objectClick = "Object (AI segmentation)"
    override val add = "Add"
    override val subtract = "Subtract"
    override val invertSelection = "Invert the selection"
    override val clearAll = "Clear all"
    override val undo = "Undo"
    override val redo = "Redo"
    override val viewImageAndMask = "Image and mask"
    override val viewBinaryMask = "Binary mask"
    override val brushSize = "Size"
    override val hardness = "Hardness"
    override val selections = "Selections"
    override fun selectionName(number: Int) = "Selection $number"
    override val newSelection = "New selection"
    override val deleteSelection = "Delete the selection"
    override val showHide = "Hide or show"
    override fun baseImageOk(width: Int, height: Int) = "Base image, $width × $height: within the 2K limit of mask edits."
    override fun baseImageTooBig(width: Int, height: Int, toWidth: Int, toHeight: Int) =
        "Base image of $width × $height, over the 2K limit of mask edits: it will be sent at $toWidth × $toHeight."
    override fun baseImageTooSmall(width: Int, height: Int) = "Base image of $width × $height: the API needs 512 × 512 at least."
    override val whatToChange = "What should change in the zone?"
    override val apply = "Apply"
    override fun applyVersions(versions: Int) = if (versions > 1) "Apply · $versions versions" else "Apply"
    override val maskEmpty = "Select at least one zone."
    override val maskNotNative = "This model takes no mask: it gets it as a second image, with an instruction. Nano Banana 3 is more reliable."
    override fun zoom(percent: Int) = "Zoom $percent %"
    override val panHint = "Space + drag to move"
    override val clickAnObject = "Click an object to select it"
    override val findingObject = "Nano Banana 3 is cutting the object out…"
    override fun objectFound(name: String) = "Object selected: $name"

    override val segmentationTitle = "Object segmentation"
    override val segmentationText = "Each object becomes a PNG RGBA cutout on a transparent background."
    override val segmentationHint = "A busy scene? Circle or point at the object with a red box or arrow, the model will use it."
    override val markObject = "Mark the object…"
    override val useAsMask = "Use as a mask"
    override fun createNodes(count: Int) = if (count == 1) "Add to the strip" else "Create $count child nodes"
    override val addToStrip = "Add to the strip"
    override val layersTitle = "Layer decomposition"
    override val layersText = "A background and several full-size RGBA layers, 3 to 6 in all."
    override val layerBackground = "Background"
    override val layerRgba = "RGBA, full size"
    override val exportLayeredSvg = "Export as a layered SVG…"
    override val exportPngs = "Export as PNGs in a folder…"
    override fun exportLayersSvg(count: Int) = "Export ${if (count == 1) "1 layer" else "$count layers"} as SVG…"
    override fun exportPngsCount(count: Int) = "Export ${if (count == 1) "1 PNG" else "$count PNGs"} to a folder…"
    override val layersFrame = "Layers"
    override val objectsFrame = "Objects"
    override fun layersOf(number: Int) = "Layers of image $number"
    override fun objectsOf(number: Int) = "Objects of image $number"
    override val upscaleTitle = "Upscaling"
    override val outpaint = "Extend the frame"
    override val outpaintText = "The model draws what is out of the frame; the image stays as it is"
    override val outpaintFrame = "Extended frame"
    override val outpaintHorizontal = "Width"
    override val outpaintVertical = "Height"
    override val outpaintAnchor = "Place of the image in the new frame"
    override val outpaintToFormat = "Up to the format"
    override fun outpaintSize(width: Int, height: Int, newWidth: Int, newHeight: Int) = "$width × $height → $newWidth × $newHeight"
    override fun outpaintSent(width: Int, height: Int) = "brought down to $width × $height, the image with it: a base image is 2K at most"
    override val outpaintNothing = "Add some width or height"
    override val outpaintTooElongated = "More elongated than 8:1: the API does not take it"
    override val outpaintPlaceholder = "What is out of the frame (optional)"
    override fun runOutpaint(versions: Int) = if (versions == 1) "Extend" else "Extend · $versions versions"
    override val upscaleText = "Enlarges the image without a prompt, up to 8K."
    override val before = "Before"
    override val after = "After"
    override val compare = "Compare"
    override fun upscaleNote(fromW: Int, fromH: Int, toW: Int, toH: Int) = "Source $fromW × $fromH to about $toW × $toH."
    override val upscale8kNeeds2k = "8K needs a source image of 2K at least."
    override fun runUpscale(target: String) = "Upscale to $target"
    override val running = "Running…"
    override val instructions = "Details (optional)"
    override val instructionsPlaceholder = "For instance: separate the lighthouse, the rock and the gull"
    override val run = "Run"
    override fun objectNumber(number: Int) = "Object $number"
    override fun layerNumber(number: Int) = "Layer $number"
    override val selectAll = "Select all"

    override val settingsTitle = "Settings"
    override val apiKey = "API key"
    override val apiKeyText = "KaID calls the Gemini API with this key. It is kept in " +
        if (onWindows) "the Windows Credential Manager." else if (onLinux) "the desktop's keyring." else "the system's keychain."
    override val geminiApiKey = "Gemini API key"
    override val newApiKey = "New API key"
    override val edit = "Edit"
    override val save = "Save"
    override val testKey = "Test the key"
    override val deleteKey = "Delete the key"
    override val manageKeys = "Manage my keys in Google AI Studio"
    override val keyValid = "Valid key. The models below are available."
    override fun keyValidModels(count: Int) = "Valid key, checked just now. " + when (count) {
        0 -> "No model of KaID's is available."
        1 -> "One model available."
        else -> "$count models available."
    }
    override val keyRefused = "The API refused the key. Check that it is complete and that the Google project is active."
    override val keyTesting = "Testing the key…"
    override val keyNone = "No key saved."
    override val keyOffline = "The Gemini API cannot be reached to test the key."
    override val models = "Models"
    override val modelsText = "Choose the model that a new discussion starts with. The actions that a model does not offer are greyed out."
    override val thoughtsAndContext = "Thoughts and context"
    override val showThoughtsDefault = "Show the thoughts by default"
    override val showThoughtsDefaultSub = "include_thoughts: the model's reasoning summaries, in the Thoughts tab"
    override val keepThoughts = "Keep the thoughts in the project"
    override val keepThoughtsSub = "The thoughts can still be read after the generation"
    override val childContext = "Context of child nodes"
    override val childContextText =
        "The branch's history: each change goes on with the parent node's conversation, thoughts included. " +
            "KaID sends the nearest exchanges, up to 14 images per call."
    override val appearance = "Appearance"
    override val themeLight = "Light"
    override val themeDark = "Dark"
    override val themeSystem = "System"
    override val languageLabel = "Language"
    override val languageSystem = "The system's"
    override val storage = "Storage"
    override val storageText = "Each project is a folder on disk: a project.json file for the tree, and the images as PNG."
    override val projectsFolder = "Projects folder"
    override val change = "Change…"
    override val open = "Open"

    override val welcomeTitle = "Welcome to KaID"
    override val welcomeSubtitle = APP_NAME_MEANING
    override val welcomeText = "To make and edit images, KaID calls Google's Nano Banana models. It needs a Gemini API key."
    override val pasteKeyHint = "Paste your key, then test it before going on."
    override val keyPlaceholder = "Paste your key here"
    override val showKey = "Show the key"
    override val hideKey = "Hide the key"
    override val modelsWithKey = "Models available with this key"
    override val keyStaysHere = "The key stays on this computer, in " +
        (if (onWindows) "the Windows Credential Manager" else if (onLinux) "the desktop's keyring" else "the system's keychain") +
        ". You can change it later in the settings."
    override val getKey = "Get a key in Google AI Studio"
    override val start = "Start"

    override val about = "About KaID"
    override fun versionText(version: String, commit: String) = "Version $version ($commit)"
    override fun committed(date: String) = "Committed: $date"
    override fun branch(name: String) = "Branch $name"
    override fun logo(name: String) = "$name logo"
    override val madeBy = "Made with love by "
    override val shiftKey = "Shift"
    override val enterKey = "Enter"
    override val backspaceKey = "Del"

    override val updates = "Updates"
    override val checkNow = "Check now"
    override val downloadNow = "Download now"
    override val restartToUpdate = "Restart to update"
    override val releaseNotes = "Release notes"
    override val releasesPage = "Releases page"
    override val checkForUpdates = "Check for updates"
    override val hourly = "Hourly"
    override val daily = "Daily"
    override val weekly = "Weekly"
    override val manually = "Manually"
    override val updateCheckHint = "How often KaID looks for a new version. Manually: only with Check now."
    override val whenUpdateFound = "When an update is found"
    override val notifyUpdate = "Notify"
    override val downloadUpdate = "Download"
    override val installOnQuit = "Install on quit"
    override val updateActionHint = "Notify: says so, and downloads it when you ask. Download: downloads it, and installs it when you restart KaID " +
        "from the update button. Install on quit: also installs it when you quit KaID."
    override val setByOrganization = "Set by your organization."
    override val updatesNotChecked = "Updates have not been checked yet."
    override val checkingForUpdates = "Checking for updates…"
    override fun upToDate(checked: String) = "KaID is up to date (checked $checked)."
    override fun checkedToday(time: String) = "today at $time"
    override fun checkedOn(date: String, time: String) = "on $date at $time"
    override fun updateAvailable(version: String) = "KaID $version is available."
    override fun downloadingUpdate(version: String, percent: Int) = "Downloading KaID $version… $percent%"
    override fun updateReadyOnQuit(version: String) = "KaID $version is ready: it is installed when you quit KaID, or restart now."
    override fun updateReady(version: String) = "KaID $version is ready: restart KaID to install it."
    override fun updateFailed(reason: String) = "The update failed: $reason."
    override val updateUnreachable = "the update server could not be reached"
    override fun updateInvalidManifest(detail: String) = "the update server gave a manifest that is not valid ($detail)"
    override fun updateRefused(detail: String) = "the new version was refused ($detail)"
    override fun updateDownloadFailed(detail: String?) = "the new version could not be downloaded" + (detail?.let { " ($it)" } ?: "")
    override fun updateOtherFailure(detail: String) = "unexpected error ($detail)"
    override fun updateNotInstalled(version: String) = "KaID $version could not be installed"
    override fun updateInstallFailed(version: String?, code: String?, log: String) =
        "${version?.let { "KaID $it" } ?: "the new version"} could not be installed (msiexec ended with ${code ?: "an error"}): $log says why"
    override val updatesNotPackaged = "Only the installed application updates itself."
    override val updatesTranslocated = "Move KaID to the Applications folder to get updates."
    override val updatesReadOnly = "KaID cannot replace itself in its folder: download new versions from the releases page."
    override val updatesDisabled = "Updates are turned off by your organization."
    override fun downloadKaid(version: String) = "Download KaID $version"
    override fun restartToInstall(version: String) = "Restart KaID to install $version"

    override val installation = "Installation"
    override val installTitle = "Install KaID?"
    override fun installBody(running: String, app: String) =
        "This KaID runs from $running. Installing it copies it to $app, adds it to the applications menu and lets it update itself, then opens it " +
            "from there. Your projects, your key and your settings are kept."
    override val replaceTitle = "Replace the installed KaID?"
    override fun replaceBody(installed: String?, version: String?, app: String) =
        "${installed?.let { "KaID $it is" } ?: "A KaID is"} installed in $app. Replacing it installs ${version?.let { "KaID $it" } ?: "this KaID"} there instead, " +
            "then opens it from there. Your projects, your key and your settings are kept."
    override val notNow = "Not now"
    override val install = "Install"
    override val replace = "Replace"
    override val installingTitle = "Installing KaID"
    override fun installingBody(app: String) = "Copying KaID to $app…"
    override val installFailedTitle = "Could not install KaID"
    override fun installNotKaid(path: String) = "$path is not a copy of KaID: move it away, then install KaID."
    override fun installRunning(path: String) = "A KaID runs from $path: quit it, then install this one."
    override fun installCopyFailed(path: String, detail: String) = "KaID could not be copied to $path: $detail"
    override fun installedIn(app: String) = "Installed in $app."
    override fun notInstalled(running: String) =
        "This KaID runs from $running and is not installed: it does not update itself and is not in the applications menu."
    override val installKaid = "Install KaID…"
    override val replaceKaid = "Replace the installed KaID…"
    override val uninstallKaid = "Uninstall KaID…"
    override val uninstallTitle = "Uninstall KaID?"
    override fun uninstallBody(app: String, data: String?) =
        "KaID quits, then $app and its entry in the applications menu are removed. Your projects, your key and your settings stay${data?.let { " (the settings in $it)" }.orEmpty()}."
    override val uninstallConfirm = "Uninstall"
    override fun uninstallRunning(path: String) = "Another KaID runs from $path: quit it, then uninstall KaID."
}

/** The texts of [language]. */
internal fun stringsOf(language: Language): Strings = when (language) {
    Language.French -> French
    Language.English -> English
}

internal val LocalStrings = staticCompositionLocalOf<Strings> { French }

/** The texts of the language around. */
internal val strings: Strings
    @Composable get() = LocalStrings.current

/** A version's letter: A, B, C, D. */
internal fun letter(index: Int): Char = 'A' + index
