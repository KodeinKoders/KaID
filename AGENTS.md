# AGENTS.md

Guidance for AI agents working on KaID, an image studio over Google's Nano Banana models, written in Kotlin with Compose for Desktop and Jewel.
`README.adoc` describes the project for humans, this file is about how to work on it.

## What it is

KaID keeps a *project* (a folder: `project.json` and `images/`) as a tree of nodes, and calls the Gemini API (`v1beta`, `streamGenerateContent?alt=sse`) to add images to it.
The specification is `design/spec-snapshot.md` (French), the design is `design/*.dc.html`, rendered in `design/renders/`: the screens must look like those.
**Where the API differs from the specification, `ECARTS-API.adoc` says so and says what KaID does**: read it before touching `gemini/` or `Generator.kt`, and keep it true.

## Modules

| Module | Package | Role |
| --- | --- | --- |
| `app-core` | `app.kaid.core` | No Compose, `explicitApi()`. The model (`Model.kt`), the rules of strips (`Strips.kt`), the files (`ProjectStore`, `JsonFiles`, `Settings.kt`), the keychain (`Secrets.kt`, FFM on macOS), the Gemini client (`gemini/`), the requests (`Generator`), and `ProjectSession`, which runs the calls of a project and saves it. |
| `app` | `app.kaid` | The windows: `Main.kt` (launch, one instance, the windows), `KaidApp` (state, key, open projects), `ProjectWindow` and `project/` (the tree, the viewer, the composer, the side panel, the tools' results), `mask/` (the mask's stage), `ui/` (theme, strings, widgets, menus, images). |

## The model, in short

- A **root** (a discussion) has **turns**: a prompt and its images, made by independent calls in parallel. A new prompt goes with the prompts of the root before it and their files, but not their images (`Generator.promptHistory`, the user's choice against the specification: see `ECARTS-API.adoc`); their files go within the limits of a call, the nearest prompts' first, a name in place of one that does not. The last prompt is made again into a new turn, with the panel's parameters and the history it had (`Action.Generate.again`); a prompt made again just after itself is said once (`historyOf`), and the conversation shows no bubble for it, only its parameters.
- A **strip** has **frames**: one image made from the one before, with up to four **versions** and a `retained` index. A frame is made again into more versions (`ProjectSession.addVersions`, `actionAgain` in the UI: a variation, a mask edit, an upscale, from the same source, so with the same history), with the panel's parameters; a version whose parameters are not its frame's says them (`Image.params`).
- A strip starts from an image (`origin`) of its parent. Continuing from an image is a `Continuation` (`Project.continuation` in `Strips.kt`): `RootTurn`, `RootChild`, `Append`, `Branch`, `Cut`, `SiblingBranch`. `Project.place()` applies it. **All the rules of the tree are in `Strips.kt` and tested in `StripsTest`**: the UI asks them, it never edits nodes by itself.
- Every tool is a frame of its strip, placed as a variation (`ProjectSession.start`). The layers and the objects of an image are one call whose images are all the versions of the frame (`addResults`, `Frame.hasParts` in the UI): the strip goes on from the retained one, a layer or an object as any version. An upscale is a frame of one image, compared on the stage with the one it enlarged. An extended frame (`Tool.Outpaint`, `Outpaint.kt`) is a mask edit of the image on a grey canvas of the new frame, its own pixels put back over the model's afterwards (`Outpainting.recompose`, in `Generator.generate`); the frame keeps its `OutpaintPlan` to be made again, and its composer shows the new frame on the stage (`OutpaintStage`), its settings in `ProjectUi.outpaint`. A segmentation, and the mask's object tool, think at their own level (`ProjectUi.segmentationThinking`, minimal by default, kept in the settings); the layers at the highest, since they draw what the objects hide.
- Deleting a node merges its only remaining child into its parent; the context of a call follows the branch back to its root (`Generator.request`), trimmed to 14 images and 64 MB of files (thought signatures included: they are big, see `ECARTS-API.adoc`).
- Each call is kept with its step (`Turn.calls`, `Frame.calls`: a `CallUsage`, the tokens it was billed and the images it gave), even when its images are deleted afterwards, since it was paid; `Costs.kt` reckons them at today's prices (`ImageModel.price`), for an image, a step, a node with all under it (`Project.cost(id)`) and the project. A copy (`duplicate`) made no call and costs nothing; the mask's object tool keeps no call.
- A model's image goes back to the API **with its thought signature**, kept next to it as `images/<file>.sig`; without it, the API answers 400.

## Threads and state

- `ProjectSession.project` is a `StateFlow`: change it with `update { }` only. It is written to disk 300 ms after the last change (`flush()` writes it now: quitting, closing), then the files that no node uses are collected (`Project.files()`).
- A call runs in the session's scope. `start()` places the empty turn or frame **before** the calls, so that the tree shows where the images will come; when every call of a step failed, the step is undone (`abandon`). A partial failure keeps the images that came.
- Never block the EDT: the keychain, image decoding (`ImageCache`, `rememberImage`) and file writes run on `Dispatchers.IO`.

## Commands

```shell
./gradlew build                 # everything, with the tests
./gradlew :app:run              # opens KaID, with the user's files and keychain
./gradlew :app:test             # renders the screens into app/build/renders (look at them)
scripts/install.sh              # builds the bundle and installs it in ~/Applications
```

**A tried KaID never touches the user's files nor keychain**:

```shell
./gradlew :app:run -Pkaid.support=<scratch dir> -Pkaid.secrets=memory -Pkaid.keyFile=$PWD/.nano-banana-test.env
```

`kaid.support` moves the support directory (settings, logs, lock), and the default projects folder into its `Projects`; `kaid.secrets=memory` keeps the key in memory, read from the `GEMINI_API_KEY=` line of `kaid.keyFile`.
Write `{"version":1,"settings":{"welcomed":true}}` in `<scratch dir>/settings.json` to skip the welcome window.

**`.nano-banana-test.env` holds a real, paid API key: it is in `.gitignore`, never commit it, never print it.**
`KAID_LIVE_TESTS=1 ./gradlew :app-core:test --tests app.kaid.core.LiveApiTest` calls the real API once per operation, at 1K (add `KAID_LIVE_KEEP=1` to keep the project in `app-core/build/live`, `KAID_LIVE_RATIOS=1:8,4:1` to try only these formats of Flash-Lite; `KAID_LIVE_FILES=<folder>` sends each model the `probe.*` files of the folder, see `theFilesThatEachModelTakes`). It costs money: only when asked, or when the Gemini code changed.

## Tests

- `app-core`: the rules of strips, the client against recorded SSE answers (`src/test/resources/gemini`, CRLF kept by `.gitattributes`) and a local HTTP server, the generator, the session (parallel calls, failures, retries), and the real keychain under a throwaway service (`MacKeychainTest`, macOS only).
- `app`: `ScreensRenderTest` and `StatesRenderTest` draw every screen with the design's sample project (`Rendering.kt`) with `ImageComposeScene`, in both themes, into `app/build/renders`: the project, the welcome, the settings, a new discussion, the mask edit and the other tools in the composer, a generation that runs, the notices, the results of the tools. Compare them with `design/renders` after a change of the UI: the checks are few, the pictures are what tells.
- `ProjectInteractionTest` drives the screen as the user does (`runComposeUiTest`: typing, clicking, right-clicking, painting) against a local server; `MaskModelTest` checks the mask's sizes and pixels, and that a stroke on a 2K image stays quick.
- `LiveApiTest` calls the real API (see above): each operation, a 2K branch and a 4K upscale with the size of each request, a mask edit on a 2K image. What it found is in `ECARTS-API.adoc`.

## Conventions

- The Gradle build follows the Kodein conventions (`kodein-gradle-kotlin-project` skill): the version catalog, typed project accessors, the JetBrains Runtime toolchain, a comment on what is not obvious.
- KDoc on every declaration that is not obvious, in prose: what it is and why, not how.
- Every text of the UI is in `ui/Strings.kt`, in French and in English. French is the first language: the default setting, and the one of the tests.
- A prompt that is shown (a bubble of the conversation, the Infos tab, and any new place) is in a `SelectionContainer`: the user selects and copies it. The prompt under the image of a strip's stage (`PromptCaption`, three lines at most) is the exception: a click copies it whole (the user's choice).
- A control that has a keyboard shortcut passes it as `shortcut =` (`KaidButton`, `IconButton`, `Pills`; `ShortcutTooltip` for anything else): its tooltip says the keys. A menu entry gives its keys to `action(label, keys)`. A new shortcut gets both.
- Jewel: pass `VerticallyScrollableContainer`'s state **by name** (`scrollState = …`); menus go through `KaidMenu`.
- There is no menu bar: the project's actions are in the menu of its name in the title bar, and in ⌘N, ⌘O, ⌘W, ⌘,.
- A click on an image of a root shows it as the first image of a strip (`ProjectUi.selectRootImage`, `stripOfRootImage`): the selection stays the root's image, so that the calls from it make a child as before, but the viewer shows the strip that starts from it, or one to come that the first call makes. The first image of a strip that starts from another strip is shown the same way (`ProjectUi.selectOrigin`, `stripShownFrom`): the selection is that frame of the parent strip, the window stays on the strip; a button before the first image of every strip goes back to where it comes from, its discussion or the parent strip at that frame (`ProjectUi.showOriginInParent`). There is no "Partir de cette image" mode nor "Agrandir" button (the user's choice, against the design).
- A strip is drawn as a line of progression, not as the design's film (no perforations, no scissors): its images are steps joined by a line, and `BranchMarker` (a fork, the branch leaving the line) is where the next call leaves it, its tooltip the composer's note; the strips that go on from its end are a grid of thumbnails of their last images, half a step, two rows filled down then across (`BranchesGrid`) (the user's choice).
- Several nodes are chosen in the tree with ⌘-click (one more or one less) and ⇧-click (the rows from the last one ⌘-clicked): `ProjectUi.marked`, emptied by any `select`. The window keeps showing `ProjectUi.node`; the menu of a chosen row (`nodesMenu`), ⌫ and ⌘E act on them all. They are deleted at once by `Project.deleteNodes`: one by one, a strip joined to its parent would lose its id before its turn.
- The layers and the objects of a frame are shown with the interface of its versions, each named as the model called it (`versionName`), in a row that scrolls. The frame chosen in the line (`ProjectUi.version` null) is shown whole (`PartsStage`): all of them stacked in their order, and on their right their list from the top down, each with an eye (`ProjectUi.hiddenParts`, kept on the same layers when one is deleted: `partDeleted`) and a menu (export the image, show it alone, delete it); one chosen in the row is shown alone. The buttons under the list export those that are shown, as their labels count them (a layered SVG, PNGs in a folder); the menus of an object make it a mask (`partsEntries`), and have no export of the layers.
- The image shown big (`ProjectUi.zoomed`, a click on the stage's image) is a window of its own (`ImageWindow`), modal and always maximised (the user's choice): the bar of the actions, which close it and go on in the project's window (`ClosingImageActions`, except Export), and the image, zoomed by the wheel, the buttons and ⌘+ ⌘- ⌘0 from the whole image or its real size, the smaller, to 800 %, moved by a drag (`ZoomState`, tested in `ZoomStateTest`).
- Every action is set up in the project's window, none in the right panel nor in a window of its own (the user's choice): `ProjectUi.action` (an `ImageAction`, null for a variation, the composer's own) is the one chosen in the bar of the actions, shown selected there. The composer (`ActionComposer`) asks what it needs (a mask's prompt and versions, the details of the layers or the objects and the objects' thinking level, an upscale's size, an extended frame's width, height, place of the image and format) and runs it, then is a variation's again. It lasts while its image is selected and the panel's model offers it (`actionOn`); Escape, its close button or a second click on its button ends it.
- The right panel's parameters are the action's (`ToolParams.kt`, the user's choice): `toolParams` gives the values its call takes and those it sets, which the panel shows greyed with that value (a mask edit keeps the image's format; the layers, the objects and an upscale are Nano Banana 3's, with no file; the layers think at the highest, the objects at `segmentationThinking`; an upscale chooses its size there, `upscaleTarget`; an extended frame is Nano Banana 3's at the format and the size of its new frame, with the prompt's files). The composer runs with the same; `changeToolParams` puts what the user changes where it is kept, so that the panel's own parameters stay for the variations. Keep it true to `Generator.request`.
- A mask edit draws its mask on the stage, in place of the image and its line (`MaskStage`, its state `ProjectUi.mask`, loaded by `ProjectScreen` from the image and `initialMask`), with the panel's parameters. Its keys come first in `handleProjectKey` (`maskKeys`), and the window's ⌫ ↩ M F2 do nothing meanwhile: ⌫ would delete the node. It has no eraser (Subtract does it); a selection is deleted from its menu, unless it is the only one (`MaskModel.removeSelection`, which keeps the undo of the others).
- The image's window is modal (the user's choice): Jewel has no decorated dialog, so `ProjectWindow` disables itself while it is open, and `ModalTo` brings it back when the project's is clicked.
- The About window is a `DialogWindow` modal for the whole application, with the system's title bar, transparent on macOS, laid out as KaSH's and KaTTY's (the user's choice): a dialog can be modal, a `DecoratedWindow` cannot. It opens from the application menu of macOS and from the bottom of the settings' sections.
- There is no "Nouvelle discussion" window, though the specification and the design have one (the user's choice): "+" empties the selection (`ProjectUi.startNewDiscussion`), the composer makes a root, and the right panel holds every parameter. Do not bring a window back for it.
- The files of a prompt replace the specification's reference images (the user's choice): `Params.files` (`PromptFile`: the file copied in `images/`, its name, its type), added in the composer (`ComposerFiles`, the clip of `PromptField`, a drop anywhere on the window, which the prompt's box says while files are dragged: `ProjectUi.draggingFiles`), sent with that prompt only and then emptied, listed under it in the conversation and the Infos tab (`PromptFilesList`), opened with the system from a copy that has their name (`openPromptFile`). The prompt made again keeps its own (`generateAgain`, `actionAgain`); selecting a node keeps the composer's. A text goes as text, the rest as data; a model only gets what it reads (`ImageModel.fileTypes`, from real calls: see `ECARTS-API.adoc`): the composer waits otherwise (`filesProblem`), and the files of the context that it does not read stay home (`contextContents`). The references of older projects become files when they are loaded (`Params.migrated`).
- A custom format (`63:88`, the user's choice) is a `Params.aspectRatio` that the API does not have (`Formats.isCustom`): a first image of it is drawn over a grey canvas of its format, wholly masked, at the biggest size in whole 32 px patches of the size's budget, 2K at most (`Formats.canvasSize`, `Generator.CANVAS_INSTRUCTION`); an image of it keeps it when the call asks for no format (`Params.drawsOverCanvas`, `forSource`, which the UI applies to every call). The panel writes it under the API's formats (`CustomFormatRow`), the last one kept in the settings (`ProjectUi.customFormat`). An upscale keeps its proportions exactly only when it doubles it (or quadruples it, to 8K): see `ECARTS-API.adoc`.
- KaID offers two models, Nano Banana 3 and Nano Banana 2 Lite (`ImageModels.all`); Nano Banana 2.1 is no longer offered (the user's choice: neither cheaper nor quicker than Nano Banana 3), but older projects name it (`ImageModels.retired`). A call takes its model from `ImageModels.of` (the default one for a model not offered); what says the model of an image or prices a call takes it from `ImageModels.known` or `find`, a retired one included.
- Commit messages are in English, a sentence that says what the commit does.
