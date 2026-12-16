# Bestandsanalyse ERMaster → Neuentwicklung

Stand: 16.12.2026

## 1. Quellen

| Was | Wo |
|---|---|
| Quellcode (SVN r128, Plugin-Version `1.0.0.v20141214-2153`) | `legacy/svn/org.insightech.er/`, gespiegelt von `https://svn.code.sf.net/p/ermaster/svn/org.insightech.er/` |
| Typ-Mapping-Tabelle (aus `resources/SqlType.xls` extrahiert) | `legacy/sqltypes.csv` |
| Handbuch | https://ermaster.sourceforge.net/content/manual/en/index.html |
| Lizenz | Apache License 2.0 (laut SourceForge-Projektseite; im Code stehen keine Lizenz-Header) |

Das Repository enthält außerdem `org.insightech.er.ant` (Ant-Tasks), `…feature`, `…update` (Update-Site) und `…extentions.sample`. Für uns ist das nicht relevant, deshalb habe ich es nicht heruntergeladen.

Zum Stand des Projekts: Die letzte Änderung ist vom Dezember 2014. Gebaut wurde gegen Eclipse 4.3 und Java 5. Fremdbibliotheken sind Apache POI 3.7 und commons-codec 1.3.

## 2. Umfang des Altcodes

711 Java-Dateien, 87.124 Zeilen.

| Bereich | Dateien | Zeilen | Für uns relevant? |
|---|---:|---:|---|
| `editor/view` (Dialoge, Figures, Actions, SWT/GEF) | 213 | 26.800 | nein, wird komplett ersetzt |
| `editor/controller` (GEF EditParts, Commands, Policies) | 140 | 12.236 | nein, nur als Hinweis auf Bedienabläufe |
| `editor/model/diagram_contents` (Fachmodell) | 55 | 6.309 | **ja, als Vorlage** für das neue Modell |
| `editor/model/dbexport` (DDL, Excel, HTML, Bild, Java, Testdaten) | 74 | 10.882 | DDL und Bild als Vorlage, der Rest später |
| `editor/model/dbimport` (Reverse Engineering) | 6 | 2.055 | später |
| `editor/persistent` (Laden/Speichern von `.erm`) | 4 | 3.997 | **ja, maßgeblich** für den `.erm`-Import |
| `db` (Dialekte für 11 DBs, SqlType) | 114 | 8.778 | PostgreSQL und Typtabelle |
| übrige (`common`, `preference`, `util`, `wizard`) | 44 | 6.899 | nein |

Gemessen an Eclipse-Abhängigkeiten ist das Fachmodell sauber: Nur 1 von 55 Dateien importiert `org.eclipse.*`. In der DDL-Erzeugung sind es 15 von 27 Dateien (Dialoge, IFile, Fortschrittsanzeige). Der Bildexport hängt dagegen komplett an GEF und SWT, weil er die Editor-Figures abfotografiert.

**Fazit:** Rund 75 % des Codes betreffen Eclipse-UI und GEF und sind für uns wertlos. Wertvoll sind das `.erm`-Format, das Fachmodell, die Typtabelle und die DDL-Logik. Dort steckt das Domänenwissen, das wir nachbauen, nicht kopieren.

## 3. Funktionsumfang laut Handbuch

- **Diagramm:** Tabellen, Views, Notizen, eingefügte Bilder. Beziehungen 1:N, N:M (erzeugt eine Beziehungstabelle) und Selbstbeziehungen, Knickpunkte, Bezier-Linien. Notation IE oder IDEF1X, sechs Detailstufen, Anzeige logischer, physischer oder beider Namen, drei Tabellenstile (Funny, Frame, Simple), Farben und Schrift pro Element.
- **Tabelle:** Spalten mit PK, NOT NULL, UNIQUE, CHECK, Default, Auto-Increment samt Sequenz-Einstellungen, Zeichensatz und Collation. Dazu mehrspaltige Unique Keys, Indizes, Tabellen-Constraint und -Option, Schema, Tablespace. Spalten lassen sich per Quick-Add aus der Zwischenablage (TSV) anlegen.
- **Modellweit:** Wörterbuch (wiederverwendbare Spaltendefinitionen, „Word“), Spaltengruppen (z. B. Audit-Spalten), Kategorien (Teilansichten als Tabs), Sequenzen, Trigger, Tablespaces, Modell-Eigenschaften (Stempel), Änderungshistorie („Change Tracking“), Übersetzungswörterbuch logisch → physisch.
- **Export:** DDL, Bild, Excel (über Vorlagen), HTML, Java/Hibernate, Testdaten, Wörterbuch als CSV, DDL direkt gegen die DB.
- **Import:** aus der DB (JDBC) und aus einer anderen `.erm`-Datei.
- **Sonstiges:** Suchen und Ersetzen, Validierung (Problems-View), Drucken, Ant-Tasks, Extension Point.
- **Datenbanken:** Access, DB2, H2, HSQLDB, MySQL, Oracle, PostgreSQL, SQLite, SQL Server, SQL Server 2008. Die Typtabelle führt zusätzlich Tibero und CUBRID.

## 4. Das `.erm`-Format (wichtig für die Kompatibilität)

Das Format ist XML in UTF-8 ohne Schema und ohne Versionsnummer. Der Writer (`PersistentXmlImpl`) baut es per String-Verkettung zusammen, der Loader (`XMLLoader`) liest es per DOM.

### 4.1 Struktur (vereinfacht)

```
<diagram>
  <dbsetting>…</dbsetting>            JDBC-Verbindung (inkl. Passwort im Klartext!)
  <page_setting>…</page_setting>      Druckeinstellungen
  <category_index>, <zoom>, <x>, <y>, <default_color>, <color>, <font_name>, <font_size>
  <settings>                          database (z. B. "PostgreSQL"), notation, view_mode,
                                      table_style, category_settings, export_setting,
                                      model_properties, table_properties (Default), …
  <dictionary> <word>…</word>* </dictionary>
  <tablespace_set>…
  <contents>
     <table>  id, x, y, width, height, color, font,
              <connections> (= EINGEHENDE Verbindungen: relation | comment_connection)
              physical_name, logical_name, description, constraint, primary_key_name, option,
              <columns> (normal_column | column_group-Referenz)*
              <indexes> <inidex>…</inidex>* </indexes>        ← Tippfehler "inidex" ist Teil des Formats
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

### 4.2 Fallstricke für einen kompatiblen Importer

1. **Spalten haben fast keine eigenen Daten.** Eine `normal_column` verweist per `word_id` auf ein Wort im `<dictionary>`. Dort stehen physischer und logischer Name, Typ, Länge, Nachkommastellen, Array, unsigned und Beschreibung. Ohne Wort baut der Loader eines aus den Feldern der Spalte selbst.
2. **Fremdschlüsselspalten** haben `referenced_column` und `relation` (IDs). Name und Typ erben sie von der referenzierten Spalte, ihre eigenen `physical_name` und `logical_name` überschreiben nur, wenn sie gesetzt sind. Die Auflösung läuft rekursiv, weil FK-Ketten möglich sind (`LoadContext.resolve/reduce`).
3. **Verbindungen hängen am Ziel-Knoten** (`<connections>` = eingehende Verbindungen) und verweisen über `source` und `target` per ID auf Knoten.
4. **IDs** sind Zahlen, die nur innerhalb einer Datei gelten, jeweils getrennt für Knoten, Spalten, Verbindungen, Wörter, Gruppen, Unique Keys und Tablespaces.
5. **„Tiefe“ Feldsuche:** Der Loader liest Werte mit `getElementsByTagName(tag).item(0)`. Das ist der *erste Nachfahre* in Dokumentreihenfolge, nicht das direkte Kind. Bei fehlenden Elementen greift deshalb ein gleichnamiges Element weiter unten (z. B. `description` einer Spalte statt der Tabelle). Unser Importer muss das bewusst nachbilden oder sauber auf direkte Kinder gehen. Das klären wir mit echten Testdateien.
6. **Typen** werden als generische ERMaster-Typ-ID gespeichert (z. B. `varchar(n)`, `numeric(p,s)`, `bigserial`). Welche ID in welcher DB wie heißt, steht in `SqlType.xls`, extrahiert nach `legacy/sqltypes.csv` (134 Typen × 13 DBs). Darüber lassen sich auch MySQL- oder Oracle-Modelle nach PostgreSQL abbilden.
7. **Escaping:** Zeilenumbrüche und Tabs sind als `&#x0A;`/`&#x09;` kodiert. Defaults haben symbolische Werte (`<EMPTY_STRING>`, `<CURRENT_TIME>` sowie lokalisierte Varianten → `ResourceString.normalize`).
8. **Veraltetes:** `without_oids` (gibt es seit PostgreSQL 12 nicht mehr), `serial`/`bigserial` statt Identity-Spalten, Index-`type` als Freitext, `full_text` nur für MySQL.
9. **Sicherheit:** `dbsetting/password` steht im Klartext in der Datei. Wir lesen es nicht ein und schreiben es nie.
10. Das Format hat **keine Versionskennung**. Ältere Dateien (vor 1.0) fehlen Elemente, die der Loader per Default auffüllt. Wir brauchen Testdateien aus verschiedenen Versionen.

### 4.3 Testkorpus: reale Dateien aus einem anderen Projekt

20 `.erm`-Dateien, alle PostgreSQL, Formatstand 1.0, letzte Änderungen bis 12/2026. Ausgewertet mit einem Skript, die Dateien selbst bleiben unverändert an ihrem Ort.

| Merkmal | Anzahl | Folgerung für V1 |
|---|---:|---|
| Tabellen / Spalten | 260 / 1.805 | Kern |
| davon Spalten mit `word_id` | 1.487 | Wörterbuch-Auflösung ist Pflicht |
| FK-Spalten (davon mit eigenem Namen) | 318 (308) | FK-Vererbung *und* Override nötig, auch mehrspaltige FKs (Relationen < FK-Spalten) |
| Beziehungen / Knickpunkte | 314 / 60 | Kern |
| Indizes (unique / non-unique) | 340 (194 / 146), Index-`type` immer leer | Methode (GIN usw.) ist neu bei uns |
| Mehrspaltige Unique Keys | 6 | V1 |
| Notizen | 105 | V1 (Notizen anzeigen und bearbeiten) |
| Kategorien | 16 in 4 Dateien | **beim Import erhalten**, Anzeige als Tabs bald nach V1 |
| Freitext-Tabellen-Constraint | 7, z. B. `UNIQUE NULLS NOT DISTINCT (…)`, `UNIQUE (…) DEFERRABLE` | Workarounds für fehlende Features. V1 übernimmt sie als Roh-SQL, das neue Modell bildet sie strukturiert ab. |
| Spaltengruppen, Sequenzen, Trigger, Tablespaces, Views, Testdaten, Change Tracking | 0 | V1: nicht nötig, Import nur „best effort“ |
| Arrays | 22 Wörter | V1 |
| `without_oids=true` | 4 Tabellen | beim Import ignorieren |
| logischer Name ≠ physischer Name | 1 von 773 Wörtern | **Entschieden:** keine logischen Namen. Ein abweichender logischer Name wird beim Import an den Kommentar angehängt. |
| `<dbsetting>` (Passwort) | nicht vorhanden | – |

**Verwendete Typen:** `varchar(n)` 343, `bigint` 97, `timestamp with time zone` 62, `text` 61, `integer` 43, `boolean` 42, `bigserial` 37, `date` 34, **`jsonb` 29**, `uuid` 14, `blob` 5, **`json` 3**, `time with time zone` 2, `float` 1.
`jsonb` und `json` stehen **nicht** in der Original-Typtabelle. Die erzeugende Installation hatte also eine erweiterte `SqlType.xls` oder war ein Fork. Der Importer muss unbekannte Typ-IDs deshalb unverändert als PostgreSQL-Typ übernehmen.

**Defaults:** u. a. `CURRENT_TIMESTAMP`, `<CURRENT TIME>` (symbolischer Wert, wird zu `CURRENT_TIMESTAMP`), `'{}'`, `TRUE`/`false` (Schreibweise uneinheitlich), Zahlen, Text ohne Anführungszeichen (`en`, `medium`, `n/a`).
Die Regel in ERMaster (`DDLCreator.doesNeedQuoteDefaultValue`) ist eine Heuristik: Bei Zahltypen kommt der Wert unverändert in die DDL. Bei Zeit- und Datumstypen ebenso, solange er nicht mit einer Ziffer beginnt (also z. B. `CURRENT_TIMESTAMP`). Bei allen anderen Typen wird er in Anführungszeichen gesetzt und escaped. Dadurch wird aus `{}` bei `jsonb` korrekt `'{}'`, aus `'{}'` aber `'''{}'''`, also falsch. **Neues Modell:** Ein Default ist ausdrücklich entweder ein *Literal* oder ein *SQL-Ausdruck*. Der Importer wandelt alte Werte mit dieser Heuristik um und meldet zweifelhafte Fälle.

**Referenzaktionen:** `ON DELETE` CASCADE, RESTRICT, SET NULL; `ON UPDATE` CASCADE, RESTRICT. Die Kardinalitäten kommen in 6 Kombinationen vor.

Jede Spalte enthält ein (meist leeres) `<sequence>`-Element für die Auto-Increment-Einstellungen. Das gehört zum Format und ist kein Sonderfall.

### 4.4 Entscheidung zum Umgang mit dem Format

- `.erm` wird **nur gelesen**. Wir schreiben es nie.
- Das neue Format ist eigenständig und **nicht kompatibel**. Keine der Eigenheiten von `.erm` wird übernommen: kein Wörterbuch, keine logischen Namen, keine eingehenden Verbindungen am Knoten, kein `inidex`.
- Der Importer bildet nur so viel nach, wie für ein korrektes Ergebnis mit dem Testkorpus nötig ist: Wörterbuch auflösen, FK-Spalten erben lassen, Typen abbilden, Defaults umwandeln. Alles Übrige (Export-, Druck- und Übersetzungseinstellungen, Testdaten, Tracking …) wird verworfen.

## 5. Was am Altsystem veraltet ist (Ansatzpunkte zur Modernisierung)

- **PostgreSQL-Unterstützung auf dem Stand von ca. 8.x/9.x:** Es fehlen Identity-Spalten, generierte Spalten, Index-Methoden mit Parametern (GIN, GiST, BRIN, SP-GiST, Hash), Operator-Klassen (`gin_trgm_ops`, `jsonb_path_ops`), partielle Indizes und Ausdrucks-Indizes, `INCLUDE`, `NULLS NOT DISTINCT`, Exclusion Constraints, Partitionierung, Enums, Domains, `jsonb` und `uuid` als Erste-Klasse-Typen, Extensions, materialisierte Views und `DEFERRABLE`.
- **DDL-Erzeugung per String-Verkettung** mit Dialekt-Unterklassen. Sauberer wäre ein Zwischenmodell (DDL-AST) und pro Dialekt ein Renderer.
- **Modell veränderlich und eng mit GEF-Notifications verflochten:** Undo/Redo läuft über GEF-Commands.
- **Bildexport** fotografiert die Editor-Figures ab: nur Rasterformate, kein Vektorexport.
- **Japan-Fokus:** Logische (japanische) und physische Namen sind zentral. **Entschieden:** Das neue Modell kennt nur einen Namen plus Kommentar.

## 6. Abgeleiteter Umfang für Version 1

**Muss**
1. `.erm` laden (nur lesen) für alle DB-Typen. Typen werden über die Typtabelle nach PostgreSQL abgebildet, Unbekanntes bleibt als Rohtyp mit Warnung erhalten.
2. Eigenes, neues Dateiformat speichern und laden (nicht rückwärtskompatibel, versioniert).
3. Diagramm-Editor: Tabellen und Views anlegen, verschieben, bearbeiten, löschen; Beziehungen 1:N inkl. FK-Spalten; Knickpunkte; Zoom; Undo/Redo; Mehrfachauswahl.
4. Tabellen-Editor: Spalten, PK, NOT NULL, Default, Check, Unique, Indizes, Kommentare.
5. PostgreSQL-Modell und DDL nach aktuellem Stand: Identity, generierte Spalten, Index-Methoden (GIN …) mit Operator-Klassen, partielle und Ausdrucks-Indizes, `INCLUDE`, Schemas, Kommentare, Sequenzen.
6. Export SQL (DDL-Skript) und Bild (PNG, dazu SVG und ggf. PDF).

**Später** (Reihenfolge nach deinen Prioritäten): Reverse Engineering aus PostgreSQL, Modell-zu-DB-Vergleich (Migrationsskripte), weitere Dialekte (MySQL → Oracle → SQL Server → SQLite → H2), Kategorien, Wörterbuch und Spaltengruppen, HTML/Markdown-Doku.

**Vorerst nicht:** Excel-Vorlagen, Java/Hibernate, Testdaten, Ant-Tasks, Extension Point, Drucken über eigenen Dialog (stattdessen PDF-Export), Change Tracking (dafür ist Git besser).

Was mit **Kategorien, Spaltengruppen und Wörterbuch** aus alten `.erm`-Dateien in V1 passiert:
- Gruppen werden beim Import in normale Spalten aufgelöst.
- Wörter fließen in die Spalten ein.
- Kategorien kommen im Testkorpus vor (4 von 20 Dateien) und werden deshalb im Modell erhalten. Die Ansicht als Tabs kommt kurz nach V1.
- Notizen gehören zu V1.
- Freitext-Constraints der Tabelle werden als Roh-SQL übernommen.

So gehen beim Laden keine Informationen verloren.

## 7. Technologie: JavaFX vs. Kotlin + Compose Multiplatform Desktop

Für beide gilt: Sie laufen auf der JVM (JDBC für alle sechs Ziel-DBs verfügbar) und lassen sich mit `jpackage` für Linux, Windows und macOS ausliefern.

| Kriterium | JavaFX | Compose Desktop |
|---|---|---|
| Diagramm-Canvas (eigenes Zeichnen, Hit-Test, Zoom) | gut (Canvas oder Scene-Graph) | gut (Canvas/Skia) |
| **Gleicher Code für Bildschirm und Bildexport** | PNG per `snapshot`, SVG nur mit eigener Ausgabe | Skia kann direkt auf PNG-, SVG- und PDF-Oberflächen zeichnen, ein Renderer für alles |
| Fertige Desktop-Controls (editierbare Tabellen, Trees, Property-Sheets) | **sehr reif** (TableView, TreeView, ControlsFX) | schwächer: Tabellen-Grid selbst bauen oder JetBrains Jewel |
| Zustandsmodell, Undo/Redo | imperativ, Properties und Listener | deklarativ: unveränderliches Modell + Snapshots → Undo fast geschenkt |
| Optik „modern“ | mit AtlantaFX-Theme gut | modern von Haus aus |
| Sprache | Java 25 | Kotlin (gut lesbar für Java-Leute) |

**Top 3 Vorteile Compose Desktop**
1. **Ein Renderer für Bildschirm und Export:** Skia zeichnet dieselben Diagramm-Befehle wahlweise auf den Bildschirm, in PNG, SVG oder PDF. Der Export sieht dadurch genau so aus wie der Editor.
2. **Deklarative UI + unveränderliches Modell:** Die Oberfläche ergibt sich aus dem Zustand. Undo/Redo sind Zustands-Snapshots, und es gibt kein Geflecht aus Listenern und Bindings. Kotlin (Datenklassen, sealed classes, Null-Sicherheit) macht Modell, Importer und DDL-Generator kompakter.
3. **Modernes, aktiv entwickeltes Ökosystem** von JetBrains: zeitgemäße Optik, Hot Reload und die Option, später z. B. einen Viewer im Browser anzubieten (Compose Multiplatform/Wasm).

**Top 3 Vorteile JavaFX**
1. **Reife Desktop-Controls:** editierbare `TableView`, `TreeView`, Property-Sheets (ControlsFX), Tastaturnavigation, Barrierefreiheit. Genau das brauchen Spalten-Grid, Index-Dialog und Quick Add. In Compose müsste man ein editierbares Grid selbst bauen.
2. **Reines Java, sehr stabil:** keine zweite Sprache, großes Wissensfundament, langfristige Pflege (OpenJFX), CSS-Theming (z. B. AtlantaFX) und Scene Builder.
3. **Scene-Graph fürs Diagramm:** Jede Tabelle ist ein eigener Knoten mit Hit-Test, Events, Drag und Zoom per Transformation. Das ist weniger Eigenbau bei der Interaktion. Dazu kommt eine eingebaute Druck-API.

**Empfehlung: Kotlin + Compose Desktop.** Die Kernarbeit ist das Diagramm, das ohnehin selbst gezeichnet wird. Dass Bildschirm und Export denselben Renderer nutzen, und das deklarative Modell mit einfachem Undo wiegen schwerer als die reiferen Tabellen-Controls von JavaFX. Das Risiko „editierbare Spaltentabelle in Compose“ prüfen wir gezielt im Prototyp. Fällt es schlecht aus, ist JavaFX der Plan B: Modell, Importer und DDL sind UI-unabhängig und bleiben erhalten.

## 8. Vorgeschlagene Architektur (Gradle-Multimodul, Kotlin)

```
ermaster2/
  core/model          Fachmodell, unveränderlich, ohne UI-Abhängigkeit
  core/format         neues Dateiformat (JSON + Schema-Version, stabile IDs, diff-freundlich)
  core/legacy-erm     .erm-Importer (+ Typtabelle aus sqltypes.csv)
  dialect/postgres    Typkatalog, DDL-Generator (über DDL-AST), später Reverse Engineering (JDBC)
  render              Layout und Zeichnen des Diagramms auf abstraktem Canvas → Bildschirm/PNG/SVG/PDF
  app                 Compose-Desktop-Oberfläche
  cli (optional)      headless: .erm/.json → DDL/PNG (ersetzt die Ant-Tasks, gut für CI)
```

**Teststrategie:**
- Golden-File-Tests für den Import (`.erm` → Modell-Dump) und die DDL.
- Die erzeugte DDL läuft automatisch gegen ein echtes PostgreSQL (Testcontainers).
- Render-Snapshot-Tests für den Bildexport.

### Referenzausgaben im Testkorpus

`testdata/` (nur lokal) enthält zu 14 Modellen die von ERMaster erzeugte DDL (`*.sql`), zu 16 das Bild (`*.png`), dazu `reqif.pgerd` (pgAdmin-ERD). Die DDL dient als Referenz für den Vergleich mit unserem Generator, wobei Unterschiede durch die Modernisierung beabsichtigt sein können (Identity statt bigserial). Das PNG ist die optische Referenz. Die DDL enthält Spaltenkommentare als `-- …`-Zeilen.

## 9. Nächste Schritte

1. Projektgerüst anlegen (Gradle, Kotlin, Compose Desktop, CI).
2. `core/model` und `core/legacy-erm` mit den echten `.erm`-Testdateien bauen.
3. Technik-Spike `render` und `app`: Diagramm anzeigen, verschieben, zoomen; Spaltentabelle editieren.
4. `dialect/postgres` mit DDL-Export, dazu PNG/SVG-Export.
5. Editierfunktionen vervollständigen, neues Dateiformat, Packaging.
