# Adding a database

Checklist of every place a new database (e.g. MySQL) touches. Database knowledge that is data belongs in the
configuration file, not in code; code asks `DialectConfig.of(diagram.database)`. Written after PostgreSQL and SQLite,
tried out and extended with MySQL, MariaDB, H2 and Oracle; extend it with whatever the next database teaches.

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
    (`identityTypes`, `keyGeneration`), new table (`newTable`), type of a new column (`newColumn`)
  - features: schemas, comments, collation, index methods, partial/expression indexes, referential actions,
    deferrable constraints, materialized views …
  - export: offered options with hints, `examples` (placeholders), `keywords` for highlighting (the fields with SQL add the reserved words and usual SQL)
- [ ] `types.portable`: the database's types in neutral kinds (`PortableKind`), used to save a model for another database.
  `from`: every built-in type → its kind, or listed in `withoutEquivalent`; `to`: a type for every kind, with
  `withoutArguments` where a length is required and `loss` where the type keeps less (time zone, stored as text …);
  `widerWith` for suffix words such as `unsigned`; `from` entries can carry a `loss` too (PostgreSQL `timetz` → `time`).
  `alternatives` on a `to` entry are the other types the user can pick in the conversion (with `size` such as `16 MB`
  and `loss`); `expressions` lists the spellings of standard defaults (`currentTimestamp`, `currentTimestampTz`,
  `randomUuid`, `randomUuidBytes` (a random UUID as 16 bytes), `epochSeconds` …), the first one is written; give every
  one the database can spell, a missing one makes the conversion drop the default (#107).
  A `from` entry can give the `arguments` a type without modifier means (`money` → decimal `(19, 2)`) or take the
  length from the listed `values` (`enum`, `set`); the kinds `inet`, `geometry` and `vector` need a target too.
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
      `notNullByDefault` (SQL Server `sysname`: NOT NULL unless the script says NULL), `notInKeys` (`text`/`blob` need a prefix length in keys), `notInUniqueKeys` (a type allowed in indexes but not in
      primary or unique keys, with the type used there instead: Oracle `timestamp with time zone`). Check every built-in type against the server: does it
      take `(5)`, may it stand in a key, does it take AUTO_INCREMENT/identity.
- [ ] Features MySQL added: `identifiers.maxChars` (refused) next to `maxBytes` (truncated), `strings.backslashEscapes`
      (literals double `\`), `autoIncrementKeyword`, `keyGenerationStartsKey`, `indexNamesPerTable`, `namedPrimaryKey`,
      `foreignKeyIndexes` (the database indexes FKs itself: no missing-index hints). MariaDB added
      `expressionIndexes`, `longTypeIndexes`, `checksExcludeForeignKeyActions` and `types.expressionDefaultOnly`.
- [ ] SQL the conversion rewrites for the database (#107): the section `sql` (how it writes the length in characters,
      a regular expression match, joined texts; which source spellings it has: `::` casts, `= ANY (ARRAY[…])`, array
      literals, defaults that mean nothing elsewhere), `strings.typedDateLiterals` (a date compared with a string
      needs `DATE '…'`, Oracle), `types.portable.booleans` (how truth values are written, SQL Server `1`, `0`), and
      `ownTableOptions` for table options only this database of its family knows (MariaDB `WITH SYSTEM VERSIONING`).
- [ ] Index methods: `indexMethods.rules` says per method what an index can do (UNIQUE, several elements, INCLUDE, DESC, NOT NULL columns only),
      which storage parameters (`WITH`) it knows with their ranges, and, for methods tied to types (pgvector), the
      column types, dimension limits and operator classes. Query the database for the method properties
      (`pg_indexam_has_property`) and try each option range at both ends (see `PostgresDatabaseTest`).
- [ ] Extensions (`extensions`): types, index methods and operator classes a database gets from an extension count as known; the export
      creates the extensions a model uses, and those it lists (`Diagram.extensions`; without this section the choice does not appear; `suggestedExtensions` are offered there). `types.argumentRanges` limits a single numeric modifier (`vector(1..16000)`).
- [ ] `statements` in the configuration: how statements begin, for the check of own SQL (`PublicScriptsTest` tries it with real scripts); how to split a script into statements: `SqlText`
- [ ] Own SQL (`OwnSql`, #177): what the database's command line client needs around a routine (`/`, `DELIMITER`, `GO`), and the calls of `ownSql(…)`
      at the three positions of the generator; run a script with a function, a type and a trigger through the real client.
- [ ] Own SQL from the SQL file import (`ScriptObjects`, `DdlImporter`): the kinds of objects, where a routine ends, passwords and owners; `OwnSqlScripts` gives the scripts to run in a
      database test (import, export, real client, dump, import again), also the showcase, which holds a routine, a trigger and grants if the database has them.
- [ ] Row-level security (`rowSecurity`) and views with the rights of the caller (`securityInvokerViews`), if the database has them as PostgreSQL does: generator, both imports, a test that a role sees only its rows.
- [ ] Check the combinations, not only single features: MySQL and MariaDB refuse a CHECK constraint on a column that a
      foreign key changes itself (ON UPDATE CASCADE/SET NULL, ON DELETE SET NULL).
- [ ] `KEYWORDS`-like catalog tables may list operators (MariaDB: `<=>`, `&&`) and lack a "reserved" column: try every
      word in two positions (table name, column name) with `PREPARE`.
- [ ] H2 added `identifiers.constraintNamesPerSchema` (constraint names unique per schema, not per table),
      `indexNamesApartFromTables` (index and table names share one name space), `types.arraySuffix` (arrays written
      `type array`) and `types.freeArguments` (types whose arguments are not checked, e.g. `geometry(point,4326)`).
- [ ] Try every feature in a **database file that is closed and opened again**, not only in a database in memory:
      H2's materialized views run, but H2 2.3/2.4 cannot open the file afterwards and 2.5 and later lose them. Such a feature
      stays off in the configuration even though `CREATE` succeeds.
- [ ] Try every referential action for real: MySQL accepts `SET DEFAULT` but does not apply it, so it is left out of
      `referentialActions`.
- [ ] Oracle added `identifiers.maxBytesRefused` (a name too long in bytes is refused, not truncated) and
      `keyNamesAreIndexNames` (a key or unique constraint creates an index of its name, so it shares the index name
      space), `types.lengthUnits` (`varchar2(20 char)`/`(20 byte)`), `types.portable.decimalIntegers` (integers are
      `number(p)`), and in `features` `singleKeyGeneration` (one identity per table), `sameColumnIndexes: false` (no
      second index or key over the same columns), `foreignKeyTypesMatch` (column types of a foreign key match),
      `emptyStringIsNull` (`''` is NULL: a NOT NULL column cannot default to it) and `updateActions` (Oracle knows
      no ON UPDATE action).
- [ ] SQL Server added `identifiers.constraintNamesAmongTables` (constraint names share the schema's names with tables
      and views), `strings.nationalPrefix` (`N'…'` for text beyond ASCII), in `types` `wordArguments` (`varchar(max)`),
      `defaultArguments` (`varchar` = `varchar(1)`, `decimal` = `decimal(18,0)`: what a type without arguments means,
      for comparing types), `minimumVersions` (`json` and `vector` from 2025: a warning) and `portable.booleans` (no
      TRUE/FALSE literal: `1`/`0`), in `features` `foreignKeyTypesIdentical` (a foreign key column needs exactly the
      parent's type, length and collation), `uniqueNullsEqual` (a unique constraint admits one NULL) and
      `singleCascadePaths` (no CASCADE/SET NULL on a self reference, in a cycle or on a second path to a table), for H2 `parentInChildSchema` (a parent without a schema is looked for in the child's), and
      `perTable` in the index method rules (one clustered index per table). `notInKeys` may name a spelled type
      (`varchar(max)`).
- [ ] Start from what the database stores, not from its documentation: probe every feature in a container **as a
      normal user**, not as the administrator (Oracle's SYSTEM tablespace refuses `vector` columns), and read it back
      from the catalog before writing the importer.

## 3. Model check and view columns

- [ ] `core/dialect` `ModelCheck.kt`: rules that are not data (e.g. SQLite: AUTOINCREMENT only on the single INTEGER
      primary key, STRICT types). What the database lacks is reported by the generic `unsupported()` warnings driven
      by the features of the configuration.
- [ ] `core/dialect` jvmMain `ViewColumns.jvm.kt`: naming of unnamed expressions (MySQL: the expression text) and which
      result types can be derived (branches on `d.database`).
- [ ] A Docker-free unit test of the new rules (`MysqlModelCheckTest`): `build` runs no
      containers, only the task `databaseTest` does (#144).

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
- [ ] With containers: the module in `containerModules` (root `build.gradle.kts`), the test class named `*DatabaseTest`,
      its images through `DatabaseVersions.of(…)`, and the database in `.github/affected.sh` (`all` and its files).
- [ ] Compare model and database with the shared `StoredModel` (`core/erm-import` test fixtures, #112): one line per
      element; `assertKeeps(model, readBack)` and `assertKeeps(readBack, fromDump)`. Give it only what the new database
      does differently: the type as the importer reads it (`typeOf`), how it writes expressions (`sql`, `check`;
      SQL Server rewrites `BETWEEN` and `IN`), the referential actions it treats alike, and what it does not keep
      (`false`/`null`: not compared, e.g. constraint names, collations, index options). Start with the defaults and
      switch a detail off only when the database really loses it, with a comment why.
- [ ] A heavy server image (Oracle: about 2.5 GB memory per container, slow DDL): run the corpus in one container
      per version with one user per model, as the administrator with `ALTER SESSION SET CURRENT_SCHEMA`, rather than a
      container per model; on the newest version only, when the oldest adds nothing the feature tests do not check.
- [ ] Keep the database test fast: run the versions at the same time and, where every model has a database or user of
      its own, the corpus models too (`.claude/rules/database-tests.md`, "Parallel runs"); put the server's data in a
      tmpfs and turn off what makes it durable (MySQL: binary log, doublewrite, flush at commit). Measure where the
      time goes before guessing.
- [ ] Scripts in batches (SQL Server: `GO` lines, `CREATE VIEW` must start a batch): the database test splits the
      script the way the client does and runs each batch as one statement, reading every result so that an error in a
      later statement of a batch is not lost. A drop section that has to remove foreign keys of other tables first can
      build the statements from the catalog (`sys.foreign_keys`) and run them dynamically.
- [ ] Order of the drop section: H2 refuses `DROP … IF EXISTS` in a schema that does not exist, so its export creates
      the schemas first. Run the script on an empty database too, not only twice.
- [ ] When the test JDBC driver is not the database vendor's (MariaDB connector for MySQL), Testcontainers'
      database modules do not fit: use a `GenericContainer` with a log wait strategy and connect with the driver yourself.
- [ ] Corpus test: all models of `corpus/` saved for the new database (`TestCorpus.loadFor`) must have no model check
      errors and must run.
- [ ] Showcase (#111): `corpus/showcase/<id>.sql`, hand-written DDL with about every feature of the new database,
      and `<id>.erm2`, its import plus layout, a note and a category (`corpus/README.md`); a `<Name>ShowcaseTest`
      checks that importing the DDL gives the model. The database tests of every dialect then run it, natively here
      and converted everywhere else: gaps of the conversion go to `corpus/known-differences-conversion.tsv` and #107.
- [ ] Generated scripts to `dialect/<id>/build/test-output/sql/`.

- [ ] Migration script between two versions of a model (`MigrationGenerator`, #199): `<Name>Migration`, registered in `Dialects.migration`; extend `StepMigration`
      (`core/edit`; example: `H2Migration`, tested with `MigrationSamples` and `MigrationCheck`) unless the database changes tables in another way, as `MysqlMigration` and `PostgresMigration`. Probe first: is DDL transactional, what blocks renaming or changing a column (checks, generated columns, indexes, foreign keys, views), which names does
      the server give. The database test compares with a new schema, single hard cases and random changes of the corpus.

## 5. Import

- [ ] `core/erm-import` `ErmImporter.readDatabase()`: map the ERMaster name of the database (`<settings><database>`).
      Types: add the database's column of `legacy/sqltypes.csv` to `ErmSqlTypes` and read database-specific fields
      (MySQL: `auto_increment`, `unsigned`, `zerofill`, `table_properties` with engine and character set).
- [ ] Optional: schema import from the database in `core/db-import`, with a round trip test export → database → import.
- [ ] SQL file import (`DdlImporter`): add the database's `ddlMarkers` to the configuration (words that preselect it)
  and `identifiers.unquotedCase` if it folds unquoted names; extend the parser for syntax the generator writes and
  add a round trip test export → DDL import → export (same script) and, if the database has a dump tool, its output
  against the database import (see `PostgresDdlImportTest`, `PostgresDatabaseTest`, `SqliteDatabaseTest`).
  Add the query that reads a schema for the website (`site/queries/<id>.sql`, run by `SchemaQuery` in the database test, with its line in `.github/affected.sh`), and the database
  to both lists and the hints below the text field on both pages.
  mysqldump writes executable comments (`/*!50001 … */`), keys inside `CREATE TABLE`, `DELIMITER` around triggers and
  every view twice (a placeholder, then `DROP VIEW` and the real one): the parser handles `DROP` generically.
- [ ] Catalog quirks of a variant differ in details, so probe the real servers before writing code. MariaDB writes
  `COLUMN_DEFAULT` as SQL text (`'x'`, `NULL` as text for nullable columns), integer display widths (`int(11)`),
  `json` as `longtext` with a column-level `json_valid` check, generated FK names `1`, `2` (11.x and later) and check
  names `CONSTRAINT_1`, a missing FK action as `RESTRICT`; its 10.11 Docker image has no TLS (the driver needs
  `sslMode=disable` there).
- [ ] Databases that fold unquoted names to **upper case** (H2, Oracle): fold catalog names back to lower case
  where the lower-case form is a plain, unreserved name (`UpperCaseNames`), also inside SQL text (view queries,
  checks, defaults), so that the export gives the same names again. A name created in lower case with quotes cannot
  come back that way: warn about it. The `DdlImporter` reads quoted and unquoted names through the same rule.
- [ ] Names beyond ASCII: probe whether the database takes Japanese names and umlauts unquoted and how it folds them
  (H2 turns `ß` into `SS`, Oracle keeps it; both refuse `・`). `Naming.isPlain` counts letters beyond ASCII as plain,
  for upper-case folding only those that come back unchanged; add the database to the round trip test with
  `japaneseNames()` in its database test. Dumps may write such names as SQL Unicode escapes (`U&"\9867\5ba2"`, H2),
  which `SqlTokens` reads.
- [ ] A file database: open it **read-only** and check that the file stays byte-identical, also while another process
  has it open, and that a missing file is not created (H2: `ACCESS_MODE_DATA=r;IFEXISTS=TRUE`, see `H2ImporterTest`).
  Where the driver is the database itself, a newer driver may read older files and servers (H2 2.6 reads 2.3).
- [ ] Dump formats differ from the export: H2's `SCRIPT NODATA` writes `CREATE CACHED TABLE`, comments inside
  `CREATE`, `NOCHECK`, `U&'…'` strings and the long standard type names. `ddlMarkers` are matched case-insensitively;
  a marker that needs case (H2's upper-case quoted names) switches it on with `(?-i)`.
- [ ] The catalog may store something else than what was created; map it back so that the round trip holds. Oracle
  keeps a descending index column as an expression on a hidden column (`"CREATED"`), a unique index over a time zone
  column as `SYS_EXTRACT_UTC("COL")`, NOT NULL as a generated check, the table of a materialized view among the tables,
  generated names `SYS_C…` and identity defaults as `"S"."ISEQ$$_n".nextval`; versions differ too (`vector_info` is
  `VECTOR(3,FLOAT32)` in 23.4 and `VECTOR(3,FLOAT32,DENSE)` in 26ai). Key indexes come from the constraint
  (`all_constraints.index_name`), not from their names.
- [ ] Default schema: where the database has no fixed one (Oracle: every user is a schema), pass the session's
  current schema to `Diagram.withDefaultSchemaOfTables`, so that it becomes the default schema of the model (#89). The
  database test runs the export of `DefaultSchemaModel` while the connection works in another schema.
- [ ] No dump tool: generate the dump in the database test (Oracle: `DBMS_METADATA.GET_DDL` with the SQLTERMINATOR
  transform, comments through `GET_DEPENDENT_DDL`, which fails when an object has none) and read it with the DDL
  import. Dumps end PL/SQL blocks with a `/` line and carry storage clauses the parser has to skip.
- [ ] `ddlMarkers` of the **other** databases can claim the new database's dump (H2's marker for quoted upper-case
  column lines matched every line of an Oracle dump): guess every dump of every database in the tests, and narrow the
  old markers where needed.
- [ ] SQL Server stores defaults, checks and index filters in its own spelling: in parentheses (`((1))`), names in
      brackets (`([status]='new')`), `CURRENT_TIMESTAMP` as `(getdate())`, `IN (…)` as a chain of `OR`; names it chose
      itself look like `PK__customer__3213E83F…`. The importer and the DDL import share the mapping back
      (`SqlServerImporter.modelSql`/`defaultOf`). There is no dump tool in the server image: the database test runs a
      script written in the style of SSMS ("Generate Scripts": `[brackets]`, `ON [PRIMARY]`, `WITH (PAD_INDEX = OFF …)`,
      `ALTER TABLE … ADD DEFAULT … FOR`, `WITH CHECK ADD CONSTRAINT`, `sys.sp_addextendedproperty`) against the server
      and compares the DDL import of it with the catalog import.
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
  unless `sslMode=trust`; mssql-jdbc encrypts by default and needs `trustServerCertificate=true` for the self-signed
  certificate of a local or Docker server. Set a connect timeout (Oracle: `oracle.net.CONNECT_TIMEOUT`), so that a wrong host fails soon.
- [ ] **License of the driver**: the app only downloads it on request and does not redistribute it, but check anyway
  that the user may use it freely and that it is on Maven Central. PostgreSQL (BSD-2) and sqlite-jdbc (Apache 2.0) are
  unproblematic; MySQL Connector/J is GPL with the FOSS exception (prefer the MariaDB connector, LGPL, which also speaks
  to MySQL), the Oracle driver has its own license terms (Oracle Free Use Terms; offer the download, but mention the
  terms in the dialog: every `JdbcDriver` has a `license` shown there), Microsoft's mssql-jdbc is MIT. If a driver may not be fetched automatically, offer only
  "Local jar file".

## 6. UI

- [ ] `ui` `NewModelDialog.kt`: description of the database in the choice.
- [ ] Export options: those named in `export.options` of the configuration appear in the export window and are stored in the model.
- [ ] Server databases: add the database to `SERVER_IMPORTS` in `ServerImportDialog.kt` (driver, default port, read
      function); the menu item and the stored connection (`<id>-import`) follow from it. The schema field shows only
      with `features.schemas`.
- [ ] Panels show fields depending on the configuration; check `PropertiesPanel.kt` and `TableItems.kt` for anything new.
- [ ] UI tests (`DatabaseUiTest`): new model, panel, export dialog of the database.
- [ ] Web editor (`web`): has the user interface of the app and `Dialects.of`, so nothing to do beyond a look at it.
- [ ] Dialog sizes: one more database makes the database choice (new model, SQL import) taller.

## 7. Documentation and project

- [ ] `docs/manual.md` (German): section "Datenbank", export options table, model check tables; screenshots from the UI tests.
- [ ] `docs/conversion.md` and `docs/conversion.en.md`: a column for the new database in every table.
- [ ] `README.md` (modules, status), `CLAUDE.md` (module table, build and test notes), `.claude/rules/database-tests.md` (the dialect in detail), `docs/decisions.md` (known limitations of the database).
- [ ] GitHub project item to Done.
