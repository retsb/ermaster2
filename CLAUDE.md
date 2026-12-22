# ERMaster2 – notes for Claude

Personal, machine-specific notes go into `CLAUDE.local.md` (not committed, listed in `.gitignore`).

Standalone, modern successor to the ERMaster Eclipse plugin (Kotlin + Compose Multiplatform Desktop).
**Open work and its details: the issues in the GitHub project** (`gh issue list`, see "Git, GitHub, packages");
**basic decisions and known limitations: `docs/decisions.md`**; how the user interface behaves: `docs/ux-guidelines.md`. Read both at the start of a session; keep the issue
texts up to date while working on them (details, dated decisions, links to commits and pull requests) and update
`docs/decisions.md` when a project-wide decision or a lasting limitation comes up. Finish issues rather than spawn new ones.

## Rules

- Language
  - Everything that ends up on GitHub is in **English**: commit messages, documentation (`docs/`, `README.md`,
    this file), code comments, test names and test messages, CI step names, issues, pull requests,
    the GitHub project (items, README, status updates).
  - The app's **user interface is German, English and Japanese** (UI texts, status messages, import warnings, section headings
    in the generated SQL, default names): every user-visible text is a key in the text catalog, one file per language
    (`core/model/src/commonMain/texts/de.properties`, `en.properties`, `ja.properties`; format and rules in the `README.md` there),
    used through the generated object `Txt` (`Txt.area.name`, placeholders as named arguments). The build fails if a
    language lacks a key or the placeholders differ. German is the default in tests; tests check the texts verbatim.
    The user picks the language under "Einstellungen → Sprache" (default: system language).
  - The **user manual** exists twice: `docs/manual.md` (German, describes the German UI; the original) and
    `docs/manual.en.md` (English translation with the English UI labels from `en.properties`). Keep both in step.
    The same holds for the tutorial `docs/tutorial-cli.md`/`docs/tutorial-cli.en.md` (`TutorialTest` in `cli` runs its commands, also those of
    the recorded AI session, and writes its images; the title image comes from `TutorialShotTest` in `app`) and for its appendix `docs/conversion.md`/`docs/conversion.en.md` (what "save for another database"
    does per target database), which changes with `DatabaseConversion` and the dialect configurations.
  - Older commits (up to `06fcbc1`) have German messages; history is not rewritten for that.
- Only newly created files go into the repository. `legacy/` and the old manual
  (`ER Master.html`, `ER Master_files/`) are local only and are never committed.
- Never name where the models of the test corpus come from (project or folder names outside this repo) in anything
  committed (history rewritten for this on 2026-12-18).
- The tests use the test corpus `corpus/` (checked in, #78) and nothing outside the repository: `corpus/erm/` holds
  real ERMaster models, anonymized once (every word of names, texts and SQL replaced by a made-up one; the anonymizer
  and the originals were removed afterwards); keep those files as they are. The expected differences of the reference
  tests, `corpus/known-differences-*.tsv`, are maintained there. `corpus/showcase/` (per database a model with about every feature, `<database>.erm2`,
  and the DDL it matches, `<database>.sql`; #111) is maintained by hand: extend them when the model gains a feature.
  `corpus/public/` holds DDL scripts of other projects (their licenses beside them), kept as published; `expected.txt` there says what the SQL file import reads from each; `corpus/public/erm/` ERMaster models of other projects (`PublicErmTest`).
- Before starting on an issue, analyze it first (2026-12-22): issues are often old, incomplete or half thought through.
  Check its claims against the code of today, look for what is missing or done already, decide what is worth doing.
  Improve the issue text, propose larger changes of its scope to the user, and only then begin to work.
- Commit and push only when the user asks.
- Every feature and bug fix gets an independent technical review by a fresh agent before the commit (2026-12-22; skill `finish-feature`, step 5a).
- Every pull request ends with a review: findings (what went wrong or surprised) and follow-ups collected explicitly,
  follow-ups done in the same pull request where possible (a new issue is the last choice, see the skill), lasting lessons into this file, a skill or `docs/decisions.md`, all listed in the PR body
  (skill `finish-feature`, step 8).
- The old ERMaster is a reference only; no code is taken over.
- `.erm` is only read, never written. Saving uses the native format `.erm2`.
- When a backlog item is finished, also move the matching item in the GitHub project to "Done" (an issue closed by `Closes #…` moves there by itself).
- Every user-visible feature or behavior change also updates `docs/manual.md` and `docs/manual.en.md` in the same commit. Screenshots for it
  live in `docs/images/` and are copied from the UI test output (`app/build/test-output/`). UI tests take them with `manualShot(name)`
  (`ManualShots.kt`), which writes `<name>.png` with the German UI for `manual.md` and `<name>-en.png` with the English UI for
  `manual.en.md`. Status messages that should follow a language switch are set with `editor.say { Txt.… }`.

## Architecture

| Module | Content | Rule |
|---|---|---|
| `core/model` | immutable domain model, references by ID only; options of the SQL export (`DdlOptions`); UI language (`Texts`) and the text catalog (`src/commonMain/texts`, generated `Txt`) | free of UI and serialization |
| `core/edit` | editing steps as pure functions, undo history (`History`), copy/paste (`ClipboardEdits`), tables from TSV (`TsvTables`), saving for another database (`DatabaseConversion`: types through `types.portable`, report, choices per rule) | no UI; deleting cleans up dependents |
| `core/erm-import` | `.erm` importer; `testFixtures`: parser for reference DDL | reads direct child elements only |
| `core/db-import` | schema import from a database (`PostgresImporter`: system catalog; `MysqlImporter`: `information_schema` of MySQL and MariaDB, MariaDB Connector/J; `SqliteImporter`: pragmas plus the stored `CREATE` text via `SqlTokens`; `H2Importer`: `INFORMATION_SCHEMA` of a file (read-only) or server; `OracleImporter`: the `ALL_*` views of the data dictionary, the session's own schema, which becomes the model's default schema; both fold upper-case names back with `UpperCaseNames`; `SqlServerImporter`: the `sys.*` catalog views, the user's default schema becomes the model's default schema, SQL Server's spelling of defaults and checks mapped back) and from an SQL file (`DdlImporter`, own parser on `SqlTokens`, no database) | JVM only; never writes to the database; round trip tests against the dialect's export; JDBC drivers are not shipped: `JdbcDrivers` downloads them (pinned version and SHA-256) or loads a local jar, for the session only |
| `core/ai-ops` | operations for an AI by name instead of ID (`ModelOps`: read, validate, DDL, tables, columns, relationships …); refusals throw `AiOpException` with an English message that names what exists | pure, no UI or network; the MCP tools (`mcp`) map onto it |
| `core/format` | `.erm2` (JSON with `format`/`version`/`database`), own transfer classes | reflect every model change here; incompatible → raise `FORMAT_VERSION` (migration only if the user asks; version 1 was dropped without one) |
| `core/dialect` | one configuration file per database (`src/commonMain/dialects/<id>.json`, schema `dialect.schema.json`; embedded as `DialectSources` at build time), `TypeSystem`, `Naming`, `ModelCheck`, `Dialect` interface; JVM: `ViewColumns` (view columns from the query, JSqlParser) | database knowledge that is data goes into the JSON, not into code; never hard-code PostgreSQL elsewhere, ask `DialectConfig.of(diagram.database)` |
| `dialect/postgres` | DDL generator (`PostgresDialect`) | add every new SQL feature to the database test |
| `dialect/sqlite` | DDL generator (`SqliteDialect`): foreign keys inside `CREATE TABLE`, comments as `--`, STRICT/WITHOUT ROWID | add every new SQL feature to the database test |
| `dialect/mysql` | DDL generator for the MySQL family (`"family": "mysql"` in the configuration): `MysqlDialect` and `MariadbDialect` share `MysqlDdlGenerator`: backticks, `AUTO_INCREMENT`, comments as `COMMENT '…'`, foreign keys via `ALTER TABLE`, no schemas; differences come from the configuration | add every new SQL feature to the database test (`MysqlFamilyDatabaseTest` serves both) |
| `dialect/h2` | DDL generator (`H2Dialect`): schemas before the drop section (H2 refuses `DROP … IF EXISTS` in a missing schema), identity, arrays as `type array`, HASH/SPATIAL indexes, `NULLS NOT DISTINCT`, materialized views as normal ones (they do not survive closing a database file), `COMMENT ON` | add every new SQL feature to the database test |
| `dialect/oracle` | DDL generator (`OracleDialect`, 23ai and newer): schemas are users (qualified, not created), identity, `DROP … IF EXISTS … CASCADE CONSTRAINTS PURGE`, bitmap and function-based indexes, foreign keys via `ALTER TABLE` with ON DELETE only, `COMMENT ON` (index comments as `--`) | add every new SQL feature to the database test |
| `dialect/sqlserver` | DDL generator (`SqlServerDialect`, 2019 and newer): `GO` batches (views in their own), schemas via `IF SCHEMA_ID(…) IS NULL EXEC(…)`, a drop section that first drops the referencing foreign keys (from `sys.foreign_keys`), `IDENTITY(1,1)`, clustered/filtered/INCLUDE indexes with options (the primary key becomes NONCLUSTERED next to a clustered index), foreign keys via `ALTER TABLE`, comments via `sp_addextendedproperty`, `N'…'` for text beyond ASCII | add every new SQL feature to the database test |
| `dialect/all` | `Dialects.of(database)` | knows every dialect module |
| `mcp` | MCP tools (`McpTools`: names, schemas, mapping onto `ModelOps`; `ModelHost`) shared by both servers; standalone stdio server (`StdioServer`, `FileHost`: reads the `.erm2` file before every call, writes every change at once), started by the app's launcher with `--mcp-stdio` (for development: `./gradlew :app:createDistributable`, then `app/build/compose/binaries/main/app/ermaster2/bin/ermaster2 --mcp-stdio`) | JVM only; stdout belongs to the protocol; the app's HTTP server (`McpServer`, `McpService`, Ktor CIO on 127.0.0.1 with a bearer token) stays in `app` |
| `cli` | command line `ermaster2-cli <file.erm2> <command>` (`Cli`: commands, arguments and help derived from `McpTools`; `ColumnText`: columns as in SQL; `Arguments`: read as Unicode from the system); second launcher of the packages (`app/launchers/`, set up in `app/build.gradle.kts`) | JVM only; a new MCP tool becomes a command by itself, a new kind of argument needs `Cli.item`; stdout holds only the result; try changes with the packaged program (`:app:createDistributable`), the launcher has its own pitfalls |
| `render` | layout, hit tests, handles, drawing on `org.jetbrains.skia.Canvas`; `AutoArrange` (placing imported tables) | editor and export share the same code |
| `app` | Compose UI; `EditorState` holds history, selection, tool, clipboard | every diagram change goes through `EditorState.edit(mergeKey)` |
| `web` | read-only web viewer (Kotlin/Wasm): open `.erm2`, view, PNG/SQL download | no editing yet (web editor is a backlog item) |

Adding a database: follow the checklist `docs/adding-a-database.md` and extend it.

`core/model`, `core/edit`, `core/ai-ops`, `core/dialect`, `core/format`, `render` and the `dialect` modules are Kotlin Multiplatform (JVM + wasmJs):
code goes to `commonMain` unless it needs the JDK (then `jvmMain`, e.g. file access, SVG export, `ViewColumns`
with JSqlParser); tests live in `jvmTest`.

Module details load by path from `.claude/rules/` (`app.md`, `web.md` (also `render`), `database-tests.md` (dialects,
`core/dialect`, `core/db-import`), `erm-import.md`). Skills in `.claude/skills/`: `finish-feature` (definition of done
before commit, push and pull request), `run-app` (the real app on a virtual screen).
User interface rules: `docs/ux-guidelines.md`.

## Build and test

- `./gradlew build`: everything except the tests in database servers (#144, see below); a single module e.g. `./gradlew :core:erm-import:test` (multiplatform modules: `:core:edit:jvmTest`).
  The build cache is on (`gradle.properties`): unchanged tests are not run again (`FROM-CACHE`).
  Only one Gradle test run at a time: two at once overwrite each other's result files (26 false Oracle failures in #125).
  Force one test task with `--rerun` (e.g. `./gradlew :app:test --rerun`), everything with `--rerun-tasks`. Test input besides the code:
  `corpus/` (root `build.gradle.kts`).
- Code format (#108): ktlint via Spotless, rules in `.editorconfig` (IntelliJ style, no line length limit, the compact
  style kept on purpose: no rules that wrap arguments, statements or signatures). `./gradlew spotlessApply` formats,
  `spotlessCheck` is part of `build` (and CI). Run `spotlessApply` before committing; do not wrap code by hand in the
  style of the rules that are off. After changing `.editorconfig` run `./gradlew --stop` (the daemon keeps the rules
  it read). Mixed `&&`/`||` need parentheses; KDoc must stand right before its declaration, and `[x.]` inside KDoc
  breaks ktlint's parser (write `x.` in words instead). Reformatting commits go into `.git-blame-ignore-revs`.
- App: `./gradlew :app:run --args="<path.erm or .erm2>"`; to try it without disturbing the desktop use the skill `run-app`.
- The corpus via the system property `ermaster2.corpus` (→ `corpus/`), read through `TestCorpus` (`core/erm-import`
  test fixtures; `loadFor` saves a model for another database as the app does it).
- Each dialect module runs its DDL in the real database (details: `.claude/rules/database-tests.md`). SQLite and H2 do so in
  `build`; PostgreSQL, MySQL/MariaDB, Oracle and SQL Server need Docker and have the task `databaseTest`
  (`./gradlew :dialect:oracle:databaseTest`, all four: `./gradlew databaseTest`): the newest version, every version with
  `-PdatabaseVersions=all`. **Run those a change affects before committing: `sh .github/affected.sh` names them** (CI decides with
  the same script; keep it in step when modules or files move).
- Images to look at: `render/build/test-output/` (exports), `app/build/test-output/` (screenshots from UI tests).

### Which tests for which change

Run the targeted tests while working, `./gradlew build` and the affected databases (`sh .github/affected.sh`) once before committing. Times measured 2026-12-19 (MySQL and
Oracle again 2026-12-21, after #80) on the development machine (8 cores, Docker, corpus, compiled, forced with `--rerun`); modules run in parallel
(`org.gradle.parallel`), but the four dialects with containers one after another (memory; `databaseContainers` in the root
`build.gradle.kts`), so `databaseTest` for all takes about as long as these four together. Since #144 they are not part of `build`.

| Change in | Run | Time |
|---|---|---|
| `core/model`, `core/format` | `:core:model:jvmTest :core:format:jvmTest`, plus the modules that use the changed part | 2–3 s each |
| `core/edit`, `core/ai-ops`, `mcp`, `cli` | `:core:edit:jvmTest`, `:core:ai-ops:jvmTest`, `:mcp:test`, `:cli:test` | 2–3 s each |
| `core/erm-import` | `:core:erm-import:test` (corpus reference tests) | 2 s |
| `core/db-import` (DDL import, importers) | `:core:db-import:test`, then the affected dialect's database test (the round trips live there) | 4 s + dialect |
| `core/dialect` (code, JSON configuration) | `:core:dialect:jvmTest`, then every dialect whose configuration or rules changed | 2 s + dialect |
| `render` | `:render:jvmTest`; look at `render/build/test-output/` | 5 s |
| `app` | `:app:test` (UI tests, screenshots; `LargeModelTest`: the time of every function grows with the model, not with its square) | 80 s |
| `dialect/sqlite`, `dialect/h2` | `:dialect:sqlite:jvmTest`, `:dialect:h2:jvmTest` (in-process) | 3–6 s |
| `dialect/postgres` | `:dialect:postgres:jvmTest :dialect:postgres:databaseTest` | 20 s |
| `dialect/mysql` (MySQL and MariaDB) | `:dialect:mysql:jvmTest :dialect:mysql:databaseTest` (MySQL and MariaDB at once, data in tmpfs; measured 2026-12-22) | 30 s |
| `dialect/oracle` | `:dialect:oracle:jvmTest :dialect:oracle:databaseTest` (measured 2026-12-22) | 3 min |
| `dialect/sqlserver` | `:dialect:sqlserver:jvmTest :dialect:sqlserver:databaseTest` | 30–50 s |
| `web` | `:web:wasmJsBrowserDistribution` (no tests; check in the browser, `.claude/rules/web.md`) | – |

A change of the model or of `DatabaseConversion` reaches every dialect: run the in-process ones, PostgreSQL and MySQL
while working, and Oracle once at the end, in the background.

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
  `enhancement` or `bug`. Top-level issues are Features or Bugs only; a **Task is always a sub-issue** of a Feature or
  Bug (GitHub sub-issues, GraphQL `addSubIssue`; since 2026-12-21). Engineering work without a feature of its own
  (tests, coverage, workflow) goes under #114.
- Everything is linked by the issue number, as a Jira key would be: branch `feature/<number>-<short-name>` from `develop`
  (**every change has an issue**, also a small one: create it first; since 2026-12-21, #108), `#<number>` in the subject of every commit message
  (the `commit-msg` hook in `.githooks/` refuses messages without one; exceptions: merges, reverts, fixup/squash and
  `Release <version>`; `./gradlew build` activates the hooks via `core.hooksPath` (and sets `blame.ignoreRevsFile`), or `./gradlew installGitHooks`;
  hooks of the same name in `.git/hooks` still run first), `Closes #<number>` in the
  pull request (or `Part of #<number>` when the issue goes on), and `(#<pr>)` after the entry in `CHANGELOG.md`.
  Pull requests go into `develop`, the default branch, so that `Closes` closes the issue on merging.
  `main` and `develop` are protected: no force push, no deletion (also for admins); `develop` also requires the check
  `issue-links` (workflow "Pull request", since 2026-12-21), so changes reach it only through pull requests.
  `gh pr edit` fails on this repo (Projects classic is deprecated); change pull requests with `gh api -X PATCH repos/retsb/ermaster2/pulls/<n>`.
- Pull request check (`.github/workflows/pull-request.yml`, #115): the branch is `<type>/<number>-<name>` after an
  existing issue, the description has `Closes #…`/`Part of #…`, every commit passes `.githooks/commit-msg`; Dependabot
  and `release/*` branches are exempt. Fix a refused commit message with a new commit only if history is not shared yet
  (`git rebase` with `reword`, then push with `--force-with-lease` on the feature branch).
- CI (`.github/workflows/build.yml`, #144) tests what a change probably affects, and everything only weekly and for a release
  (decided 2026-12-22, builds had become too slow): **pull request** Linux, the affected databases (one job each, newest version), Windows only
  for `cli`, `mcp`, files, launchers and the build; **`develop`** Linux and Windows, no databases; **weekly** (Saturday), **by hand**
  (`gh workflow run build.yml --ref <branch>`) and **release** Linux, Windows, macOS and every database in every version, without the build cache.
  Documentation-only changes and pushes to `main` are skipped (the tag tests the release). The user works mostly on Linux, so faults on Windows show in CI first;
  the Gradle build cache comes from the `develop` builds (pull requests only read it); packages and the web viewer only after merging, not in pull requests;
  packages for Linux (`.deb`, `.rpm`),
  Windows (`.msi`, `.exe`) and macOS (`.dmg`, unsigned) as artifacts. The version lives in `gradle.properties` only;
  the Windows `upgradeUuid` in `app/build.gradle.kts` must never change. Check results with `gh run list` / `gh run view <id> --log-failed`.
- Release: add the version's section to `CHANGELOG.md`, push tag `v<version>` → `.github/workflows/release.yml` runs all tests, builds the packages (when only macOS got no runner: `gh run rerun <id> --failed`) and
  creates a draft release (notes from `CHANGELOG.md` plus `.github/release-footer.md`, `SHA256SUMS.txt`); publishing stays manual.
- Packages are built with Temurin 25 (`javaHome` in `app/build.gradle.kts`), not with whatever JDK is installed locally.
