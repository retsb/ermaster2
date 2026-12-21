# Für andere Datenbank speichern – was sich ändert

English version: [conversion.en.md](conversion.en.md). Zurück zum [Handbuch](manual.md#für-andere-datenbank-speichern).

**Datei → Für andere Datenbank speichern…** legt eine Kopie des Modells für eine andere Datenbank an; die KI kann das
mit dem Werkzeug `convert_model`. Diese Seite fasst zusammen, was dabei mit den einzelnen Teilen des Modells geschieht.
Sie nennt die Regeln, nicht jeden Einzelfall; was in Ihrem Modell konkret geändert wird, zeigt der Bericht im Dialog.

Grundsätze:

- Was die Zieldatenbank nicht kennt, wird **entfernt** und im Bericht genannt, damit das neue Modell dort sofort läuft.
- **SQL-Text** (Abfragen von Views, Check-Constraints, Defaults mit Funktionen, Bedingungen von Indizes) wird nicht
  übersetzt, sondern übernommen und unter **Bitte prüfen** aufgeführt. Ausnahmen: übliche Defaults wie `now()`, und
  in Check-Constraints, Constraints aus Freitext und Index-Ausdrücken werden die Spalten der Tabelle so geschrieben,
  wie der Export des Ziels sie schreibt (`"year"` wird für Oracle `year`, für MySQL ebenfalls `year`; umbenannte Spalten
  mit ihrem neuen Namen).
- Wie viel verloren geht, hängt vor allem vom **Ziel** ab: PostgreSQL kann am meisten, danach H2, Oracle und SQL Server, MySQL und MariaDB am wenigsten.
  Zwischen MySQL und MariaDB bleiben SQL und Typen, wie sie sind; übersetzt wird nur, was das Ziel nicht kennt (etwa
  `uuid` von MariaDB nach MySQL).

## Überblick nach Zieldatenbank

| Teil des Modells | → PostgreSQL | → SQLite | → MySQL | → MariaDB | → H2 | → Oracle | → SQL Server |
|---|---|---|---|---|---|---|---|
| Schemas | bleiben | entfernt | entfernt | entfernt | bleiben | bleiben (in Oracle Benutzer) | bleiben |
| Spaltentypen | siehe [Typen](#typen) | siehe [Typen](#typen) | siehe [Typen](#typen) | siehe [Typen](#typen) | siehe [Typen](#typen) | siehe [Typen](#typen) | siehe [Typen](#typen) |
| Schlüsselerzeugung (serial, Identity, Autoincrement) | Identity | AUTOINCREMENT nur beim einzigen `INTEGER`-Primärschlüssel | AUTO_INCREMENT: eine Spalte je Tabelle, die erste eines Schlüssels, ohne Default | wie MySQL | Identity | Identity: eine Spalte je Tabelle (der Primärschlüssel zuerst), ohne Default | IDENTITY: eine Spalte je Tabelle (der Primärschlüssel zuerst), ohne Default |
| Views | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen |
| materialisierte Views | bleiben | normale View | normale View | normale View | normale View | bleiben | normale View |
| Check-Constraints | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen |
| Unique-Constraints | bleiben | bleiben, ohne DEFERRABLE und NULLS NOT DISTINCT | wie SQLite; einer über eine Spalte wird eine eindeutige Spalte (MySQL unterscheidet beides nicht) | wie MySQL | bleiben, ohne DEFERRABLE | bleiben, ohne NULLS NOT DISTINCT; einer über eine Spalte ohne DEFERRABLE wird eine eindeutige Spalte; einer über die Spalten des Primärschlüssels oder eines anderen Unique-Constraints entfällt | bleiben, ohne DEFERRABLE; über Spalten, die NULL sein dürfen, ein Unique-Index mit `WHERE … IS NOT NULL` (SQL Server lässt im Constraint nur ein NULL zu), außer ein Fremdschlüssel verweist darauf |
| Index-Methoden | btree, hash, gin, gist, brin, spgist, hnsw, ivfflat | nur die übliche: ein Index mit besonderer Methode (gin, hash …) entfällt | btree, fulltext, spatial; andere: Index entfällt | wie MySQL | btree, hash, spatial; andere: Index entfällt | btree, bitmap; andere: Index entfällt; ein Index über die Spalten eines anderen Index oder Schlüssels entfällt | nonclustered (Standard), clustered; andere: Index entfällt |
| Indizes mit WHERE | bleiben | bleiben | WHERE entfällt; ein Unique-Index mit WHERE entfällt ganz | wie MySQL | wie MySQL | wie MySQL | bleiben |
| Ausdrücke im Index, z. B. `lower(name)` | bleiben; prüfen | bleiben; prüfen | bleiben; prüfen | entfernt | entfernt | bleiben; prüfen | entfernt |
| INCLUDE, Operator-Klassen, Index-Optionen | bleiben¹ | entfernt | entfernt | entfernt | entfernt | entfernt | INCLUDE bleibt; Operator-Klassen und Optionen entfernt¹ |
| Fremdschlüssel | bleiben | bleiben | bleiben, ohne ON DELETE/UPDATE SET DEFAULT | wie MySQL | bleiben | bleiben, nur ON DELETE CASCADE/SET NULL, kein ON UPDATE | bleiben, ohne RESTRICT; CASCADE/SET NULL, die einen Zyklus, einen zweiten Weg oder die eigene Tabelle ergeben, werden NO ACTION; die Spalte bekommt den Typ der referenzierten Spalte |
| Name des Primärschlüssels | bleibt | bleibt | entfällt (heißt immer `PRIMARY`) | wie MySQL | bleibt | bleibt | bleibt |
| Sortierfolgen (COLLATE) | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ |
| Tabellenoptionen (Freitext) | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ |
| STRICT, WITHOUT ROWID | entfernt | bleiben | entfernt | entfernt | entfernt | entfernt | entfernt |
| Kommentare | bleiben | bleiben (im SQL als `--`) | bleiben | bleiben | bleiben | bleiben (an Indizes im SQL als `--`) | bleiben (als erweiterte Eigenschaft `MS_Description`) |
| Notizen, Kategorien, Layout, Farben | bleiben | bleiben | bleiben | bleiben | bleiben | bleiben | bleiben |

¹ Die Namen und Optionen sind je Datenbank verschieden; sie bleiben nur zwischen MySQL und MariaDB.

## Namen

| Regel | PostgreSQL | SQLite | MySQL | MariaDB | H2 | Oracle | SQL Server |
|---|---|---|---|---|---|---|---|
| Länge | 63 Byte (längere kürzt PostgreSQL) | unbegrenzt | 64 Zeichen | 64 Zeichen | 256 Zeichen | 128 Byte (längere lehnt Oracle ab) | 128 Zeichen (längere lehnt SQL Server ab) |
| Groß-/Kleinschreibung | unterschieden | gleich | gleich (Spalten, Indizes) | gleich (Spalten, Indizes) | unterschieden | unterschieden | gleich |
| Indexnamen gelten | je Schema | je Datenbank | je Tabelle | je Tabelle | je Schema, getrennt von den Tabellen | je Schema, getrennt von den Tabellen | je Tabelle |
| Namen von Fremdschlüsseln gelten | je Tabelle | – | in der ganzen Datenbank | in der ganzen Datenbank² | im Schema | im Schema | im Schema |
| Namen von Check-Constraints gelten | je Tabelle | – | in der ganzen Datenbank | je Tabelle, verschieden von Unique-Constraints und Fremdschlüsseln der Tabelle | im Schema | im Schema | im Schema |
| Constraints einer Tabelle teilen sich die Namen | ja | nein | nein | nur die Check-Constraints (Zeile darüber) | alle Constraints eines Schemas | alle Constraints eines Schemas | alle Constraints eines Schemas, auch mit Tabellen und Views |
| Primärschlüssel und Unique-Constraints | heißen wie Indizes: eindeutig im Schema, auch gegenüber Tabellen | – | Primärschlüssel heißt `PRIMARY` | wie MySQL | wie alle Constraints: eindeutig im Schema | wie alle Constraints, und ihr Index heißt wie sie: eindeutig im Schema, auch gegenüber Indizes | wie alle Constraints, und ihr Index heißt wie sie: eindeutig auch gegenüber den Indizes der Tabelle |

² Neuere MariaDB-Versionen (getestet: 13.1) erlauben denselben Namen in verschiedenen Tabellen; ERMaster2 folgt der
strengeren Regel älterer Versionen wie 10.11.

Zu lange Namen werden gekürzt, doppelte bekommen `_2`, `_3` …, etwa wenn nach dem Wegfall der Schemas zwei Tabellen
gleich heißen. Jede Umbenennung steht im Bericht. Wird eine Spalte umbenannt und kommt ihr alter Name in SQL-Text vor
(Check, View, Index-Ausdruck …), steht dieser zusätzlich unter **Bitte prüfen**.

## Typen

Die Typen werden über neutrale Arten übersetzt: aus `int unsigned` (MySQL) wird die Art „64-Bit-Ganzzahl“ und daraus
`bigint` in PostgreSQL. Die Tabelle zeigt, was jede Art im Ziel wird; ⚠ heißt, dass dabei etwas verloren geht (der
Bericht nennt es), „wählbar“ die Alternativen im Dialog.

| Art (Beispiele) | → PostgreSQL | → SQLite | → MySQL | → MariaDB | → H2 | → Oracle | → SQL Server |
|---|---|---|---|---|---|---|---|
| Ganzzahlen (`smallint`, `int`, `bigint`, `serial`) | `smallint`, `integer`, `bigint` | `INTEGER` | `smallint`, `int`, `bigint` | wie MySQL | `smallint`, `integer`, `bigint` | `number(5)`, `number(10)`, `number(19)` | `smallint`, `int`, `bigint` |
| Dezimalzahl (`numeric(10,2)`) | `numeric` | `DECIMAL` | `decimal`; ohne Angabe `decimal(65,30)` | wie MySQL | `numeric` | `number` | `decimal`; ohne Angabe `decimal(38,10)` ⚠ |
| Gleitkomma (`real`, `double precision`) | `real`, `double precision` | `REAL` | `float`, `double` | wie MySQL | `real`, `double precision` | `binary_float`, `binary_double` | `real`, `float` |
| `boolean` | `boolean` | `BOOLEAN` | `boolean` | `boolean` | `boolean` | `boolean` | `bit` |
| `char(n)`, `varchar(n)` | `char`, `varchar` | `VARCHAR` | `char`, `varchar`; ohne Länge `longtext`, wählbar `varchar(255)` ⚠ | wie MySQL | `char`, `varchar` | `char`, `varchar2`; ohne Länge `clob`, wählbar `varchar2(4000)` ⚠ | `nchar`, `nvarchar`, wählbar `char`, `varchar` ⚠ (nur die Zeichen der Codepage); ohne Länge `nvarchar(max)` |
| langer Text (`text`) | `text` | `TEXT` | `longtext`, wählbar `mediumtext`, `text` | wie MySQL | `clob`, wählbar `varchar` | `clob`, wählbar `varchar2(4000)` ⚠ | `nvarchar(max)`, wählbar `varchar(max)` ⚠ |
| Binärdaten (`bytea`, `blob`) | `bytea` | `BLOB` | `longblob`, wählbar `mediumblob`, `blob` | wie MySQL | `blob`, wählbar `varbinary` | `blob`, wählbar `raw(2000)` ⚠ | `varbinary(max)` |
| `date`, `time`, `timestamp` | `date`, `time`, `timestamp` | `DATE`, `TEXT` ⚠, `DATETIME` | `date`, `time(6)`, `datetime(6)` | wie MySQL | `date`, `time`, `timestamp` | `date`, `interval day(0) to second` ⚠ (wählbar `varchar2(15)` ⚠), `timestamp` | `date`, `time`, `datetime2` |
| Zeitpunkt mit Zeitzone (`timestamptz`) | `timestamptz` | `DATETIME` ⚠ | `datetime(6)` ⚠, wählbar `timestamp(6)` (bis 2038) | wie MySQL | `timestamp with time zone` | `timestamp with time zone` | `datetimeoffset` |
| `interval` | `interval` | `TEXT` ⚠ | `varchar(64)` ⚠ | wie MySQL | `interval day to second` ⚠, wählbar `interval year to month` ⚠ | `interval day to second` ⚠, wählbar `interval year to month` ⚠ | `varchar(64)` ⚠ |
| `uuid` | `uuid` | `TEXT` ⚠ | `char(36)` ⚠, wählbar `binary(16)` | `uuid` | `uuid` | `raw(16)` ⚠, wählbar `varchar2(36)` ⚠ | `uniqueidentifier` |
| JSON (`json`, `jsonb`) | `jsonb`, wählbar `json` | `TEXT` ⚠ | `json` | `json` | `json` | `json` | `nvarchar(max)` ⚠, wählbar `json` (ab SQL Server 2025) |
| `xml` | `xml` | `TEXT` ⚠ | `longtext` ⚠ | wie MySQL | `clob` ⚠ | `xmltype` | `xml` |
| Arrays (`text[]`) | bleiben | `TEXT` ⚠ | `json` ⚠, wählbar `longtext` | wie MySQL | bleiben (`text array`) | `json` ⚠ | `nvarchar(max)` ⚠ (als JSON) |

Weitere Regeln:

- **`unsigned`** (MySQL, MariaDB): eine Ganzzahl ohne Vorzeichen wird die nächstgrößere (`int unsigned` → `bigint`,
  `bigint unsigned` → `numeric(20)`); wählbar ist dieselbe Größe, dann passen große Werte nicht mehr. Schlüssel,
  Fremdschlüssel und Spalten mit Schlüsselerzeugung bleiben Ganzzahlen: `bigint unsigned AUTO_INCREMENT` wird `bigint`
  mit Identity.
- **Genauigkeit:** Ohne Angabe speichert PostgreSQL Mikrosekunden und beliebig viele Stellen; nach MySQL und MariaDB
  wird daraus `datetime(6)`, `time(6)` und `decimal(65,30)`, weil `datetime` und `decimal` dort ohne Angabe nur ganze
  Sekunden und Zahlen ohne Nachkommastellen halten.
- **Schlüssel:** Steht eine Spalte in einem Schlüssel, Unique-Constraint oder Index (B-Tree, in H2 auch Hash, in Oracle
  auch Bitmap) und erlaubt das Ziel den Typ dort
  nicht (MySQL: `text`, `json`, `blob`) oder vergleicht ein Check-Constraint sie in Oracle (`clob`), wird sie `varchar(255)` bzw. `varbinary(255)`; in H2 (`clob`, `blob`) `varchar`
  bzw. `varbinary` ohne Länge; in Oracle (`clob`, `blob`) `varchar2(4000)` bzw. `raw(2000)`; in SQL Server
  (`nvarchar(max)`, `varbinary(max)`) `nvarchar(255)` bzw. `varbinary(255)`.
- **Oracle:** Ganzzahlen werden `number` mit so vielen Stellen, dass jeder Wert passt; umgekehrt wird ein `number` ohne
  Nachkommastellen mit bis zu 18 Stellen wieder die kleinste passende Ganzzahl (`number(10)` → `bigint`), größere und
  `number` ohne Angabe werden `numeric`. Oracles `date` enthält auch die Uhrzeit und wird anderswo `timestamp`. Eine
  Uhrzeit ohne Datum (`time`) gibt es in Oracle nicht; sie wird eine Zeitspanne seit Mitternacht. Fremdschlüsselspalten
  brauchen in Oracle denselben Grundtyp wie die referenzierte Spalte; die Prüfung meldet es, wenn das nach der
  Übersetzung nicht stimmt.
- **SQL Server:** Text wird `nvarchar` (Unicode); wählbar ist `varchar`, das nur die Zeichen der Codepage der Collation
  speichert. Ohne Länge und als langer Text wird er `nvarchar(max)`, Binärdaten `varbinary(max)`; eine Länge über der
  Grenze (`varchar` 8000, `nvarchar` 4000) wird ebenfalls `(max)`. JSON wird Text, wählbar der Typ `json` (erst ab
  SQL Server 2025). `rowversion`, `hierarchyid`, `geography`, `geometry`, `sql_variant`, `sysname` und `vector` haben
  anderswo keine Entsprechung. Die Spalte eines Fremdschlüssels muss in SQL Server genau den Typ der referenzierten
  Spalte haben, mit Länge, Nachkommastellen und Collation; die Übersetzung übernimmt ihn von dort und nennt es unter
  **Geändert**.
- **Ohne Entsprechung** bleiben eigene Typen, Domains, Typen von Erweiterungen und Sondertypen wie `inet`, `money`,
  Bereichstypen, `enum(…)` und Geometrie (H2 kennt `enum(…)` und `geometry`, übersetzt sie aber nicht). Sie stehen unter **Bitte prüfen**; lehnt das Ziel sie ab (MySQL kennt keine
  eigenen Typen), zusätzlich unter **Fehler im Ergebnis**.
- Angegebene Längen und Genauigkeiten bleiben (`varchar(20)`, `numeric(10,2)`, `timestamp(3)`); Anzeigebreiten wie `int(11)` und
  die Genauigkeit von Gleitkommazahlen in MySQL entfallen.

## Defaults

- Übliche Ausdrücke werden übersetzt: aktueller Zeitpunkt (`now()`, `CURRENT_TIMESTAMP`), aktuelles Datum und aktuelle
  Uhrzeit, zufällige UUID (`gen_random_uuid()` ↔ `(uuid())` ↔ `RANDOM_UUID()` ↔ `SYS_GUID()` ↔ `NEWID()`). SQLite kann keine UUID erzeugen; dort entfällt der Default.
  SQL Server schreibt das aktuelle Datum als `CAST(GETDATE() AS date)`, die Uhrzeit als `CAST(GETDATE() AS time)`.
  Oracle hat keine Uhrzeit ohne Datum: `CURRENT_TIME` entfällt dort; das aktuelle Datum wird `TRUNC(SYSDATE)`, und `SYSDATE`
  ist anderswo der aktuelle Zeitpunkt.
  In MySQL und MariaDB bekommt der aktuelle Zeitpunkt die Genauigkeit der Spalte (`datetime(6)` → `CURRENT_TIMESTAMP(6)`).
- `'{}'::jsonb` wird `'{}'`, ein als Text geschriebener Wahrheitswert (`'FALSE'`) wird `FALSE`.
- Der Default einer Intervall-Spalte (`'14 days'`) entfällt beim Wechsel der Datenbankfamilie: Jede Datenbank schreibt
  Intervalle anders.
- SQL Server kennt `TRUE` und `FALSE` nicht: Defaults von Wahrheitswerten werden dort `1` und `0` (Typ `bit`), umgekehrt
  wieder `TRUE` und `FALSE`.
- Zahlen, Texte, `TRUE`, `FALSE` und `NULL` bleiben; alles andere bleibt ebenfalls, steht aber unter **Bitte prüfen**.
- Oracle speichert den leeren Text `''` als NULL; die Prüfung warnt bei einem Default `''` und meldet einen Fehler bei
  NOT NULL.
