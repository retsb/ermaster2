# The `.erm2` file format

`.erm2` is ERMaster2's native file format: indented JSON, stable IDs, empty and default values omitted, which makes it
easy to diff and suitable for version control. It is also meant to be written by hand or by an AI. The exact
structure is in the JSON Schema [`erm2.schema.json`](erm2.schema.json); this page explains the rules behind it.

## Structure

```json
{
  "format": "ermaster2",
  "version": 2,
  "database": "postgresql",
  "diagram": {
    "tables": [ … ],
    "relationships": [ … ],
    "notes": [ … ],
    "categories": [ … ],
    "noteConnections": [ … ]
  }
}
```

Every model is built for one database, named in `database` (required): `postgresql`, `sqlite`, `mysql`, `mariadb`, `h2`, `oracle` or `sqlserver`. It decides which column
types, names and features the app offers and checks, and which SQL it exports.

`diagram.defaultSchema` (optional; PostgreSQL, H2, Oracle, SQL Server) is the schema of all tables and views without a
`schema` of their own; the SQL export qualifies them with it. Without it they are written unqualified and go into the
current schema of the connection. Versions before 1.2.0 ignore it.

`diagram.exportOptions` (optional) holds the options of the SQL export: `dropTables` and `serialAsIdentity` (default
`false`), `extensions`, `createSchemas`, `foreignKeys`, `indexes`, `comments` and `ownSql` (default `true`). Only options that
differ from the default are written. Versions before 1.2.0 ignore it.

`diagram.extensions` (optional, PostgreSQL) lists the names of extensions the SQL export creates besides those it finds by the
column types and indexes that use them, e.g. `["postgis"]`. Versions before 1.3.0 ignore it.

`diagram.sqlBlocks` (optional) is the model's own SQL, which the SQL export writes along: `id`, `name`, `sql` and `position`, one of
`BEFORE_TABLES` (default), `BEFORE_VIEWS` (after tables, indexes and foreign keys) and `AT_END`; blocks of the same position
come in the order of the list. Versions before 1.3.0 ignore it and lose it when they save the file.

`rowSecurity` of a table (optional, PostgreSQL) is its row-level security: `enabled`, `forced` and `policies`, each with `id`, `name`, `command`
(`ALL` (default), `SELECT`, `INSERT`, `UPDATE`, `DELETE`), `roles` (none = everyone), `restrictive`, the conditions `using` and `check` as SQL, and
`comment`. Versions before 1.3.0 ignore it and `securityInvoker` of a view, and lose them when they save the file.

| Element | Required | Notes |
|---|---|---|
| table | `id`, `name` | `columns`, `indexes`, `uniqueConstraints`, `checkConstraints`, `comment`, `schema` (not in SQLite, MySQL and MariaDB), `color` (`#rrggbb`), `bounds`; SQLite: `strict`, `withoutRowid`; PostgreSQL: `rowSecurity` (see below). With `view` it is a view. |
| column | `id`, `name`, `type` | `type` as in the DDL of the model's database, e.g. for PostgreSQL (`bigint`, `varchar(64)`, `timestamptz`, `numeric(10,2)`, `text[]` …; H2 writes arrays as `integer array`). Flags `primaryKey`, `notNull`, `unique`; `identity` (PostgreSQL and H2 `ALWAYS`/`BY_DEFAULT`, SQLite `AUTOINCREMENT`, MySQL and MariaDB `AUTOINCREMENT` for `AUTO_INCREMENT`); `defaultValue` (literal) or `defaultSql` (expression such as `now()`); `comment`. |
| index | `id`, `name` | `columns` (each a `column` ID or an `expression`, with `operatorClass`, `descending`), `unique`, `method` (PostgreSQL `btree` (default), `hash`, `gin`, `gist`, `brin`, `spgist`; with pgvector `hnsw`, `ivfflat`), `include` (column IDs), `where`, `nullsNotDistinct`, `options` (storage parameters written as `WITH (…)`, e.g. `m = 16, ef_construction = 64`), `comment`. |
| relationship | `id`, `parent`, `child`, `columns` | A foreign key from the **child** table to the **parent** table. `columns` pairs a child column ID with a parent column ID (`{"child": …, "parent": …}`); the child's FK columns must exist in the child table, the parent columns should be its primary key or unique. `onDelete`/`onUpdate`: `NO_ACTION`, `RESTRICT`, `CASCADE`, `SET_NULL`, `SET_DEFAULT`. Cardinalities: `ONE`, `ZERO_OR_ONE`, `ZERO_OR_MANY`, `ONE_OR_MANY` (defaults: parent `ONE`, child `ZERO_OR_MANY`). |
| view | `view.sql` | A table with `"view": {"sql": "SELECT …", "materialized": false}`; PostgreSQL also `securityInvoker`. Its columns are derived from the query by the app; no keys or constraints. Views take part in no relationship. |
| note | `id`, `text` | |
| category | `id`, `name` | `nodes`: IDs of member tables and notes. |
| noteConnection | `id`, `note`, `target` | `target`: a table or another note. |

## Rules

- **IDs** are free strings. Element IDs (tables, notes, relationships, categories, note connections) are unique in the
  whole diagram; column, index and constraint IDs are unique within their table. References always use IDs, never
  names.
- **When changing an existing file, keep the IDs** of everything that stays, so that the app can tell changed from
  new elements and keeps positions, comments and relationships. New elements need new, unused IDs (e.g. `t_order`,
  `c_order_id`).
- **Positions are optional.** A table or note without `bounds` is placed automatically below the existing content.
  `width`/`height` are usually omitted (automatic size).
- **Names**: table names are unique per schema (`schema`, else `defaultSchema`), column names unique per table (case-insensitive, as PostgreSQL
  folds unquoted names).
- A primary key over several columns: set `primaryKey` on each of them.
- Unknown properties are ignored when reading, but the schema rejects them, which helps to find typos.

## Minimal example

```json
{
  "format": "ermaster2",
  "version": 2,
  "database": "postgresql",
  "diagram": {
    "tables": [
      { "id": "t_customer", "name": "customer", "comment": "Customers",
        "columns": [
          { "id": "c_id", "name": "id", "type": "bigint", "primaryKey": true, "notNull": true, "identity": "BY_DEFAULT" },
          { "id": "c_email", "name": "email", "type": "text", "notNull": true, "unique": true }
        ] },
      { "id": "t_order", "name": "orders",
        "columns": [
          { "id": "o_id", "name": "id", "type": "bigint", "primaryKey": true, "notNull": true },
          { "id": "o_customer", "name": "customer_id", "type": "bigint", "notNull": true },
          { "id": "o_at", "name": "ordered_at", "type": "timestamptz", "notNull": true, "defaultSql": "now()" }
        ] }
    ],
    "relationships": [
      { "id": "r_order_customer", "parent": "t_customer", "child": "t_order",
        "columns": [ { "child": "o_customer", "parent": "c_id" } ], "onDelete": "CASCADE" }
    ]
  }
}
```

## Editing with an AI while the app is open

With the app's AI interface (MCP, "Settings → AI interface (MCP)", see the manual) an AI changes the open model through
tools that address tables and columns by name, without touching the file. Editing the file as described here works
without that setup:

1. Open the `.erm2` file in ERMaster2.
2. Let the AI (e.g. Claude Code) edit the same file. Give it this page and the schema as instructions.
3. The app notices the change, checks it and shows it at once: new and changed elements get a green halo, a bar above
   the canvas summarizes the change and lists repairs. The change is one undo step.
4. **Keep** ends the highlighting; **Discard** goes back to the state before (saving then overwrites the file).
   **Save** writes the result, including automatic positions and repairs, back to the file.

When loading or on an external change the app repairs what is unambiguous (dangling references in relationships,
indexes, constraints, categories and note connections are removed; keys on views are dropped) and reports duplicate
IDs and names, which it does not guess at. The app's own saving is not treated as an external change.

The app also checks the input against the model's database (missing or malformed column types, blank, duplicate or padded names,
identity on a non-integer type …). A file with such errors is shown and the errors are listed; saving or exporting it asks
for confirmation first. Write column types as PostgreSQL does, e.g. `bigint`, `varchar(128)`, `timestamptz`, `text[]`.

## Versions

`version` is raised only for incompatible changes. New optional properties do not change the version. Files from a
newer version are rejected with a message. Version 2 added the required `database`; version 1 files are not migrated
(decision 2026-12-16) and must be imported again from their `.erm` source.
