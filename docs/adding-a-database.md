# Adding a database

Checklist of every place a new database (e.g. MySQL) touches. Database knowledge that is data belongs in the
configuration file, not in code; code asks `DialectConfig.of(diagram.database)`. Written after PostgreSQL and SQLite,
tried out and extended with MySQL, MariaDB and H2; extend it with whatever the next database teaches.

**A variant of a supported database** (MariaDB of MySQL) gets its own `Database` entry and configuration file, but
`"family"` names the database whose code it shares (generator, importer, `DdlImporter` mode, `ViewColumns`). Code asks
`config.family`, not the `Database` entry; the differences go into the configuration as data (MariaDB:
`expressionIndexes`, `longTypeIndexes`, no `expressionDefaultOnly`), only catalog details branch in the importer.
The database test becomes an abstract base class with one subclass per member (`MysqlFamilyDatabaseTest`).

## 1. Model and file format

- [ ] `core/model` `Model.kt`: new entry in `enum class Database` (`id` = file name of the configuration).
- [ ] New model fields only for properties the model cannot express yet (SQLite needed `Table.strict`,
      `Table.withoutRowid`, `Identity.AUTOINCREMENT`). Add them as the **last** constructor parameters with a default.
- [ ] `core/format` `NativeFormat.kt`: transfer classes for new fields; `docs/erm2.schema.json` (`database` enum, new
      fields); `docs/format.md`. A new database alone does not change `FORMAT_VERSION`.

## 2. Configuration

- [ ] `core/dialect/src/commonMain/dialects/<id>.json`, valid against `dialect.schema.json` (checked by `DialectConfigTest`):
  - identifiers: quoting, maximum length, case sensitivity, reserved words
  - types: built-in types and aliases, type classes for completion, affinity rules if types are free, key generation
    (`identityTypes`, `keyGeneration`), new table (`newTable`)
  - features: schemas, comments, collation, index methods, partial/expression indexes, referential actions,
    deferrable constraints, materialized views …
  - export: offered options with hints, `examples` (placeholders), `keywords` for highlighting
- [ ] `types.portable`: the database's types in neutral kinds (`PortableKind`), used to save a model for another database.
  `from`: every built-in type → its kind, or listed in `withoutEquivalent`; `to`: a type for every kind, with
  `withoutArguments` where a length is required and `loss` where the type keeps less (time zone, stored as text …);
  `widerWith` for suffix words such as `unsigned`; `from` entries can carry a `loss` too (PostgreSQL `timetz` → `time`).
  `alternatives` on a `to` entry are the other types the user can pick in the conversion (with `size` such as `16 MB`
  and `loss`); `expressions` lists the spellings of standard defaults (`currentTimestamp` …), the first one is written.
  Where the type alone keeps less than the source without modifier, give `withoutArguments` (MySQL: `datetime(6)`,
  `decimal(65,30)`) and, if it still loses something, `withoutArgumentsLoss`. The default choice loses nothing.
  `PortableTypesTest` checks completeness and validity; add the new database's pairs to its examples, and a direction
  to `DatabaseConversionTest` (`core/edit`).
- [ ] Names of constraints: `identifiers.foreignKeyNamesPerDatabase`, `checkNamesPerDatabase`, `constraintNamesPerTable`,
  `checkNamesApartFromConstraints`, `keyNamesPerSchema` (which names must differ where); the model check and the
  conversion follow them. Probe the server: the same foreign key or check name in two tables; a check, a unique
  constraint and a foreign key with one name in one table; a unique constraint named like a table (see the MySQL family
  database test, "names of constraints").
- [ ] `identifiers.internalPrefix` if the database keeps its own tables among the user's (SQLite `sqlite_`); the imports skip them.
- [ ] New settings in the JSON need fields in `DialectConfig.kt` and in `dialect.schema.json`.
- [ ] **Reserved words are checked against the real database** (see `SqliteDatabaseTest`: every keyword is tried as a
      plain name); do not copy lists from documentation unchecked. If the database lists its keywords itself (MySQL:
      `information_schema.KEYWORDS`), take the union over the tested versions and still try each one: MySQL's
      `PREPARE s FROM 'CREATE TABLE …'` parses without running and reports syntax errors.
- [ ] Type rules that MySQL brought in and other databases may need too (all in `types`): `onlyBuiltIn` (no own types),
      `suffixes` (`unsigned`, `CHARACTER SET` …; `significant` ones must match for foreign keys), `lengthRequired`
      (`varchar`), `noArguments` (types that refuse `(n)`, e.g. `date`, `json`), `stringArguments` (`enum('a','b')`),
      `notInKeys` (`text`/`blob` need a prefix length in keys). Check every built-in type against the server: does it
      take `(5)`, may it stand in a key, does it take AUTO_INCREMENT/identity.
- [ ] Features MySQL added: `identifiers.maxChars` (refused) next to `maxBytes` (truncated), `strings.backslashEscapes`
      (literals double `\`), `autoIncrementKeyword`, `keyGenerationStartsKey`, `indexNamesPerTable`, `namedPrimaryKey`,
      `foreignKeyIndexes` (the database indexes FKs itself: no missing-index hints). MariaDB added
      `expressionIndexes`, `longTypeIndexes`, `checksExcludeForeignKeyActions` and `types.expressionDefaultOnly`.
- [ ] Index methods: `indexMethods.rules` says per method what an index can do (UNIQUE, several elements, INCLUDE, DESC),
      which storage parameters (`WITH`) it knows with their ranges, and, for methods tied to types (pgvector), the
      column types, dimension limits and operator classes. Query the database for the method properties
      (`pg_indexam_has_property`) and try each option range at both ends (see `PostgresDatabaseTest`).
- [ ] Extensions (`extensions`): types and index methods a database gets from an extension count as known; the export
      creates the extensions a model uses. `types.argumentRanges` limits a single numeric modifier (`vector(1..16000)`).
- [ ] Check the combinations, not only single features: MySQL and MariaDB refuse a CHECK constraint on a column that a
      foreign key changes itself (ON UPDATE CASCADE/SET NULL, ON DELETE SET NULL).
- [ ] `KEYWORDS`-like catalog tables may list operators (MariaDB: `<=>`, `&&`) and lack a "reserved" column: try every
      word in two positions (table name, column name) with `PREPARE`.
- [ ] H2 added `identifiers.constraintNamesPerSchema` (constraint names unique per schema, not per table),
      `indexNamesApartFromTables` (index and table names share one name space), `types.arraySuffix` (arrays written
      `type array`) and `types.freeArguments` (types whose arguments are not checked, e.g. `geometry(point,4326)`).
- [ ] Try every feature in a **database file that is closed and opened again**, not only in a database in memory:
      H2's materialized views run, but H2 2.3/2.4 cannot open the file afterwards and 2.5 loses them. Such a feature
      stays off in the configuration even though `CREATE` succeeds.
- [ ] Try every referential action for real: MySQL accepts `SET DEFAULT` but does not apply it, so it is left out of
      `referentialActions`.

## 3. Model check and view columns

- [ ] `core/dialect` `ModelCheck.kt`: rules that are not data (e.g. SQLite: AUTOINCREMENT only on the single INTEGER
      primary key, STRICT types). What the database lacks is reported by the generic `unsupported()` warnings driven
      by the features of the configuration.
- [ ] `core/dialect` jvmMain `ViewColumns.kt`: naming of unnamed expressions (MySQL: the expression text) and which
      result types can be derived (branches on `d.database`).
- [ ] A Docker-free unit test of the new rules (`MysqlModelCheckTest`): the database test does not run in CI on
      Windows and macOS.

## 4. DDL generation

- [ ] New module `dialect/<id>` (Kotlin Multiplatform, like `dialect/sqlite`): `<Name>DdlGenerator` and
      `object <Name>Dialect : Dialect`; add it to `settings.gradle.kts`.
- [ ] `dialect/all` `Dialects.kt`: map the new `Database` entry; api dependency in its build file.
- [ ] Tests in `dialect/<id>/src/jvmTest`: generator samples, and a database test that **runs the DDL in the real
      database** (Testcontainers like PostgreSQL, or in-process like SQLite) and checks what the database stores.
      Run the script twice (with "drop tables") so the drop section is tested too. Test the oldest and the newest
      supported version (MySQL 8.4 LTS and 9.7): they differ (MySQL 9.7 does not check a foreign key whose supporting
      composite index holds a NULL in a later column; 8.4 does). For an in-process database load the oldest version
      from a class loader of its own (H2: `libs.h2.oldest`, see `H2DatabaseTest`).
- [ ] Order of the drop section: H2 refuses `DROP … IF EXISTS` in a schema that does not exist, so its export creates
      the schemas first. Run the script on an empty database too, not only twice.
- [ ] When the test JDBC driver is not the database vendor's (MariaDB connector for MySQL), Testcontainers'
      database modules do not fit: use a `GenericContainer` with a log wait strategy and connect with the driver yourself.
- [ ] Corpus test: all models of `testdata/` switched to the new database must have no model check errors and must run.
- [ ] Generated scripts to `dialect/<id>/build/test-output/sql/`.

## 5. Import

- [ ] `core/erm-import` `ErmImporter.readDatabase()`: map the ERMaster name of the database (`<settings><database>`).
      Types: add the database's column of `legacy/sqltypes.csv` to `ErmSqlTypes` and read database-specific fields
      (MySQL: `auto_increment`, `unsigned`, `zerofill`, `table_properties` with engine and character set).
- [ ] Optional: schema import from the database in `core/db-import`, with a round trip test export → database → import.
- [ ] SQL file import (`DdlImporter`): add the database's `ddlMarkers` to the configuration (words that preselect it)
  and `identifiers.unquotedCase` if it folds unquoted names; extend the parser for syntax the generator writes and
  add a round trip test export → DDL import → export (same script) and, if the database has a dump tool, its output
  against the database import (see `PostgresDdlImportTest`, `PostgresDatabaseTest`, `SqliteDatabaseTest`).
  mysqldump writes executable comments (`/*!50001 … */`), keys inside `CREATE TABLE`, `DELIMITER` around triggers and
  every view twice (a placeholder, then `DROP VIEW` and the real one): the parser handles `DROP` generically.
- [ ] Catalog quirks of a variant differ in details, so probe the real servers before writing code. MariaDB writes
  `COLUMN_DEFAULT` as SQL text (`'x'`, `NULL` as text for nullable columns), integer display widths (`int(11)`),
  `json` as `longtext` with a column-level `json_valid` check, generated FK names `1`, `2` (11.x and later) and check
  names `CONSTRAINT_1`, a missing FK action as `RESTRICT`; its 10.11 Docker image has no TLS (the driver needs
  `sslMode=disable` there).
- [ ] Databases that fold unquoted names to **upper case** (H2, later Oracle): fold catalog names back to lower case
  where the lower-case form is a plain, unreserved name (`H2Importer.modelName`), also inside SQL text (view queries,
  checks, defaults), so that the export gives the same names again. A name created in lower case with quotes cannot
  come back that way: warn about it. The `DdlImporter` reads quoted and unquoted names through the same rule.
- [ ] A file database: open it **read-only** and check that the file stays byte-identical, also while another process
  has it open, and that a missing file is not created (H2: `ACCESS_MODE_DATA=r;IFEXISTS=TRUE`, see `H2ImporterTest`).
  Where the driver is the database itself, a newer driver may read older files and servers (H2 2.5 reads 2.3).
- [ ] Dump formats differ from the export: H2's `SCRIPT NODATA` writes `CREATE CACHED TABLE`, comments inside
  `CREATE`, `NOCHECK`, `U&'…'` strings and the long standard type names. `ddlMarkers` are matched case-insensitively;
  a marker that needs case (H2's upper-case quoted names) switches it on with `(?-i)`.
- [ ] Catalog quirks: MySQL's `information_schema` escapes `COLUMN_DEFAULT` of expressions, `CHECK_CLAUSE`,
  `GENERATION_EXPRESSION` and index expressions a second time (`_utf8mb4\'x\'`), adds charset introducers and backticks,
  and generates names (`<table>_ibfk_N`, `<table>_chk_N`, the index for a FK) that should stay empty in the model.
- [ ] JDBC driver: the app ships none. Add an entry to `JdbcDriver` (Maven coordinates, version, SHA-256 of the jar on
  Maven Central, driver class, approximate size); the app downloads it on the first import and keeps it only until it
  ends, or the user picks a local jar. The driver itself goes in as `testImplementation` only; `JdbcDriversTest` checks
  that version and checksum match the test dependency. The importer takes a `java.sql.Driver` and calls
  `driver.connect(url, properties)`, never `DriverManager` (the driver lives in a class loader of its own).
  The jar has to work alone (no runtime dependencies other than optional ones). Check the connection options against
  the server's defaults: MariaDB Connector/J 4 refuses MySQL's `caching_sha2_password` with the self-signed certificate
  unless `sslMode=trust`.
- [ ] **License of the driver**: the app only downloads it on request and does not redistribute it, but check anyway
  that the user may use it freely and that it is on Maven Central. PostgreSQL (BSD-2) and sqlite-jdbc (Apache 2.0) are
  unproblematic; MySQL Connector/J is GPL with the FOSS exception (prefer the MariaDB connector, LGPL, which also speaks
  to MySQL), the Oracle driver has its own license terms (Oracle Free Use Terms; offer the download, but mention the
  terms in the dialog), Microsoft's mssql-jdbc is MIT. If a driver may not be fetched automatically, offer only
  "Local jar file".

## 6. UI

- [ ] `app` `NewModelDialog.kt`: description of the database in the choice.
- [ ] `app` `AppSettings.kt`: export options are stored per database automatically (`sql-export/<id>`).
- [ ] Server databases: add the database to `SERVER_IMPORTS` in `ServerImportDialog.kt` (driver, default port, read
      function); the menu item and the stored connection (`<id>-import`) follow from it. The schema field shows only
      with `features.schemas`.
- [ ] Panels show fields depending on the configuration; check `PropertiesPanel.kt` and `TableItems.kt` for anything new.
- [ ] UI tests (`DatabaseUiTest`): new model, panel, export dialog of the database.
- [ ] Web viewer (`web`): uses `Dialects.of`; check `DetailsPanel.kt` for new model fields and keywords
      (`autoIncrementKeyword`).
- [ ] Dialog sizes: one more database makes the database choice (new model, SQL import) taller.

## 7. Documentation and project

- [ ] `docs/manual.md` (German): section "Datenbank", export options table, model check tables; screenshots from the UI tests.
- [ ] `docs/conversion.md` and `docs/conversion.en.md`: a column for the new database in every table.
- [ ] `README.md` (modules, status), `CLAUDE.md` (module table, build and test notes), `docs/decisions.md` (known limitations of the database).
- [ ] GitHub project item to Done.
