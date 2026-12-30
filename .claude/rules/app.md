---
paths:
  - "app/**"
  - "ui/**"
---

# User interface (`ui`) and desktop app (`app`)

- `ui` (JVM + Wasm) holds the editor's user interface, `app` what only the desktop has. Both use the package `org.ermaster2.app`, so
  that moving a file between them changes no import. What a platform does its own way is declared in `Platform.kt` (dialog
  window, clipboard, color choice, tooltip, fonts …); look there before adding another `expect`. The UI tests are in `app` and
  run the JVM side; `./gradlew build` compiles the Wasm side, which has no tests yet (#227).
- Menu entries that app and page share are in `Menus.kt` (`MenuEntries`); `WindowMenu` shows them in the window, `PageMenuBar` in the page.
- Every diagram change goes through `EditorState.edit(mergeKey)`; `EditorState` holds history, selection, tool and
  clipboard. Status messages that follow a language switch: `editor.say { Txt.… }`.
- A field that writes to the model on every key has to allow for the model lagging behind: a value that comes back late must not replace what was typed
  since (`CompactField`, `TypingUiTest`, #225).
- Look and behavior: `docs/ux-guidelines.md`; colors from the Material 3 roles in `Theme.kt`.
- UI tests (Compose ui-test, `runComposeUiTest`/`runDesktopComposeUiTest` from `androidx.compose.ui.test.v2`) run
  headless. Bring off-screen nodes into view with `performScrollTo()` before clicking. Screenshots go to
  `app/build/test-output/`; images for the manual are taken with `manualShot(name)` (`ManualShots.kt`: `<name>.png`
  German, `<name>-en.png` English) and copied to `docs/images/`.
- Tests keep the app's settings (`AppSettings`) in memory (`MemoryPreferences`), never in the user's; a test that stores some calls
  `MemoryPreferences.clear()` before and after.
- The clip of the work with an AI (README, website; #96) is made by `AiClipTest`: after a visible change of the user interface run
  `./gradlew :app:test --tests '*AiClipTest*' --rerun`, watch `ai-clip.gif` and `ai-clip-en.gif` in `app/build/test-output/` and copy
  them with their still pictures (`.png`, for visitors who turned animations off) to `docs/images/`.
- Trying the real app: skill `run-app` (Xvfb `:99`, xdotool, screenshots, clean stop).
- App icon: source `app/icons/ermaster2.svg`; after changing it regenerate `ermaster2.png` (512 px), `ermaster2.ico`
  (16–256 px) and `ui/src/jvmMain/resources/ermaster2.png` (256 px, window icon) with ImageMagick. `ermaster2.icns` (macOS)
  is drawn with the margin macOS icons have: replace the `viewBox` by `-21 -21 298 298`, render 16, 32, 48, 128, 256, 512
  and 1024 px with `rsvg-convert`, pack them with `png2icns` (Debian: `librsvg2-bin`, `icnsutils`).
- `.erm2` files open by double click (#5): `fileAssociation` in `app/build.gradle.kts`, `app/icons/ermaster2.desktop`
  (jpackage's template with `%f`), `SystemOpen.kt` (macOS event); `.github/check-packages.sh` checks the packages.
- Packages: built with Temurin 25 (`javaHome` in `app/build.gradle.kts`); the Windows `upgradeUuid` there must never
  change. jpackage gets `app/icons` as `--resource-dir` (see `docs/decisions.md`).
- The app's MCP HTTP server (`McpServer`, `McpService`, Ktor CIO on 127.0.0.1 with a bearer token) lives here; the
  tools themselves are in `mcp`.
