<p align="center"><img src="app/icons/ermaster2.png" alt="ERMaster2 icon" width="128" height="128"></p>

# ERMaster2

[![Build](https://github.com/retsb/ermaster2/actions/workflows/build.yml/badge.svg?branch=main)](https://github.com/retsb/ermaster2/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/retsb/ermaster2)](https://github.com/retsb/ermaster2/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/retsb/ermaster2/total)](https://github.com/retsb/ermaster2/releases)
[![Platforms: Linux, Windows, macOS](https://img.shields.io/badge/platforms-Linux%20%7C%20Windows%20%7C%20macOS-lightgrey.svg)](https://github.com/retsb/ermaster2/releases/latest)
[![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE)

ERMaster2 is a free, open-source ER diagram editor for PostgreSQL, MySQL, MariaDB, SQLite, H2, Oracle and SQL Server: a
standalone desktop app for Linux, Windows and macOS. It also opens ERMaster `.erm` files, [without Eclipse](#coming-from-ermaster).

It is built around three ideas:

- **Quick and pleasant to work with, without clutter.** What made the Eclipse plugin
  [ERMaster](https://ermaster.sourceforge.net/) a joy to use, as a standalone app and rewritten from scratch.
- **Everything your database can do.** Not a lowest common denominator of all databases: each model belongs to one
  database (PostgreSQL, MySQL, MariaDB, SQLite, H2, Oracle or SQL Server), and ERMaster2 offers what that database offers.
- **Design together with your AI.** An AI assistant such as Claude Code works on the open model through a built-in
  [MCP](https://modelcontextprotocol.io/) server: you ask, the diagram changes in front of you, highlighted, and you
  keep or discard it with one click. Without the app running, the same tools work on `.erm2` files over stdio.

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/readme-dark.png">
  <img src="docs/images/readme-light.png" alt="ERMaster2 with the sample model: tables in three categories, relationships, a view and a note; the properties panel shows the selected table">
</picture>

**[Download](https://github.com/retsb/ermaster2/releases)** for Linux, Windows and macOS (see [Installation](#installation)) ·
[Website](https://retsb.github.io/ermaster2/) · [Try it in the browser](https://retsb.github.io/ermaster2/viewer/?file=shop.erm2) · [Paste your SQL](https://retsb.github.io/ermaster2/#sql) ·
User manual: [English](docs/manual.en.md), [German](docs/manual.md)

> ERMaster2 is an independent project. It is not affiliated with, endorsed by or maintained by the authors of the
> original ERMaster, and it contains no code from it. ERMaster served only as a reference for the user experience and
> for reading its `.erm` file format.

## Coming from ERMaster?

You have `.erm` files and want to open them without Eclipse? Install ERMaster2 (it brings its own Java runtime), choose
**File → Open…** and pick the file. ERMaster2 is an alternative to the Eclipse plugin, written from scratch by a separate project.

- **Taken over:** tables, columns with their types, keys and indexes, relationships, views, notes and categories, with
  their positions and colors, and the database the model was made for. Models for a database ERMaster2 does not support
  become PostgreSQL models.
- **Changed:** ERMaster2 has no logical names; where one differs from the physical name, it moves into the comment. Column
  groups become normal columns of each table.
- **Not taken over:** sequences, triggers, tablespaces, test data, inserted images and relationships with views. The
  import notes list what was left out or changed in your file.
- **Your `.erm` file stays as it is.** ERMaster2 only reads it and saves the model as a new `.erm2` file. It cannot write
  `.erm`, and it does not open the `.erm` files of the fork ERFlute.

Step by step with pictures: [Open .erm files without Eclipse](https://retsb.github.io/ermaster2/open-erm-files/). More in the manual: [files](docs/manual.en.md#files) and [how the database and its types are taken over](docs/manual.en.md#database).

## Features

### Quick and uncluttered

- Palette, canvas and a properties panel: the panel next to the diagram edits the selection directly, with no
  dialogs to open and close. Every change takes effect at once and can be undone. Whoever prefers dialogs can switch to them.
- Tools work by click or by drag; after creating an element the palette returns to selecting. Context menus offer
  what fits the element under the mouse, and the common steps have shortcuts.
- Small helpers instead of extra screens: type completion, search, alignment, orthogonal lines, copy and paste (also
  between models), tables and columns pasted from a spreadsheet, hints with a one-click fix.
- Light and dark appearance, English, German and Japanese user interface.

### Everything your database can do

- Types, keys and indexes as the chosen database knows them, for example in PostgreSQL identity columns, expression and
  partial indexes, INCLUDE, operator classes, GIN/GiST/BRIN, NULLS NOT DISTINCT and
  [pgvector](https://github.com/pgvector/pgvector) with HNSW/IVFFlat indexes; in MySQL and MariaDB `AUTO_INCREMENT`,
  `unsigned`, `enum`/`set`; in SQLite STRICT and WITHOUT ROWID tables; in H2 arrays, `enum`, `geometry`, intervals
  and HASH/SPATIAL indexes; in Oracle `number`/`varchar2` with byte or character lengths, `vector`, identity and
  bitmap indexes; in SQL Server `IDENTITY`, `nvarchar(max)`, clustered, filtered and INCLUDE indexes and comments as
  extended properties.
- Row-level security with its policies and extensions for PostgreSQL; for every database own SQL such as functions, types, triggers and
  grants as named blocks, written at the right place of the script.
- Whatever a table definition can say beyond that (table options such as partitioning or engines, special
  constraints such as EXCLUDE) is written as SQL in its place and kept through import, saving and export.
- Also for managed PostgreSQL and MySQL: Amazon RDS and Aurora, Azure Database for PostgreSQL and MySQL, Google Cloud
  SQL, Neon and Supabase.
- The model check knows the database: reserved words, type rules, length limits, missing foreign key indexes.
- The generated DDL is tested against the real databases: PostgreSQL 18 and 19, MySQL 8.4 and 9.7, MariaDB 10.11 and
  13.1, SQLite, H2 2.3 and 2.6, Oracle Database Free 23ai and 26ai, SQL Server 2019 and 2025. Reading the schema back gives the same model.

### Designing with an AI

![An AI adds a review table and two relationships, which appear highlighted in the diagram, then the missing indexes; a click on Keep accepts the change](docs/images/ai-clip-en.gif)

*The tool calls, their answers and the app are real; the prompts and the choice of the calls are scripted.*

- Ask an AI assistant such as Claude Code for "a review table linked to product and customer" or "indexes for all
  foreign keys", and watch the diagram change: new and changed tables and relationships are highlighted, a bar sums up
  the change, and all of the AI's steps form one undo step that you keep or discard.
- The AI addresses tables and columns by name, sees the same model check and hints as you do and gets the DDL of the
  model; whatever the app refuses comes back with an explanation instead of breaking the model.
- Off by default, reachable from this computer only and protected by a token; setting up Claude Code is one command
  copied from the settings dialog. See the [manual](docs/manual.en.md#ai-interface-mcp).
- Listed in the MCP directory [Glama](https://glama.ai/mcp/servers/retsb/ermaster2).
- The same operations work in a terminal, for assistants with a shell, scripts and CI:
  `ermaster2-cli shop.erm2 add-columns orders "note text"`, `… validate-model`, `… generate-ddl > schema.sql`.
  See the [tutorial](docs/tutorial-cli.en.md), which builds a model by hand and with an AI, and the
  [command line](docs/manual.en.md#command-line) in the manual.

### Comparing versions and migrating databases

- Compare a model with an older version of itself, such as the one in git: what was added, removed, changed or renamed in the schema,
  each difference leading to its element. Or track the changes from now on, without an older file.
- From the same two versions ERMaster2 writes a **migration script** for all seven databases. It is a draft to review, ERMaster2 never
  runs it: statements that would delete data are commented out (SQLite creates changed tables anew and copies the rows instead), and what
  has to be done by hand is named.
- Both also on the command line, for example in CI, and for an AI. More in the [manual](docs/manual.en.md#migration-script).

### Getting models in and out

- Opens ERMaster `.erm` files (read only), reads the schema of a running PostgreSQL, MySQL, MariaDB, H2, Oracle or
  SQL Server server or of an SQLite or H2 file, and reads SQL scripts (DDL, `pg_dump`, `mysqldump`, H2's `SCRIPT`,
  Oracle's `DBMS_METADATA`, SQL Server Management Studio's generated scripts). JDBC drivers are downloaded on first use and checked against
  a pinned checksum.
- Exports DDL with an options dialog and live preview, and images as PNG and SVG.
- Saves a copy of a model for another database (PostgreSQL, MySQL, MariaDB, SQLite, H2, Oracle, SQL Server): types, key generation and names
  are translated, and a report lists what changed and which SQL to check
  ([what it does per database](docs/conversion.en.md)).
- Saves in its own format `.erm2`: readable, diff-friendly JSON with a [description](docs/format.md) and a
  [JSON schema](docs/erm2.schema.json), so models can live in git and be edited by hand or by an AI tool. ERMaster2
  notices when the open file changes outside, shows what changed and takes it over as one undo step.
- A web editor (beta) opens, edits and saves `.erm2` files in the browser and makes models of `.erm` files and pasted SQL, for people who do not have the app
  ([what only the app can do](docs/manual.en.md#web-editor)).

A sample model to try: [samples/shop.erm2](samples/shop.erm2).

## Installation

Download the package for your system from the [releases](https://github.com/retsb/ermaster2/releases) page. The packages
bring their own Java runtime; nothing else needs to be installed. `SHA256SUMS.txt` in the release lists the checksums
(`sha256sum -c SHA256SUMS.txt --ignore-missing`).

- **Linux** (x64): `sudo apt install ./ermaster2_<version>_amd64.deb` (Debian, Ubuntu) or
  `sudo dnf install ./ermaster2-<version>-1.x86_64.rpm` (Fedora). ERMaster2 then appears in the application menu under
  Development.
- **Windows** (x64): run the `.msi` or `.exe`; it installs for the current user without administrator rights.
- **macOS** (Apple silicon): open the `.dmg` and drag the app into Applications.

Afterwards a double click on an `.erm2` file opens it in ERMaster2.

The packages are **not signed**, so the systems warn before the first start:

- Windows SmartScreen ("Windows protected your PC"): click **More info**, then **Run anyway**.
- macOS Gatekeeper ("cannot be opened" / "could not verify"): try to open the app once, then go to
  **System Settings → Privacy & Security** and click **Open Anyway**. Alternatively, in the Terminal:
  `xattr -dr com.apple.quarantine /Applications/ermaster2.app`.

The web editor (beta) of a release (`ermaster2-viewer-<version>.zip`) is a folder of static files for any web server.

## Documentation

- User manual: [English](docs/manual.en.md), [German](docs/manual.md); what changes when a model is saved for another
  database: [English](docs/conversion.en.md), [German](docs/conversion.md)
- Tutorial for the command line, by hand and with an AI: [English](docs/tutorial-cli.en.md), [German](docs/tutorial-cli.md)
- File format `.erm2`, also as a guide for editing models with an AI: [docs/format.md](docs/format.md),
  [docs/erm2.schema.json](docs/erm2.schema.json)
- Changes per version: [CHANGELOG.md](CHANGELOG.md); open work: [issues](https://github.com/retsb/ermaster2/issues) and the [project board](https://github.com/users/retsb/projects/2); basic decisions and known limitations: [docs/decisions.md](docs/decisions.md)
- Contributing: [CONTRIBUTING.md](CONTRIBUTING.md), [code of conduct](CODE_OF_CONDUCT.md); reporting security problems:
  [SECURITY.md](SECURITY.md); accessibility: [ACCESSIBILITY.md](ACCESSIBILITY.md)
- Background: [docs/analysis.md](docs/analysis.md) (analysis of the original ERMaster and its file format),
  [docs/gui-concept.md](docs/gui-concept.md) (UI concept), [docs/adding-a-database.md](docs/adding-a-database.md)
  (checklist for supporting another database)

## Building from source

Requirement: JDK 25. Gradle comes with the wrapper.

```bash
./gradlew build                      # compile + tests
./gradlew databaseTest               # tests in PostgreSQL, MySQL, MariaDB, Oracle and SQL Server (Docker)
./gradlew :web-test:browserTest      # the web editor in Chromium, Firefox and WebKit (downloads them the first time)
./gradlew :app:run                   # start the app
./gradlew :app:run --args="file.erm"
./gradlew :app:packageDistributionForCurrentOS   # installer (.deb/.rpm, .msi/.exe, .dmg)
./gradlew :web:wasmJsBrowserDevelopmentRun        # web editor in the browser (development server)
./gradlew :web:wasmJsBrowserDistribution          # web editor as static files: web/build/dist/wasmJs/productionExecutable/
```

Installers have to be built on the respective operating system. The CI (`.github/workflows/build.yml`) tests
pull requests on Linux, with the web editor in Chromium, Firefox and WebKit and the databases they affect, `develop` on Linux and Windows with packages and the web editor, and
everything (also macOS and every database version) weekly and before a release. The version is set in
`gradle.properties` only.

**Releasing:** raise the version in `gradle.properties` and add its section to [CHANGELOG.md](CHANGELOG.md), merge
`develop` into `main` and push a tag `v<version>` there. The release
workflow (`.github/workflows/release.yml`) builds all packages and creates a draft release with them and their
checksums, which is published by hand.

The **web editor** needs WebGL2 in the browser. Its static files can be served by any web server; `?file=<address>`
opens a model right away, for an SQL file with `&database=<database>`.

### Modules

| Module | Content |
|---|---|
| `core/model` | domain model (immutable, no UI) |
| `core/edit` | editing steps, undo/redo history, copy/paste (no UI) |
| `core/erm-import` | importer for ERMaster files |
| `core/db-import` | reads the schema of a database (PostgreSQL, MySQL, MariaDB, H2, Oracle, SQL Server; SQLite or H2 file) or of an SQL file into a model; JDBC drivers are fetched on first use, not shipped |
| `core/ai-ops` | operations for an AI by name instead of ID, used by the MCP tools |
| `core/format` | native file format `.erm2` (JSON, versioned) |
| `core/dialect` | one configuration file per database (types, names, features; `src/commonMain/dialects/*.json`), model check |
| `dialect/postgres` | PostgreSQL DDL generation, tested against real PostgreSQL 18 and 19 |
| `dialect/sqlite` | SQLite DDL generation, tested against real SQLite (in-process) |
| `dialect/mysql` | MySQL and MariaDB DDL generation, tested against MySQL 8.4 and 9.7 and MariaDB 10.11 and 13.1 (Testcontainers) |
| `dialect/h2` | H2 DDL generation, tested against real H2 2.3 and 2.6 (in-process) |
| `dialect/oracle` | Oracle DDL generation, tested against Oracle Database Free 23.4 and 23.26.4 (Testcontainers) |
| `dialect/sqlserver` | SQL Server DDL generation, tested against SQL Server 2019 and 2025 (Testcontainers) |
| `dialect/all` | lookup of the dialect of a model's database |
| `render` | diagram layout and drawing (Skia): screen and export |
| `ui` | the editor's user interface (Compose), without the desktop's windows and files |
| `app` | desktop app: window, menus, files, database import |
| `mcp` | MCP tools for AI assistants, in the app and over stdio |
| `cli` | command line `ermaster2-cli`, with the same operations |
| `web` | web editor (Compose for Web, Kotlin/Wasm) |
| `web-test` | tests of the web editor in real browsers (Playwright) |

`core/model`, `core/edit`, `core/dialect`, `core/format`, `render` and the `dialect` modules are Kotlin Multiplatform modules (JVM and
Wasm); their tests run on the JVM. JVM only: file access, SVG export and deriving view columns (JSqlParser).

Tests with real models use the test corpus in `corpus/`: ERMaster models with the DDL ERMaster generated for them
(`corpus/erm/`, anonymized real-world models: every name and text replaced, structure and settings kept) and a
showcase model that uses about every feature (`corpus/showcase/`), and DDL scripts of other projects (`corpus/public/`,
with their licenses).

## License

ERMaster2 is licensed under the [Apache License 2.0](LICENSE). Third-party components and their licenses are listed in
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md). "ERMaster" is the name of the original Eclipse plugin; it is used here
only to describe compatibility and origin.
