---
paths:
  - "dialect/**"
  - "core/dialect/**"
  - "core/db-import/**"
---

# Database tests per dialect

Every dialect module runs its generated DDL in the real database and reads it back; add every new SQL feature to that
test. Testcontainers tests need Docker with Linux containers and are skipped without it (also in CI on Windows and
macOS, so new model-check rules also need a Docker-free unit test).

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
  `MysqlFamilyDatabaseTest` serves both. Scripts: `dialect/mysql/build/test-output/sql/<id>/`.
- `dialect/oracle`: Oracle Database Free 23.4 and 23.26.4 via Testcontainers (`gvenzl/oracle-free:*-slim`, driver
  ojdbc17, about 2.5 GB memory per container), also the whole corpus translated to Oracle (as SYSTEM with
  `ALTER SESSION SET CURRENT_SCHEMA`); checks the result in the data dictionary and the reserved words and type rules of
  `oracle.json` against both versions; reads everything back with `OracleImporter` and the DDL import (the export and a
  `DBMS_METADATA.GET_DDL` dump). Scripts: `dialect/oracle/build/test-output/sql/oracle-<version>/`.

Probing a database by hand: start the same image as the test (`docker run --rm -d …`), work as a normal user, not as
the administrator, and stop the container afterwards. Database knowledge found this way goes into the dialect's JSON
and, if it is a new kind of rule, into `docs/adding-a-database.md`.
