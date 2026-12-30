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
  only for models with Japanese text and is also preloaded as the Compose UI's fallback.
- Build: `./gradlew :web:wasmJsBrowserDistribution`, serve `web/build/dist/wasmJs/productionExecutable/` (e.g.
  `python3 -m http.server`). The development build (`wasmJsBrowserDevelopmentExecutableDistribution`) has function
  names in stack traces.
- Look at it in Chromium on Xvfb with `--use-angle=swiftshader --enable-unsafe-swiftshader` (WebGL2 without GPU;
  headless screenshots stay blank). Console and stack traces via `--remote-debugging-port` and the DevTools protocol.
- Downloads land in `~/Downloads`: move test files away afterwards.
- Exported images of the render tests: `render/build/test-output/`.
