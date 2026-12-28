# Save for another database – what changes

German version: [conversion.md](conversion.md). Back to the [manual](manual.en.md#save-for-another-database).

**File → Save for another database…** creates a copy of the model for another database; an AI can do the same with the
tool `convert_model`. This page sums up what happens to the parts of the model. It names the rules, not every single
case; what changes in your model is shown by the report in the dialog.

Principles:

- What the target database does not have is **removed** and named in the report, so the new model runs there at once.
- **SQL text** (view queries, check constraints, defaults with functions, index conditions) is not translated but taken
  over and listed under **Please check**. Exceptions: common defaults such as `now()`, and in check constraints,
  free-text constraints and index expressions the table's columns are written the way the target's export writes
  them (`"year"` becomes `year` for Oracle and for MySQL; renamed columns by their new name); truth values in check
  constraints and index conditions are written the way the target compares them (`is_admin IN (0, 1)` from SQLite
  becomes `is_admin IN (FALSE, TRUE)` in PostgreSQL and stays `1` and `0` in SQL Server), and Oracle gets a date literal
  where a date column is compared with a string (`born >= '1900-01-01'` → `born >= DATE '1900-01-01'`).
- Common **SQL from PostgreSQL** in check constraints, index expressions, conditions and defaults is translated: casts
  to text (`status::text`) are dropped, `= ANY (ARRAY[…])` becomes `IN (…)`, a regular expression `code ~ '…'` becomes
  `REGEXP_LIKE(code, '…')` (MySQL, H2, Oracle) or `code REGEXP '…'` (MariaDB), `a || b` becomes `CONCAT(a, b)` (MySQL,
  MariaDB, SQL Server), and the length in characters is `char_length` (MySQL, MariaDB), `len` (SQL Server) or `length`.
  SQLite and SQL Server have no regular expressions: a check constraint or index with one is dropped there.
- How much is lost depends mainly on the **target**: PostgreSQL can do the most, then H2, Oracle and SQL Server, MySQL and MariaDB the least. Between
  MySQL and MariaDB SQL and types stay as they are; only what the target does not have is translated (e.g. `uuid`
  from MariaDB to MySQL, `text` in a key and MariaDB's `WITH SYSTEM VERSIONING` from MariaDB to MySQL).

## Overview by target database

| Part of the model | → PostgreSQL | → SQLite | → MySQL | → MariaDB | → H2 | → Oracle | → SQL Server |
|---|---|---|---|---|---|---|---|
| Schemas | kept; `dbo` becomes `public` | removed | removed | removed | kept; `dbo` becomes `public` | kept (users in Oracle); `public` and `dbo` are dropped if the model has no default schema there | kept; `public` becomes `dbo` |
| Default schema of the diagram | kept; `dbo` becomes `public` | removed | removed | removed | kept; `dbo` becomes `public` | kept; `public` and `dbo` become empty (the user's own schema) | kept; `public` becomes `dbo` |
| Extensions (list of the model) | kept | removed | removed | removed | removed | removed | removed |
| Own SQL | kept; check it | kept; check it | kept; check it (no note from MariaDB) | kept; check it (no note from MySQL) | kept; check it | kept; check it | kept; check it |
| Column types | see [Types](#types) | see [Types](#types) | see [Types](#types) | see [Types](#types) | see [Types](#types) | see [Types](#types) | see [Types](#types) |
| Key generation (serial, identity, autoincrement) | identity | AUTOINCREMENT only on the single `INTEGER` primary key | AUTO_INCREMENT: one column per table, the first of a key, without default | like MySQL | identity | identity: one column per table (the primary key first), without a default | IDENTITY: one column per table (the primary key first), without a default |
| Views | kept; check the query | kept; check the query | kept; check the query | kept; check the query | kept; check the query | kept; check the query | kept; check the query |
| Materialized views | kept | plain view | plain view | plain view | plain view | kept | plain view |
| Check constraints | kept; check the expression | kept; check the expression | kept; check the expression | kept; check the expression | kept; check the expression | kept; check the expression | kept; check the expression |
| Unique constraints | kept | kept, without DEFERRABLE and NULLS NOT DISTINCT | like SQLite; one over a single column becomes a unique column (MySQL does not tell them apart) | like MySQL | kept, without DEFERRABLE | kept, without NULLS NOT DISTINCT; one over a single column without DEFERRABLE becomes a unique column; one over the columns of the primary key or another unique constraint is dropped | kept, without DEFERRABLE; over columns that may be NULL a unique index with `WHERE … IS NOT NULL` (SQL Server admits one NULL in the constraint); where a foreign key references it, it stays a constraint with NULLS NOT DISTINCT (one NULL only) |
| Index methods | btree, hash, gin, gist, brin, spgist, hnsw, ivfflat; a unique hash index becomes btree | only the usual one: an index with a special method (gin, hash …) is dropped | btree, fulltext, spatial (only over NOT NULL columns); others: index dropped | like MySQL | btree, hash, spatial; others: index dropped | btree, bitmap; others: the index is dropped; an index over the columns of another index or key is dropped | nonclustered (default), clustered; others: index dropped |
| Indexes with WHERE | kept | kept | WHERE removed; a unique index with WHERE is dropped | like MySQL | like MySQL | like MySQL | kept |
| Expressions in an index, e.g. `lower(name)` | kept; check | kept; check | kept; check | removed | removed | kept; check | removed |
| INCLUDE, operator classes, index options | kept¹ | removed | removed | removed | removed | removed | INCLUDE kept; operator classes and options removed¹ |
| Foreign keys | kept | kept | kept, without ON DELETE/UPDATE SET DEFAULT | like MySQL | kept | kept, only ON DELETE CASCADE/SET NULL, no ON UPDATE | kept, without RESTRICT; SET DEFAULT without a default on a NOT NULL column becomes NO ACTION; CASCADE/SET NULL that make a cycle, a second path or point to the own table become NO ACTION; the column gets the type of the referenced column |
| Name of the primary key | kept | kept | dropped (always `PRIMARY`) | like MySQL | kept | kept | kept |
| Collations (COLLATE) | removed¹ | removed¹ | removed¹ | removed¹ | removed¹ | removed¹ | removed¹ |
| Table options (free text) | removed¹ | removed¹ | removed¹ | removed¹ | removed¹ | removed¹ | removed¹ |
| Row-level security, `security_invoker` of views | kept | removed | removed | removed | removed | removed | removed |
| STRICT, WITHOUT ROWID | removed | kept | removed | removed | removed | removed | removed |
| Comments | kept | kept (as `--` in the SQL) | kept | kept | kept | kept (on indexes as `--` in the SQL) | kept (as the extended property `MS_Description`) |
| Notes, categories, layout, colors | kept | kept | kept | kept | kept | kept | kept |

¹ Their names and options differ per database; they are kept only between MySQL and MariaDB.

## Names

| Rule | PostgreSQL | SQLite | MySQL | MariaDB | H2 | Oracle | SQL Server |
|---|---|---|---|---|---|---|---|
| Length | 63 bytes (PostgreSQL truncates longer ones) | no limit | 64 characters | 64 characters | 256 characters | 128 bytes (Oracle refuses longer ones) | 128 characters (SQL Server refuses longer ones) |
| Upper/lower case | different | the same | the same (columns, indexes) | the same (columns, indexes) | different | different | the same |
| Index names apply | per schema | per database | per table | per table | per schema, apart from the tables | per schema, apart from the tables | per table |
| Foreign key names apply | per table | – | to the whole database | to the whole database² | in the schema | in the schema | in the schema |
| Check constraint names apply | per table | – | to the whole database | per table, different from the table's unique constraints and foreign keys | in the schema | in the schema | in the schema |
| The constraints of a table share their names | yes | no | no | only the check constraints (row above) | all constraints of a schema | all constraints of a schema | all constraints of a schema, also with tables and views |
| Primary keys and unique constraints | are named like indexes: unique in the schema, tables included | – | the primary key is `PRIMARY` | like MySQL | like all constraints: unique in the schema | like all constraints, and their index has their name: unique in the schema, indexes included | like all constraints, and their index has their name: unique also among the indexes of the table |

² Newer MariaDB versions (tested: 13.1) allow the same name in different tables; ERMaster2 follows the stricter rule of
older versions such as 10.11.

Names that are too long are shortened, duplicates get `_2`, `_3` …, e.g. when two tables have the same name once the
schemas are gone. Every renaming is in the report. When a column is renamed and its old name occurs in SQL text (a
check, view, index expression …), that is listed under **Please check** too.

## Types

Types are translated through neutral kinds: `int unsigned` (MySQL) becomes the kind "64-bit integer" and that becomes
`bigint` in PostgreSQL. The table shows what each kind becomes in the target; ⚠ means something is lost (the report
names it), "or" lists the alternatives offered in the dialog.

| Kind (examples) | → PostgreSQL | → SQLite | → MySQL | → MariaDB | → H2 | → Oracle | → SQL Server |
|---|---|---|---|---|---|---|---|
| Integers (`smallint`, `int`, `bigint`, `serial`) | `smallint`, `integer`, `bigint` | `INTEGER` | `smallint`, `int`, `bigint` | like MySQL | `smallint`, `integer`, `bigint` | `number(5)`, `number(10)`, `number(19)` | `smallint`, `int`, `bigint` |
| Decimal (`numeric(10,2)`) | `numeric` | `DECIMAL` | `decimal`; without precision `decimal(65,30)` | like MySQL | `numeric` | `number` | `decimal`; without precision `decimal(38,10)` ⚠ |
| Floating point (`real`, `double precision`) | `real`, `double precision` | `REAL` | `float`, `double` | like MySQL | `real`, `double precision` | `binary_float`, `binary_double` | `real`, `float` |
| `boolean` | `boolean` | `BOOLEAN` | `boolean` | `boolean` | `boolean` | `boolean` | `bit` |
| `char(n)`, `varchar(n)` | `char`, `varchar` | `VARCHAR` | `char`, `varchar`; without length `longtext`, or `varchar(255)` ⚠ | like MySQL | `char`, `varchar` | `char`, `varchar2`; without length `clob`, or `varchar2(4000)` ⚠ | `nchar`, `nvarchar`, choice `char`, `varchar` ⚠ (only the characters of the code page); without length `nvarchar(max)` |
| Long text (`text`) | `text` | `TEXT` | `longtext`, or `mediumtext`, `text` | like MySQL | `clob`, or `varchar` | `clob`, or `varchar2(4000)` ⚠ | `nvarchar(max)`, choice `varchar(max)` ⚠ |
| Binary data (`bytea`, `blob`) | `bytea` | `BLOB` | `longblob`, or `mediumblob`, `blob` | like MySQL | `blob`, or `varbinary` | `blob`, or `raw(2000)` ⚠ | `varbinary(max)` |
| `date`, `time`, `timestamp` | `date`, `time`, `timestamp` | `DATE`, `TEXT` ⚠, `DATETIME` | `date`, `time(6)`, `datetime(6)` | like MySQL | `date`, `time`, `timestamp` | `date`, `interval day(0) to second` ⚠ (or `varchar2(15)` ⚠), `timestamp` | `date`, `time`, `datetime2` |
| Point in time with time zone (`timestamptz`) | `timestamptz` | `DATETIME` ⚠ | `datetime(6)` ⚠, or `timestamp(6)` (up to 2038) | like MySQL | `timestamp with time zone` | `timestamp with time zone` | `datetimeoffset` |
| `interval` | `interval` | `TEXT` ⚠ | `varchar(64)` ⚠ | like MySQL | `interval day to second` ⚠, or `interval year to month` ⚠ | `interval day to second` ⚠, or `interval year to month` ⚠ | `varchar(64)` ⚠ |
| `uuid` | `uuid` | `TEXT` ⚠ | `char(36)` ⚠, or `binary(16)` | `uuid` | `uuid` | `raw(16)` ⚠, or `varchar2(36)` ⚠ | `uniqueidentifier` |
| JSON (`json`, `jsonb`) | `jsonb`, or `json` | `TEXT` ⚠ | `json` | `json` | `json` | `json` | `nvarchar(max)` ⚠, choice `json` (from SQL Server 2025) |
| `xml` | `xml` | `TEXT` ⚠ | `longtext` ⚠ | like MySQL | `clob` ⚠ | `xmltype` | `xml` |
| IP address (`inet`, `inet4`, `inet6`) | `inet` | `TEXT` ⚠ | `varchar(43)` ⚠ | like MySQL | `varchar(43)` ⚠ | `varchar2(43)` ⚠ | `varchar(43)` ⚠ |
| Geometry (`geometry`, `point` …, without subtype and SRID) | `text` ⚠ | `TEXT` ⚠ | `geometry` | `geometry` | `geometry` | `clob` ⚠ | `geometry` |
| `vector(n)` | `vector(n)` (pgvector) | `TEXT` ⚠ | `json` ⚠ | `vector(n)` (from MariaDB 11.7) | `json` ⚠ | `vector(n)` | `vector(n)` (from SQL Server 2025) |
| Arrays (`text[]`) | kept | `TEXT` ⚠ | `json` ⚠, or `longtext` | like MySQL | kept (`text array`) | `json` ⚠ | `nvarchar(max)` ⚠ (as JSON) |

More rules:

- **`unsigned`** (MySQL, MariaDB): an integer without sign becomes the next larger one (`int unsigned` → `bigint`,
  `bigint unsigned` → `numeric(20)`); the same size can be chosen instead, then large values no longer fit. Keys,
  foreign keys and columns with key generation stay integers: `bigint unsigned AUTO_INCREMENT` becomes `bigint` with
  identity.
- **Precision:** without one, PostgreSQL stores microseconds and any number of digits; for MySQL and MariaDB that
  becomes `datetime(6)`, `time(6)` and `decimal(65,30)`, since `datetime` and `decimal` alone hold only whole seconds
  and numbers without decimal places there.
- **Keys:** where a column is part of a key, unique constraint or index (B-tree, in H2 also hash, in Oracle also
  bitmap) and the target does not allow its type there
  (MySQL: `text`, `json`, `blob`), or a check constraint compares it in Oracle (`clob`), it becomes `varchar(255)` or `varbinary(255)`; in H2 (`clob`, `blob`) `varchar`
  or `varbinary` without a length; in Oracle (`clob`, `blob`) `varchar2(4000)` or `raw(2000)`; in SQL
  Server (`nvarchar(max)`, `varbinary(max)`) `nvarchar(255)` or `varbinary(255)`. The same holds for a column an index
  expression uses (`lower(name)`): MySQL and Oracle index no expression over `text` or `clob`.
- **Time zones in Oracle keys:** Oracle admits no `timestamp with time zone` in primary keys, unique constraints and
  foreign keys; such a column becomes `timestamp with local time zone` there (the point in time stays, the original
  time zone does not).
- **Intervals of years and months** (`interval year`, `interval year to month`) become `interval year to month` in H2
  and Oracle, all others `interval day to second`.
- **Oracle:** integers become `number` with as many digits as every value needs; the other way, a `number` without
  decimal places and with up to 18 digits becomes the smallest fitting integer again (`number(10)` → `bigint`), larger
  ones and `number` without precision become `numeric`. Oracle's `date` holds the time of day too and becomes
  `timestamp` elsewhere. Oracle has no time of day without a date (`time`); it becomes a time span since midnight. In
  Oracle, foreign key columns need the base type of the referenced column; the check reports it if that is not so after
  the translation.
- **SQL Server:** text becomes `nvarchar` (Unicode); the choice is `varchar`, which stores only the characters of the
  collation's code page. Without a length and as long text it becomes `nvarchar(max)`, binary data `varbinary(max)`; a
  length beyond the limit (`varchar` 8000, `nvarchar` 4000) becomes `(max)` too. JSON becomes text, the choice is the
  type `json` (only from SQL Server 2025). `rowversion`, `hierarchyid`, `geography`, `geometry`, `sql_variant`,
  `sysname` and `vector` have no counterpart elsewhere. In SQL Server a foreign key column needs exactly the type of the
  referenced column, with length, scale and collation; the translation takes it from there and lists it under
  **Changed**.
- **Special types:** `money` becomes `numeric(19,2)` (from SQL Server `decimal(19,4)`), `cidr` `varchar(43)`, `macaddr`
  `varchar(17)`, `macaddr8` `varchar(23)`, PostgreSQL's `bit(n)`/`varbit` `varchar(n)` (the bits as text), `tsvector`,
  `tsquery`, range types (`tstzrange` …) and PostgreSQL's geometric types (`point`, `polygon` …) text, each with a note.
  `year` (MySQL) becomes `smallint`, `bit(n)` (MySQL) `bigint` (a default `b'0101'` becomes the number), `enum(…)`
  (MySQL, MariaDB, H2) `varchar` as long as its longest value plus a check constraint of the values, `set(…)` `varchar`
  for all values with commas.
- **Without a counterpart** stay own types, domains, types of other extensions and a few special types (`oid`,
  `regclass`, `pg_lsn`, `jsonpath`, SQL Server's `hierarchyid`, `geography`, `sql_variant`, Oracle's `rowid`, `bfile`).
  They are listed under **Please check**; if the target refuses them (MySQL has no own types), under **Errors in the
  result** too.
- **Versions:** where the target has a type only from a certain version (`vector` from MariaDB 11.7, `json` and
  `vector` from SQL Server 2025), the check of the result says so as a warning.
- Given lengths and precisions stay (`varchar(20)`, `numeric(10,2)`, `timestamp(3)`); display widths such as `int(11)` and
  the precision of floating point numbers in MySQL are dropped.

## Defaults

- Common expressions are translated: the current point in time (`now()`, `CURRENT_TIMESTAMP`), current date and time,
  a random UUID (`gen_random_uuid()` ↔ `(uuid())` ↔ `RANDOM_UUID()` ↔ `SYS_GUID()` ↔ `NEWID()`). SQLite cannot generate a UUID; the default is dropped there.
  SQL Server writes the current date as `CAST(GETDATE() AS date)` and the time of day as `CAST(GETDATE() AS time)`.
  Oracle has no time of day without a date: `CURRENT_TIME` is dropped there; the current date becomes `TRUNC(SYSDATE)`,
  and `SYSDATE` is the current point in time elsewhere.
  In MySQL and MariaDB the current point in time takes the column's precision (`datetime(6)` → `CURRENT_TIMESTAMP(6)`).
  SQL Server's `SYSDATETIMEOFFSET()` becomes `CURRENT_TIMESTAMP` elsewhere.
- The current time in seconds since 1970 is translated: `strftime('%s', 'now')` or `unixepoch()` (SQLite) ↔
  `extract(epoch from CURRENT_TIMESTAMP)::bigint` (PostgreSQL) ↔ `(unix_timestamp())` (MySQL, MariaDB) ↔
  `EXTRACT(EPOCH FROM CURRENT_TIMESTAMP)` (H2) ↔ a calculation with `SYS_EXTRACT_UTC(SYSTIMESTAMP)` (Oracle) ↔
  `DATEDIFF_BIG(SECOND, '19700101', SYSUTCDATETIME())` (SQL Server).
- A random UUID for a binary column (Oracle's `raw(16)` with `SYS_GUID()`) is written as its 16 bytes:
  `uuid_send(gen_random_uuid())` in PostgreSQL, `(uuid_to_bin(uuid()))` in MySQL, `CAST(RANDOM_UUID() AS BINARY(16))` in H2;
  MariaDB and SQLite cannot do that, the default is dropped there.
- A default from a sequence (`nextval('…')`, PostgreSQL) is dropped; the sequence is not part of the model.
- An array value in braces (`'{}'`, `'{a,b}'`, PostgreSQL) becomes a JSON array (`'[]'`, `'["a","b"]'`) where the array
  becomes JSON or text.
- `'{}'::jsonb` becomes `'{}'`, a truth value written as text (`'FALSE'`) becomes `FALSE`; `FALSE` and `TRUE` as the
  default of an integer column (SQLite has no type for truth values) become `0` and `1`.
- An interval as text (`'14 days'`, `'1 day 02:00:00'`, `'3 hours 15 mins'`, `'1 year 2 mons'`, ISO `'P14D'`) becomes an
  interval literal in Oracle and H2 (`INTERVAL '14 00:00:00' DAY TO SECOND`, `INTERVAL '1-2' YEAR TO MONTH`); where it
  does not fit the column's type (months in `interval day to second`, more than 99 days) it is dropped. Where the column
  becomes text because the target has no intervals (SQLite, MySQL, MariaDB, SQL Server), the text stays; a default such
  as `INTERVAL '2' YEAR` is dropped there.
- SQL Server has no `TRUE` and `FALSE`: defaults of truth values become `1` and `0` there (type `bit`), and `TRUE` and
  `FALSE` again the other way.
- Numbers, strings, `TRUE`, `FALSE` and `NULL` stay; everything else stays too but is listed under **Please check**.
- Oracle stores the empty string `''` as NULL; the check warns about a default `''` and reports an error with NOT NULL.
