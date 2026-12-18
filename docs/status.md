# Status and plan

As of: 2026-12-18 (repository public since 2026-12-18; release 1.1.0 on 2026-12-18). Please keep this up to date after larger steps.

**Release checklist: first public release** (repository and GitHub project go public; checklist from 2026-12-17):

1. Before going public (cannot be undone afterwards)
   - [x] Author e-mail in the git history switched to the GitHub noreply address (history rewritten 2026-12-18).
   - [x] Secrets scan with gitleaks (2026-12-18: 47 commits, no leaks); test corpus origin removed from the history.
   - [x] Third-party notices file `THIRD-PARTY-NOTICES.md` (2026-12-18), linked from the README, shipped with `LICENSE` in every package (app resources).
   - [x] README: independent project, not affiliated with the original ERMaster (2026-12-18), plus a license section.
2. Release
   - [x] Version 1.0.0 (2026-12-18): single source `version` in `gradle.properties`; fixed Windows `upgradeUuid` and macOS
     `bundleID`; CI now also builds the `.dmg` (unsigned, default icon until there is an `.icns`).
   - [x] Release workflow `.github/workflows/release.yml` (2026-12-18): tag `vX.Y.Z` (must equal `gradle.properties`) →
     packages on all three systems (`.msi`/`.exe`/`.dmg` renamed to `ermaster2-<version>-<system>-<arch>`), web viewer
     zip with the samples, `SHA256SUMS.txt`, notes = the version's section of `CHANGELOG.md` plus
     `.github/release-footer.md`; creates a **draft** release to publish by hand. Not run yet: needs Actions minutes
     (see below), so best tag after going public.
   - [x] `CHANGELOG.md` (2026-12-18) with the 1.0.0 section, dated 2026-12-18; release 1.0.0 tagged as `v1.0.0`.
   - [x] README section "Installation" with how to start the unsigned packages (SmartScreen, Gatekeeper); real code
     signing stays open (backlog).
3. First impression
   - [x] README top (2026-12-18): build and license badges, screenshot of the sample model with the English UI
     (`<picture>`: `readme-dark.png` for a dark GitHub theme, else `readme-light.png`; made by `ReadmeShotTest`), links to
     download, web viewer demo and manuals. The build badge stays red until CI runs again (Actions minutes).
   - [x] Web viewer as live demo on GitHub Pages (live since 2026-12-18) with `samples/shop.erm2` via `?file=`: workflow `.github/workflows/pages.yml`
     is ready (skipped while the repository is private, GitHub Free has no Pages for private repositories). After going
     public: enable Pages with source "GitHub Actions" (`gh api -X POST repos/retsb/ermaster2/pages -f build_type=workflow`),
     run the workflow, check https://retsb.github.io/ermaster2/?file=shop.erm2.
   - [x] Sample `.erm2` model in the repo: `samples/shop.erm2` (checked by `NativeFormatTest`), also used for the web viewer screenshot in the manual.
   - [x] English manual `docs/manual.en.md` (2026-12-18, full translation), linked from the README and the German manual.
   - [x] Repo settings (2026-12-18): description, homepage (web viewer demo, works once Pages is on), 14 topics,
     delete branches after merge.
   - [x] Social preview image `.github/social-preview.png` (uploaded 2026-12-18) (1280×640, icon, claim, diagram from `readme-light.png`):
     upload by hand under Settings → General → Social preview (no API for it). The section only appears once the
     repository is public (private repositories cannot get a first image), so do it after going public.
4. Contributors
   - [x] `CODE_OF_CONDUCT.md` (Contributor Covenant 2.1, reports via GitHub's "Report content" to GitHub Support; the
     repository setting "Reported content", which would send reports to the maintainer, needs an organization and stays
     off on purpose: moving the repository would break the Pages address and leave the user-owned project behind), `ACCESSIBILITY.md`
     (what works, known limitations, reporting barriers) (2026-12-18). The community profile does not count the YAML
     issue forms as issue templates; left as is.
   - [x] `CONTRIBUTING.md`, `SECURITY.md`, issue forms (bug report, feature request, links to security reporting and
     manual) and a pull request template (2026-12-18).
   - [x] Private vulnerability reporting enabled (2026-12-18), which SECURITY.md points to
     (`gh api -X PUT repos/retsb/ermaster2/private-vulnerability-reporting`; 404 while private).
   - [x] Dependabot version updates `.github/dependabot.yml` (2026-12-18): Gradle and GitHub Actions, monthly, grouped
     (Kotlin/Compose, JDBC drivers, test libraries, other; all actions). A JDBC driver update fails `JdbcDriversTest`
     until `JdbcDrivers` names the new version and SHA-256. Not covered: Docker images of the tests, Temurin.
   - [x] Dependabot alerts and automatic security updates on; branch protection for `main` (no force pushes, no
     deletion, also for admins; no required reviews or checks) (2026-12-18).
   - [x] Review `CLAUDE.md`, `docs/status.md` and `ermaster2.code-workspace` for anything that should not be public
     (2026-12-18; personal notes moved to the ignored `CLAUDE.local.md`).
   - [x] GitHub project reviewed (title, README, item texts, issue #1 closed) and public (2026-12-18).

Note: GitHub Actions on the private repository uses the Free plan's minutes (macOS counts tenfold); on 2026-12-18 they
ran out ("recent account payments have failed or your spending limit needs to be increased"), so CI did not start.
Public repositories run Actions for free; solved since the repository went public on 2026-12-18.

Decided 2026-12-18 (#31): an additional FK column to the same parent numbers the role, not the column: `parent2_id`,
`project2_id`, one number for all columns of a relationship (formerly `parent_id1`).

## 1. Decisions

- Standalone desktop app for Linux, Windows and macOS (packages for all three since 1.0.0; macOS unsigned).
- Web (decision 2026-12-16): core modules are Kotlin Multiplatform (JVM + Wasm); a read-only web viewer (`web`,
  Kotlin/Wasm) opens `.erm2` files in the browser. A web editor comes later (backlog).
- Technology: Kotlin 2.5, Compose Multiplatform 1.13 (desktop), Gradle 9.9, JDK 25 (packages with Temurin 25).
- Clean rewrite; ERMaster only serves as a reference for usability and for understanding the format.
- `.erm` is import only. Own, deliberately incompatible format `.erm2`. No logical names,
  only name + comment. A differing logical name ends up in the comment on import.
- Databases: PostgreSQL first, then SQLite (decision 2026-12-16, moved ahead), then MySQL, Oracle, SQL Server, H2.
  Current versions only, with modern features. Each model is bound to one database.
- V1 scope: open and edit a model, export SQL and images.
- Usability modeled on ERMaster (palette on the left, canvas), but a properties panel on the right instead of modal dialogs.
- The user interface is German and English (`tr(de, en)` pairs, menu "Einstellungen → Sprache", default: system
  language, stored in Java Preferences); everything on GitHub (code comments, docs, commits) is English.

## 2. Done

| Area | Content |
|---|---|
| `.erm` import | Tables, views, columns (dictionary, column groups, FK inheritance), keys, indexes, unique keys, relationships incl. bendpoints and anchors, notes, note connections, categories; warnings for ignored content (sequences, triggers, images, relationships with views …) |
| Database import | SQLite file (`core/db-import`, `SqliteImporter`): structure from pragmas, comments/AUTOINCREMENT/collation/CHECK/generated columns/constraint names/index expressions and WHERE from the stored `CREATE` text (`CreateTableText`, own tokenizer `SqlTokens`); triggers, virtual tables, FKs to missing tables reported; tested by a round trip export → SQLite → import of a sample and of all 20 corpus models. PostgreSQL 12+ (`PostgresImporter`, connection dialog, password never stored, schema filter): system catalog (`pg_class`, `pg_attribute`, `pg_constraint`, `pg_index`), short type spellings, serial detection, names PostgreSQL generated stay unset, extension objects skipped, triggers/functions/own types/sequences/partitions/INHERITS/UNLOGGED reported; tested in PostgreSQL 18/19 against the feature models and all corpus models (what PostgreSQL keeps, and import → export → import as a fixpoint) and a hand-written schema. SQL (DDL) file (`DdlImporter`, own parser on `SqlTokens`, no database): CREATE TABLE/INDEX/[MATERIALIZED] VIEW, ALTER TABLE (constraints, columns, defaults, identity, ATTACH PARTITION), COMMENT ON, sequences OWNED BY (serial), SQLite `--` comments; pg_dump specifics (psql meta commands, COPY data, dollar quoting, E'' strings, BEGIN ATOMIC/trigger bodies); everything else reported with its line; the database is preselected by `ddlMarkers` in the configuration, unquoted names folded by `identifiers.unquotedCase`; tested: export → DDL import → export gives the same script (feature models, all corpus models, both dialects), pg_dump of every PostgreSQL test model and of the hand-written schema equals the database import, the `sqlite_schema` text of every corpus model equals the SQLite import, plus hand-written scripts. Tables from a spreadsheet (`TsvTables` in `core/edit`, Bearbeiten → Tabellen aus Tabellenkalkulation einfügen…): TSV with or without a header row (German/English field names, any order), new tables placed by `AutoPlacement`, columns added to existing tables, existing columns unchanged, one undo step. JDBC drivers are not shipped (packages about 13 MB smaller installed): `JdbcDrivers` downloads the pinned version from Maven Central on the first import (SHA-256 checked, temporary file, own class loader, kept until the program ends) or loads a local jar; tested against a local HTTP server, checked in the packaged app. `AutoArrange` (`render`): FK layers left to right, unconnected tables and views on the right; also under Bearbeiten → Alles automatisch anordnen |
| MySQL | Third database (2026-12-17, following `docs/adding-a-database.md`): `mysql.json` (reserved words = union of `information_schema.KEYWORDS` of 8.4 and 9.7, each tried with `PREPARE`; types with `unsigned`/`zerofill`/charset suffixes, `enum`/`set`, no own types; new type rules `onlyBuiltIn`, `suffixes`, `lengthRequired`, `noArguments`, `stringArguments`, `notInKeys`; features `keyGenerationStartsKey`, `indexNamesPerTable`, `namedPrimaryKey`, `foreignKeyIndexes`; `strings.backslashEscapes`, `identifiers.maxChars`), model check rules (AUTO_INCREMENT once per table and first in a key, TEXT/BLOB/JSON not in keys, varchar length, index names per table), `dialect/mysql` (`MysqlDialect`: backticks, `AUTO_INCREMENT`, `COMMENT '…'`, FKs via `ALTER TABLE`, defaults in parentheses where MySQL needs them), `MysqlImporter` (`information_schema`, MariaDB Connector/J 4.0.0 LGPL with `sslMode=trust`, MySQL 8+, MariaDB servers refused; generated names stay empty, FK indexes skipped), `DdlImporter` for MySQL scripts and mysqldump (executable comments, DELIMITER, keys inside CREATE TABLE, views written twice, backslash escapes), `.erm` models with database "MySQL" (MySQL column of ERMaster's type table, auto_increment, unsigned, table properties), import dialog generalized for server databases (`ServerImportDialog`, `ServerConnection`). Tested in MySQL 8.4 and 9.7 (Testcontainers): sample model, all 20 corpus models translated to MySQL (run, import, DDL round trip, mysqldump → DDL import equals the database import), reserved words, type rules; Docker-free unit tests for the model check and a hand-written dump |
| MariaDB | Fourth database (2026-12-17), a member of the MySQL family: new configuration field `family` ("mysql"), shared by `MysqlDdlGenerator` (`MariadbDialect`), `MysqlImporter`, `DdlImporter` and `ViewColumns`. `mariadb.json` (reserved words tried with `PREPARE` on 10.11 and 13.1, since `information_schema.KEYWORDS` has no RESERVED column; types plus `uuid`, `inet4`, `inet6`, `vector(n)`), new settings `types.expressionDefaultOnly` (MySQL: TEXT/BLOB/JSON defaults in parentheses; MariaDB takes literals), `features.expressionIndexes` (MariaDB has none), `features.longTypeIndexes` (TEXT/BLOB/JSON in unique constraints and indexes, not in PK/FK), `features.checksExcludeForeignKeyActions` (both: a column changed by ON UPDATE CASCADE/SET NULL or ON DELETE SET NULL must not appear in a CHECK; new model check rule). Import: `information_schema` of MariaDB 10.11+ (defaults as SQL text, `CHECK_CONSTRAINTS` with column level, `json` = longtext + `json_valid` check, display widths dropped, generated names `1`/`CONSTRAINT_1`, RESTRICT read as the default, sequences reported, `WITH SYSTEM VERSIONING` as option, TLS only if the server offers it); MySQL/MariaDB import accepts the other server with a warning. `DdlImporter` for mariadb-dump (`/*M!`, `DO SETVAL`, sequences). Tested in MariaDB 10.11 and 13.1 with the shared `MysqlFamilyDatabaseTest` (sample, corpus, dump, reserved words, type rules, CHECK vs FK actions) |
| H2 | Fifth database (2026-12-18, #52): `h2.json` (reserved words and type rules checked against H2 itself; arrays as `type array` via `types.arraySuffix`, `enum`, `geometry`, intervals, `types.freeArguments`; new settings `constraintNamesPerSchema`, `indexNamesApartFromTables`), `dialect/h2` (`H2Dialect`: schemas before the drop section, identity, HASH/SPATIAL indexes, `NULLS NOT DISTINCT`, `COMMENT ON`, materialized views exported as normal views), conversion to and from H2, `.erm` models made for H2. Import: `H2Importer` (`INFORMATION_SCHEMA` of a file opened read-only or of a server, H2 2.3+, driver H2 2.5.252 for both; upper-case names folded back to lower case, also inside SQL text; generated names and constraint indexes left out; sequences, triggers, routines, synonyms, constants, domains reported), `DdlImporter` for H2 scripts and `SCRIPT NODATA`, import dialog with file/server choice. Tested in-process against H2 2.3 (own class loader) and 2.5: sample in a database file reopened after the run, all corpus models, round trips through the database import, the DDL import of the export and of `SCRIPT NODATA` |
| pgvector | PostgreSQL extension (2026-12-17): configuration section `extensions` (types `vector`, `halfvec`, `sparsevec`, methods `hnsw`, `ivfflat`), `types.argumentRanges` (dimensions), `indexMethods.rules` for every PostgreSQL method (UNIQUE, several elements, INCLUDE, DESC, storage parameters with ranges; for hnsw/ivfflat the column types, dimension limits and operator classes, default only `vector_l2_ops` for ivfflat), model check of these rules, `features.indexOptions` with the new model field `Index.options` (`WITH (…)`, also in `.erm2`), export `CREATE EXTENSION IF NOT EXISTS vector` when the model uses pgvector (export option "Erweiterungen anlegen"), index panel with options field, operator class suggestions and the index's findings; PostgreSQL import reads `reloptions`, DDL import `WITH (…)` and `public.vector_l2_ops`; web viewer shows method, operator classes and options. Database test runs on `pgvector/pgvector:pg18`/`pg19` (sample model round trip incl. pg_dump, operator classes of the configuration equal pgvector's, rules and option ranges of every method tried at both ends) |
| Rendering | Tables like ERMaster (PK red, FK green, key symbols, `(NN)`/`(UNN)`), IE notation, self relationships (2026-12-17: several per table are nested; the loop's outer corner is the relationship's first bendpoint, dragged via a handle, it also picks the table corner; double click or reset restores the standard loop), notes, category areas |
| Editing | Context menu on right click, depending on the element under the mouse (selection: cut/copy/duplicate/delete, align, fit size to content, categories, missing FK indexes; relationship: orthogonal, reset line, create index; free area: paste here, new table/view/note here, select all, show everything; undo/redo); own calm colour scheme (`Theme.kt`: neutral grey surfaces, dark grey text, blue accent instead of the violet Material default) with a dark counterpart (2026-12-17): "Einstellungen → Darstellung" (like the system, light, dark; stored like the language; system answer on Linux from the desktop portal `org.freedesktop.appearance color-scheme`, else Compose), `ExtraColors` for key columns, warnings, SQL highlighting, tool icons and the canvas, `DiagramStyle.Colors.DARK` drawn via `DiagramRenderer(style, colors)`; image exports always light; the web viewer has the same choice ("Darstellung", like the browser via `prefers-color-scheme`, stored in `localStorage`); scrollbars on the canvas; menu "Ansicht" with show everything (Ctrl+0) and actual size (Ctrl+1); a category tab whose content is not fully visible opens at its start; connection tools (1:N, over columns, N:M, note connection) by click-click as in ERMaster or by dragging (a second click on the same table is refused; self relationships only with their own tool), selection, marquee selection, moving (mouse, arrow keys), zoom/scroll, tools table, note, 1:N, self relationship, relationship over existing columns (dialog assigns child columns to the primary key, a unique constraint, unique column or unique index of the parent; suggestions by name; such relationships keep their columns when deleted, switchable per relationship), N:M (junction table `<a>_<b>` centered between the tables, FK columns form its primary key, ON DELETE CASCADE), note connections (dashed straight line from a note to a table or note; selectable, deleted along with their ends, copied when both ends are), categories (frame drawn with the tool; tabs below the canvas filter the view, new and pasted elements join the open category; dragged by their title strip (a colored bar with grip dots) or their frame together with their members, move cursor over both (2026-12-18, after the title strip was not recognized as a grip); membership via check boxes in the table/note panel; category panel with name, color, members, "fit area to content" and delete keeping the members; image export exports the open tab), views (tool, panel with query and materialized flag; columns derived from the query while typing; refused by the relationship tools); delete; undo/redo merging typing sequences; copy/cut/paste/duplicate via the system clipboard (`.erm2` JSON, new IDs, duplicate names get `_2` …); color for tables and notes (also several at once); table width and note size via handles; bendpoints dragged out of segment midpoints, moved, removed by double-click; orthogonal routing (2026-12-17: squares the line as drawn, each leg to its nearer axis, bendpoints move only to the nearest right angle; without bendpoints a route computed from the table positions) or reset routing |
| Properties panel | Table (name, schema, comment, column grid with details: default as value/SQL, identity, comment, order), indexes (expressions, operator classes, method, INCLUDE, WHERE, NULLS NOT DISTINCT), unique/check/free-text constraints, table options, relationship (name, ON UPDATE/DELETE, cardinalities, routing), note, color |
| Files | New, open (`.erm2`, `.erm`), save, save as, confirmation on unsaved changes; native file dialogs starting in the folder of the current file, filtered by type. `.erm2` is checked on loading (`DiagramValidator`: dangling references repaired, duplicates reported) and tables/notes without `bounds` are placed automatically (`AutoPlacement`); format documented in `docs/format.md` and `docs/erm2.schema.json` (tested against all test models and the doc example) |
| Convenience | Type completion in the column type field (types used in the diagram, then PostgreSQL built-in types; all of them checked in PostgreSQL 18/19), hints on foreign keys without a supporting index (table, relationship and overview panel; "create index" / "create all indexes"), model check against PostgreSQL (`ModelCheck`: errors such as missing/malformed types, blank/duplicate/padded names, identity on non-integer types make saving and exporting ask for confirmation; warnings such as unknown types, names needing quotes, skipped elements, mismatching FK types; type classification verified in PostgreSQL 18/19), exports require a saved model, search (Ctrl+F; tables, columns, comments, notes, relationships, indexes, constraints; hits highlighted, current hit selected and scrolled into view) |
| Alignment | Align buttons in the panel of a multiple selection and under Bearbeiten → Ausrichten (left/center/right/top/middle/bottom, same width, distribute horizontally/vertically); reference = element clicked last (double selection frame), after marquee selection the whole selection; snapping of edges and centers to other tables and views (not notes) while dragging with dashed guides (6 screen px, Ctrl while dragging suspends it, setting under Einstellungen) |
| AI integration, stage 1 | The open `.erm2` is watched (`FileWatcher`); a change from outside (AI, editor, git) is checked, repaired and adopted as one undo step, new/changed elements get a green halo, a bar offers keep/discard, saving confirms; own saving is ignored |
| AI integration, stage 2 | MCP server inside the app (2026-12-18, branch `feature/ai-mcp-server`): Kotlin MCP SDK 0.16.0 on Ktor CIO, stateless Streamable HTTP on `127.0.0.1` only, bearer token; off by default, "Einstellungen → KI-Schnittstelle (MCP)" with port (default 7413), status, token renewal and the `claude mcp add` command; 27 name-based tools (`convert_model` since #11) on the pure module `core/ai-ops` (`ModelOps`: read, validate incl. FK index hints, DDL, tables, columns, relationships, indexes, notes, categories; since #34 also views, unique/check constraints, dropping indexes, positions (`get_layout` with the sizes from `render`, `move_elements`, `auto_arrange`) and `import_ddl` (`DdlImporter` with the model's tables as `existing`: foreign keys may reference them, they are not changed); refusals explain what exists); changes go through `EditorState.applyAiChange`: highlighted like a file change, all calls of a round form one undo step until kept, discarded or edited on |
| AI integration, stage 3 | Standalone MCP server over stdio (2026-12-18, #35): module `mcp` holds the tools of both servers; the installed program started with `--mcp-stdio [file]` opens no window and serves MCP on stdin/stdout; extra tools `open_model`/`new_model`; `FileHost` reads the `.erm2` file before every call and writes every change at once (atomically), so changes from the app are kept and the app shows the AI's changes through its file watcher; only `.erm2`. Checked through the Linux app image; Windows (GUI launcher with pipes) not yet tried. The MCP dialog shows the ready `claude mcp add … --mcp-stdio` command with the launcher path from `jpackage.app-path` (#40; started from Gradle it explains that the installed program is needed) |
| Export | PostgreSQL DDL (tables, indexes, foreign keys, views and materialized views, comments) with options dialog (DROP first, schemas, FKs, indexes, comments, serial → IDENTITY; options remembered per user), live preview with highlighting, copy and save (Ctrl+Shift+E); PNG, SVG |
| Web viewer | `web` module (Compose for Web, Kotlin/Wasm): open `.erm2` via button, drag and drop or `?file=<address>`, pan/zoom, category tabs, read-only details of tables, views, notes, relationships and categories, download PNG (current tab) and PostgreSQL DDL; bundled Noto Sans (OFL); CI artifact `ermaster2-viewer`. Core modules (`core/model`, `core/edit`, `core/format`, `render`, `dialect/postgres`) are multiplatform; JVM only: file access, SVG export, view column derivation (JSqlParser), `.erm` import (JDK XML parser) |
| Quality | Over 260 test methods and 9 test factories (one dynamic test per corpus model, database or reference file; counted 2026-12-18): import against 14 ERMaster reference SQL files, DDL against the same files and executed in PostgreSQL 18/19, format roundtrip of all test models, UI tests; real app checked via Xvfb/xdotool |
| Documentation | German user manual `docs/manual.md` with screenshots from the UI tests (`docs/images/`); updated with every feature |
| Distribution | CI on GitHub green; `.deb`/`.rpm` (about 57 MB each) and Windows packages as artifacts; app icon (source `app/icons/ermaster2.svg`, PNG/ICO generated from it) in windows and packages, Linux menu category "Development" |

## 3. Known differences and issues

- Some reference SQL files in `testdata/` are older than their models; the expected differences are listed in the
  local files `testdata/known-differences-*.tsv` (they name parts of the corpus) and skipped by the reference tests.
- `issue3.erm` and `issue4.erm` (old versions) contain a broken free-text constraint (`issue_type_id`).
  The database test expects exactly this error.
- macOS package: built since 1.0.0 (jpackage needs a major version ≥ 1), but unsigned and with the default icon (no `.icns` yet).
- The ProGuard release build fails with JDK 25 (JDK classes not found, probably JEP 493 without jmods).
- There is no proof that the Testcontainers tests actually run in CI: the log does not show them.
  Uploading test results as an artifact would help.
- The font is slightly wider than in ERMaster, so some tables become wider than stored.
- Linux: AWT opens the native GTK file dialog without a transient-for hint, so Cinnamon (muffin) may place it
  behind the app windows. A Swing `JFileChooser` would stay in front, but the native dialog was preferred
  (decision 2026-12-16). Dialogs now start in the folder of the current file.
- jpackage replaces the icon with its default when building `.deb`/`.rpm` from the app image; `app/build.gradle.kts`
  therefore passes `app/icons` as `--resource-dir`.
- Tables cannot be dragged narrower than their content (column texts are not clipped).
- A table copied on its own loses its foreign key status (relationships are only copied when both
  tables are copied); pasted tables belong to no category unless a category tab is open.
- Category areas: new categories follow their members; imported ones keep their stored area until
  "Bereich an Inhalt anpassen". Only the title strip selects a category, so marquee selection inside the area keeps working.
- In a category tab, relationships to tables outside the category are not drawn, but their FK columns stay marked.
- External changes of the open file are adopted at once as an undo step (not held as a read-only proposal), so
  that editing goes on normally; macOS' WatchService polls, so changes may appear there only after a few seconds.
- Palette icons are own vector drawings in the spirit of ERMaster's (`ToolIcons.kt`, diagram colors); the original
  icons are not taken over (rule: reference only; some come from third-party icon sets).
- Views are tables with a `ViewDefinition` in the model (shared namespace, same handling on the canvas). Their columns do
  not go into the DDL (only their comments); the DDL keeps the diagram order of views (no dependency analysis).
- View columns are derived offline from the query (`ViewColumns` in `core/dialect` (JVM), JSqlParser 5.4, Apache-2.0/LGPL):
  `EditorState.edit` refreshes them after every change; IDs, comments and hand-entered types stay by name, and the state
  before the current editing step is a fallback so that a comment survives typing. The database test compares derived
  names and types with the PostgreSQL catalog. If the query cannot be analyzed, the columns stay manual.
- The DDL now writes indexes before foreign keys, because a foreign key may reference a unique index.
  With the export option "Indizes" switched off, such a foreign key fails in the database.
- Deferrable unique constraints are not offered as FK targets (PostgreSQL rejects them).
- MySQL: `SET DEFAULT` is accepted by MySQL but not applied, so it is not offered; a self-referencing `ON UPDATE CASCADE`
  is refused by MySQL at run time; MySQL 9.7 does not check a foreign key whose supporting composite unique index has
  a NULL in a later column (8.4 does). View comments cannot be stored in MySQL (dropped by the export); a primary key
  name is kept in the model but not exported (always `PRIMARY`). Index prefix lengths (`name(10)`) are not modeled.
- MariaDB: a missing ON DELETE/ON UPDATE is reported as `RESTRICT`, so an explicit `RESTRICT` is read back as unset
  (same behavior in InnoDB). `SET DEFAULT` becomes `RESTRICT`. Sequences and `xmltype` (13.1) are not modeled; system
  versioning is only a raw table option. MariaDB 10.11 accepts `uuid(5)` (13.1 refuses it, so does the type check).
- H2: materialized views break database files (H2 2.3/2.4 cannot open the file again, 2.5 loses the view), so they are
  exported as normal views; H2 does not give out the query of an existing materialized view. A name created in lower
  case with quotes (`"customer"`) comes back as is but is exported unquoted, i.e. upper case; the import warns.
  Sequences, domains, triggers, synonyms and constants are not modeled.
- Dark appearance: the menu bar and the Swing dialogs (file and color choosers, message boxes) stay light; they are drawn
  by Swing, not by Compose. On Linux the system preference is read once at start (desktop portal); a change of the
  desktop setting shows after a restart.
- pgvector: the rule that hnsw's `ef_construction` must be at least twice `m` is not checked (a relation between two
  options, not data of one option). Only pgvector is known as an extension; other extensions' types stay "unknown"
  (warning) and the export does not create them.
- Anchors are decimal numbers now (for exactly orthogonal lines); older `.erm2` files should stay readable
  because integers are read as decimals (not explicitly tested with an old file).

## 4. Backlog (suggested order)

The same items are tracked as issues in the GitHub project (https://github.com/users/retsb/projects/2); the numbers
below are the issue numbers.

0. ~~**AI integration**~~ (#6, done 2026-12-18; more tools #34, standalone stdio server #35) (decision 2026-12-16, analysis by a subagent): stage 1 (file round trip) and stage 2 (MCP server in
   the app, see above) done; decisions 2026-12-18: AI changes apply at once with highlighting and keep/discard (no separate
   proposal state), server off by default, fixed changeable port. Views, constraints, positions and DDL import as
   tools done 2026-12-18 (#34). Standalone stdio MCP server done 2026-12-18 (#35). Chat panel with direct API calls: own issue #51, low priority.
1. ~~Remaining palette tools~~ (#20, done 2026-12-16).
2. **Convenience** (#21; SQL export for a selection: #12)**:** ~~type completion, FK-without-index hints, search~~ (done 2026-12-16). Model check on save/export done
   2026-12-16. Open, lowest priority (decision 2026-12-16): SQL export for selected tables only or for a category. Quick add from TSV moved to the import
   topic (decision 2026-12-16: together with importing DDL or an existing database).
3. **Display** (#4; minimap #8, edit all attributes #9)**:** ~~alignment (buttons and snapping)~~ (done 2026-12-16; no grid, decision 2026-12-16), detail levels,
   IDEF1X, ~~light/dark~~ (done 2026-12-17); follow-ups from the palette tools: bendpoints for
   note connections (straight lines only so far, decision 2026-12-16), option to show tables referenced from a category
   (ERMaster "show referred tables"), resize handle for stored category areas; minimap (decision 2026-12-16): small
   overview of the whole diagram (or category tab) with a frame for the visible area, click or drag to navigate,
   shown or hidden via the menu "Ansicht" – an addition to the scrollbars, not a replacement.
   "Edit all attributes" (from the ERMaster context menu, decision 2026-12-16): one table view of all columns of all
   tables, e.g. to unify types in large models.
4. **Web editor** (#10) (decision 2026-12-16): the full editor in the browser on top of the viewer. Needs: `app` UI
   parts moved to a multiplatform UI module, an in-page menu bar instead of the native one, open/save via
   upload/download or the File System Access API, settings in `localStorage`, browser clipboard; view columns
   without JSqlParser (own small parser) and `.erm` import with a multiplatform XML parser; no file watching (AI
   stage 2 with its local MCP server stays desktop only).
5. **Distribution** (#5)**:** `.erm2` file association, macOS icon (`.icns`), ~~versioning (1.0.0, also for macOS)~~ (done 2026-12-18), test results in CI,
   possibly releases with packages.
6. **Database per model, SQLite** (#23; phase 4: #11) (decision 2026-12-16; phases 1–3 done, phase 4 open): every model is bound to one database
   (`Diagram.database`, required in `.erm2`, format version 2, no migration of version 1 files). Everything that can be
   described as data goes into one configuration file per database (`core/dialect`, JSON with a shared schema): types,
   aliases, type classes, identifier rules, reserved words, feature switches, key generation, new-table template, export
   options, highlight keywords. What is logic stays code behind the `Dialect` interface (DDL syntax, view column types).
   The model stays a superset of all features; the UI shows what the database supports, the model check reports the rest.
   Phases: (1) abstraction with PostgreSQL only, no visible change; (2) `dialect/sqlite` (affinity types, `INTEGER PRIMARY
   KEY`/AUTOINCREMENT, inline foreign keys, `STRICT` and `WITHOUT ROWID` as per-table check boxes, not STRICT by default;
   tests with `sqlite-jdbc` in-process); (3) UI: "Datei → Neu" asks for the database (last choice preselected), an empty
   model may still switch, panels and export dialog per database, `.erm` import takes `<database>`, web viewer;
   (4, last) "save for another database" as a second `.erm2` with a report of what is lost or changed.
   Phase 1 done 2026-12-16: `core/dialect` with `postgresql.json` (+ schema, test), `TypeSystem`/`Naming`/`ModelCheck`
   driven by it, `Dialect` interface, `dialect/all` (`Dialects.of`); `core/edit`, export dialog, highlighter, index
   methods, menu and web viewer ask the model's database; `.erm2` format version 2 with required `database`.
   Phase 2 done 2026-12-16: `sqlite.json` (affinity rules, STRICT types, reserved words checked against SQLite 3.55),
   `dialect/sqlite` (`SqliteDdlGenerator`: `PRAGMA foreign_keys = ON`, foreign keys inside `CREATE TABLE`, comments as
   `--` kept in `sqlite_schema`, `INTEGER PRIMARY KEY AUTOINCREMENT`, `STRICT`, `WITHOUT ROWID`, drop order children
   first); model: `Database.SQLITE`, `Identity.AUTOINCREMENT`, `Table.strict`/`withoutRowid` (also in `.erm2`); model check
   reports what a database cannot do (schemas, index methods, operator classes, INCLUDE, DEFERRABLE, materialized views,
   arrays in SQLite …) and SQLite rules (AUTOINCREMENT only on the single INTEGER primary key, STRICT types, WITHOUT
   ROWID needs a primary key, names case-insensitive); `ViewColumns` moved to `core/dialect` with SQLite naming and types.
   Tests with `sqlite-jdbc` 3.55.0.0 in-process: sample model read back via PRAGMA, behavior (AUTOINCREMENT, STRICT,
   FKs, NOCASE), all 20 corpus models switched to SQLite (views, defaults and free-text SQL left out, arrays as TEXT).
   Phase 3 done 2026-12-16: "Datei → Neu…" asks for the database (`NewModelDialog`, last choice in Java Preferences
   `org/ermaster2/ui/database`, also used for the empty model at start); the overview switches the database while the
   model has no tables/views (undoable) and shows it otherwise; status bar shows it; panels hide what the database lacks
   unless the element holds it (schema, identity kinds, materialized, index method, operator class, INCLUDE, NULLS NOT
   DISTINCT, DEFERRABLE, table options, referential actions) and offer STRICT/WITHOUT ROWID for SQLite; export dialog
   options, hints and placeholders come from the configuration (`export.hints`, `examples`), options are stored per
   database (PostgreSQL keeps `org/ermaster2/sql-export`, SQLite `…/sql-export/sqlite`); `.erm` import reads
   `<database>` (other databases → PostgreSQL with a warning); web viewer names the database and STRICT/WITHOUT ROWID.
   Phase 4 (save for another database, #11) in progress: plan in the issue; step 1 done 2026-12-18: portable type
   vocabulary `types.portable` in every configuration (`PortableKind`, `TypeSystem.portable`/`fromPortable`, `PortableTypesTest`).
   Step 2 done 2026-12-18: `DatabaseConversion` (core/edit) with report and choices per rule; the corpus tests for SQLite,
   MySQL and MariaDB convert with it instead of hand-written translations.
   Step 3 done 2026-12-18: File → Save for another database… (`ConvertDialog`: target, choices per rule, report; file
   `<name>-<database>.erm2`, then asks to open it; choices remembered per target). Step 4 done 2026-12-18: MCP tool
   `convert_model` for both servers (dry run, choices, path, overwrite; writes a new file, the open model stays).
   Follow-up 2026-12-18: constraint name rules per database from probing the servers (`foreignKeyNamesPerDatabase`,
   `checkNamesPerDatabase`, `constraintNamesPerTable`) in the model check and the conversion (foreign key names shortened
   and made unique); per-target overview `docs/conversion.md`/`.en.md`, linked from the manuals. Review of the whole
   feature (2026-12-18) fixed in #50: same family keeps its types, unsigned keys stay integers, PostgreSQL key names per
   schema, MariaDB check names (probed again), precision of `numeric`/`timestamp`/`time` for MySQL, `longtext` for
   `varchar` without length, renamed columns flag SQL text, `convert_model` refuses links and the open file by any path
   and names unknown choices.
7. **More databases** (#7)**:** ~~MySQL~~ (#29), ~~MariaDB~~ (#30) (done 2026-12-17), ~~H2~~ (#52, done 2026-12-18; decision 2026-12-18: H2 only, no HSQLDB and no Apache Derby, which was retired on 2025-10-10; H2 runs in-process in the tests), next Oracle, SQL Server (one `dialect` module per database, one
   configuration file each). Checklist `docs/adding-a-database.md` of every place a new database touches, referenced
   from CLAUDE.md (decision 2026-12-17: a checklist instead of a skill, since CLAUDE.md is loaded anyway); tried out
   and extended with MySQL, MariaDB (as a member of the MySQL family) and H2.
8. **Import** (decision 2026-12-17, in this order): ~~SQLite database file~~ (#24), ~~PostgreSQL database (connection, system
   catalog)~~ (#25) (both done 2026-12-17), ~~SQL (DDL) file~~ (#26, done 2026-12-17), ~~quick add of tables from TSV~~ (#27, done 2026-12-17: into the current model,
   pasted into a dialog with preview, header row recognized; decision 2026-12-17). Imports create a new model and use
   `AutoArrange`.
9. ~~**pgvector**~~ (#28, done 2026-12-17): support the PostgreSQL extension pgvector (https://github.com/pgvector/pgvector):
   `vector(n)`, `halfvec`, `sparsevec` in the type system, HNSW/IVFFlat indexes with operator classes and options,
   `CREATE EXTENSION vector` in the export, round trip through the imports, database test with the pgvector image.
10. **Rules for changes in database models** (#2, from GitHub): user-defined rules for new tables and changes (how the
   primary key is defined, how foreign keys and indexes are named …), checked by the app with warnings.
