# DDL scripts and ERMaster models of other projects

Scripts of other authors, `<database>/<name>.sql`, as tests for the SQL file import, and ERMaster models, `erm/<name>.erm`,
as tests for the `.erm` import (#111). They are not part of the
program; the website opens five of the scripts as examples (#244) and has the license texts beside them. The copyright stays with their authors; each is used under the license of its project, and the headers in the
files are kept.

| Project | Files | Databases | Repository and commit | License | Text |
|---|---|---|---|---|---|
| Camunda | camunda | h2, mysql, oracle | [camunda/camunda-bpm-platform](https://github.com/camunda/camunda-bpm-platform) `ee4826e5e76c` | Apache-2.0 | `../../LICENSE`, notice: `licenses/camunda-NOTICE.txt` |
| Hive Metastore | hive | postgresql | [apache/hive](https://github.com/apache/hive) `8abf4667e4e8` | Apache-2.0 | `../../LICENSE`, notice: `licenses/hive-NOTICE.txt` |
| Quartz | quartz | h2, sqlserver | [quartz-scheduler/quartz](https://github.com/quartz-scheduler/quartz) `25e4884408db` | Apache-2.0 | `../../LICENSE` |
| Spring Batch | spring-batch | h2, mariadb, sqlite | [spring-projects/spring-batch](https://github.com/spring-projects/spring-batch) `c6d67d9c8cf2` | Apache-2.0 | `../../LICENSE`, notice: `licenses/spring-batch-NOTICE.txt` |
| Sakila | sakila | mysql, oracle, postgresql, sqlite, sqlserver | [jOOQ/sakila](https://github.com/jOOQ/sakila) `e089a5b1ec9a` | BSD | `licenses/sakila-jooq.txt` |
| Pagila | pagila | postgresql | [devrimgunduz/pagila](https://github.com/devrimgunduz/pagila) `6ea53f812254` | PostgreSQL | `licenses/pagila.txt` |
| Oracle HR, CO, SH | hr, co, sh | oracle | [oracle-samples/db-sample-schemas](https://github.com/oracle-samples/db-sample-schemas) `6660bad68c07` | MIT | `licenses/oracle-db-sample-schemas.txt` |
| AdventureWorks, Northwind, pubs | adventureworks, northwind, pubs | sqlserver | [microsoft/sql-server-samples](https://github.com/microsoft/sql-server-samples) `f0c567a6bd94` | MIT | `licenses/microsoft-sql-server-samples.txt` |

**Changes to the originals:** line ends are LF, without a byte order mark and without white space at the end of a line.
Northwind and pubs lack the batches that only insert data. Camunda's scripts are its files for the engine, the history,
the identity service, CMMN and DMN put together, one after the other. Nothing else was changed, and nothing should be:
what the import does not understand is the point of these files.

`expected.txt` says what the import reads from each script: the numbers, the database it takes the script for, and the
import notes. When the import learns something, `PublicScriptsTest` fails and writes the new text to
`core/db-import/build/test-output/public-scripts.txt`; check the difference and copy it over.

## `erm/`: ERMaster models

| Project | Files | Database | Repository and commit | License | Text |
|---|---|---|---|---|---|
| JeeSite 1.x | jeesite-oracle-sys, jeesite-oracle-cms (`db/{sys,cms}/`) | Oracle | [thinkgem/jeesite](https://github.com/thinkgem/jeesite) `33aebf0a32c5` | Apache-2.0 | `../../LICENSE` |
| JeeSite 1.x | jeesite-mysql-sys, jeesite-mysql-cms (`db/{sys,cms}/`) | MySQL | the same, `85dcef8a70c1` | Apache-2.0 | `../../LICENSE` |
| DBFlute example | maihamadb (`modeling/`) | MySQL | [dbflute-example/dbflute-example-with-non-rdb](https://github.com/dbflute-example/dbflute-example-with-non-rdb) `74d06254185b` | Apache-2.0 | `../../LICENSE`, notice: `licenses/dbflute-NOTICE.txt` |
| Metadata Management System | metadata-ms (`mdms/persistence_sqlite.erm`) | SQLite | [stratosphere/metadata-ms](https://github.com/stratosphere/metadata-ms) `d994c98c6112` | Apache-2.0 | `../../LICENSE`, notice: `licenses/metadata-ms-NOTICE.txt` |
| Reactive SchoolApp | schoolapp (`SchoolER.erm`) | H2 | [mloayzagahona/reactive-schoolapp](https://github.com/mloayzagahona/reactive-schoolapp) `318f35c0202c` | MIT | `licenses/reactive-schoolapp.txt` |

The `.sql` beside a model is what ERMaster itself exported from it (for JeeSite without foreign keys, for schoolapp
`SchoolER.sql`). The website shows a screenshot of maihamadb (`docs/images/erm-import.png`, `erm-import-en.png`), with its source.
`PublicErmTest` compares both and checks the numbers of tables, columns, relationships and indexes
and the import notes.

**Changes to the originals:** the files are renamed; line ends as above, without blank lines at the end; the password of the local test database in the
JeeSite models is empty. No model for SQL Server with a usable license was found.
