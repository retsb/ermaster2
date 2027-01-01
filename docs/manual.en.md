# ERMaster2 – User manual

ERMaster2 is a standalone editor for ER diagrams, modeled on the Eclipse plugin ERMaster.
It opens existing ERMaster models (`.erm`), reads the schema of PostgreSQL, MySQL, MariaDB, SQLite, H2, Oracle and SQL Server databases, saves in
its own format `.erm2` and generates DDL for PostgreSQL, MySQL, MariaDB, SQLite, H2, Oracle or SQL Server as well as images (PNG, SVG).

This is the English translation of the German manual [manual.md](manual.md). It names the menus and buttons of the
English user interface, and its screenshots show it.

Contents:
[User interface](#user-interface) ·
[Files](#files) ·
[Database](#database) ·
[Selecting and editing](#selecting-and-editing) ·
[Tables and columns](#tables-and-columns) ·
[Views](#views) ·
[Relationships](#relationships) ·
[Notes](#notes) ·
[Categories](#categories) ·
[Export](#export) ·
[Web editor](#web-editor) ·
[Keyboard shortcuts](#keyboard-shortcuts)

## User interface

![Editor with a selected table](images/editor-en.png)

- **Palette (left):** tools for creating tables, views, relationships, notes and categories, each with an icon in the
  style of the old ERMaster. After creating an element the palette switches back to **Select**; **Esc** cancels a tool. Every tool has a
  [key](#keyboard-shortcuts) while the canvas has the keyboard focus; it stands to the right of the name.
- **Changing names in the diagram:** a **double click** on a table, view, note, category (title) or column opens a
  field for the name right there (of a note: for the text), and so does **F2** for the selected element. After creating
  an element it is open at once. **Enter** (not in notes), **Esc** or a click beside it closes it; what was typed stays.
  So work goes on without a detour: **T**, click, type the name, **Enter**. Everything else is in the panel on the right.

  ![Changing a column name in the diagram](images/inline-name-en.png)
- **Canvas (center):** the diagram. **Scrollbars** on the right and at the bottom show where the visible part lies in
  the diagram and whether there is more outside; they can be dragged. Below them are the **tabs** "All" and one per
  category.
- **Properties (right):** shows and edits the selected element. There are no modal dialogs; changes take effect at once
  and can be undone with **Ctrl+Z**. With nothing selected, the panel shows an overview of the diagram and the most
  important usage hints. The kind and name of the element stay at
  the top, also when the panel is scrolled.
- **Dialogs:** the buttons are always at the bottom right, the main action rightmost; **Esc** closes the dialog.
- **Widths:** the lines beside the palette and the properties can be dragged; a double click restores the usual width.
  ERMaster2 remembers the widths and the size of the window.
- **Fonts:** ERMaster2 ships its font (Noto Sans), so diagrams look the same on every system. An SVG file does not contain
  the font: where it is missing, another one without serifs appears. Characters it lacks, such as Japanese names and comments, are drawn with a matching font
  of the system, also in the PNG and SVG export. If the system has none, boxes appear; on Linux e.g. the package
  `fonts-noto-cjk` helps.
- **Status bar (bottom):** on the left the hint for the active tool or the message about the last action; on the right
  the number of [errors and warnings](#input-checks) (a click opens the list of hints), the zoom (a click offers zooming
  in and out, actual size and "Show everything") and the database of the model.

  ![Status bar with errors, warnings and zoom](images/status-bar-en.png)
- **Language:** The user interface is available in German, English and Japanese. Switch it under **Settings →
  Language**: "System language" (default: German on a German, Japanese on a Japanese operating system, otherwise
  English), "Deutsch", "English" or "日本語"; the menu names each language in its own script. The switch takes effect
  at once and is remembered. It also applies to import notes, the headings in the generated SQL and default names
  such as "Kategorie 1" / "Category 1". There is no Japanese manual; with the Japanese user interface **Help →
  Manual** opens this English one.

  ![The Japanese user interface](images/language-ja.png)
- **Light and dark:** **Settings → Appearance** offers "Like the system" (default), "Light" and "Dark". The item "Like
  the system" names in brackets what the operating system currently prefers. The switch takes effect at once in all
  windows and is remembered. In the dark scheme, tables, lines and notes without a color of their own get dark tones;
  colors chosen for tables, notes and categories stay as they are. Exported images (PNG, SVG) are always light. The menu
  bar and the system dialogs (file chooser, color chooser, questions) stay light.

  ![Dark appearance](images/editor-dark-en.png)
- **SQL in color:** fields that hold SQL (the query of a view, own SQL, conditions, expressions, free text) highlight keywords, strings, numbers, functions, comments and names in quotes. Words
  that the model's database also allows as names, e.g. `TYPE`, are mostly colored only in capitals. The colors help with reading, they are no check.
- **Side panel or dialogs:** **Settings → Edit properties** chooses where the properties are: "In the side panel" (default) or
  "In dialogs", see [Properties in dialogs](#properties-in-dialogs).
- **Help:** **Help → Manual (in the browser)** opens this manual on GitHub, in the language set. **Help → About
  ERMaster2…** shows the version, the license (Apache License 2.0), the project page and the Java runtime in use. The
  buttons **License** and **Third-party components** show the license text and the list of bundled libraries with their
  licenses; both texts are also in the installation folder.

  ![About ERMaster2](images/about-en.png)

## Files

| Menu **File** | Effect |
|---|---|
| **New…** (Ctrl+N) | empty model; asks for the [database](#database) |
| **Open…** (Ctrl+O) | open an `.erm2` file or import an ERMaster file (`.erm`) |
| **Import → PostgreSQL database…** | read the schema of a PostgreSQL database as a new model, see [Import from a database](#import-from-a-database) |
| **Import → MySQL database…** | read the schema of a MySQL database as a new model |
| **Import → MariaDB database…** | read the schema of a MariaDB database as a new model |
| **Import → SQLite database…** | read the schema of a SQLite database file as a new model |
| **Import → H2 database…** | read the schema of an H2 database file or H2 server as a new model |
| **Import → Oracle database…** | read the schema of an Oracle database as a new model |
| **Import → SQL Server database…** | read the schema of a SQL Server database as a new model |
| **Import → SQL file (DDL)…** | read an SQL script with `CREATE TABLE` etc. as a new model, see [Import from an SQL file](#import-from-an-sql-file) |
| **Save** (Ctrl+S) | saves as `.erm2` |
| **Save As…** (Ctrl+Shift+S) | new file name |
| **Save for another database…** | copy of the model for another database as a new `.erm2`, see [Save for another database](#save-for-another-database) |
| **Export → Image (PNG)…, Image (SVG)…** | the diagram as an image, see [Images](#images) |
| **Export → SQL (…)…** (Ctrl+Shift+E) | SQL script for the database of the model, see [SQL](#sql) |
| **Compare with an older version…** | shows what has changed since an older `.erm2`, see [Compare with an older version](#compare-with-an-older-version) |
| **Track changes from now on** | remembers the current state and shows what changes from there, see [Compare with an older version](#compare-with-an-older-version) |

- **Save** first writes the whole file next to the old one, then replaces it in one step; an interruption leaves no
  half-written file. The file keeps its permissions, and a new file gets the usual ones.
- **Double click:** once ERMaster2 is installed, a double click on an `.erm2` file opens it. On Windows and Linux every file
  gets a window of its own; on macOS the window already there opens the file and first asks about unsaved changes (of several files opened at once, only the first). `.erm`
  files are not associated, **File → Open…** opens them.
- **`.erm` is only read.** After the import, **Save** asks for a new `.erm2` file; the `.erm` stays unchanged.
- What the import cannot take over (sequences, triggers, inserted images, relationships with views …) or had to
  reinterpret (e.g. differing logical names, which move into the comment) is listed under **import notes** on the right
  of the status bar.
- ERMaster2 refuses files of **ERFlute**, a fork of ERMaster with the same file ending but a format of its own, with a
  message.
- Before closing or opening another file, ERMaster2 asks about unsaved changes.
- **Errors in the model** (see [Input checks](#input-checks)): saving shows the errors and asks: **Save anyway**,
  **Go to first error** (shows the place, does not save) or **Cancel**. Warnings do not ask; after saving, the status
  bar names their number.
- The file dialogs start in the folder of the current file and show only matching file types (all files for the SQLite
  import, because database files can have any extension).
- ERMaster2 no longer opens `.erm2` files from early versions without a [database](#database): please import the
  original `.erm` again and save it.

### Import from a database

The imports create a new model for the database in question. Only tables, views, keys and indexes are read, no data;
the database is never changed. The tables are arranged automatically (see below), and **Save** asks for a new `.erm2`
file.

#### Database driver

ERMaster2 ships no database drivers; this keeps the program small. On the first import from a database it asks for the
matching JDBC driver:

![Database driver](images/driver-dialog-en.png)

- **Download** fetches the matching driver version from Maven Central (PostgreSQL about 1 MB, MySQL about 1 MB, SQLite
  about 12 MB, H2 about 3 MB, Oracle about 9 MB, SQL Server about 2 MB) and checks it against its checksum. The window names the license of the
  driver; the Oracle driver comes under the “Oracle Free Use Terms and Conditions”, Microsoft's SQL Server driver (mssql-jdbc) under MIT. A proxy from the system settings is used.
- **Local jar file …** takes a driver from disk, e.g. without internet access; it must contain the usual driver class
  (`org.postgresql.Driver`, `org.mariadb.jdbc.Driver`, `org.sqlite.JDBC`, `org.h2.Driver`, `oracle.jdbc.OracleDriver` or
  `com.microsoft.sqlserver.jdbc.SQLServerDriver`).
- The driver stays loaded until the program ends; further imports do not ask again. It is not stored: after a restart
  ERMaster2 asks again.

#### PostgreSQL

**File → Import → PostgreSQL database…** asks for the connection.

![PostgreSQL import: connection](images/postgres-import-en.png)

- **Host, port, database, user, password** as in any other tool. The password is not stored; ERMaster2 remembers the
  other values for the next time. The connection is read-only; ERMaster2 only needs read access to the system catalog
  (which every user who can log in has).
- **Schemas:** separated by commas, e.g. `public, sales`; empty means all except the system schemas.
- If the connection fails (wrong password, server not reachable …), the message appears in the window; ERMaster2 gives
  up after 10 seconds without an answer. PostgreSQL 12 or later is supported.
- **Taken over** are tables, views and materialized views with comments; columns with type (in the usual short form,
  e.g. `varchar(32)` instead of `character varying(32)`), NOT NULL, default, identity, `serial`/`bigserial` (columns
  with their own sequence, also one that is only named as `serial` names it), generated columns and collation; primary keys, unique, check and exclusion constraints (the
  latter as free text); foreign keys with ON DELETE/ON UPDATE; indexes with method, expressions, operator classes, DESC,
  INCLUDE, WHERE, NULLS NOT DISTINCT, options (`WITH`) and comment, also hnsw and ivfflat indexes of
  [pgvector](#vectors-pgvector); `WITH (…)` and `PARTITION BY` as table options. The current schema of the
  connection (usually `public`) becomes the [default schema](#default-schema).
- **Constraint names** that PostgreSQL generated itself (`orders_pkey`, `orders_customer_id_fkey` …) stay empty in the
  model; on export PostgreSQL generates them the same way again. Names chosen by hand are taken over.
- **Not taken over** (listed in the import notes): triggers, functions, own types (columns keep the type name, e.g.
  `shop.mood`), standalone sequences, partitions (only the partitioned table), inheritance (INHERITS), UNLOGGED, row-level security of single partitions, foreign
  keys to tables in schemas that were not chosen, and on index columns a collation of their own (`COLLATE`) and a place
  of the NULLs that differs from the default (`NULLS FIRST`/`NULLS LAST`). Objects of extensions (e.g. PostGIS) are skipped silently; columns
  keep their types. Privileges (`GRANT`) are not taken over either, without a note.
- **Extensions:** those a table, an index or a view depends on are taken over. The import notes name the others, see
  [Extensions](#extensions-postgresql).
- PostgreSQL writes expressions back in its own form, e.g. `CHECK (price >= 0::numeric)` or view queries with fully
  written-out joins. This means the same as the original text.

#### MySQL

**File → Import → MySQL database…** asks for the connection as the PostgreSQL import does, only without schemas: a
MySQL database is itself a schema, and the given database is read.

![MySQL import: connection](images/mysql-import-en.png)

- The driver is MariaDB Connector/J (LGPL); it talks to MySQL too. The connection is encrypted, but the server's
  certificate is not checked (MySQL creates a self-signed one by itself). Read access to the tables of the database is
  needed, because `information_schema` only shows what the user has rights on.
- MySQL 8 or later is supported (tested with 8.4 and 9.7). If the server is really a MariaDB server (or, for the MariaDB
  import, a MySQL server), ERMaster2 reads it anyway; the model then belongs to the database the server really is, and a
  note says so.
- **Taken over** are tables and views with comments; columns with type (as MySQL writes it, `tinyint(1)` as `boolean`),
  `unsigned`/`zerofill`, NOT NULL, default, `AUTO_INCREMENT`, collation (if it differs from the table's), generated
  columns, `ON UPDATE CURRENT_TIMESTAMP` and `INVISIBLE` (as free text); primary keys, unique keys (as UNIQUE or unique
  constraint), check constraints (`NOT ENFORCED` as free text), foreign keys with ON DELETE/ON UPDATE; indexes with
  FULLTEXT/SPATIAL, expressions, DESC and comment; engine, collation and further options as table options if they differ
  from the default (InnoDB, collation of the database).
- **Names** that MySQL generated itself (`orders_ibfk_1`, `orders_chk_1`, the index MySQL creates for a foreign key)
  stay empty in the model or are left out; on export they come into being the same way again.
- **Not taken over** (listed in the import notes): triggers, procedures and functions, events, partitions (the table is
  taken over), prefix lengths in indexes (`name(10)`: the index then covers the whole column).

#### MariaDB

**File → Import → MariaDB database…** works like the MySQL import (same driver, default port 3306). MariaDB 10.11 or
later is supported (tested with 10.11 and 13.1). The connection is encrypted if the server offers TLS, otherwise
unencrypted (the official Docker image of MariaDB 10.11 has no TLS).

- **Taken over** is the same as for MySQL, plus: `json` columns (MariaDB stores them as `longtext` with a `json_valid`
  check; ERMaster2 turns them back into `json`), types such as `uuid`, `inet4`, `inet6` and `vector(n)`, check
  constraints on single columns (as free text `CHECK (…)`), unique keys over `text` columns and `WITH SYSTEM VERSIONING`
  (as a table option).
- The **display widths** that MariaDB writes on integer types (`int(11)`, `bigint(20) unsigned`) are dropped; only with
  `zerofill` do they stay.
- **Names** that MariaDB generated itself (foreign keys `orders_ibfk_1` or, from 11.x, `1`, `2` …, check constraints
  `CONSTRAINT_1` …) stay empty in the model.
- **ON DELETE/ON UPDATE:** MariaDB reports an action that was not given as `RESTRICT`. ERMaster2 therefore reads
  `RESTRICT` as "not given"; for the database this is the same.
- **Not taken over**, in addition to MySQL: sequences (`CREATE SEQUENCE`; they are listed in the import notes).

#### SQLite

**File → Import → SQLite database…** reads the schema of a SQLite file (`.db`, `.sqlite` …) as a new SQLite model. The
file is only read, never changed; data (rows) are not taken over.

![Imported SQLite database](images/sqlite-import-en.png)

- **Taken over** are tables and views with columns (type as written, NOT NULL, default, collation, autoincrement, CHECK
  and generated columns as free text), primary keys, unique constraints, check constraints, indexes (also with
  expressions, DESC and WHERE), foreign keys as relationships with ON DELETE/ON UPDATE, STRICT and WITHOUT ROWID, and
  constraint names.
- **Comments:** SQLite stores the `CREATE TABLE` text with its `--` comments. A comment after a column (on the same
  line) becomes the column comment, a comment on its own line the comment of the column below, before the first column
  the table comment. This also brings back the comments that ERMaster2 writes in the SQL export.
- **Not taken over** (listed in the import notes): triggers, virtual tables (e.g. FTS), foreign keys to tables that do
  not exist, the column list after a view name.

#### H2

**File → Import → H2 database…** reads the schema of an H2 database as a new H2 model. Supported is H2 from version 2.3
(tested with 2.3 and 2.6). With H2 the driver is the database itself; ERMaster2 loads H2 2.6.

![H2 import](images/h2-import-en.png)

- **File:** choose the database file (`….mv.db`). H2 opens it read-only and leaves it unchanged, also while an
  application has it open; a missing file is not created. The usual user is `sa`.
  What runs code or reaches outside the file (linked tables, Java functions, `CSVREAD`) is switched off during the import;
  depending on the H2 version, such tables and views are then missing or H2 refuses the file.
- **Server:** host, port (default 9092) and the database as the H2 server names it (e.g. `~/app` or a name).
- **Schemas:** empty reads all schemas but `INFORMATION_SCHEMA`;
  the current schema of the connection (usually `PUBLIC`) becomes the [default schema](#default-schema).
- **Taken over** are tables and views with columns (types in the usual spelling, e.g. `varchar(20) array`,
  `enum('a','b')`, `geometry(point,4326)`, `interval day to second`; defaults, identity, computed columns and
  `ON UPDATE` as free text, comments), primary keys, unique and check constraints (NULLS NOT DISTINCT too), foreign keys
  with ON DELETE/ON UPDATE and indexes (HASH, SPATIAL, DESC, comments).
- **Names:** H2 stores names without quotes in upper case. ERMaster2 turns them back into lower case (`CUSTOMER` →
  `customer`), also in the queries of views, checks and defaults; the export then gives the same names in H2. Names
  with lower-case letters or special characters (`"Order"`) stay as they are. A name created entirely in lower case in
  H2 (`"customer"`) cannot be restored this way; the import notes name it.
- **Names H2 chose itself** (`CONSTRAINT_1A`) and the indexes H2 creates for constraints stay empty or out of the
  model.
- **ON DELETE/ON UPDATE:** H2 2.3 reports an action that was not given as `RESTRICT`; ERMaster2 reads `RESTRICT` as
  “not given”, which is the same for H2.
- **Not taken over** (listed in the import notes): sequences, triggers, functions, synonyms, constants, domains
  (columns keep the domain name as type), a place of the NULLs in indexes that differs from the default
  (`NULLS FIRST`/`NULLS LAST`) and the query of materialized views, which H2 does not give out.

#### Oracle

**File → Import → Oracle database…** reads the schema of an Oracle database as a new Oracle model. Supported is Oracle
Database from 23ai on (tested with Oracle Database Free 23.4 and 23.26.4); ERMaster2 loads the driver ojdbc17.

![Oracle import](images/oracle-import-en.png)

- **Host, port** (default 1521), **service name** (the database, e.g. `FREEPDB1` with Oracle Database Free), user and
  password. ERMaster2 reads only the `ALL_…` views of the data dictionary, that is what the user may see.
- **Schemas:** in Oracle a schema is a user. Empty reads the user's own schema; it becomes the
  [default schema](#default-schema) of the model. Other schemas can be given (e.g. `shop, sales`).
- **Taken over** are tables, views and materialized views with columns (types in the usual spelling, e.g. `number(10)`,
  `integer`, `varchar2(200 char)`, `timestamp(3) with time zone`, `vector(3, float32)`; defaults, identity, virtual
  columns as free text, comments), primary keys, unique constraints (DEFERRABLE too), check constraints, foreign keys
  with ON DELETE and indexes (bitmap, DESC, expressions such as `lower(email)`).
- **Names:** as with H2, names Oracle stored in upper case come back in lower case (`CUSTOMER` → `customer`), also in the
  queries of views, checks and defaults. A name created all in lower case (`"customer"`) stays so; the import notes name it.
- **What Oracle creates itself** stays out: names such as `SYS_C008931`, the NOT NULL checks, the indexes of keys, the
  table behind a materialized view. Oracle stores a descending index or a unique index over a column with time zone as
  an expression (`"CREATED"`, `SYS_EXTRACT_UTC("PAID")`); ERMaster2 turns it into the column again.
- **Not taken over** (listed in the import notes): sequences (except those of identity columns), triggers, functions,
  procedures and packages, own types, synonyms, materialized view logs, indexes of other kinds (e.g. Oracle Text) and
  partitioning (the table itself is). `DEFAULT ON NULL` becomes a plain default. Storage clauses (tablespaces, LOB
  storage …) are not part of the model.

#### SQL Server

**File → Import → SQL Server database…** reads the schema of a SQL Server database as a new SQL Server model. Supported
is SQL Server from 2019 on (tested with SQL Server 2019 and 2025); ERMaster2 loads Microsoft's driver mssql-jdbc.

![SQL Server import](images/sqlserver-import-en.png)

- **Host, port** (default 1433), **database**, user and password (a SQL Server login). The connection is encrypted; the
  server's certificate is not checked, as local and Docker servers with self-signed certificates need it. ERMaster2
  reads only the catalog views `sys.…`, that is what the user may see.
- **Schemas:** empty reads every schema with tables or views. The user's default schema (usually `dbo`)
  becomes the [default schema](#default-schema) of the model.
- **Taken over** are tables and views with columns (types in the usual spelling, e.g. `nvarchar(200)`, `varchar(max)`,
  `decimal(10,2)`, `datetime2`, `datetimeoffset(3)`; defaults, IDENTITY, collations that differ from the database's,
  comments from the extended property `MS_Description`), primary keys, unique constraints, check constraints, foreign
  keys with ON DELETE and ON UPDATE, and indexes (clustered, UNIQUE, DESC, INCLUDE, WHERE, options such as
  `fillfactor = 90`, comments).
- **Spelling:** SQL Server stores defaults, checks and conditions in its own form (`([status]='new')`, `(getdate())`);
  the outer parentheses and the brackets around names are dropped, `getdate()` becomes `CURRENT_TIMESTAMP` again.
- **What SQL Server creates itself** stays out: names such as `PK__customer__3213E83F…` or `FK__tag__parent__693CA210`.
  A unique constraint or unique index over columns that may be NULL becomes NULLS NOT DISTINCT, since SQL Server admits
  only one NULL there.
- **Computed columns** have their expression as free text of the column: `AS (price * amount)`, stored `AS (price * amount) PERSISTED`.
  They need no type, as SQL Server determines it. If there is one, for example after an import, it is for information only.
- **Not taken over** (listed in the import notes): sequences, triggers, functions and procedures, synonyms, own types
  (columns keep the type name) and indexes of other kinds (columnstore, XML, spatial, full-text).
  IDENTITY with another seed or increment becomes `IDENTITY(1,1)`. If a table has
  no clustered index but a nonclustered primary key, the export creates the primary key clustered; the import notes name
  such tables.

### Import from an SQL file

**File → Import → SQL file (DDL)…** reads an SQL script (`.sql`, `.ddl`) as a new model, without a database connection
and without a driver. This can be an SQL export of ERMaster2, the output of `pg_dump --schema-only`,
`mysqldump --no-data`, `mariadb-dump --no-data`, `sqlite3 … .schema`, H2's `SCRIPT NODATA`, Oracle's
`DBMS_METADATA.GET_DDL` (as SQL Developer exports it), a script from SQL Server Management Studio (“Generate Scripts”)
or a hand-written script. The file is only read.
Without such a tool, the [website](https://retsb.github.io/ermaster2/#sql) helps: it has a query to copy for every database, which only reads and gives the `CREATE` statements as its result,
and says what is missing (mostly functions, triggers and privileges). The import reads the result as it was copied from the database tool, also with a heading, a row count and quotes
around every row (pgAdmin). If the tool shows only a limited number of rows or the account lacks rights, the import notes say so.

![Import an SQL file](images/sql-import-en.png)

- After choosing the file, ERMaster2 asks **which database** the script is written for. Preselected is the database that
  the first line names (`-- ERMaster2: MySQL`, the result of a query of the website), otherwise the one that typical keywords in the file point to (e.g. `bigserial`, `COMMENT ON` or `::` for PostgreSQL, `` `name` ``,
  `AUTO_INCREMENT` or `ENGINE=` for MySQL, the same plus `/*M!`, `WITH SYSTEM VERSIONING` or `json_valid` for MariaDB,
  `AUTOINCREMENT` or `WITHOUT ROWID` for SQLite, `CREATE CACHED TABLE`, `NOCHECK` or `RANDOM_UUID()` for H2,
  `varchar2`, `number(` or `CASCADE CONSTRAINTS` for Oracle, `GO` lines, `NVARCHAR`, `IDENTITY(`, `[dbo].`,
  `sp_addextendedproperty` or `SET ANSI_NULLS` for SQL Server).
  It decides how names are read: PostgreSQL turns names without quotes into lower case (`CREATE TABLE Customer` gives
  `customer`), MySQL, MariaDB, SQLite and SQL Server keep them as written (SQL Server also in brackets, `[Customer]`,
  with a `]` inside doubled), for H2 and Oracle they come as in the database import
  (`Customer` and `"CUSTOMER"` give `customer`).
- **Taken over** is what the database imports take over: `CREATE TABLE` with columns, keys, unique, check and foreign
  key constraints, `ALTER TABLE … ADD CONSTRAINT`, `ALTER TABLE … ALTER COLUMN` (default, NOT NULL, identity),
  `CREATE INDEX`, `CREATE VIEW` and `CREATE MATERIALIZED VIEW`, comments (PostgreSQL: `COMMENT ON`; MySQL:
  `COMMENT '…'`; SQLite: `--` comments as in the SQLite import, for views and indexes on the lines right before them).
  For MySQL also keys and indexes inside `CREATE TABLE`, table options such as `ENGINE=…`, mysqldump's executable
  comments `/*!50001 … */` (for mariadb-dump also `/*M!… */`) and `DELIMITER`. For MariaDB, `longtext` with
  `CHECK (json_valid(…))` becomes `json` again, and display widths such as `int(11)` are dropped. For H2 also comments
  in `CREATE TABLE`/`CREATE INDEX`/`CREATE VIEW` (`COMMENT '…'`), types in the spelling of `SCRIPT`
  (`CHARACTER VARYING(20) ARRAY` gives `varchar(20) array`), `HASH` and `SPATIAL` indexes and `NOCHECK`. For Oracle also `BITMAP` indexes, what
  `DBMS_METADATA` adds (identity options, `ENABLE`, `USING INDEX …`, storage clauses, `FORCE EDITIONABLE`) and PL/SQL
  blocks ended by a `/` line; the `--` lines right before `CREATE INDEX` are the index's comment, as the export writes
  it. For SQL Server also batches ended by a `GO` line, strings `N'…'`, `IDENTITY(…)`, `CLUSTERED`/`NONCLUSTERED`,
  `ALTER TABLE … WITH CHECK ADD …`, `ALTER TABLE … ADD DEFAULT … FOR column` and comments through
  `sp_addextendedproperty` with `MS_Description`; statements may follow each other without a `;` there; storage clauses (`WITH (PAD_INDEX = OFF …)` with the default values,
  `ON [PRIMARY]`, `TEXTIMAGE_ON`), `[NO]CHECK CONSTRAINT`, `SET …`, `DECLARE` and `IF …` are passed over silently.
  Defaults, checks and conditions come as in the database import. `DROP TABLE` and
  `DROP VIEW` remove objects created before (mysqldump first creates views as placeholders).
  An `integer`/`bigint` column whose default is its own sequence (`OWNED BY`, or named as `serial` names it:
  `table_column_seq`) becomes `serial`/`bigserial`. A table with `INHERITS (…)` gets the columns of its parent tables.
- **Order of the primary key:** where it differs from the order of the table's columns, the import places the key's
  columns in the table as they stand in the key; the other columns keep their places. This way the diagram shows the key
  as it is, and the export writes it the same way. The import notes name the table. This holds for every import, also
  those from a database.
- **Taken over as [own SQL](#own-sql):** functions, procedures, packages, own types and domains, standalone sequences, roles and triggers as one block
  each, all privileges (`GRANT`, `REVOKE`, `DENY`) together in one block “Privileges”. The import notes list them. Only the usual lines of `pg_dump` for the schema `public` (also `REVOKE … FROM PUBLIC`; if you mean it, add it to the block) and
  `GRANT REFERENCES ON …` for Oracle, which the export writes itself, are passed over without a note.
  - The import chooses the **position** so that the export runs again: a function that a default or check needs comes before the tables, otherwise
    before the views, and at the end if it reads views itself or calls such a function. Triggers and privileges stand at the end.
  - Later changes (`ALTER TYPE … ADD VALUE`, `DISABLE TRIGGER`) and comments (`COMMENT ON FUNCTION`) are part of the block, and so are comments on the lines right before
    the statement. Owners (`OWNER TO`, `DEFINER`, `AUTHORIZATION`) are left out: the owner is whoever runs the script.
  - The import does not take over **passwords** of roles.
  - If the script lacks roles that get privileges (`pg_dump` writes none), the import notes name them. They must exist before the exported script runs.
  - If the script has `SET search_path` (PostgreSQL) or `SET SCHEMA` (H2) with a schema other than the usual one, the block has it too, so that
    names without a schema mean the same. Tables that use own types, functions and sequences without a schema get it added, and so do policies, also for the tables and views in their subqueries. Queries of views stay as they are. This is not possible for Oracle (`CURRENT_SCHEMA`); check names without a schema there.
  - For MySQL and MariaDB an `sql_mode` under which a routine reads differently (e.g. `ANSI_QUOTES`) stays in the block.
- **Not taken over** (listed in the import notes, with line number): comments on constraints, partitions with their triggers, privileges and policies,
  synonyms, data (`INSERT`, `COPY`), `COLLATE` and `NULLS FIRST`/`NULLS LAST` on index columns where they
  differ from the usual (for SQLite, `name COLLATE NOCASE` stays as an expression), unknown statements and parts that ERMaster2 does not understand. The
  other statements are read anyway. Statements without effect on the diagram (`SET`, `DROP`, `OWNER TO` …) and
  commands of the command-line tools (psql: `\connect`, SQL*Plus: `prompt`, `rem`, sqlcmd: `:setvar`) are skipped silently.
- The file may be UTF-8 or Windows-1252.

#### Arranging automatically

After an import the tables are **arranged automatically**: parent tables on the left, their child tables to the right
of them, tables without relationships and views on the far right. No line runs behind a table it does not belong to: where
a table is in the way, bendpoints lead the line around it. Then the view shows the whole diagram.

**Edit → Arrange all automatically** arranges the tables of any model anew in the same way, e.g. after an import or when
a diagram has become cluttered. Bendpoints are set anew and fixed anchor points of lines removed; notes stay where they are.
**Ctrl+Z** undoes it.

### Database

Every model belongs to exactly one database: **PostgreSQL**, **SQLite**, **MySQL**, **MariaDB**, **H2**, **Oracle** or **SQL Server**. It decides which
types are suggested and checked, which fields the panel shows, how names are quoted and which SQL the export generates.
The status bar shows it at the bottom right, the overview (nothing selected) under **Database**.

![New model: choose the database](images/new-model-en.png)

- **File → New…** asks for the database; the one chosen last is preselected. A program start without a file also
  begins an empty model with this database.
- As long as the model has **no tables and views**, the database can still be switched in the overview (e.g. after a
  wrong click); with tables it is only shown. A model with content can be saved as a new file for another database,
  see [Save for another database](#save-for-another-database).
- When **importing** an `.erm`, ERMaster2 takes over the database set there. Databases other than PostgreSQL, SQLite,
  MySQL, H2, Oracle and SQL Server (also “SQLServer 2008”) are imported as PostgreSQL; the import notes say so. For MySQL models, the types come from the MySQL column of
  ERMaster's type table, plus `AUTO_INCREMENT`, `unsigned`/`zerofill` and engine, character set and collation as table
  options. For H2 models, the types come from the H2 column, adapted to H2 2.x (e.g. `datetime` → `timestamp`,
  `double` → `double precision`); `serial`/`bigserial` become `integer`/`bigint` with identity `BY DEFAULT`. For Oracle
  models, the types come from the Oracle column (e.g. `integer` → `number(10)`, `varchar(n)` → `varchar2(n)`, `text` →
  `clob`), with the types Oracle has itself from 23ai on: `boolean` stays `boolean`, `uuid` becomes `raw(16)`;
  `serial`/`bigserial` become `number(10)`/`number(19)` with identity `BY DEFAULT`. For SQL Server models, the types
  come from a mapping of their own to the types of SQL Server (e.g. `text` → `varchar(max)`, `timestamp` → `datetime2`,
  `boolean` → `bit`, `uuid` → `uniqueidentifier`); `serial`/`bigserial` and columns with autoincrement get `IDENTITY`. For
  SQLite models, all integer types become `integer`, because SQLite generates the values only for a primary key of this
  type; a primary key with autoincrement keeps it. `RESTRICT` of relationships is
  dropped for Oracle and SQL Server, which do not have it; without an action they refuse the deletion as well.

Differences with **SQLite**:

![SQLite table in the panel](images/sqlite-table-en.png)

- **New tables** get `id INTEGER` as primary key; SQLite generates its keys itself. **Autoincrement** (column details)
  also prevents keys of deleted rows from being used again; it is only possible on the single primary key of type
  `INTEGER`.
- **Types:** any type name is allowed; suggested are `INTEGER`, `TEXT`, `REAL`, `BLOB`, `NUMERIC` and some common
  names. For foreign keys the type affinity counts (`BIGINT` matches `INTEGER`). There are no array types.
- **STRICT** (check box in the table panel): SQLite enforces the types; only `INT`, `INTEGER`, `REAL`, `TEXT`, `BLOB` and
  `ANY` are allowed then. **WITHOUT ROWID** stores the table by its primary key, which is then required.
- **Not available** and therefore hidden in the panel: schemas, index methods, operator classes, INCLUDE,
  NULLS NOT DISTINCT, DEFERRABLE on unique constraints, materialized views, table options as free text. If a model does
  contain such things (e.g. after an import), the field stays visible and the check warns that the export ignores it.
- **Names** do not distinguish upper and lower case: `Item` and `item` are the same name.

Differences with **MySQL**:

![MySQL table in the panel](images/mysql-table-en.png)

- **New tables** get `id bigint` with **Autoincrement** (`AUTO_INCREMENT`). MySQL allows it on one column per table,
  only on integer types, without a default and only if the column is the first of a key or index.
- **Types:** only MySQL's built-in types (there are no own types), with `unsigned`/`zerofill` for numbers and
  `CHARACTER SET`/`COLLATE` for texts, e.g. `int unsigned`, `enum('new', 'old')`. `varchar` needs a length. `text`,
  `blob` and `json` columns cannot be part of keys, unique constraints, foreign keys and normal indexes (there are
  FULLTEXT indexes or indexes on expressions for that). For foreign keys, `unsigned` must match too.
- **Names** are put in backticks (`` `order` ``), are at most 64 characters long and do not distinguish upper and lower
  case for columns and indexes. Index names are per table, not per database.
- **Not available** and therefore hidden in the panel: schemas (the database is the schema), partial indexes (WHERE),
  INCLUDE, operator classes, NULLS NOT DISTINCT, DEFERRABLE, materialized views, arrays, ON DELETE/ON UPDATE
  `SET DEFAULT` (MySQL accepts it but does not apply it). Index methods: btree, fulltext, spatial.
- A name for the primary key is not lost, but it is not exported: MySQL always calls it `PRIMARY`. MySQL cannot store
  view comments; the export leaves them out.
- Columns that a foreign key changes itself (ON UPDATE CASCADE, ON UPDATE SET NULL, ON DELETE SET NULL) must not appear
  in any check constraint of the table; otherwise MySQL refuses the table. ON DELETE CASCADE is allowed.

Differences with **MariaDB**: MariaDB grew out of MySQL; the panel and the export are as for MySQL, with these
differences:

- **Types:** additionally `uuid`, `inet4`, `inet6` and (from MariaDB 11.7) `vector(n)`. In MariaDB, `json` is another
  name for `longtext` with a check for valid JSON.
- **Keys:** `text`, `blob` and `json` columns cannot be part of primary and foreign keys, but they can be part of unique
  constraints (MariaDB creates a hash index for them) and normal indexes (MariaDB then indexes only the beginning).
- **Indexes on expressions** (e.g. `lower(email)`) do not exist; the check warns, the export leaves them out.
- **Defaults** are written without brackets for all types, also for `text` and `json` (`DEFAULT 'none'`).
- **AUTO_INCREMENT** as in MySQL; foreign keys and check constraints too (the rule about ON UPDATE CASCADE applies
  here as well).
- **Reserved words** differ a little: e.g. `offset` and `returning` are reserved, `function` and `row` are not.

Differences with **H2** (a Java database, embedded in an application or as a server; supported from version 2.3,
tested with 2.3.232 and 2.6.260):

![H2 table in the panel](images/h2-table-en.png)

- **New tables** get `id bigint` with **Identity** `BY DEFAULT`, as in PostgreSQL; identity works with `tinyint`,
  `smallint`, `integer` and `bigint`.
- **Types:** the built-in types of H2, e.g. `varchar(100)`, `clob`, `blob`, `decfloat`, `uuid`, `json`,
  `timestamp with time zone`, `interval day to second` (an interval needs its fields), `enum('new', 'old')`,
  `varchar_ignorecase(30)` (compares regardless of case), `geometry(point, 4326)`. H2 writes **arrays** as
  `integer array` (not `integer[]`), also with a maximum length: `integer array[3]`. H2 also understands the usual names
  of other databases such as `text`, `int`, `datetime` or `bytea`; it stores them under its own name. `clob` and `blob`
  do not fit into keys and indexes.
- **Names** without quotes are stored in upper case (`customer` → `CUSTOMER`); since the export writes every name the
  same way, this does no harm. Names are at most 256 characters long. **All constraints of a schema** (primary keys,
  foreign keys, unique and check constraints) share their names; index names apply per schema, apart from the tables.
- **Indexes:** methods btree (default), hash and spatial (on one `geometry` column only, without UNIQUE and DESC).
  NULLS NOT DISTINCT works with unique constraints and unique indexes. **Not available**: indexes on expressions,
  partial indexes (WHERE), INCLUDE, operator classes, index options, COLLATE on columns, DEFERRABLE; the check warns and
  the export leaves them out.
- All five actions for ON DELETE/ON UPDATE, `SET DEFAULT` included. H2 (from 2.5) cannot store comments on view
  columns; the export leaves them out.
- ERMaster2 exports **materialized views** as normal views, and the check warns. H2 has them, but they do not survive
  closing a database file: H2 2.3 and 2.4 cannot open the file at all afterwards, H2 2.5 and later lose the view.

Differences with **Oracle** (supported from Oracle Database 23ai on, tested with Oracle Database Free 23.4 and 23.26.4,
that is 26ai):

![Oracle table in the panel](images/oracle-table-en.png)

- **New tables** get `id number(19)` with **identity** `BY DEFAULT`. Identity is possible with `number` (also `integer`)
  and `float`, on **one column per table** only and not together with a default.
- **Types:** the built-in types of Oracle, e.g. `number(10,2)`, `varchar2(100)` or with a length unit
  `varchar2(100 char)`, `nvarchar2(50)`, `char(3)`, `clob`, `blob`, `raw(16)`, `date` (holds the time of day too),
  `timestamp(3) with time zone`, `interval day(3) to second(2)`, `binary_double`, `boolean`, `json`,
  `vector(1536, float32)`, `xmltype`. Oracle also understands usual names such as `integer`, `varchar` or `decimal`
  (`integer` is `number` without decimal places). `varchar2`, `nvarchar2` and `raw` need a length, and the lengths are
  limited (`varchar2` up to 4000, `nvarchar2`, `char` and `raw` up to 2000). `clob`, `blob`, `json`, `vector` and
  `xmltype` do not fit into keys and indexes. There are no arrays.
- **Names** without quotes are stored in upper case by Oracle (`customer` → `CUSTOMER`); since the export writes all
  names the same way, this does no harm. Names are at most 128 bytes long; Oracle refuses longer ones. **All constraints
  of a schema** share their names; index names apply per schema, apart from the tables. The index of a primary key or
  unique constraint has its name, so that name must not belong to another index.
- **Schemas** are users in Oracle. The export puts the schema name before the names (`shop.customer`) but does not
  create the users; the script names the users it needs at its start. Before a foreign key into a table of another
  schema it gives the foreign key's schema the right to do so (`GRANT REFERENCES ON customer TO shop`).
  See also [Default schema](#default-schema).
- **Indexes:** methods btree (default) and bitmap (without UNIQUE and DESC), elements as a column or an expression (e.g.
  `lower(name)`) with DESC. Oracle refuses an index or unique constraint whose columns (in the same order) another index,
  the primary key or a unique constraint already has; the check reports that as an error. **Not available**: partial
  indexes (WHERE), INCLUDE, operator classes, index options, NULLS NOT DISTINCT, COLLATE on columns (in databases with
  `MAX_STRING_SIZE = STANDARD`, the default), comments on indexes (the export writes them as a `--` line).
- **Foreign keys:** only `ON DELETE CASCADE` and `ON DELETE SET NULL`; without one, NO ACTION applies. Oracle has no
  `ON UPDATE`. A foreign key column needs the base type of the referenced column (`number(10)` fits `number(19)`,
  `varchar2` does not fit `char`), otherwise Oracle refuses the foreign key.
- **Empty text:** Oracle stores `''` as NULL. The check warns about a default `''` and reports an error if the column is
  NOT NULL.
- **Materialized views** and **DEFERRABLE** on unique constraints are available.

Differences with **SQL Server** (supported from SQL Server 2019 on, tested with 2019 and 2025):

![SQL Server table in the panel](images/sqlserver-table-en.png)

- **New tables** get `id bigint` with **IDENTITY** (column details, field Autoincrement). IDENTITY works with integers
  (`tinyint` to `bigint`) and with `decimal`/`numeric` without decimal places, only on **one column per table** and not
  together with a default.
- **Types:** the built-in types of SQL Server, e.g. `int`, `bigint`, `decimal(10,2)`, `bit`, `nvarchar(100)`,
  `varchar(max)`, `nchar(3)`, `varbinary(max)`, `uniqueidentifier`, `date`, `time(3)`, `datetime2`, `datetimeoffset(3)`,
  `money`, `xml`, `rowversion`, `hierarchyid`, `geography`, `geometry`; from SQL Server 2025 also `json` and
  `vector(1536)` (the check warns for older versions). `varchar`, `nvarchar` and `varbinary` need a length or `max`;
  the lengths are limited (`varchar`, `char`, `varbinary`, `binary` up to 8000, `nvarchar` and `nchar` up to 4000).
  `(max)` types, `text`, `ntext`, `image`, `xml`, `json`, `vector`, `geography` and `geometry` do not fit into keys and
  indexes. There is no `TRUE` or `FALSE`: a `bit` gets the default `1` or `0`. There are no arrays.
- **Names** do not tell upper from lower case (with the usual collation) and are at most 128 characters long; SQL Server
  refuses longer ones. **All constraints of a schema** share their names, also with the tables and views. Index names
  apply per table; the index of a primary key or unique constraint has its name, so that name must not belong to another
  index of the table. The export puts names in double quotes where needed (`"Order"`).
- **Schemas:** the export creates missing schemas (`IF SCHEMA_ID(N'shop') IS NULL EXEC(N'CREATE SCHEMA shop')`), except `dbo`.
- **Indexes:** methods nonclustered (default) and clustered (at most one per table; the primary key then becomes
  `NONCLUSTERED`), UNIQUE, DESC, INCLUDE, WHERE and options (`fillfactor`, `pad_index`, `ignore_dup_key`,
  `allow_row_locks`, `allow_page_locks`, `data_compression`, `statistics_norecompute`, `optimize_for_sequential_key`).
  **Not available**: indexes on expressions, operator classes.
- **NULL in unique:** a unique constraint admits only one NULL in SQL Server (as NULLS NOT DISTINCT); the check warns
  about columns that may be NULL. For several NULLs, use a unique index with `WHERE column IS NOT NULL`;
  [Save for another database](#save-for-another-database) rebuilds it that way by itself.
- **Foreign keys:** NO ACTION (without an action), CASCADE, SET NULL and SET DEFAULT, for ON DELETE and ON UPDATE;
  there is no RESTRICT. A foreign key column needs exactly the type of the referenced column, with length, scale and
  collation (`int` does not fit `bigint`, `varchar(10)` not `varchar(20)`). SQL Server refuses CASCADE and SET NULL
  pointing to the table itself or making a cycle or a second path to a table with other foreign keys; the check reports
  this as an error.
- **Comments** are stored by SQL Server as the extended property `MS_Description` (Management Studio shows them so too);
  tables, views, columns and indexes have them. **Collation** works per column.
- There are no **materialized views** and no **DEFERRABLE**.

### Default schema

PostgreSQL, H2, Oracle and SQL Server have schemas. The **default schema** of the diagram holds for all tables and views
without a schema of their own. It is in the overview (nothing selected).

![Default schema in the overview](images/default-schema-en.png)

| Schema of the table | Default schema | In the export |
|---|---|---|
| `sales` | any | `sales.customer` |
| empty | `sales` | `sales.customer` |
| empty | empty | `customer`: the table goes into the current schema of the connection that runs the script |

- A change of the default schema holds at once for **all tables without a schema of their own**.
- In the diagram, the table header shows the schema (`archive.customer`) if it differs from the default schema.
- **Several tables at once:** if several tables are selected (all with **Ctrl+A**), the field **Schema** in the panel
  changes them together; **Into the default schema** removes their own schema. The overview lists the schemas tables have
  of their own: **Select** selects the tables of a schema, **All into the default schema** removes all schemas of their own.
- **Import from a database:** the schema the tables come from becomes the default schema, also `public` and `dbo`. With
  several schemas it is the current schema of the connection if tables of it were read, otherwise the one with the most
  tables. To export the model into another schema, just change or empty this field.
- **Import from an SQL file:** `SET search_path` (PostgreSQL), `SET SCHEMA` (H2, PostgreSQL) and
  `ALTER SESSION SET CURRENT_SCHEMA` (Oracle) determine the default schema. If the script names the schema of every table,
  the same holds as for the import from a database. Otherwise it stays empty.
- **Copying into another model:** tables keep their schema, also one from the default schema: it is then on the table if
  the other model has another default schema. If they had none, the default schema of that model holds. Between different
  databases, this also applies to `public` and `dbo` as the default schema.
- **SQL text stays as it is:** names without a schema in the queries of views, check constraints and defaults do not get
  one. For a view that works whatever the connection, name the schema in the query (`FROM sales.customer`).

### Extensions (PostgreSQL)

Some types and indexes exist in PostgreSQL only with an extension. The SQL export creates them at the beginning of the script
(`CREATE EXTENSION IF NOT EXISTS …`), so that it also runs in an empty database. They must be installed on the server.

![Extensions in the overview](images/extensions-en.png)

- **Found automatically** are the common ones, as soon as a table needs them:

  | Extension | Found by |
  |---|---|
  | `vector` | types and index methods of [pgvector](#vectors-pgvector) |
  | `pg_trgm` | operator class `gin_trgm_ops` or `gist_trgm_ops` |
  | `btree_gist`, `btree_gin` | gist or gin index without an operator class over a simple type (`uuid`, `integer`, `text`, `date` …), also in `EXCLUDE USING gist (room_id WITH =, …)` |
  | `citext`, `hstore`, `ltree` | columns of this type |

- **Others** are chosen in the overview (nothing selected) with **Add extension**. Typing filters the list, and a name that is not in it
  can be added just as well. The icon beside an extension removes it again. This is needed e.g. for `postgis` or one that
  only an expression, a view or a gist or gin index over an enum needs. Only PostgreSQL has this choice. If such an
  extension needs others, the export creates them too (`CASCADE`).
- **Import from an SQL file:** every `CREATE EXTENSION` goes into the list, except `plpgsql`, which every database has.
- **Import from a database:** the extensions that the tables, indexes or views read depend on go into the list. The import notes name
  the others (e.g. `pg_stat_statements`).
- The import does not take over a schema of an extension's own and its version.
- **Copying into another model** does not take the list along; add extensions that are not found automatically there by hand.

### Own SQL

The model does not know functions, own types, triggers, roles and grants. So that the exported script is complete all the same, it holds
named SQL blocks and writes them into the SQL export. This works with every database.

![Own SQL in the overview](images/own-sql-en.png)

- **+ Own SQL** in the overview (nothing selected) creates a block. A click on a block opens it in the panel; **Esc** or
  **Back to the overview** leads back. The search (Ctrl+F) finds blocks by name and text.
- **Position in the export:**

  | Position | Meant for |
  |---|---|
  | Before the tables | types, sequences, roles and functions that tables need, e.g. in defaults |
  | Before the views | functions that read tables and are used in views; tables, indexes and foreign keys exist by then |
  | At the end | triggers and grants |

  Several blocks of the same position come in the order of the list; the arrows move them.
- The text stays as it is. Only what the database's command line program needs to run it is added where it is missing: a `;` at the end,
  `/` after PL/SQL for Oracle, `DELIMITER` around routines with `;` in their body for MySQL and MariaDB, `GO` for SQL Server. If a block for Oracle holds several
  routines, `/` belongs between them; one block per routine is simpler.
- PostgreSQL checks functions when they are created. Before the tables and before the views the export switches that off (`check_function_bodies`),
  because a function may use something the script creates only later.
- Types that a block before the tables creates (`CREATE TYPE`, `CREATE DOMAIN`) count as known in the check.
- **Check:** a warning names tables and views that the model does not have (e.g. after renaming) or that are created only after the block. It looks where only a
  table can stand: `CREATE TRIGGER … ON`, `CREATE POLICY … ON`, `ALTER TABLE`, `GRANT`/`REVOKE … ON`, `REFERENCES`, `RETURNS SETOF`, `%ROWTYPE`. It also finds
  typing errors at the start of a statement (`GRNAT SELECT …`, `CREATE TRIGER …`, `CREATE TYPE … AS ENMU`) and parentheses, quotes and comments that are not closed. ERMaster2 does not
  check the bodies of functions, schemas the model does not use and the rest of the SQL; only the database can tell whether it is valid.

  ![Warning about a missing table](images/own-sql-check-en.png)
- **Drop tables first** does not drop own types and functions. If the script is to run several times, put that into the block, e.g.
  `DROP TYPE IF EXISTS mood CASCADE;` or `CREATE OR REPLACE FUNCTION …`.
- **Enter no passwords:** the text is readable in the `.erm2` file.
- The [import from an SQL file](#import-from-an-sql-file) creates such blocks itself. The import from a running database only names functions, types and triggers
  in the import notes; a dump of the database brings them into the model (e.g. `pg_dump --schema-only`, `mysqldump --no-data --routines`).

![An SQL block in the panel](images/own-sql-block-en.png)

### Save for another database

**File → Save for another database…** creates a copy of the model for another database as a new `.erm2` file, e.g. a
PostgreSQL model for MySQL. The open model stays unchanged.

![Save for another database: choices and report](images/convert-en.png)

- Pick the **target database** at the top; the choices and the report below follow at once.
- **Types** are translated through neutral kinds (`timestamptz` → `datetime`, `bigserial` → `bigint` with
  `AUTO_INCREMENT`, `int unsigned` → `bigint` …). Where a column is part of a key or index and the target does not allow
  the type there (MySQL: `text`, `json`), it becomes `varchar(255)`. Types without a counterpart (e.g. `inet`, own types)
  stay as they are and are listed under **Please check**.
- **Choices:** where several types make sense, you choose once per rule, not per column; the number in brackets counts
  the columns concerned. Preselected is what loses no data, such as `longtext` instead of `text` (MySQL: up to 64 KB),
  `datetime` instead of `timestamp` (only up to 2038) or the next larger type for `unsigned` numbers. ERMaster2
  remembers the choices per target database. Change single columns afterwards in the editor.
- **Report:**
  - **Errors in the result**: what the check reports as errors in the new model.
  - **Please check**: SQL text written for the old database (view queries, check constraints, defaults with functions,
    index conditions, [own SQL](#own-sql)), taken over unchanged. Common defaults such as `now()` are translated (`CURRENT_TIMESTAMP`).
  - **Removed**: what the target does not have, e.g. schemas, index methods such as `gin`, operator classes, INCLUDE,
    DEFERRABLE, NULLS NOT DISTINCT, collations, table options, key generation where it is not possible there.
  - **Changed**: types with a loss (e.g. the time zone), renamed tables and indexes, plain instead of materialized
    views, indexes without WHERE.
- **Names** are shortened to the length the target allows (MySQL: 64 characters); duplicate names get `_2`, `_3` …,
  e.g. tables once the schemas are gone, or foreign keys, whose names may occur only once in a whole MySQL database.
- **Save As…** proposes the current name with the target database: `shop.erm2` becomes `shop-mysql.erm2`, and so does
  `shop-postgresql.erm2`. Afterwards ERMaster2 asks whether to open the new model.
- The options of the [SQL export](#sql) are carried over as far as the target offers them.

What happens to views, constraints, indexes, foreign keys, names, types and defaults per target database is summed up
in [Save for another database – what changes](conversion.en.md).

### Compare with an older version

**File → Compare with an older version…** asks for an older `.erm2` file of the model, e.g. one from git or a backup, and shows
to the left of the canvas what has changed in the schema since then.

![List of the differences beside the canvas](images/compare-en.png)

- `+` is new, `−` is gone, `~` has changed; the old and the new value stand below.
- **A click leads to the element** and opens the column, index, constraint or policy in the properties panel. What was removed from a table leads to
  the table; a removed table, view or relationship cannot be clicked. With properties in dialogs the click only selects the element; a double click on the canvas opens it. Own SQL
  and settings of the model open their dialog at once.
- The list stays while you go on working and follows every change, also an unsaved one. The ✕ closes it.
- What is compared and when renames are recognized is described in [Comparing two versions](#comparing-two-versions);
  the same rules hold for the command line.

**Migration script…** shows the SQL that takes a database from the old state to the new one, to copy or save.
It is a draft: please read [Migration script](#migration-script) first.

![Migration script](images/migration-en.png)

**File → Track changes from now on** needs no older file: ERMaster2 remembers the current state, also an unsaved one, and the list and the script
grow with every change. Saving does not affect this. The script holds the result, not every step: a column that was created and deleted
again does not appear in it. The starting state is remembered only until the model or the list is closed; before that, ERMaster2 asks if the script
has not been saved or copied yet (for databases without a script whenever something has changed). For work over a longer time keep a copy of the file and compare with it later.

### Changes from outside, e.g. by an AI

Another program may edit an open `.erm2` file at the same time, for example an AI such as Claude Code, a text editor or
`git pull`. The structure of the file is described in [docs/format.md](format.md) (also meant as a guide for the AI).

![External change with highlighting](images/external-change-en.png)

- ERMaster2 notices the change after about a second and takes it over at once as **one undo step**.
- New and changed tables, relationships and notes are **highlighted in green**. The bar above the canvas summarizes the
  change, e.g. "+2 table(s), 1 table(s) changed, +2 relationship(s)".
- **Keep** ends the highlighting. **Discard** restores the state before; **Save** then overwrites the file. Going on
  with editing or Ctrl+Z also ends the highlighting.
- **Save** confirms the change in the file, including positions set automatically and repairs.
- Tables and notes without a position (`bounds`) are placed below the existing content.
- The file is checked: references to missing tables or columns are removed and named as a warning in the bar. Duplicate IDs
  or names are only reported. The same check runs when opening a file; findings are then listed under **notes** in the
  status bar.
- ERMaster2's own saving does not count as a change from outside.

### AI interface (MCP)

Instead of editing the file, an AI can also read and change the open model directly through the
[Model Context Protocol](https://modelcontextprotocol.io/) (MCP). It addresses tables and columns by name. It needs to
know neither IDs nor the file format, and the app checks every step at once.

**Switching it on:** **Settings → AI interface (MCP) on**. The dialog **Set up AI interface (MCP)…** shows the state,
the port (default 7413) and the command that adds the server to Claude Code. Run the command once in a terminal. Other
MCP clients get the address and token as JSON. The setting is kept; the server runs again at the next start.

![AI interface dialog](images/mcp-dialog-en.png)

- The server can only be reached from this computer (`127.0.0.1`), and every request needs the **token**. Anyone who
  knows the token can read and change the open model. **New token** invalidates earlier setups.
- If the port is taken, the dialog names the error. Enter another port then and click **Apply**.
- The AI always works on the model that is open at the moment. Saving stays up to you.

Changes by the AI appear at once, like changes from outside: highlighted in green, with the bar "Change by the AI".
All of the AI's steps together form **one undo step** until you click **Keep** or **Discard** or go on editing
yourself. So **Discard** takes back all of the AI's steps at once.

![Change by the AI](images/ai-change-en.png)

The AI's tools:

| Tool | Effect |
|---|---|
| `get_model`, `describe_table` | overview of the model, details of one table |
| `validate_model`, `generate_ddl` | the same check and hints as in the app; DDL for the model's database, with the options of the [SQL export](#sql) (`drop_tables`, `foreign_keys`, `indexes`, `comments` …, only those the database offers). Without them, the options stored in the model hold; one given here holds for that call only |
| `compare_model` | what changed in the schema since an older version of the model (another `.erm2` file), see [Comparing two versions](#comparing-two-versions) |
| `generate_migration` | SQL script that takes a database from an older version of the model to this one, see [Migration script](#migration-script); runs nothing |
| `export_ddl`, `export_image` | write the DDL or the diagram as PNG (scale, default 2 as in the app) or SVG to a file, like the menu **File → Export**. Default is `<name>.sql` or `<name>.png` next to the model's file; relative paths start in its folder. Only `.sql`/`.ddl` or `.png`/`.svg`; the AI replaces an existing file only explicitly |
| `show_diagram` | the diagram as an image for the AI itself, e.g. to look at the layout after `auto_arrange` (large diagrams scaled down to at most 2000 pixels) |
| `add_table`, `update_table`, `drop_tables` | create tables (with columns), rename them, change comment or schema, delete them |
| `set_default_schema` | set or empty the [default schema](#default-schema) of the model |
| `set_extensions` | set the [extensions](#extensions-postgresql) the export creates besides those found automatically (PostgreSQL) |
| `get_own_sql`, `set_own_sql`, `delete_own_sql` | read [own SQL](#own-sql), create or change it (text, position, order), delete it |
| `add_columns`, `update_column`, `drop_columns` | add, change and delete columns |
| `add_relationship`, `drop_relationship` | create foreign keys (with new or existing columns) and delete them |
| `add_index`, `drop_index`, `add_foreign_key_indexes` | create and delete indexes, add missing indexes on foreign key columns |
| `add_unique_constraint`, `add_check_constraint`, `drop_constraint` | create and delete unique and check constraints |
| `add_view`, `update_view` | create and change views with their query; the app derives the columns from the query |
| `set_row_security`, `set_policy`, `delete_policy` | switch [row-level security](#row-level-security-postgresql) of a table on, create, change and delete policies (PostgreSQL) |
| `import_ddl` | take over tables, views, indexes, foreign keys and [own SQL](#own-sql) (functions, triggers, privileges …) from SQL (`CREATE TABLE …`) for the model's database; foreign keys may reference existing tables, existing tables and blocks stay unchanged, and whatever is not understood comes back to the AI as a warning |
| `get_layout`, `move_elements`, `auto_arrange` | read positions and sizes, move tables, views and notes, arrange everything automatically (like **Edit → Arrange all automatically**) |
| `add_note`, `set_category` | create notes, put tables into categories |
| `convert_model` | save a copy of the model for another database as a new `.erm2`, like [Save for another database](#save-for-another-database); the open model stays unchanged. The default is `<name>-<database>.erm2` next to the model's file; the AI replaces an existing file only when it says so. With `dry_run` the AI only gets the report and the choices, with `choices` it picks other types; what changes is in [conversion.en.md](conversion.en.md) |

If the app refuses a step, e.g. because a table is missing or a name would be taken twice, the model stays unchanged.
The AI then gets an answer that names what exists.

### AI without the running app (MCP over stdio)

An AI can also edit `.erm2` files when ERMaster2 is not running at all, for example in a terminal or on a server. The AI
client then starts the installed program itself, with the option `--mcp-stdio`. It opens no window but speaks MCP over
standard input and output. Port, token and the setting above are not needed for this.

Registering it in Claude Code, once in a terminal. The dialog **Set up AI interface (MCP)…** shows the ready command with the
path of the installed program under **Without the app running (stdio)**, with **Copy command**. By hand (path depending on the system):

```
claude mcp add ermaster2-files -- /opt/ermaster2/bin/ermaster2 --mcp-stdio
```

| System | Program |
|---|---|
| Linux (`.deb`, `.rpm`) | `/opt/ermaster2/bin/ermaster2` |
| Windows | `%LOCALAPPDATA%\ermaster2\ermaster2.exe` |
| macOS | `/Applications/ermaster2.app/Contents/MacOS/ermaster2` |

- The tools are the same as above, plus `open_model` (open an existing `.erm2` file) and `new_model` (create a new file
  for a database). Relative paths start in the AI client's working directory. A file given after `--mcp-stdio` is
  opened at once.
- **Every change is saved at once.** The file is read anew before every step, so changes from the app or by hand are not
  lost. The server has no undo; git, for example, serves for that.
- If the same file is open in the app, the changes appear there like
  [changes from outside](#changes-from-outside-eg-by-an-ai): highlighted, with **Keep** and **Discard**.
- Only `.erm2` files; `.erm` files are imported in the app.
- On **Linux without a desktop** (server, container, CI) the packages install too, without a menu entry; the
  [command line](#command-line) works there as well. Showing, exporting and arranging the diagram needs the system
  libraries libGL, libX11 and libfontconfig. On Debian, Ubuntu and Fedora the installation brings them along; if they are missing, the answer says so.

### Command line

For scripts, CI and AI assistants with a terminal, every package brings a second program, `ermaster2-cli`. It reads and
changes `.erm2` files without a window and without the running app; its texts are in English. The [tutorial](tutorial-cli.en.md)
shows it step by step, by hand and with an AI. The file comes first, then the command.
Here are a few examples; `ermaster2-cli --help` shows the complete reference, `ermaster2-cli <command> --help` that of a
single command:

```bash
ermaster2-cli shop.erm2 new-model postgresql
ermaster2-cli shop.erm2 add-table customer "id bigint primary key" "email text not null unique"
ermaster2-cli shop.erm2 add-table orders "id bigint primary key identity always" "placed_at timestamptz not null default now()"
ermaster2-cli shop.erm2 add-relationship customer orders --on-delete cascade
ermaster2-cli shop.erm2 describe-table orders
ermaster2-cli shop.erm2 generate-ddl --drop-tables --comments=false > schema.sql
ermaster2-cli shop.erm2 import-ddl --sql-file more.sql --dry-run
ermaster2-cli shop.erm2 convert-model sqlite --path shop-sqlite.erm2
ermaster2-cli shop.erm2 compare-model shop-old.erm2
ermaster2-cli shop.erm2 generate-migration shop-old.erm2 > migration.sql
```

| System | Program |
|---|---|
| Linux (`.deb`, `.rpm`) | `/opt/ermaster2/bin/ermaster2-cli` |
| Windows | `%LOCALAPPDATA%\ermaster2\ermaster2-cli.exe` |
| macOS | `/Applications/ermaster2.app/Contents/MacOS/ermaster2-cli` |

The installation does not put the folder on the search path; give the full path or add the folder to `PATH`.

- **Commands** are the [AI's tools](#ai-interface-mcp) with `-` instead of `_`, plus `new-model`; there is no `show_diagram`
  but `export-image`. `ermaster2-cli --help` lists them, `ermaster2-cli <command> --help` explains one.
- **Arguments:** required ones by position, everything else as `--name value` or `--name=value`. Switches such as `--unique`
  need no value, `--not-null=false` switches off. An empty value is written `--comment=`. Options for several
  values are repeated (`--attach-to customer --attach-to orders`).
- **Columns** are written as in SQL: `"name type [not null] [primary key] [unique] [default …] [identity …] [comment '…']"`.
- **SQL** for `import-ddl`, `add-view` and `update-view` may also come from a file (`--sql-file`, `--query-file`) or,
  with `-`, from standard input, in UTF-8.
- **Every change is saved at once**, there is no undo (git, for example, serves for that). With `--dry-run` the command
  only checks and reports. Relative paths start in the current folder.
- **If the file is open in the app**, the app adopts the change like [changes from outside](#changes-from-outside-eg-by-an-ai).
  The command line only knows the file: save unsaved changes in the app first, otherwise the state of the file replaces
  them (undo brings them back).
- **Exit codes:** 0 done; 1 refused, or `validate-model` found errors or a damaged file (warnings and hints do not count); 2 wrong usage;
  3 the file is missing or cannot be read or written; 4 `compare-model` found differences. Error messages go to stderr.
- Output to files and pipes is UTF-8. Windows PowerShell 5.1 reads it in its own code page and drops `"` in arguments;
  for SQL files, prefer `export-ddl` to `>` there.

### Comparing two versions

`compare-model` shows what changed in the schema since an older version, for example the one in git
(in the app: [Compare with an older version](#compare-with-an-older-version)):

```bash
git show HEAD:./shop.erm2 > shop-old.erm2
ermaster2-cli shop.erm2 compare-model shop-old.erm2
```

```
4 difference(s):
~ table customer
  ~ column mail: renamed from email; type varchar(50) → varchar(100)
  + column phone: type varchar(20); not null
  - column fax: type text
+ relationship orders → customer: columns customer_id=id; child table orders; parent table customer; on delete CASCADE
```

- `+` is new, `-` is gone, `~` has changed. With differences the command ends with exit code 4, without any with 0.
- **What reaches the database is compared:** tables, columns, keys, constraints, indexes, relationships, views, policies, comments,
  extensions and own SQL. Positions, colors, notes, categories, cardinalities and export options do not count.
- **Renames** are recognized because tables and columns have a fixed ID in the file. This requires that the new version was edited on from the
  old one. Two separate imports each count their IDs anew: where these contradict the names, the comparison goes by the names and says so.
  What was renamed then appears as removed and added, and a single rename may also be recognized wrongly.
- Both models must be for the same database.

### Migration script

`generate-migration` writes an SQL script from the same two versions that takes a database from the old state to the new one:

```bash
ermaster2-cli shop.erm2 generate-migration shop-old.erm2 > migration.sql
```

For the example above (PostgreSQL):

```sql
/* Draft of a migration, please review: it assumes that the database matches the old model.
   What deletes data or may change it is commented out. */

BEGIN;

/* Removed (deletes data, so commented out) */

-- ALTER TABLE customer DROP COLUMN fax;

/* Schemas and renames */

ALTER TABLE customer RENAME COLUMN email TO mail;

/* Columns */

ALTER TABLE customer ALTER COLUMN mail TYPE varchar(100);
-- phone is NOT NULL without a default: fails if the table has rows.
ALTER TABLE customer ADD COLUMN phone varchar(20) NOT NULL;

/* Foreign keys */

-- Fails if existing data violates it.
ALTER TABLE orders
    ADD FOREIGN KEY (customer_id)
    REFERENCES customer (id)
    ON DELETE CASCADE
;

COMMIT;
```

**The script is a draft: please read it before running it**, and try it on a copy of the database first. ERMaster2 does not run it.

- **Precondition:** the database has the state of the old model. ERMaster2 does not check that. The script addresses constraints without a name by the
  name PostgreSQL gives them; for the others it looks the name up itself when it runs.
- **Commented out** (`-- `) is what deletes data or may change it: removed tables, columns, extensions and schemas, and types that do not hold every old value
  unchanged. Remove the comment signs if that is what you want. Other statements may depend on it; without it the script then fails.
- **Existing data** can make a statement fail, such as `NOT NULL` without a default or a new key; a comment points it out.
  For PostgreSQL and SQLite everything is in one transaction: if something fails, the database stays as it was.
  **MySQL, MariaDB, H2 and Oracle** cannot do that, see below.
- **What depends on a changed column** (views, foreign keys, policies, generated columns) is dropped before and created again after.
  Such views lose their privileges (`GRANT`), so grant them again if needed; materialized ones are filled anew.
- **To be done by hand** is what stands under this heading: changed own SQL at the place where the export has it (new own SQL is part of the
  script), and at the end removed own SQL, table options, constraints as free text and (not for MySQL, MariaDB and SQLite) another order of the columns. The script does not know views and triggers that own SQL creates; if they depend on a changed column, PostgreSQL reports it. MySQL, MariaDB and (for renamed columns and tables) H2, SQL Server and Oracle report it only the next time the view or trigger is used.
- The [options of the SQL export](#sql) stored in the new model apply, for example without foreign keys or comments.
  What exists already by the options of the old model stays.

For **MySQL and MariaDB** there is more to know:

- Neither can roll back changes of the schema. If a statement fails, everything before it stays changed. So make a **backup** first, and decide
  first which of the commented statements are to run. The script changes each table in as few statements as possible.
- It turns on strict mode for its connection (`STRICT_ALL_TABLES`), so that a value that does not fit is an error instead of being changed silently. If the script stops, the mode stays until the connection ends.
- A new column that is `NOT NULL` without a default does not fail: existing rows get 0, empty text and so on. A comment points it out.
- If a check constraint without a name goes, the script creates all unnamed ones of the table again, as the server does not say which is which. Unnamed ones that own SQL
  added are lost by that, so give them names there.
- New and moved columns get the place they have in the model.
- Views that merely use a renamed column or table have to be in the model with an adapted query; the database does not adapt them.

For **H2** there is more to know:

- H2 cannot roll back changes of the schema either: make a **backup** first, and decide first which of the commented statements are to run.
- H2 cannot move a table to another schema. The script creates it anew and copies the rows; dropping the old one stands at the end as a comment. A comment names what is not copied; privileges and triggers do not go over either.
- New columns get the place they have in the model. H2 cannot move existing ones; a comment names the table.
- For check constraints without a name the same holds as for MySQL and MariaDB.

For **SQL Server** there is more to know:

- The script runs in one transaction across all `GO` batches. If anything goes wrong, everything stays as it was and the rest is not run. So always run the whole script, with `sqlcmd` or SQL Server Management Studio. Own SQL has two limits: a `RAISERROR` in it does not stop the script, and statements SQL Server refuses in a transaction (such as `CREATE FULLTEXT CATALOG`) make it fail.
- Privileges, triggers and indexes that exist only in the database or in own SQL do not go over to a table created anew, and privileges are lost when a table changes its schema. A comment names the table.
- `IDENTITY` can neither be added to an existing column nor removed from it. The script creates the table anew and copies the rows; dropping the old one stands at the end as a comment.
- SQL Server cannot convert some types into each other, for example `int` into `date`. The column then has to be created anew and loses its values; the script has that as a comment.
- New columns always stand at the end of the table; a comment names the tables whose order differs from the model.
- For check constraints without a name the same holds as for MySQL and MariaDB.

For **Oracle** there is more to know:

- The script is for `SQL*Plus` or SQLcl. Oracle cannot roll back changes of the schema either: make a **backup** first, decide first which of the commented statements are to run, and use `WHENEVER SQLERROR EXIT` so that it stops at the first error.
- The script changes a type directly only if the new one holds the same kind of values and is larger. Everything else stands in the script as a comment and often works only in an empty column. Types such as `clob`, `blob` and `json` cannot be converted at all; the column then has to be created anew and loses its values.
- An existing column cannot become an identity, and a table cannot change its schema, as schemas are users. The script creates the table anew and copies the rows; dropping the old one stands at the end as a comment. Privileges and triggers do not go over. The script does not create new users, it only names them.
- New columns always stand at the end of the table; a comment names the tables whose order differs from the model.
- For check constraints without a name the same holds as for MySQL and MariaDB.

For **SQLite** there is more to know:

- `ALTER TABLE` can do little in SQLite: rename, append simple columns, drop unused ones. For everything else (type, `NOT NULL`, default, keys, checks, foreign keys, order) the script creates the table anew, copies the rows and drops the old one. For large tables this takes time and space.
- **No values are lost:** a removed column stays in the new table without its constraints. If the new type may change values (`007` becomes 7 in a column for numbers), the old ones stay in a second column `migration_old_…`. The `DROP COLUMN` for both stands in the script as a comment.
- Before dropping, the script checks that all rows are there, that the old table has only columns the old model knows, and that `foreign_keys` is off. Otherwise it takes everything back. So first run any `DROP COLUMN` an earlier script left as a comment.
- In the program `sqlite3`, run it with `sqlite3 -bail file.db < script.sql`: without `-bail` it goes on after an error and still runs later statements. Do not begin a transaction before.
- If rows violate a new foreign key, the script takes everything back. For foreign keys that were there before it only lists such rows.
- **Triggers** on a table created anew are gone. The script names the tables and the own SQL that has to run again because of that.
- SQLite knows comments only as part of `CREATE TABLE`. A changed comment comes along only when the table is created anew for another reason.

## Selecting and editing

- **Click** selects an element, **Shift+click** or **Ctrl+click** extends the selection. **Dragging on an empty area**
  draws a selection frame.
- **Moving:** drag selected tables and notes with the mouse or move them with the **arrow keys** (with Shift in steps of
  10).
- **View:** the mouse wheel scrolls, **Shift+mouse wheel** scrolls horizontally, **Ctrl+mouse wheel** zooms; holding the
  **middle mouse button** drags the canvas; the scrollbars can be dragged too. Menu **View → Show everything**
  (**Ctrl+0**) zooms so that the whole diagram (or the whole category tab) is visible; **View → Actual size**
  (**Ctrl+1**) restores 100 %.

  ![Scrollbars](images/scrollbars-en.png)
- **Context menu:** a **right click** opens a menu for the element under the mouse; an element that is not selected yet
  is selected first.
  - on a **table, view or note** (or the selection): Cut, Copy, Duplicate, Delete, **Align ▸** (from two elements),
    **Fit size to content** (drops the stored width/height), **Categories ▸** (toggles the membership of the selected
    elements, ✓ = all belong to it) and **Create missing FK indexes** if foreign keys of the table have no index;
  - on a **relationship:** Orthogonal, Reset line, Create index (if it is missing), Delete;
  - on the **empty area:** **Paste here** (the copy lands at the clicked place), **New table / New view / New note
    here**, Select all, Show everything;
  - everywhere: Undo, Redo.

  ![Context menu](images/context-menu-en.png)
- **Delete:** **Del** or **Backspace**. When a table is deleted, its relationships, the FK columns created for them in
  other tables and its note connections go with it.
- **Copy, cut, paste, duplicate:** Ctrl+C, Ctrl+X, Ctrl+V, Ctrl+D. Copied are the selected tables and notes with the
  relationships and note connections between them. Pasted elements get new IDs; duplicate names get `_2`, `_3` …
  appended. Pasting several times offsets each copy further. The clipboard holds the diagram fragment as `.erm2` JSON;
  this also allows copying between two running ERMaster2 instances.
- **Undo/redo:** Ctrl+Z, Ctrl+Y. Typing in a field counts as one step.
- **Color:** choose one of the colors in the panel; **…** opens the free color choice. With several elements selected,
  the color applies to all of them.
- **Size:** selected tables have a handle on the right for the width, notes one at the bottom right for width and
  height. Tables cannot be dragged narrower than their content.

### Properties in dialogs

If you prefer to work with dialogs, as in the old ERMaster, choose **Settings → Edit properties → In dialogs**. The side panel
disappears and the diagram gets its room. The choice is remembered.

- A **double click** on an element opens its properties, on a column the table with that column. A double click on the
  **empty canvas** opens those of the model: database, default schema, extensions, own SQL and hints.
- **Enter** does the same for the selected element, and so do **Properties…** in the context menu and **Edit → Properties…**. With
  several elements selected the dialog shows what they have in common, e.g. color and schema.
- In the tab **Columns** the icons **↑**, **↓** and **✕** stand beside **+ Column**: they move or delete the selected column.
- Names in the diagram are changed with **F2** or **Rename** in the context menu when this setting is on.

![Dialog of a table, tab "Columns"](images/properties-dialog-en.png)

A table has the tabs **Columns**, **Indexes**, **Constraints**, **Policies** (PostgreSQL only) and **General** (comment, color,
categories, table options). The list is on the left, the selected element on the right:

![Dialog of a table, tab "Indexes"](images/properties-dialog-indexes-en.png)

A view has the tabs **Query**, **Columns** and **General**:

![Dialog of a view, tab "Query"](images/properties-dialog-view-en.png)

The model has the tabs **General** (database, default schema, extensions), **Own SQL** and **Hints**. A click on the hints in the status bar
opens this tab at once:

![Dialog of the model, tab "Own SQL"](images/properties-dialog-model-en.png)

Relationships, notes and categories have a plain dialog without tabs. In the search bar (Ctrl+F) **Properties…** opens the dialog of the current hit, for own SQL the one of the model.

- Changes show in the diagram at once and are checked at once. **OK** makes **one undo step** of all of them.
- **Cancel** or Esc restores the state before the dialog was opened. If that was a mistake, **Redo** (Ctrl+Y) brings the changes back.
- When a hint or **Select** (schemas) leads from the dialog of the model to another element, the changes made so far are kept as an undo step.
- While a dialog is open, an AI cannot change the model through the AI interface; it is told so. If another program changes the
  file, the dialog closes: your own changes stay as one undo step, those of the file are added as another.

### Aligning

![Align in the panel of a multiple selection](images/align-en.png)

**Snapping while dragging:** when moving, the left edge, the center and the right edge (likewise top, middle, bottom)
snap to the corresponding places of other tables and views as soon as they are within 6 screen points (notes are no
snap targets, but they can snap to tables themselves). Dashed guides show what they snap to. **Ctrl while dragging**
(press it only after starting to drag) suspends snapping; switch it off and on permanently under **Settings → Snap
while dragging**.

**Align buttons:** with at least two tables or notes selected, the panel shows the section **Align** (the same commands
are under **Edit → Align**):

- **Left, Center, Right, Top, Middle, Bottom** align all selected elements at an edge or center.
- **Same width** gives all of them the width of the reference. Tables do not become narrower than their content.
- **Distribute ↔ / ↕** (from three elements): the two outer elements stay where they are; the others are placed in
  their order between them so that all gaps are equal.

The **reference** is the element clicked last (also with Shift+ or Ctrl+click); it has a double selection frame on the
canvas, and the panel names it. After a selection by frame there is no clicked element; then the whole selection is the
reference: **Left** aligns at the leftmost edge, **Center** at the center of the selection, **Same width** takes the
widest. Each command is one undo step.

### Finding

![Find bar with a match outside the visible area](images/search-en.png)

**Edit → Find…** (Ctrl+F) opens a find bar above the canvas. It searches while you type, ignoring upper and lower case,
in

- names, schemas and comments of tables and views, and the queries of views,
- names and comments of columns,
- names of indexes, unique and check constraints (for check constraints also in the condition),
- names, conditions, roles and comments of policies,
- texts of notes and names of relationships,
- names and text of [own SQL](#own-sql).

All matches are highlighted in yellow. The current match is selected and, if needed, brought to the center of the
canvas; for a column match the panel expands the column. The bar shows which match it is, e.g. "3 of 4: Column
invoice.customer_ref".

- **Enter** or **↓**: next match; **Shift+Enter** or **↑**: previous. After the last one it continues with the first.
- **Esc** or **✕** closes the find bar.
- If a match is not in the open category, the view switches to **All**.

## Input checks

![Errors and warnings in the panel of a table](images/model-check-en.png)

ERMaster2 checks the model continuously against its [database](#database). **Errors** (✖, red) would make the SQL fail;
saving and export then ask whether to save or export anyway. **Warnings** (⚠, orange) do not ask, but point to a
probable mistake.

| Error | Example |
|---|---|
| Name missing (table, view, column, index) | column without a name |
| Space at the start or end, control character in the name | `order ` |
| Duplicate name: tables and views in the same schema, columns of a table | two tables `public.item` |
| Index name already taken (indexes, tables and views share the names of a schema) | index `item` next to table `item` |
| PostgreSQL: duplicate constraint name in the table; primary keys and unique constraints also share the names with the schema's tables and indexes | unique constraint `uk_code` in two tables |
| Constraint name too long (MySQL, MariaDB: over 64 characters) | |
| Type missing | empty field **Type** |
| Type invalid | `varchar(x)`, `big int`, `numeric(1)(2)`, `text[` |
| Identity with a type other than smallint, integer, bigint | `text` with identity |
| SQLite: autoincrement not on the single `INTEGER` primary key | autoincrement on `BIGINT` |
| SQLite: type not allowed in a STRICT table, array type, WITHOUT ROWID without primary key | `DATETIME` in STRICT |
| MySQL: unknown type (MySQL has no own types), `varchar` without length, name longer than 64 characters | `uuid`, `varchar` |
| MySQL: `text`, `blob` or `json` in a key, unique constraint, foreign key or normal index | `text` as primary key |
| MySQL: AUTO_INCREMENT on several columns, not as the first column of a key, or together with a default | |
| MySQL: duplicate index name in the table (indexes and unique constraints share the names) | two indexes `by_name` |
| MySQL and MariaDB: duplicate foreign key name in the database | `fk_parent` in two tables |
| MySQL: duplicate check constraint name in the database; MariaDB: a check constraint has the name of another constraint of its table | `positive` in two tables |
| MySQL and MariaDB: a column of a foreign key with ON UPDATE CASCADE/SET NULL or ON DELETE SET NULL appears in a check constraint | `CHECK (customer_id > 0)` with ON DELETE SET NULL |
| MariaDB: `text`, `blob` or `json` in the primary or a foreign key; the other MySQL errors apply too | `text` as primary key |
| H2: name of a constraint twice in the schema (all constraints of a schema share their names); index name twice in the schema | check constraint `positive` in two tables |
| H2: `clob` or `blob` in a key, unique constraint, foreign key or index | `clob` as primary key |
| Oracle: name longer than 128 bytes; name of a constraint twice in the schema; name of a primary key or unique constraint the same as an index | check constraint `positive` in two tables |
| Oracle: index or unique constraint with the same columns as another index, the primary key or a unique constraint | index on `id` next to the primary key `id` |
| Oracle: `clob`, `blob`, `json`, `vector` or `xmltype` in a key, unique constraint, foreign key or index | `clob` as primary key |
| Oracle: identity on several columns of a table or together with a default; default `''` with NOT NULL | |
| Oracle: foreign key column with another base type than the referenced column | `varchar2(10)` → `number(10)` |
| SQL Server: name longer than 128 characters; name of a constraint twice in the schema, also against tables and views; name of a primary key or unique constraint the same as an index of its table | check constraint `customer` next to the table `customer` |
| SQL Server: `(max)` type, `text`, `ntext`, `image`, `xml`, `json`, `vector`, `geography` or `geometry` in a key, unique constraint, foreign key or index | `nvarchar(max)` as primary key |
| SQL Server: IDENTITY on several columns of a table or together with a default; more than one index with the method clustered | |
| SQL Server: foreign key column with another type (also another length) or another collation than the referenced column | `varchar(20)` → `varchar(10)`, `int` → `bigint` |
| SQL Server: ON DELETE/UPDATE CASCADE or SET NULL on the table itself or as a cycle or second path to a table | self-reference with ON DELETE CASCADE |
| SQL Server: default `TRUE` or `FALSE` (instead of `1` or `0`) | |
| Index uses something its method does not support: UNIQUE, several elements, INCLUDE, DESC | UNIQUE with gin, two columns with hash |
| Index option unknown, out of its range or not in the form `name = value` | `fillfactor = 5`, `lists` with hnsw |
| pgvector: column type does not match the method, missing or too large dimension, missing or unsuitable operator class | hnsw on `vector` without dimension, `vector_l1_ops` with ivfflat |

| Warning | Example |
|---|---|
| unknown type (own type or extension?) | `isbn`, `geometry(Point, 4326)`, `public.mood` |
| name needs quotes in SQL (upper case, special characters, reserved word); Japanese names and lower-case umlauts need none (`顧客`, `größe`), in H2 and Oracle only `ß` and upper-case umlauts do | `Mail Address`, `order`, `ステータス・区分` |
| name longer than 63 bytes (PostgreSQL truncates it), constraints too | |
| MySQL and MariaDB: a foreign key has the name of an index of its table; without a fitting index the database creates one with the foreign key's name, which is then a duplicate | foreign key and index `by_customer` |
| a table without a schema has the name of one in the usual schema, and the diagram has no [default schema](#default-schema): in the current schema of the connection they may be the same | `customer` next to `public.customer` |
| H2: a foreign key from a table with a schema to one without, and the diagram has no [default schema](#default-schema): H2 looks for the table in `public` | `sales.invoice` → `customer` |
| PostgreSQL: policy without a condition; policies without row-level security enabled; row-level security without a permissive policy | |
| element is skipped on export | index without columns, view without query, empty check constraint |
| foreign key column does not match the type of the referenced column | `text` → `bigint` |
| the database lacks something, the export leaves it out | schema, index method `gin`, index options or DEFERRABLE in a SQLite model, index on `lower(email)` with MariaDB or H2, ON UPDATE with Oracle |
| Oracle: default `''` (Oracle stores it as NULL) | |
| SQL Server: unique constraint or unique index (without WHERE) over columns that may be NULL: SQL Server admits only one NULL | `email nvarchar(200)` with UNIQUE |
| SQL Server: type only from a newer version | `json` and `vector` only from SQL Server 2025 |

Known types (PostgreSQL) include the common spellings: `int`, `int8`, `character varying(20)`,
`timestamp(3) with time zone`, `double precision`, `interval day to second`, arrays such as `text[]` or `bigint ARRAY`,
plus the types of pgvector (`vector(n)`, `halfvec(n)`, `sparsevec(n)`) and `citext`, `hstore` and `ltree`.
ERMaster2 checks views only for their names; their columns are derived from the query.

Where the findings appear:

- in the panel of the table or relationship concerned (more than two are folded into one line with their number, a click
  unfolds them); the input field with the error has a red border,
- as a number in the status bar; a click on it opens the overview with the hints,
- in the overview (nothing selected) under **Hints**, together with the [foreign keys without an index](#hint-foreign-keys-without-an-index)
  (the first 100 of each kind, errors first);
  a click shows the place, expands the column and puts the cursor into the field,
- in the question when saving and exporting, and in the SQL export window.

## Tables and columns

The tool **Table** creates a table `table1`, `table2` … with a primary key `id` by a click on the canvas (PostgreSQL:
`bigint`, identity; MySQL: `bigint`, `AUTO_INCREMENT`; SQLite: `INTEGER`).

In the panel of a table:

- **Name, Schema, Comment, Color.** An empty schema means the [default schema](#default-schema) of the
  diagram, which the field names in gray. SQLite has no schema, but the check boxes
  **STRICT** and **WITHOUT ROWID** (see [Database](#database)).
- **Categories:** a check box for each category the table belongs to (only visible if there are categories).
- **Columns:** per row **PK**, **Name**, **Type** (as written in the database, e.g. `varchar(128)`, `bigint[]`,
  `jsonb`), **NN** (NOT NULL) and **U** (UNIQUE). Primary key columns appear in golden brown, foreign key columns in teal.
  **+ Column** inserts a new column after the expanded one and puts the cursor into its name field. Its type is at first a text type of the database, for example `text` (PostgreSQL) or `varchar2(255)` (Oracle).
- **Default names** such as `table1`, `view2`, `column3` or `Category 1` are fully selected when you click into them
  (and after **+ Column**): typing replaces them. For names of your own, a click just places the cursor as usual.
- **Types:** **▾** at the right of the field **Type** or **↓** shows all types sorted by name: the built-in ones of the database and
  those already used in the diagram, including the length such as `varchar(128)`. With an empty field the list opens by itself.
  While typing, the matching types remain; names that start with the text come before names that only contain it (`tz` finds
  `timestamptz`). The likeliest one is marked, preferably one the diagram already uses. **↑/↓**
  choose, **Enter** or **Tab** take the type, a **click** takes it too, **Esc** closes the list. Own types can still be
  typed freely.

![Type completion](images/type-completion-en.png)

![All types](images/type-list-en.png)

- **Column details:** a click on a row expands it:
  - **Default** as a value (written as a literal, e.g. `medium` → `'medium'`) or, with the check box **SQL**, as an
    expression (e.g. `now()`, `'{}'::jsonb`).
  - **Identity** (PostgreSQL, H2, Oracle): `ALWAYS` or `BY DEFAULT`. Only available for `smallint`, `integer` and `bigint` (also
    `int`, `int8` …; in H2 also `tinyint`; in Oracle with `number` and `float`, one column per table), not for arrays and not for `serial` types, which count by themselves. If the type of an identity
    column is changed later, the identity stays and the check reports an error; the choice can then be set to **none**.
  - **Autoincrement** (SQLite): `AUTOINCREMENT` on the single `INTEGER` primary key. (MySQL, MariaDB): `AUTO_INCREMENT`
    on one integer column per table, which must be the first column of a key or index. (SQL Server): `IDENTITY` on
    integers and `decimal`/`numeric` without decimal places, one column per table, not together with a default.
  - **Comment**
  - The icons **↑**, **↓** and **✕** in a line of their own right below the column move or delete it.

![Editing an index in the panel](images/index-editor-en.png)

- Indexes and constraints have a section of their own with their number once there are any; the buttons for adding the
  others share one row below.
- **Indexes (+ Index):** name, UNIQUE, method (btree, hash, gin, gist, brin, spgist; with
  [pgvector](#vectors-pgvector) also hnsw and ivfflat), elements as a column or an expression (e.g. `lower(name)`) with
  operator class and DESC, **INCLUDE** columns, **WHERE** for partial indexes, **NULLS NOT DISTINCT**, **Options
  (WITH)** such as `fillfactor = 90`, and comment. What the chosen method cannot do (UNIQUE with gin, several elements
  with hash, an unknown option …) is reported by the [check](#input-checks) right below the index. For SQLite: name,
  UNIQUE, elements with DESC, WHERE and comment. For MySQL: name, UNIQUE, method (btree, fulltext, spatial), elements
  with DESC and comment.
- **Unique constraints (+ Unique):** over several columns, optionally named; for PostgreSQL also NULLS NOT DISTINCT and
  DEFERRABLE.
- **Check constraints (+ Check):** condition as SQL, e.g. `price >= 0`.
- **Policies (+ Policy)** and row-level security (PostgreSQL): see [Row-level security](#row-level-security-postgresql).
- **Free-text constraints (+ Free text):** any constraint text, e.g. `EXCLUDE USING gist (…)`.
- **Table options** (PostgreSQL): text after the closing bracket of `CREATE TABLE`, e.g. `WITH (fillfactor = 90)`.

### Row-level security (PostgreSQL)

![A policy in the panel, beside it the table marked RLS](images/row-security-en.png)

With row-level security a role sees and changes only the rows a policy allows it.

- **+ Policy** creates a policy; the first one switches row-level security of the table on. Such a table carries the mark **RLS** at the right of its
  title.
- **Row-level security enabled** (`ENABLE`): policies have no effect without this switch. Enabled but without a policy, the table is closed for
  everyone row-level security applies to. **Also for the owner** (`FORCE`): otherwise the owner of the table sees everything. Superusers and roles
  with `BYPASSRLS` always see everything.
- A policy has a **name**, a **command** (`ALL`, `SELECT`, `INSERT`, `UPDATE`, `DELETE`), **roles** (separated by commas; empty = everyone),
  **USING** (which existing rows) and **WITH CHECK** (which new or changed rows; empty = as USING) and a comment. The panel shows only the conditions
  the command knows.
- A row is allowed if **one** of the normal policies holds. Of the **restrictive** ones (`RESTRICTIVE`) **all** have to hold besides; alone they allow
  nothing.
- The export does not create the roles. If the script should have them, write them as [own SQL](#own-sql), and so for functions a condition
  calls. The policies stand at the very end of the script, so they may use everything created before.
- **Views** read with the rights of their owner and so bypass the policies of the tables where these do not apply to the owner. The switch
  **Read with the rights of the caller** (`security_invoker`, from PostgreSQL 15) in the panel of the view prevents that.
- The [check](#input-checks) reports duplicate names, conditions the command does not know, policies without a condition, policies without
  row-level security enabled, and tables for which no policy allows anything. Only the database checks the conditions themselves.

### Vectors (pgvector)

![HNSW index with operator class and options](images/pgvector-index-en.png)

For similarity search with embeddings, ERMaster2 knows the PostgreSQL extension
[pgvector](https://github.com/pgvector/pgvector):

- **Types:** `vector(n)` (up to 16000 dimensions), `halfvec(n)` (half precision, up to 16000), `sparsevec(n)` (sparse)
  and `bit(n)` for binary vectors. Type completion suggests them, also as arrays (`vector(3)[]`).
- **Indexes:** method **hnsw** or **ivfflat**, exactly one column (or an expression such as
  `embedding::halfvec(1536)`), plus the **operator class** for the distance measure: `vector_l2_ops` (Euclidean),
  `vector_ip_ops` (inner product), `vector_cosine_ops` (cosine), `vector_l1_ops`, likewise `halfvec_…` and
  `sparsevec_…`, for `bit` `bit_hamming_ops` and `bit_jaccard_ops`. Typing in the field **Op. class** shows the classes
  that match the method and the column's type. hnsw always needs an operator class; ivfflat takes `vector_l2_ops`
  without one.
- **Options (WITH):** hnsw `m` (2–100) and `ef_construction` (4–1000), ivfflat `lists` (1–32768), e.g.
  `m = 16, ef_construction = 64`.
- **Limits** that the check reports: the column needs a dimension (`vector(1536)`, not `vector`); hnsw and ivfflat index
  `vector` up to 2000, `halfvec` up to 4000 and `bit` up to 64000 dimensions; ivfflat cannot index `sparsevec`; UNIQUE,
  DESC, INCLUDE and several elements are not available for either. Not checked is that `ef_construction` must be at
  least twice `m`.
- **Export:** if the model uses pgvector, the script starts with `CREATE EXTENSION IF NOT EXISTS vector;` (option
  **Create extensions**). The extension must be installed on the server, e.g. with the Docker image `pgvector/pgvector`.

  ![SQL export with pgvector](images/sql-export-pgvector-en.png)
- **Import** from the database and from `pg_dump` scripts takes over vector columns and hnsw/ivfflat indexes with
  operator class and options; `public.vector(3)` from `pg_dump` becomes `vector(3)`.

### Tables from a spreadsheet

**Edit → Insert tables from a spreadsheet…** creates tables and columns from cells copied in Excel or LibreOffice,
e.g. from a data catalog. One row describes one column.

![Tables from a spreadsheet](images/tsv-insert-en.png)

- **Pasting:** copy the cells, open the dialog, paste into the text field with Ctrl+V. If the clipboard already holds
  copied cells when the dialog opens, they are in the field already. Cell borders (tabs) appear as `→`.
  Without a header row, a row without cell borders counts as a table name; with spaces or special characters (a link, a sentence) it is skipped.
- **Header row:** if the first row names at least two fields, it counts as a header row; the order is then free, and
  unknown columns are ignored. Recognized are (German or English, case does not matter): **Table**, **Schema**,
  **Column** (also *Name*, *Field*), **Logical name**, **Type** (*Data type*), **Length**, **Scale**, **NN**
  (*NOT NULL*, *Required*) or **Nullable**, **PK** (*Primary key*), **Unique**, **Default** and **Comment**
  (*Description*). Without a header row the order is table, column, type, NOT NULL, primary key, default, comment.
  The Japanese headings of a table definition sheet (テーブル定義書) are recognized too, e.g. テーブル名, カラム名
  (*物理名*, *列名*, *項目名*), 論理名, データ型, 桁数, 必須, 主キー, デフォルト (*初期値*) and 備考.
- **Table name:** an empty table cell means "the same table as in the row above". Rows before the first table name go
  into the table in the field **Table for rows without a table name**; if exactly one table is selected when the dialog
  opens, it is there already. This way, columns can also be added to an existing table. `schema.table` is allowed for
  databases with schemas; without a schema, the [default schema](#default-schema) holds.
- **Values:** length and scale are appended to the type (`varchar` + `200` → `varchar(200)`). Yes/no fields understand
  `x`, `ja`, `yes`, `1`, `✓`, `○` and empty, `nein`, `no`, `0`, `×`. A default in `'…'` or as a word becomes a value; numbers,
  function calls, `true`/`false` and `CURRENT_…` become an expression. Logical name and comment together make the
  comment.
- **Preview:** below the text field it says which fields were recognized, which tables are created and which get new
  columns. Rows with problems (no table, no column name, column exists already, unclear yes/no value, view as target)
  are marked with their row number. **Existing columns stay unchanged.**
- **Insert** creates everything in one step (Ctrl+Z undoes it). New tables appear below the diagram, new columns at the
  end of their table; the tables concerned are selected afterwards.

### Hint: foreign keys without an index

![Hint about a foreign key without an index](images/fk-index-hint-en.png)

PostgreSQL and SQLite create no index for foreign key columns (MySQL does, so there is no such hint there). Without an
index, every delete or change of a key in the parent table scans the whole child table, and joins over the foreign key
become slow. ERMaster2 points this out:

- in the panel of the child table and of the relationship, e.g. "orders(customer_id) → customer: no index on the
  foreign key columns",
- in the overview (nothing selected) under **Hints** with the foreign keys concerned (at most 100); a click on a hint shows the table.

**Create index** creates a B-tree index `<table>_<columns>_idx` on the foreign key columns and expands it in the panel;
**Create all indexes** in the overview does this for all hints in one step (undo with Ctrl+Z).

What counts as an index is anything that starts with exactly the foreign key columns (in any order): the primary key, a
unique constraint, a UNIQUE column or an index with method btree (or hash for one column). Partial indexes (**WHERE**)
and expressions do not count.

## Views

The tool **View** creates an empty view `view1`, `view2` … by a click. Views look like tables, but with a teal header
and the label "view". Tables and views share their names, as in PostgreSQL.

![View in the panel](images/view-en.png)

In the panel of a view:

- **Name, Schema, Comment, Color, Categories** as for tables.
- **Materialized:** generates `CREATE MATERIALIZED VIEW`. The result is stored and updated with
  `REFRESH MATERIALIZED VIEW`.
- **Read with the rights of the caller** (PostgreSQL from 15): generates `WITH (security_invoker = true)`, see [Row-level security](#row-level-security-postgresql).
- **Query (SQL after AS):** the view's query, e.g. `SELECT … FROM … WHERE …`. A final semicolon is allowed.
- **Columns:** are **derived from the query automatically** and updated while you type, and also when a table read by
  the query changes:
  - **Names** as in PostgreSQL: the alias (`AS …`), otherwise the column name, for functions their name (`count`),
    otherwise `?column?`.
  - **Types** from the tables and views of the diagram that the query reads (`FROM`, `JOIN`, subqueries, `WITH`); `*`
    and `t.*` are resolved. With PostgreSQL also from functions that the model's [own SQL](#own-sql) creates and that return a table, `TABLE (…)` or a plain
    type (`FROM open_tickets('new') t`). Column aliases (`FROM t AS x(a, b)`) rename the columns. Casts (`::date`), `count`, texts and numbers give a type too. Where no type follows (e.g.
    `sum(…)`, `CASE`), the type field stays free for entering one.
  - **Comments** are entered per column; they are kept by column name, even when the query changes.
  - Hints appear as warnings below, e.g. about tables that are not in the diagram, functions with an unknown result, or duplicate column names.
  - If the query cannot be analyzed (syntax error, `*` on an unknown table), the columns stay unchanged and can be
    maintained by hand (**+ Column**).
  - In the SQL export, only the column comments produce statements of their own (`COMMENT ON COLUMN`).
- Views **cannot take part in relationships**, because views have no foreign keys. The relationship tools refuse them
  with a message. Note connections and categories work as for tables.
- When importing from `.erm`, views are taken over with name, comment, query, columns and position; the columns are
  derived from the query right away.

## Relationships

Relationships are foreign keys: the **child table** references the **parent table**. They are drawn in IE notation
(crow's foot on the child side).

**Connecting with the mouse** (applies to all relationship tools and to **Connect note**): either **click** the parent
table first and then the child table – after the first click a line follows the mouse – or **drag** from one to the
other. **Esc**, switching the tool or a click on an empty area cancels. A second click on the same table does not
create a self relationship; there is the tool **Self relationship** for that.

### 1:N relationship

Connect the parent and the child table with **1:N relationship**. For each primary key column of the parent table, the
child table gets an FK column `<parent>_<column>` (e.g. `project_id`) right after its primary key, NOT NULL and with the
base type (`bigserial` → `bigint`). The parent table needs a primary key.
If the name is taken, for example by a second relationship to the same parent table, the role is numbered:
`project2_id`, `project3_id` … (with a multi-column key, all columns of the relationship get the same number).

### Self relationship

Click on a table with **Self relationship**. The FK column is called `parent_<column>`, may be NULL, and the parent side
is `0..1` (e.g. for tree structures). Further self relationships of the same table get `parent2_<column>`,
`parent3_<column>` ….

![Two self relationships, one of them enlarged](images/self-relationship-en.png)

- The line is a rectangular loop, by default at the bottom right of the table. Several self relationships of the same
  table lie inside one another, each further one a little further out; each can be clicked on its own.
- A selected loop has a handle at its outer corner. Dragging makes the loop larger or smaller; dragging the corner to
  another side of the table (e.g. to the top left) puts the loop around that corner. A double click on the handle or
  **Reset** restores the standard loop. When the table is moved, the loop moves along.

### Relationship over existing columns

For foreign keys on columns that already exist in the child table. Connect the parent and the child table with
**Relationship over columns**; then a dialog opens:

![Assigning columns](images/existing-columns-dialog-en.png)

- **References:** primary key, unique constraint, unique column or unique index of the parent table. Offered is only
  what PostgreSQL accepts as the target of a foreign key (no `DEFERRABLE` constraints, no indexes with expressions or
  WHERE).
- **Assignment:** choose a column of the child table for each referenced column. ERMaster2 suggests matching columns
  (`<parent>_<column>`, also without an underscore such as `customerId`, otherwise the same name outside the table's own
  primary key).
- **Checks:** incomplete assignments, columns used twice and an identical relationship that already exists prevent
  creating it. Differing types are only shown as a hint.
- **Cardinality:** parent `1` if all FK columns are NOT NULL, otherwise `0..1`; child `0..1` if the FK columns are
  unique in the child table (e.g. 1:1 over the primary key), otherwise `0..n`.
- Such relationships **create no columns** and leave the columns in place when deleted.

### N:M relationship

Connect the two tables with **N:M relationship**. In the middle between them the junction table `<a>_<b>` (e.g.
`project_task`) is created, with a 1:N relationship from each of the two tables.

![N:M with junction table](images/many-to-many-en.png)

- The FK columns together form the **primary key** of the junction table, so each pair occurs only once.
- Both foreign keys have **ON DELETE CASCADE**: when a row on one side is deleted, its assignments disappear.
- A table with itself is possible too (e.g. `person_person` with `person_id` and `person2_id`).
- Both tables need a primary key. Ctrl+Z undoes everything in one step.

### Editing a relationship

![Selected relationship with an orthogonal line](images/orthogonal-en.png)

- A selected relationship highlights the columns involved: referenced ones in yellow, FK columns in teal.
- **Constraint name** (empty: assigned by the database), **ON UPDATE**, **ON DELETE**, cardinality **Parent** and
  **Child**.
- **Delete FK columns with the relationship:** decides whether deleting the relationship also removes its FK columns.
  The check box is set for 1:N, self and N:M relationships, not for relationships over existing columns.
- **Routing:** small circles on the segment midpoints pull out a new bendpoint; bendpoints can be moved, and a double
  click removes them. **Orthogonal** squares the line as it is drawn: each piece becomes horizontal or vertical,
  whichever it is closer to, and the bendpoints move only as far as the nearest right angle. So a line can be drawn
  roughly at right angles and then aligned neatly with **Orthogonal**. Without bendpoints, **Orthogonal** computes a
  route from the position of the tables (straight or with two bends). **Reset** restores the straight connection.

## Notes

- The tool **Note** creates a note by a click. Text, color and categories are in the panel; the size can be changed with
  the handle at the bottom right. Lines that are too long are wrapped at spaces; a word that does not fit on a line,
  and text without spaces (Japanese, Chinese), also between characters. Closing punctuation such as "、" and "。" never
  starts a line.
- **Connect note:** connect a note with a table or another note (click or drag, in either direction). A dashed line is
  created. Table to table, an element with itself and duplicate connections are refused. The line can be clicked and
  removed with **Del** or **Delete connection**; it also disappears when one of its ends is deleted. Note connections
  have no effect on the SQL.

![Note connected to a table](images/note-connection-en.png)

## Categories

Categories are named partial views of the diagram, e.g. for subject areas.

![Category in the overall view](images/category-all-en.png)

- **Creating:** draw a frame with the tool **Category**. This creates "Category 1" with all tables and notes that lie
  completely inside the frame. The area of the category then follows its content.
- **Selecting and moving:** in the tab "All", via the title strip of the category (the colored bar with its name and
  the grip dots ⠿) or its frame; there the mouse pointer turns into the move cross. Dragging moves the category together
  with its content. The free area inside the category stays free for frame selection.
- **Changing membership:** set the check boxes under **Categories** in the panel of a table or note, or remove an element
  with **✕** in the panel of the category. An element can belong to several categories.
- **Panel of the category:** name, color, list of members. **Fit area to content** is available for categories with a
  fixed area (e.g. from imported `.erm` files). **Delete category** removes only the category; its content stays.

![Tab of a category](images/category-tab-en.png)

- **Tabs:** below the canvas are "All" and one tab per category with its color and number of elements. A category tab
  shows only its tables and notes. With nothing selected there, the panel shows the category. If the content of the tab
  is not completely within the visible part when switching, the view jumps to its beginning (top left).
- **Working in the tab:** whatever is created, pasted or duplicated in the tab of a category (also the junction table of
  an N:M relationship) belongs to this category automatically.
- Relationships to tables outside the category are not drawn in the tab; the FK columns stay marked in teal, though.

## Export

Before every export the model must be **saved**: with unsaved changes (other than to the options of the SQL export) ERMaster2 asks **Save and export** or **Cancel**.
If the model has errors, ERMaster2 asks once: when saving (**Save anyway**) or, if the model is saved already (e.g. a
file just opened), with **Export anyway**.

### SQL

**File → Export → SQL (PostgreSQL)…**, **SQL (MySQL)…**, **SQL (MariaDB)…**, **SQL (SQLite)…**, **SQL (H2)…**, **SQL (Oracle)…** or **SQL (SQL Server)…** (Ctrl+Shift+E) opens a window
with options on the left and a live preview on the right. The options depend on the database and belong to the
model.

![SQL export with preview](images/sql-export-en.png)

| Option (PostgreSQL) | Effect |
|---|---|
| Drop tables first | `DROP VIEW` / `DROP MATERIALIZED VIEW` / `DROP TABLE IF EXISTS … CASCADE` before creating |
| Create extensions | `CREATE EXTENSION IF NOT EXISTS …` at the beginning; only offered if the model needs [extensions](#extensions-postgresql) |
| Create schemas | `CREATE SCHEMA IF NOT EXISTS` for all schemas used except `public` |
| Foreign keys | `ALTER TABLE … ADD FOREIGN KEY` |
| Indexes | `CREATE INDEX` |
| Comments | `COMMENT ON` for tables, views, columns and indexes |
| Own SQL | the blocks of [own SQL](#own-sql); only offered if the model has some |
| serial as IDENTITY | `bigserial` becomes `bigint GENERATED BY DEFAULT AS IDENTITY` |

- The order in the script is: extensions, schemas, tables, indexes, foreign keys, views, comments, row-level security. [Own SQL](#own-sql) stands
  before the tables, before the views and at the end. Views are in the
  order of the diagram, so that a view can use a view created before it. Views without a query are skipped with a
  comment in the script. Indexes come before the foreign keys, because a foreign key may reference a unique index.
  Whoever switches off the option **Indexes** has to create such indexes beforehand.
- **Save…** writes the script to a file, **Copy to clipboard** copies it.
- The window stays open while you go on working and shows all errors and warnings on the left; a click closes the
  window and shows the place. As long as the model has **unsaved changes**, **Save…** and **Copy to clipboard** are
  disabled; **Save model** catches up on saving (asking first if there are errors).

![SQL export with an error](images/sql-export-errors-en.png)
- The chosen options are stored in the `.erm2` file: whoever opens it gets the same SQL, also in the
  [web editor](#web-editor) and through an AI. A new model starts with the defaults. A changed option is a change of the
  model that can be undone and has to be saved; you can still export at once.

**SQLite:**

![SQL export for SQLite](images/sql-export-sqlite-en.png)

| Option (SQLite) | Effect |
|---|---|
| Drop tables first | `DROP VIEW` / `DROP TABLE IF EXISTS` before creating, child tables before their parent tables |
| Foreign keys | `FOREIGN KEY … REFERENCES …` inside `CREATE TABLE` (SQLite cannot add them later) |
| Indexes | `CREATE INDEX` |
| Comments | `--` comments: in `CREATE TABLE` after the column (SQLite stores them with it), before views and indexes |

- With foreign keys the script starts with `PRAGMA foreign_keys = ON;`: SQLite only checks foreign keys when this is
  switched on for the connection in question.
- The tables may be in any order, because SQLite checks references only when data is written.
- Expressions as defaults are in brackets (`DEFAULT (CURRENT_TIMESTAMP)`), as SQLite requires.

**MySQL:**

![SQL export for MySQL](images/sql-export-mysql-en.png)

| Option (MySQL) | Effect |
|---|---|
| Drop tables first | `DROP VIEW IF EXISTS` / `DROP TABLE IF EXISTS`, framed by `SET FOREIGN_KEY_CHECKS = 0/1` |
| Foreign keys | `ALTER TABLE … ADD FOREIGN KEY` (MySQL creates an index for it itself if none fits) |
| Indexes | `CREATE INDEX`, `CREATE FULLTEXT INDEX`, `CREATE SPATIAL INDEX` |
| Comments | `COMMENT '…'` on columns, tables (`COMMENT = '…'`) and indexes; views have no comments in MySQL |

- The order is as for PostgreSQL: tables, indexes, foreign keys, views.
- A default value becomes a literal (`DEFAULT 'new'`); for `text`, `blob` and `json` it is in brackets
  (`DEFAULT ('new')`), because MySQL only allows expressions there. Expressions such as `CURRENT_TIMESTAMP` for
  `datetime`, and numbers, stay as they are; other expressions go into brackets.
- Backslashes in texts are doubled (`'C:\\data'`), because MySQL reads `\` in strings as an escape character.

**MariaDB:** options and structure as for MySQL. Defaults are written without brackets also for `text` and `json`;
indexes on expressions are missing (MariaDB has none).

**H2:**

![SQL export for H2](images/sql-export-h2-en.png)

| Option (H2) | Effect |
|---|---|
| Drop tables first | `DROP VIEW` / `DROP TABLE IF EXISTS … CASCADE` before creating |
| Create schemas | `CREATE SCHEMA IF NOT EXISTS` for all schemas used except `PUBLIC`, at the very beginning |
| Foreign keys | `ALTER TABLE … ADD FOREIGN KEY` (H2 creates an index for it itself) |
| Indexes | `CREATE INDEX`, `CREATE HASH INDEX`, `CREATE SPATIAL INDEX`, `CREATE UNIQUE NULLS NOT DISTINCT INDEX` |
| Comments | `COMMENT ON` for tables, views, columns and indexes |

- The schemas come before the drops, because H2 refuses `DROP … IF EXISTS` in a missing schema. Otherwise the order is
  as for PostgreSQL: tables, indexes, foreign keys, views, comments.
- The script runs e.g. with `RUNSCRIPT FROM 'model.sql'` or in the H2 console.

**Oracle:**

![SQL export for Oracle](images/sql-export-oracle-en.png)

| Option (Oracle) | Effect |
|---|---|
| Drop tables first | `DROP VIEW` / `DROP MATERIALIZED VIEW IF EXISTS`, `DROP TABLE IF EXISTS … CASCADE CONSTRAINTS PURGE` before creating |
| Foreign keys | `ALTER TABLE … ADD FOREIGN KEY` (Oracle creates no index for it) |
| Indexes | `CREATE INDEX`, `CREATE UNIQUE INDEX`, `CREATE BITMAP INDEX`; the index is in the schema of its table |
| Comments | `COMMENT ON` for tables, views, materialized views and columns; comments on indexes as a `--` line |

- The order is as for PostgreSQL: tables, indexes, foreign keys, views, comments. The export does not create schemas
  (they are users in Oracle); a comment at the start names them.
- Every statement ends with `;`. The script runs in SQL*Plus or SQLcl (`@model.sql`) or as a script in SQL Developer.
  In SQL*Plus, first `SET DEFINE OFF` if texts contain a `&`, and `SET SQLBLANKLINES ON` if comments contain empty lines.

**SQL Server:**

![SQL export for SQL Server](images/sql-export-sqlserver-en.png)

| Option (SQL Server) | Effect |
|---|---|
| Drop tables first | first removes the foreign keys pointing to the tables (through `sys.foreign_keys`), then `DROP VIEW IF EXISTS` and `DROP TABLE IF EXISTS` |
| Create schemas | `IF SCHEMA_ID(N'…') IS NULL EXEC(N'CREATE SCHEMA …')`, except for `dbo` |
| Foreign keys | `ALTER TABLE … ADD FOREIGN KEY` |
| Indexes | `CREATE [UNIQUE] [CLUSTERED] INDEX … INCLUDE (…) WHERE … WITH (…)` |
| Comments | `sp_addextendedproperty` with `MS_Description` for tables, views, columns and indexes |

- The script starts with `SET ANSI_NULLS ON` and `SET QUOTED_IDENTIFIER ON`, so that names in double quotes work. Each
  view stands in a batch of its own between `GO` lines (SQL Server wants `CREATE VIEW` at the start of a batch).
  Otherwise the order is as for PostgreSQL: tables, indexes, foreign keys, views, comments.
- The script runs e.g. with `sqlcmd -i model.sql`, in SQL Server Management Studio or in Azure Data Studio.

### Images

**File → Export → Image (PNG)…** or **Image (SVG)…** saves the diagram as an image. Exported is what the active tab shows: the
whole diagram or a category. PNG is generated at double resolution. Images are always light, even if the app is shown
dark, so that they look the same in documentation.

## Web editor

The web editor opens `.erm2` files, ERMaster files (`.erm`) and SQL scripts in the browser, without installation, for viewing and editing as in the app.
It is a **beta**: usable, but younger than the app and with fewer features. Please report what does not work as an
[issue](https://github.com/retsb/ermaster2/issues), and keep a copy of important models.
A file you open or drop onto the page stays on your computer; it is not uploaded. The same goes for pasted SQL.

**Demo:** <https://retsb.github.io/ermaster2/viewer/?file=shop.erm2> shows the sample model `samples/shop.erm2`.

![Web editor](images/web-viewer-en.png)

- **Menu:** **File**, **Edit**, **View**, **Settings** and **Help** as in the app. The name of the model stands at the right, with * while there are unsaved
  changes.
- **Open:** **File → Open…** or drop the file onto the page. With `?file=<address>` in the page's address, a file
  is opened right when the page loads, e.g. one that lies next to the page on the same server. For an SQL file, `&database=<database>`
  (`postgresql`, `sqlite`, `mysql`, `mariadb`, `h2`, `oracle` or `sqlserver`) makes the model without asking for the database.
- **Paste SQL:** **File → Paste SQL…** makes a new model of pasted `CREATE TABLE` statements and arranges the tables. The database is recognized from the SQL and can be
  changed. A `.sql` or `.ddl` file is opened with **File → Open…** or dropped onto the page. While the dialog is open, its content goes
  into the text field; further files, dropped one after another, are added at the end. The same is read as by the [import in the app](#import-from-an-sql-file);
  a click on **… import notes** in the status bar shows what was not taken over. Views whose script names no columns have none in the browser; the app adds them when it
  opens the model. The [website](https://retsb.github.io/ermaster2/#sql) has a text field for it, too: it hands the SQL to the web editor inside the browser, without uploading it.
  If you have no script, there is a query for every database below the text field; paste its result there or into the dialog. **No script at hand? …** in the dialog leads to them. Of a long script the dialog shows only the beginning; a dump with much data takes a few seconds.

  ![Paste SQL](images/sql-paste-en.png)
- **Save:** in Chromium browsers (Chrome, Edge …) **File → Save** writes to the file you opened; the browser asks for permission the first time. If another program
  has changed the file meanwhile, the page asks before overwriting it. Firefox and Safari do not let pages write to files: there, every save puts the model into the
  downloads as a new file. A model opened by a link gets a place on your computer when it is saved for the first time.
- **Unsaved changes:** before another model takes the place of the open one, the page asks, as the app does. When the page is closed, the browser itself asks.
- **ERMaster files (`.erm`)** are read as in the app and saved as `.erm2`. A click on **… import notes** in the status bar shows what was left out or reinterpreted.
  The columns of views stay as stored in the file; only the app derives them from the query.
- **Viewing and editing:** palette, canvas, properties, search and [keyboard shortcuts](#keyboard-shortcuts) as in the app; the browser keeps Ctrl+N, Ctrl+T and
  Ctrl+W for itself. If it asks at **Edit → Paste** whether the page may read the clipboard, **Ctrl+V** works without the question.
- **Other versions:** [comparing with an older version](#compare-with-an-older-version), tracking changes and the migration script as in the app; the script lands in the
  downloads. While tracked changes would be lost, the browser also asks when the page is closed.
- **[Save for another database](#save-for-another-database):** as in the app. In Firefox and Safari the new model lands in the downloads.
- **File → Export:** **Image (PNG)…**, **Image (SVG)…** and **SQL…** (with preview and [options](#sql)) as in the app; the files land in the downloads. The images are always light.
- **Settings:** snapping, properties in dialogs, language and appearance; the browser also remembers the widths of the side panels. Without a choice of your own, the
  browser's language and appearance apply.
- **Only in the app:** import from databases, the AI interface and watching the open file.
- **Japanese text:** if the user interface is Japanese, the model or the older version it is compared with has Japanese names or comments or you type some, the page loads the font Noto Sans JP once (about
  2.7 MB, the characters of JIS X 0208). Rare kanji outside of it appear as boxes.
- **Requirement:** a current browser with WebAssembly (including garbage collection) and WebGL2; tested automatically with Chromium, Firefox and WebKit (the engine of Safari).
  Without WebGL2, for example with hardware acceleration switched off, the page says what to do.
  The page consists of static files only and can be served by any web server; it is built with
  `./gradlew :web:wasmJsBrowserDistribution` into `web/build/dist/wasmJs/productionExecutable/` and is also attached to
  every CI run as the artifact `ermaster2-viewer`.

## Keyboard shortcuts

| Key | Effect |
|---|---|
| Ctrl+N, Ctrl+O | new, open |
| Ctrl+S, Ctrl+Shift+S | save, save as |
| Ctrl+Z, Ctrl+Y | undo, redo |
| Ctrl+C, Ctrl+X, Ctrl+V, Ctrl+D | copy, cut, paste, duplicate |
| Ctrl+A | select all (in a category tab: everything in the category) |
| Ctrl+F | find (Enter: next match, Shift+Enter: previous, Esc: close) |
| Del | delete the selection |
| Arrow keys (with Shift) | move the selection by 1 (10) points |
| Esc | reset tool and selection |
| Ctrl+Shift+E | SQL export |
| Mouse wheel, Shift+mouse wheel, Ctrl+mouse wheel | scroll, scroll horizontally, zoom |
| Ctrl+0, Ctrl+1 | show everything, actual size (100 %) |
| Ctrl++, Ctrl+- | zoom in, zoom out |
| Double click, F2 | change the name of the element (double click also: of the column) in the diagram (Enter or Esc: done) |
| Double click, Enter | with properties in dialogs: open the properties (F2 still changes the name) |

Tools, while the canvas has the keyboard focus: after opening a file, a click into it, or choosing a tool, a category tab
or a command with the mouse. From the panel (fields, check boxes, lists), **Esc** leads back:

| Key | Tool |
|---|---|
| V | Select |
| T, W | Table, view |
| R | 1:N relationship |
| E | Relationship over columns |
| M | N:M relationship |
| S | Self relationship |
| N, C | Note, connect note |
| K | Category |
