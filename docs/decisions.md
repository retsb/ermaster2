# Decisions and known limitations

Open work, its details and the decisions that belong to a single topic are tracked as issues in the
[GitHub project](https://github.com/users/retsb/projects/2) (`gh issue list`); what was done is in the closed issues
and in [CHANGELOG.md](../CHANGELOG.md). This file keeps what applies across the whole project: the basic decisions and
the limitations that are known and accepted (or not worth an issue). Please keep it up to date.

## Decisions

- Standalone desktop app for Linux, Windows and macOS (packages for all three since 1.0.0; macOS unsigned, see #99).
- Web (decision 2026-12-16): core modules are Kotlin Multiplatform (JVM + Wasm); the page `web`
  (Kotlin/Wasm) opens `.erm2` files in the browser, since 2026-12-30 `.erm` files too (#222). First a read-only viewer, it becomes a small web editor in stages (#10):
  what is difficult or complex is left out until there is demand.
- One program, no reading mode (2026-12-30, #226): the page is the editor, also for a model opened by a link. A mode only for looking at a model was built and dropped again
  by the user's decision, since it would have to be maintained and tested besides the editor. The page is about 0.5 MB larger than the viewer of 1.3.0
  (gzip: code 1.48 instead of 0.99 MB; a first visit loads about 5.2 instead of 4.7 MB). The Japanese font is loaded when Japanese text comes up; `PageFonts.addFallback` then makes Compose lay out
  every text anew without losing focus or input. Symbols of the user interface that Noto Sans lacks (→ ▾ ✓ …) come from a font of 3 KB made of Noto Sans Math and
  Noto Sans Symbols 2 (`NotoSansSymbols-Subset.ttf`); a new symbol has to be added there (`PageSymbolsTest`).
- Shared user interface (2026-12-30, #224): the editor's UI is the multiplatform module `ui`, used by the desktop app and by the web
  editor (#10). Its declarations are public, since `app` and the UI tests there use them; it is no API for others. In the browser the
  columns of a view stay as stored, because the SQL parser that derives them runs on the JVM only.
- The web viewer and editor ask no other server on their own (2026-12-30, #225): Compose's download of missing fonts from Google is off. Characters that neither
  Noto Sans nor the Japanese subset has, such as many Chinese ones, show as boxes.
- Keys and clipboard of the web editor (2026-12-30, #225): the page listens to the browser's own events (`PageInput.kt`), because Compose hands on a key typed
  in a text field a frame later, too late to keep the browser from acting on it. Ctrl+N, Ctrl+T and Ctrl+W stay with the browser. Elements are copied and
  pasted with the browser's clipboard events; only the menu entries "Paste" and "Paste here" have to ask for permission. Known limitation: keys that follow each other
  within about 15 ms can change places while a change of the model takes longer than a frame. Seen with automated typing only,
  also at 50 ms per letter with the processor slowed down 16 times (8 of 60 words, none of 60 at 4 and 8 times), in Compose's own text fields as well (2026-12-31).
- Files and settings of the web editor (2026-12-30, #226): the page reaches files, downloads, stored settings and the warning on leaving only through `PageHost` (`ui`), with `BrowserHost`
  (`web`) as its only implementation, so that another program around it (#240) can bring its own; `ownsFiles = false` takes the file menu and its shortcuts away. Changes of the open
  document from there go through `EditorState.onFileChanged`. Menu entries are written once for app and page (`MenuEntries`). Known limitations: a browser that only downloads does not tell
  whether the file was really stored, so the model counts as saved; an existing file of another kind (`.erm`) typed into the browser's save dialog is refused, but the browser may have emptied it by then; the file is not watched, only compared by its time before it is overwritten.
- Other versions of a model in the web editor (2027-01-01, #247): comparison, migration script and saving for another database use the code of the app. The browser's file dialog comes
  before any question, since it needs a click of its own. If the file of the open model is chosen for the converted one, the page refuses it and writes back what the file held just before
  the dialog, because Chromium may have emptied it by then. Where the browser only downloads, the page cannot tell one file from another, but a download replaces none. SVG is written by the same code in
  app and browser (`SVGCanvas` on `DynamicMemoryWStream`). Known limitation: while a comparison is open, each change compares the whole model; with 1000 tables a change takes about 0.5 instead of
  0.2 seconds in the browser. Noticing changes of the open file by itself is a step of its own, as VS Code (#240) needs the same.
- The web editor is a beta (2026-12-31, #227), so named in the manuals, README and website, not in the page itself. It is tested in Chromium, Firefox and WebKit by the module
  `web-test` (Playwright for the JVM, so that no second tool chain is needed), task `browserTest`, outside of `build` because it downloads browsers. The tests find elements by the
  description Compose writes into the page for screen readers (test tags are the `id` there). They hold only what needs a browser; the rest is in `PageUiTest`. Not covered:
  Chromium's real file dialogs (replaced by functions of the test) and the real Safari.
- SQL in the web editor (2026-12-31, #244): it is part of the editor, no separate program; `core/db-import` is multiplatform for it. The model and the notes are the same as in the
  app (compared for all SQL files of the corpus in three browsers, and for the seven of `corpus/showcase/` in every run of `browserTest`). To guess the database, the data of a dump is left out and at
  most 200,000 characters are read. Known limitations: views without column names in the script have no columns in the browser; the page does not react while it reads a script.
  The text field of the website hands the SQL over through `sessionStorage` (`viewer/?sql`), never in an address, where it would end up in the history and in logs; a test looks for it in
  every request. Limit: about 5 million characters, more has to be opened as a file. The table of schemas there says only what tests show (`SiteExamplesTest` compares the numbers
  with `corpus/public/expected.txt`, the database tests run the exports), gaps included.
- Queries that read a schema for the text field (2026-12-31, #244): one file per database in `site/queries/`, the only copy; the page loads it. The result has one row per line of SQL, since
  tools change or cut off cells with line breaks, and its heading `-- ERMaster2: <database>` is a comment that tells the import which database it is. The last row `-- ERMaster2: end` shows that nothing was cut off (tools limit the rows), a row
  `-- ERMaster2: hidden <what>` that the account lacks a right; the import warns in both cases (the first needs the heading, which `sqlcmd -y 0` and SQL*Plus leave out; H2's own `SCRIPT` has neither). Functions, triggers and privileges are
  left out on purpose where the query has to assemble the statements (the database's own dump tool has them); the page says so. Each runs in the database tests wherever a dump is read
  (`SchemaQuery`), and gives the same model as the import from the database.
- Technology: Kotlin 2.5, Compose Multiplatform 1.13 (desktop), Gradle 9.9, JDK 25 (packages with Temurin 25).
- Clean rewrite; ERMaster only serves as a reference for usability and for understanding the format.
- `.erm` is import only. Own, deliberately incompatible format `.erm2`. No logical names,
  only name + comment. A differing logical name ends up in the comment on import.
- Databases: PostgreSQL first, then SQLite (decision 2026-12-16, moved ahead), MySQL, MariaDB, H2, Oracle (#59, 23ai and
  newer), SQL Server (#101, 2019 and newer); more on demand (#102, #103). Current versions only, with modern features. Each model is bound to one database (#23).
- V1 scope: open and edit a model, export SQL and images.
- Usability modeled on ERMaster (palette on the left, canvas), but a properties panel on the right instead of modal dialogs.
  Since 2026-12-28 (#184) dialogs with tabs are a choice per user (menu "Einstellungen → Eigenschaften bearbeiten"); the panel stays the default. While such a
  dialog is open, changes of an AI through MCP are refused (Cancel would take them back without a word); a change of the file closes the dialog and keeps its changes.
  The content of the dialogs uses no Java or window APIs, so that the web editor (#10) can show it in a layer of the page.
- The user interface is German, English and Japanese (menu "Einstellungen → Sprache", default: system language, stored
  in Java Preferences); everything on GitHub (code comments, docs, commits) is English. Japanese came with 2026-12-20
  (#79), since the original ERMaster came from Japan: user interface only, no Japanese manual (the manuals note that
  Japanese is supported, with one screenshot); translated with the help of an AI, terms fixed in
  `texts/glossary-ja.md`, a native speaker's review is still open (an AI review on 2026-12-20 replaced it for now).
  SQL keywords and abbreviations (PK, NN, UNIQUE) stay untranslated.
- `Txt` answers in the one global UI language (`Texts.language`); `Texts.inLanguage`/`Translated.of` switch it for a
  moment without locking. Read texts on the UI thread or in code that the UI thread waits for; an import on a
  background thread may, in a rare race with `Translated.of`, give a warning in another language (accepted
  2026-12-20, #79). Import notes and the notes shown after an external change are plain strings and stay in the
  language they were made in.
- Names with letters beyond ASCII (Japanese, umlauts) are written without quotes, as all supported databases take
  them (probed 2026-12-20, #87); where a database stores unquoted names in upper case (H2, Oracle), only letters that
  come back unchanged when lowered (`ä`, `顧`, not `Ä` or `ß`). Other characters beyond ASCII (`・`, full-width
  digits) stay quoted, although some databases would take them.
- Han characters in the diagram take the glyphs of the system's language, else Japanese ones (Chinese and Korean
  systems keep their own), fixed for the session: a switch of the UI language does not change how a diagram looks or
  how wide its tables are (2026-12-20, #79).
- UI texts live in a catalog, one file per language (`core/model/src/commonMain/texts/<code>.properties`), turned
  into the typed object `Txt` at build time; the build fails on a missing key or differing placeholders (2026-12-20,
  #79; replaces the `tr("Deutsch", "English")` pairs in the code). A Gradle task as for the dialect files, not Compose
  resources, because the texts are also produced in modules without Compose (`core/*`, dialects). Calls use named
  arguments, so that a translation may reorder placeholders.
- Imports create a new model and place the tables with `AutoArrange`; quick add from a spreadsheet goes into the
  current model (decision 2026-12-17, #27).
- Default schema per diagram (2026-12-22, #89): a table is in its own schema, else in `Diagram.defaultSchema`, else in the
  connection's current schema, which the model does not know (`Diagram.schemaOf` answers `null`). Never equate "no schema"
  with `public`; `identifiers.defaultSchema` of a dialect is only the usual schema, used to look up names written both ways.
  The export qualifies names and writes no `SET search_path`. Imports from a database always record the schema the tables
  come from, also `public`, `dbo` and Oracle's own user.
- The options of the SQL export belong to the model (`Diagram.exportOptions`, 2026-12-22, #81), so that the app, the MCP
  tools, the web viewer and other people generate the same SQL from a file. A model without them has the defaults, not
  the user's last choice. Changing one marks the file as changed but does not lock the export. Target and choices of
  "Save for another database" stay with the user: converting does not change the open model.
- The command line `ermaster2-cli` (2026-12-22, #83) is a program of its own beside the app, because the app's launcher
  prints nothing in a Windows terminal. Its commands, arguments and help come from the MCP tools' definitions; like them it
  speaks English only (not in the text catalog). It works on files; talking to the running app is a task of its own. No
  `--json`: the operations answer in text, and `.erm2` is JSON already.
- `AutoArrange` guarantees that no line runs behind a foreign table (2026-12-22, #143): lines are straight where the way is
  free and get bendpoints otherwise. Lines from the same table share a lane, and several relationships between the same
  two tables lie on top of each other. All columns stay within the height of the tallest one; without that, a table with
  many children makes the diagram drift down from column to column. Notes, categories and self relationships are not
  considered.
- An additional FK column to the same parent numbers the role, not the column: `parent2_id`, `project2_id`, one number
  for all columns of a relationship (decision 2026-12-18, #31).
- Two versions of a model are compared by ID, then by name (`SchemaDiff`, 2026-12-29, #178). IDs the app gives are random and always
  count. Imports count theirs (`t1`, `c2` …), so two imports use the same ones for different things: counted IDs hold for tables and
  columns only, and not at all when they contradict the names. A renamed element then appears as removed and added, which is
  better than a rename that is made up.
- The app compares with an older `.erm2` file or with a state it remembers in memory ("Track changes from now on", 2026-12-29, #178). No steps are recorded:
  list and script always follow from the two states. The remembered state is not saved with the model; who works longer keeps a copy of the file.
- A migration script (`PostgresMigration`, 2026-12-29, #178) is a draft for the user to review; ERMaster2 never runs it. Statements that delete data or may
  change it are comments, at the place where they work once activated; when in doubt whether a type holds every old value, it counts as narrower.
  What depends on a changed column is dropped under its old name and created again under the new one. The names PostgreSQL gave to constraints
  and sequences are derived by its own rules (`ConstraintNames`) and renamed along with their table and columns, so that the next migration finds
  them; only those of NOT NULL constraints (PostgreSQL 18 and later) keep the old name, as no statement addresses them by name. Unchanged SQL that
  names something whose name went over to another element is created again too, since PostgreSQL follows the element, not the name.
  The test (`PostgresMigrationDatabaseTest`) compares the catalog with that of a schema created from scratch, also for random changes of the
  corpus (more of them: `ERMASTER2_MIGRATION_SEEDS`). Which databases have one says `Dialects.migration`.
- The migration script for MySQL and MariaDB (`MysqlMigration`, 2026-12-29, #200) has no transaction to rely on, as DDL commits: each table changes in as few
  statements as possible, in strict mode. What the script writes differently for the old version under its new names has changed, so everything the
  export knows counts. Names the server gave (they differ between versions) are looked up in `information_schema` when the script runs. Which unnamed check is
  which the server does not say: if one goes, all unnamed ones of the table go and those that stay are added again;
  unnamed ones that own SQL added are lost with them. `MODIFY` repeats the whole column.
  `NO_AUTO_VALUE_ON_ZERO` keeps a key of 0 from getting a new number.
  Limits: triggers on a changed table, a new table whose free-text foreign key uses a new column of an existing one, partitions and changed table options are left to the user.
  What both scripts share is in `core/edit` (`MigrationScript`, `SqlWords`, `MigrationVersions`); their order of steps differs too much to share it.
- The migration script for H2 (`H2Migration`, 2026-12-29, #201) is the first on `StepMigration` (`core/edit`): the order of the steps and what depends on what, for databases that
  change a table statement by statement and name unnamed constraints unpredictably; the database only says how it writes a step. H2 writes a table anew for a new type and
  stops halfway, with copies left behind, if a foreign key uses the column, so those go first. Making a column an identity loses its comment, so that is set again. Unnamed constraints are
  found by the columns of their index, as `key_column_usage` has the old names of renamed columns until the database is opened again. A table without any column in common
  is dropped and created. A key may have taken over an index that was there: if the index goes, the key is dropped and added around it. A wider identity column also needs
  `SET NO MAXVALUE`, or its numbers end where those of the old type do. Limits: unnamed checks that own SQL added are lost when an unnamed check of the model goes (the script says so),
  changed table options, the order of existing columns.
- The migration script for SQL Server (`SqlServerMigration`, 2026-12-29, #202) runs in one transaction across its batches. After a failed batch the next ones would run outside of
  it, so a guard behind each batch, also behind those of own SQL, rolls back and switches the execution off (`SET NOEXEC ON`). A column must not have a key, index, check or
  default while its type or nullability changes (`sp_rename` only returns that it has failed, so the script checks that each time); they are dropped and added again. Which types `ALTER COLUMN` converts is in `SqlServerTypes.converts`, checked against the server for all
  pairs; for the others the column is replaced, as a comment. `IDENTITY` cannot come or go, so the table gets a new one with a copy of the rows. Unnamed constraints are found with
  `is_system_named`. A table moves to another schema with `ALTER SCHEMA … TRANSFER`. A computed column that becomes ordinary goes through a new column with its values, in the old type where the model knows it. Limits: those of H2.
- The migration script for Oracle (`OracleMigration`, 2026-12-29, #203) finds unnamed constraints in PL/SQL blocks. The names in them are variables, so that all blocks share one query:
  Oracle takes longer to parse a query over its dictionary than to run it. Only a larger one of the same type counts as safe with rows (`OracleTypes.widens`, tried
  with values), and large objects not at all (`converts`, checked for all pairs). `NOT NULL` is changed after a look at the column where a key may have set it, as Oracle refuses what is there
  already. Oracle leaves the index of a deferrable key behind and the one of a renamed key under its old name, so the script takes them along. A virtual column becomes an ordinary one
  through a new column with its values. Keys and indexes over a column with a new type are created again, also where Oracle would not need it. The right to refer to a parent
  of another user is given only where the old model had no foreign key to it, as only its owner can do so. Limits: those of H2; naming the unnamed primary key of an index-organized table
  and copying a table with a `long` column fail.
- The migration script for SQLite (`SqliteMigration`, 2026-12-29, #204) is not a `StepMigration`: most changes need the table anew. Unlike elsewhere the `DROP TABLE` is active, because
  a table left behind would keep its foreign keys and block deletes; instead nothing is lost in the copy (removed columns stay, columns whose affinity may change values are kept twice). The old
  table is renamed first, so that its `DROP` can only work inside the transaction, and an `INSERT OR ROLLBACK` into a table with a check guards it: `sqlite3` without `-bail` and other tools go on
  after an error. `legacy_alter_table` is on only while tables give way, so that foreign keys, views and triggers of others go on meaning the name. The order of columns and names of constraints
  are reason enough for a new table. Only new foreign keys fail on rows that violate them: many databases have older violations.

## Known limitations

### Test corpus and references

- Tests in database servers run only for the databases a change probably affects (decision 2026-12-22, #144), everything
  weekly and before a release; they had made up nearly all of the build's time. Accepted: a fault that shows only in an
  older version of a database or only on macOS is found up to a week later.
- Test corpus (decision 2026-12-21, #78): the tests use `corpus/`, which is checked in, so that CI runs them too.
  `corpus/erm/` holds real ERMaster models, anonymized once: every word (run of letters) in names, comments, notes,
  SQL fragments, file names and the reference DDL was replaced by a made-up word of the same length and case, the
  same word always alike, so that names in views, checks and the reference DDL still match; SQL vocabulary, types,
  the dialects' critical keywords and single letters stayed, and so did types, keys, layout and every ERMaster
  setting. The replacements came from a counter, not from the words. A test checked that no original word was left
  and that every model kept the structure of its original; then the anonymizer and the local originals were removed
  (user decision 2026-12-21), so that the repository alone is enough on any machine. The files stay as they are. `corpus/showcase/` is a hand-made model with about every feature of the model, checked
  against the PostgreSQL DDL it was imported from; it replaces public sample schemas (Chinook, Pagila), which cover
  less.
- Some reference SQL files of the corpus are older than their models; the expected differences are listed in
  `corpus/known-differences-*.tsv` and skipped by the reference tests.
- The corpus tests for other databases leave out what saving for that database lists for checking by hand: views and
  free-text constraints (PostgreSQL SQL) and columns of types without a counterpart there (`TestCorpus.loadFor`).
- `corpus/erm/datol3.erm` and `datol4.erm` (old versions of `datol.erm`) contain a broken free-text constraint
  (`datol_sivu_id`). The database test expects exactly this error.

### Desktop and packages

- Linux: AWT opens the native GTK file dialog without a transient-for hint, so Cinnamon (muffin) may place it
  behind the app windows. A Swing `JFileChooser` would stay in front, but the native dialog was preferred
  (decision 2026-12-16). Dialogs start in the folder of the current file.
- jpackage replaces the icon with its default when building `.deb`/`.rpm` from the app image; `app/build.gradle.kts`
  therefore passes `app/icons` as `--resource-dir`.
- A double click opens `.erm2` files (2026-12-23, #5), not `.erm`: that is import only and belongs to Eclipse for many
  users. On Windows and Linux every file opens in a window of its own; on macOS the open window takes it over, after
  asking about unsaved changes. The macOS part is checked in CI only by the content of the package, for lack of a Mac.
- Dark appearance (#67): the menu bar and the Swing dialogs (file and color choosers, message boxes) stay light; they are
  drawn by Swing, not by Compose. On Linux the system preference is read once at start (desktop portal); a change of the
  desktop setting shows after a restart.
- External changes of the open file are adopted at once as an undo step (not held as a read-only proposal), so
  that editing goes on normally; macOS' WatchService polls, so changes may appear there only after a few seconds.

### Diagram and editing

- One font everywhere (2026-12-22, #89): Noto Sans Regular and Bold are shipped and used for the diagram, every export, the
  web viewer and the app's user interface (`BundledFonts`), never a font of the system by family name: widths differed
  between systems, and Windows has no `sans-serif`, so Skia drew there without metrics (text too high, headers not bold).
  Only Regular and Bold: medium weights of the user interface show as Regular. An SVG names the font with `sans-serif` as
  the substitute, it does not contain it. Still the system's: characters Noto Sans lacks, the monospaced font of SQL texts, native dialogs.
- The font is slightly wider than in ERMaster, so some tables become wider than stored.
- Characters the diagram font lacks (e.g. Japanese) are drawn with a fallback font run by run (`TextFont`, 2026-12-19): on the
  desktop any system font that has them (without one they show as boxes), in the web viewer the bundled Noto Sans JP,
  a JIS X 0208 subset in one weight (rarer kanji show as boxes; bold headers are emboldened by Skia). Skia's text
  shaping would fall back by itself, but is far too slow for drawing on every frame; so there is no complex shaping
  (e.g. Arabic or Indic scripts) and no kerning across runs.
- Tables cannot be dragged narrower than their content (column texts are not clipped).
- A table copied on its own loses its foreign key status (relationships are only copied when both
  tables are copied); pasted tables belong to no category unless a category tab is open.
- Category areas: new categories follow their members; imported ones keep their stored area until
  "Bereich an Inhalt anpassen". Only the title strip selects a category, so marquee selection inside the area keeps working.
- In a category tab, relationships to tables outside the category are not drawn, but their FK columns stay marked
  (option to show them: #4).
- Palette icons are own vector drawings in the spirit of ERMaster's (`ToolIcons.kt`, diagram colors); the original
  icons are not taken over (rule: reference only; some come from third-party icon sets).

### Security

- Importing an H2 database file runs H2's own engine, which would execute what is stored in the file, also when it is opened
  read-only. `JdbcDrivers` therefore loads the driver without the classes for linked tables, Java source and CSV files, and without access to
  Java classes; `H2ActiveContentTest` holds the attacks (2026-12-24, #169). The driver also sees only the JDK beside its own jar, never
  the classes of the app, so that serialized objects in a file find nothing to work with. Check it with every H2 update.
- The connections of the database import do not check the server's certificate, as the command line clients of the databases
  do by default; PostgreSQL and MariaDB also go on without encryption if the server has none. Import over an untrusted
  network only through a tunnel (2026-12-24, #169).
- An AI connected over MCP may write exports and models wherever the user may: only `.sql`, `.png`, `.svg` and `.erm2`, an existing
  file only with `overwrite`, never through a symbolic link. The AI client asks the user before a tool runs (2026-12-24, #169).

### Model and SQL

- Unqualified names in free text (view queries, checks, defaults) stay as written when the export qualifies tables with the
  default schema (2026-12-20, #89). PostgreSQL gives view queries without the schema of tables on the `search_path`, so an
  imported view may need the same `search_path` when its export runs.
- H2 looks for an unqualified parent in the child's schema. Without a default schema of the diagram, a foreign key from a
  table with a schema to one without therefore references `public`, which fails when the script runs in another current
  schema; the model check warns, a default schema avoids it (#89).
- Index columns have no collation and no `NULLS FIRST/LAST` of their own in the model; the imports from PostgreSQL, H2
  and SQL files report where one is lost (2026-12-22, #118). SQLite keeps `name COLLATE NOCASE` as an index expression.
  Fields for them were considered and not planned, since nobody has asked for them (#128).
- Saving for another database keeps a few special types as they are, since the others have nothing like them: `oid`,
  `regclass`, `pg_lsn`, `pg_snapshot`, `jsonpath`, `hierarchyid`, `geography`, `sql_variant`, `sysname`, `rowversion`,
  `rowid`, `urowid`, `bfile`, `java_object`. They are listed under "Please check" (2026-12-22, #107).
- Views are tables with a `ViewDefinition` in the model (shared namespace, same handling on the canvas). Their columns do
  not go into the DDL (only their comments); the DDL keeps the diagram order of views (no dependency analysis).
- View columns are derived offline from the query (`ViewColumns` in `core/dialect` (JVM), JSqlParser, Apache-2.0/LGPL):
  `EditorState.edit` refreshes them after every change; IDs, comments and hand-entered types stay by name, and the state
  before the current editing step is a fallback so that a comment survives typing. The database test compares derived
  names and types with the PostgreSQL catalog. If the query cannot be analyzed, the columns stay manual.
  Functions in the query give types when the model's own SQL creates them, in PostgreSQL only (2026-12-29, #186): elsewhere the columns stand in the body.
  Not known, with a hint: results of `OUT` parameters, overloads that return different things, `record` without columns in the query.
- The DDL writes indexes before foreign keys, because a foreign key may reference a unique index.
  With the export option "Indizes" switched off, such a foreign key fails in the database.
- Deferrable unique constraints are not offered as FK targets (PostgreSQL rejects them).
- pgvector: the rule that hnsw's `ef_construction` must be at least twice `m` is not checked (a relation between two
  options, not data of one option).
- Extensions (PostgreSQL, 2026-12-27, #175): the model lists names, and the export also finds the common ones by the types, operator classes and
  indexes that use them (rules in `postgresql.json`). A gist or gin index over an own type is not taken as a sign of `btree_gist` or `btree_gin`: the type may be an
  enum, but also one with a class of its own (PostGIS). Types of extensions the configuration does not know stay "unknown" (warning).
  Schema and version of an extension are not modeled, and copying tables into another model does not take the list along. The import from a database takes over only the extensions that something it reads depends on.
- Own SQL (2026-12-28, #177): named blocks for what the model does not represent, at three fixed positions of the script; no boxes on the canvas, since roles, grants and
  triggers have nothing to show there and their order matters. The export does not read them, but for the types they create and what the command line client needs around a routine.
  "Drop tables first" does not drop what they create. The check warns about missing tables only where a table must stand (`OwnSqlReferences`), not in the bodies of functions, where
  variables, `WITH` names and temporary tables would give false warnings. Typing errors are found only where few words are possible, at the start of a statement (`OwnSqlSyntax`, word lists
  in `statements` of the dialect configuration); a parser per database would be out of proportion. All of it is a warning, since a list may lack a word of a newer version.
  Known limit: a column named `begin` or `end` without a table name before it and outside of parentheses, inside a MySQL routine, can make the export split the routine at the wrong place; `DELIMITER` lines in the block help.
- Own SQL from the SQL file import (2026-12-28, #177, `ScriptObjects`): one block per object, so that each can be moved and read, but all grants in one, since `REVOKE` behind `GRANT` depends on the order.
  The text is that of the script. What tables or views call stands before them, together with what it calls itself; everything else as late as what it reads (a function that reads a view, and whatever
  calls that function, at the end). Names are compared without schema; comments and strings do not count, and a function only where it is called. Owners (`OWNER TO`, `DEFINER`, `AUTHORIZATION`) and passwords are left out,
  also in the import notes. Under `SET search_path` the block keeps the setting, while tables, which the export writes without it, get the schema in front of the types, functions and sequences they use, and policies also before the tables and views in their subqueries.
  `REVOKE … ON SCHEMA public FROM PUBLIC` is kept from a script written by hand, but not from a dump: pg_dump writes it also where the schema was only created again, and the two cannot be told apart.
  The import from a running database keeps reporting functions, triggers and types only: reading them is work of its own per database, and a dump leads there too.
  Not solved: names without a schema under Oracle's `CURRENT_SCHEMA` and in queries of views; an object that a table needs and that itself needs a table, a function that reads one view and is called in another (the check warns where it can).
- Row-level security (2026-12-28, #177, PostgreSQL only): a part of the table, not own SQL, since it says who sees its rows; the diagram marks a table only where it is enabled ("RLS"), because
  policies alone protect nothing. The policies stand at the very end of the script, behind the own SQL, so that they may use every table, view and function. Roles stay outside of the model (own SQL); the imports name those that must exist.
  Views get `security_invoker` as a switch, since a view otherwise bypasses the policies; other view options (`security_barrier`, `check_option`) are only named by the imports. Saving for another database drops row-level security with a
  note per table; SQL Server's security policies and Oracle's VPD work differently (functions as predicates) and are not generated. Policies of single partitions are not modeled, like the partitions.
  PostgreSQL stores `CURRENT_USER` in the roles of a policy (`TO`) as the role that ran the script, so the import from a database shows that role's name.
- MySQL: `SET DEFAULT` is accepted by MySQL but not applied, so it is not offered; a self-referencing `ON UPDATE CASCADE`
  is refused by MySQL at run time; MySQL 9.7 does not check a foreign key whose supporting composite unique index has
  a NULL in a later column (8.4 does). View comments cannot be stored in MySQL (dropped by the export); a primary key
  name is kept in the model but not exported (always `PRIMARY`). Index prefix lengths (`name(10)`) are not modeled.
- The primary key has no column order of its own: its columns have that of the table. The imports therefore put the key's
  columns in the key's order where the two differ, among the places the key's columns have, and say so (2026-12-22, #130):
  the diagram shows the key as it is, and the export writes it that way; the table's column order then differs from the
  database's.
- MariaDB: a missing ON DELETE/ON UPDATE is reported as `RESTRICT`, so an explicit `RESTRICT` is read back as unset
  (same behavior in InnoDB). `SET DEFAULT` becomes `RESTRICT`. Sequences and `xmltype` (13.1) are not modeled; system
  versioning is only a raw table option. MariaDB 10.11 accepts `uuid(5)` (13.1 refuses it, so does the type check).
- H2: materialized views break database files (H2 2.3/2.4 cannot open the file again, 2.5 and later lose the view), so they are
  exported as normal views; H2 does not give out the query of an existing materialized view. A name created in lower
  case with quotes (`"customer"`) comes back as is but is exported unquoted, i.e. upper case; the import warns.
  Sequences, domains, triggers, synonyms and constants are not modeled.
- Oracle: 23ai and newer only (decision 2026-12-18; tested with Oracle Database Free 23.4 and 23.26.4). A schema is a
  user, so the export qualifies names but does not create schemas; a foreign key into another schema gets a
  `GRANT REFERENCES` before it (2026-12-21, #78; for one from the connection's schema (the diagram has no default schema)
  into a named one, the user running the script needs that right already, since the script cannot name that user). Databases with `MAX_STRING_SIZE = EXTENDED` are not
  modeled (`varchar2` up to 4000, no COLLATE). No ON UPDATE and no ON DELETE SET DEFAULT/RESTRICT; one identity column
  per table. `time` becomes `interval day(0) to second` when saving for Oracle, `uuid` becomes `raw(16)`, and
  `SYS_GUID()` stands for a random UUID (`uuid()` works only from 23.26). Partitioning, tablespaces, storage clauses,
  sequences, synonyms, triggers, object and spatial types are not modeled. The import reads the session's own schema,
  which becomes the default schema; `DEFAULT ON NULL` becomes a plain default; index comments do not survive the database (Oracle
  has none; the export writes them as `--`, which only the SQL file import reads back). As with H2, a name created in
  lower case with quotes comes back as is but is exported unquoted; the import warns.
- SQL Server: 2019 and newer (decision 2026-12-21, #101; tested with 2019 and 2025, also as Azure SQL's dialect). The
  export quotes names with double quotes (not brackets) and assumes `QUOTED_IDENTIFIER ON`, which it sets itself;
  scripts are split into batches with `GO` (sqlcmd, SSMS). Names are taken as case-insensitive (the default
  collation); a database with a case-sensitive collation is not modeled. `json` and `vector` need 2025 (warning).
  A unique constraint admits one NULL: saving for SQL Server turns unique constraints over nullable columns into
  filtered unique indexes (`WHERE … IS NOT NULL`), except where a foreign key references them. Cascade paths are
  checked like SQL Server does (self reference, cycles, a second path); saving turns the refused actions into NO ACTION.
  Not checked: IDENTITY on `decimal`/`numeric` with a scale (SQL Server refuses it), `float(n)` with n ≤ 24 against
  `real` in foreign keys. Computed columns are free text (`AS (…) PERSISTED`, #254) and have no
  type: the import from a database fills it in for information, the export and the migration leave it out. Not modeled: IDENTITY seed and step (always `(1,1)`), sequences, synonyms, triggers, columnstore/XML/spatial/full-text indexes,
  partitioning and filegroups. The import cannot tell a nonclustered primary key on a heap (warning); `vector`
  refuses a DEFAULT.

Moved to issues: code signing (#99), ProGuard with JDK 25 (#70).
