<p align="center"><img src="app/icons/ermaster2.png" alt="ERMaster2 icon" width="128" height="128"></p>

# ERMaster2

Standalone ER diagram editor for Linux, Windows and macOS, inspired by
[ERMaster](https://ermaster.sourceforge.net/) (Eclipse plugin, Apache 2.0).
Rewritten from scratch in Kotlin with Compose Multiplatform Desktop. The user interface is in German.

**Status:** The version 1 scope is largely in place: import ERMaster `.erm` files, edit the model
(tables, columns, indexes, constraints, relationships, notes; undo/redo, copy/paste, colors, bendpoints),
save in the native `.erm2` format, and export PostgreSQL DDL (options dialog with live preview) as well as PNG and SVG.
Details and backlog: [docs/status.md](docs/status.md). User manual (German): [docs/manual.md](docs/manual.md). File format, also as a guide for editing models with an AI: [docs/format.md](docs/format.md) and [docs/erm2.schema.json](docs/erm2.schema.json).

## Goals for version 1

- Load existing ERMaster files (`.erm`, read-only)
- Edit the model, own file format
- Up-to-date PostgreSQL (identity, GIN/GiST/BRIN, partial and expression indexes, INCLUDE, NULLS NOT DISTINCT, …)
- Export: SQL (DDL) and images (PNG/SVG)

Background: [docs/analysis.md](docs/analysis.md) (analysis of the original), [docs/gui-concept.md](docs/gui-concept.md) (UI concept).

## Build and run

Requirement: JDK 25. Gradle comes with the wrapper.

```bash
./gradlew build                      # compile + tests
./gradlew :app:run                   # start the app
./gradlew :app:run --args="file.erm"
./gradlew :app:packageDistributionForCurrentOS   # installer (.deb/.rpm, .msi/.exe)
```

Installers have to be built on the respective operating system. The CI (`.github/workflows/build.yml`)
builds and tests on Linux, Windows and macOS and produces packages for Linux and Windows.

## Modules

| Module | Content |
|---|---|
| `core/model` | domain model (immutable, no UI) |
| `core/edit` | editing steps, undo/redo history, copy/paste (no UI) |
| `core/erm-import` | importer for ERMaster files |
| `core/format` | native file format `.erm2` (JSON, versioned) |
| `dialect/postgres` | PostgreSQL DDL generation, tested against real PostgreSQL 18 and 19 |
| `render` | diagram layout and drawing (Skia): screen and export |
| `app` | desktop UI (Compose) |

Tests with real `.erm` files use `testdata/`. The directory is not under version control and only exists locally;
if it is missing, these tests are skipped.
