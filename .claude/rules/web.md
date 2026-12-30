---
paths:
  - "web/**"
  - "render/**"
---

# Web viewer (`web`) and rendering in the browser

- Text in `render` is measured and drawn via `TextFont` (`Text.kt`, also the fallback for missing characters) and
  `textWidth`/`text`: Skiko's simple text functions do not work in the Wasm build. The shaped lines used there instead are slow to make and therefore cached (`RecentCache`, #223). The browser has no system fonts;
  the viewer bundles Noto Sans (OFL) and passes the typefaces to `DiagramStyle` (the same files go into the jar of `render`
  for the desktop, `BundledFonts`); Noto Sans JP (a subset) is loaded
  only once Japanese text comes up (`Fonts.kt`) and is also preloaded as the Compose UI's fallback.
- Symbols font: with fontTools, `python3 -m fontTools.subset <font> --unicodes=… --layout-features= --no-hinting --output-file=…` for `NotoSansMath-Regular.ttf`
  (2190-2195, 2212; also `--drop-tables+=MATH`) and `NotoSansSymbols2-Regular.ttf` (25B8, 25BE, 2713), then `python3 -m fontTools.merge` of both.
- Build: `./gradlew :web:wasmJsBrowserDistribution`, serve `web/build/dist/wasmJs/productionExecutable/` (e.g.
  `python3 -m http.server`). The development build (`wasmJsBrowserDevelopmentExecutableDistribution`) has function
  names in stack traces.
- Look at it in Chromium on Xvfb with `--use-angle=swiftshader --enable-unsafe-swiftshader` (WebGL2 without GPU;
  headless screenshots stay blank). Console and stack traces via `--remote-debugging-port` and the DevTools protocol.
- Viewer and editor are one page: `EditorState.readOnly` until the button "Edit"; `?edit` starts the editor with an empty model. The reading mode is tested on the JVM (`ReadingUiTest` in `app`). Keys and clipboard: `PageInput.kt` in `ui` (`docs/decisions.md`).
- Test typing and keys with Playwright in Chromium, Firefox and WebKit (its stand-in for Safari), with pauses as a person makes them: right after a click the
  name field needs a moment (up to 150 ms in the development build) until it has the focus. For timing use the production build, it is several times faster.
- Compose would load fonts for characters it lacks from `fonts.gstatic.com` by itself; `ownFontsOnly` (`Main.kt`) switches that off for every `ComposeViewport`.
- Downloads land in `~/Downloads`: move test files away afterwards.
- Exported images of the render tests: `render/build/test-output/`.
