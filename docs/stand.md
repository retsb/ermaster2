# Stand und Plan

Stand: 16.12.2026 (Commit `f778bf3`). Bitte nach größeren Schritten fortschreiben.

## 1. Entscheidungen

- Eigenständige Desktop-App für Linux und Windows; macOS wird gebaut und getestet, aber nicht paketiert.
- Technik: Kotlin 2.5, Compose Multiplatform 1.13 (Desktop), Gradle 9.9, JDK 25 (Pakete mit Temurin 25).
- Sauberer Neubau; ERMaster dient nur als Vorlage für Bedienung und Formatverständnis.
- `.erm` wird nur importiert. Eigenes, bewusst inkompatibles Format `.erm2`. Keine logischen Namen,
  sondern nur Name + Kommentar. Ein abweichender logischer Name landet beim Import im Kommentar.
- Datenbanken in dieser Reihenfolge: PostgreSQL, MySQL, Oracle, SQL Server, SQLite, H2. Nur aktuelle Versionen,
  mit modernen Funktionen. V1 nur PostgreSQL.
- V1-Umfang: Modell öffnen und bearbeiten, SQL und Bild exportieren.
- Bedienung nach ERMaster-Vorbild (Palette links, Zeichenfläche), aber Eigenschaftenbereich rechts statt modaler Dialoge.

## 2. Fertig

| Bereich | Inhalt |
|---|---|
| Import `.erm` | Tabellen, Spalten (Wörterbuch, Spaltengruppen, FK-Vererbung), Schlüssel, Indizes, Unique-Keys, Beziehungen inkl. Knick- und Andockpunkten, Notizen, Kategorien; Warnungen für Ignoriertes (Views, Sequenzen, Trigger …) |
| Darstellung | Tabellen wie ERMaster (PK rot, FK grün, Schlüsselsymbole, `(NN)`/`(UNN)`), IE-Notation, Selbstbeziehungen, Notizen, Kategorieflächen |
| Bearbeiten | Auswahl, Rahmenauswahl, Verschieben (Maus, Pfeiltasten), Zoom/Scroll, Werkzeuge Tabelle, Notiz, 1:N, Selbstbeziehung; Löschen; Undo/Redo mit Zusammenfassen von Tipp-Folgen; Kopieren/Ausschneiden/Einfügen/Duplizieren über die Systemzwischenablage (`.erm2`-JSON, neue IDs, doppelte Namen erhalten `_2` …); Farbe für Tabellen und Notizen (auch mehrere); Breite von Tabellen, Größe von Notizen per Anfasser; Knickpunkte aus der Segmentmitte ziehen, verschieben, per Doppelklick entfernen; Linie rechtwinklig oder zurücksetzen |
| Eigenschaftenbereich | Tabelle (Name, Schema, Kommentar, Spalten-Grid mit Details: Default als Wert/SQL, Identity, Kommentar, Reihenfolge), Indizes (Ausdrücke, Operator-Klassen, Methode, INCLUDE, WHERE, NULLS NOT DISTINCT), Unique-/Check-/Freitext-Constraints, Tabellenoptionen, Beziehung (Name, ON UPDATE/DELETE, Kardinalitäten), Notiz |
| Dateien | Neu, Öffnen (`.erm2`, `.erm`), Speichern, Speichern unter, Rückfrage bei ungespeicherten Änderungen |
| Export | PostgreSQL-DDL mit Optionsdialog (DROP vorab, Schemas, FKs, Indizes, Kommentare, serial → IDENTITY; Optionen werden benutzerweit gemerkt), Live-Vorschau mit Hervorhebung, Kopieren und Speichern (Strg+Umschalt+E); PNG, SVG |
| Qualität | 175 Tests: Import gegen 14 ERMaster-Referenz-SQLs, DDL gegen dieselben und ausgeführt in PostgreSQL 18/19, Format-Roundtrip aller Testmodelle, UI-Tests |
| Auslieferung | CI auf GitHub grün; `.deb`/`.rpm` (je ca. 57 MB) und Windows-Pakete als Artefakte |

## 3. Bekannte Abweichungen und Probleme

- `testdata/…/dim.sql` ist älter als `dim.erm` (Index ersetzt). Diese Abweichung ist in den Referenztests eingetragen.
- `issue3.erm` und `issue4.erm` (alte Versionen) enthalten einen kaputten Freitext-Constraint (`issue_type_id`).
  Der Datenbanktest erwartet hier genau diesen Fehler.
- macOS-Paket: jpackage verlangt eine Hauptversion ≥ 1, die App hat 0.1.0. Deshalb gibt es kein Mac-Paket in der CI.
- Der ProGuard-Release-Build scheitert mit JDK 25 (JDK-Klassen nicht gefunden, vermutlich JEP 493 ohne jmods).
- Es ist nicht belegt, dass die Testcontainers-Tests in der CI wirklich laufen: Das Protokoll zeigt sie nicht.
  Testergebnisse als Artefakt hochladen wäre eine Abhilfe.
- Die Schrift ist etwas breiter als bei ERMaster, daher werden einige Tabellen breiter als gespeichert.
- Tabellen lassen sich nicht schmaler als ihr Inhalt ziehen (kein Abschneiden von Spaltentexten).
- Eine einzeln kopierte Tabelle verliert ihre Fremdschlüssel-Eigenschaft (Beziehungen kommen nur mit, wenn beide
  Tabellen kopiert werden); eingefügte Tabellen gehören zu keiner Kategorie.
- Andockpunkte sind seit dieser Version Kommazahlen (für exakt rechtwinklige Linien); `.erm2` bleibt lesbar,
  weil ganze Zahlen als Kommazahl gelesen werden.

## 4. Backlog (Vorschlag zur Reihenfolge)

1. **Restliche Palettenwerkzeuge:** Beziehung über vorhandene Spalten, N:M (Zwischentabelle), Notiz verbinden,
   Kategorie und Kategorie-Tabs unter der Zeichenfläche, View.
2. **Komfort:** Typ-Autovervollständigung aus dem PostgreSQL-Katalog, Quick Add (TSV aus der Zwischenablage),
   Prüfhinweise (FK ohne Index, doppelte Namen, reservierte Wörter), Suche; SQL-Export nur für markierte Tabellen
   oder eine Kategorie.
3. **Darstellung:** Detailstufen, IDEF1X, Raster und Ausrichten, Hell/Dunkel.
4. **Auslieferung:** App-Icon, Dateizuordnung `.erm2`, Versionierung (1.0.0 auch für macOS), Testergebnisse in der CI,
   eventuell Releases mit Paketen.
5. **Weitere Datenbanken:** MySQL, dann Oracle, SQL Server, SQLite, H2 (eigenes `dialect`-Modul je Datenbank).
