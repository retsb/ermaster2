# Save for another database – what changes

German version: [conversion.md](conversion.md). Back to the [manual](manual.en.md#save-for-another-database).

**File → Save for another database…** creates a copy of the model for another database; an AI can do the same with the
tool `convert_model`. This page sums up what happens to the parts of the model. It names the rules, not every single
case; what changes in your model is shown by the report in the dialog.

Principles:

- What the target database does not have is **removed** and named in the report, so the new model runs there at once.
- **SQL text** (view queries, check constraints, defaults with functions, index conditions) is not translated but taken
  over and listed under **Please check**. Exception: common defaults such as `now()`.
- How much is lost depends mainly on the **target**: PostgreSQL can do the most, MySQL and MariaDB the least. Between
  MySQL and MariaDB the SQL stays as it is.

## Overview by target database

| Part of the model | → PostgreSQL | → SQLite | → MySQL | → MariaDB |
|---|---|---|---|---|
| Schemas | kept | removed | removed | removed |
| Column types | see [Types](#types) | see [Types](#types) | see [Types](#types) | see [Types](#types) |
| Key generation (serial, identity, autoincrement) | identity | AUTOINCREMENT only on the single `INTEGER` primary key | AUTO_INCREMENT: one column per table, the first of a key, without default | like MySQL |
| Views | kept; check the query | kept; check the query | kept; check the query | kept; check the query |
| Materialized views | kept | plain view | plain view | plain view |
| Check constraints | kept; check the expression | kept; check the expression | kept; check the expression | kept; check the expression |
| Unique constraints | kept | kept, without DEFERRABLE and NULLS NOT DISTINCT | like SQLite | like SQLite |
| Index methods | btree, hash, gin, gist, brin, spgist, hnsw, ivfflat | only the usual one: an index with a special method (gin, hash …) is dropped | btree, fulltext, spatial; others: index dropped | like MySQL |
| Indexes with WHERE | kept | kept | WHERE removed; a unique index with WHERE is dropped | like MySQL |
| Expressions in an index, e.g. `lower(name)` | kept; check | kept; check | kept; check | removed |
| INCLUDE, operator classes, index options | kept¹ | removed | removed | removed |
| Foreign keys | kept | kept | kept, without ON DELETE/UPDATE SET DEFAULT | like MySQL |
| Name of the primary key | kept | kept | dropped (always `PRIMARY`) | like MySQL |
| Collations (COLLATE) | removed¹ | removed¹ | removed¹ | removed¹ |
| Table options (free text) | removed¹ | removed¹ | removed¹ | removed¹ |
| STRICT, WITHOUT ROWID | removed | kept | removed | removed |
| Comments | kept | kept (as `--` in the SQL) | kept | kept |
| Notes, categories, layout, colors | kept | kept | kept | kept |

¹ Their names and options differ per database; they are kept only between MySQL and MariaDB.

## Names

| Rule | PostgreSQL | SQLite | MySQL | MariaDB |
|---|---|---|---|---|
| Length | 63 bytes (PostgreSQL truncates longer ones) | no limit | 64 characters | 64 characters |
| Upper/lower case | different | the same | the same (columns, indexes) | the same (columns, indexes) |
| Index names apply | per schema | per database | per table | per table |
| Foreign key names apply | per table | – | to the whole database | to the whole database² |
| Check constraint names apply | per table | – | to the whole database | per table |
| The constraints of a table share their names | yes | no | no | yes, with the indexes too |

² Newer MariaDB versions (tested: 13.1) allow the same name in different tables; ERMaster2 follows the stricter rule of
older versions such as 10.11.

Names that are too long are shortened, duplicates get `_2`, `_3` …, e.g. when two tables have the same name once the
schemas are gone. Every renaming is in the report.

## Types

Types are translated through neutral kinds: `int unsigned` (MySQL) becomes the kind "64-bit integer" and that becomes
`bigint` in PostgreSQL. The table shows what each kind becomes in the target; ⚠ means something is lost (the report
names it), "or" lists the alternatives offered in the dialog.

| Kind (examples) | → PostgreSQL | → SQLite | → MySQL | → MariaDB |
|---|---|---|---|---|
| Integers (`smallint`, `int`, `bigint`, `serial`) | `smallint`, `integer`, `bigint` | `INTEGER` | `smallint`, `int`, `bigint` | like MySQL |
| Decimal (`numeric(10,2)`) | `numeric` | `DECIMAL` | `decimal` | `decimal` |
| Floating point (`real`, `double precision`) | `real`, `double precision` | `REAL` | `float`, `double` | like MySQL |
| `boolean` | `boolean` | `BOOLEAN` | `boolean` | `boolean` |
| `char(n)`, `varchar(n)` | `char`, `varchar` | `VARCHAR` | `char`, `varchar`; without length `varchar(255)`, or `longtext` | like MySQL |
| Long text (`text`) | `text` | `TEXT` | `longtext`, or `mediumtext`, `text` | like MySQL |
| Binary data (`bytea`, `blob`) | `bytea` | `BLOB` | `longblob`, or `mediumblob`, `blob` | like MySQL |
| `date`, `time`, `timestamp` | `date`, `time`, `timestamp` | `DATE`, `TEXT` ⚠, `DATETIME` | `date`, `time`, `datetime` | like MySQL |
| Point in time with time zone (`timestamptz`) | `timestamptz` | `DATETIME` ⚠ | `datetime` ⚠, or `timestamp` (up to 2038) | like MySQL |
| `interval` | `interval` | `TEXT` ⚠ | `varchar(64)` ⚠ | like MySQL |
| `uuid` | `uuid` | `TEXT` ⚠ | `char(36)` ⚠, or `binary(16)` | `uuid` |
| JSON (`json`, `jsonb`) | `jsonb`, or `json` | `TEXT` ⚠ | `json` | `json` |
| `xml` | `xml` | `TEXT` ⚠ | `longtext` ⚠ | like MySQL |
| Arrays (`text[]`) | kept | `TEXT` ⚠ | `json` ⚠, or `longtext` | like MySQL |

More rules:

- **`unsigned`** (MySQL, MariaDB): an integer without sign becomes the next larger one (`int unsigned` → `bigint`,
  `bigint unsigned` → `numeric(20)`); the same size can be chosen instead, then large values no longer fit.
- **Keys:** where a column is part of a key, unique constraint or index and the target does not allow its type there
  (MySQL: `text`, `json`, `blob`), it becomes `varchar(255)` or `varbinary(255)`.
- **Without a counterpart** stay own types, domains, extension types and special types such as `inet`, `money`, range
  types, `enum(…)` and geometry. They are listed under **Please check**; if the target refuses them (MySQL has no own
  types), under **Errors in the result** too.
- Lengths and precisions stay (`varchar(20)`, `numeric(10,2)`, `timestamp(3)`); display widths such as `int(11)` and
  the precision of floating point numbers in MySQL are dropped.

## Defaults

- Common expressions are translated: the current point in time (`now()`, `CURRENT_TIMESTAMP`), current date and time,
  a random UUID (`gen_random_uuid()` ↔ `(uuid())`). SQLite cannot generate a UUID; the default is dropped there.
- `'{}'::jsonb` becomes `'{}'`, a truth value written as text (`'FALSE'`) becomes `FALSE`.
- Numbers, strings, `TRUE`, `FALSE` and `NULL` stay; everything else stays too but is listed under **Please check**.
