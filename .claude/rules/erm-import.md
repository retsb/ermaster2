---
paths:
  - "core/erm-import/**"
---

# `.erm` import

- `.erm` is only read, never written; the importer reads direct child elements only.
- Format knowledge: `docs/analysis.md` section 4; original code in `legacy/svn/` (local only; reload with
  `wget -r -l inf -np -nH --cut-dirs=3 -R "index.html*" -e robots=off https://svn.code.sf.net/p/ermaster/svn/org.insightech.er/`
  in `legacy/svn/`). Reference only: no code is taken over.
- GUI reference of the old ERMaster: `docs/gui-concept.md` and the screenshots in `ER Master_files/` (local only).
- Multiplatform: the importer is in `commonMain` and reads `XmlElement`, filled by the JDK (`ErmFiles.kt`, also files and streams) or by the browser's
  `DOMParser` (`XmlElement.wasmJs.kt`). The tests run on the JVM only: after a change of the Wasm part open `.erm` files in the web viewer.
- `src/jvmTestFixtures` holds the parser for the reference DDL and `TestCorpus` (the models of `corpus/`); expected
  differences of the reference tests are in `corpus/known-differences-*.tsv`.
