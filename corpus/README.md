# Test corpus

Models the tests run through: import, reference DDL, saving and loading, images, automatic layout and the database
tests of every dialect (`TestCorpus` in the test fixtures of `core/erm-import`).

## `erm/`: anonymized ERMaster models

Twenty real-world ERMaster models (PostgreSQL, 260 tables), with the DDL ERMaster generated for most of them (`.sql`,
the reference for `ReferenceSqlTest` and `ReferenceDdlTest`) and the differences these tests expect
(`known-differences-*.tsv` in this folder: some reference files are older than their models; maintained here).

`known-differences-conversion.tsv` is different: it lists the gaps of "save for another database" (#107) that the
corpus runs into, per model and target database. The database tests save every model for their database
(`TestCorpus.loadFor`) and leave exactly these elements out; a line that matches nothing fails the test. When the
conversion learns one, remove its line, and the element runs in the database again.

**Keep as they are.** The files in `erm/` stand for what the old ERMaster wrote. They were made once (2026-12-21)
from real models by an anonymizer that is gone since: every word in names, comments, notes, SQL fragments, file
names and the reference DDL was replaced by a made-up word of the same length and case, the same word
always by the same one, so names inside view queries, checks and the reference DDL still match. SQL vocabulary,
types, the critical keywords of the dialects and single letters stayed; so did types, keys, relationships, indexes,
layout and every ERMaster setting. The model names therefore mean nothing (`datol.erm`, `datol2.erm` … are versions of
one model). Before the originals were removed, a test checked that no original word was left and that every model
had the same structure as its original. Every test runs on this folder alone, on any machine.

## `public/`: DDL scripts and ERMaster models of other projects

Scripts nobody wrote for ERMaster2, the hard test of the SQL file import (#111). `PublicScriptsTest` compares the
numbers of tables, columns, keys … and the import notes of each with `public/expected.txt`, and the database tests of each
dialect run the export of its own scripts (without views and free-text constraints). What cannot come back the same is
listed in `known-differences-conversion.tsv`. Origin, version, license and changes: `public/README.md`.

`public/erm/` holds ERMaster models of other projects for MySQL, Oracle, SQLite and H2 (`erm/` has PostgreSQL only). They
run through the database, format and image tests like the models in `erm/`; `PublicErmTest` checks what the import reads
from them, with its notes, and compares five of them with the SQL ERMaster exported.

## `showcase/`: about every feature, per database

One model per database with about every feature the model has there, `<database>.erm2`, and the DDL it was imported
from, `<database>.sql` (a test per dialect checks that both still give the same DDL). The database tests run every
showcase, saved for their own database, so a showcase also tests the conversion from its database to every other one.
Maintained by hand (in the app or as text): when the model gains a feature, add it to the showcases of the databases
that have it.

`postgresql.erm2` uses about every feature of the model for PostgreSQL: column types (with pgvector, ranges, arrays,
network and geometric types), identity and serial keys, defaults, collations, column, table and free-text
constraints (also an exclusion constraint), deferrable and `NULLS NOT DISTINCT` unique constraints, composite and
self-referencing foreign keys with every action, foreign keys to unique columns, every index method with expressions,
operator classes, `INCLUDE`, `WHERE` and storage options, extensions, schemas, views and materialized views, row-level security
with policies and a `security_invoker` view, comments, quoted and non-ASCII names, notes, note connections, categories, colors, cardinalities, bend points and fixed anchors.

`postgresql.sql` is the PostgreSQL DDL it was imported from (`PostgresDdlImportTest`).

`sqlite.erm2` is the local database of a recipe and shopping-list app: `STRICT` and `WITHOUT ROWID` tables (also both),
`AUTOINCREMENT` and plain integer keys, SQLite's type names with affinity (`VARCHAR(80)`, `DATETIME`, `BOOLEAN`) and
`ANY`, collations (`NOCASE`, `RTRIM`), defaults as literals and expressions, column and table checks, composite and
self-referencing foreign keys with every action (also `SET DEFAULT`), a foreign key to a unique column, partial,
expression and descending indexes, views, comments as `--`, quoted and non-ASCII names
(`SqliteDdlImportTest`).

`h2.erm2` is the embedded database of a ticket shop for concerts and theater, in two schemas with foreign keys
between them: identity `BY DEFAULT` and `ALWAYS`, `varchar_ignorecase`, arrays, `enum`, `json`, `uuid` with
`RANDOM_UUID()`, `geometry`, `decfloat`, `binary`, `timestamp with time zone`, interval types with interval defaults,
named primary key, unique and check constraints, `UNIQUE NULLS NOT DISTINCT` as constraint and index, HASH and
SPATIAL indexes, a composite and a self-referencing foreign key, views, comments on tables, columns, an index and a
view, quoted and non-ASCII names (`H2ShowcaseTest`).

`mysql.erm2` is the database of a small online bookshop: `unsigned` integers of every size, `AUTO_INCREMENT`, `enum`,
`set`, `year`, `bit`, `json`, `float`/`double`, `mediumtext`/`mediumblob`, `binary`/`varbinary`, `datetime(3)`,
a geometry column with `SRID`, a column collation, defaults as literals, `CURRENT_TIMESTAMP(3)` and expressions
(`(uuid())`), column and table checks, table options (`ENGINE`), comments on tables, columns and an index, FULLTEXT,
SPATIAL, functional and descending indexes, composite and self-referencing foreign keys, views, backtick-quoted and
non-ASCII names. `mariadb.erm2`, a home network monitor, adds what only MariaDB has: `uuid`, `inet4`, `inet6`,
`vector`, `WITH SYSTEM VERSIONING` and UNIQUE over `text` (`MysqlShowcaseTest` for both).

`sqlserver.erm2` is the database of a small medical practice, in the default schema and `billing`: `IDENTITY`,
`nvarchar(max)`/`varbinary(max)`, `datetime2(0)`, `datetimeoffset(3)`, `uniqueidentifier` with `NEWID()`, `bit`, `money`,
`smallmoney`, `xml`, a column collation, `N'…'` defaults and functions as defaults, a NONCLUSTERED primary key next to a
CLUSTERED index, filtered unique and INCLUDE indexes with options (`fillfactor`), every referential action SQL Server
has but SET DEFAULT, views in their own batches, comments as extended properties on tables, a column, an index and a
view, quoted and non-ASCII names (`SqlServerShowcaseTest`).

`oracle.erm2` is the database of a city's bike rental (Oracle 23ai): identity `BY DEFAULT` and `ALWAYS`, `number(p,s)`,
`varchar2(n char)`, `nvarchar2`, `boolean`, `json`, `vector`, `raw(16)` keys with `SYS_GUID()`,
`timestamp(3) with time zone`, interval types with interval defaults, `binary_double`/`binary_float`, `clob`/`blob`,
`SYSDATE`/`SYSTIMESTAMP`/`LOCALTIMESTAMP` defaults, a deferrable unique constraint, bitmap and function-based indexes,
foreign keys with ON DELETE only, a view and a materialized view, comments on tables, columns, views and an index (as
`--`), quoted and non-ASCII names (`OracleShowcaseTest`).
