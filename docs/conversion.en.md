# Save for another database – what changes

German version: [conversion.md](conversion.md). Back to the [manual](manual.en.md#save-for-another-database).

**File → Save for another database…** creates a copy of the model for another database; an AI can do the same with the
tool `convert_model`. This page sums up what happens to the parts of the model. It names the rules, not every single
case; what changes in your model is shown by the report in the dialog.

Principles:

- What the target database does not have is **removed** and named in the report, so the new model runs there at once.
- **SQL text** (view queries, check constraints, defaults with functions, index conditions) is not translated but taken
  over and listed under **Please check**. Exception: common defaults such as `now()`.
- How much is lost depends mainly on the **target**: PostgreSQL can do the most, then H2, MySQL and MariaDB the least. Between
  MySQL and MariaDB SQL and types stay as they are; only what the target does not have is translated (e.g. `uuid`
  from MariaDB to MySQL).

## Overview by target database

| Part of the model | → PostgreSQL | → SQLite | → MySQL | → MariaDB | → H2 |
|---|---|---|---|---|---|
| Schemas | kept | removed | removed | removed | kept |
| Column types | see [Types](#types) | see [Types](#types) | see [Types](#types) | see [Types](#types) | see [Types](#types) |
| Key generation (serial, identity, autoincrement) | identity | AUTOINCREMENT only on the single `INTEGER` primary key | AUTO_INCREMENT: one column per table, the first of a key, without default | like MySQL | identity |
| Views | kept; check the query | kept; check the query | kept; check the query | kept; check the query | kept; check the query |
| Materialized views | kept | plain view | plain view | plain view | plain view |
| Check constraints | kept; check the expression | kept; check the expression | kept; check the expression | kept; check the expression | kept; check the expression |
| Unique constraints | kept | kept, without DEFERRABLE and NULLS NOT DISTINCT | like SQLite | like SQLite | kept, without DEFERRABLE |
| Index methods | btree, hash, gin, gist, brin, spgist, hnsw, ivfflat | only the usual one: an index with a special method (gin, hash …) is dropped | btree, fulltext, spatial; others: index dropped | like MySQL | btree, hash, spatial; others: index dropped |
| Indexes with WHERE | kept | kept | WHERE removed; a unique index with WHERE is dropped | like MySQL | like MySQL |
| Expressions in an index, e.g. `lower(name)` | kept; check | kept; check | kept; check | removed | removed |
| INCLUDE, operator classes, index options | kept¹ | removed | removed | removed | removed |
| Foreign keys | kept | kept | kept, without ON DELETE/UPDATE SET DEFAULT | like MySQL | kept |
| Name of the primary key | kept | kept | dropped (always `PRIMARY`) | like MySQL | kept |
| Collations (COLLATE) | removed¹ | removed¹ | removed¹ | removed¹ | removed¹ |
| Table options (free text) | removed¹ | removed¹ | removed¹ | removed¹ | removed¹ |
| STRICT, WITHOUT ROWID | removed | kept | removed | removed | removed |
| Comments | kept | kept (as `--` in the SQL) | kept | kept | kept |
| Notes, categories, layout, colors | kept | kept | kept | kept | kept |

¹ Their names and options differ per database; they are kept only between MySQL and MariaDB.

## Names

| Rule | PostgreSQL | SQLite | MySQL | MariaDB | H2 |
|---|---|---|---|---|---|
| Length | 63 bytes (PostgreSQL truncates longer ones) | no limit | 64 characters | 64 characters | 256 characters |
| Upper/lower case | different | the same | the same (columns, indexes) | the same (columns, indexes) | different |
| Index names apply | per schema | per database | per table | per table | per schema, apart from the tables |
| Foreign key names apply | per table | – | to the whole database | to the whole database² | in the schema |
| Check constraint names apply | per table | – | to the whole database | per table, different from the table's unique constraints and foreign keys | in the schema |
| The constraints of a table share their names | yes | no | no | only the check constraints (row above) | all constraints of a schema |
| Primary keys and unique constraints | are named like indexes: unique in the schema, tables included | – | the primary key is `PRIMARY` | like MySQL | like all constraints: unique in the schema |

² Newer MariaDB versions (tested: 13.1) allow the same name in different tables; ERMaster2 follows the stricter rule of
older versions such as 10.11.

Names that are too long are shortened, duplicates get `_2`, `_3` …, e.g. when two tables have the same name once the
schemas are gone. Every renaming is in the report. When a column is renamed and its old name occurs in SQL text (a
check, view, index expression …), that is listed under **Please check** too.

## Types

Types are translated through neutral kinds: `int unsigned` (MySQL) becomes the kind "64-bit integer" and that becomes
`bigint` in PostgreSQL. The table shows what each kind becomes in the target; ⚠ means something is lost (the report
names it), "or" lists the alternatives offered in the dialog.

| Kind (examples) | → PostgreSQL | → SQLite | → MySQL | → MariaDB | → H2 |
|---|---|---|---|---|---|
| Integers (`smallint`, `int`, `bigint`, `serial`) | `smallint`, `integer`, `bigint` | `INTEGER` | `smallint`, `int`, `bigint` | like MySQL | `smallint`, `integer`, `bigint` |
| Decimal (`numeric(10,2)`) | `numeric` | `DECIMAL` | `decimal`; without precision `decimal(65,30)` | like MySQL | `numeric` |
| Floating point (`real`, `double precision`) | `real`, `double precision` | `REAL` | `float`, `double` | like MySQL | `real`, `double precision` |
| `boolean` | `boolean` | `BOOLEAN` | `boolean` | `boolean` | `boolean` |
| `char(n)`, `varchar(n)` | `char`, `varchar` | `VARCHAR` | `char`, `varchar`; without length `longtext`, or `varchar(255)` ⚠ | like MySQL | `char`, `varchar` |
| Long text (`text`) | `text` | `TEXT` | `longtext`, or `mediumtext`, `text` | like MySQL | `clob`, or `varchar` |
| Binary data (`bytea`, `blob`) | `bytea` | `BLOB` | `longblob`, or `mediumblob`, `blob` | like MySQL | `blob`, or `varbinary` |
| `date`, `time`, `timestamp` | `date`, `time`, `timestamp` | `DATE`, `TEXT` ⚠, `DATETIME` | `date`, `time(6)`, `datetime(6)` | like MySQL | `date`, `time`, `timestamp` |
| Point in time with time zone (`timestamptz`) | `timestamptz` | `DATETIME` ⚠ | `datetime(6)` ⚠, or `timestamp(6)` (up to 2038) | like MySQL | `timestamp with time zone` |
| `interval` | `interval` | `TEXT` ⚠ | `varchar(64)` ⚠ | like MySQL | `interval day to second` ⚠, or `interval year to month` ⚠ |
| `uuid` | `uuid` | `TEXT` ⚠ | `char(36)` ⚠, or `binary(16)` | `uuid` | `uuid` |
| JSON (`json`, `jsonb`) | `jsonb`, or `json` | `TEXT` ⚠ | `json` | `json` | `json` |
| `xml` | `xml` | `TEXT` ⚠ | `longtext` ⚠ | like MySQL | `clob` ⚠ |
| Arrays (`text[]`) | kept | `TEXT` ⚠ | `json` ⚠, or `longtext` | like MySQL | kept (`text array`) |

More rules:

- **`unsigned`** (MySQL, MariaDB): an integer without sign becomes the next larger one (`int unsigned` → `bigint`,
  `bigint unsigned` → `numeric(20)`); the same size can be chosen instead, then large values no longer fit. Keys,
  foreign keys and columns with key generation stay integers: `bigint unsigned AUTO_INCREMENT` becomes `bigint` with
  identity.
- **Precision:** without one, PostgreSQL stores microseconds and any number of digits; for MySQL and MariaDB that
  becomes `datetime(6)`, `time(6)` and `decimal(65,30)`, since `datetime` and `decimal` alone hold only whole seconds
  and numbers without decimal places there.
- **Keys:** where a column is part of a key, unique constraint or index and the target does not allow its type there
  (MySQL: `text`, `json`, `blob`), it becomes `varchar(255)` or `varbinary(255)`; in H2 (`clob`, `blob`) `varchar`
  or `varbinary` without a length.
- **Without a counterpart** stay own types, domains, extension types and special types such as `inet`, `money`, range
  types, `enum(…)` and geometry (H2 has `enum(…)` and `geometry`, but they are not translated). They are listed under **Please check**; if the target refuses them (MySQL has no own
  types), under **Errors in the result** too.
- Given lengths and precisions stay (`varchar(20)`, `numeric(10,2)`, `timestamp(3)`); display widths such as `int(11)` and
  the precision of floating point numbers in MySQL are dropped.

## Defaults

- Common expressions are translated: the current point in time (`now()`, `CURRENT_TIMESTAMP`), current date and time,
  a random UUID (`gen_random_uuid()` ↔ `(uuid())` ↔ `RANDOM_UUID()`). SQLite cannot generate a UUID; the default is dropped there.
  In MySQL and MariaDB the current point in time takes the column's precision (`datetime(6)` → `CURRENT_TIMESTAMP(6)`).
- `'{}'::jsonb` becomes `'{}'`, a truth value written as text (`'FALSE'`) becomes `FALSE`.
- Numbers, strings, `TRUE`, `FALSE` and `NULL` stay; everything else stays too but is listed under **Please check**.
