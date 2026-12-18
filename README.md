<p align="center"><img src="app/icons/ermaster2.png" alt="ERMaster2 icon" width="128" height="128"></p>

# ERMaster2

Standalone ER diagram editor for Linux, Windows and macOS, inspired by
[ERMaster](https://ermaster.sourceforge.net/) (Eclipse plugin, Apache 2.0).
Rewritten from scratch in Kotlin with Compose Multiplatform Desktop. The user interface is in German and English.

> ERMaster2 is an independent project. It is not affiliated with, endorsed by or maintained by the authors of the
> original ERMaster, and it contains no code from it. ERMaster served only as a reference for the user experience and
> for reading its `.erm` file format.

**Status:** The version 1 scope is largely in place: import ERMaster `.erm` files, the schema of PostgreSQL, MySQL, MariaDB and SQLite databases, SQL (DDL) files and tables from a spreadsheet, edit the model
(tables, columns, indexes, constraints, relationships, notes; undo/redo, copy/paste, colors, bendpoints),
save in the native `.erm2` format, and export PostgreSQL, MySQL, MariaDB or SQLite DDL (options dialog with live preview) as well as PNG and SVG.
Sample model to try: [samples/shop.erm2](samples/shop.erm2), also in the [web viewer demo](https://retsb.github.io/ermaster2/?file=shop.erm2). Third-party components and their licenses: [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md). Details and backlog: [docs/status.md](docs/status.md). User manual: [English](docs/manual.en.md), [German](docs/manual.md). File format, also as a guide for editing models with an AI: [docs/format.md](docs/format.md) and [docs/erm2.schema.json](docs/erm2.schema.json).

## Installation

Download the package for your system from the [releases](https://github.com/retsb/ermaster2/releases) page. The packages
bring their own Java runtime; nothing else needs to be installed. `SHA256SUMS.txt` in the release lists the checksums
(`sha256sum -c SHA256SUMS.txt --ignore-missing`).

- **Linux** (x64): `sudo apt install ./ermaster2_<version>_amd64.deb` (Debian, Ubuntu) or
  `sudo dnf install ./ermaster2-<version>-1.x86_64.rpm` (Fedora). ERMaster2 then appears in the application menu under
  Development.
- **Windows** (x64): run the `.msi` or `.exe`; it installs for the current user without administrator rights.
- **macOS** (Apple silicon): open the `.dmg` and drag the app into Applications.

The packages are **not signed**, so the systems warn before the first start:

- Windows SmartScreen ("Windows protected your PC"): click **More info**, then **Run anyway**.
- macOS Gatekeeper ("cannot be opened" / "could not verify"): try to open the app once, then go to
  **System Settings → Privacy & Security** and click **Open Anyway**. Alternatively, in the Terminal:
  `xattr -dr com.apple.quarantine /Applications/ermaster2.app`.

The web viewer of a release (`ermaster2-viewer-<version>.zip`) is a folder of static files for any web server.

## Goals for version 1

- Load existing ERMaster files (`.erm`, read-only)
- Edit the model, own file format
- Up-to-date PostgreSQL (identity, GIN/GiST/BRIN, partial and expression indexes, INCLUDE, NULLS NOT DISTINCT,
  pgvector with HNSW/IVFFlat indexes, …)
- Export: SQL (DDL) and images (PNG/SVG)

Background: [docs/analysis.md](docs/analysis.md) (analysis of the original), [docs/gui-concept.md](docs/gui-concept.md) (UI concept).

## Build and run

Requirement: JDK 25. Gradle comes with the wrapper.

```bash
./gradlew build                      # compile + tests
./gradlew :app:run                   # start the app
./gradlew :app:run --args="file.erm"
./gradlew :app:packageDistributionForCurrentOS   # installer (.deb/.rpm, .msi/.exe)
./gradlew :web:wasmJsBrowserDevelopmentRun        # web viewer in the browser (development server)
./gradlew :web:wasmJsBrowserDistribution          # web viewer as static files: web/build/dist/wasmJs/productionExecutable/
```

Installers have to be built on the respective operating system. The CI (`.github/workflows/build.yml`)
builds and tests on Linux, Windows and macOS and produces packages for all three (`.deb`/`.rpm`, `.msi`/`.exe`, `.dmg`), plus the web viewer. The version is set in
`gradle.properties`. Releasing: add the version's section to [CHANGELOG.md](CHANGELOG.md), then push a tag `v<version>`;
the release workflow (`.github/workflows/release.yml`) builds all packages and creates a draft release with them and
their checksums, to be published by hand.

The **web viewer** is a read-only page for `.erm2` files that runs in the browser (Kotlin/Wasm, needs WebGL2). The
static files can be served by any web server; `?file=<address>` opens a file right away.

## Modules

| Module | Content |
|---|---|
| `core/model` | domain model (immutable, no UI) |
| `core/edit` | editing steps, undo/redo history, copy/paste (no UI) |
| `core/erm-import` | importer for ERMaster files |
| `core/db-import` | reads the schema of a database (PostgreSQL, MySQL, MariaDB, SQLite file) or of an SQL file into a model; JDBC drivers are fetched on first use, not shipped |
| `core/format` | native file format `.erm2` (JSON, versioned) |
| `core/dialect` | one configuration file per database (types, names, features; `src/commonMain/dialects/*.json`), model check |
| `dialect/postgres` | PostgreSQL DDL generation, tested against real PostgreSQL 18 and 19 |
| `dialect/sqlite` | SQLite DDL generation, tested against real SQLite (in-process) |
| `dialect/mysql` | MySQL and MariaDB DDL generation, tested against MySQL 8.4 and 9.7 and MariaDB 10.11 and 13.1 (Testcontainers) |
| `dialect/all` | lookup of the dialect of a model's database |
| `render` | diagram layout and drawing (Skia): screen and export |
| `app` | desktop UI (Compose) |
| `web` | read-only web viewer (Compose for Web, Kotlin/Wasm) |

`core/model`, `core/edit`, `core/dialect`, `core/format`, `render` and the `dialect` modules are Kotlin Multiplatform modules (JVM and
Wasm); their tests run on the JVM. JVM only: file access, SVG export and deriving view columns (JSqlParser).

Tests with real `.erm` files use `testdata/`. The directory is not under version control and only exists locally;
if it is missing, these tests are skipped.

## License

ERMaster2 is licensed under the [Apache License 2.0](LICENSE). Third-party components and their licenses are listed in
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md). "ERMaster" is the name of the original Eclipse plugin; it is used here
only to describe compatibility and origin.
