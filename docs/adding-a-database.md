# Adding a database

Checklist of every place a new database (e.g. MySQL) touches. Database knowledge that is data belongs in the
configuration file, not in code; code asks `DialectConfig.of(diagram.database)`. Written after PostgreSQL and SQLite;
extend it with whatever the next database teaches.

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
    (`identityTypes`, `keyGeneration`), new table (`newTable`)
  - features: schemas, comments, collation, index methods, partial/expression indexes, referential actions,
    deferrable constraints, materialized views …
  - export: offered options with hints, `examples` (placeholders), `keywords` for highlighting
- [ ] New settings in the JSON need fields in `DialectConfig.kt` and in `dialect.schema.json`.
- [ ] **Reserved words are checked against the real database** (see `SqliteDatabaseTest`: every keyword is tried as a
      plain name); do not copy lists from documentation unchecked.

## 3. Model check and view columns

- [ ] `core/dialect` `ModelCheck.kt`: rules that are not data (e.g. SQLite: AUTOINCREMENT only on the single INTEGER
      primary key, STRICT types). What the database lacks is reported by the generic `unsupported()` warnings driven
      by the features of the configuration.
- [ ] `core/dialect` jvmMain `ViewColumns.kt`: naming of unnamed expressions and which result types can be derived
      (branches on `d.database`).

## 4. DDL generation

- [ ] New module `dialect/<id>` (Kotlin Multiplatform, like `dialect/sqlite`): `<Name>DdlGenerator` and
      `object <Name>Dialect : Dialect`; add it to `settings.gradle.kts`.
- [ ] `dialect/all` `Dialects.kt`: map the new `Database` entry; api dependency in its build file.
- [ ] Tests in `dialect/<id>/src/jvmTest`: generator samples, and a database test that **runs the DDL in the real
      database** (Testcontainers like PostgreSQL, or in-process like SQLite) and checks what the database stores.
- [ ] Corpus test: all models of `testdata/` switched to the new database must have no model check errors and must run.
- [ ] Generated scripts to `dialect/<id>/build/test-output/sql/`.

## 5. Import

- [ ] `core/erm-import` `ErmImporter.readDatabase()`: map the ERMaster name of the database (`<settings><database>`).
- [ ] Optional: schema import from the database in `core/db-import`, with a round trip test export → database → import.

## 6. UI

- [ ] `app` `NewModelDialog.kt`: description of the database in the choice.
- [ ] `app` `AppSettings.kt`: export options are stored per database automatically (`sql-export/<id>`).
- [ ] Panels show fields depending on the configuration; check `PropertiesPanel.kt` and `TableItems.kt` for anything new.
- [ ] UI tests (`DatabaseUiTest`): new model, panel, export dialog of the database.
- [ ] Web viewer (`web`): uses `Dialects.of`; check `DetailsPanel.kt` for new model fields.

## 7. Documentation and project

- [ ] `docs/manual.md` (German): section "Datenbank", export options table, model check tables; screenshots from the UI tests.
- [ ] `README.md` (modules, status), `CLAUDE.md` (module table, build and test notes), `docs/status.md`.
- [ ] GitHub project item to Done.
