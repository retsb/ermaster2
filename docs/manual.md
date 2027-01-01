# ERMaster2 – Handbuch

ERMaster2 ist ein eigenständiger Editor für ER-Diagramme, angelehnt an das Eclipse-Plugin ERMaster.
Er öffnet bestehende ERMaster-Modelle (`.erm`), liest das Schema von PostgreSQL-, MySQL-, MariaDB-, SQLite-, H2-, Oracle- und SQL-Server-Datenbanken ein, speichert im eigenen Format `.erm2` und erzeugt
DDL für PostgreSQL, MySQL, MariaDB, SQLite, H2, Oracle oder SQL Server sowie Bilder (PNG, SVG).

English version: [manual.en.md](manual.en.md).

Inhalt:
[Oberfläche](#oberfläche) ·
[Dateien](#dateien) ·
[Datenbank](#datenbank) ·
[Auswählen und Bearbeiten](#auswählen-und-bearbeiten) ·
[Tabellen und Spalten](#tabellen-und-spalten) ·
[Views](#views) ·
[Beziehungen](#beziehungen) ·
[Notizen](#notizen) ·
[Kategorien](#kategorien) ·
[Export](#export) ·
[Web-Editor](#web-editor) ·
[Tastenkürzel](#tastenkürzel)

## Oberfläche

![Editor mit ausgewählter Tabelle](images/editor.png)

- **Palette (links):** Werkzeuge zum Anlegen von Tabellen, Views, Beziehungen, Notizen und Kategorien, jeweils mit
  einem Symbol im Stil des alten ERMaster.
  Nach dem Anlegen springt die Palette zurück auf **Auswahl**; **Esc** bricht ein Werkzeug ab. Jedes Werkzeug hat eine
  [Taste](#tastenkürzel), solange die Zeichenfläche den Tastaturfokus hat; sie steht rechts neben dem Namen.
- **Namen im Diagramm ändern:** Ein **Doppelklick** auf eine Tabelle, View, Notiz, Kategorie (Titel) oder Spalte öffnet
  dort ein Eingabefeld für den Namen (bei einer Notiz für den Text), ebenso **F2** für das ausgewählte Element. Nach dem
  Anlegen ist es gleich offen. **Enter** (nicht bei Notizen), **Esc** oder ein Klick daneben schließt es; was getippt
  ist, bleibt. So geht es ohne Umweg weiter: **T**, klicken, Namen tippen, **Enter**. Alles Weitere steht im Panel rechts.

  ![Spaltenname im Diagramm ändern](images/inline-name.png)
- **Zeichenfläche (Mitte):** das Diagramm. **Scrollbalken** rechts und unten zeigen, wo der sichtbare Ausschnitt
  im Diagramm liegt und ob außerhalb noch etwas ist; sie lassen sich ziehen. Darunter liegen die **Reiter** „Alle“
  und je einer pro Kategorie.
- **Eigenschaften (rechts):** zeigt und bearbeitet das ausgewählte Element. Es gibt keine modalen Dialoge;
  Änderungen wirken sofort und lassen sich mit **Strg+Z** zurücknehmen. Ist nichts ausgewählt, zeigt das Panel
  eine Übersicht des Diagramms und die wichtigsten Bedienhinweise. Art und Name des Elements bleiben oben stehen, auch
  wenn man im Panel scrollt.
- **Dialoge:** Die Knöpfe stehen immer unten rechts, die Hauptaktion ganz rechts; **Esc** schließt den Dialog.
- **Breiten:** Die Trennlinien neben Palette und Eigenschaften lassen sich ziehen; ein Doppelklick stellt die übliche
  Breite wieder her. ERMaster2 merkt sich die Breiten und die Größe des Fensters.
- **Schriften:** ERMaster2 bringt seine Schrift mit (Noto Sans), Diagramme sehen daher auf jedem System gleich aus. Eine
  SVG-Datei enthält die Schrift nicht: Fehlt sie beim Betrachten, erscheint eine andere serifenlose. Zeichen, die ihr fehlen, z. B. japanische Namen und Kommentare, zeichnet das
  Diagramm mit einer passenden Schrift des Systems, auch im PNG- und SVG-Export. Hat das System keine, erscheinen
  Kästchen; unter Linux hilft dann z. B. das Paket `fonts-noto-cjk`.
- **Statusleiste (unten):** links der Hinweis zum aktiven Werkzeug oder die Meldung zur letzten Aktion; rechts die Zahl
  der [Fehler und Warnungen](#prüfung-der-eingaben) (ein Klick öffnet die Liste der Hinweise), der Zoom (ein Klick bietet
  Vergrößern, Verkleinern, Originalgröße und „Alles anzeigen“) und die Datenbank des Modells.

  ![Statusleiste mit Fehlern, Warnungen und Zoom](images/status-bar.png)
- **Sprache:** Die Oberfläche gibt es auf Deutsch, Englisch und Japanisch. Umstellen unter **Einstellungen → Sprache**:
  „Systemsprache“ (Standard: Deutsch bei deutschem, Japanisch bei japanischem Betriebssystem, sonst Englisch),
  „Deutsch“, „English“ oder „日本語“; die Sprachen stehen in ihrer eigenen Schreibweise im Menü. Die
  Umstellung wirkt sofort und bleibt gespeichert. Sie gilt auch für Import-Hinweise, die Überschriften im erzeugten SQL
  und Standardnamen wie „Kategorie 1“ / „Category 1“. Dieses Handbuch beschreibt die deutsche Oberfläche; ein
  japanisches Handbuch gibt es nicht, **Hilfe → Handbuch** öffnet dort das englische.

  ![Die japanische Oberfläche](images/language-ja.png)
- **Hell und dunkel:** Unter **Einstellungen → Darstellung** gibt es „Wie das System“ (Standard), „Hell“ und „Dunkel“.
  Der Menüpunkt „Wie das System“ nennt in Klammern, was das Betriebssystem gerade vorgibt. Die Umstellung wirkt sofort
  in allen Fenstern und bleibt gespeichert. Im dunklen Schema bekommen Tabellen, Linien und Notizen ohne eigene Farbe
  dunkle Töne; eigene Farben von Tabellen, Notizen und Kategorien bleiben, wie sie sind. Exportierte Bilder (PNG, SVG)
  sind immer hell. Die Menüleiste und die Dialoge des Systems (Dateiauswahl, Farbauswahl, Rückfragen) bleiben hell.

  ![Dunkle Darstellung](images/editor-dark.png)
- **SQL in Farbe:** Felder, in denen SQL steht (Abfrage einer View, eigenes SQL, Bedingungen, Ausdrücke, Freitext), heben Schlüsselwörter, Texte, Zahlen, Funktionen, Kommentare und Namen in
  Anführungszeichen hervor. Wörter, die in der Datenbank des Modells auch ein Name sein dürfen, z. B. `TYPE`, werden meist nur in Großbuchstaben gefärbt. Die Farben sind eine
  Lesehilfe, keine Prüfung.
- **Seitenleiste oder Dialoge:** Unter **Einstellungen → Eigenschaften bearbeiten** lässt sich wählen, wo die Eigenschaften
  stehen: „In der Seitenleiste“ (Standard) oder „In Dialogen“, siehe [Eigenschaften in Dialogen](#eigenschaften-in-dialogen).
- **Hilfe:** **Hilfe → Handbuch (im Browser)** öffnet dieses Handbuch auf GitHub, in der eingestellten Sprache.
  **Hilfe → Über ERMaster2…** zeigt Version, Lizenz (Apache License 2.0), die Projektseite und die verwendete
  Java-Laufzeit. Die Knöpfe **Lizenz** und **Komponenten von Dritten** zeigen den Lizenztext und die Liste der
  enthaltenen Bibliotheken mit ihren Lizenzen; beide Texte liegen auch im Installationsverzeichnis.

  ![Über ERMaster2](images/about.png)

## Dateien

| Menü **Datei** | Wirkung |
|---|---|
| **Neu…** (Strg+N) | leeres Modell; fragt nach der [Datenbank](#datenbank) |
| **Öffnen…** (Strg+O) | `.erm2`-Datei öffnen oder ERMaster-Datei (`.erm`) importieren |
| **Importieren → PostgreSQL-Datenbank…** | Schema einer PostgreSQL-Datenbank als neues Modell einlesen, siehe [Import aus einer Datenbank](#import-aus-einer-datenbank) |
| **Importieren → MySQL-Datenbank…** | Schema einer MySQL-Datenbank als neues Modell einlesen |
| **Importieren → MariaDB-Datenbank…** | Schema einer MariaDB-Datenbank als neues Modell einlesen |
| **Importieren → SQLite-Datenbank…** | Schema einer SQLite-Datenbankdatei als neues Modell einlesen |
| **Importieren → H2-Datenbank…** | Schema einer H2-Datenbankdatei oder eines H2-Servers als neues Modell einlesen |
| **Importieren → Oracle-Datenbank…** | Schema einer Oracle-Datenbank als neues Modell einlesen |
| **Importieren → SQL Server-Datenbank…** | Schema einer SQL-Server-Datenbank als neues Modell einlesen |
| **Importieren → SQL-Datei (DDL)…** | SQL-Skript mit `CREATE TABLE` usw. als neues Modell einlesen, siehe [Import aus einer SQL-Datei](#import-aus-einer-sql-datei) |
| **Speichern** (Strg+S) | speichert als `.erm2` |
| **Speichern unter…** (Strg+Umschalt+S) | neuer Dateiname |
| **Für andere Datenbank speichern…** | Kopie des Modells für eine andere Datenbank als neue `.erm2`, siehe [Für andere Datenbank speichern](#für-andere-datenbank-speichern) |
| **Exportieren → Bild (PNG)…, Bild (SVG)…** | Diagramm als Bild, siehe [Bilder](#bilder) |
| **Exportieren → SQL (…)…** (Strg+Umschalt+E) | SQL-Skript für die Datenbank des Modells, siehe [SQL](#sql) |
| **Mit älterer Fassung vergleichen…** | zeigt, was sich gegenüber einer älteren `.erm2` geändert hat, siehe [Mit älterer Fassung vergleichen](#mit-älterer-fassung-vergleichen) |
| **Änderungen ab jetzt verfolgen** | merkt sich den jetzigen Stand und zeigt, was sich seitdem ändert, siehe [Mit älterer Fassung vergleichen](#mit-älterer-fassung-vergleichen) |

- **Speichern** schreibt die Datei erst vollständig neben die alte und ersetzt sie dann in einem Schritt; ein Abbruch
  hinterlässt keine halbe Datei. Zugriffsrechte der Datei bleiben erhalten, eine neue Datei bekommt die üblichen Rechte.
- **Doppelklick:** Nach der Installation öffnet ein Doppelklick auf eine `.erm2`-Datei sie in ERMaster2. Unter Windows
  und Linux bekommt jede Datei ein eigenes Fenster; unter macOS öffnet das vorhandene Fenster die Datei und fragt vorher
  nach ungespeicherten Änderungen (von mehreren zugleich geöffneten Dateien nur die erste). `.erm`-Dateien werden nicht
  zugeordnet, sie öffnet **Datei → Öffnen…**.
- **`.erm` wird nur gelesen.** Nach dem Import fragt **Speichern** nach einer neuen `.erm2`-Datei; die `.erm` bleibt unverändert.
- Was der Import nicht übernehmen kann (Sequenzen, Trigger, eingefügte Bilder, Beziehungen mit Views …) oder umdeuten musste
  (z. B. abweichende logische Namen, die in den Kommentar wandern), steht unter **Import-Hinweise** rechts in der Statusleiste.
- Dateien von **ERFlute**, einem Ableger von ERMaster mit gleicher Endung, aber eigenem Format, lehnt ERMaster2 mit einer
  Meldung ab.
- Vor dem Schließen oder Öffnen einer anderen Datei fragt ERMaster2 nach ungespeicherten Änderungen.
- **Fehler im Modell** (siehe [Prüfung der Eingaben](#prüfung-der-eingaben)): Speichern zeigt die Fehler und fragt
  nach: **Trotzdem speichern**, **Zum ersten Fehler** (zeigt die Stelle, speichert nicht) oder **Abbrechen**. Warnungen
  lösen keine Nachfrage aus; die Statusleiste nennt nach dem Speichern ihre Anzahl.
- Die Dateidialoge starten im Ordner der aktuellen Datei und zeigen nur passende Dateitypen (beim SQLite-Import alle
  Dateien, weil Datenbankdateien beliebige Endungen haben).
- `.erm2`-Dateien aus Vorversionen ohne Angabe der [Datenbank](#datenbank) öffnet ERMaster2 nicht mehr: bitte die
  ursprüngliche `.erm` neu importieren und speichern.

### Import aus einer Datenbank

Die Importe legen ein neues Modell für die jeweilige Datenbank an. Gelesen werden nur Tabellen, Views, Schlüssel und
Indizes, keine Daten; die Datenbank wird nie verändert. Die Tabellen werden automatisch angeordnet (siehe unten), und
**Speichern** fragt nach einer neuen `.erm2`-Datei.

#### Datenbanktreiber

ERMaster2 bringt keine Datenbanktreiber mit, das hält das Programm klein. Beim ersten Import aus einer Datenbank fragt
es nach dem passenden JDBC-Treiber:

![Datenbanktreiber](images/driver-dialog.png)

- **Herunterladen** lädt die passende Treiberversion von Maven Central (PostgreSQL etwa 1 MB, MySQL etwa 1 MB, SQLite etwa 12 MB, H2 etwa 3 MB,
  Oracle etwa 9 MB, SQL Server etwa 2 MB) und prüft sie anhand ihrer Prüfsumme. Das Fenster nennt die Lizenz des Treibers; der Oracle-Treiber
  steht unter den „Oracle Free Use Terms and Conditions“, Microsofts SQL-Server-Treiber (mssql-jdbc) unter MIT. Ein Proxy aus den Systemeinstellungen wird benutzt.
- **Lokale jar-Datei …** nimmt einen Treiber von der Festplatte, z. B. ohne Internetzugang; er muss die übliche
  Treiberklasse enthalten (`org.postgresql.Driver`, `org.mariadb.jdbc.Driver`, `org.sqlite.JDBC`, `org.h2.Driver`,
  `oracle.jdbc.OracleDriver` bzw. `com.microsoft.sqlserver.jdbc.SQLServerDriver`).
- Der Treiber gilt bis zum Programmende, weitere Importe fragen nicht noch einmal. Gespeichert wird er nicht: Nach einem
  Neustart fragt ERMaster2 wieder.

#### PostgreSQL

**Datei → Importieren → PostgreSQL-Datenbank…** fragt nach der Verbindung.

![PostgreSQL-Import: Verbindung](images/postgres-import.png)

- **Host, Port, Datenbank, Benutzer, Passwort** wie bei jedem anderen Werkzeug. Das Passwort wird nicht gespeichert, die
  übrigen Angaben merkt sich ERMaster2 für das nächste Mal. Die Verbindung ist schreibgeschützt; ERMaster2 braucht nur
  Leserechte auf den Systemkatalog (die hat jeder Benutzer, der sich anmelden kann).
- **Schemas:** durch Kommas getrennt, z. B. `public, sales`; leer bedeutet alle außer den Systemschemas.
- Klappt die Verbindung nicht (falsches Passwort, Server nicht erreichbar …), steht die Meldung im Fenster; nach
  10 Sekunden ohne Antwort gibt ERMaster2 auf. Unterstützt wird PostgreSQL ab Version 12.
- **Übernommen** werden Tabellen, Views und materialisierte Views mit Kommentaren; Spalten mit Typ (in der üblichen
  Kurzform, z. B. `varchar(32)` statt `character varying(32)`), NOT NULL, Default, Identity, `serial`/`bigserial`
  (Spalten mit eigener Sequenz, auch einer, die nur so benannt ist, wie `serial` sie benennt), generierten Spalten und Collation; Primärschlüssel, Unique-, Check- und
  Exclusion-Constraints (letztere als Freitext); Fremdschlüssel mit ON DELETE/ON UPDATE; Indizes mit Methode, Ausdrücken,
  Operator-Klassen, DESC, INCLUDE, WHERE, NULLS NOT DISTINCT, Optionen (`WITH`) und Kommentar, auch hnsw- und
  ivfflat-Indizes von [pgvector](#vektoren-pgvector); `WITH (…)` und `PARTITION BY` als Tabellenoptionen. Das aktuelle Schema der Verbindung (meist `public`) wird zum [Standardschema](#standardschema).
- **Constraint-Namen**, die PostgreSQL selbst vergeben hat (`orders_pkey`, `orders_customer_id_fkey` …), bleiben im
  Modell leer; beim Export vergibt PostgreSQL sie dann wieder genauso. Selbst gewählte Namen werden übernommen.
- **Nicht übernommen** (steht in den Import-Hinweisen): Trigger, Funktionen, eigene Typen (Spalten behalten den
  Typnamen, z. B. `shop.mood`), eigenständige Sequenzen, Partitionen (nur die partitionierte Tabelle), Vererbung
  (INHERITS), UNLOGGED, Row-Level Security einzelner Partitionen, Fremdschlüssel auf Tabellen in nicht gewählten Schemas, bei Indexspalten eine eigene Collation
  (`COLLATE`) und eine vom Standard abweichende Stelle der NULL-Werte (`NULLS FIRST`/`NULLS LAST`). Objekte von Erweiterungen (z. B.
  PostGIS) werden still übergangen; Spalten behalten deren Typen. Auch Rechte (`GRANT`) übernimmt der Import ohne Hinweis nicht.
- **Erweiterungen:** Übernommen werden die, von denen eine Tabelle, ein Index oder eine View abhängt. Die übrigen nennen die
  Import-Hinweise, siehe [Erweiterungen](#erweiterungen-postgresql).
- PostgreSQL schreibt Ausdrücke in seiner eigenen Form zurück, z. B. `CHECK (price >= 0::numeric)` oder View-Abfragen
  mit voll ausgeschriebenen Joins. Das ist gleichbedeutend mit dem ursprünglichen Text.

#### MySQL

**Datei → Importieren → MySQL-Datenbank…** fragt nach der Verbindung wie beim PostgreSQL-Import, nur ohne Schemas:
Eine MySQL-Datenbank ist selbst ein Schema, gelesen wird die angegebene Datenbank.

![MySQL-Import: Verbindung](images/mysql-import.png)

- Als Treiber dient der MariaDB Connector/J (LGPL); er spricht auch mit MySQL. Die Verbindung ist verschlüsselt, das
  Zertifikat des Servers wird aber nicht geprüft (MySQL erzeugt von sich aus ein selbst signiertes). Benötigt werden
  Leserechte auf die Tabellen der Datenbank, denn `information_schema` zeigt nur, worauf der Benutzer Rechte hat.
- Unterstützt wird MySQL ab Version 8 (getestet mit 8.4 und 9.7). Ist der Server in Wahrheit ein MariaDB-Server (oder
  umgekehrt beim MariaDB-Import ein MySQL-Server), liest ERMaster2 ihn trotzdem; das Modell gehört dann zu der Datenbank,
  die der Server tatsächlich ist, und ein Hinweis sagt das.
- **Übernommen** werden Tabellen und Views mit Kommentaren; Spalten mit Typ (wie MySQL ihn schreibt, `tinyint(1)` als
  `boolean`), `unsigned`/`zerofill`, NOT NULL, Default, `AUTO_INCREMENT`, Collation (wenn sie von der Tabelle abweicht),
  generierte Spalten, `ON UPDATE CURRENT_TIMESTAMP` und `INVISIBLE` (als Freitext); Primärschlüssel, Unique-Schlüssel
  (als UNIQUE oder Unique-Constraint), Check-Constraints (`NOT ENFORCED` als Freitext), Fremdschlüssel mit
  ON DELETE/ON UPDATE; Indizes mit FULLTEXT/SPATIAL, Ausdrücken, DESC und Kommentar; Engine, Collation und weitere
  Optionen als Tabellenoptionen, wenn sie vom Standard (InnoDB, Collation der Datenbank) abweichen.
- **Namen**, die MySQL selbst vergeben hat (`orders_ibfk_1`, `orders_chk_1`, der Index, den MySQL für einen
  Fremdschlüssel anlegt), bleiben im Modell leer bzw. weg; beim Export entstehen sie wieder genauso.
- **Nicht übernommen** (steht in den Import-Hinweisen): Trigger, Prozeduren und Funktionen, Events, Partitionen (die
  Tabelle wird übernommen), Präfixlängen in Indizes (`name(10)`: der Index gilt dann für die ganze Spalte).

#### MariaDB

**Datei → Importieren → MariaDB-Datenbank…** funktioniert wie der MySQL-Import (gleicher Treiber, Standardport 3306).
Unterstützt wird MariaDB ab Version 10.11 (getestet mit 10.11 und 13.1). Die Verbindung ist verschlüsselt, wenn der
Server TLS anbietet, sonst unverschlüsselt (das offizielle Docker-Image von MariaDB 10.11 hat kein TLS).

- **Übernommen** wird dasselbe wie bei MySQL, dazu: `json`-Spalten (MariaDB speichert sie als `longtext` mit einer
  Prüfung `json_valid`; ERMaster2 macht wieder `json` daraus), Typen wie `uuid`, `inet4`, `inet6` und `vector(n)`,
  Check-Constraints an einzelnen Spalten (als Freitext `CHECK (…)`), Unique-Schlüssel über `text`-Spalten und
  `WITH SYSTEM VERSIONING` (als Tabellenoption).
- Die **Anzeigebreiten**, die MariaDB an Ganzzahltypen schreibt (`int(11)`, `bigint(20) unsigned`), fallen weg; nur bei
  `zerofill` bleiben sie stehen.
- **Namen**, die MariaDB selbst vergeben hat (Fremdschlüssel `orders_ibfk_1` bzw. ab 11.x `1`, `2` …, Check-Constraints
  `CONSTRAINT_1` …), bleiben im Modell leer.
- **ON DELETE/ON UPDATE:** MariaDB meldet eine nicht angegebene Aktion als `RESTRICT`. ERMaster2 liest `RESTRICT`
  deshalb als „nicht angegeben“; für die Datenbank ist das dasselbe.
- **Nicht übernommen**, zusätzlich zu MySQL: Sequenzen (`CREATE SEQUENCE`; sie stehen in den Import-Hinweisen).

#### SQLite

**Datei → Importieren → SQLite-Datenbank…** liest das Schema einer SQLite-Datei (`.db`, `.sqlite` …) als neues
SQLite-Modell ein. Die Datei wird nur gelesen, nie verändert; Daten (Zeilen) werden nicht übernommen.

![Importierte SQLite-Datenbank](images/sqlite-import.png)

- **Übernommen** werden Tabellen und Views mit Spalten (Typ wie geschrieben, NOT NULL, Default, Collation, Autoincrement,
  CHECK und generierte Spalten als Freitext), Primärschlüssel, Unique-Constraints, Check-Constraints, Indizes (auch mit
  Ausdrücken, DESC und WHERE), Fremdschlüssel als Beziehungen mit ON DELETE/ON UPDATE, STRICT und WITHOUT ROWID sowie
  Constraint-Namen.
- **Kommentare:** SQLite speichert den `CREATE TABLE`-Text mit seinen `--`-Kommentaren. Ein Kommentar hinter einer Spalte
  (in derselben Zeile) wird zum Spaltenkommentar, ein Kommentar in eigener Zeile zum Kommentar der Spalte darunter, vor der
  ersten Spalte zum Tabellenkommentar. So kommen auch die Kommentare zurück, die ERMaster2 beim SQL-Export schreibt.
- **Nicht übernommen** (steht in den Import-Hinweisen): Trigger, virtuelle Tabellen (z. B. FTS), Fremdschlüssel auf
  Tabellen, die es nicht gibt, die Spaltenliste hinter einem View-Namen.

#### H2

**Datei → Importieren → H2-Datenbank…** liest das Schema einer H2-Datenbank als neues H2-Modell ein. Unterstützt wird
H2 ab Version 2.3 (getestet mit 2.3 und 2.6). Bei H2 ist der Treiber die Datenbank selbst; ERMaster2 lädt H2 2.6.

![H2-Import](images/h2-import.png)

- **Datei:** die Datenbankdatei (`….mv.db`) auswählen. H2 öffnet sie schreibgeschützt und verändert sie nicht, auch nicht,
  wenn eine Anwendung sie gerade geöffnet hat; eine fehlende Datei wird nicht angelegt. Der übliche Benutzer ist `sa`.
  Was in der Datei Code ausführt oder nach außen greift (verknüpfte Tabellen, Java-Funktionen, `CSVREAD`), ist beim Import
  abgeschaltet; je nach H2-Version fehlen solche Tabellen und Views dann oder H2 lehnt die Datei ab.
- **Server:** Host, Port (Standard 9092) und die Datenbank, wie der H2-Server sie nennt (z. B. `~/app` oder ein Name).
- **Schemas:** leer liest alle Schemas außer `INFORMATION_SCHEMA`;
  das aktuelle Schema der Verbindung (meist `PUBLIC`) wird zum [Standardschema](#standardschema).
- **Übernommen** werden Tabellen und Views mit Spalten (Typen in der üblichen Schreibweise, z. B. `varchar(20) array`,
  `enum('a','b')`, `geometry(point,4326)`, `interval day to second`; Defaults, Identity, berechnete Spalten und
  `ON UPDATE` als Freitext, Kommentare), Primärschlüssel, Unique- und Check-Constraints (auch NULLS NOT DISTINCT),
  Fremdschlüssel mit ON DELETE/ON UPDATE und Indizes (HASH, SPATIAL, DESC, Kommentare).
- **Namen:** H2 speichert Namen ohne Anführungszeichen in Großbuchstaben. ERMaster2 schreibt sie wieder klein
  (`KUNDE` → `kunde`), auch in Abfragen von Views, Checks und Defaults; der Export ergibt dann dieselben Namen in H2.
  Namen mit Kleinbuchstaben oder Sonderzeichen (`"Order"`) bleiben, wie sie sind. Ein Name, der in H2 komplett
  kleingeschrieben angelegt wurde (`"kunde"`), lässt sich so nicht wiederherstellen; die Import-Hinweise nennen ihn.
- **Namen, die H2 selbst vergeben hat** (`CONSTRAINT_1A`) und die Indizes, die H2 für Constraints anlegt, bleiben im
  Modell leer bzw. weg.
- **ON DELETE/ON UPDATE:** H2 2.3 meldet eine nicht angegebene Aktion als `RESTRICT`; ERMaster2 liest `RESTRICT` als „nicht
  angegeben“, für H2 ist das dasselbe.
- **Nicht übernommen** (steht in den Import-Hinweisen): Sequenzen, Trigger, Funktionen, Synonyme, Konstanten, Domains
  (Spalten behalten den Domain-Namen als Typ), eine vom Standard abweichende Stelle der NULL-Werte in Indizes
  (`NULLS FIRST`/`NULLS LAST`) und die Abfrage materialisierter Views, die H2 nicht herausgibt.

#### Oracle

**Datei → Importieren → Oracle-Datenbank…** liest das Schema einer Oracle-Datenbank als neues Oracle-Modell ein.
Unterstützt wird Oracle Database ab 23ai (getestet mit Oracle Database Free 23.4 und 23.26.4); ERMaster2 lädt den
Treiber ojdbc17.

![Oracle-Import](images/oracle-import.png)

- **Host, Port** (Standard 1521), **Dienstname** (die Datenbank, bei Oracle Database Free z. B. `FREEPDB1`), Benutzer und
  Passwort. ERMaster2 liest nur die Views `ALL_…` des Data Dictionary, also das, was der Benutzer sehen darf.
- **Schemas:** In Oracle ist ein Schema ein Benutzer. Leer liest das eigene Schema des Benutzers; es wird
  zum [Standardschema](#standardschema) des Modells. Andere Schemas lassen sich angeben (z. B. `shop, sales`).
- **Übernommen** werden Tabellen, Views und materialisierte Views mit Spalten (Typen in der üblichen Schreibweise, z. B.
  `number(10)`, `integer`, `varchar2(200 char)`, `timestamp(3) with time zone`, `vector(3, float32)`; Defaults, Identity,
  virtuelle Spalten als Freitext, Kommentare), Primärschlüssel, Unique-Constraints (auch DEFERRABLE), Check-Constraints,
  Fremdschlüssel mit ON DELETE und Indizes (bitmap, DESC, Ausdrücke wie `lower(email)`).
- **Namen:** Wie bei H2 werden Namen, die Oracle in Großbuchstaben gespeichert hat, wieder klein (`KUNDE` → `kunde`),
  auch in Abfragen von Views, Checks und Defaults. Ein komplett kleingeschrieben angelegter Name (`"kunde"`) bleibt so; die
  Import-Hinweise nennen ihn.
- **Was Oracle selbst anlegt**, bleibt weg: Namen wie `SYS_C008931`, die NOT-NULL-Checks, die Indizes von Schlüsseln, die
  Tabelle hinter einer materialisierten View. Einen absteigenden Index oder einen Unique-Index über eine Spalte mit
  Zeitzone speichert Oracle als Ausdruck (`"CREATED"`, `SYS_EXTRACT_UTC("PAID")`); ERMaster2 macht daraus wieder die Spalte.
- **Nicht übernommen** (steht in den Import-Hinweisen): Sequenzen (außer denen der Identity-Spalten), Trigger, Funktionen,
  Prozeduren und Pakete, eigene Typen, Synonyme, Protokolle materialisierter Views, Indizes anderer Art (z. B. Oracle
  Text) und die Partitionierung (die Tabelle selbst schon). `DEFAULT ON NULL` wird ein normaler Default. Speicherangaben
  (Tablespaces, LOB-Speicher …) gehören nicht zum Modell.

#### SQL Server

**Datei → Importieren → SQL Server-Datenbank…** liest das Schema einer SQL-Server-Datenbank als neues SQL-Server-Modell
ein. Unterstützt wird SQL Server ab 2019 (getestet mit SQL Server 2019 und 2025); ERMaster2 lädt Microsofts Treiber
mssql-jdbc.

![SQL-Server-Import](images/sqlserver-import.png)

- **Host, Port** (Standard 1433), **Datenbank**, Benutzer und Passwort (SQL-Server-Anmeldung). Die Verbindung ist
  verschlüsselt; das Zertifikat des Servers wird nicht geprüft, so wie es lokale und Docker-Server mit selbst
  ausgestellten Zertifikaten brauchen. ERMaster2 liest nur die Katalogsichten `sys.…`, also das, was der Benutzer sehen darf.
- **Schemas:** Leer liest alle Schemas mit Tabellen oder Views. Das Standardschema des Benutzers (meist
  `dbo`) wird zum [Standardschema](#standardschema) des Modells.
- **Übernommen** werden Tabellen und Views mit Spalten (Typen in der üblichen Schreibweise, z. B. `nvarchar(200)`,
  `varchar(max)`, `decimal(10,2)`, `datetime2`, `datetimeoffset(3)`; Defaults, IDENTITY, Collations, die von der der
  Datenbank abweichen, Kommentare aus der erweiterten Eigenschaft `MS_Description`), Primärschlüssel,
  Unique-Constraints, Check-Constraints, Fremdschlüssel mit ON DELETE und ON UPDATE sowie Indizes (clustered, UNIQUE,
  DESC, INCLUDE, WHERE, Optionen wie `fillfactor = 90`, Kommentare).
- **Schreibweise:** SQL Server speichert Defaults, Checks und Bedingungen in eigener Form (`([status]='new')`,
  `(getdate())`); die äußeren Klammern und die eckigen Klammern um Namen fallen weg, `getdate()` wird wieder
  `CURRENT_TIMESTAMP`.
- **Was SQL Server selbst anlegt**, bleibt weg: Namen wie `PK__kunde__3213E83F…` oder `FK__tag__parent__693CA210`.
  Ein Unique-Constraint oder Unique-Index über Spalten, die NULL sein dürfen, wird NULLS NOT DISTINCT, weil SQL Server
  dort nur ein NULL zulässt.
- **Berechnete Spalten** haben ihren Ausdruck als Freitext der Spalte: `AS (preis * menge)`, gespeichert `AS (preis * menge) PERSISTED`.
  Sie brauchen keinen Typ, weil SQL Server ihn selbst bestimmt. Steht einer da, etwa nach dem Import, dient er nur zur Information.
- **Nicht übernommen** (steht in den Import-Hinweisen): Sequenzen, Trigger, Funktionen und Prozeduren, Synonyme, eigene
  Typen (Spalten behalten den Typnamen) und Indizes anderer Art (Columnstore, XML, räumlich, Volltext).
  IDENTITY mit anderem Start oder Schritt wird `IDENTITY(1,1)`. Hat eine
  Tabelle keinen Clustered-Index, aber einen nicht gruppierten Primärschlüssel, legt der Export den Primärschlüssel
  gruppiert an; die Import-Hinweise nennen solche Tabellen.

### Import aus einer SQL-Datei

**Datei → Importieren → SQL-Datei (DDL)…** liest ein SQL-Skript (`.sql`, `.ddl`) als neues Modell ein, ohne
Datenbankverbindung und ohne Treiber. Das kann ein SQL-Export von ERMaster2 sein, die Ausgabe von
`pg_dump --schema-only`, `mysqldump --no-data`, `mariadb-dump --no-data`, `sqlite3 … .schema`, H2s
`SCRIPT NODATA`, Oracles `DBMS_METADATA.GET_DDL` (wie es der SQL Developer exportiert), ein Skript aus dem SQL Server
Management Studio („Skripts generieren“) oder ein von Hand geschriebenes Skript. Die Datei wird nur gelesen.
Ohne ein solches Werkzeug hilft die [Website](https://retsb.github.io/ermaster2/de/#sql): Sie hat für jede Datenbank eine Abfrage zum Kopieren, die nur liest und die `CREATE`-Anweisungen
als Ergebnis liefert, und nennt dabei, was fehlt (meist Funktionen, Trigger und Rechte). Das Ergebnis liest der Import so, wie es aus dem Datenbankwerkzeug kopiert wurde, auch mit
Überschrift, Zeilenzahl und Anführungszeichen um jede Zeile (pgAdmin). Zeigt das Werkzeug nur eine begrenzte Zahl von Zeilen oder fehlen dem Konto Rechte, steht das in den
Import-Hinweisen.

![SQL-Datei importieren](images/sql-import.png)

- Nach der Dateiauswahl fragt ERMaster2, **für welche Datenbank** das Skript geschrieben ist. Vorausgewählt ist die
  Datenbank, die in der ersten Zeile steht (`-- ERMaster2: MySQL`, Ergebnis einer Abfrage der Website), sonst die, auf die typische Schlüsselwörter in der Datei hinweisen (z. B. `bigserial`, `COMMENT ON` oder `::` für
  PostgreSQL, `` `Name` ``, `AUTO_INCREMENT` oder `ENGINE=` für MySQL, dieselben und zusätzlich `/*M!`, `WITH SYSTEM VERSIONING` oder
  `json_valid` für MariaDB, `AUTOINCREMENT` oder `WITHOUT ROWID` für SQLite, `CREATE CACHED TABLE`, `NOCHECK` oder
  `RANDOM_UUID()` für H2, `varchar2`, `number(` oder `CASCADE CONSTRAINTS` für Oracle, `GO`-Zeilen, `NVARCHAR`,
  `IDENTITY(`, `[dbo].`, `sp_addextendedproperty` oder `SET ANSI_NULLS` für SQL Server).
  Sie bestimmt, wie Namen gelesen werden: PostgreSQL schreibt Namen ohne Anführungszeichen klein (`CREATE TABLE Kunde`
  ergibt `kunde`), MySQL, MariaDB, SQLite und SQL Server lassen sie wie geschrieben (bei SQL Server auch in eckigen
  Klammern, `[Kunde]`, ein `]` darin verdoppelt), bei H2 und Oracle kommen sie wie beim
  Datenbankimport an (`Kunde` und `"KUNDE"` ergeben `kunde`).
- **Übernommen** wird, was die beiden Datenbankimporte übernehmen: `CREATE TABLE` mit Spalten, Schlüsseln,
  Unique-, Check- und Fremdschlüssel-Constraints, `ALTER TABLE … ADD CONSTRAINT`, `ALTER TABLE … ALTER COLUMN`
  (Default, NOT NULL, Identity), `CREATE INDEX`, `CREATE VIEW` und `CREATE MATERIALIZED VIEW`, Kommentare (PostgreSQL:
  `COMMENT ON`; MySQL: `COMMENT '…'`; SQLite: `--`-Kommentare wie beim SQLite-Import, bei Views und Indizes in den Zeilen
  direkt davor). Bei MySQL auch Schlüssel und Indizes innerhalb von `CREATE TABLE`, Tabellenoptionen wie `ENGINE=…`,
  die ausführbaren Kommentare `/*!50001 … */` von mysqldump (bei mariadb-dump auch `/*M!… */`) und `DELIMITER`. Bei
  MariaDB wird `longtext` mit `CHECK (json_valid(…))` wieder zu `json`, Anzeigebreiten wie `int(11)` fallen weg. Bei H2
  auch Kommentare in `CREATE TABLE`/`CREATE INDEX`/`CREATE VIEW` (`COMMENT '…'`), Typen in der Schreibweise von `SCRIPT`
  (`CHARACTER VARYING(20) ARRAY` ergibt `varchar(20) array`), `HASH`- und `SPATIAL`-Indizes und `NOCHECK`. Bei Oracle auch `BITMAP`-Indizes, die Angaben, die `DBMS_METADATA`
  dazuschreibt (Identity-Optionen, `ENABLE`, `USING INDEX …`, Speicherangaben, `FORCE EDITIONABLE`), und PL/SQL-Blöcke,
  die mit einer Zeile `/` enden; die `--`-Zeilen direkt vor `CREATE INDEX` sind der Kommentar des Index, so wie der
  Export ihn schreibt. Bei SQL Server auch Stapel, die mit einer Zeile `GO` enden, Texte `N'…'`, `IDENTITY(…)`,
  `CLUSTERED`/`NONCLUSTERED`, `ALTER TABLE … WITH CHECK ADD …`, `ALTER TABLE … ADD DEFAULT … FOR spalte` und Kommentare
  über `sp_addextendedproperty` mit `MS_Description`; Anweisungen dürfen dort ohne `;` aufeinander folgen; Speicherangaben (`WITH (PAD_INDEX = OFF …)` mit den
  Standardwerten, `ON [PRIMARY]`, `TEXTIMAGE_ON`), `[NO]CHECK CONSTRAINT`, `SET …`, `DECLARE` und `IF …` werden still
  übergangen. Defaults, Checks und Bedingungen kommen wie beim Datenbankimport an. `DROP TABLE` und `DROP VIEW` entfernen
  vorher angelegte Objekte wieder (mysqldump legt Views zuerst als Platzhalter an).
  Eine `integer`/`bigint`-Spalte mit dem Default ihrer eigenen Sequenz (`OWNED BY`, oder so benannt, wie `serial` sie
  benennt: `tabelle_spalte_seq`) wird zu `serial`/`bigserial`. Eine Tabelle mit `INHERITS (…)` bekommt die Spalten ihrer
  Elterntabellen.
- **Reihenfolge im Primärschlüssel:** Weicht sie von der Reihenfolge der Spalten in der Tabelle ab, stellt der Import die
  Schlüsselspalten in der Tabelle so um, wie sie im Schlüssel stehen; die übrigen Spalten bleiben an ihrem Platz. So
  zeigt das Diagramm den Schlüssel, wie er ist, und der Export schreibt ihn genauso. Die Import-Hinweise nennen die Tabelle. Das gilt für
  alle Importe, auch die aus einer Datenbank.
- **Als [eigenes SQL](#eigenes-sql) übernommen:** Funktionen, Prozeduren, Pakete, eigene Typen und Domains, eigenständige Sequenzen, Rollen und Trigger als je ein
  Block, alle Rechte (`GRANT`, `REVOKE`, `DENY`) zusammen in einem Block „Rechte“. Die Import-Hinweise zählen sie auf. Ohne Hinweis übergangen werden nur die üblichen Zeilen von
  `pg_dump` zum Schema `public` (auch `REVOKE … FROM PUBLIC`; ist das so gewollt, ergänze es im Block) und `GRANT REFERENCES ON …` bei Oracle, das der Export selbst schreibt.
  - Die **Position** wählt der Import so, dass der Export wieder läuft: Eine Funktion, die ein Default oder Check braucht, kommt vor die Tabellen, sonst
    vor die Views, und ans Ende, wenn sie selbst Views liest oder eine solche Funktion aufruft. Trigger und Rechte stehen am Ende.
  - Spätere Änderungen (`ALTER TYPE … ADD VALUE`, `DISABLE TRIGGER`) und Kommentare (`COMMENT ON FUNCTION`) stehen mit im Block, ebenso Kommentare in den Zeilen direkt vor
    der Anweisung. Besitzer (`OWNER TO`, `DEFINER`, `AUTHORIZATION`) fallen weg: Es ist, wer das Skript ausführt.
  - **Passwörter** von Rollen übernimmt der Import nicht.
  - Fehlen im Skript Rollen, die Rechte bekommen (`pg_dump` schreibt keine), nennen die Import-Hinweise sie. Es muss sie geben, bevor das exportierte Skript läuft.
  - Steht im Skript `SET search_path` (PostgreSQL) oder `SET SCHEMA` (H2) mit einem anderen als dem üblichen Schema, steht es auch im Block, damit
    Namen ohne Schema dasselbe bedeuten. Tabellen, die eigene Typen, Funktionen und Sequenzen ohne Schema verwenden, bekommen es dazugeschrieben, ebenso Policies, auch für Tabellen und Views in ihren Unterabfragen. Abfragen von Views bleiben, wie sie sind. Bei Oracle geht das nicht (`CURRENT_SCHEMA`); prüfe dort Namen ohne Schema.
  - Bei MySQL und MariaDB bleibt ein `sql_mode`, unter dem eine Routine anders gelesen wird (z. B. `ANSI_QUOTES`), im Block stehen.
- **Nicht übernommen** (steht in den Import-Hinweisen, mit Zeilennummer): Kommentare an Constraints, Partitionen samt ihren Triggern, Rechten und Policies,
  Synonyme, Daten (`INSERT`, `COPY`), `COLLATE` und `NULLS FIRST`/`NULLS LAST` an
  Indexspalten, wenn sie vom Üblichen abweichen (bei SQLite bleibt `name COLLATE NOCASE` als Ausdruck erhalten), unbekannte Anweisungen und Bestandteile, die
  ERMaster2 nicht versteht. Die übrigen Anweisungen werden trotzdem gelesen. Anweisungen ohne Einfluss auf das Diagramm
  (`SET`, `DROP`, `OWNER TO` …) und Befehle der Kommandozeilenprogramme (psql: `\connect`, SQL*Plus: `prompt`, `rem`, sqlcmd: `:setvar`) werden still übergangen.
- Die Datei darf UTF-8 oder Windows-1252 sein.

#### Automatisch anordnen

Nach einem Import werden die Tabellen **automatisch angeordnet**: Elterntabellen links, ihre Kindtabellen rechts
daneben, Tabellen ohne Beziehung und Views ganz rechts. Linien laufen nicht hinter fremden Tabellen durch: Wo eine
Tabelle im Weg steht, führen Knickpunkte die Linie daran vorbei. Danach zeigt die Ansicht das ganze Diagramm.

**Bearbeiten → Alles automatisch anordnen** ordnet die Tabellen jedes Modells auf dieselbe Weise neu an, z. B. nach einem
Import oder wenn ein Diagramm unübersichtlich geworden ist. Knickpunkte werden dabei neu gesetzt, feste Ansatzpunkte von Linien
entfernt, Notizen bleiben stehen. **Strg+Z** nimmt es zurück.

### Datenbank

Jedes Modell gehört zu genau einer Datenbank: **PostgreSQL**, **SQLite**, **MySQL**, **MariaDB**, **H2**, **Oracle** oder **SQL Server**. Sie bestimmt, welche Typen vorgeschlagen
und geprüft werden, welche Felder das Panel zeigt, wie Namen in Anführungszeichen gesetzt werden und welches SQL der
Export erzeugt. Die Statusleiste zeigt sie rechts unten an, die Übersicht (nichts ausgewählt) unter **Datenbank**.

![Neues Modell: Datenbank wählen](images/new-model.png)

- **Datei → Neu…** fragt nach der Datenbank; vorausgewählt ist die zuletzt gewählte. Auch beim Programmstart ohne Datei
  beginnt ein leeres Modell mit dieser Datenbank.
- Solange das Modell **keine Tabellen und Views** hat, lässt sich die Datenbank in der Übersicht noch umstellen (z. B.
  nach einem Verklicken); mit Tabellen wird sie nur angezeigt. Ein Modell mit Inhalt lässt sich als neue Datei für eine
  andere Datenbank speichern, siehe [Für andere Datenbank speichern](#für-andere-datenbank-speichern).
- Beim **Import** einer `.erm` übernimmt ERMaster2 die dort eingestellte Datenbank. Andere Datenbanken als PostgreSQL,
  SQLite, MySQL, H2, Oracle und SQL Server (auch „SQLServer 2008“) werden als PostgreSQL importiert; das steht in den Import-Hinweisen. Bei MySQL-Modellen kommen die
  Typen aus der MySQL-Spalte der ERMaster-Typtabelle, dazu `AUTO_INCREMENT`, `unsigned`/`zerofill` sowie Engine,
  Zeichensatz und Collation als Tabellenoptionen. Bei H2-Modellen kommen die Typen aus der H2-Spalte, angepasst an
  H2 2.x (z. B. `datetime` → `timestamp`, `double` → `double precision`); `serial`/`bigserial` werden zu `integer`/`bigint`
  mit Identity `BY DEFAULT`. Bei Oracle-Modellen kommen die Typen aus der Oracle-Spalte (z. B. `integer` → `number(10)`,
  `varchar(n)` → `varchar2(n)`, `text` → `clob`), mit den Typen, die Oracle ab 23ai selbst hat: `boolean` bleibt
  `boolean`, `uuid` wird `raw(16)`; `serial`/`bigserial` werden zu `number(10)`/`number(19)` mit Identity `BY DEFAULT`.
  Bei SQL-Server-Modellen kommen die Typen aus einer eigenen Zuordnung zu den Typen von SQL Server (z. B. `text` →
  `varchar(max)`, `timestamp` → `datetime2`, `boolean` → `bit`, `uuid` → `uniqueidentifier`); `serial`/`bigserial`
  und Spalten mit Autoincrement bekommen `IDENTITY`. Bei SQLite-Modellen werden alle Typen
  für ganze Zahlen zu `integer`, denn nur bei einem Primärschlüssel mit diesem Typ vergibt SQLite die Werte selbst; ein
  Primärschlüssel mit Autoincrement behält es. `RESTRICT` bei Beziehungen entfällt bei Oracle und SQL Server, die es nicht kennen; ohne
  Angabe lehnen sie das Löschen ebenso ab.

Unterschiede bei **SQLite**:

![SQLite-Tabelle im Panel](images/sqlite-table.png)

- **Neue Tabellen** bekommen `id INTEGER` als Primärschlüssel; SQLite vergibt dafür selbst Schlüssel. **Autoincrement**
  (Spaltendetails) verhindert zusätzlich, dass Schlüssel gelöschter Zeilen wieder vergeben werden; es geht nur beim
  einzigen Primärschlüssel vom Typ `INTEGER`.
- **Typen:** Jeder Typname ist erlaubt; vorgeschlagen werden `INTEGER`, `TEXT`, `REAL`, `BLOB`, `NUMERIC` und einige
  übliche Namen. Für Fremdschlüssel zählt die Typ-Affinität (`BIGINT` passt zu `INTEGER`). Array-Typen gibt es nicht.
- **STRICT** (Häkchen im Tabellenpanel): SQLite erzwingt die Typen; erlaubt sind dann nur `INT`, `INTEGER`, `REAL`,
  `TEXT`, `BLOB` und `ANY`. **WITHOUT ROWID** speichert die Tabelle nach ihrem Primärschlüssel, der dann Pflicht ist.
- **Nicht vorhanden** und daher im Panel ausgeblendet: Schemas, Index-Methoden, Operator-Klassen, INCLUDE,
  NULLS NOT DISTINCT, DEFERRABLE bei Unique-Constraints, materialisierte Views, Tabellenoptionen als Freitext. Enthält ein
  Modell so etwas doch (etwa nach einem Import), bleibt das Feld sichtbar und die Prüfung warnt, dass der Export es
  ignoriert.
- **Namen** unterscheiden nicht zwischen Groß- und Kleinschreibung: `Item` und `item` sind derselbe Name.

Unterschiede bei **MySQL**:

![MySQL-Tabelle im Panel](images/mysql-table.png)

- **Neue Tabellen** bekommen `id bigint` mit **Autoincrement** (`AUTO_INCREMENT`). MySQL erlaubt es bei einer Spalte je
  Tabelle, nur bei Ganzzahltypen, ohne Default und nur, wenn die Spalte die erste eines Schlüssels oder Index ist.
- **Typen:** nur die eingebauten Typen von MySQL (eigene Typen gibt es nicht), mit `unsigned`/`zerofill` bei Zahlen und
  `CHARACTER SET`/`COLLATE` bei Texten, z. B. `int unsigned`, `enum('neu', 'alt')`. `varchar` braucht eine Länge.
  `text`-, `blob`- und `json`-Spalten passen nicht in Schlüssel, Unique-Constraints, Fremdschlüssel und normale Indizes
  (dafür gibt es FULLTEXT-Indizes oder Indizes über Ausdrücke). Für Fremdschlüssel muss auch `unsigned` übereinstimmen.
- **Namen** werden in Backticks gesetzt (`` `order` ``), sind höchstens 64 Zeichen lang und unterscheiden bei Spalten
  und Indizes nicht zwischen Groß- und Kleinschreibung. Indexnamen gelten je Tabelle, nicht je Datenbank.
- **Nicht vorhanden** und daher im Panel ausgeblendet: Schemas (die Datenbank ist das Schema), partielle Indizes
  (WHERE), INCLUDE, Operator-Klassen, NULLS NOT DISTINCT, DEFERRABLE, materialisierte Views, Arrays, ON DELETE/ON UPDATE
  `SET DEFAULT` (MySQL nimmt es an, führt es aber nicht aus). Index-Methoden: btree, fulltext, spatial.
- Ein Name für den Primärschlüssel geht nicht verloren, wird aber nicht exportiert: MySQL nennt ihn immer `PRIMARY`.
  View-Kommentare kann MySQL nicht speichern; der Export lässt sie weg.
- Spalten, die ein Fremdschlüssel selbst ändert (ON UPDATE CASCADE, ON UPDATE SET NULL, ON DELETE SET NULL), dürfen in
  keinem Check-Constraint der Tabelle vorkommen; MySQL lehnt die Tabelle sonst ab. ON DELETE CASCADE ist erlaubt.

Unterschiede bei **MariaDB**: MariaDB ist aus MySQL hervorgegangen; das Panel und der Export sind wie bei MySQL, mit
diesen Abweichungen:

- **Typen:** zusätzlich `uuid`, `inet4`, `inet6` und (ab MariaDB 11.7) `vector(n)`. `json` ist bei MariaDB ein anderer
  Name für `longtext` mit einer Prüfung auf gültiges JSON.
- **Schlüssel:** `text`-, `blob`- und `json`-Spalten passen nicht in Primär- und Fremdschlüssel, wohl aber in
  Unique-Constraints (MariaDB legt dafür einen Hash-Index an) und normale Indizes (MariaDB indiziert dann nur den Anfang).
- **Indizes über Ausdrücke** (z. B. `lower(email)`) gibt es nicht; die Prüfung warnt, der Export lässt sie weg.
- **Defaults** stehen bei allen Typen ohne Klammern, auch bei `text` und `json` (`DEFAULT 'keiner'`).
- **AUTO_INCREMENT** wie bei MySQL; Fremdschlüssel und Check-Constraints ebenso (die Regel mit ON UPDATE CASCADE gilt
  auch hier).
- **Reservierte Wörter** unterscheiden sich etwas: z. B. sind `offset` und `returning` reserviert, `function` und `row`
  nicht.

Unterschiede bei **H2** (Java-Datenbank, eingebettet in eine Anwendung oder als Server; unterstützt ab Version 2.3,
getestet mit 2.3.232 und 2.6.260):

![H2-Tabelle im Panel](images/h2-table.png)

- **Neue Tabellen** bekommen `id bigint` mit **Identity** `BY DEFAULT`, wie bei PostgreSQL; Identity geht bei `tinyint`,
  `smallint`, `integer` und `bigint`.
- **Typen:** die eingebauten Typen von H2, z. B. `varchar(100)`, `clob`, `blob`, `decfloat`, `uuid`, `json`,
  `timestamp with time zone`, `interval day to second` (ein Intervall braucht seine Felder), `enum('neu', 'alt')`,
  `varchar_ignorecase(30)` (vergleicht ohne Groß- und Kleinschreibung), `geometry(point, 4326)`. **Arrays** schreibt H2
  als `integer array` (nicht `integer[]`), auch mit Höchstlänge: `integer array[3]`. Übliche Namen anderer Datenbanken
  wie `text`, `int`, `datetime` oder `bytea` versteht H2 auch; es speichert sie unter seinem eigenen Namen. `clob` und
  `blob` passen nicht in Schlüssel und Indizes.
- **Namen** ohne Anführungszeichen speichert H2 in Großbuchstaben (`kunde` → `KUNDE`); da der Export alle Namen gleich
  schreibt, stört das nicht. Namen sind höchstens 256 Zeichen lang. **Alle Constraints eines Schemas** (Primärschlüssel,
  Fremdschlüssel, Unique- und Check-Constraints) teilen sich die Namen; Indexnamen gelten je Schema, getrennt von den
  Tabellen.
- **Indizes:** Methoden btree (Standard), hash und spatial (nur über eine `geometry`-Spalte, ohne UNIQUE und DESC).
  NULLS NOT DISTINCT geht bei Unique-Constraints und eindeutigen Indizes. **Nicht vorhanden**: Indizes über Ausdrücke,
  partielle Indizes (WHERE), INCLUDE, Operator-Klassen, Index-Optionen, COLLATE bei Spalten, DEFERRABLE; die Prüfung
  warnt, der Export lässt sie weg.
- Alle fünf Aktionen für ON DELETE/ON UPDATE, auch `SET DEFAULT`. Kommentare an Spalten von Views kann H2 (ab 2.5)
  nicht speichern; der Export lässt sie weg.
- **Materialisierte Views** exportiert ERMaster2 als normale Views, und die Prüfung warnt. H2 kennt sie zwar, aber sie
  überstehen das Schließen einer Datenbankdatei nicht: H2 2.3 und 2.4 können die Datei danach gar nicht mehr öffnen,
  H2 ab 2.5 verliert die View.

Unterschiede bei **Oracle** (unterstützt ab Oracle Database 23ai, getestet mit Oracle Database Free 23.4 und 23.26.4,
also 26ai):

![Oracle-Tabelle im Panel](images/oracle-table.png)

- **Neue Tabellen** bekommen `id number(19)` mit **Identity** `BY DEFAULT`. Identity geht bei `number` (auch `integer`)
  und `float`, nur bei **einer Spalte je Tabelle** und nicht zusammen mit einem Default.
- **Typen:** die eingebauten Typen von Oracle, z. B. `number(10,2)`, `varchar2(100)` oder mit Längeneinheit
  `varchar2(100 char)`, `nvarchar2(50)`, `char(3)`, `clob`, `blob`, `raw(16)`, `date` (enthält auch die Uhrzeit),
  `timestamp(3) with time zone`, `interval day(3) to second(2)`, `binary_double`, `boolean`, `json`,
  `vector(1536, float32)`, `xmltype`. Übliche Namen wie `integer`, `varchar` oder `decimal` versteht Oracle auch
  (`integer` ist `number` ohne Nachkommastellen). `varchar2`, `nvarchar2` und `raw` brauchen eine Länge, die Längen sind
  begrenzt (`varchar2` bis 4000, `nvarchar2`, `char` und `raw` bis 2000). `clob`, `blob`, `json`, `vector` und
  `xmltype` passen nicht in Schlüssel und Indizes. Arrays gibt es nicht.
- **Namen** ohne Anführungszeichen speichert Oracle in Großbuchstaben (`kunde` → `KUNDE`); da der Export alle Namen
  gleich schreibt, stört das nicht. Namen sind höchstens 128 Byte lang, längere lehnt Oracle ab. **Alle Constraints
  eines Schemas** teilen sich die Namen; Indexnamen gelten je Schema, getrennt von den Tabellen. Der Index eines
  Primärschlüssels oder Unique-Constraints heißt wie dieser, sein Name darf also keinem anderen Index gehören.
- **Schemas** sind in Oracle Benutzer. Der Export setzt den Schemanamen vor die Namen (`shop.kunde`), legt die Benutzer
  aber nicht an; das Skript nennt am Anfang die Benutzer, die es braucht. Vor einem Fremdschlüssel in die Tabelle
  eines anderen Schemas gibt es dem Schema des Fremdschlüssels das Recht dazu (`GRANT REFERENCES ON kunde TO shop`).
  Siehe auch [Standardschema](#standardschema).
- **Indizes:** Methoden btree (Standard) und bitmap (ohne UNIQUE und DESC), Elemente als Spalte oder Ausdruck (z. B.
  `lower(name)`) mit DESC. Oracle lehnt einen Index oder Unique-Constraint ab, dessen Spalten (in derselben Reihenfolge)
  schon ein anderer Index, der Primärschlüssel oder ein Unique-Constraint hat; die Prüfung meldet das als Fehler.
  **Nicht vorhanden**: partielle Indizes (WHERE), INCLUDE, Operator-Klassen, Index-Optionen, NULLS NOT DISTINCT, COLLATE
  bei Spalten (in Datenbanken mit `MAX_STRING_SIZE = STANDARD`, der Voreinstellung), Kommentare an Indizes (der Export
  schreibt sie als `--`-Zeile).
- **Fremdschlüssel:** nur `ON DELETE CASCADE` und `ON DELETE SET NULL`; ohne Angabe gilt NO ACTION. `ON UPDATE` gibt es
  in Oracle nicht. Die Spalte eines Fremdschlüssels braucht denselben Grundtyp wie die referenzierte Spalte
  (`number(10)` passt zu `number(19)`, `varchar2` nicht zu `char`), sonst lehnt Oracle den Fremdschlüssel ab.
- **Leerer Text:** Oracle speichert `''` als NULL. Die Prüfung warnt bei einem Default `''` und meldet einen Fehler,
  wenn die Spalte NOT NULL ist.
- **Materialisierte Views** und **DEFERRABLE** bei Unique-Constraints gibt es.

Unterschiede bei **SQL Server** (unterstützt ab SQL Server 2019, getestet mit 2019 und 2025):

![SQL-Server-Tabelle im Panel](images/sqlserver-table.png)

- **Neue Tabellen** bekommen `id bigint` mit **IDENTITY** (Spaltendetails, Feld Autoincrement). IDENTITY geht bei
  Ganzzahlen (`tinyint` bis `bigint`) und bei `decimal`/`numeric` ohne Nachkommastellen, nur bei **einer Spalte je
  Tabelle** und nicht zusammen mit einem Default.
- **Typen:** die eingebauten Typen von SQL Server, z. B. `int`, `bigint`, `decimal(10,2)`, `bit`, `nvarchar(100)`,
  `varchar(max)`, `nchar(3)`, `varbinary(max)`, `uniqueidentifier`, `date`, `time(3)`, `datetime2`,
  `datetimeoffset(3)`, `money`, `xml`, `rowversion`, `hierarchyid`, `geography`, `geometry`; ab SQL Server 2025 auch
  `json` und `vector(1536)` (bei älteren Versionen warnt die Prüfung). `varchar`, `nvarchar` und `varbinary` brauchen
  eine Länge oder `max`; die Längen sind begrenzt (`varchar`, `char`, `varbinary`, `binary` bis 8000, `nvarchar` und
  `nchar` bis 4000). `(max)`-Typen, `text`, `ntext`, `image`, `xml`, `json`, `vector`, `geography` und `geometry`
  passen nicht in Schlüssel und Indizes. `TRUE` und `FALSE` gibt es nicht: Ein `bit` bekommt den Default `1` oder `0`.
  Arrays gibt es nicht.
- **Namen** unterscheiden keine Groß- und Kleinschreibung (bei der üblichen Collation) und sind höchstens 128 Zeichen
  lang; längere lehnt SQL Server ab. **Alle Constraints eines Schemas** teilen sich die Namen, auch mit den Tabellen und
  Views. Indexnamen gelten je Tabelle; der Index eines Primärschlüssels oder Unique-Constraints heißt wie dieser, sein
  Name darf also keinem anderen Index der Tabelle gehören. Der Export setzt Namen bei Bedarf in doppelte
  Anführungszeichen (`"Order"`).
- **Schemas:** Der Export legt fehlende Schemas an (`IF SCHEMA_ID(N'shop') IS NULL EXEC(N'CREATE SCHEMA shop')`), außer `dbo`.
- **Indizes:** Methoden nonclustered (Standard) und clustered (höchstens einer je Tabelle; der Primärschlüssel wird
  dann `NONCLUSTERED`), UNIQUE, DESC, INCLUDE, WHERE und Optionen (`fillfactor`, `pad_index`, `ignore_dup_key`,
  `allow_row_locks`, `allow_page_locks`, `data_compression`, `statistics_norecompute`,
  `optimize_for_sequential_key`). **Nicht vorhanden**: Indizes über Ausdrücke, Operator-Klassen.
- **NULL in Unique:** Ein Unique-Constraint lässt in SQL Server nur ein NULL zu (wie NULLS NOT DISTINCT); die Prüfung
  warnt bei Spalten, die NULL sein dürfen. Für mehrere NULLs dient ein Unique-Index mit `WHERE spalte IS NOT NULL`;
  [Für andere Datenbank speichern](#für-andere-datenbank-speichern) baut das selbst um.
- **Fremdschlüssel:** NO ACTION (ohne Angabe), CASCADE, SET NULL und SET DEFAULT, bei ON DELETE und ON UPDATE; RESTRICT
  gibt es nicht. Die Spalte eines Fremdschlüssels braucht genau den Typ der referenzierten Spalte, mit Länge,
  Nachkommastellen und Collation (`int` passt nicht zu `bigint`, `varchar(10)` nicht zu `varchar(20)`). CASCADE und
  SET NULL lehnt SQL Server ab, wenn sie auf die eigene Tabelle zeigen oder mit anderen Fremdschlüsseln einen Zyklus
  oder einen zweiten Weg zu einer Tabelle ergeben; die Prüfung meldet das als Fehler.
- **Kommentare** speichert SQL Server als erweiterte Eigenschaft `MS_Description` (so zeigt sie auch das Management
  Studio); es gibt sie an Tabellen, Views, Spalten und Indizes. **Collation** geht je Spalte.
- **Materialisierte Views** und **DEFERRABLE** gibt es nicht.

### Standardschema

PostgreSQL, H2, Oracle und SQL Server kennen Schemas. Das **Standardschema** des Diagramms gilt für alle Tabellen und
Views, die kein eigenes Schema haben. Es steht in der Übersicht (nichts ausgewählt).

![Standardschema in der Übersicht](images/default-schema.png)

| Schema der Tabelle | Standardschema | Im Export |
|---|---|---|
| `sales` | beliebig | `sales.kunde` |
| leer | `sales` | `sales.kunde` |
| leer | leer | `kunde`: die Tabelle landet im aktuellen Schema der Verbindung, in der das Skript läuft |

- Eine Änderung des Standardschemas gilt sofort für **alle Tabellen ohne eigenes Schema**.
- Im Diagramm steht das Schema im Tabellenkopf (`archive.kunde`), wenn es vom Standardschema abweicht.
- **Mehrere Tabellen auf einmal:** Sind mehrere Tabellen ausgewählt (alle mit **Strg+A**), ändert das Feld **Schema** im
  Panel sie gemeinsam; **Ins Standardschema** entfernt ihr eigenes Schema. Die Übersicht nennt die eigenen Schemas
  der Tabellen: **Auswählen** wählt die Tabellen eines Schemas aus, **Alle ins Standardschema** entfernt
  alle eigenen Schemas.
- **Import aus einer Datenbank:** Das Schema, aus dem die Tabellen stammen, wird zum Standardschema, auch `public` und
  `dbo`. Bei mehreren ist es das aktuelle Schema der Verbindung, wenn daraus Tabellen gelesen wurden, sonst das mit den
  meisten Tabellen. Wer das Modell in ein anderes Schema exportieren will, ändert oder leert nur dieses Feld.
- **Import aus einer SQL-Datei:** `SET search_path` (PostgreSQL), `SET SCHEMA` (H2, PostgreSQL) und
  `ALTER SESSION SET CURRENT_SCHEMA` (Oracle) bestimmen das Standardschema. Nennt das Skript bei jeder Tabelle das Schema,
  gilt dasselbe wie beim Import aus einer Datenbank. Sonst bleibt es leer.
- **Kopieren in ein anderes Modell:** Tabellen behalten ihr Schema, auch das aus dem Standardschema: Es steht danach an
  der Tabelle, wenn das andere Modell ein anderes Standardschema hat. Hatten sie keines, gilt dort dessen Standardschema.
  Zwischen verschiedenen Datenbanken gilt das auch für `public` und `dbo` als Standardschema.
- **SQL-Text bleibt, wie er ist:** Namen ohne Schema in Abfragen von Views, Check-Constraints und Defaults bekommen
  keines. Damit eine View unabhängig von der Verbindung funktioniert, das Schema in der Abfrage angeben
  (`FROM sales.kunde`).

### Erweiterungen (PostgreSQL)

Manche Typen und Indizes gibt es in PostgreSQL erst mit einer Erweiterung. Der SQL-Export legt sie am Anfang des Skripts an
(`CREATE EXTENSION IF NOT EXISTS …`), damit es auch in einer leeren Datenbank läuft. Installiert sein müssen sie auf dem Server.

![Erweiterungen in der Übersicht](images/extensions.png)

- **Automatisch erkannt** werden die gängigen, sobald eine Tabelle sie braucht:

  | Erweiterung | Erkannt an |
  |---|---|
  | `vector` | Typen und Index-Methoden von [pgvector](#vektoren-pgvector) |
  | `pg_trgm` | Operator-Klasse `gin_trgm_ops` oder `gist_trgm_ops` |
  | `btree_gist`, `btree_gin` | gist- bzw. gin-Index ohne Operator-Klasse über einem einfachen Typ (`uuid`, `integer`, `text`, `date` …), auch in `EXCLUDE USING gist (raum_id WITH =, …)` |
  | `citext`, `hstore`, `ltree` | Spalten dieses Typs |

- **Weitere** wählst du in der Übersicht (nichts ausgewählt) unter **Erweiterung hinzufügen** aus. Tippen filtert die Liste, und ein Name,
  der nicht darin steht, lässt sich ebenso hinzufügen. Das Symbol neben einer Erweiterung entfernt sie wieder. Nötig ist das z. B. für `postgis` oder
  eine, die nur ein Ausdruck, eine View oder ein gist- oder gin-Index über einem Enum braucht. Die Auswahl gibt es nur bei PostgreSQL. Braucht eine
  solche Erweiterung weitere, legt der Export sie mit an (`CASCADE`).
- **Import aus einer SQL-Datei:** Jedes `CREATE EXTENSION` kommt in die Liste, außer `plpgsql`, das jede Datenbank hat.
- **Import aus einer Datenbank:** In die Liste kommen die Erweiterungen, von denen gelesene Tabellen, Indizes oder Views abhängen. Die
  übrigen (z. B. `pg_stat_statements`) nennen die Import-Hinweise.
- Ein eigenes Schema einer Erweiterung und ihre Version übernimmt der Import nicht.
- **Kopieren in ein anderes Modell** nimmt die Liste nicht mit; dort nicht automatisch erkannte Erweiterungen von Hand ergänzen.

### Eigenes SQL

Funktionen, eigene Typen, Trigger, Rollen und Rechte kennt das Modell nicht. Damit das exportierte Skript trotzdem vollständig ist, nimmt
es benannte SQL-Blöcke auf und schreibt sie mit in den SQL-Export. Das geht bei jeder Datenbank.

![Eigenes SQL in der Übersicht](images/own-sql.png)

- **+ Eigenes SQL** in der Übersicht (nichts ausgewählt) legt einen Block an. Ein Klick auf einen Block öffnet ihn im Panel; **Esc** oder
  **Zur Übersicht** führt zurück. Die Suche (Strg+F) findet Blöcke über Namen und Text.
- **Position im Export:**

  | Position | Gedacht für |
  |---|---|
  | Vor den Tabellen | Typen, Sequenzen, Rollen und Funktionen, die Tabellen brauchen, z. B. in Defaults |
  | Vor den Views | Funktionen, die Tabellen lesen und in Views vorkommen; Tabellen, Indizes und Fremdschlüssel gibt es dann schon |
  | Am Ende | Trigger und Rechte |

  Mehrere Blöcke derselben Position kommen in der Reihenfolge der Liste; die Pfeile verschieben sie.
- Der Text bleibt, wie er ist. Ergänzt wird nur, was das Kommandozeilenprogramm der Datenbank zum Ausführen braucht, falls es fehlt: ein `;` am Ende,
  bei Oracle `/` nach PL/SQL, bei MySQL und MariaDB `DELIMITER` um Routinen mit `;` im Rumpf, bei SQL Server `GO`. Stehen bei Oracle mehrere Routinen in
  einem Block, gehört `/` zwischen sie; einfacher ist ein Block je Routine.
- PostgreSQL prüft Funktionen schon beim Anlegen. Vor den Tabellen und vor den Views schaltet der Export das ab (`check_function_bodies`), weil eine
  Funktion etwas verwenden darf, das erst später im Skript entsteht.
- Typen, die ein Block vor den Tabellen anlegt (`CREATE TYPE`, `CREATE DOMAIN`), gelten in der Prüfung als bekannt.
- **Prüfung:** Eine Warnung nennt Tabellen und Views, die es im Modell nicht gibt (z. B. nach dem Umbenennen) oder die erst nach dem Block angelegt
  werden. Geprüft wird, wo sicher eine Tabelle steht: `CREATE TRIGGER … ON`, `CREATE POLICY … ON`, `ALTER TABLE`, `GRANT`/`REVOKE … ON`, `REFERENCES`,
  `RETURNS SETOF`, `%ROWTYPE`. Außerdem findet die Prüfung Tippfehler am Anfang einer Anweisung (`GRNAT SELECT …`, `CREATE TRIGER …`, `CREATE TYPE … AS ENMU`) sowie Klammern,
  Anführungszeichen und Kommentare, die nicht geschlossen sind. Rümpfe von Funktionen, Schemas, die das Modell nicht verwendet, und das übrige SQL prüft ERMaster2 nicht;
  ob es gültig ist, sagt erst die Datenbank.

  ![Warnung zu einer fehlenden Tabelle](images/own-sql-check.png)
- **Tabellen vorher löschen** löscht eigene Typen und Funktionen nicht. Soll das Skript mehrmals laufen, gehört das in den Block, z. B.
  `DROP TYPE IF EXISTS stimmung CASCADE;` oder `CREATE OR REPLACE FUNCTION …`.
- **Keine Passwörter** eintragen: Der Text steht lesbar in der `.erm2`-Datei.
- Der [Import aus einer SQL-Datei](#import-aus-einer-sql-datei) legt solche Blöcke selbst an. Der Import aus einer laufenden Datenbank nennt Funktionen, Typen und Trigger nur
  in den Import-Hinweisen; mit ihnen kommt das Modell über einen Dump der Datenbank (z. B. `pg_dump --schema-only`, `mysqldump --no-data --routines`).

![Ein SQL-Block im Panel](images/own-sql-block.png)

### Für andere Datenbank speichern

**Datei → Für andere Datenbank speichern…** legt eine Kopie des Modells für eine andere Datenbank als neue `.erm2`-Datei
an, z. B. ein PostgreSQL-Modell für MySQL. Das geöffnete Modell bleibt unverändert.

![Für andere Datenbank speichern: Auswahl und Bericht](images/convert.png)

- **Zieldatenbank** oben wählen; Auswahl und Bericht darunter folgen der Wahl sofort.
- **Typen** werden über neutrale Arten übersetzt (`timestamptz` → `datetime`, `bigserial` → `bigint` mit
  `AUTO_INCREMENT`, `int unsigned` → `bigint` …). Wo eine Spalte in einem Schlüssel oder Index steht und die
  Zieldatenbank den Typ dort nicht erlaubt (MySQL: `text`, `json`), wird sie `varchar(255)`. Typen ohne Entsprechung
  (z. B. `inet`, eigene Typen) bleiben, wie sie sind, und stehen unter **Bitte prüfen**.
- **Auswahl:** Wo es mehrere sinnvolle Typen gibt, wählen Sie einmal je Regel, nicht je Spalte; die Zahl in Klammern
  nennt die betroffenen Spalten. Vorausgewählt ist, was keine Daten verliert, etwa `longtext` statt `text` (MySQL: bis
  64 KB), `datetime` statt `timestamp` (nur bis 2038) oder bei `unsigned`-Zahlen der nächstgrößere Typ. ERMaster2 merkt
  sich die Auswahl je Zieldatenbank. Einzelne Spalten ändern Sie danach im Editor.
- **Bericht:**
  - **Fehler im Ergebnis**: was die Prüfung im neuen Modell als Fehler meldet.
  - **Bitte prüfen**: SQL-Text, der für die alte Datenbank geschrieben ist (Abfragen von Views, Check-Constraints,
    Defaults mit Funktionen, Bedingungen von Indizes, [eigenes SQL](#eigenes-sql)) und unverändert übernommen wird. Übliche Defaults wie `now()`
    werden übersetzt (`CURRENT_TIMESTAMP`).
  - **Entfernt**: was die Zieldatenbank nicht kennt, z. B. Schemas, Index-Methoden wie `gin`, Operator-Klassen,
    INCLUDE, DEFERRABLE, NULLS NOT DISTINCT, Sortierfolgen, Tabellenoptionen, Schlüsselerzeugung an Stellen, an denen
    sie dort nicht geht.
  - **Geändert**: Typen mit Verlust (z. B. Zeitzone), umbenannte Tabellen und Indizes, normale statt materialisierte
    Views, Indizes ohne WHERE.
- **Namen** werden auf die Länge gekürzt, die die Zieldatenbank erlaubt (MySQL: 64 Zeichen); doppelte Namen bekommen
  `_2`, `_3` …, etwa Tabellen nach dem Wegfall der Schemas oder Fremdschlüssel, deren Namen in MySQL in der ganzen
  Datenbank nur einmal vorkommen dürfen.
- **Speichern unter…** schlägt den bisherigen Namen mit der Zieldatenbank vor: aus `shop.erm2` wird `shop-mysql.erm2`,
  aus `shop-postgresql.erm2` ebenfalls `shop-mysql.erm2`. Danach fragt ERMaster2, ob das neue Modell geöffnet werden
  soll.
- Die Optionen des [SQL-Exports](#sql) gehen mit, soweit die Zieldatenbank sie anbietet.

Was mit Views, Constraints, Indizes, Fremdschlüsseln, Namen, Typen und Defaults je Zieldatenbank geschieht, fasst
[Für andere Datenbank speichern – was sich ändert](conversion.md) zusammen.

### Mit älterer Fassung vergleichen

**Datei → Mit älterer Fassung vergleichen…** fragt nach einer älteren `.erm2`-Datei des Modells, zum Beispiel einer aus git
oder einer Sicherung, und zeigt links neben der Zeichenfläche, was sich am Schema seitdem geändert hat.

![Liste der Unterschiede neben der Zeichenfläche](images/compare.png)

- `+` ist neu, `−` ist weggefallen, `~` ist geändert; darunter stehen der alte und der neue Wert.
- **Ein Klick führt zum Element** und öffnet im Eigenschaftenbereich die Spalte, den Index, den Constraint oder die Policy. Was in einer Tabelle weggefallen ist, führt zur
  Tabelle; eine weggefallene Tabelle, View oder Beziehung lässt sich nicht anklicken. Sind die Eigenschaften in Dialogen eingestellt, wählt der Klick das Element nur aus; ein Doppelklick auf
  der Zeichenfläche öffnet es. Eigenes SQL und Einstellungen des Modells öffnen ihren Dialog sofort.
- Die Liste bleibt beim Weiterarbeiten stehen und folgt jeder Änderung, auch einer ungespeicherten. Das ✕ schließt sie.
- Was verglichen wird und wann Umbenennungen erkannt werden, steht unter [Zwei Fassungen vergleichen](#zwei-fassungen-vergleichen);
  für die Kommandozeile gelten dieselben Regeln.

**Migrationsskript…** zeigt das SQL, das eine Datenbank vom alten auf den neuen Stand bringt, zum Kopieren oder Speichern.
Es ist ein Entwurf: Bitte vorher [Migrationsskript](#migrationsskript) lesen.

![Migrationsskript](images/migration.png)

**Datei → Änderungen ab jetzt verfolgen** braucht keine ältere Datei: ERMaster2 merkt sich den jetzigen Stand, auch einen ungespeicherten, und Liste und Skript
wachsen mit jeder Änderung mit. Speichern ändert daran nichts. Im Skript steht das Ergebnis, nicht jeder Schritt: Eine Spalte, die angelegt und wieder
gelöscht wurde, kommt nicht vor. Der Anfangsstand ist nur gemerkt, bis das Modell oder die Liste geschlossen wird; vorher fragt ERMaster2 nach, wenn das Skript
noch nicht gespeichert oder kopiert ist (bei Datenbanken ohne Skript immer, wenn sich etwas geändert hat). Für längere Arbeiten eine Kopie der Datei aufheben und später damit vergleichen.

### Änderungen von außen, z. B. durch eine KI

Eine geöffnete `.erm2`-Datei darf gleichzeitig ein anderes Programm bearbeiten, etwa eine KI wie Claude Code, ein
Texteditor oder `git pull`. Wie die Datei aufgebaut ist, beschreibt [docs/format.md](format.md) (auf Englisch, auch
als Anleitung für die KI gedacht).

![Externe Änderung mit Hervorhebung](images/external-change.png)

- ERMaster2 bemerkt die Änderung nach etwa einer Sekunde und übernimmt sie sofort als **einen Rückgängig-Schritt**.
- Neue und geänderte Tabellen, Beziehungen und Notizen sind **grün hinterlegt**. Die Leiste über der Zeichenfläche
  fasst die Änderung zusammen, z. B. „+2 Tabelle(n), 1 Tabelle(n) geändert, +2 Beziehung(en)“.
- **Behalten** beendet die Hervorhebung. **Verwerfen** stellt den Stand davor wieder her; **Speichern** überschreibt
  dann die Datei. Weiterarbeiten oder Strg+Z beenden die Hervorhebung ebenfalls.
- **Speichern** bestätigt die Änderung in der Datei, samt automatisch gesetzter Positionen und Reparaturen.
- Tabellen und Notizen ohne Position (`bounds`) werden unter dem vorhandenen Inhalt angeordnet.
- Die Datei wird geprüft: Verweise auf fehlende Tabellen oder Spalten werden entfernt und als Warnung in der Leiste genannt.
  Doppelte IDs oder Namen werden nur gemeldet. Dieselbe Prüfung läuft beim Öffnen; Funde stehen dann unter
  **Hinweise** in der Statusleiste.
- Das eigene Speichern von ERMaster2 gilt nicht als Änderung von außen.

### KI-Schnittstelle (MCP)

Statt die Datei zu bearbeiten, kann eine KI das offene Modell auch direkt über das
[Model Context Protocol](https://modelcontextprotocol.io/) (MCP) lesen und ändern. Dabei spricht sie Tabellen und Spalten
mit ihrem Namen an. Sie muss weder IDs noch das Dateiformat kennen, und die App prüft jeden Schritt sofort.

**Einschalten:** **Einstellungen → KI-Schnittstelle (MCP) aktiv**. Der Dialog **KI-Schnittstelle (MCP) einrichten…**
zeigt den Zustand, den Port (Vorgabe 7413) und den Befehl, der den Server in Claude Code einträgt. Der Befehl wird einmal
im Terminal ausgeführt. Andere MCP-Clients erhalten Adresse und Token als JSON. Die Einstellung bleibt gespeichert;
beim nächsten Start läuft der Server wieder.

![Dialog der KI-Schnittstelle](images/mcp-dialog.png)

- Der Server ist nur von diesem Rechner aus erreichbar (`127.0.0.1`), und jede Anfrage braucht das **Token**. Wer das Token
  kennt, kann das offene Modell lesen und ändern. **Neues Token** macht alte Einrichtungen ungültig.
- Ist der Port belegt, nennt der Dialog den Fehler. Dann einen anderen Port eintragen und **Übernehmen** klicken.
- Die KI arbeitet immer auf dem Modell, das gerade offen ist. Speichern bleibt Ihre Sache.

Änderungen der KI erscheinen sofort, wie Änderungen von außen: grün hinterlegt, mit der Leiste „Änderung durch die KI“.
Alle Schritte der KI bilden zusammen **einen Rückgängig-Schritt**, bis Sie **Behalten** oder **Verwerfen** klicken oder
selbst weiterarbeiten. **Verwerfen** nimmt also alle Schritte der KI auf einmal zurück.

![Änderung durch die KI](images/ai-change.png)

Die Werkzeuge der KI:

| Werkzeug | Wirkung |
|---|---|
| `get_model`, `describe_table` | Überblick über das Modell, Einzelheiten einer Tabelle |
| `validate_model`, `generate_ddl` | dieselbe Prüfung und dieselben Hinweise wie in der App; DDL für die Datenbank des Modells, mit den Optionen des [SQL-Exports](#sql) (`drop_tables`, `foreign_keys`, `indexes`, `comments` …, nur die, die die Datenbank anbietet). Ohne Angabe gelten die im Modell gespeicherten; eine Angabe gilt nur für diesen Aufruf |
| `compare_model` | was sich am Schema gegenüber einer älteren Fassung des Modells (einer anderen `.erm2`-Datei) geändert hat, siehe [Zwei Fassungen vergleichen](#zwei-fassungen-vergleichen) |
| `generate_migration` | SQL-Skript, das eine Datenbank von einer älteren Fassung des Modells auf diese bringt, siehe [Migrationsskript](#migrationsskript); führt nichts aus |
| `export_ddl`, `export_image` | DDL bzw. das Diagramm als PNG (Skalierung, Standard 2 wie in der App) oder SVG in eine Datei schreiben, wie im Menü **Datei → Exportieren**. Standard ist `<Name>.sql` bzw. `<Name>.png` neben der Modelldatei; relative Pfade gelten ab ihrem Ordner. Nur `.sql`/`.ddl` bzw. `.png`/`.svg`, eine vorhandene Datei ersetzt die KI nur ausdrücklich |
| `show_diagram` | das Diagramm als Bild für die KI selbst, z. B. um nach `auto_arrange` das Layout anzusehen (große Diagramme verkleinert auf höchstens 2000 Pixel) |
| `add_table`, `update_table`, `drop_tables` | Tabellen anlegen (mit Spalten), umbenennen, Kommentar oder Schema ändern, löschen |
| `set_default_schema` | das [Standardschema](#standardschema) des Modells setzen oder leeren |
| `set_extensions` | die [Erweiterungen](#erweiterungen-postgresql) festlegen, die der Export zusätzlich zu den automatisch erkannten anlegt (PostgreSQL) |
| `get_own_sql`, `set_own_sql`, `delete_own_sql` | [eigenes SQL](#eigenes-sql) lesen, anlegen oder ändern (Text, Position, Reihenfolge), löschen |
| `add_columns`, `update_column`, `drop_columns` | Spalten anlegen, ändern, löschen |
| `add_relationship`, `drop_relationship` | Fremdschlüssel anlegen (mit neuen oder vorhandenen Spalten) und löschen |
| `add_index`, `drop_index`, `add_foreign_key_indexes` | Indizes anlegen und löschen, fehlende Indizes auf Fremdschlüsselspalten ergänzen |
| `add_unique_constraint`, `add_check_constraint`, `drop_constraint` | Unique- und Check-Constraints anlegen und löschen |
| `add_view`, `update_view` | Views mit ihrer Abfrage anlegen und ändern; die Spalten leitet die App aus der Abfrage ab |
| `set_row_security`, `set_policy`, `delete_policy` | [Row-Level Security](#row-level-security-postgresql) einer Tabelle einschalten, Policies anlegen, ändern und löschen (PostgreSQL) |
| `import_ddl` | Tabellen, Views, Indizes, Fremdschlüssel und [eigenes SQL](#eigenes-sql) (Funktionen, Trigger, Rechte …) aus SQL (`CREATE TABLE …`) für die Datenbank des Modells übernehmen; Fremdschlüssel dürfen auf vorhandene Tabellen zeigen, vorhandene Tabellen und Blöcke bleiben unverändert, nicht Verstandenes meldet die App der KI als Warnung |
| `get_layout`, `move_elements`, `auto_arrange` | Positionen und Größen lesen, Tabellen, Views und Notizen verschieben, alles automatisch anordnen (wie **Bearbeiten → Alles automatisch anordnen**) |
| `add_note`, `set_category` | Notizen anlegen, Tabellen Kategorien zuordnen |
| `convert_model` | eine Kopie des Modells für eine andere Datenbank als neue `.erm2` speichern, wie [Für andere Datenbank speichern](#für-andere-datenbank-speichern); das offene Modell bleibt unverändert. Standard ist `<Name>-<Datenbank>.erm2` neben der Modelldatei; eine vorhandene Datei ersetzt die KI nur ausdrücklich. Mit `dry_run` bekommt die KI nur den Bericht und die Auswahl, mit `choices` wählt sie andere Typen; was sich ändert, steht in [conversion.md](conversion.md) |

Lehnt die App einen Schritt ab, etwa weil eine Tabelle fehlt oder ein Name doppelt wäre, bleibt das Modell unverändert.
Die KI bekommt dann eine Antwort, die nennt, was es gibt.

### KI ohne laufende App (MCP über stdio)

Eine KI kann `.erm2`-Dateien auch bearbeiten, wenn ERMaster2 gar nicht läuft, etwa im Terminal oder auf einem Server.
Dazu startet der KI-Client das installierte Programm selbst, mit der Option `--mcp-stdio`. Es öffnet dann kein Fenster,
sondern spricht MCP über Standardein- und -ausgabe. Port, Token und die Einstellung oben sind dafür nicht nötig.

Eintragen in Claude Code, einmal im Terminal. Den fertigen Befehl mit dem Pfad des installierten Programms zeigt der Dialog
**KI-Schnittstelle (MCP) einrichten…** unter **Ohne laufende App (stdio)**, mit **Befehl kopieren**. Von Hand (Pfad je nach System):

```
claude mcp add ermaster2-files -- /opt/ermaster2/bin/ermaster2 --mcp-stdio
```

| System | Programm |
|---|---|
| Linux (`.deb`, `.rpm`) | `/opt/ermaster2/bin/ermaster2` |
| Windows | `%LOCALAPPDATA%\ermaster2\ermaster2.exe` |
| macOS | `/Applications/ermaster2.app/Contents/MacOS/ermaster2` |

- Es gibt dieselben Werkzeuge wie oben, dazu `open_model` (eine vorhandene `.erm2`-Datei öffnen) und `new_model`
  (eine neue Datei für eine Datenbank anlegen). Relative Pfade gelten ab dem Arbeitsverzeichnis des KI-Clients.
  Eine Datei hinter `--mcp-stdio` wird gleich geöffnet.
- **Jede Änderung wird sofort gespeichert.** Die Datei wird vor jedem Schritt neu gelesen, Änderungen aus der App oder
  von Hand gehen also nicht verloren. Ein Rückgängig gibt es im Server nicht; dafür eignet sich z. B. git.
- Ist dieselbe Datei in der App offen, erscheinen die Änderungen dort wie
  [Änderungen von außen](#änderungen-von-außen-z-b-durch-eine-ki): hervorgehoben, mit **Behalten** und **Verwerfen**.
- Nur `.erm2`-Dateien; `.erm`-Dateien werden in der App importiert.
- Unter **Linux ohne Desktop** (Server, Container, CI) lassen sich die Pakete auch installieren, dann ohne Menüeintrag; auch die
  [Kommandozeile](#kommandozeile) funktioniert dort. Zum Anzeigen, Exportieren und Anordnen des Diagramms
  sind die Systembibliotheken libGL, libX11 und libfontconfig nötig. Unter Debian, Ubuntu und Fedora bringt die Installation sie mit; fehlen sie, sagt das die Antwort.

### Kommandozeile

Für Skripte, CI und KI-Assistenten mit Terminal bringt jedes Paket ein zweites Programm mit, `ermaster2-cli`. Es liest und
ändert `.erm2`-Dateien ohne Fenster und ohne laufende App; seine Texte sind englisch. Schritt für Schritt,
von Hand und mit KI, zeigt es das [Tutorial](tutorial-cli.md). Zuerst kommt die Datei, dann der Befehl.
Hier ein paar Beispiele; die vollständige Referenz zeigt `ermaster2-cli --help`, zu einem einzelnen Befehl
`ermaster2-cli <Befehl> --help`:

```bash
ermaster2-cli shop.erm2 new-model postgresql
ermaster2-cli shop.erm2 add-table customer "id bigint primary key" "email text not null unique"
ermaster2-cli shop.erm2 add-table orders "id bigint primary key identity always" "placed_at timestamptz not null default now()"
ermaster2-cli shop.erm2 add-relationship customer orders --on-delete cascade
ermaster2-cli shop.erm2 describe-table orders
ermaster2-cli shop.erm2 generate-ddl --drop-tables --comments=false > schema.sql
ermaster2-cli shop.erm2 import-ddl --sql-file more.sql --dry-run
ermaster2-cli shop.erm2 convert-model sqlite --path shop-sqlite.erm2
ermaster2-cli shop.erm2 compare-model shop-old.erm2
ermaster2-cli shop.erm2 generate-migration shop-old.erm2 > migration.sql
```

| System | Programm |
|---|---|
| Linux (`.deb`, `.rpm`) | `/opt/ermaster2/bin/ermaster2-cli` |
| Windows | `%LOCALAPPDATA%\ermaster2\ermaster2-cli.exe` |
| macOS | `/Applications/ermaster2.app/Contents/MacOS/ermaster2-cli` |

Der Ordner steht nach der Installation nicht im Suchpfad; entweder den ganzen Pfad angeben oder den Ordner in `PATH` aufnehmen.

- **Befehle** sind die [Werkzeuge der KI](#ki-schnittstelle-mcp) mit `-` statt `_`, dazu `new-model`; `show_diagram`
  entfällt, dafür gibt es `export-image`. `ermaster2-cli --help` listet sie auf, `ermaster2-cli <Befehl> --help` erklärt einen.
- **Argumente:** Pflichtangaben stehen der Reihe nach, alles andere als `--name Wert` oder `--name=Wert`. Schalter wie `--unique`
  brauchen keinen Wert, `--not-null=false` schaltet ab. Einen leeren Wert schreibt man `--comment=`. Optionen für mehrere
  Werte werden wiederholt (`--attach-to customer --attach-to orders`).
- **Spalten** schreibt man wie in SQL: `"Name Typ [not null] [primary key] [unique] [default …] [identity …] [comment '…']"`.
- **SQL** für `import-ddl`, `add-view` und `update-view` kommt auch aus einer Datei (`--sql-file`, `--query-file`) oder
  mit `-` von der Standardeingabe, jeweils in UTF-8.
- **Jede Änderung wird sofort gespeichert**, ein Rückgängig gibt es nicht (dafür eignet sich git). Mit `--dry-run` prüft und
  meldet der Befehl nur. Relative Pfade gelten ab dem aktuellen Ordner.
- **Ist die Datei in der App offen**, übernimmt die App die Änderung wie [Änderungen von außen](#änderungen-von-außen-z-b-durch-eine-ki).
  Die Kommandozeile kennt nur die Datei: Ungespeicherte Änderungen in der App vorher speichern, sonst ersetzt der Stand
  der Datei sie (Rückgängig holt sie zurück).
- **Exit-Codes:** 0 erledigt; 1 abgelehnt, oder `validate-model` hat Fehler oder eine beschädigte Datei gefunden (Warnungen und Hinweise zählen nicht);
  2 falscher Aufruf; 3 Datei fehlt oder ist nicht lesbar oder schreibbar; 4 `compare-model` hat Unterschiede gefunden. Fehlermeldungen gehen nach stderr.
- Ausgaben in Dateien und Pipes sind UTF-8. Die Windows PowerShell 5.1 liest sie in ihrer eigenen Codepage und lässt `"`
  in Argumenten weg; für SQL-Dateien dort besser `export-ddl` statt `>` nehmen.

### Zwei Fassungen vergleichen

`compare-model` zeigt, was sich am Schema gegenüber einer älteren Fassung geändert hat, zum Beispiel gegenüber der in git
(in der App: [Mit älterer Fassung vergleichen](#mit-älterer-fassung-vergleichen)):

```bash
git show HEAD:./shop.erm2 > shop-old.erm2
ermaster2-cli shop.erm2 compare-model shop-old.erm2
```

```
4 difference(s):
~ table customer
  ~ column mail: renamed from email; type varchar(50) → varchar(100)
  + column phone: type varchar(20); not null
  - column fax: type text
+ relationship orders → customer: columns customer_id=id; child table orders; parent table customer; on delete CASCADE
```

- `+` ist neu, `-` ist weggefallen, `~` ist geändert. Bei Unterschieden endet der Befehl mit dem Exit-Code 4, ohne mit 0.
- **Verglichen wird, was in die Datenbank kommt:** Tabellen, Spalten, Schlüssel, Constraints, Indizes, Beziehungen, Views, Policies, Kommentare,
  Erweiterungen und eigenes SQL. Positionen, Farben, Notizen, Kategorien, Kardinalitäten und Exportoptionen zählen nicht.
- **Umbenennungen** erkennt der Befehl, weil Tabellen und Spalten in der Datei eine feste ID haben. Das setzt voraus, dass die neue Fassung aus der
  alten weiterbearbeitet wurde. Zwei getrennte Importe zählen ihre IDs jeweils neu: Widersprechen sie den Namen, geht der Vergleich nach den Namen
  und sagt das. Umbenanntes erscheint dann als weggefallen und neu, und einzelne Umbenennungen können auch falsch erkannt sein.
- Beide Modelle müssen für dieselbe Datenbank sein.

### Migrationsskript

`generate-migration` schreibt aus denselben zwei Fassungen ein SQL-Skript, das eine Datenbank vom alten auf den neuen Stand bringt:

```bash
ermaster2-cli shop.erm2 generate-migration shop-old.erm2 > migration.sql
```

Für das Beispiel oben (PostgreSQL):

```sql
/* Draft of a migration, please review: it assumes that the database matches the old model.
   What deletes data or may change it is commented out. */

BEGIN;

/* Removed (deletes data, so commented out) */

-- ALTER TABLE customer DROP COLUMN fax;

/* Schemas and renames */

ALTER TABLE customer RENAME COLUMN email TO mail;

/* Columns */

ALTER TABLE customer ALTER COLUMN mail TYPE varchar(100);
-- phone is NOT NULL without a default: fails if the table has rows.
ALTER TABLE customer ADD COLUMN phone varchar(20) NOT NULL;

/* Foreign keys */

-- Fails if existing data violates it.
ALTER TABLE orders
    ADD FOREIGN KEY (customer_id)
    REFERENCES customer (id)
    ON DELETE CASCADE
;

COMMIT;
```

**Das Skript ist ein Entwurf: bitte lesen, bevor es läuft**, und zuerst an einer Kopie der Datenbank ausprobieren. ERMaster2 führt es nicht aus.

- **Voraussetzung:** Die Datenbank hat den Stand des alten Modells. Das prüft ERMaster2 nicht. Constraints ohne Namen spricht das Skript mit dem Namen an,
  den PostgreSQL ihnen gibt; bei den anderen sucht es den Namen beim Ausführen selbst.
- **Auskommentiert** (`-- `) ist, was Daten löscht oder ändern kann: entfernte Tabellen, Spalten, Erweiterungen und Schemas und Typen, in die nicht jeder alte Wert
  unverändert passt. Wer das will, entfernt die Kommentarzeichen. Andere Anweisungen können davon abhängen; dann schlägt das Skript ohne sie fehl.
- **Vorhandene Daten** können eine Anweisung scheitern lassen, etwa `NOT NULL` ohne Default oder ein neuer Schlüssel; ein Kommentar weist darauf hin.
  Bei PostgreSQL und SQLite steht alles in einer Transaktion: Schlägt etwas fehl, bleibt die Datenbank, wie sie war.
  Bei **MySQL, MariaDB, H2 und Oracle** geht das nicht, siehe unten.
- **Was von einer geänderten Spalte abhängt** (Views, Fremdschlüssel, Policies, berechnete Spalten), wird vorher gelöscht und danach neu angelegt.
  Rechte (`GRANT`) an solchen Views und materialisierte Inhalte entstehen dabei neu; Rechte also bei Bedarf wieder vergeben.
- **Von Hand zu erledigen** ist, was unter dieser Überschrift steht: geändertes eigenes SQL an der Stelle, an die es im Export gehört (neues ist
  im Skript enthalten), am Ende entferntes eigenes SQL, Tabellenoptionen, Constraints als freier Text und (nicht bei MySQL, MariaDB und SQLite) eine andere Reihenfolge der Spalten. Views und Trigger, die eigenes SQL anlegt, kennt das Skript nicht; hängen sie an einer geänderten Spalte, meldet PostgreSQL das. MySQL, MariaDB und (bei umbenannten Spalten und Tabellen) H2, SQL Server und Oracle melden es erst, wenn der View oder Trigger das nächste Mal benutzt wird.
- Es gelten die [Optionen des SQL-Exports](#sql), die im neuen Modell gespeichert sind, zum Beispiel ohne Fremdschlüssel oder
  Kommentare. Was nach den Optionen des alten Modells schon da ist, bleibt.

Für **MySQL und MariaDB** gilt außerdem:

- Beide können Änderungen am Schema nicht zurückrollen. Schlägt eine Anweisung fehl, bleibt alles davor geändert. Deshalb vorher **sichern** und vorher
  entscheiden, welche auskommentierten Anweisungen gelten sollen. Das Skript ändert jede Tabelle in möglichst wenigen Anweisungen.
- Es schaltet für seine Verbindung den strengen Modus ein (`STRICT_ALL_TABLES`), damit ein Wert, der nicht passt, einen Fehler ergibt und nicht still geändert wird. Bricht das Skript ab, gilt der Modus bis zum Ende der Verbindung.
- Eine neue Spalte mit `NOT NULL` ohne Default schlägt nicht fehl: Vorhandene Zeilen bekommen 0, leeren Text usw. Ein Kommentar weist darauf hin.
- Fällt ein Check-Constraint ohne Namen weg, legt das Skript alle unbenannten der Tabelle neu an, denn der Server sagt nicht, welcher welcher ist. Unbenannte, die eigenes SQL
  angelegt hat, gehen dabei verloren; dort also Namen vergeben.
- Neue und verschobene Spalten kommen an die Stelle, an der sie im Modell stehen.
- Views, die nur eine umbenannte Spalte oder Tabelle benutzen, muss das Modell mit angepasster Abfrage enthalten; die Datenbank passt sie nicht an.

Für **H2** gilt außerdem:

- Auch H2 kann Änderungen am Schema nicht zurückrollen: vorher **sichern** und vorher entscheiden, welche auskommentierten Anweisungen gelten sollen.
- Eine Tabelle, die das Schema wechselt, kann H2 nicht verschieben. Das Skript legt sie neu an und kopiert die Zeilen; das Löschen der alten steht auskommentiert am Ende. Was nicht kopiert wird, nennt ein Kommentar; auch Rechte und Trigger gehen nicht mit über.
- Neue Spalten kommen an die Stelle, an der sie im Modell stehen. Vorhandene kann H2 nicht verschieben; ein Kommentar nennt die Tabelle.
- Für Check-Constraints ohne Namen gilt dasselbe wie bei MySQL und MariaDB.

Für **SQL Server** gilt außerdem:

- Das Skript läuft in einer Transaktion über alle `GO`-Abschnitte. Geht etwas schief, bleibt alles, wie es war, und der Rest wird nicht mehr ausgeführt. Führe es deshalb immer ganz aus, mit `sqlcmd` oder dem SQL Server Management Studio. Zwei Grenzen gibt es bei eigenem SQL: Ein `RAISERROR` darin hält das Skript nicht an, und Anweisungen, die SQL Server in einer Transaktion ablehnt (etwa `CREATE FULLTEXT CATALOG`), lassen es scheitern.
- Rechte, Trigger und Indizes, die nur in der Datenbank oder in eigenem SQL stehen, gehen nicht auf eine neu angelegte Tabelle über, und Rechte gehen verloren, wenn eine Tabelle das Schema wechselt. Ein Kommentar nennt die Tabelle.
- `IDENTITY` kann bei einer vorhandenen Spalte weder dazukommen noch wegfallen. Das Skript legt die Tabelle neu an und kopiert die Zeilen; das Löschen der alten steht auskommentiert am Ende.
- Manche Typen kann SQL Server nicht ineinander umwandeln, zum Beispiel `int` in `date`. Dann muss die Spalte neu angelegt werden und verliert ihre Werte; das steht auskommentiert im Skript.
- Neue Spalten stehen immer am Ende der Tabelle; ein Kommentar nennt Tabellen, deren Reihenfolge vom Modell abweicht.
- Für Check-Constraints ohne Namen gilt dasselbe wie bei MySQL und MariaDB.

Für **Oracle** gilt außerdem:

- Das Skript ist für `SQL*Plus` oder SQLcl. Auch Oracle kann Änderungen am Schema nicht zurückrollen: vorher **sichern**, vorher entscheiden, welche auskommentierten Anweisungen gelten sollen, und mit `WHENEVER SQLERROR EXIT` dafür sorgen, dass es beim ersten Fehler anhält.
- Einen anderen Typ schreibt das Skript nur dann offen, wenn er dieselbe Art Werte aufnimmt und größer ist. Alles andere steht auskommentiert im Skript und klappt oft nur in einer leeren Spalte. Typen wie `clob`, `blob` und `json` lassen sich gar nicht umwandeln; dann muss die Spalte neu angelegt werden und verliert ihre Werte.
- Eine vorhandene Spalte kann nicht zur Identity werden, und eine Tabelle kann das Schema nicht wechseln, weil Schemas Benutzer sind. Das Skript legt die Tabelle neu an und kopiert die Zeilen; das Löschen der alten steht auskommentiert am Ende. Rechte und Trigger gehen nicht mit über. Neue Benutzer legt es nicht an, sondern nennt sie nur.
- Neue Spalten stehen immer am Ende der Tabelle; ein Kommentar nennt Tabellen, deren Reihenfolge vom Modell abweicht.
- Für Check-Constraints ohne Namen gilt dasselbe wie bei MySQL und MariaDB.

Für **SQLite** gilt außerdem:

- `ALTER TABLE` kann in SQLite wenig: umbenennen, einfache Spalten anfügen, unbenutzte Spalten löschen. Für alles andere (Typ, `NOT NULL`, Default, Schlüssel, Checks, Fremdschlüssel, Reihenfolge) legt das Skript die Tabelle neu an, kopiert die Zeilen und löscht die alte. Bei großen Tabellen dauert das und braucht Platz.
- **Dabei gehen keine Werte verloren:** Eine entfernte Spalte bleibt ohne ihre Constraints in der neuen Tabelle. Ändert der neue Typ vielleicht Werte (`007` wird in einer Zahlenspalte zu 7), bleiben die alten in einer zweiten Spalte `migration_old_…`. Das `DROP COLUMN` für beide steht auskommentiert im Skript.
- Vor dem Löschen prüft das Skript, ob alle Zeilen da sind, ob die alte Tabelle nur Spalten hat, die das alte Modell kennt, und ob `foreign_keys` aus ist. Sonst nimmt es alles zurück. Steht ein auskommentiertes `DROP COLUMN` aus einem früheren Skript noch aus, es also vorher ausführen.
- Im Programm `sqlite3` mit `sqlite3 -bail datei.db < skript.sql` ausführen: Ohne `-bail` macht es nach einem Fehler weiter und führt spätere Anweisungen trotzdem aus. Vorher keine Transaktion beginnen.
- Verstoßen Zeilen gegen einen neuen Fremdschlüssel, nimmt das Skript alles zurück. Bei Fremdschlüsseln, die es schon gab, nennt es solche Zeilen nur.
- **Trigger** auf einer neu angelegten Tabelle fallen weg. Das Skript nennt die Tabellen und das eigene SQL, das deshalb noch einmal laufen muss.
- SQLite kennt Kommentare nur als Teil von `CREATE TABLE`. Ein geänderter Kommentar kommt erst mit, wenn die Tabelle aus einem anderen Grund neu angelegt wird.

## Auswählen und Bearbeiten

- **Klick** wählt ein Element aus, **Umschalt-Klick** oder **Strg-Klick** erweitert die Auswahl.
  **Ziehen auf freier Fläche** zieht einen Auswahlrahmen auf.
- **Verschieben:** ausgewählte Tabellen und Notizen mit der Maus ziehen oder mit den **Pfeiltasten** bewegen
  (mit Umschalt in 10er-Schritten).
- **Ansicht:** Mausrad verschiebt, **Umschalt+Mausrad** verschiebt waagerecht, **Strg+Mausrad** zoomt;
  mit gedrückter **mittlerer Maustaste** lässt sich die Fläche ziehen; die Scrollbalken lassen sich ebenfalls ziehen.
  Menü **Ansicht → Alles anzeigen** (**Strg+0**) zoomt so, dass das ganze Diagramm (bzw. der ganze Kategorie-Reiter)
  zu sehen ist; **Ansicht → Originalgröße** (**Strg+1**) stellt 100 % wieder her.

  ![Scrollbalken](images/scrollbars.png)
- **Kontextmenü:** Ein **Rechtsklick** öffnet ein Menü passend zum Element unter der Maus; ein noch nicht
  ausgewähltes Element wird dabei zuerst ausgewählt.
  - auf **Tabelle, View oder Notiz** (bzw. die Auswahl): Ausschneiden, Kopieren, Duplizieren, Löschen,
    **Ausrichten ▸** (ab zwei Elementen), **Größe an Inhalt anpassen** (gespeicherte Breite/Höhe verwerfen),
    **Kategorien ▸** (Mitgliedschaft der ausgewählten Elemente umschalten, ✓ = alle gehören dazu) und
    **Fehlende FK-Indizes anlegen**, wenn Fremdschlüssel der Tabelle keinen Index haben;
  - auf eine **Beziehung:** Rechtwinklig, Linie zurücksetzen, Index anlegen (falls er fehlt), Löschen;
  - auf die **freie Fläche:** **Hier einfügen** (die Kopie landet an der angeklickten Stelle), **Neue Tabelle / Neuer
    View / Neue Notiz hier**, Alles auswählen, Alles anzeigen;
  - überall: Rückgängig, Wiederholen.

  ![Kontextmenü](images/context-menu.png)
- **Löschen:** **Entf** oder **Rücktaste**. Wird eine Tabelle gelöscht, verschwinden ihre Beziehungen, die dafür angelegten
  FK-Spalten in anderen Tabellen und ihre Notiz-Verbindungen mit.
- **Kopieren, Ausschneiden, Einfügen, Duplizieren:** Strg+C, Strg+X, Strg+V, Strg+D. Kopiert werden die
  ausgewählten Tabellen und Notizen samt der Beziehungen und Notiz-Verbindungen zwischen ihnen. Eingefügte Elemente
  erhalten neue IDs; doppelte Namen bekommen `_2`, `_3` … angehängt. Mehrfaches Einfügen versetzt jede Kopie weiter.
  Die Zwischenablage enthält das Diagramm-Fragment als `.erm2`-JSON; so lässt sich auch zwischen zwei gestarteten
  ERMaster2-Instanzen kopieren.
- **Rückgängig/Wiederholen:** Strg+Z, Strg+Y. Tippen in einem Feld zählt als ein Schritt.
- **Farbe:** Im Panel eine der Farben wählen, **…** öffnet die freie Farbwahl. Bei mehreren ausgewählten Elementen
  gilt die Farbe für alle.
- **Größe:** Ausgewählte Tabellen haben rechts einen Anfasser für die Breite, Notizen unten rechts einen für Breite und Höhe.
  Tabellen lassen sich nicht schmaler ziehen als ihr Inhalt.

### Eigenschaften in Dialogen

Wer lieber mit Dialogen arbeitet, wie im alten ERMaster, wählt **Einstellungen → Eigenschaften bearbeiten → In Dialogen**.
Die Seitenleiste verschwindet, und das Diagramm bekommt ihren Platz. Die Wahl bleibt gespeichert.

- Ein **Doppelklick** auf ein Element öffnet seine Eigenschaften, auf eine Spalte die Tabelle mit dieser Spalte. Ein
  Doppelklick auf die **freie Fläche** öffnet die des Modells: Datenbank, Standardschema, Erweiterungen, eigenes SQL und Hinweise.
- Dasselbe tun **Enter** für das ausgewählte Element, **Eigenschaften…** im Kontextmenü und **Bearbeiten → Eigenschaften…**. Sind
  mehrere Elemente ausgewählt, zeigt der Dialog, was sie gemeinsam haben, z. B. Farbe und Schema.
- Im Reiter **Spalten** stehen die Symbole **↑**, **↓** und **✕** neben **+ Spalte**: Sie verschieben oder löschen die ausgewählte Spalte.
- Namen im Diagramm ändert man in dieser Einstellung mit **F2** oder **Umbenennen** im Kontextmenü.

![Dialog einer Tabelle, Reiter „Spalten“](images/properties-dialog.png)

Eine Tabelle hat die Reiter **Spalten**, **Indizes**, **Constraints**, **Policies** (nur PostgreSQL) und **Allgemein** (Kommentar,
Farbe, Kategorien, Tabellenoptionen). Links steht jeweils die Liste, rechts das ausgewählte Element:

![Dialog einer Tabelle, Reiter „Indizes“](images/properties-dialog-indexes.png)

Eine View hat die Reiter **Abfrage**, **Spalten** und **Allgemein**:

![Dialog einer View, Reiter „Abfrage“](images/properties-dialog-view.png)

Das Modell hat die Reiter **Allgemein** (Datenbank, Standardschema, Erweiterungen), **Eigenes SQL** und **Hinweise**. Ein Klick auf die Hinweise in der Statusleiste
öffnet gleich diesen Reiter:

![Dialog des Modells, Reiter „Eigenes SQL“](images/properties-dialog-model.png)

Beziehungen, Notizen und Kategorien haben einen einfachen Dialog ohne Reiter. In der Suchleiste (Strg+F) öffnet **Eigenschaften…** den Dialog des aktuellen Treffers, bei eigenem SQL den des Modells.

- Änderungen sind sofort im Diagramm zu sehen und werden sofort geprüft. **OK** macht aus allen zusammen **einen
  Rückgängig-Schritt**.
- **Abbrechen** oder Esc stellt den Stand vor dem Öffnen wieder her. War das ein Versehen, holt **Wiederholen** (Strg+Y) die Änderungen zurück.
- Führt ein Hinweis oder **Auswählen** (Schemas) aus dem Dialog des Modells zu einem anderen Element, bleiben die Änderungen bis dahin als Rückgängig-Schritt erhalten.
- Solange ein Dialog offen ist, kann eine KI über die KI-Schnittstelle das Modell nicht ändern; sie bekommt das gemeldet.
  Ändert ein anderes Programm die Datei, schließt sich der Dialog: Die eigenen Änderungen bleiben als ein Rückgängig-Schritt, die der Datei kommen als weiterer dazu.

### Ausrichten

![Ausrichten im Panel einer Mehrfachauswahl](images/align.png)

**Einrasten beim Ziehen:** Beim Verschieben rasten die linke Kante, die Mitte und die rechte Kante (ebenso oben, Mitte,
unten) an den entsprechenden Stellen anderer Tabellen und Views ein, sobald sie bis auf 6 Bildschirmpunkte heran sind
(Notizen sind keine Fangpunkte, lassen sich aber selbst an Tabellen einrasten).
Gestrichelte Hilfslinien zeigen, woran. **Strg während des Ziehens** (erst nach dem Losziehen drücken) setzt das Einrasten
aus; dauerhaft ab- und einschalten lässt es sich unter **Einstellungen → Beim Ziehen einrasten**.

**Ausrichten-Knöpfe:** Sind mindestens zwei Tabellen oder Notizen ausgewählt, zeigt das Panel den Bereich **Ausrichten**
(dieselben Befehle stehen unter **Bearbeiten → Ausrichten**):

- **Links, Zentriert, Rechts, Oben, Mittig, Unten** richten alle ausgewählten Elemente an einer Kante oder Mitte aus.
- **Gleiche Breite** gibt allen die Breite des Bezugs. Tabellen werden dabei nicht schmaler als ihr Inhalt.
- **Verteilen ↔ / ↕** (ab drei Elementen): Die beiden äußeren Elemente bleiben stehen, die übrigen werden in ihrer
  Reihenfolge so dazwischen gesetzt, dass alle Abstände gleich sind.

**Bezug** ist das zuletzt angeklickte Element (auch mit Umschalt- oder Strg-Klick); es hat auf der Zeichenfläche einen
doppelten Auswahlrahmen, und das Panel nennt es. Nach einer Auswahl per Rahmen gibt es kein angeklicktes Element; dann
gilt die gesamte Auswahl als Bezug: **Links** richtet an der am weitesten links liegenden Kante aus, **Zentriert** an der
Mitte der Auswahl, **Gleiche Breite** nimmt die breiteste. Jeder Befehl ist ein Rückgängig-Schritt.

### Suchen

![Suchleiste mit Treffer außerhalb des sichtbaren Bereichs](images/search.png)

**Bearbeiten → Suchen…** (Strg+F) öffnet über der Zeichenfläche eine Suchleiste. Gesucht wird beim Tippen, ohne
Rücksicht auf Groß- und Kleinschreibung, in

- Namen, Schemas und Kommentaren von Tabellen und Views sowie in den Abfragen der Views,
- Namen und Kommentaren von Spalten,
- Namen von Indizes, Unique- und Check-Constraints (bei Check-Constraints auch in der Bedingung),
- Namen, Bedingungen, Rollen und Kommentaren von Policies,
- Texten von Notizen und Namen von Beziehungen,
- Namen und Text von [eigenem SQL](#eigenes-sql).

Alle Treffer sind gelb hinterlegt. Der aktuelle Treffer wird ausgewählt und, falls nötig, in die Mitte der Zeichenfläche
geholt; bei einem Spaltentreffer klappt das Panel die Spalte auf. Die Leiste zeigt, welcher Treffer es ist, z. B.
„3 von 4: Spalte invoice.customer_ref“.

- **Enter** oder **↓**: nächster Treffer; **Umschalt+Enter** oder **↑**: vorheriger. Nach dem letzten geht es beim ersten weiter.
- **Esc** oder **✕** schließt die Suche.
- Liegt ein Treffer nicht in der geöffneten Kategorie, wechselt die Ansicht zu **Alle**.

## Prüfung der Eingaben

![Fehler und Warnungen im Panel einer Tabelle](images/model-check.png)

ERMaster2 prüft das Modell laufend gegen seine [Datenbank](#datenbank). **Fehler** (✖, rot) würden das SQL scheitern lassen; Speichern
und Export fragen dann nach, ob trotzdem gespeichert bzw. exportiert werden soll. **Warnungen** (⚠, orange) lösen
keine Nachfrage aus, deuten aber auf ein Versehen hin.

| Fehler | Beispiel |
|---|---|
| Name fehlt (Tabelle, View, Spalte, Index) | Spalte ohne Namen |
| Leerzeichen am Anfang oder Ende, Steuerzeichen im Namen | `order ` |
| Name doppelt: Tabellen und Views im selben Schema, Spalten einer Tabelle | zwei Tabellen `public.item` |
| Indexname schon vergeben (Indizes, Tabellen und Views teilen sich die Namen eines Schemas) | Index `item` neben Tabelle `item` |
| PostgreSQL: Name eines Constraints in der Tabelle doppelt; Primärschlüssel und Unique-Constraints teilen sich die Namen außerdem mit Tabellen und Indizes des Schemas | Unique-Constraint `uk_code` in zwei Tabellen |
| Name eines Constraints zu lang (MySQL, MariaDB: über 64 Zeichen) | |
| Typ fehlt | leeres Feld **Typ** |
| Typ ungültig | `varchar(x)`, `big int`, `numeric(1)(2)`, `text[` |
| Identity bei einem anderen Typ als smallint, integer, bigint | `text` mit Identity |
| SQLite: Autoincrement nicht beim einzigen `INTEGER`-Primärschlüssel | Autoincrement bei `BIGINT` |
| SQLite: Typ in einer STRICT-Tabelle nicht erlaubt, Array-Typ, WITHOUT ROWID ohne Primärschlüssel | `DATETIME` in STRICT |
| MySQL: unbekannter Typ (MySQL hat keine eigenen Typen), `varchar` ohne Länge, Name länger als 64 Zeichen | `uuid`, `varchar` |
| MySQL: `text`, `blob` oder `json` in einem Schlüssel, Unique-Constraint, Fremdschlüssel oder normalen Index | `text` als Primärschlüssel |
| MySQL: AUTO_INCREMENT bei mehreren Spalten, nicht als erste Spalte eines Schlüssels oder zusammen mit einem Default | |
| MySQL: Indexname in der Tabelle doppelt (Indizes und Unique-Constraints teilen sich die Namen) | zwei Indizes `by_name` |
| MySQL und MariaDB: Name eines Fremdschlüssels in der Datenbank doppelt | `fk_parent` in zwei Tabellen |
| MySQL: Name eines Check-Constraints in der Datenbank doppelt; MariaDB: Check-Constraint heißt wie ein anderer Constraint seiner Tabelle | `positive` in zwei Tabellen |
| MySQL und MariaDB: Spalte eines Fremdschlüssels mit ON UPDATE CASCADE/SET NULL oder ON DELETE SET NULL steht in einem Check-Constraint | `CHECK (kunde_id > 0)` bei ON DELETE SET NULL |
| MariaDB: `text`, `blob` oder `json` im Primär- oder Fremdschlüssel; die übrigen MySQL-Fehler gelten auch | `text` als Primärschlüssel |
| H2: Name eines Constraints im Schema doppelt (alle Constraints eines Schemas teilen sich die Namen); Indexname im Schema doppelt | Check-Constraint `positive` in zwei Tabellen |
| H2: `clob` oder `blob` in einem Schlüssel, Unique-Constraint, Fremdschlüssel oder Index | `clob` als Primärschlüssel |
| Oracle: Name länger als 128 Byte; Name eines Constraints im Schema doppelt; Name eines Primärschlüssels oder Unique-Constraints wie ein Index | Check-Constraint `positive` in zwei Tabellen |
| Oracle: Index oder Unique-Constraint mit denselben Spalten wie ein anderer Index, der Primärschlüssel oder ein Unique-Constraint | Index über `id` neben dem Primärschlüssel `id` |
| Oracle: `clob`, `blob`, `json`, `vector` oder `xmltype` in einem Schlüssel, Unique-Constraint, Fremdschlüssel oder Index | `clob` als Primärschlüssel |
| Oracle: Identity bei mehreren Spalten einer Tabelle oder zusammen mit einem Default; Default `''` bei NOT NULL | |
| Oracle: Fremdschlüsselspalte mit anderem Grundtyp als die referenzierte Spalte | `varchar2(10)` → `number(10)` |
| SQL Server: Name länger als 128 Zeichen; Name eines Constraints im Schema doppelt, auch gegenüber Tabellen und Views; Name eines Primärschlüssels oder Unique-Constraints wie ein Index seiner Tabelle | Check-Constraint `kunde` neben der Tabelle `kunde` |
| SQL Server: `(max)`-Typ, `text`, `ntext`, `image`, `xml`, `json`, `vector`, `geography` oder `geometry` in einem Schlüssel, Unique-Constraint, Fremdschlüssel oder Index | `nvarchar(max)` als Primärschlüssel |
| SQL Server: IDENTITY bei mehreren Spalten einer Tabelle oder zusammen mit einem Default; mehr als ein Index mit der Methode clustered | |
| SQL Server: Fremdschlüsselspalte mit anderem Typ (auch anderer Länge) oder anderer Collation als die referenzierte Spalte | `varchar(20)` → `varchar(10)`, `int` → `bigint` |
| SQL Server: ON DELETE/UPDATE CASCADE oder SET NULL auf die eigene Tabelle oder als Zyklus bzw. zweiter Weg zu einer Tabelle | Selbstbezug mit ON DELETE CASCADE |
| SQL Server: Default `TRUE` oder `FALSE` (statt `1` bzw. `0`) | |
| Index kann etwas nicht, was die Methode nicht kennt: UNIQUE, mehrere Elemente, INCLUDE, DESC | UNIQUE bei gin, zwei Spalten bei hash |
| Index-Option unbekannt, außerhalb ihres Bereichs oder nicht in der Form `name = Wert` | `fillfactor = 5`, `lists` bei hnsw |
| pgvector: Spaltentyp passt nicht zur Methode, fehlende oder zu große Dimension, fehlende oder unpassende Operator-Klasse | hnsw über `vector` ohne Dimension, `vector_l1_ops` bei ivfflat |

| Warnung | Beispiel |
|---|---|
| unbekannter Typ (eigener Typ oder Erweiterung?) | `isbn`, `geometry(Point, 4326)`, `public.mood` |
| Name braucht in SQL Anführungszeichen (Großbuchstaben, Sonderzeichen, reserviertes Wort); japanische Namen und Umlaute in Kleinbuchstaben brauchen keine (`顧客`, `größe`), bei H2 und Oracle nur `ß` und große Umlaute | `Mail Address`, `order`, `ステータス・区分` |
| Name länger als 63 Byte (PostgreSQL kürzt ihn), auch bei Constraints | |
| MySQL und MariaDB: Fremdschlüssel heißt wie ein Index seiner Tabelle; ohne passenden Index legt die Datenbank einen mit seinem Namen an, der dann doppelt ist | Fremdschlüssel und Index `by_customer` |
| Tabelle ohne Schema heißt wie eine im üblichen Schema, und das Diagramm hat kein [Standardschema](#standardschema): im aktuellen Schema der Verbindung kann es dieselbe sein | `kunde` neben `public.kunde` |
| H2: Fremdschlüssel aus einer Tabelle mit Schema auf eine ohne, und das Diagramm hat kein [Standardschema](#standardschema): H2 sucht die Tabelle in `public` | `sales.rechnung` → `kunde` |
| PostgreSQL: Policy ohne Bedingung; Policies ohne eingeschaltete Row-Level Security; Row-Level Security ohne erlaubende Policy | |
| Element wird beim Export übersprungen | Index ohne Spalten, View ohne Abfrage, leerer Check-Constraint |
| Fremdschlüsselspalte passt im Typ nicht zur referenzierten Spalte | `text` → `bigint` |
| Die Datenbank kennt etwas nicht, der Export lässt es weg | Schema, Index-Methode `gin`, Index-Optionen oder DEFERRABLE in einem SQLite-Modell, Index über `lower(email)` bei MariaDB oder H2, ON UPDATE bei Oracle |
| Oracle: Default `''` (Oracle speichert ihn als NULL) | |
| SQL Server: Unique-Constraint oder Unique-Index (ohne WHERE) über Spalten, die NULL sein dürfen: SQL Server lässt nur ein NULL zu | `email nvarchar(200)` mit UNIQUE |
| SQL Server: Typ erst ab einer neueren Version | `json` und `vector` erst ab SQL Server 2025 |

Bekannte Typen (PostgreSQL) schließen die gängigen Schreibweisen ein: `int`, `int8`, `character varying(20)`,
`timestamp(3) with time zone`, `double precision`, `interval day to second`, Arrays wie `text[]` oder `bigint ARRAY`,
dazu die Typen von pgvector (`vector(n)`, `halfvec(n)`, `sparsevec(n)`) und `citext`, `hstore` und `ltree`.
Views prüft ERMaster2 nur auf Namen; ihre Spalten werden aus der Abfrage ermittelt.

Wo die Funde erscheinen:

- im Panel der betroffenen Tabelle oder Beziehung (mehr als zwei sind in einer Zeile mit ihrer Anzahl zusammengefasst, ein
  Klick klappt sie auf); das Eingabefeld mit dem Fehler hat einen roten Rahmen,
- als Zahl in der Statusleiste; ein Klick darauf öffnet die Übersicht mit den Hinweisen,
- in der Übersicht (nichts ausgewählt) unter **Hinweise**, zusammen mit den [Fremdschlüsseln ohne Index](#hinweis-fremdschlüssel-ohne-index)
  (je Art die ersten 100, Fehler zuerst);
  ein Klick zeigt die Stelle, klappt die Spalte auf und setzt den Cursor in das Feld,
- in der Nachfrage beim Speichern und Exportieren und im Fenster des SQL-Exports.

## Tabellen und Spalten

Das Werkzeug **Tabelle** legt per Klick auf die Zeichenfläche eine Tabelle `table1`, `table2` … mit einem
Primärschlüssel `id` an (PostgreSQL: `bigint`, Identity; MySQL: `bigint`, `AUTO_INCREMENT`; SQLite: `INTEGER`).

Im Panel einer Tabelle:

- **Name, Schema, Kommentar, Farbe.** Ein leeres Schema bedeutet das [Standardschema](#standardschema)
  des Diagramms, das das Feld in grauer Schrift nennt. SQLite hat kein Schema, dafür die Häkchen
  **STRICT** und **WITHOUT ROWID** (siehe [Datenbank](#datenbank)).
- **Kategorien:** Häkchen für jede Kategorie, zu der die Tabelle gehört (nur sichtbar, wenn es Kategorien gibt).
- **Spalten:** je Zeile **PK**, **Name**, **Typ** (wie in der Datenbank geschrieben, z. B. `varchar(128)`, `bigint[]`, `jsonb`),
  **NN** (NOT NULL) und **U** (UNIQUE). Primärschlüsselspalten erscheinen goldbraun, Fremdschlüsselspalten blaugrün.
  **+ Spalte** fügt nach der aufgeklappten Spalte eine neue ein und setzt den Cursor in ihr Namensfeld. Ihr Typ ist zunächst ein Texttyp der Datenbank, zum Beispiel `text` (PostgreSQL) oder `varchar2(255)` (Oracle).
- **Vorgegebene Namen** wie `table1`, `view2`, `column3` oder `Kategorie 1` sind beim Hineinklicken (und nach **+ Spalte**)
  ganz markiert: Tippen ersetzt sie. Bei eigenen Namen setzt ein Klick wie gewohnt nur den Cursor.
- **Typen:** **▾** rechts im Feld **Typ** oder **↓** zeigt alle Typen nach Namen sortiert: die eingebauten der Datenbank und die im
  Diagramm schon verwendeten samt Länge wie `varchar(128)`. Bei einem leeren Feld öffnet sich die Liste von selbst.
  Beim Tippen bleiben die passenden Typen übrig; vorne passende Namen stehen vor Namen, die den Text nur enthalten (`tz` findet
  `timestamptz`). Markiert ist der wahrscheinlichste, am liebsten einer, den das Diagramm schon verwendet. **↑/↓** wählen,
  **Enter** oder **Tab** übernehmen, ein **Klick** übernimmt ebenfalls, **Esc** schließt die Liste. Eigene Typen lassen
  sich weiterhin frei eintippen.

![Typvervollständigung](images/type-completion.png)

![Alle Typen](images/type-list.png)

- **Spaltendetails:** Ein Klick auf eine Zeile klappt sie auf:
  - **Default** als Wert (wird als Literal geschrieben, z. B. `medium` → `'medium'`) oder mit Häkchen **SQL** als
    Ausdruck (z. B. `now()`, `'{}'::jsonb`).
  - **Identity** (PostgreSQL, H2, Oracle): `ALWAYS` oder `BY DEFAULT`. Nur bei `smallint`, `integer` und `bigint` (auch `int`, `int8` …) wählbar,
    bei H2 auch `tinyint`, bei Oracle bei `number` und `float` (eine Spalte je Tabelle); nicht bei Arrays und nicht bei `serial`-Typen, die schon selbst zählen. Wird der Typ einer Identity-Spalte später
    geändert, bleibt die Identity stehen und die Prüfung meldet einen Fehler; die Auswahl lässt sich dann auf **keine** setzen.
  - **Autoincrement** (SQLite): `AUTOINCREMENT` beim einzigen `INTEGER`-Primärschlüssel. (MySQL, MariaDB): `AUTO_INCREMENT` bei
    einer Ganzzahlspalte je Tabelle, die erste Spalte eines Schlüssels oder Index sein muss. (SQL Server): `IDENTITY` bei
    Ganzzahlen und `decimal`/`numeric` ohne Nachkommastellen, eine Spalte je Tabelle, nicht zusammen mit einem Default.
  - **Kommentar**
  - Mit den Symbolen **↑**, **↓** und **✕** in der eigenen Zeile direkt unter der Spalte wird sie verschoben oder gelöscht.

![Index im Panel bearbeiten](images/index-editor.png)

- Indizes und Constraints haben einen eigenen Abschnitt mit ihrer Anzahl, sobald es welche gibt; die Knöpfe zum Anlegen der
  übrigen stehen in einer gemeinsamen Zeile darunter.
- **Indizes (+ Index):** Name, UNIQUE, Methode (btree, hash, gin, gist, brin, spgist; mit
  [pgvector](#vektoren-pgvector) auch hnsw und ivfflat), Elemente als Spalte oder
  Ausdruck (z. B. `lower(name)`) mit Operator-Klasse und DESC, **INCLUDE**-Spalten, **WHERE** für partielle Indizes,
  **NULLS NOT DISTINCT**, **Optionen (WITH)** wie `fillfactor = 90` und Kommentar. Was die gewählte Methode nicht kann
  (UNIQUE bei gin, mehrere Elemente bei hash, eine unbekannte Option …), meldet die [Prüfung](#prüfung-der-eingaben)
  direkt unter dem Index. Bei SQLite: Name, UNIQUE, Elemente mit DESC, WHERE und Kommentar. Bei MySQL:
  Name, UNIQUE, Methode (btree, fulltext, spatial), Elemente mit DESC und Kommentar.
- **Unique-Constraints (+ Unique):** über mehrere Spalten, optional benannt; bei PostgreSQL auch NULLS NOT DISTINCT
  und DEFERRABLE.
- **Check-Constraints (+ Check):** Bedingung als SQL, z. B. `price >= 0`.
- **Policies (+ Policy)** und Row-Level Security (PostgreSQL): siehe [Row-Level Security](#row-level-security-postgresql).
- **Freitext-Constraints (+ Freitext):** beliebiger Constraint-Text, z. B. `EXCLUDE USING gist (…)`.
- **Tabellenoptionen** (PostgreSQL): Text nach der schließenden Klammer von `CREATE TABLE`, z. B. `WITH (fillfactor = 90)`.

### Row-Level Security (PostgreSQL)

![Eine Policy im Panel, daneben die Tabelle mit dem Kennzeichen RLS](images/row-security.png)

Mit Row-Level Security sieht und ändert eine Rolle nur die Zeilen, die eine Policy ihr erlaubt.

- **+ Policy** legt eine Policy an; die erste schaltet die Row-Level Security der Tabelle ein. Eine solche Tabelle trägt rechts im Titel das
  Kennzeichen **RLS**.
- **Row-Level Security eingeschaltet** (`ENABLE`): Ohne diesen Schalter wirken Policies nicht. Eingeschaltet, aber ohne Policy ist die Tabelle für alle
  gesperrt, für die Row-Level Security gilt. **Auch für den Eigentümer** (`FORCE`): sonst sieht der Eigentümer der Tabelle alles. Superuser und
  Rollen mit `BYPASSRLS` sehen immer alles.
- Eine Policy hat einen **Namen**, einen **Befehl** (`ALL`, `SELECT`, `INSERT`, `UPDATE`, `DELETE`), **Rollen** (mit Komma getrennt; leer = alle),
  **USING** (welche vorhandenen Zeilen) und **WITH CHECK** (welche neuen oder geänderten Zeilen; leer = wie USING) und einen Kommentar. Das Panel
  zeigt nur die Bedingungen, die der Befehl kennt.
- Eine Zeile ist erlaubt, wenn **eine** der normalen Policies zutrifft. **Einschränkende** (`RESTRICTIVE`) müssen zusätzlich **alle** zutreffen; allein
  erlauben sie nichts.
- Die Rollen legt der Export nicht an. Wer sie im Skript haben will, schreibt sie als [eigenes SQL](#eigenes-sql), ebenso Funktionen, die eine
  Bedingung aufruft. Die Policies stehen ganz am Ende des Skripts und dürfen deshalb alles verwenden, was vorher entsteht.
- **Views** lesen mit den Rechten ihres Eigentümers und umgehen so die Policies der Tabellen, wenn diese für ihn nicht gelten. Der Schalter
  **Mit den Rechten des Aufrufers lesen** (`security_invoker`, ab PostgreSQL 15) im Panel der View verhindert das.
- Die [Prüfung](#prüfung-der-eingaben) meldet doppelte Namen, Bedingungen, die der Befehl nicht kennt, Policies ohne Bedingung, Policies ohne eingeschaltete
  Row-Level Security und Tabellen, bei denen keine Policy etwas erlaubt. Die Bedingungen selbst prüft erst die Datenbank.

### Vektoren (pgvector)

![HNSW-Index mit Operator-Klasse und Optionen](images/pgvector-index.png)

Für Ähnlichkeitssuche mit Embeddings kennt ERMaster2 die PostgreSQL-Erweiterung
[pgvector](https://github.com/pgvector/pgvector):

- **Typen:** `vector(n)` (bis 16000 Dimensionen), `halfvec(n)` (halbe Genauigkeit, bis 16000), `sparsevec(n)` (dünn
  besetzt) und dazu `bit(n)` für binäre Vektoren. Die Typvervollständigung schlägt sie vor, auch als Array (`vector(3)[]`).
- **Indizes:** Methode **hnsw** oder **ivfflat**, genau eine Spalte (oder ein Ausdruck wie `embedding::halfvec(1536)`),
  dazu die **Operator-Klasse** für das Abstandsmaß: `vector_l2_ops` (euklidisch), `vector_ip_ops` (Skalarprodukt),
  `vector_cosine_ops` (Kosinus), `vector_l1_ops`, entsprechend `halfvec_…` und `sparsevec_…`, für `bit` `bit_hamming_ops`
  und `bit_jaccard_ops`. Beim Tippen ins Feld **Op.-Klasse** erscheinen die Klassen, die zur Methode und zum Typ der
  Spalte passen. hnsw braucht immer eine Operator-Klasse, ivfflat nimmt ohne Angabe `vector_l2_ops`.
- **Optionen (WITH):** hnsw `m` (2–100) und `ef_construction` (4–1000), ivfflat `lists` (1–32768), z. B.
  `m = 16, ef_construction = 64`.
- **Grenzen**, die die Prüfung meldet: die Spalte braucht eine Dimension (`vector(1536)`, nicht `vector`); hnsw und ivfflat
  indizieren `vector` bis 2000, `halfvec` bis 4000 und `bit` bis 64000 Dimensionen; ivfflat kann kein `sparsevec`;
  UNIQUE, DESC, INCLUDE und mehrere Elemente gibt es bei beiden nicht. Nicht geprüft wird, dass `ef_construction`
  mindestens doppelt so groß wie `m` sein muss.
- **Export:** Verwendet das Modell pgvector, beginnt das Skript mit `CREATE EXTENSION IF NOT EXISTS vector;` (Option
  **Erweiterungen anlegen**). Die Erweiterung muss auf dem Server installiert sein, z. B. mit dem Docker-Image
  `pgvector/pgvector`.

  ![SQL-Export mit pgvector](images/sql-export-pgvector.png)
- **Import** aus der Datenbank und aus `pg_dump`-Skripten übernimmt Vektor-Spalten, hnsw-/ivfflat-Indizes mit
  Operator-Klasse und Optionen; `public.vector(3)` aus `pg_dump` wird zu `vector(3)`.

### Tabellen aus einer Tabellenkalkulation

**Bearbeiten → Tabellen aus Tabellenkalkulation einfügen…** legt Tabellen und Spalten aus Zellen an, die in Excel oder
LibreOffice kopiert wurden, z. B. aus einem Datenkatalog. Eine Zeile beschreibt eine Spalte.

![Tabellen aus einer Tabellenkalkulation](images/tsv-insert.png)

- **Einfügen:** Zellen kopieren, Dialog öffnen, mit Strg+V ins Textfeld einfügen. Enthält die Zwischenablage beim Öffnen
  schon kopierte Zellen, stehen sie bereits im Feld. Zellgrenzen (Tabulatoren) erscheinen als `→`.
  Ohne Kopfzeile gilt eine Zeile ohne Zellgrenzen als Tabellenname; enthält sie Leer- oder Sonderzeichen (ein Link, ein Satz), wird sie übersprungen.
- **Kopfzeile:** Benennt die erste Zeile mindestens zwei Felder, gilt sie als Kopfzeile; die Reihenfolge ist dann
  beliebig, unbekannte Spalten werden ignoriert. Erkannt werden (deutsch oder englisch, Groß-/Kleinschreibung egal):
  **Tabelle**, **Schema**, **Spalte** (auch *Name*, *Feld*), **Logischer Name**, **Typ** (*Datentyp*), **Länge**,
  **Nachkommastellen**, **NN** (*NOT NULL*, *Pflicht*) oder **Nullable**, **PK** (*Primärschlüssel*), **Unique**,
  **Default** (*Standardwert*) und **Kommentar** (*Beschreibung*). Ohne Kopfzeile gilt die Reihenfolge Tabelle,
  Spalte, Typ, NOT NULL, Primärschlüssel, Default, Kommentar. Auch die japanischen Überschriften einer テーブル定義書
  werden erkannt, z. B. テーブル名, カラム名 (*物理名*, *列名*, *項目名*), 論理名, データ型, 桁数, 必須, 主キー, デフォルト
  (*初期値*) und 備考.
- **Tabellenname:** Eine leere Tabellenzelle bedeutet „dieselbe Tabelle wie in der Zeile darüber“. Zeilen vor dem ersten
  Tabellennamen gehen in die Tabelle im Feld **Tabelle für Zeilen ohne Tabellenname**; ist beim Öffnen genau eine
  Tabelle ausgewählt, steht sie dort schon. So lassen sich auch nur Spalten in eine vorhandene Tabelle einfügen.
  `schema.tabelle` ist bei Datenbanken mit Schemas erlaubt; ohne Schema gilt das [Standardschema](#standardschema).
- **Werte:** Länge und Nachkommastellen werden an den Typ gehängt (`varchar` + `200` → `varchar(200)`). Ja/Nein-Felder
  verstehen `x`, `ja`, `yes`, `1`, `✓`, `○` bzw. leer, `nein`, `no`, `0`, `×`. Ein Default in `'…'` oder als Wort wird ein Wert,
  Zahlen, Funktionsaufrufe, `true`/`false` und `CURRENT_…` ein Ausdruck. Logischer Name und Kommentar ergeben zusammen
  den Kommentar.
- **Vorschau:** Unter dem Textfeld steht, welche Felder erkannt wurden, welche Tabellen neu angelegt und welche um
  Spalten ergänzt werden. Zeilen mit Problemen (keine Tabelle, kein Spaltenname, Spalte gibt es schon, unklarer
  Ja/Nein-Wert, View als Ziel) sind mit Zeilennummer markiert. **Vorhandene Spalten bleiben unverändert.**
- **Einfügen** legt alles in einem Schritt an (Strg+Z nimmt ihn zurück). Neue Tabellen erscheinen unter dem Diagramm,
  neue Spalten am Ende ihrer Tabelle; die betroffenen Tabellen sind danach ausgewählt.

### Hinweis: Fremdschlüssel ohne Index

![Hinweis auf einen Fremdschlüssel ohne Index](images/fk-index-hint.png)

PostgreSQL und SQLite legen für Fremdschlüsselspalten keinen Index an (MySQL schon, dort gibt es diesen Hinweis nicht). Ohne Index durchsucht jedes Löschen oder Ändern eines
Schlüssels in der Elterntabelle die ganze Kindtabelle, und Joins über den Fremdschlüssel werden langsam. ERMaster2
weist darauf hin:

- im Panel der Kindtabelle und der Beziehung, z. B. „orders(customer_id) → customer: kein Index auf den
  Fremdschlüsselspalten“,
- in der Übersicht (nichts ausgewählt) unter **Hinweise** mit den betroffenen Fremdschlüsseln (höchstens 100); ein Klick auf einen
  Hinweis zeigt die Tabelle.

**Index anlegen** legt einen B-Tree-Index `<tabelle>_<spalten>_idx` über die Fremdschlüsselspalten an und klappt ihn im
Panel auf; **Alle Indizes anlegen** in der Übersicht erledigt das für alle Hinweise in einem Schritt (rückgängig mit Strg+Z).

Als Index zählt, was mit genau den Fremdschlüsselspalten beginnt (Reihenfolge egal): der Primärschlüssel, ein
Unique-Constraint, eine UNIQUE-Spalte oder ein Index mit Methode btree (oder hash bei einer Spalte). Partielle Indizes
(**WHERE**) und Ausdrücke zählen nicht.

## Views

Das Werkzeug **View** legt per Klick eine leere View `view1`, `view2` … an. Views erscheinen wie Tabellen,
aber mit grünblauem Kopf und dem Vermerk „view“. Tabellen und Views teilen sich die Namen, wie in PostgreSQL.

![View im Panel](images/view.png)

Im Panel einer View:

- **Name, Schema, Kommentar, Farbe, Kategorien** wie bei Tabellen.
- **Materialisiert:** erzeugt `CREATE MATERIALIZED VIEW`. Das Ergebnis wird gespeichert und mit
  `REFRESH MATERIALIZED VIEW` aktualisiert.
- **Mit den Rechten des Aufrufers lesen** (PostgreSQL ab 15): erzeugt `WITH (security_invoker = true)`, siehe [Row-Level Security](#row-level-security-postgresql).
- **Abfrage (SQL nach AS):** die Abfrage der View, z. B. `SELECT … FROM … WHERE …`. Ein abschließendes Semikolon ist erlaubt.
- **Spalten:** werden **automatisch aus der Abfrage ermittelt** und beim Tippen laufend aktualisiert, ebenso wenn
  sich eine gelesene Tabelle ändert:
  - **Namen** wie in PostgreSQL: Alias (`AS …`), sonst Spaltenname, bei Funktionen deren Name (`count`), sonst `?column?`.
  - **Typen** aus den Tabellen und Views des Diagramms, die die Abfrage liest (`FROM`, `JOIN`, Unterabfragen, `WITH`);
    `*` und `t.*` werden aufgelöst. Bei PostgreSQL auch aus Funktionen, die das [eigene SQL](#eigenes-sql) des Modells anlegt und die eine Tabelle, `TABLE (…)` oder
    einen einfachen Typ zurückgeben (`FROM offene_tickets('neu') t`). Spaltenaliasse (`FROM t AS x(a, b)`) benennen die Spalten um. Bei Casts (`::date`), `count`, Texten und Zahlen ergibt sich der Typ ebenfalls.
    Wo er sich nicht ergibt (z. B. `sum(…)`, `CASE`), bleibt das Typ-Feld frei zum Eintragen.
  - **Kommentare** trägst du je Spalte ein; sie bleiben über den Spaltennamen erhalten, auch wenn du die Abfrage änderst.
  - Darunter stehen Hinweise als Warnung, z. B. auf Tabellen, die nicht im Diagramm sind, Funktionen mit unbekanntem Ergebnis oder doppelte Spaltennamen.
  - Lässt sich die Abfrage nicht auswerten (Syntaxfehler, `*` auf eine unbekannte Tabelle), bleiben die Spalten
    unverändert und lassen sich von Hand pflegen (**+ Spalte**).
  - Im SQL-Export erzeugen nur die Spaltenkommentare eigene Anweisungen (`COMMENT ON COLUMN`).
- Views können **nicht an Beziehungen** teilnehmen, weil es auf Views keine Fremdschlüssel gibt. Die Beziehungswerkzeuge
  lehnen sie mit einer Meldung ab. Notiz-Verbindungen und Kategorien funktionieren wie bei Tabellen.
- Beim Import aus `.erm` werden Views mit Name, Kommentar, Abfrage, Spalten und Position übernommen; die Spalten werden
  dabei gleich aus der Abfrage ermittelt.

## Beziehungen

Beziehungen sind Fremdschlüssel: Die **Kindtabelle** verweist auf die **Elterntabelle**. Dargestellt wird in
IE-Notation (Krähenfuß an der Kindseite).

**Verbinden mit der Maus** (gilt für alle Beziehungswerkzeuge und für **Notiz verbinden**): entweder erst die
Elterntabelle und dann die Kindtabelle **anklicken** – nach dem ersten Klick folgt eine Linie der Maus – oder von der
einen zur anderen **ziehen**. **Esc**, ein Werkzeugwechsel oder ein Klick ins Leere bricht ab. Ein zweiter Klick auf
dieselbe Tabelle legt keine Selbstbeziehung an; dafür gibt es das Werkzeug **Selbstbeziehung**.

### 1:N-Beziehung

Mit **1:N-Beziehung** Eltern- und Kindtabelle verbinden. Für jede Primärschlüsselspalte der Elterntabelle
entsteht in der Kindtabelle eine FK-Spalte `<eltern>_<spalte>` (z. B. `project_id`) direkt hinter deren
Primärschlüssel, NOT NULL und mit dem Basistyp (`bigserial` → `bigint`). Die Elterntabelle braucht einen Primärschlüssel.
Gibt es den Namen schon, etwa bei einer zweiten Beziehung zur selben Elterntabelle, wird die Rolle nummeriert:
`project2_id`, `project3_id` … (bei mehrspaltigem Schlüssel für alle Spalten der Beziehung dieselbe Nummer).

### Selbstbeziehung

Mit **Selbstbeziehung** auf eine Tabelle klicken. Die FK-Spalte heißt `parent_<spalte>`, darf NULL sein
und die Elternseite ist `0..1` (z. B. für Baumstrukturen). Weitere Selbstbeziehungen derselben Tabelle
bekommen `parent2_<spalte>`, `parent3_<spalte>` ….

![Zwei Selbstbeziehungen, eine davon vergrößert](images/self-relationship.png)

- Die Linie ist eine rechteckige Schleife, standardmäßig rechts unten an der Tabelle. Mehrere Selbstbeziehungen
  derselben Tabelle liegen ineinander, jede weitere etwas weiter außen; jede lässt sich einzeln anklicken.
- Eine ausgewählte Schleife hat einen Anfasser an ihrer äußeren Ecke. Ziehen macht die Schleife größer oder kleiner;
  zieht man die Ecke auf eine andere Seite der Tabelle (z. B. nach links oben), legt sich die Schleife um diese Ecke.
  Ein Doppelklick auf den Anfasser oder **Zurücksetzen** stellt die Standardschleife wieder her. Beim Verschieben der
  Tabelle wandert die Schleife mit.

### Beziehung über vorhandene Spalten

Für Fremdschlüssel auf Spalten, die es in der Kindtabelle schon gibt. Mit **Beziehung über Spalten** Eltern- und
Kindtabelle verbinden; danach öffnet sich ein Dialog:

![Spalten zuordnen](images/existing-columns-dialog.png)

- **Verweist auf:** Primärschlüssel, Unique-Constraint, eindeutige Spalte oder Unique-Index der Elterntabelle.
  Angeboten wird nur, was PostgreSQL als Ziel eines Fremdschlüssels akzeptiert (keine `DEFERRABLE`-Constraints,
  keine Indizes mit Ausdrücken oder WHERE).
- **Zuordnung:** Für jede referenzierte Spalte eine Spalte der Kindtabelle wählen. ERMaster2 schlägt passende
  Spalten vor (`<eltern>_<spalte>`, auch ohne Unterstrich wie `customerId`, sonst gleicher Name außerhalb des
  eigenen Primärschlüssels).
- **Prüfungen:** Unvollständige Zuordnungen, doppelt verwendete Spalten und schon vorhandene gleiche Beziehungen
  verhindern das Anlegen. Abweichende Typen werden nur als Hinweis gezeigt.
- **Kardinalität:** Eltern `1`, wenn alle FK-Spalten NOT NULL sind, sonst `0..1`; Kind `0..1`, wenn die FK-Spalten
  in der Kindtabelle eindeutig sind (z. B. 1:1 über den Primärschlüssel), sonst `0..n`.
- Solche Beziehungen legen **keine Spalten an** und lassen die Spalten beim Löschen stehen.

### N:M-Beziehung

Mit **N:M-Beziehung** die beiden Tabellen verbinden. Mittig dazwischen entsteht die Verbindungstabelle
`<a>_<b>` (z. B. `project_task`) mit je einer 1:N-Beziehung von beiden Tabellen.

![N:M mit Verbindungstabelle](images/many-to-many.png)

- Die FK-Spalten bilden zusammen den **Primärschlüssel** der Verbindungstabelle, jedes Paar kommt also nur einmal vor.
- Beide Fremdschlüssel haben **ON DELETE CASCADE**: Wird eine Zeile auf einer Seite gelöscht, verschwinden ihre Zuordnungen.
- Auch eine Tabelle mit sich selbst ist möglich (z. B. `person_person` mit `person_id` und `person2_id`).
- Beide Tabellen brauchen einen Primärschlüssel. Strg+Z nimmt alles in einem Schritt zurück.

### Beziehung bearbeiten

![Ausgewählte Beziehung mit rechtwinkliger Linie](images/orthogonal.png)

- Eine ausgewählte Beziehung hebt die beteiligten Spalten hervor: referenzierte gelb, FK-Spalten blaugrün.
- **Constraint-Name** (leer: von der Datenbank vergeben), **ON UPDATE**, **ON DELETE**, Kardinalität **Eltern** und **Kind**.
- **FK-Spalten mit der Beziehung löschen:** bestimmt, ob beim Löschen der Beziehung auch ihre FK-Spalten entfernt
  werden. Bei 1:N-, Selbst- und N:M-Beziehungen ist das Häkchen gesetzt, bei Beziehungen über vorhandene Spalten nicht.
- **Linienführung:** Kleine Kreise auf den Segmentmitten ziehen einen neuen Knickpunkt heraus; Knickpunkte lassen sich
  verschieben, ein Doppelklick entfernt sie. **Rechtwinklig** begradigt die Linie, wie sie gezogen ist: Jedes Stück
  wird waagerecht oder senkrecht, je nachdem, wozu es näher liegt, und die Knickpunkte rücken nur bis zum nächsten
  rechten Winkel. Eine Linie lässt sich also grob rechtwinklig ziehen und dann mit **Rechtwinklig** sauber ausrichten.
  Ohne Knickpunkte berechnet **Rechtwinklig** eine Führung aus der Lage der Tabellen (gerade oder mit zwei Knicken).
  **Zurücksetzen** stellt die gerade Verbindung wieder her.

## Notizen

- Das Werkzeug **Notiz** legt per Klick eine Notiz an. Text, Farbe und Kategorien stehen im Panel;
  die Größe lässt sich am Anfasser unten rechts ändern. Zu lange Zeilen bricht die Notiz an Leerzeichen um; ein Wort,
  das nicht in eine Zeile passt, und Text ohne Leerzeichen (Japanisch, Chinesisch) auch zwischen den Zeichen.
  Schließende Satzzeichen wie „、“ und „。“ stehen dabei nie am Zeilenanfang.
- **Notiz verbinden:** eine Notiz mit einer Tabelle oder anderen Notiz verbinden (anklicken oder ziehen, in beliebiger Richtung).
  Es entsteht eine gestrichelte Linie. Tabelle zu Tabelle, ein Element mit sich selbst und doppelte Verbindungen
  werden abgelehnt. Die Linie lässt sich anklicken und mit **Entf** oder **Verbindung löschen** entfernen;
  sie verschwindet auch, wenn eines ihrer Enden gelöscht wird. Notiz-Verbindungen haben keine Wirkung auf das SQL.

![Notiz mit Verbindung zu einer Tabelle](images/note-connection.png)

## Kategorien

Kategorien sind benannte Teilansichten des Diagramms, z. B. für fachliche Bereiche.

![Kategorie in der Gesamtansicht](images/category-all.png)

- **Anlegen:** Mit dem Werkzeug **Kategorie** einen Rahmen ziehen. Es entsteht „Kategorie 1“ mit allen Tabellen und
  Notizen, die vollständig im Rahmen liegen. Die Fläche der Kategorie passt sich danach ihrem Inhalt an.
- **Auswählen und Verschieben:** im Reiter „Alle“ über die Titelleiste der Kategorie (der farbige Balken mit dem Namen
  und den Griffpunkten ⠿) oder ihren Rand; dort wird der Mauszeiger zum Verschiebe-Kreuz. Ziehen verschiebt die
  Kategorie mitsamt ihrem Inhalt. Die freie Fläche innerhalb der Kategorie bleibt für die Rahmenauswahl.
- **Zugehörigkeit ändern:** Im Panel einer Tabelle oder Notiz die Häkchen unter **Kategorien** setzen,
  oder im Panel der Kategorie mit **✕** ein Element entfernen. Ein Element kann zu mehreren Kategorien gehören.
- **Panel der Kategorie:** Name, Farbe, Mitgliederliste. **Bereich an Inhalt anpassen** gibt es bei Kategorien mit fester
  Fläche (z. B. aus importierten `.erm`-Dateien). **Kategorie löschen** entfernt nur die Kategorie, ihr Inhalt bleibt.

![Reiter einer Kategorie](images/category-tab.png)

- **Reiter:** Unter der Zeichenfläche stehen „Alle“ und ein Reiter je Kategorie mit Farbe und Anzahl der Elemente.
  Ein Kategorie-Reiter zeigt nur deren Tabellen und Notizen. Ist dort nichts ausgewählt, zeigt das Panel die Kategorie.
  Liegt der Inhalt des Reiters beim Wechsel nicht vollständig im sichtbaren Ausschnitt, springt die Ansicht an seinen
  Anfang (oben links).
- **Arbeiten im Reiter:** Was im Reiter einer Kategorie angelegt, eingefügt oder dupliziert wird (auch die
  Verbindungstabelle einer N:M-Beziehung), gehört automatisch zu dieser Kategorie.
- Beziehungen zu Tabellen außerhalb der Kategorie werden im Reiter nicht gezeichnet; die FK-Spalten bleiben aber blaugrün markiert.

## Export

Vor jedem Export muss das Modell **gespeichert** sein: Bei ungespeicherten Änderungen (außer an den Optionen des SQL-Exports) fragt ERMaster2
**Speichern und exportieren** oder **Abbrechen**. Hat das Modell Fehler, fragt ERMaster2 einmal nach: beim Speichern
(**Trotzdem speichern**) oder, wenn das Modell schon gespeichert ist (z. B. eine gerade geöffnete Datei),
mit **Trotzdem exportieren**.

### SQL

**Datei → Exportieren → SQL (PostgreSQL)…**, **SQL (MySQL)…**, **SQL (MariaDB)…**, **SQL (SQLite)…**, **SQL (H2)…**, **SQL (Oracle)…** bzw. **SQL (SQL Server)…** (Strg+Umschalt+E) öffnet ein Fenster mit Optionen links und
einer Live-Vorschau rechts. Die Optionen hängen von der Datenbank ab und gehören zum Modell.

![SQL-Export mit Vorschau](images/sql-export.png)

| Option (PostgreSQL) | Wirkung |
|---|---|
| Tabellen vorher löschen | `DROP VIEW` / `DROP MATERIALIZED VIEW` / `DROP TABLE IF EXISTS … CASCADE` vor dem Anlegen |
| Erweiterungen anlegen | `CREATE EXTENSION IF NOT EXISTS …` am Anfang; nur angeboten, wenn das Modell [Erweiterungen](#erweiterungen-postgresql) braucht |
| Schemas anlegen | `CREATE SCHEMA IF NOT EXISTS` für alle verwendeten Schemas außer `public` |
| Fremdschlüssel | `ALTER TABLE … ADD FOREIGN KEY` |
| Indizes | `CREATE INDEX` |
| Kommentare | `COMMENT ON` für Tabellen, Views, Spalten und Indizes |
| Eigenes SQL | die Blöcke mit [eigenem SQL](#eigenes-sql); nur angeboten, wenn das Modell welche hat |
| serial als IDENTITY | `bigserial` wird zu `bigint GENERATED BY DEFAULT AS IDENTITY` |

- Die Reihenfolge im Skript ist: Erweiterungen, Schemas, Tabellen, Indizes, Fremdschlüssel, Views, Kommentare, Row-Level Security. [Eigenes SQL](#eigenes-sql) steht
  vor den Tabellen, vor den Views und am Ende. Views stehen in der Reihenfolge
  des Diagramms, damit eine View auf eine vorher angelegte View zugreifen kann. Views ohne Abfrage werden mit einem
  Kommentar im Skript übersprungen. Indizes stehen vor den Fremdschlüsseln,
  weil ein Fremdschlüssel auf einen Unique-Index verweisen kann. Wer die Option **Indizes** abschaltet, muss solche Indizes
  selbst vorher anlegen.
- **Speichern…** schreibt das Skript in eine Datei, **In die Zwischenablage kopieren** kopiert es.
- Das Fenster bleibt beim Weiterarbeiten offen und zeigt links alle Fehler und Warnungen; ein Klick schließt das Fenster
  und zeigt die Stelle. Solange das Modell **ungespeicherte Änderungen** hat, sind **Speichern…** und
  **In die Zwischenablage kopieren** gesperrt; **Modell speichern** holt das Speichern nach (mit Nachfrage bei Fehlern).

![SQL-Export mit Fehler](images/sql-export-errors.png)
- Die gewählten Optionen stehen in der `.erm2`-Datei: Wer sie öffnet, bekommt dasselbe SQL, auch im
  [Web-Editor](#web-editor) und über eine KI. Ein neues Modell beginnt mit den Standardwerten. Eine geänderte Option ist
  eine Änderung am Modell, die sich rückgängig machen lässt und gespeichert werden will; exportieren können Sie trotzdem sofort.

**SQLite:**

![SQL-Export für SQLite](images/sql-export-sqlite.png)

| Option (SQLite) | Wirkung |
|---|---|
| Tabellen vorher löschen | `DROP VIEW` / `DROP TABLE IF EXISTS` vor dem Anlegen, Kindtabellen vor ihren Elterntabellen |
| Fremdschlüssel | `FOREIGN KEY … REFERENCES …` innerhalb von `CREATE TABLE` (SQLite kann sie nicht nachträglich anlegen) |
| Indizes | `CREATE INDEX` |
| Kommentare | `--`-Kommentare: in `CREATE TABLE` hinter der Spalte (SQLite speichert sie mit), vor Views und Indizes |

- Mit Fremdschlüsseln beginnt das Skript mit `PRAGMA foreign_keys = ON;`: SQLite prüft Fremdschlüssel nur, wenn das
  für die jeweilige Verbindung eingeschaltet ist.
- Die Tabellen dürfen in beliebiger Reihenfolge stehen, weil SQLite Verweise erst beim Schreiben von Daten prüft.
- Ausdrücke als Default stehen in Klammern (`DEFAULT (CURRENT_TIMESTAMP)`), wie SQLite es verlangt.

**MySQL:**

![SQL-Export für MySQL](images/sql-export-mysql.png)

| Option (MySQL) | Wirkung |
|---|---|
| Tabellen vorher löschen | `DROP VIEW IF EXISTS` / `DROP TABLE IF EXISTS`, eingerahmt von `SET FOREIGN_KEY_CHECKS = 0/1` |
| Fremdschlüssel | `ALTER TABLE … ADD FOREIGN KEY` (MySQL legt dazu selbst einen Index an, falls keiner passt) |
| Indizes | `CREATE INDEX`, `CREATE FULLTEXT INDEX`, `CREATE SPATIAL INDEX` |
| Kommentare | `COMMENT '…'` an Spalten, Tabellen (`COMMENT = '…'`) und Indizes; Views haben in MySQL keine Kommentare |

- Die Reihenfolge ist wie bei PostgreSQL: Tabellen, Indizes, Fremdschlüssel, Views.
- Ein Default-Wert wird zum Literal (`DEFAULT 'neu'`); bei `text`, `blob` und `json` steht er in Klammern
  (`DEFAULT ('neu')`), weil MySQL dort nur Ausdrücke erlaubt. Ausdrücke wie `CURRENT_TIMESTAMP` bei `datetime` oder
  Zahlen bleiben, wie sie sind; andere Ausdrücke kommen in Klammern.
- Backslashes in Texten werden verdoppelt (`'C:\\daten'`), denn MySQL liest `\` in Strings als Escape-Zeichen.

**MariaDB:** Optionen und Aufbau wie bei MySQL. Defaults stehen auch bei `text` und `json` ohne Klammern; Indizes über
Ausdrücke fehlen (MariaDB kennt sie nicht).

**H2:**

![SQL-Export für H2](images/sql-export-h2.png)

| Option (H2) | Wirkung |
|---|---|
| Tabellen vorher löschen | `DROP VIEW` / `DROP TABLE IF EXISTS … CASCADE` vor dem Anlegen |
| Schemas anlegen | `CREATE SCHEMA IF NOT EXISTS` für alle verwendeten Schemas außer `PUBLIC`, ganz am Anfang |
| Fremdschlüssel | `ALTER TABLE … ADD FOREIGN KEY` (H2 legt dazu selbst einen Index an) |
| Indizes | `CREATE INDEX`, `CREATE HASH INDEX`, `CREATE SPATIAL INDEX`, `CREATE UNIQUE NULLS NOT DISTINCT INDEX` |
| Kommentare | `COMMENT ON` für Tabellen, Views, Spalten und Indizes |

- Die Schemas stehen vor dem Löschen, weil H2 `DROP … IF EXISTS` in einem fehlenden Schema ablehnt. Sonst ist die
  Reihenfolge wie bei PostgreSQL: Tabellen, Indizes, Fremdschlüssel, Views, Kommentare.
- Das Skript läuft z. B. mit `RUNSCRIPT FROM 'modell.sql'` oder in der H2-Konsole.

**Oracle:**

![SQL-Export für Oracle](images/sql-export-oracle.png)

| Option (Oracle) | Wirkung |
|---|---|
| Tabellen vorher löschen | `DROP VIEW` / `DROP MATERIALIZED VIEW IF EXISTS`, `DROP TABLE IF EXISTS … CASCADE CONSTRAINTS PURGE` vor dem Anlegen |
| Fremdschlüssel | `ALTER TABLE … ADD FOREIGN KEY` (Oracle legt dazu keinen Index an) |
| Indizes | `CREATE INDEX`, `CREATE UNIQUE INDEX`, `CREATE BITMAP INDEX`; der Index steht im Schema seiner Tabelle |
| Kommentare | `COMMENT ON` für Tabellen, Views, materialisierte Views und Spalten; Kommentare an Indizes als `--`-Zeile |

- Die Reihenfolge ist wie bei PostgreSQL: Tabellen, Indizes, Fremdschlüssel, Views, Kommentare. Schemas legt der Export
  nicht an (in Oracle sind es Benutzer); ein Kommentar am Anfang nennt sie.
- Jede Anweisung endet mit `;`. Das Skript läuft in SQL*Plus oder SQLcl (`@modell.sql`) oder im SQL Developer als
  Skript. In SQL*Plus vorher `SET DEFINE OFF`, wenn Texte ein `&` enthalten, und `SET SQLBLANKLINES ON`, wenn Kommentare
  Leerzeilen enthalten.

**SQL Server:**

![SQL-Export für SQL Server](images/sql-export-sqlserver.png)

| Option (SQL Server) | Wirkung |
|---|---|
| Tabellen vorher löschen | entfernt zuerst die Fremdschlüssel, die auf die Tabellen zeigen (über `sys.foreign_keys`), dann `DROP VIEW IF EXISTS` und `DROP TABLE IF EXISTS` |
| Schemas anlegen | `IF SCHEMA_ID(N'…') IS NULL EXEC(N'CREATE SCHEMA …')`, außer für `dbo` |
| Fremdschlüssel | `ALTER TABLE … ADD FOREIGN KEY` |
| Indizes | `CREATE [UNIQUE] [CLUSTERED] INDEX … INCLUDE (…) WHERE … WITH (…)` |
| Kommentare | `sp_addextendedproperty` mit `MS_Description` für Tabellen, Views, Spalten und Indizes |

- Das Skript beginnt mit `SET ANSI_NULLS ON` und `SET QUOTED_IDENTIFIER ON`, damit Namen in doppelten
  Anführungszeichen gelten. Jede View steht in einem eigenen Stapel zwischen `GO`-Zeilen (SQL Server verlangt
  `CREATE VIEW` am Anfang eines Stapels). Die Reihenfolge ist sonst wie bei PostgreSQL: Tabellen, Indizes,
  Fremdschlüssel, Views, Kommentare.
- Das Skript läuft z. B. mit `sqlcmd -i modell.sql`, im SQL Server Management Studio oder in Azure Data Studio.

### Bilder

**Datei → Exportieren → Bild (PNG)…** oder **Bild (SVG)…** speichert das Diagramm als Bild. Exportiert wird, was der aktive
Reiter zeigt: das ganze Diagramm oder eine Kategorie. PNG wird in doppelter Auflösung erzeugt. Bilder sind immer
hell, auch wenn die App dunkel dargestellt wird, damit sie in Dokumentationen einheitlich aussehen.

## Web-Editor

Der Web-Editor öffnet `.erm2`-Dateien, ERMaster-Dateien (`.erm`) und SQL-Skripte im Browser, ohne Installation, zum Ansehen und Bearbeiten wie in der App.
Er ist eine **Beta**: benutzbar, aber jünger als die App und mit weniger Funktionen. Was nicht funktioniert, melde bitte als
[Issue](https://github.com/retsb/ermaster2/issues), und behalte von wichtigen Modellen eine Kopie.
Eine Datei, die du öffnest oder auf die Seite ziehst, bleibt auf deinem Rechner; sie wird nicht hochgeladen. Das gilt auch für eingefügtes SQL.

**Demo:** <https://retsb.github.io/ermaster2/viewer/?file=shop.erm2> zeigt das Beispielmodell `samples/shop.erm2`.

![Web-Editor](images/web-viewer.png)

- **Menü:** **Datei**, **Bearbeiten**, **Ansicht**, **Einstellungen** und **Hilfe** wie in der App. Rechts daneben steht der Name des Modells, mit * bei
  ungespeicherten Änderungen.
- **Öffnen:** **Datei → Öffnen…** oder die Datei auf die Seite ziehen. Mit `?file=<Adresse>` in der Adresse der
  Seite wird eine Datei gleich beim Laden geöffnet, z. B. eine, die neben der Seite auf demselben Server liegt. Bei einer SQL-Datei macht `&database=<Datenbank>`
  (`postgresql`, `sqlite`, `mysql`, `mariadb`, `h2`, `oracle` oder `sqlserver`) das Modell ohne Frage nach der Datenbank.
- **SQL einfügen:** **Datei → SQL einfügen…** macht aus eingefügten `CREATE TABLE`-Anweisungen ein neues Modell und ordnet die Tabellen an. Die Datenbank wird am SQL erkannt
  und lässt sich ändern. Eine `.sql`- oder `.ddl`-Datei öffnest du mit **Datei → Öffnen…** oder ziehst sie auf die Seite. Ist der Dialog offen, kommt ihr Inhalt
  ins Textfeld; weitere Dateien werden angehängt, wenn du sie nacheinander dorthin ziehst. Gelesen wird dasselbe wie beim
  [Import in der App](#import-aus-einer-sql-datei); was nicht übernommen wurde, zeigt ein Klick auf **… Import-Hinweise** in der Statuszeile. Views, deren Skript keine
  Spalten nennt, haben im Browser keine; die App ergänzt sie beim Öffnen des Modells. Auch die [Website](https://retsb.github.io/ermaster2/de/#sql) hat ein Textfeld dafür: Sie gibt das SQL innerhalb des Browsers an den Web-Editor weiter, ohne es hochzuladen.
  Hast du kein Skript, findest du unter dem Textfeld für jede Datenbank eine Abfrage, deren Ergebnis du dort oder im Dialog einfügst; **Kein Skript zur Hand? …** im Dialog führt dorthin. Von einem langen Skript zeigt der Dialog nur den Anfang; ein Dump mit vielen Daten
  braucht einige Sekunden.

  ![SQL einfügen](images/sql-paste.png)
- **Speichern:** In Chromium-Browsern (Chrome, Edge …) schreibt **Datei → Speichern** in die geöffnete Datei; beim ersten Mal fragt der Browser um Erlaubnis. Hat ein anderes
  Programm die Datei inzwischen geändert, fragt die Seite vor dem Überschreiben. Firefox und Safari lassen Seiten nicht in Dateien schreiben: Dort landet das Modell bei
  jedem Speichern als neue Datei in den Downloads. Ein Modell, das über einen Link geöffnet wurde, bekommt beim ersten Speichern einen Platz auf deinem Rechner.
- **Ungespeicherte Änderungen:** Bevor ein anderes Modell an die Stelle des offenen tritt, fragt die Seite wie die App. Beim Schließen der Seite fragt der Browser selbst.
- **ERMaster-Dateien (`.erm`)** liest er wie die App; gespeichert wird als `.erm2`. Was beim Lesen weggelassen oder umgedeutet wurde, zeigt ein Klick auf **… Import-Hinweise** in der
  Statuszeile. Die Spalten von Views bleiben, wie sie in der Datei stehen; nur die App leitet sie aus der Abfrage ab.
- **Ansehen und Bearbeiten:** Palette, Zeichenfläche, Eigenschaften, Suche und [Tastenkürzel](#tastenkürzel) wie in der App; Strg+N, Strg+T und Strg+W behält
  der Browser. Fragt er bei **Bearbeiten → Einfügen**, ob die Seite die Zwischenablage lesen darf, geht es mit **Strg+V** ohne Frage.
- **Andere Fassungen:** [Mit älterer Fassung vergleichen](#mit-älterer-fassung-vergleichen), Änderungen verfolgen und das Migrationsskript wie in der App; das Skript landet in den
  Downloads. Solange verfolgte Änderungen verloren gingen, fragt der Browser auch beim Schließen der Seite.
- **[Für andere Datenbank speichern](#für-andere-datenbank-speichern):** wie in der App. In Firefox und Safari landet das neue Modell in den Downloads.
- **Datei → Exportieren:** **Bild (PNG)…**, **Bild (SVG)…** und **SQL…** (mit Vorschau und [Optionen](#sql)) wie in der App; die Dateien landen in den Downloads. Die Bilder sind immer hell.
- **Einstellungen:** Einrasten, Eigenschaften in Dialogen, Sprache und Darstellung; auch die Breiten der Seitenleisten merkt sich der Browser. Ohne eigene Wahl gelten Sprache
  und Darstellung des Browsers.
- **Nur in der App:** Import aus Datenbanken, die KI-Schnittstelle und das Beobachten der geöffneten Datei.
- **Japanische Texte:** Ist die Oberfläche japanisch, enthält das Modell oder die ältere Fassung im Vergleich japanische Namen oder Kommentare oder tippst du welche, lädt die Seite einmalig die Schrift
  Noto Sans JP nach (etwa 2,7 MB, die Zeichen von JIS X 0208). Seltene Kanji außerhalb davon erscheinen als Kästchen.
- **Voraussetzung:** ein aktueller Browser mit WebAssembly (inkl. Garbage Collection) und WebGL2; automatisch getestet mit Chromium, Firefox und WebKit (der Technik von Safari). Ohne WebGL2, etwa bei
  ausgeschalteter Hardwarebeschleunigung, sagt die Seite, was zu tun ist. Die Seite besteht nur aus
  statischen Dateien und lässt sich von jedem Webserver ausliefern; sie entsteht mit
  `./gradlew :web:wasmJsBrowserDistribution` in `web/build/dist/wasmJs/productionExecutable/` und liegt auch jedem
  CI-Lauf als Artefakt `ermaster2-viewer` bei.

## Tastenkürzel

| Taste | Wirkung |
|---|---|
| Strg+N, Strg+O | neu, öffnen |
| Strg+S, Strg+Umschalt+S | speichern, speichern unter |
| Strg+Z, Strg+Y | rückgängig, wiederholen |
| Strg+C, Strg+X, Strg+V, Strg+D | kopieren, ausschneiden, einfügen, duplizieren |
| Strg+A | alles auswählen (im Kategorie-Reiter: alles in der Kategorie) |
| Strg+F | suchen (Enter: nächster Treffer, Umschalt+Enter: vorheriger, Esc: schließen) |
| Entf | Auswahl löschen |
| Pfeiltasten (mit Umschalt) | Auswahl um 1 (10) Punkte verschieben |
| Esc | Werkzeug und Auswahl zurücksetzen |
| Strg+Umschalt+E | SQL-Export |
| Mausrad, Umschalt+Mausrad, Strg+Mausrad | verschieben, waagerecht verschieben, zoomen |
| Strg+0, Strg+1 | alles anzeigen, Originalgröße (100 %) |
| Strg++, Strg+- | vergrößern, verkleinern |
| Doppelklick, F2 | Namen des Elements (Doppelklick auch: der Spalte) im Diagramm ändern (Enter oder Esc: fertig) |
| Doppelklick, Enter | bei Eigenschaften in Dialogen: Eigenschaften öffnen (F2 ändert weiter den Namen) |

Werkzeuge, solange die Zeichenfläche den Tastaturfokus hat: nach dem Öffnen, einem Klick hinein oder der Wahl eines
Werkzeugs, Kategorie-Reiters oder Befehls mit der Maus. Aus dem Panel (Felder, Häkchen, Listen) führt **Esc** zurück:

| Taste | Werkzeug |
|---|---|
| V | Auswahl |
| T, W | Tabelle, View |
| R | 1:N-Beziehung |
| E | Beziehung über Spalten |
| M | N:M-Beziehung |
| S | Selbstbeziehung |
| N, C | Notiz, Notiz verbinden |
| K | Kategorie |
