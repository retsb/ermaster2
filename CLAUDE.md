# ERMaster2 – Hinweise für Claude

- Sprache in Doku, UI-Texten und Kommentaren: Deutsch. Code-Bezeichner: Englisch.
- Build/Test: `./gradlew build`; einzelnes Modul z. B. `./gradlew :core:erm-import:test`.
- `dialect/postgres` prüft die DDL per Testcontainers gegen PostgreSQL 18 und 19 (Docker nötig, sonst übersprungen);
  die erzeugten Skripte liegen danach in `dialect/postgres/build/test-output/sql/`.
- App: `./gradlew :app:run --args="<pfad.erm>"`.
- Tests finden die Testdaten über die System-Property `ermaster2.testdata` (→ `testdata/`). `testdata/`, `legacy/` und das alte
  Handbuch (`ER Master.html`, `ER Master_files/`) sind nur lokal und werden nie committet; Tests ohne Testdaten werden übersprungen.
- Ins Repository kommen nur neu erstellte Dateien.
- Das Modell (`core/model`) bleibt frei von UI- und Serialisierungsabhängigkeiten.
- `render` zeichnet ausschließlich auf `org.jetbrains.skia.Canvas`; Editor und Export nutzen denselben Code.
- Eigenes Format `.erm2` (`core/format`, JSON mit `format`/`version`); Modelländerungen brauchen dort eine Abbildung
  und bei inkompatiblen Änderungen eine höhere `FORMAT_VERSION` samt Migration.
- Alle Änderungen am Diagramm laufen in der App über `EditorState.edit` (Undo/Redo); die Bearbeitungslogik liegt
  UI-frei in `core/edit`. UI-Tests (`app`, Compose ui-test) laufen ohne Bildschirm.
- `.erm` wird nur gelesen, nie geschrieben. Der Importer liest nur direkte Kindelemente.
  Formatwissen: `docs/bestandsanalyse.md` Abschnitt 4; Originalcode in `legacy/svn/` (lokal,
  neu laden mit `wget -r -l inf -np -nH --cut-dirs=3 -R "index.html*" -e robots=off https://svn.code.sf.net/p/ermaster/svn/org.insightech.er/` in `legacy/svn/`).
- Pakete werden mit Temurin 25 gebaut (`javaHome` in `app/build.gradle.kts`), nicht mit dem lokalen JDK.
- Offen: ProGuard-Release-Build scheitert mit JDK 25 (JDK-Klassen nicht gefunden, vermutlich fehlende jmods, JEP 493).
