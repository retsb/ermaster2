# GUI-Konzept: Vorlage ERMaster, modernisiert

Grundlage sind die Screenshots in `ER Master_files/` (gespeichertes Handbuch, Bildnamen in Klammern).
Die Bedienung von ERMaster hat sich bewährt. Wir übernehmen ihre **Abläufe**, nicht die Optik von 2010 und nicht die Eclipse-Einbettung.

## 1. Was wir übernehmen

### Hauptfenster (`view_editor`, `table_new_01`, `view_outline`)
- **Werkzeugpalette links:** Select | Table, View | 1:N Relation, Relation by existing columns, N:M Relation, Self Relation | Note, Connect Note | Category.
  Die Arbeitsweise bleibt gleich: Werkzeug wählen, auf die Zeichenfläche klicken bzw. von Tabelle zu Tabelle ziehen. Danach springt die Palette wieder auf „Select“.
- **Zeichenfläche mit Raster**, Zoom, Mehrfachauswahl per Rahmen, Verschieben und Größenänderung über Anfasser.
- **Kategorie-Tabs unter der Zeichenfläche** („All“, Kategorie 1, …). Kommt kurz nach V1.
- **Outline rechts:** Baum aus Tabellen, Views, Indizes und Sequenzen plus Mini-Übersicht des Diagramms zum Navigieren.

### Tabellendarstellung (`reration_1_n_*`, `design_*`)
- Kopf mit Tabellennamen, darunter eine Zeile je Spalte: `NAME TYP (NN) (UNN)`.
  - PK-Spalten **rot** mit Schlüsselsymbol.
  - FK-Spalten **grün** mit Schlüsselsymbol.
  - Beim Markieren einer Beziehung werden die beteiligten Spalten hervorgehoben: referenzierte rot hinterlegt, FK grün (`reration_1_n_04`).
- **Detailstufen** (`viewmode_03`): nur Tabellenname / nur Schlüssel / Spaltennamen / Spaltennamen + Schlüssel / Detail ohne Typ / Detail.
- **Notation** IE (Krähenfuß) und IDEF1X (`notation_01/02`). V1: IE, IDEF1X später.
- **Designs** Funny / Frame / Simple (`design_*`). V1: ein modernes Standard-Design (abgerundet, ruhige Farben), dazu eventuell „Simple“ für Druck und Export.
- Farbe pro Tabelle wählbar.

### Beziehungen (`reration_1_n_*`, `reration_mod_02`)
- 1:N ziehen vom **Eltern** zum **Kind**: Die FK-Spalte wird automatisch im Kind angelegt, ihr Name und Typ kommen von der PK-Spalte.
- Dialog „Relation“: Constraint-Name, ON UPDATE / ON DELETE, referenzierte Spalte oder Unique Key, Multiplizität für Eltern und Kind.
- Knickpunkte, „Right Angle Line“ (orthogonale Linien), „Back to the default“.

### Tabellen-Dialog (`column_new_03`, `column_constraint_01`, `complex_unique_key_*`)
Tabs: **Attribute** | Description | Complex Unique Key | Constraint/Option | Index | Advanced Settings.
- Das Spalten-Grid hat die Spalten PK, FK, Name, Typ, NOT NULL, UNIQUE und die Knöpfe Add / Edit / Delete / Up / Down / **Quick Add**.
- Quick Add (`quick_add_*`) ist ein tabellarisches Schnellerfassen mit Einfügen aus der Zwischenablage (TSV aus Excel). Wird übernommen.

### Spalten-Dialog (`column_new_02`, `column_constraint_02`)
PK / NOT NULL / UNIQUE / AUTO_INCREMENT, Name, Typ + Länge + Nachkommastellen, Beschreibung, Default.

### Index-Dialog (`column_index_new_*`)
UNIQUE, Name, Typ, Beschreibung, Liste „Alle Spalten“ ↔ „Index-Spalten“ (Add/Remove/Up/Down, DESC pro Spalte).

### Exporte (`export_ddl_02`, `export_picture_02`)
- DDL: Auswahl DROP/CREATE pro Objektart, Kommentar-Quelle, Kategorie, Zieldatei, „Datei nach dem Speichern öffnen“.
- Bild: Zieldatei, Kategorie, optional ein Bild je Kategorie.

### Kontextmenü auf der Zeichenfläche (`notation_03`)
Undo/Redo, Copy/Paste/Delete, Select All, Edit all attributes, Ausrichten, Display ▸ (View Mode, Notation, Notation Level, Design), Import ▸, Export ▸, Find.

## 2. Was wir modernisieren

| ERMaster | Neu |
|---|---|
| Logischer + physischer Name überall (Grids, Dialoge, Export) | nur **Name** + **Kommentar** |
| „Word“-Feld und Wörterbuch im Spaltendialog | entfällt in V1 |
| Spalten bearbeiten nur über modale Dialoge | **Inline-Bearbeitung** im Spalten-Grid (Name, Typ, NN, PK direkt in der Zeile); Detaildialog nur für Seltenes |
| Viele modale Dialoge (Tabelle, Spalte, Index, Relation) | **Eigenschaftenbereich rechts** (nicht modal), der sich der Auswahl anpasst. Ein Doppelklick öffnet die Tabelle groß als Editor-Tab oder Dialog. |
| Typauswahl: generische ERMaster-Typen + Länge/Decimal-Felder | Typ als Freitext mit Autovervollständigung aus dem PostgreSQL-Katalog, z. B. `varchar(255)`, `numeric(10,2)`, `jsonb`, `uuid`, `text[]` |
| AUTO_INCREMENT + Sequenz-Einstellungen | **Identity** (`GENERATED ALWAYS/BY DEFAULT AS IDENTITY`) mit Optionen; `serial` nur noch beim Import |
| Index-Typ als leeres Freitextfeld, „FULL TEXT“ (MySQL) | Methode btree/hash/gin/gist/brin/spgist, Operator-Klasse je Spalte, Ausdrucks-Spalten, `INCLUDE`, `WHERE` (partiell), `NULLS NOT DISTINCT` |
| Freitext „Constraint/Option“ der Tabelle | strukturierte Check/Unique/Exclusion-Constraints mit `DEFERRABLE`; Freitext bleibt als Ausweg |
| Tablespace-Umgebungen, Ant, Excel- und HTML-Vorlagen | entfällt |
| Default-Wert: Freitext mit Quote-Heuristik | Umschalter **Wert / SQL-Ausdruck** |
| DDL nur in Datei | DDL-**Vorschau** mit Syntax-Highlighting, Kopieren, Speichern; optional Live-Vorschau für die markierte Tabelle |
| Bild: PNG, JPEG, BMP | PNG (wählbare Auflösung), **SVG**, PDF |
| Problems-View | Prüfhinweise (z. B. FK ohne Index, doppelte Namen, reservierte Wörter) in einer Liste am unteren Rand |
| Eclipse-Look | modernes, ruhiges Theme, Hell/Dunkel |

## 3. Layout-Skizze V1

```
┌───────────────────────────────────────────────────────────────────────────┐
│ Menü / Toolbar: Neu Öffnen Speichern | Undo Redo | Zoom | Export SQL/Bild │
├──────┬─────────────────────────────────────────────┬──────────────────────┤
│Palette│                                            │ Eigenschaften        │
│ ▸Sel. │        Zeichenfläche (Raster, Zoom)        │  (Tabelle/Spalten-   │
│ Table │   ┌─────────┐          ┌──────────┐        │   Grid, Indizes,     │
│ View  │   │ ITEM    │>|──────|─│ CATEGORY │        │   Constraints, …)    │
│ 1:N   │   │ id  PK  │          │ id   PK  │        ├──────────────────────┤
│ …     │   └─────────┘          └──────────┘        │ Outline / Übersicht  │
├──────┴─────────────────────────────────────────────┴──────────────────────┤
│ Tabs: Alle | Kategorie …            │ Prüfhinweise (n)  │ DDL-Vorschau     │
└───────────────────────────────────────────────────────────────────────────┘
```
