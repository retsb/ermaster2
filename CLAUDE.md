# ERMaster2 – notes for Claude

Personal, machine-specific notes go into `CLAUDE.local.md` (not committed, listed in `.gitignore`).

Standalone, modern successor to the ERMaster Eclipse plugin (Kotlin + Compose Multiplatform Desktop).
**Open work and its details: the issues in the GitHub project** (`gh issue list`, see "Git, GitHub, packages");
**basic decisions and known limitations: `docs/decisions.md`**. Read both at the start of a session; keep the issue
texts up to date while working on them (details, dated decisions, links to commits and pull requests) and update
`docs/decisions.md` when a project-wide decision or a lasting limitation comes up. Real open problems become issues.

## Rules

- Language
  - Everything that ends up on GitHub is in **English**: commit messages, documentation (`docs/`, `README.md`,
    this file), code comments, test names and test messages, CI step names, issues, pull requests,
    the GitHub project (items, README, status updates).
  - The app's **user interface is German and English** (UI texts, status messages, import warnings, section headings
    in the generated SQL, default names): every user-visible text is written as a pair `tr("Deutsch", "English")`
    (`core/model` `Texts.kt`). German is the default in tests; tests check the texts verbatim. The user picks the
    language under "Einstellungen → Sprache" (default: system language).
  - The **user manual** exists twice: `docs/manual.md` (German, describes the German UI; the original) and
    `docs/manual.en.md` (English translation with the English UI labels from the `tr()` pairs). Keep both in step.
    The same holds for its appendix `docs/conversion.md`/`docs/conversion.en.md` (what "save for another database"
    does per target database), which changes with `DatabaseConversion` and the dialect configurations.
  - Older commits (up to `06fcbc1`) have German messages; history is not rewritten for that.
- Only newly created files go into the repository. `testdata/`, `legacy/` and the old manual
  (`ER Master.html`, `ER Master_files/`) are local only and are never committed.
- Never name where the test corpus comes from (project or folder names outside this repo) in anything committed;
  refer to it as `testdata/` only (history rewritten for this on 2026-12-18).
- Commit and push only when the user asks.
- The old ERMaster is a reference only; no code is taken over.
- `.erm` is only read, never written. Saving uses the native format `.erm2`.
- When a backlog item is finished, also move the matching item in the GitHub project to "Done" (an issue closed by `Closes #…` moves there by itself).
- Every user-visible feature or behavior change also updates `docs/manual.md` and `docs/manual.en.md` in the same commit. Screenshots for it
  live in `docs/images/` and are copied from the UI test output (`app/build/test-output/`). UI tests take them with `manualShot(name)`
  (`ManualShots.kt`), which writes `<name>.png` with the German UI for `manual.md` and `<name>-en.png` with the English UI for
  `manual.en.md`. Status messages that should follow a language switch are set with `editor.say { tr(…) }`.

## Architecture

| Module | Content | Rule |
|---|---|---|
| `core/model` | immutable domain model, references by ID only | free of UI and serialization |
| `core/edit` | editing steps as pure functions, undo history (`History`), copy/paste (`ClipboardEdits`), tables from TSV (`TsvTables`), saving for another database (`DatabaseConversion`: types through `types.portable`, report, choices per rule) | no UI; deleting cleans up dependents |
| `core/erm-import` | `.erm` importer; `testFixtures`: parser for reference DDL | reads direct child elements only |
| `core/db-import` | schema import from a database (`PostgresImporter`: system catalog; `MysqlImporter`: `information_schema` of MySQL and MariaDB, MariaDB Connector/J; `SqliteImporter`: pragmas plus the stored `CREATE` text via `SqlTokens`; `H2Importer`: `INFORMATION_SCHEMA` of a file (read-only) or server; `OracleImporter`: the `ALL_*` views of the data dictionary, the session's own schema without a name; both fold upper-case names back with `UpperCaseNames`) and from an SQL file (`DdlImporter`, own parser on `SqlTokens`, no database) | JVM only; never writes to the database; round trip tests against the dialect's export; JDBC drivers are not shipped: `JdbcDrivers` downloads them (pinned version and SHA-256) or loads a local jar, for the session only |
| `core/ai-ops` | operations for an AI by name instead of ID (`ModelOps`: read, validate, DDL, tables, columns, relationships …); refusals throw `AiOpException` with an English message that names what exists | pure, no UI or network; the MCP tools (`mcp`) map onto it |
| `core/format` | `.erm2` (JSON with `format`/`version`/`database`), own transfer classes | reflect every model change here; incompatible → raise `FORMAT_VERSION` (migration only if the user asks; version 1 was dropped without one) |
| `core/dialect` | one configuration file per database (`src/commonMain/dialects/<id>.json`, schema `dialect.schema.json`; embedded as `DialectSources` at build time), `TypeSystem`, `Naming`, `ModelCheck`, `Dialect` interface, `DdlOptions`; JVM: `ViewColumns` (view columns from the query, JSqlParser) | database knowledge that is data goes into the JSON, not into code; never hard-code PostgreSQL elsewhere, ask `DialectConfig.of(diagram.database)` |
| `dialect/postgres` | DDL generator (`PostgresDialect`) | add every new SQL feature to the database test |
| `dialect/sqlite` | DDL generator (`SqliteDialect`): foreign keys inside `CREATE TABLE`, comments as `--`, STRICT/WITHOUT ROWID | add every new SQL feature to the database test |
| `dialect/mysql` | DDL generator for the MySQL family (`"family": "mysql"` in the configuration): `MysqlDialect` and `MariadbDialect` share `MysqlDdlGenerator`: backticks, `AUTO_INCREMENT`, comments as `COMMENT '…'`, foreign keys via `ALTER TABLE`, no schemas; differences come from the configuration | add every new SQL feature to the database test (`MysqlFamilyDatabaseTest` serves both) |
| `dialect/h2` | DDL generator (`H2Dialect`): schemas before the drop section (H2 refuses `DROP … IF EXISTS` in a missing schema), identity, arrays as `type array`, HASH/SPATIAL indexes, `NULLS NOT DISTINCT`, materialized views as normal ones (they do not survive closing a database file), `COMMENT ON` | add every new SQL feature to the database test |
| `dialect/oracle` | DDL generator (`OracleDialect`, 23ai and newer): schemas are users (qualified, not created), identity, `DROP … IF EXISTS … CASCADE CONSTRAINTS PURGE`, bitmap and function-based indexes, foreign keys via `ALTER TABLE` with ON DELETE only, `COMMENT ON` (index comments as `--`) | add every new SQL feature to the database test |
| `dialect/all` | `Dialects.of(database)` | knows every dialect module |
| `mcp` | MCP tools (`McpTools`: names, schemas, mapping onto `ModelOps`; `ModelHost`) shared by both servers; standalone stdio server (`StdioServer`, `FileHost`: reads the `.erm2` file before every call, writes every change at once), started by the app's launcher with `--mcp-stdio` (for development: `./gradlew :app:createDistributable`, then `app/build/compose/binaries/main/app/ermaster2/bin/ermaster2 --mcp-stdio`) | JVM only; stdout belongs to the protocol; the app's HTTP server (`McpServer`, `McpService`, Ktor CIO on 127.0.0.1 with a bearer token) stays in `app` |
| `render` | layout, hit tests, handles, drawing on `org.jetbrains.skia.Canvas`; `AutoArrange` (placing imported tables) | editor and export share the same code |
| `app` | Compose UI; `EditorState` holds history, selection, tool, clipboard | every diagram change goes through `EditorState.edit(mergeKey)` |
| `web` | read-only web viewer (Kotlin/Wasm): open `.erm2`, view, PNG/SQL download | no editing yet (web editor is a backlog item) |

Adding a database: follow the checklist `docs/adding-a-database.md` and extend it.

`core/model`, `core/edit`, `core/ai-ops`, `core/dialect`, `core/format`, `render` and the `dialect` modules are Kotlin Multiplatform (JVM + wasmJs):
code goes to `commonMain` unless it needs the JDK (then `jvmMain`, e.g. file access, SVG export, `ViewColumns`
with JSqlParser); tests live in `jvmTest`. Text in `render` is measured and drawn via `textWidth`/`text`
(`Text.kt`): Skiko's simple text functions do not work in the Wasm build. The browser has no system fonts; the viewer
bundles Noto Sans (OFL) and passes the typefaces to `DiagramStyle`.

App icon: source `app/icons/ermaster2.svg`; regenerate `ermaster2.png` (512 px), `ermaster2.ico` (16–256 px) and
`app/src/main/resources/ermaster2.png` (256 px, window icon) with ImageMagick after changing it.

`.erm` format knowledge: `docs/analysis.md` section 4; original code in `legacy/svn/` (local; reload with
`wget -r -l inf -np -nH --cut-dirs=3 -R "index.html*" -e robots=off https://svn.code.sf.net/p/ermaster/svn/org.insightech.er/` in `legacy/svn/`).
GUI reference: `docs/gui-concept.md` and the screenshots in `ER Master_files/`.

## Build and test

- Everything: `./gradlew build`; a single module e.g. `./gradlew :core:erm-import:test` (multiplatform modules: `:core:edit:jvmTest`).
  The build cache is on (`gradle.properties`): unchanged tests are not run again (`FROM-CACHE`); force them with
  `--rerun-tasks` or `cleanTest`. Test inputs besides the code: `testdata/` and whether Docker is reachable (root `build.gradle.kts`).
- App: `./gradlew :app:run --args="<path.erm or .erm2>"`.
- Test data via the system property `ermaster2.testdata` (→ `testdata/`); without it the corpus tests are skipped.
- `dialect/postgres` runs the DDL in PostgreSQL 18 and 19 via Testcontainers (images `pgvector/pgvector:pg18`/`pg19`:
  official PostgreSQL plus pgvector; requires Docker with Linux containers, otherwise skipped) and reads it back with the PostgreSQL import. Generated scripts: `dialect/postgres/build/test-output/sql/`.
- `dialect/sqlite` runs the DDL in SQLite in-process (`sqlite-jdbc`, no Docker), also the whole test corpus switched to
  SQLite and read back with the SQLite import; the reserved words of `sqlite.json` are checked against SQLite itself. Scripts: `dialect/sqlite/build/test-output/sql/`.
- `dialect/h2` runs the DDL in H2 in-process, no Docker: the current version (`libs.h2`) and the oldest supported one
  (`libs.h2.oldest`, loaded from its own class loader), also the whole corpus translated to H2; checks the reserved
  words and type rules of `h2.json` against H2 itself; reads everything back with `H2Importer` and the DDL import (the export and
  H2's `SCRIPT NODATA`). Scripts: `dialect/h2/build/test-output/sql/h2-<version>/`.
- `dialect/mysql` runs the DDL in MySQL 8.4 and 9.7 and in MariaDB 10.11 and 13.1 via Testcontainers (`GenericContainer`, Docker needed, otherwise skipped),
  also the whole corpus translated to each; reads it back with `MysqlImporter` and compares with `mysqldump`/`mariadb-dump` → `DdlImporter`;
  checks the reserved words and type rules of `mysql.json`/`mariadb.json` against the servers. Scripts: `dialect/mysql/build/test-output/sql/<id>/`.
- `dialect/oracle` runs the DDL in Oracle Database Free 23.4 and 23.26.4 via Testcontainers (`gvenzl/oracle-free:*-slim`,
  Docker needed, otherwise skipped; driver ojdbc17), also the whole corpus translated to Oracle (as SYSTEM with
  `ALTER SESSION SET CURRENT_SCHEMA`), checks the result in the data dictionary and the reserved words and type rules of
  `oracle.json` against both versions; reads everything back with `OracleImporter` and the DDL import (the export and a
  `DBMS_METADATA.GET_DDL` dump). Scripts: `dialect/oracle/build/test-output/sql/oracle-<version>/`.
- Images to look at: `render/build/test-output/` (exports), `app/build/test-output/` (screenshots from UI tests).
- Web viewer: `./gradlew :web:wasmJsBrowserDistribution`, serve `web/build/dist/wasmJs/productionExecutable/` (e.g.
  `python3 -m http.server`), open in Chromium on Xvfb with `--use-angle=swiftshader --enable-unsafe-swiftshader`
  (WebGL2 without GPU; headless screenshots stay blank). Console and stack traces via `--remote-debugging-port`
  and the DevTools protocol; the development build (`wasmJsBrowserDevelopmentExecutableDistribution`) has function
  names. Downloads land in `~/Downloads`: move test files away afterwards.
- UI tests (`app`, Compose ui-test, `runComposeUiTest`/`runDesktopComposeUiTest` from `androidx.compose.ui.test.v2`)
  run headless. Bring off-screen nodes into view with `performScrollTo()` before clicking.
- Check the real app without disturbing the developer's desktop: virtual screen `Xvfb :99 -screen 0 1600x1000x24 &`,
  then `DISPLAY=:99 ./gradlew :app:run --args=…`, operate with `DISPLAY=:99 xdotool` (mousemove/click/key),
  screenshot with `DISPLAY=:99 import -window root <file>`, clipboard with `xclip -o -selection clipboard`.
  Without a window manager the window sits at (48, 48); click into the window first to get keyboard focus;
  use shortcuts rather than arrow keys in menus. For window stacking issues start a window manager
  on the virtual screen (e.g. Cinnamon's `DISPLAY=:99 muffin --replace &`) and inspect `xprop -root _NET_CLIENT_LIST_STACKING`
  and `WM_TRANSIENT_FOR`. Stop the app, the window manager and Xvfb afterwards.

## Git, GitHub, packages

- Branches (git flow, without the git-flow tool, since 2026-12-18): `main` holds releases only, `develop` is the
  integration branch, work happens on `feature/<number>-<name>` branches from `develop` (see below) and is merged back into `develop`;
  a release merges `develop` into `main` and tags it there.
- Remote `origin` = `git@github.com:retsb/ermaster2.git`, branches `main` and `develop`. The repo uses **SHA-256 object IDs** (a GitHub repo for it must be
  created via REST with `hash_algorithm=sha256`; `gh repo create` makes SHA-1 repos, and the algorithm cannot be changed).
- GitHub project: https://github.com/users/retsb/projects/2 (views "Board" and "Backlog", fields Status Todo/In Progress/Done
  and Priority Very high/High/Normal/Low/Very low; README/short description via GraphQL `updateProjectV2`, status and priority via
  `updateProjectV2ItemFieldValue`). Work items are repository issues (since 2026-12-18, the former drafts converted; finished
  ones closed as completed); new items are created as issues and added to the project (`addProjectV2ItemById`).
  **Every issue has a priority** (since 2026-12-19): set it when creating the issue; Normal unless the user says otherwise.
  **Every issue has an issue type** (Feature, Bug or Task; GraphQL `updateIssueIssueType`) instead of labels such as
  `enhancement` or `bug`.
- Everything is linked by the issue number, as a Jira key would be: branch `feature/<number>-<short-name>` from `develop`
  (without a number only for small changes that have no issue), `#<number>` in commit messages, `Closes #<number>` in the
  pull request (or `Part of #<number>` when the issue goes on), and `(#<pr>)` after the entry in `CHANGELOG.md`.
  Pull requests go into `develop`, the default branch, so that `Closes` closes the issue on merging.
  `main` and `develop` are protected: no force push, no deletion (also for admins).
  `gh pr edit` fails on this repo (Projects classic is deprecated); change pull requests with `gh api -X PATCH repos/retsb/ermaster2/pulls/<n>`.
- CI (`.github/workflows/build.yml`): build and tests on Linux, Windows, macOS for pull requests, pushes to `develop`/`main`
  and `v*` tags (not for pushes to feature branches; documentation-only changes are skipped; by hand via `gh workflow run build.yml --ref <branch>`);
  the Gradle build cache comes from the `develop` builds (pull requests only read it); packages and the web viewer only after merging, not in pull requests;
  packages for Linux (`.deb`, `.rpm`),
  Windows (`.msi`, `.exe`) and macOS (`.dmg`, unsigned) as artifacts. The version lives in `gradle.properties` only;
  the Windows `upgradeUuid` in `app/build.gradle.kts` must never change. Check results with `gh run list` / `gh run view <id> --log-failed`.
- Release: add the version's section to `CHANGELOG.md`, push tag `v<version>` → `.github/workflows/release.yml` builds the packages and
  creates a draft release (notes from `CHANGELOG.md` plus `.github/release-footer.md`, `SHA256SUMS.txt`); publishing stays manual.
- Packages are built with Temurin 25 (`javaHome` in `app/build.gradle.kts`), not with whatever JDK is installed locally.
