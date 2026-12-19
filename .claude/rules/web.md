---
paths:
  - "web/**"
  - "render/**"
---

# Web viewer (`web`) and rendering in the browser

- Text in `render` is measured and drawn via `textWidth`/`text` (`Text.kt`): Skiko's simple text functions do not
  work in the Wasm build. The browser has no system fonts; the viewer bundles Noto Sans (OFL) and passes the
  typefaces to `DiagramStyle`.
- Build: `./gradlew :web:wasmJsBrowserDistribution`, serve `web/build/dist/wasmJs/productionExecutable/` (e.g.
  `python3 -m http.server`). The development build (`wasmJsBrowserDevelopmentExecutableDistribution`) has function
  names in stack traces.
- Look at it in Chromium on Xvfb with `--use-angle=swiftshader --enable-unsafe-swiftshader` (WebGL2 without GPU;
  headless screenshots stay blank). Console and stack traces via `--remote-debugging-port` and the DevTools protocol.
- Downloads land in `~/Downloads`: move test files away afterwards.
- Exported images of the render tests: `render/build/test-output/`.
