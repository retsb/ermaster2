# ERMaster2 – Hinweise für Claude

Eigenständiger, moderner Nachfolger des Eclipse-Plugins ERMaster (Kotlin + Compose Multiplatform Desktop).
**Aktueller Stand, Entscheidungen und Backlog: `docs/stand.md`** – dort zu Beginn einer Sitzung nachlesen
und nach größeren Schritten aktualisieren.

## Regeln

- Sprache in Doku, UI-Texten, Kommentaren und Commit-Nachrichten: Deutsch mit korrekten Umlauten. Code-Bezeichner: Englisch.
  Ausnahme: Texte für GitHub (Projekt-README, Short description) auf Englisch.
- Ins Repository kommen nur neu erstellte Dateien. `testdata/`, `legacy/` und das alte Handbuch
  (`ER Master.html`, `ER Master_files/`) sind nur lokal und werden nie committet.
- Committen und pushen nur auf Wunsch des Nutzers.
- Das alte ERMaster ist nur Vorlage, kein Code wird übernommen.
- `.erm` wird nur gelesen, nie geschrieben. Gespeichert wird im eigenen Format `.erm2`.

## Architektur

| Modul | Inhalt | Regel |
|---|---|---|
| `core/model` | unveränderliches Fachmodell, Bezüge nur über IDs | frei von UI und Serialisierung |
| `core/edit` | Bearbeitungsschritte als reine Funktionen, Undo-Verlauf (`History`) | ohne UI; Löschen räumt Abhängiges mit auf |
| `core/erm-import` | `.erm`-Importer; `testFixtures`: Parser für Referenz-DDL | liest nur direkte Kindelemente |
| `core/format` | `.erm2` (JSON mit `format`/`version`), eigene Transferklassen | jede Modelländerung hier abbilden; inkompatibel → `FORMAT_VERSION` erhöhen + Migration |
| `dialect/postgres` | DDL-Generator | jede neue SQL-Funktion in den Datenbanktest aufnehmen |
| `render` | Layout, Treffertests, Zeichnen auf `org.jetbrains.skia.Canvas` | Editor und Export nutzen denselben Code |
| `app` | Compose-Oberfläche; `EditorState` hält Verlauf, Auswahl, Werkzeug | jede Diagrammänderung über `EditorState.edit(mergeKey)` |

Formatwissen zu `.erm`: `docs/bestandsanalyse.md` Abschnitt 4; Originalcode in `legacy/svn/` (lokal, neu laden mit
`wget -r -l inf -np -nH --cut-dirs=3 -R "index.html*" -e robots=off https://svn.code.sf.net/p/ermaster/svn/org.insightech.er/` in `legacy/svn/`).
GUI-Vorlage: `docs/gui-konzept.md` und die Screenshots in `ER Master_files/`.

## Bauen und testen

- Alles: `./gradlew build`; ein Modul z. B. `./gradlew :core:erm-import:test`.
- App: `./gradlew :app:run --args="<pfad.erm oder .erm2>"`.
- Testdaten über die System-Property `ermaster2.testdata` (→ `testdata/`); ohne sie werden die Korpus-Tests übersprungen.
- `dialect/postgres` führt die DDL per Testcontainers in PostgreSQL 18 und 19 aus (Docker mit Linux-Containern nötig,
  sonst übersprungen). Erzeugte Skripte: `dialect/postgres/build/test-output/sql/`.
- Bilder zum Ansehen: `render/build/test-output/` (Exporte), `app/build/test-output/` (Bildschirmfotos aus UI-Tests).
- UI-Tests (`app`, Compose ui-test, `runComposeUiTest`/`runDesktopComposeUiTest` aus `androidx.compose.ui.test.v2`)
  laufen ohne Bildschirm. Knoten außerhalb des sichtbaren Bereichs vor dem Klick mit `performScrollTo()` holen.
- Echte App prüfen, ohne den Desktop des Nutzers zu stören: virtueller Bildschirm `Xvfb :99 -screen 0 1600x1000x24 &`,
  dann `DISPLAY=:99 ./gradlew :app:run --args=…`, bedienen mit `DISPLAY=:99 xdotool` (mousemove/click/key),
  Foto mit `DISPLAY=:99 import -window root <datei>`, Zwischenablage mit `xclip -o -selection clipboard`.
  Ohne Fenstermanager: Fenster liegt bei (48, 48), Tastenfokus vorher per Klick ins Fenster setzen;
  Menüs besser per Kürzel als per Pfeiltasten bedienen. Danach App und Xvfb beenden.

## Git, GitHub, Pakete

- Remote `origin` = `git@github.com:retsb/ermaster2.git`, Branch `main`. Das Repo nutzt **SHA-256-Objekt-IDs**.
- `gh` ist angemeldet (Rechte inkl. `project`). GitHub-Projekt: https://github.com/users/retsb/projects/2
  (privat, README/Short description per GraphQL `updateProjectV2`).
- CI (`.github/workflows/build.yml`): Build und Tests auf Linux, Windows, macOS; Pakete nur für Linux (`.deb`, `.rpm`)
  und Windows (`.msi`, `.exe`) als Artefakte. Ergebnis prüfen mit `gh run list` / `gh run view <id> --log-failed`.
- Pakete werden mit Temurin 25 gebaut (`javaHome` in `app/build.gradle.kts`), nicht mit dem lokalen GraalVM-JDK.
