# Analysis of ERMaster → new development

As of: 2026-12-16

## 1. Sources

| What | Where |
|---|---|
| Source code (SVN r128, plugin version `1.0.0.v20141214-2153`) | `legacy/svn/org.insightech.er/`, mirrored from `https://svn.code.sf.net/p/ermaster/svn/org.insightech.er/` |
| Type mapping table (extracted from `resources/SqlType.xls`) | `legacy/sqltypes.csv` |
| Manual | https://ermaster.sourceforge.net/content/manual/en/index.html |
| License | Apache License 2.0 (according to the SourceForge project page; the code has no license headers) |

The repository also contains `org.insightech.er.ant` (Ant tasks), `…feature`, `…update` (update site) and `…extentions.sample`. These are not relevant for us and were not downloaded.

Project state: the last change dates from December 2014. It was built against Eclipse 4.3 and Java 5. Third-party libraries are Apache POI 3.7 and commons-codec 1.3.

## 2. Size of the legacy code

711 Java files, 87,124 lines.

| Area | Files | Lines | Relevant for us? |
|---|---:|---:|---|
| `editor/view` (dialogs, figures, actions, SWT/GEF) | 213 | 26,800 | no, replaced completely |
| `editor/controller` (GEF EditParts, commands, policies) | 140 | 12,236 | no, only as a hint for workflows |
| `editor/model/diagram_contents` (domain model) | 55 | 6,309 | **yes, as a reference** for the new model |
| `editor/model/dbexport` (DDL, Excel, HTML, image, Java, test data) | 74 | 10,882 | DDL and image as a reference, the rest later |
| `editor/model/dbimport` (reverse engineering) | 6 | 2,055 | later |
| `editor/persistent` (loading/saving `.erm`) | 4 | 3,997 | **yes, essential** for the `.erm` import |
| `db` (dialects for 11 databases, SqlType) | 114 | 8,778 | PostgreSQL and the type table |
| other (`common`, `preference`, `util`, `wizard`) | 44 | 6,899 | no |

Measured by Eclipse dependencies, the domain model is clean: only 1 of 55 files imports `org.eclipse.*`. In DDL generation it is 15 of 27 files (dialogs, IFile, progress monitor). The image export, however, depends entirely on GEF and SWT because it takes a snapshot of the editor figures.

**Conclusion:** About 75 % of the code concerns the Eclipse UI and GEF and is of no value to us. Valuable are the `.erm` format, the domain model, the type table and the DDL logic. That is where the domain knowledge lies, which we rebuild rather than copy.

## 3. Features according to the manual

- **Diagram:** tables, views, notes, embedded images. Relationships 1:N, N:M (creates a junction table) and self relationships, bendpoints, Bézier lines. IE or IDEF1X notation, six detail levels, display of logical, physical or both names, three table styles (Funny, Frame, Simple), colors and font per element.
- **Table:** columns with PK, NOT NULL, UNIQUE, CHECK, default, auto increment with sequence settings, character set and collation. Plus multi-column unique keys, indexes, table constraint and option, schema, tablespace. Columns can be created via Quick Add from the clipboard (TSV).
- **Model-wide:** dictionary (reusable column definitions, "words"), column groups (e.g. audit columns), categories (partial views as tabs), sequences, triggers, tablespaces, model properties (stamp), change tracking, translation dictionary logical → physical.
- **Export:** DDL, image, Excel (via templates), HTML, Java/Hibernate, test data, dictionary as CSV, DDL directly against the database.
- **Import:** from the database (JDBC) and from another `.erm` file.
- **Other:** find and replace, validation (Problems view), printing, Ant tasks, extension point.
- **Databases:** Access, DB2, H2, HSQLDB, MySQL, Oracle, PostgreSQL, SQLite, SQL Server, SQL Server 2008. The type table additionally lists Tibero and CUBRID.

## 4. The `.erm` format (important for compatibility)

The format is UTF-8 XML without a schema and without a version number. The writer (`PersistentXmlImpl`) builds it by string concatenation, the loader (`XMLLoader`) reads it via DOM.

### 4.1 Structure (simplified)

```
<diagram>
  <dbsetting>…</dbsetting>            JDBC connection (incl. password in plain text!)
  <page_setting>…</page_setting>      print settings
  <category_index>, <zoom>, <x>, <y>, <default_color>, <color>, <font_name>, <font_size>
  <settings>                          database (e.g. "PostgreSQL"), notation, view_mode,
                                      table_style, category_settings, export_setting,
                                      model_properties, table_properties (default), …
  <dictionary> <word>…</word>* </dictionary>
  <tablespace_set>…
  <contents>
     <table>  id, x, y, width, height, color, font,
              <connections> (= INCOMING connections: relation | comment_connection)
              physical_name, logical_name, description, constraint, primary_key_name, option,
              <columns> (normal_column | column_group reference)*
              <indexes> <inidex>…</inidex>* </indexes>        ← the typo "inidex" is part of the format
              <complex_unique_key_list>…
              <table_properties> schema, tablespace_id, without_oids …
     <view>  …, <sql>, <columns>, <view_properties>
     <note>  …, <text>
     <image> …, <data> (Base64), hue/saturation/brightness/alpha
  </contents>
  <column_groups>, <test_data_list>, <sequence_set>, <trigger_set>
  <change_tracking_list>
</diagram>
```

### 4.2 Pitfalls for a compatible importer

1. **Columns have hardly any data of their own.** A `normal_column` refers via `word_id` to a word in the `<dictionary>`, which holds physical and logical name, type, length, decimals, array, unsigned and description. Without a word, the loader builds one from the column's own fields.
2. **Foreign key columns** have `referenced_column` and `relation` (IDs). They inherit name and type from the referenced column; their own `physical_name` and `logical_name` only override when set. Resolution is recursive because FK chains are possible (`LoadContext.resolve/reduce`).
3. **Connections hang off the target node** (`<connections>` = incoming connections) and refer to nodes by ID via `source` and `target`.
4. **IDs** are numbers that are only valid within one file, separately for nodes, columns, connections, words, groups, unique keys and tablespaces.
5. **"Deep" field lookup:** the loader reads values with `getElementsByTagName(tag).item(0)`. That is the *first descendant* in document order, not the direct child. For missing elements, an element of the same name further down applies (e.g. a column's `description` instead of the table's). Our importer must either reproduce this deliberately or cleanly use direct children; the real test files decide.
6. **Types** are stored as generic ERMaster type IDs (e.g. `varchar(n)`, `numeric(p,s)`, `bigserial`). The name of each ID in each database is in `SqlType.xls`, extracted to `legacy/sqltypes.csv` (134 types × 13 databases). This also allows mapping MySQL or Oracle models to PostgreSQL.
7. **Escaping:** line breaks and tabs are encoded as `&#x0A;`/`&#x09;`. Defaults have symbolic values (`<EMPTY_STRING>`, `<CURRENT_TIME>` and localized variants → `ResourceString.normalize`).
8. **Outdated:** `without_oids` (gone since PostgreSQL 12), `serial`/`bigserial` instead of identity columns, index `type` as free text, `full_text` for MySQL only.
9. **Security:** `dbsetting/password` is stored in plain text in the file. We do not read it and never write it.
10. The format has **no version identifier**. Older files (before 1.0) lack elements that the loader fills with defaults. We need test files from different versions.

### 4.3 Test corpus: real files from another project

20 `.erm` files, all PostgreSQL, format state 1.0, last changes up to 12/2026. Evaluated with a script; the files themselves stay unchanged in place.

| Property | Count | Consequence for V1 |
|---|---:|---|
| Tables / columns | 260 / 1,805 | core |
| of which columns with `word_id` | 1,487 | dictionary resolution is mandatory |
| FK columns (of which with their own name) | 318 (308) | FK inheritance *and* override needed, also multi-column FKs (relationships < FK columns) |
| Relationships / bendpoints | 314 / 60 | core |
| Indexes (unique / non-unique) | 340 (194 / 146), index `type` always empty | method (GIN etc.) is new with us |
| Multi-column unique keys | 6 | V1 |
| Notes | 105 | V1 (display and edit notes) |
| Categories | 16 in 4 files | **kept on import**, display as tabs soon after V1 |
| Free-text table constraint | 7, e.g. `UNIQUE NULLS NOT DISTINCT (…)`, `UNIQUE (…) DEFERRABLE` | workarounds for missing features. V1 keeps them as raw SQL, the new model represents them in structured form. |
| Column groups, sequences, triggers, tablespaces, views, test data, change tracking | 0 | V1: not needed, import "best effort" only |
| Arrays | 22 words | V1 |
| `without_oids=true` | 4 tables | ignore on import |
| logical name ≠ physical name | 1 of 773 words | **Decided:** no logical names. A differing logical name is appended to the comment on import. |
| `<dbsetting>` (password) | not present | – |

**Types in use:** `varchar(n)` 343, `bigint` 97, `timestamp with time zone` 62, `text` 61, `integer` 43, `boolean` 42, `bigserial` 37, `date` 34, **`jsonb` 29**, `uuid` 14, `blob` 5, **`json` 3**, `time with time zone` 2, `float` 1.
`jsonb` and `json` are **not** in the original type table. The installation that produced the files therefore had an extended `SqlType.xls` or was a fork. The importer must hence take unknown type IDs over unchanged as PostgreSQL types.

**Defaults:** among others `CURRENT_TIMESTAMP`, `<CURRENT TIME>` (symbolic value, becomes `CURRENT_TIMESTAMP`), `'{}'`, `TRUE`/`false` (inconsistent spelling), numbers, text without quotes (`en`, `medium`, `n/a`).
ERMaster's rule (`DDLCreator.doesNeedQuoteDefaultValue`) is a heuristic: for numeric types the value goes into the DDL unchanged. The same applies to time and date types as long as the value does not start with a digit (e.g. `CURRENT_TIMESTAMP`). For all other types it is quoted and escaped. That turns `{}` for `jsonb` correctly into `'{}'`, but `'{}'` into `'''{}'''`, which is wrong. **New model:** a default is explicitly either a *literal* or an *SQL expression*. The importer converts old values with this heuristic and reports doubtful cases.

**Referential actions:** `ON DELETE` CASCADE, RESTRICT, SET NULL; `ON UPDATE` CASCADE, RESTRICT. The cardinalities occur in 6 combinations.

Every column contains a (mostly empty) `<sequence>` element for the auto increment settings. This is part of the format and not a special case.

### 4.4 Decision on handling the format

- `.erm` is **read only**. We never write it.
- The new format is independent and **not compatible**. None of the quirks of `.erm` are adopted: no dictionary, no logical names, no incoming connections on the node, no `inidex`.
- The importer reproduces only as much as is needed for a correct result with the test corpus: resolve the dictionary, let FK columns inherit, map types, convert defaults. Everything else (export, print and translation settings, test data, tracking …) is discarded.

## 5. What is outdated in the old system (starting points for modernization)

- **PostgreSQL support at the level of roughly 8.x/9.x:** missing are identity columns, generated columns, index methods with parameters (GIN, GiST, BRIN, SP-GiST, hash), operator classes (`gin_trgm_ops`, `jsonb_path_ops`), partial and expression indexes, `INCLUDE`, `NULLS NOT DISTINCT`, exclusion constraints, partitioning, enums, domains, `jsonb` and `uuid` as first-class types, extensions, materialized views and `DEFERRABLE`.
- **DDL generation by string concatenation** with dialect subclasses. An intermediate model (DDL AST) with one renderer per dialect would be cleaner.
- **Mutable model closely tied to GEF notifications:** undo/redo runs via GEF commands.
- **Image export** takes a snapshot of the editor figures: raster formats only, no vector export.
- **Japan focus:** logical (Japanese) and physical names are central. **Decided:** the new model only knows one name plus a comment.

## 6. Derived scope for version 1

**Must**
1. Load `.erm` (read-only) for all database types. Types are mapped to PostgreSQL via the type table; unknown types are kept as raw types with a warning.
2. Save and load an own, new file format (not backward compatible, versioned).
3. Diagram editor: create, move, edit and delete tables and views; 1:N relationships incl. FK columns; bendpoints; zoom; undo/redo; multi-selection.
4. Table editor: columns, PK, NOT NULL, default, check, unique, indexes, comments.
5. Up-to-date PostgreSQL model and DDL: identity, generated columns, index methods (GIN …) with operator classes, partial and expression indexes, `INCLUDE`, schemas, comments, sequences.
6. Export SQL (DDL script) and images (PNG, plus SVG and possibly PDF).

**Later** (order according to the priorities): reverse engineering from PostgreSQL, model-to-database comparison (migration scripts), more dialects (MySQL → Oracle → SQL Server → SQLite → H2), categories, dictionary and column groups, HTML/Markdown documentation.

**Not for now:** Excel templates, Java/Hibernate, test data, Ant tasks, extension point, printing via an own dialog (PDF export instead), change tracking (Git is better for that).

What happens in V1 with **categories, column groups and the dictionary** from old `.erm` files:
- Groups are resolved into ordinary columns on import.
- Words are merged into the columns.
- Categories occur in the test corpus (4 of 20 files) and are therefore kept in the model. The tab view comes shortly after V1.
- Notes are part of V1.
- Free-text table constraints are taken over as raw SQL.

This way no information is lost on loading.

## 7. Technology: JavaFX vs. Kotlin + Compose Multiplatform Desktop

Both run on the JVM (JDBC available for all six target databases) and can be shipped for Linux, Windows and macOS with `jpackage`.

| Criterion | JavaFX | Compose Desktop |
|---|---|---|
| Diagram canvas (custom drawing, hit testing, zoom) | good (Canvas or scene graph) | good (Canvas/Skia) |
| **Same code for screen and image export** | PNG via `snapshot`, SVG only with own output | Skia can draw directly onto PNG, SVG and PDF surfaces: one renderer for everything |
| Ready-made desktop controls (editable tables, trees, property sheets) | **very mature** (TableView, TreeView, ControlsFX) | weaker: build the table grid yourself or use JetBrains Jewel |
| State model, undo/redo | imperative, properties and listeners | declarative: immutable model + snapshots → undo almost for free |
| "Modern" look | good with the AtlantaFX theme | modern out of the box |
| Language | Java 25 | Kotlin (easy to read for Java developers) |

**Top 3 advantages of Compose Desktop**
1. **One renderer for screen and export:** Skia draws the same diagram commands to the screen, to PNG, SVG or PDF. The export therefore looks exactly like the editor.
2. **Declarative UI + immutable model:** the UI follows from the state. Undo/redo are state snapshots, and there is no tangle of listeners and bindings. Kotlin (data classes, sealed classes, null safety) makes the model, importer and DDL generator more compact.
3. **Modern, actively developed ecosystem** from JetBrains: contemporary look, hot reload and the option to offer e.g. a browser viewer later (Compose Multiplatform/Wasm).

**Top 3 advantages of JavaFX**
1. **Mature desktop controls:** editable `TableView`, `TreeView`, property sheets (ControlsFX), keyboard navigation, accessibility. Exactly what the column grid, index dialog and Quick Add need. In Compose an editable grid has to be built by hand.
2. **Pure Java, very stable:** no second language, a large knowledge base, long-term maintenance (OpenJFX), CSS theming (e.g. AtlantaFX) and Scene Builder.
3. **Scene graph for the diagram:** every table is its own node with hit testing, events, dragging and zoom via transformation. Less custom work for interaction. There is also a built-in printing API.

**Recommendation (adopted): Kotlin + Compose Desktop.** The core work is the diagram, which is drawn by hand anyway. Sharing the renderer between screen and export and the declarative model with simple undo outweigh JavaFX's more mature table controls. The risk "editable column table in Compose" was to be checked specifically in the prototype. If it had turned out badly, JavaFX would have been plan B: model, importer and DDL are UI-independent and would have been kept.

## 8. Proposed architecture (Gradle multi-module, Kotlin)

The original proposal; the actual module layout is described in `CLAUDE.md` and `README.md`
(e.g. `core/erm-import` instead of `core/legacy-erm`, plus `core/edit`).

```
ermaster2/
  core/model          domain model, immutable, no UI dependency
  core/format         new file format (JSON + schema version, stable IDs, diff-friendly)
  core/legacy-erm     .erm importer (+ type table from sqltypes.csv)
  dialect/postgres    type catalog, DDL generator (via DDL AST), later reverse engineering (JDBC)
  render              layout and drawing of the diagram on an abstract canvas → screen/PNG/SVG/PDF
  app                 Compose desktop UI
  cli (optional)      headless: .erm/.json → DDL/PNG (replaces the Ant tasks, good for CI)
```

**Test strategy:**
- Golden-file tests for the import (`.erm` → model dump) and the DDL.
- The generated DDL runs automatically against a real PostgreSQL (Testcontainers).
- Render snapshot tests for the image export.

### Reference outputs in the test corpus

`testdata/` (local only) contains the DDL generated by ERMaster (`*.sql`) for 14 models, the image (`*.png`) for 16, plus `reqif.pgerd` (pgAdmin ERD). The DDL serves as a reference for comparison with our generator, where differences due to modernization may be intended (identity instead of bigserial). The PNG is the visual reference. The DDL contains column comments as `-- …` lines.

## 9. Next steps

The original sequence of steps (scaffolding, model and import, rendering, DDL and image export, editing, format,
packages) has been implemented. Open work is tracked as issues in the GitHub project; basic decisions and known limitations are kept in `docs/decisions.md`.
