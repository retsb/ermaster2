---
paths:
  - "dialect/**"
  - "core/dialect/**"
  - "core/db-import/**"
---

# Database tests per dialect

Containers run in the Gradle task `databaseTest` of their module, not in `jvmTest` or `build` (#144): classes named
`*DatabaseTest*` in the modules of `containerModules` (root `build.gradle.kts`). They test the newest version; the oldest one and the
checks over all versions (reserved words, name rules) need `-PdatabaseVersions=all` (`DatabaseVersions`), so run that after changing
those rules or the supported versions. `sh .github/affected.sh` says which databases a change affects; a file it does not know counts
for all of them.

Every dialect module runs its generated DDL in the real database and reads it back; add every new SQL feature to that
test. Model and database are compared with the shared `StoredModel` (`core/erm-import` test fixtures, #112): a new
model feature gets its line there once, for every dialect; a dialect's test only sets what its database spells its
own way or does not keep. `databaseTest` needs Docker with Linux containers and fails without Docker. New model-check rules also need a unit
test without Docker, which runs in every build.

- `dialect/postgres`: PostgreSQL 18 and 19 via Testcontainers (images `pgvector/pgvector:pg18`/`pg19`: official
  PostgreSQL plus pgvector), read back with the PostgreSQL import. Scripts: `dialect/postgres/build/test-output/sql/`.
- `dialect/sqlite`: SQLite in-process (`sqlite-jdbc`, no Docker), also the whole test corpus switched to SQLite and read
  back with the SQLite import; the reserved words of `sqlite.json` are checked against SQLite itself.
  Scripts: `dialect/sqlite/build/test-output/sql/`.
- `dialect/h2`: H2 in-process, no Docker: the current version (`libs.h2`) and the oldest supported one
  (`libs.h2.oldest`, loaded from its own class loader), also the whole corpus translated to H2; checks the reserved
  words and type rules of `h2.json` against H2 itself; reads everything back with `H2Importer` and the DDL import (the
  export and H2's `SCRIPT NODATA`). Scripts: `dialect/h2/build/test-output/sql/h2-<version>/`.
- `dialect/mysql`: MySQL 8.4 and 9.7 and MariaDB 10.11 and 13.1 via Testcontainers (`GenericContainer`), also the whole
  corpus translated to each; reads it back with `MysqlImporter` and compares with `mysqldump`/`mariadb-dump` →
  `DdlImporter`; checks the reserved words and type rules of `mysql.json`/`mariadb.json` against the servers.
  `MysqlFamilyDatabaseTest` serves both. The data directory is a tmpfs, without binary log, doublewrite and flush at
  commit (nothing has to survive the test; that took the module from 5.5 min to 16 s). Scripts:
  `dialect/mysql/build/test-output/sql/<id>/`.
- `dialect/oracle`: Oracle Database Free 23.4 and 23.26.4 via Testcontainers (`gvenzl/oracle-free:*-slim`, driver
  ojdbc17, about 2.5 GB memory per container), also the whole corpus translated to Oracle on the newest version, two
  models at a time and beside the feature tests (as SYSTEM with `ALTER SESSION SET CURRENT_SCHEMA`; models with the same schema wait for each
  other); checks the result in the data dictionary and the reserved words and type rules of
  `oracle.json` against both versions; reads everything back with `OracleImporter` and the DDL import (the export and a
  `DBMS_METADATA.GET_DDL` dump). Scripts: `dialect/oracle/build/test-output/sql/oracle-<version>/`.
- `dialect/sqlserver`: SQL Server 2019 and 2025 via Testcontainers (`mcr.microsoft.com/mssql/server:<version>-latest`,
  Developer edition, driver mssql-jdbc, about 700 MB memory and 15 s start each), also the whole corpus translated to
  SQL Server on the newest version, four models at a time; every test gets a database of its own and works as the
  login `dev` (`db_owner` there), not as `sa`. Scripts run batch by batch (split at `GO` lines). Checks the catalog
  (`sys.*`), the reserved words (the reserved words and keywords of every configuration as candidates) and the type,
  name, key and cascade rules of `sqlserver.json` against both versions; reads everything back with
  `SqlServerImporter` and the DDL import (the export and an SSMS-style script, `ssms-script.sql`).
  Scripts: `dialect/sqlserver/build/test-output/sql/sqlserver-<version>/`.

The DDL scripts of other projects (`corpus/public/<database>/`, #111) run in the test of their database too. A fix of the
SQL file import is checked there as well, not only by importing the export again: import and export can agree on
something the database takes differently (a nullable `sysname` that became NOT NULL, a sequence that does not exist, a
collation a dump repeats). So add a case to a script or to the dialect's database test, besides the unit test.

Parallel runs (JUnit 6, `junit-platform.properties` in `src/jvmTest/resources` of `dialect/mysql`,
`dialect/oracle` and `dialect/sqlserver`): the test factory returns a container "versions" whose children run at the same time
(`DynamicContainer.dynamicContainer { it.childExecutionMode(CONCURRENT) }`), followed by the checks over all versions
(reserved words, name rules), which therefore run after them. On one server the feature tests run one after the
other; the corpus models may run at the same time when each has a database or user of its own. Shared state of the
test (maps, counters, output files) must be thread-safe.

Oracle pitfalls found while speeding the test up: DDL is fast there, the data dictionary is not; `owner IN (…) OR (owner, name) IN
(SELECT …)` over `all_constraints` or `all_cons_columns` took 1 to 3 s per import (#144; `v$sql` ordered by `elapsed_time` shows such queries). The first `DBMS_METADATA.GET_DDL` per instance initializes XDB
(about 50 s); two sessions that start it at the same time block each other for good, so do not warm it up in the
background. The `-faststart` images start no faster than the `-slim` ones here, at 2.5 times the size.

Probing a database by hand: start the same image as the test (`docker run --rm -d …`), work as a normal user, not as
the administrator, and stop the container afterwards. Database knowledge found this way goes into the dialect's JSON
and, if it is a new kind of rule, into `docs/adding-a-database.md`.
