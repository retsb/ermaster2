# ERMaster2

Eigenständiger ER-Diagramm-Editor für Linux, Windows und macOS, inspiriert von
[ERMaster](https://ermaster.sourceforge.net/) (Eclipse-Plugin, Apache 2.0).
Neu geschrieben in Kotlin mit Compose Multiplatform Desktop.

**Stand:** Projektgerüst. `.erm`-Dateien öffnen (Tabellen und Notizen), Diagramm anzeigen
(verschieben, zoomen), Export als PNG, SVG und SQL (vorerst nur Tabellenrümpfe).

## Ziele Version 1

- Bestehende ERMaster-Dateien (`.erm`) laden (nur lesen)
- Modell bearbeiten, eigenes Dateiformat
- PostgreSQL auf aktuellem Stand (Identity, GIN/GiST/BRIN, partielle Indizes, …)
- Export: SQL (DDL) und Bild (PNG/SVG/PDF)

Details: [docs/bestandsanalyse.md](docs/bestandsanalyse.md), [docs/gui-konzept.md](docs/gui-konzept.md)

## Bauen und starten

Voraussetzung: JDK 25. Gradle kommt über den Wrapper mit.

```bash
./gradlew build                      # kompilieren + Tests
./gradlew :app:run                   # App starten
./gradlew :app:run --args="datei.erm"
./gradlew :app:packageDistributionForCurrentOS   # Installer (.deb/.rpm, .msi/.exe, .dmg)
```

Installer müssen auf dem jeweiligen Betriebssystem gebaut werden. Die CI (`.github/workflows/build.yml`)
erzeugt sie für Linux, Windows und macOS.

## Module

| Modul | Inhalt |
|---|---|
| `core/model` | Fachmodell (unveränderlich, ohne UI) |
| `core/edit` | Bearbeitungsschritte und Undo/Redo-Verlauf (ohne UI) |
| `core/erm-import` | Importer für ERMaster-Dateien |
| `core/format` | eigenes Dateiformat `.erm2` (JSON, versioniert) |
| `dialect/postgres` | PostgreSQL: Typen, DDL-Erzeugung, später Reverse Engineering |
| `render` | Diagramm zeichnen (Skia): Bildschirm und Export |
| `app` | Desktop-Oberfläche (Compose) |

Tests mit realen `.erm`-Dateien nutzen `testdata/`. Das Verzeichnis ist nicht versioniert und nur lokal vorhanden; fehlt es, werden diese Tests übersprungen.
