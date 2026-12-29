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
  mit ihrem neuen Namen); Wahrheitswerte in Check-Constraints und Index-Bedingungen werden so geschrieben, wie das Ziel
  sie vergleicht (`is_admin IN (0, 1)` aus SQLite wird in PostgreSQL `is_admin IN (FALSE, TRUE)`, in SQL Server bleibt
  es `1` und `0`), und Oracle bekommt beim Vergleich einer Datumsspalte mit einem Text ein Datumsliteral
  (`born >= '1900-01-01'` → `born >= DATE '1900-01-01'`).
- Übliches **SQL aus PostgreSQL** in Check-Constraints, Index-Ausdrücken, Bedingungen und Defaults wird übersetzt:
  Casts auf Text (`status::text`) entfallen, `= ANY (ARRAY[…])` wird `IN (…)`, ein regulärer Ausdruck `code ~ '…'` wird
  `REGEXP_LIKE(code, '…')` (MySQL, H2, Oracle) bzw. `code REGEXP '…'` (MariaDB), `a || b` wird `CONCAT(a, b)` (MySQL,
  MariaDB, SQL Server), und die Länge in Zeichen heißt `char_length` (MySQL, MariaDB), `len` (SQL Server) oder `length`.
  SQLite und SQL Server kennen keine regulären Ausdrücke: ein Check-Constraint oder Index damit entfällt dort.
- Wie viel verloren geht, hängt vor allem vom **Ziel** ab: PostgreSQL kann am meisten, danach H2, Oracle und SQL Server, MySQL und MariaDB am wenigsten.
  Zwischen MySQL und MariaDB bleiben SQL und Typen, wie sie sind; übersetzt wird nur, was das Ziel nicht kennt (etwa
  `uuid` von MariaDB nach MySQL, `text` in einem Schlüssel und MariaDBs `WITH SYSTEM VERSIONING` von MariaDB nach MySQL).

## Überblick nach Zieldatenbank

| Teil des Modells | → PostgreSQL | → SQLite | → MySQL | → MariaDB | → H2 | → Oracle | → SQL Server |
|---|---|---|---|---|---|---|---|
| Schemas | bleiben; `dbo` wird `public` | entfernt | entfernt | entfernt | bleiben; `dbo` wird `public` | bleiben (in Oracle Benutzer); `public` und `dbo` entfallen, wenn das Modell dort kein Standardschema hat | bleiben; `public` wird `dbo` |
| Standardschema des Diagramms | bleibt; `dbo` wird `public` | entfernt | entfernt | entfernt | bleibt; `dbo` wird `public` | bleibt; `public` und `dbo` werden leer (eigenes Schema des Benutzers) | bleibt; `public` wird `dbo` |
| Erweiterungen (Liste des Modells) | bleiben | entfernt | entfernt | entfernt | entfernt | entfernt | entfernt |
| Eigenes SQL | bleibt; prüfen | bleibt; prüfen | bleibt; prüfen (von MariaDB ohne Hinweis) | bleibt; prüfen (von MySQL ohne Hinweis) | bleibt; prüfen | bleibt; prüfen | bleibt; prüfen |
| Spaltentypen | siehe [Typen](#typen) | siehe [Typen](#typen) | siehe [Typen](#typen) | siehe [Typen](#typen) | siehe [Typen](#typen) | siehe [Typen](#typen) | siehe [Typen](#typen) |
| Schlüsselerzeugung (serial, Identity, Autoincrement) | Identity | AUTOINCREMENT nur beim einzigen `INTEGER`-Primärschlüssel | AUTO_INCREMENT: eine Spalte je Tabelle, die erste eines Schlüssels, ohne Default | wie MySQL | Identity | Identity: eine Spalte je Tabelle (der Primärschlüssel zuerst), ohne Default | IDENTITY: eine Spalte je Tabelle (der Primärschlüssel zuerst), ohne Default |
| Views | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen | bleiben; Abfrage prüfen |
| materialisierte Views | bleiben | normale View | normale View | normale View | normale View | bleiben | normale View |
| Check-Constraints | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen | bleiben; Ausdruck prüfen |
| Unique-Constraints | bleiben | bleiben, ohne DEFERRABLE und NULLS NOT DISTINCT | wie SQLite; einer über eine Spalte wird eine eindeutige Spalte (MySQL unterscheidet beides nicht) | wie MySQL | bleiben, ohne DEFERRABLE | bleiben, ohne NULLS NOT DISTINCT; einer über eine Spalte ohne DEFERRABLE wird eine eindeutige Spalte; einer über die Spalten des Primärschlüssels oder eines anderen Unique-Constraints entfällt | bleiben, ohne DEFERRABLE; über Spalten, die NULL sein dürfen, ein Unique-Index mit `WHERE … IS NOT NULL` (SQL Server lässt im Constraint nur ein NULL zu); verweist ein Fremdschlüssel darauf, bleibt er ein Constraint mit NULLS NOT DISTINCT (nur ein NULL) |
| Index-Methoden | btree, hash, gin, gist, brin, spgist, hnsw, ivfflat; ein Unique-Index mit hash wird btree | nur die übliche: ein Index mit besonderer Methode (gin, hash …) entfällt | btree, fulltext, spatial (nur über Spalten mit NOT NULL); andere: Index entfällt | wie MySQL | btree, hash, spatial; andere: Index entfällt | btree, bitmap; andere: Index entfällt; ein Index über die Spalten eines anderen Index oder Schlüssels entfällt | nonclustered (Standard), clustered; andere: Index entfällt |
| Indizes mit WHERE | bleiben | bleiben | WHERE entfällt; ein Unique-Index mit WHERE entfällt ganz | wie MySQL | wie MySQL | wie MySQL | bleiben |
| Ausdrücke im Index, z. B. `lower(name)` | bleiben; prüfen | bleiben; prüfen | bleiben; prüfen | entfernt | entfernt | bleiben; prüfen | entfernt |
| INCLUDE, Operator-Klassen, Index-Optionen | bleiben¹ | entfernt | entfernt | entfernt | entfernt | entfernt | INCLUDE bleibt; Operator-Klassen und Optionen entfernt¹ |
| Fremdschlüssel | bleiben | bleiben | bleiben, ohne ON DELETE/UPDATE SET DEFAULT | wie MySQL | bleiben | bleiben, nur ON DELETE CASCADE/SET NULL, kein ON UPDATE | bleiben, ohne RESTRICT; SET DEFAULT ohne Default einer Spalte mit NOT NULL wird NO ACTION; CASCADE/SET NULL, die einen Zyklus, einen zweiten Weg oder die eigene Tabelle ergeben, werden NO ACTION; die Spalte bekommt den Typ der referenzierten Spalte |
| Name des Primärschlüssels | bleibt | bleibt | entfällt (heißt immer `PRIMARY`) | wie MySQL | bleibt | bleibt | bleibt |
| Sortierfolgen (COLLATE) | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ |
| Tabellenoptionen (Freitext) | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ | entfernt¹ |
| Row-Level Security, `security_invoker` von Views | bleiben | entfernt | entfernt | entfernt | entfernt | entfernt | entfernt |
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
| IP-Adresse (`inet`, `inet4`, `inet6`) | `inet` | `TEXT` ⚠ | `varchar(43)` ⚠ | wie MySQL | `varchar(43)` ⚠ | `varchar2(43)` ⚠ | `varchar(43)` ⚠ |
| Geometrie (`geometry`, `point` …, ohne Untertyp und SRID) | `text` ⚠ | `TEXT` ⚠ | `geometry` | `geometry` | `geometry` | `clob` ⚠ | `geometry` |
| `vector(n)` | `vector(n)` (pgvector) | `TEXT` ⚠ | `json` ⚠ | `vector(n)` (ab MariaDB 11.7) | `json` ⚠ | `vector(n)` | `vector(n)` (ab SQL Server 2025) |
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
  (`nvarchar(max)`, `varbinary(max)`) `nvarchar(255)` bzw. `varbinary(255)`. Dasselbe gilt für eine Spalte, die ein
  Index-Ausdruck verwendet (`lower(name)`): MySQL und Oracle indizieren keinen Ausdruck über `text` bzw. `clob`.
- **Zeitzone in Oracle-Schlüsseln:** Oracle lässt `timestamp with time zone` nicht in Primärschlüsseln,
  Unique-Constraints und Fremdschlüsseln zu; eine solche Spalte wird dort `timestamp with local time zone` (der Zeitpunkt
  bleibt, die ursprüngliche Zeitzone nicht).
- **Intervalle aus Jahren und Monaten** (`interval year`, `interval year to month`) werden in H2 und Oracle
  `interval year to month`, alle anderen `interval day to second`.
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
- **Sondertypen:** `money` wird `numeric(19,2)` (aus SQL Server `decimal(19,4)`), `cidr` `varchar(43)`, `macaddr`
  `varchar(17)`, `macaddr8` `varchar(23)`, `bit(n)`/`varbit` aus PostgreSQL `varchar(n)` (die Bits als Text), `tsvector`,
  `tsquery`, Bereichstypen (`tstzrange` …) und geometrische Typen von PostgreSQL (`point`, `polygon` …) Text, jeweils mit
  Hinweis. `year` (MySQL) wird `smallint`, `bit(n)` (MySQL) `bigint` (ein Default `b'0101'` wird die Zahl), `enum(…)`
  (MySQL, MariaDB, H2) `varchar` mit der Länge des längsten Werts und einem Check-Constraint der Werte, `set(…)`
  `varchar` für alle Werte mit Kommas.
- **Ohne Entsprechung** bleiben eigene Typen, Domains, Typen anderer Erweiterungen und wenige Sondertypen (`oid`,
  `regclass`, `pg_lsn`, `jsonpath`, SQL Servers `hierarchyid`, `geography`, `sql_variant`, Oracles `rowid`, `bfile`).
  Sie stehen unter **Bitte prüfen**; lehnt das Ziel sie ab (MySQL kennt keine eigenen Typen), zusätzlich unter
  **Fehler im Ergebnis**.
- **Versionen:** Gibt es einen Typ erst ab einer bestimmten Version des Ziels (`vector` ab MariaDB 11.7, `json` und
  `vector` ab SQL Server 2025), nennt die Prüfung des Ergebnisses das als Warnung.
- Angegebene Längen und Genauigkeiten bleiben (`varchar(20)`, `numeric(10,2)`, `timestamp(3)`); Anzeigebreiten wie `int(11)` und
  die Genauigkeit von Gleitkommazahlen in MySQL entfallen.

## Defaults

- Übliche Ausdrücke werden übersetzt: aktueller Zeitpunkt (`now()`, `CURRENT_TIMESTAMP`), aktuelles Datum und aktuelle
  Uhrzeit, zufällige UUID (`gen_random_uuid()` ↔ `(uuid())` ↔ `RANDOM_UUID()` ↔ `SYS_GUID()` ↔ `NEWID()`). SQLite kann keine UUID erzeugen; dort entfällt der Default.
  SQL Server schreibt das aktuelle Datum als `CAST(GETDATE() AS date)`, die Uhrzeit als `CAST(GETDATE() AS time)`.
  Oracle hat keine Uhrzeit ohne Datum: `CURRENT_TIME` entfällt dort; das aktuelle Datum wird `TRUNC(SYSDATE)`, und `SYSDATE`
  ist anderswo der aktuelle Zeitpunkt.
  In MySQL und MariaDB bekommt der aktuelle Zeitpunkt die Genauigkeit der Spalte (`datetime(6)` → `CURRENT_TIMESTAMP(6)`).
  SQL Servers `SYSDATETIMEOFFSET()` wird anderswo `CURRENT_TIMESTAMP`.
- Die aktuelle Zeit in Sekunden seit 1970 wird übersetzt: `strftime('%s', 'now')` bzw. `unixepoch()` (SQLite) ↔
  `extract(epoch from CURRENT_TIMESTAMP)::bigint` (PostgreSQL) ↔ `(unix_timestamp())` (MySQL, MariaDB) ↔
  `EXTRACT(EPOCH FROM CURRENT_TIMESTAMP)` (H2) ↔ Rechnung mit `SYS_EXTRACT_UTC(SYSTIMESTAMP)` (Oracle) ↔
  `DATEDIFF_BIG(SECOND, '19700101', SYSUTCDATETIME())` (SQL Server).
- Eine zufällige UUID für eine Binärspalte (Oracles `raw(16)` mit `SYS_GUID()`) wird als ihre 16 Bytes geschrieben:
  `uuid_send(gen_random_uuid())` in PostgreSQL, `(uuid_to_bin(uuid()))` in MySQL, `CAST(RANDOM_UUID() AS BINARY(16))` in H2;
  MariaDB und SQLite können das nicht, dort entfällt der Default.
- Ein Default aus einer Sequenz (`nextval('…')`, PostgreSQL) entfällt; die Sequenz gehört nicht zum Modell.
- Ein Array-Wert in geschweiften Klammern (`'{}'`, `'{a,b}'`, PostgreSQL) wird ein JSON-Array (`'[]'`, `'["a","b"]'`), wo
  das Array JSON oder Text wird.
- `'{}'::jsonb` wird `'{}'`, ein als Text geschriebener Wahrheitswert (`'FALSE'`) wird `FALSE`; `FALSE` und `TRUE` als
  Default einer Ganzzahlspalte (SQLite hat keinen Typ für Wahrheitswerte) werden `0` und `1`.
- Ein Intervall als Text (`'14 days'`, `'1 day 02:00:00'`, `'3 hours 15 mins'`, `'1 year 2 mons'`, ISO `'P14D'`) wird in
  Oracle und H2 ein Intervall-Literal (`INTERVAL '14 00:00:00' DAY TO SECOND`, `INTERVAL '1-2' YEAR TO MONTH`); passt
  es nicht in den Typ der Spalte (Monate in `interval day to second`, mehr als 99 Tage), entfällt er. Wird die Spalte
  Text, weil das Ziel keine Intervalle kennt (SQLite, MySQL, MariaDB, SQL Server), bleibt der Text; ein Default wie
  `INTERVAL '2' YEAR` entfällt dort.
- SQL Server kennt `TRUE` und `FALSE` nicht: Defaults von Wahrheitswerten werden dort `1` und `0` (Typ `bit`), umgekehrt
  wieder `TRUE` und `FALSE`.
- Zahlen, Texte, `TRUE`, `FALSE` und `NULL` bleiben; alles andere bleibt ebenfalls, steht aber unter **Bitte prüfen**.
- Oracle speichert den leeren Text `''` als NULL; die Prüfung warnt bei einem Default `''` und meldet einen Fehler bei
  NOT NULL.
