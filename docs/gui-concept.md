# GUI concept: ERMaster as a model, modernized

Based on the screenshots in `ER Master_files/` (saved manual, image names in parentheses).
ERMaster's way of working has proven itself. We adopt its **workflows**, not the 2010 look and not the Eclipse embedding.
The user interface of ERMaster2 is German; the labels below are given in English for readability.

## 1. What we adopt

### Main window (`view_editor`, `table_new_01`, `view_outline`)
- **Tool palette on the left:** Select | Table, View | 1:N Relation, Relation by existing columns, N:M Relation, Self Relation | Note, Connect Note | Category.
  The workflow stays the same: pick a tool, click on the canvas or drag from table to table. Afterwards the palette switches back to "Select".
- **Canvas with grid**, zoom, multi-selection by marquee, moving and resizing via handles.
- **Category tabs below the canvas** ("All", category 1, …). Comes shortly after V1.
- **Outline on the right:** tree of tables, views, indexes and sequences plus a mini overview of the diagram for navigation.

### Table rendering (`reration_1_n_*`, `design_*`)
- Header with the table name, below one row per column: `NAME TYPE (NN) (UNN)`.
  - PK columns **red** with a key symbol.
  - FK columns **green** with a key symbol.
  - Selecting a relationship highlights the involved columns: referenced ones with a red background, FK green (`reration_1_n_04`).
- **Detail levels** (`viewmode_03`): table name only / keys only / column names / column names + keys / detail without type / detail.
- **Notation** IE (crow's foot) and IDEF1X (`notation_01/02`). V1: IE, IDEF1X later.
- **Designs** Funny / Frame / Simple (`design_*`). V1: one modern default design (rounded, calm colors), possibly plus "Simple" for print and export.
- Color selectable per table.

### Relationships (`reration_1_n_*`, `reration_mod_02`)
- Drag 1:N from the **parent** to the **child**: the FK column is created in the child automatically, its name and type come from the PK column.
- "Relation" dialog: constraint name, ON UPDATE / ON DELETE, referenced column or unique key, multiplicity for parent and child.
- Bendpoints, "Right Angle Line" (orthogonal lines), "Back to the default".

### Table dialog (`column_new_03`, `column_constraint_01`, `complex_unique_key_*`)
Tabs: **Attribute** | Description | Complex Unique Key | Constraint/Option | Index | Advanced Settings.
- The column grid has the columns PK, FK, name, type, NOT NULL, UNIQUE and the buttons Add / Edit / Delete / Up / Down / **Quick Add**.
- Quick Add (`quick_add_*`) is a tabular quick entry with paste from the clipboard (TSV from Excel). Will be adopted.

### Column dialog (`column_new_02`, `column_constraint_02`)
PK / NOT NULL / UNIQUE / AUTO_INCREMENT, name, type + length + decimals, description, default.

### Index dialog (`column_index_new_*`)
UNIQUE, name, type, description, list "all columns" ↔ "index columns" (Add/Remove/Up/Down, DESC per column).

### Exports (`export_ddl_02`, `export_picture_02`)
- DDL: choice of DROP/CREATE per object type, comment source, category, target file, "open file after saving".
- Image: target file, category, optionally one image per category.

### Canvas context menu (`notation_03`)
Undo/Redo, Copy/Paste/Delete, Select All, Edit all attributes, alignment, Display ▸ (View Mode, Notation, Notation Level, Design), Import ▸, Export ▸, Find.

## 2. What we modernize

| ERMaster | New |
|---|---|
| Logical + physical name everywhere (grids, dialogs, export) | only **name** + **comment** |
| "Word" field and dictionary in the column dialog | dropped in V1 |
| Columns can only be edited in modal dialogs | **Inline editing** in the column grid (name, type, NN, PK directly in the row); details only for rarely used settings |
| Many modal dialogs (table, column, index, relation) | **Properties panel on the right** (non-modal) that adapts to the selection; since #184 dialogs with tabs as a choice |
| Type selection: generic ERMaster types + length/decimal fields | type as free text, planned with completion from the PostgreSQL catalog, e.g. `varchar(255)`, `numeric(10,2)`, `jsonb`, `uuid`, `text[]` |
| AUTO_INCREMENT + sequence settings | **Identity** (`GENERATED ALWAYS/BY DEFAULT AS IDENTITY`); `serial` only on import or optionally converted on export |
| Index type as an empty free-text field, "FULL TEXT" (MySQL) | method btree/hash/gin/gist/brin/spgist, operator class per element, expression elements, `INCLUDE`, `WHERE` (partial), `NULLS NOT DISTINCT` |
| Free-text "Constraint/Option" of the table | structured check/unique constraints with `DEFERRABLE`; free text remains as a fallback |
| Tablespace environments, Ant, Excel and HTML templates | dropped |
| Default value: free text with a quoting heuristic | toggle **value / SQL expression** |
| DDL only to a file | DDL **preview** with syntax highlighting, copy, save |
| Image: PNG, JPEG, BMP | PNG, **SVG** (PDF later) |
| Problems view | validation hints (e.g. FK without index, duplicate names, reserved words) in a list at the bottom |
| Eclipse look | modern, calm theme, light/dark |

## 3. Layout sketch V1

```
┌───────────────────────────────────────────────────────────────────────────┐
│ Menu: File | Edit | Export                                                │
├──────┬─────────────────────────────────────────────┬──────────────────────┤
│Palette│                                            │ Properties           │
│ ▸Sel. │        Canvas (grid, zoom)                 │  (table/column       │
│ Table │   ┌─────────┐          ┌──────────┐        │   grid, indexes,     │
│ View  │   │ ITEM    │>|──────|─│ CATEGORY │        │   constraints, …)    │
│ 1:N   │   │ id  PK  │          │ id   PK  │        ├──────────────────────┤
│ …     │   └─────────┘          └──────────┘        │ Outline / overview   │
├──────┴─────────────────────────────────────────────┴──────────────────────┤
│ Tabs: All | category …              │ Hints (n)         │ status bar       │
└───────────────────────────────────────────────────────────────────────────┘
```
