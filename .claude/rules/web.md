---
paths:
  - "web/**"
  - "web-test/**"
  - "render/**"
---

# Web editor (`web`) and rendering in the browser

- Text in `render` is measured and drawn via `TextFont` (`Text.kt`, also the fallback for missing characters) and
  `textWidth`/`text`: Skiko's simple text functions do not work in the Wasm build. The shaped lines used there instead are slow to make and therefore cached (`RecentCache`, #223). The browser has no system fonts;
  the page bundles Noto Sans (OFL) and passes the typefaces to `DiagramStyle` (the same files go into the jar of `render`
  for the desktop, `BundledFonts`); Noto Sans JP (a subset) is loaded
  only once Japanese text comes up (`Fonts.kt`) and is also preloaded as the Compose UI's fallback.
- Symbols font: with fontTools, `python3 -m fontTools.subset <font> --unicodes=… --layout-features= --no-hinting --output-file=…` for `NotoSansMath-Regular.ttf`
  (2190-2195, 2212; also `--drop-tables+=MATH`) and `NotoSansSymbols2-Regular.ttf` (25B8, 25BE, 2713), for `NotoSansJP-Regular.ttf` 65E5, 672C, 8A9E (日本語 in the menu; `--drop-tables+=vhea,vmtx,BASE,STAT,GPOS,GSUB`), then `python3 -m fontTools.merge` of all.
- Build: `./gradlew :web:wasmJsBrowserDistribution`, serve `web/build/dist/wasmJs/productionExecutable/` (e.g.
  `python3 -m http.server`). The development build (`wasmJsBrowserDevelopmentExecutableDistribution`) has function
  names in stack traces.
- Look at it in Chromium on Xvfb with `--use-angle=swiftshader --enable-unsafe-swiftshader` (WebGL2 without GPU;
  screenshots of the full Chromium run headless stayed blank, those of Playwright's headless shell with these flags are fine). Console and stack traces via `--remote-debugging-port` and the DevTools protocol.
- The page is the editor, there is no reading mode (`docs/decisions.md`). Keys and clipboard: `PageInput.kt` in `ui` (`docs/decisions.md`).
- `EditorPage`, `PageState` and `PageHost` are in `commonMain` of `ui`, so that `PageUiTest` (`app`) can test menu, files and questions with a made-up host; only `BrowserHost` and
  `Browser.kt` need a browser. File dialogs cannot be driven there: replace `showSaveFilePicker`/`showOpenFilePicker` by functions that return handles of `navigator.storage.getDirectory()`.
  A browser opens only one file dialog per click or key: never put one after another without a question between them.
- What the desktop's `Main.kt` shows for a state of `EditorState` (such as `PropertiesDialogWindow` for `dialog`), `EditorPage` has to show too. The UI tests in `app` cannot see that, since
  `AppDialog` is a real window on the JVM: test it in the browser (`web-test`), also with "properties in dialogs", and Esc with the caret in a field (#226).
- Browser tests (#227): `./gradlew :web-test:browserTest`, in CI after every Linux build. `WebPage` finds elements by `#<testTag>` or text, because Compose describes them in the
  page for screen readers; the text of a menu entry includes its shortcut. A model with a single table has it in the middle of the canvas (`clickDiagram`). A test also fails when
  the page logs an error or asks another server. Chromium's file dialogs are replaced there as described above.
- Regular expressions run in Kotlin's own engine there, several times slower than on the JVM: look for a plain word first when a long text is searched (`DdlImporter.guessDatabase`).
  Keep long texts out of text fields: 100 KB take 10 s, 320 KB over a minute (`PasteTarget`, #244).
- Slow computers show other bugs than fast ones: `Emulation.setCPUThrottlingRate` in Chromium (test "a slow computer loses no typed letter", #250).
- `AppDialog` is covered there with one dialog; a new dialog or key that behaves differently in a browser gets a test there.
- Test typing and keys by hand with Playwright in Chromium, Firefox and WebKit (its stand-in for Safari), with pauses as a person makes them: right after a click the
  name field needs a moment (up to 150 ms in the development build) until it has the focus. For timing use the production build, it is several times faster.
- Compose 1.13 can set a selection longer than the text when marked text is typed over, which WebKit answers with an exception that stops the user interface: `keepSelectionInText`
  (`Browser.kt`) prevents it. After an update of Compose try without it: type over marked text about ten times in WebKit, it failed in about one of three.
- Compose would load fonts for characters it lacks from `fonts.gstatic.com` by itself; `ownFontsOnly` (`Main.kt`) switches that off for every `ComposeViewport`.
- Downloads land in `~/Downloads`: move test files away afterwards.
- Exported images of the render tests: `render/build/test-output/`.
