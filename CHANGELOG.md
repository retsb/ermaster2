# Changelog

All notable changes to ERMaster2. The version lives in `gradle.properties`; a tag `vX.Y.Z` builds the release
(`.github/workflows/release.yml`), and its notes are the section of that version below.

## [Unreleased]

### Added
- The web viewer opens ERMaster's `.erm` files too, without installing anything, and lists what the import left out or reinterpreted (#222) (#228).
- The web viewer became a first version of a web editor: models opened in the browser can be edited as in the app, with the same canvas, properties and search (#226) (#239).
- The web editor has the menu of the app: new, open, save, export as PNG and SQL, tables from a spreadsheet, and settings, which the browser remembers. Chrome and Edge write to the
  opened file, other browsers download it; unsaved changes are asked about (#226) (#245).
- The web editor makes a model of SQL: paste `CREATE TABLE` statements with File → Paste SQL, or open or drop an `.sql` file, also into that dialog. It reads the same as the app, for all seven databases, and the SQL does not
  leave the browser (#244) (#251).
- The website has a text field for SQL that shows the diagram in the web editor, without uploading anything, and five schemas of other projects to open, with what is taken over and what is not (#244) (#256).
- Below the text field of the website: for each database a query to copy that reads the schema of an existing database, without changing anything. Its result goes into the text field; the SQL import
  reads it as database tools copy it, also with a heading, a row count or quotes around every row. The dialog for pasting SQL in the web editor links to them (#244) (#257).
- A link to the web editor can open an SQL file without a question: `?file=<address>&database=<database>` (#244) (#256).
- The web editor compares a model with an older version, tracks changes, writes the migration script, saves a model for another database and exports images as SVG, as the app
  does (#247) (#258).

### Changed
- The menu **Export** is now **File → Export**, and a line separates the comparison with other versions in the menu **File** (#260) (#258).
- The field for the type of a column opens a sorted list of all types of the database, with ▾ or ↓; typing filters it, no longer limited to ten (#260) (#258).
- The AI interface also speaks the MCP protocol of 2026-07-28, which works without a handshake; clients with older versions work as before. A call of an unknown tool is now answered
  with a protocol error (#252) (#253).
- The web editor is marked as a beta in the manuals and on the website, and every change is tested in Chromium, Firefox and WebKit (#227) (#248).
- Without WebGL2, for example with hardware acceleration switched off, the web editor says what to do instead of seeming to load forever (#227) (#248).
- In the browser, damaged `.erm2` files are repaired on opening, as in the app, and import notes are behind a link in the status bar (#226) (#239).
- Columns are easier to move and delete: in the dialog of a table the icons stand beside "+ Column", in the side panel in a line of their own instead of beside "Default" (#231) (#235).
- The web viewer lays out large models much faster (#223) (#229).
- Clearer descriptions of the AI tools and commands for own SQL, deleting a policy and exporting an image (#220) (#221).

### Fixed
- A column added to an Oracle model no longer gets the type `text`, which Oracle does not know, but `varchar2(255)`; in SQL Server it is `nvarchar(255)` instead of the deprecated `text`,
  in H2 `varchar`, in MySQL and MariaDB `varchar(255)`, which can be part of a key (#259) (#258).
- MariaDB: the import of a table with a history and named columns for it (`GENERATED ALWAYS AS ROW START`, `PERIOD FOR SYSTEM_TIME`) no longer makes a wrong column or SQL that MariaDB refuses (#244) (#257).
- Computed columns of SQL Server are kept as they are. The SQL import took their expression for the type and changed strings in it to lower case, the export wrote `NOT NULL` in a place SQL Server refuses, and the import from a database made them normal columns (#254) (#256).
- The SQL import reads indexes that SQL Server scripts define inside `CREATE TABLE`; it took those at the table for columns (#255) (#256).
- The web editor has the icon of the app in the tab of the browser (#244) (#257).
- The web editor no longer loses letters typed into the properties on slow computers (#250) (#251).
- SQL files in UTF-16, as SQL Server Management Studio writes them, are read correctly; the database is recognized much faster in dumps with data (#244) (#251).
- "Insert tables from a spreadsheet" no longer offers to make a table of a link or a sentence from the clipboard (#226) (#245).
- Emptying an opened model counts as an unsaved change: the app asks before closing it or opening another one (#226) (#245).
- The web viewer shows arrows and check marks instead of boxes (#226) (#239).
- The web viewer no longer loads fonts from Google's servers for characters its own fonts lack; those show as boxes (#225) (#238).
- Fast typing into a field no longer loses letters while a large model is still catching up, and keys pressed just before the name field of a new element opens no longer choose a tool (#225) (#238).
- In the web viewer a notch of the mouse wheel no longer moves the model out of sight (#232) (#236).
- After switching from the side panel to dialogs, a name field left open on the diagram no longer keeps the double click from opening the dialog (#231) (#235).

## [1.3.0] – 2026-12-30

### Added
- PostgreSQL extensions are part of the model: a choice in the overview, which also takes names it does not know, taken over by the imports from an SQL file (`CREATE EXTENSION`) and from a
  database (those something depends on), and set by an AI with `set_extensions`. `citext`, `hstore` and `ltree` are known types (#175) (#180).
- Own SQL in the model: named blocks (functions, types, triggers, grants …) that the SQL export writes before the tables, before the views or at the end, for every
  database; in the overview, and for an AI with `get_own_sql`, `set_own_sql` and `delete_own_sql`. Types they create are known to the check, which warns about tables
  they name that are missing or created later, and about typing errors at the start of a statement (#177) (#181).
- The import from an SQL file takes over functions, procedures, packages, types, standalone sequences, roles, triggers and privileges as own SQL, at the position where the export
  needs them, instead of only naming them. Passwords are left out, and the import notes name roles that must exist. The same goes for `import_ddl` (#177) (#182).
- Row-level security of PostgreSQL in the model: policies and the switches ENABLE and FORCE in the panel of a table, the mark "RLS" in the title of tables that have it enabled, and
  `security_invoker` for views, which otherwise bypass the policies. The SQL export writes them, the imports from a database and from an SQL file take them over, the check
  reports policies without effect, and an AI has `set_row_security`, `set_policy` and `delete_policy` (#177) (#183).
- Properties in dialogs instead of the side panel, as a choice under Settings → Edit properties: a double click opens the element, on the empty canvas the model; a table has
  tabs for columns, indexes, constraints, policies and general properties. OK makes one undo step of all changes, Cancel takes them back (#184) (#185).
- In dialogs, a view and the model have tabs too, and the search bar opens the properties of the hit (#184) (#188).
- SQL is colored in the fields where it is written: the query of a view, own SQL, conditions, expressions and free text. The preview of the SQL export also knows the quotes and comments of each database (`[name]`, `` `name` ``, `E'…'`, `q'[…]'`, `#`) (#187) (#189).
- The columns of a view get their types also from the functions its query reads from, when the model's own SQL creates them (PostgreSQL); a hint names functions whose result is not
  known. Column aliases in the query (`FROM t AS x(a, b)`) rename the columns (#186) (#190).
- `compare-model` on the command line, `compare_model` for an AI: what changed in the schema since an older version of the model, such as the one in git: tables, columns,
  keys, indexes, constraints, relationships, views, policies, extensions and own SQL. Renamed tables and columns are recognized, and an exit code of its own says that there are
  differences (#178) (#196).
- `generate-migration` on the command line, `generate_migration` for an AI: a script that takes a PostgreSQL database from an older version of the model to the current one. A draft
  to review: what deletes data or may change it is commented out, and what the script cannot do is named in it (#178) (#197).
- File → Compare with an older version: the differences from another `.erm2` file of the model beside the canvas, each leading to its element, and for PostgreSQL the
  migration script to read, copy and save. File → Track changes from now on does the same from the current state, without an older file (#178) (#198).
- The migration script also for MySQL and MariaDB, in the app, on the command line and for an AI. It keeps the order of the columns, looks up the names the server gave to constraints,
  and says that these databases cannot roll schema changes back (#200) (#205).
- The migration script also for H2. A table that changes to another schema gets a new one with a copy of its rows (#201) (#206).
- The migration script also for SQL Server, in one transaction across all batches (#202) (#208).
- The migration script also for Oracle (#203) (#209).
- The migration script also for SQLite, and so for every database. Where `ALTER TABLE` is not enough, it creates the table anew without losing a value (#204) (#210).
- SQL also shows numbers and function names in color, and the side panel, the dialogs and the preview of the SQL export have a scroll bar when not everything fits (#186) (#190).
- The website has a page on [opening `.erm` files without Eclipse](https://retsb.github.io/ermaster2/open-erm-files/), in English and German: step by step, what is taken over, and
  what can be done with the model then (#153) (#194).

### Changed
- The descriptions of the AI tools, which are also the help of `ermaster2-cli`, say when to use which one, what happens to dependent elements and when a call is refused (#212) (#213).

### Fixed
- A check constraint such as `(a > 0) OR (b > 0)` added by an AI or on the command line no longer loses its first and last parenthesis, which made the DDL fail. Renaming or deleting a column
  of a view is refused instead of reporting a success without effect (#212) (#213).
- The help of `ermaster2-cli` no longer shows only "PostgreSQL" for `set-row-security` and `set-policy` (#212) (#213).
- The Linux packages can be installed and removed without a desktop (server, container, CI), then without a menu entry. Before, `apt` left the `.deb` half installed and
  could not remove it, and `dnf` could not remove the `.rpm`. The `.rpm` now also brings the system libraries that drawing needs (#207) (#211).
- Without the graphics libraries of the system, `show_diagram`, `export_image` and `auto_arrange` say what is missing, for an AI and on the command line, instead of
  "Internal error" or a stack trace (#207) (#211).
- The PostgreSQL export creates the extensions `pg_trgm`, `btree_gist` and `btree_gin` when an index or an exclusion constraint needs
  them; before, the script failed in an empty database (#175) (#180).
- The import from an SQL file no longer drops row-level security without a word: the import notes name the tables with
  row-level security and their policies. The import from a PostgreSQL database names the tables
  with row-level security and their policies (#176) (#179).
- The import of a SQL Server script no longer loses a table that follows a `GRANT`, `DENY` or `REVOKE` without `;` or `GO`
  (#176) (#179).
- The import from an SQL file reads routines with another `DELIMITER` (MySQL, MariaDB) to their end, also without `BEGIN` and with a comment behind the delimiter, packages
  of MariaDB, strings `q'[…]'` (Oracle), and takes an event trigger of PostgreSQL for a trigger. A parameter or column named `begin` no longer swallows the rest of the script,
  and its notes no longer show passwords (#177) (#182).
- The export for MySQL and MariaDB writes the comment of a generated column behind its expression; before, the database refused the script (#200) (#205).
- Changes in large models with many views are faster: 100 changes with 1000 tables and 250 views took 0.4 seconds, now about 0.1 (#191) (#192).
- Saving for another database no longer fails when a default value is a text of several thousand characters (#216) (#217).

## [1.2.1] – 2026-12-24

### Security
- Importing a crafted H2 database file could run code or write files, although the file was opened read-only. Active content in
  such a file is now switched off (#169) (#171).
- The names of SQLite and H2 files can no longer add options to the connection; the MySQL and MariaDB import never sends local files to the
  server; a line break in an Oracle schema name no longer ends the comment that lists it in the export (#169) (#171).

### Changed
- The import from H2 uses H2 2.6 as its driver, so it reads files of the current H2 version; files written by H2 2.3 and
  later are read as before. Tested against H2 2.3 and 2.6 (#161) (#163).

### Fixed
- The keys of the diagram (tools, Esc, Del, arrow keys …) go on working after a click on the palette, a category tab, the
  status bar or a command of the properties panel; before, they needed a click into the diagram first (#165) (#166).

## [1.2.0] – 2026-12-23

### Added
- H2 as a database: new models, model check (types, arrays as `integer array`, interval fields, names shared by all
  constraints of a schema), SQL export (schemas, identity, HASH and SPATIAL indexes, NULLS NOT DISTINCT, comments;
  materialized views become normal views, since H2's break database files), saving for and from H2, and `.erm`
  models made for H2. Tested against H2 2.3 and 2.5 (#52) (#54).
- Import from H2: File → Import → H2 database… reads the schema of an H2 database file (read-only, left unchanged) or
  of an H2 server; the SQL file import reads H2 scripts, also the output of H2's `SCRIPT NODATA`. Names H2 stored in
  upper case come back in lower case (#52) (#57).
- Oracle (23ai and newer) as a database: new models, model check (types such as `number`, `varchar2(n char)` and
  `vector`, 128-byte names, constraint and index names per schema, one identity per table, indexes over the columns of
  another key, foreign key types, the empty string as NULL), SQL export (identity, bitmap and function-based indexes,
  deferrable unique constraints, materialized views, comments; schemas are users and are not created; only
  `ON DELETE CASCADE`/`SET NULL`), saving for and from Oracle, and `.erm` models made for Oracle. Tested against Oracle
  Database Free 23.4 and 26ai (#59) (#73).
- Import from Oracle: File → Import → Oracle database… reads the schema of an Oracle database (23ai and newer) from
  the data dictionary, the user's own schema or the ones named; the SQL file import reads Oracle scripts, also what
  `DBMS_METADATA.GET_DDL` and SQL Developer write. Names Oracle stored in upper case come back in lower case. The
  driver dialog names the license of each JDBC driver (#59) (#74).
- SQL Server (2019 and newer) as a database: new models, model check (T-SQL types with `(max)`, `json`/`vector` from
  2025, case-insensitive names, constraint names shared with tables, index names per table, one clustered index and
  one IDENTITY per table, foreign key columns of exactly the parent's type and collation, refused cascade paths, unique
  constraints that admit one NULL), SQL export in `GO` batches (IDENTITY, clustered, filtered and INCLUDE indexes with
  options, comments as extended properties, schemas created when missing), saving for and from SQL Server (filtered
  unique indexes for nullable unique columns, NO ACTION for refused cascades), and `.erm` models made for SQL Server.
  File → Import → SQL Server database… reads the schema from the catalog views, and the SQL file import reads SQL
  Server scripts, also those SQL Server Management Studio generates. Tested against SQL Server 2019 and 2025 (#101) (#106).
- MCP: the AI can export the model: `export_ddl` and `export_image` write the DDL and the diagram (PNG or SVG) to
  files, `generate_ddl` takes the options of the SQL export, and `show_diagram` gives the AI the diagram as an image to
  look at (#75) (#77).
- Japanese as a third user interface language: Settings → Language → 日本語, or the system language; the web viewer
  follows the browser's language. Translated with the help of an AI, a review by a native speaker is welcome (#79) (#86).
- The user interface texts live in one catalog file per language (`core/model/src/commonMain/texts`); the build
  fails when a language lacks a text (#79) (#85).
- Default schema of the diagram for PostgreSQL, H2, Oracle and SQL Server: tables and views without a schema of their own
  are in it, and the SQL export qualifies them with it. An import enters the schema the tables come from; the SQL file
  import reads `SET search_path`, `SET SCHEMA` and `CURRENT_SCHEMA`. The properties panel changes the schema of several or
  all tables at once, the table header shows a schema that differs from the default, and the AI has `set_default_schema`
  (#89) (#139).
- Command line `ermaster2-cli`, a second program in every package: reads and changes `.erm2` files from scripts, CI and AI
  assistants with a shell, with the same operations as the MCP tools (`ermaster2-cli shop.erm2 add-columns orders "note text"`),
  `--dry-run`, help per command and exit codes; `validate-model` fails when the model has errors.
  A tutorial builds a model with it by hand and with an AI (#83) (#141).
- A double click on an `.erm2` file opens it in ERMaster2, on Linux, Windows and macOS; the macOS app has its own icon
  (#5) (#150).

### Changed
- The website https://retsb.github.io/ermaster2/ starts with a page about ERMaster2, in English and German; the web viewer
  moves to `/viewer/`, and old links to it with `?file=` are forwarded (#94) (#152) (#156).
- The user interface is tidier and easier to read (#109) (#149):
  - Colors: key columns, hints and placeholders have enough contrast in light and dark; red means an error, amber a
    warning, each with a drawn icon.
  - Status bar: the numbers of errors and warnings lead to the hints, the zoom level is a menu; Ctrl++ and Ctrl+- zoom.
  - A double click or F2 edits the name of a table, column, category or note right in the diagram. Every tool has a key,
    shown beside its name in the palette.
  - Properties panel: kind and name stay in view, sections without content share one row of buttons, more than two hints
    are folded into one line, and a click on a hint leads into the field. Columns are moved and deleted with icons.
  - Palette and properties panel can be made wider or narrower; their widths and the size of the window are remembered.
  - Dialogs have their buttons at the bottom right, the main action rightmost, and close with Esc. The questions, such as
    the one about unsaved changes, follow the same order.
- Import from Oracle is some seconds faster (#144) (#145).
- Edit → Arrange all automatically, also after an import: no line runs behind a table it does not belong to any more. Tables
  stand closer to those they are connected with, lines cross less, and bendpoints lead a line around tables in its way
  (#143) (#141).
- The options of the SQL export are stored in the model (`.erm2`) instead of per user and database, so the app, the web
  viewer and the AI tools generate the same SQL from a file. Models without stored options start with the defaults; the
  options remembered so far are no longer used (#81) (#140).
- A table without a schema no longer counts as one in `public` (`dbo`): without a default schema, `customer` next to
  `public.customer` is a warning instead of an error, and the export no longer writes `CREATE SCHEMA` for `public` and
  `dbo` (#89) (#139).
- The test corpus is part of the repository (`corpus/`), so CI runs the corpus tests on every system: anonymized
  real-world ERMaster models with their reference DDL, and a showcase model with about every feature (#78) (#110).
- File → Save for another database… translates much more:
  - Types: `money`, `inet`/`inet4`/`inet6`, `cidr`, `macaddr`, `bit`/`varbit`, `tsvector`, range and geometric types
    (PostgreSQL), `year`, `bit`, `enum` (with a check of its values) and `set` (MySQL, MariaDB), geometry between MySQL,
    MariaDB, H2 and SQL Server, and `vector` between PostgreSQL (pgvector), MariaDB, Oracle and SQL Server; the check of
    the result names the version a type needs (`vector` from MariaDB 11.7).
  - Defaults: intervals written as text (`'14 days'`, `'P1Y2M'`) become interval literals for Oracle and H2, array values
    (`'{a,b}'`) become JSON where arrays do, the current time in seconds since 1970, SQL Server's `SYSDATETIMEOFFSET()`,
    a random UUID for a binary column (Oracle's `raw(16)` with `SYS_GUID()`), `FALSE`/`TRUE` of an integer column and
    MySQL bit values; sequence defaults (`nextval`) and interval literals where the column becomes text are dropped.
  - SQL in checks, index expressions and conditions: PostgreSQL casts to text, `= ANY (ARRAY[…])`, regular expressions
    (`~`), `||` and the length function take the target's spelling (checks with regular expressions are dropped for
    SQLite and SQL Server); truth values (`IN (0, 1)` ↔ `IN (FALSE, TRUE)`) and, for Oracle, date literals too.
  - Keys and indexes: a unique hash index becomes a B-tree one for PostgreSQL; a column an index expression uses or,
    within the MySQL family, a key uses gets a type the target can index; `timestamp with time zone` in an Oracle key
    becomes `with local time zone`; intervals of years and months stay so; a nullable unique column a foreign key refers
    to becomes NULLS NOT DISTINCT for SQL Server, and SET DEFAULT without a default becomes NO ACTION there. Dropped with
    a note: SPATIAL indexes over nullable columns for MySQL and MariaDB, and MariaDB's system versioning for MySQL.
  - The model check now reports SPATIAL indexes over nullable columns, `timestamp with time zone` in Oracle keys and
    SQL Server's SET DEFAULT without a default (#107) (#125).

### Fixed
- Windows: saving no longer fails when a virus scanner or the search index has the file open for a moment (#83) (#141).
- MCP over stdio: the server now also ends when its input closes right at the start; it kept running before (#83) (#141).
- One font on every system: the app ships Noto Sans and uses it for the diagram, the image export and its user interface.
  On Windows, the text in tables sat too high and table names were not bold; table widths no longer depend on the system
  (#89) (#139).
- Pasting tables into another model keeps their schema, also one from the default schema (#89) (#139).
- Model check for H2: a warning when a foreign key leads from a table with a schema to one without, which H2 looks for in
  `public` (#89) (#139).
- Large models: creating all missing foreign key indexes took seconds with 500 tables and much longer with more; every
  change was slow in models with more than 200 views; the model check, deleting many tables, the SQLite export and
  drawing a part of a large diagram are faster; the overview lists the first 100 hints of each kind (#111) (#135).
- Creating missing foreign key indexes from the context menu makes one index for foreign keys over the same columns
  instead of two identical ones (#111) (#135).
- Deleting several elements at once no longer leaves foreign key columns behind that only the deleted relationships
  used (#111) (#135).
- Model check for SQLite: two indexes with the same name in capitals are reported (#111) (#135).
- Opening a file of ERFlute, a fork of ERMaster with a format of its own, says so instead of showing an empty model
  (#111) (#137).
- Import of `.erm` models: `NO ACTION` of a relationship stays unset as in the other imports, and so does `RESTRICT` in
  models for Oracle and SQL Server, which do not have it; the model check no longer warns about it (#111) (#137).
- Import of `.erm` models for SQLite: integer types become `integer` instead of `int`, `bigint` …, so SQLite generates the
  values of a primary key again, and a key with autoincrement keeps it (#111) (#137).
- SQL file import, tried on scripts of other projects: long scripts no longer take seconds; SQL Server scripts without `;`
  between the statements, `ADD CONSTRAINT a …, CONSTRAINT b …`, `ALTER COLUMN` with a type, and procedures up to the next
  `GO`; Oracle scripts with SQL*Plus commands (`prompt`, `rem`, `set`), `ADD (…)`, and constants or `CASE` in indexes;
  PostgreSQL tables with `INHERITS` get the inherited columns, and a sequence named as `serial` names it makes the column
  `serial` (also in the database import); MySQL routines with `END IF` and `END CASE`, and dumps that repeat the table's collation at
  every column; a better guess of the database (#111) (#131).
- Import: a primary key whose column order differs from the table's keeps it; the key's columns are placed in that order in
  the table, and the import notes say so. The imports from PostgreSQL, H2, Oracle and SQL Server lost the order
  without a note (#130) (#131).
- SQL file import: changes it does not apply (`ALTER COLUMN …`, `SET SCHEMA`, `ALTER VIEW … AS`/`RENAME`) and comments on
  constraints are reported instead of skipped silently (#111) (#131).
- PostgreSQL export: a table with the option `INHERITS (…)` is created after its parent tables (#111) (#131).
- SQL Server export: a `sysname` or `rowversion` column that may be NULL says so; SQL Server makes it NOT NULL otherwise
  (#111) (#131).
- Import: a collation (`COLLATE`) or place of the NULLs (`NULLS FIRST`/`NULLS LAST`) of an index column that differs from
  the usual one no longer gets lost silently; the import notes name the index (PostgreSQL, H2, SQL files). For SQLite
  scripts, `name COLLATE NOCASE` stays as an index expression (#118) (#129).
- Saving for another database: column names in check constraints, free-text constraints and index expressions are
  written the way the target's export writes them, so that `"year" BETWEEN …` no longer becomes a string comparison
  in MySQL or names a missing column in Oracle; a column in an H2 hash or Oracle bitmap index gets a type the index can
  hold, and so does a column an Oracle check compares (not `clob`); an interval literal as default (`'14 days'`) is
  dropped, since every database writes intervals differently; for MySQL, MariaDB and Oracle a unique constraint over
  one column becomes a unique column, as they read it back; H2: `timestamp(0) with time zone` instead of the invalid
  `timestamp with time zone(0)` (#78) (#110).
- H2 export: a foreign key from a table in a schema to a table in the default one names the parent with its schema,
  since H2 looks for it in the child's schema otherwise (#78) (#110).
- Oracle export: a foreign key into a table of another schema (user) is preceded by `GRANT REFERENCES`, without which
  Oracle reports the parent as missing (#78) (#110).
- Japanese names and lower-case umlauts no longer trigger the warning "name needs quotes in SQL", and the SQL export
  writes them without quotes, as every supported database takes them so; the SQL file import reads H2's Unicode
  escapes (`U&"…"`) in its `SCRIPT` output (#87) (#90).
- Japanese user interface after a review: clearer wording in about 50 texts (align menu, hints, import messages,
  context menu), no more English pieces in model check findings, search results, the conversion report and the
  generated SQL (“View …”, “Index …”, `/* Views */`, `/* Schemas */`); “Insert tables from a spreadsheet” understands
  the Japanese headings of a table definition sheet and ○/× (#79) (#88).
- Japanese (and other) characters that the diagram font lacks are drawn with a matching font of the system instead of
  as boxes, and measured correctly, in the editor and in the PNG and SVG export; the web viewer loads Noto Sans JP for
  models with Japanese text. Notes wrap text without spaces between characters, without putting closing punctuation
  at the start of a line (#79) (#84).

## [1.1.0] – 2026-12-18

### Added
- AI interface (MCP): an optional server inside the app (Settings → AI interface (MCP), local only, with a token)
  lets an AI such as Claude Code read and change the open model by name: tables, columns, relationships, indexes,
  notes, categories, model check and DDL. Its changes are highlighted, form one undo step and can be kept or
  discarded (#3).
- AI interface (MCP): more tools for views, unique and check constraints, deleting indexes, positions and automatic
  arrangement, and for taking over tables, indexes and foreign keys from SQL DDL into the open model (#37).
- AI without the running app: the installed program started with `--mcp-stdio` serves the same tools over stdio and
  works on `.erm2` files, saving every change at once; an app with the same file open shows the changes highlighted
  (#38).
- The AI interface dialog shows the ready command that registers the stdio MCP server of the installed program in
  Claude Code (#41).
- File → Save for another database: saves a copy of the model as a new `.erm2` for SQLite, MySQL, MariaDB or
  PostgreSQL. Types, key generation and names are translated; a report lists what changed, what was removed and which
  SQL to check, and where several types make sense (e.g. `longtext` or `text`) you choose once per rule (#48).
- AI interface (MCP): the tool `convert_model` saves a copy of the model for another database, with the same report
  and choices, as a new `.erm2` file; a dry run only reports (#49).
- Model check: names of foreign keys and check constraints that the database keeps unique per database (MySQL,
  MariaDB) or per table together with the other constraints (PostgreSQL, MariaDB), and overlong constraint names.
  Saving for another database shortens and renames them as needed, keeps the types between MySQL and MariaDB, keeps
  unsigned keys integers and the precision of times and decimals; `docs/conversion.md` sums up what the conversion
  does per target database (#50).

### Changed
- A further foreign key column to the same parent table numbers the role instead of the column: `project2_id`,
  `parent2_id` instead of `project_id1`, one number for all columns of a relationship (#32).

### Fixed
- Saving an `.erm2` file keeps its permissions; a new file gets the usual ones instead of being readable by its owner
  only (#43).
- Importing an SQL file with a SQLite schema (such as the output of `sqlite3 .schema`) no longer takes SQLite's own
  table `sqlite_sequence` into the model (#47).

## [1.0.0] – 2026-12-18

First public release.

### Models and files
- Own file format `.erm2` (JSON), checked and repaired on loading.
- Opens ERMaster models (`.erm`): tables, views, columns, keys, indexes, relationships with bendpoints, notes,
  note connections and categories.
- Reads the schema of PostgreSQL, MySQL, MariaDB and SQLite databases and of SQL scripts (DDL, `mysqldump`); JDBC
  drivers are downloaded on demand with a pinned checksum, or loaded from a local jar.
- Notices when the open `.erm2` is changed outside (by hand, by git or by an AI tool), shows what changed and adopts it
  as one undo step.

### Editing
- Palette, canvas and a properties panel instead of modal dialogs; undo/redo for every change.
- Tables, views and materialized views, 1:N relationships, self relationships, relationships over existing columns,
  N:M relationships with a junction table, notes, note connections and categories with their own tabs.
- Indexes with expressions, operator classes, methods, INCLUDE and WHERE; unique, check and free-text constraints;
  pgvector types and indexes for PostgreSQL.
- Model check per database with hints in the panel, type completion, search, alignment, orthogonal lines, copy and
  paste between models, tables and columns from a spreadsheet.

### Output
- DDL for PostgreSQL, MySQL, MariaDB and SQLite with options; each dialect is tested against the real database.
- Images as PNG and SVG.
- Read-only web viewer (Kotlin/Wasm) for `.erm2` files.

### Application
- German and English user interface, light and dark appearance.
- Packages for Linux (`.deb`, `.rpm`), Windows (`.msi`, `.exe`) and macOS (`.dmg`); user manual in German and
  English; About dialog with license and third-party notices.
