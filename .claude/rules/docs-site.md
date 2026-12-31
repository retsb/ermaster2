---
paths:
  - "docs/**"
  - "site/**"
  - "README.md"
  - "core/edit/**/DatabaseConversion*.kt"
---

# Tutorial, conversion appendix and website

Like the user manual, these exist in German and English; keep both in step.

- The tutorial: `docs/tutorial-cli.md`/`docs/tutorial-cli.en.md` (`TutorialTest` in `cli` runs its commands, also those of
  the recorded AI session, and writes its images; the title image comes from `TutorialShotTest` in `app`) and its appendix `docs/conversion.md`/`docs/conversion.en.md` (what "save for another database"
  does per target database), which changes with `DatabaseConversion` and the dialect configurations.
- The **website** (`site/`, #94) also exists twice: `site/index.html` (English) and `site/de/index.html`; keep both in step, and their claims
  in step with the README. Look at it after `./gradlew :web:wasmJsBrowserDistribution` and `sh .github/assemble-site.sh` in `build/site/`.
  Guides on one topic each (#153) are pages of their own with the same header and footer: `site/open-erm-files/` and `site/de/erm-dateien-oeffnen/`
  (screenshot `erm-import.png` from `ReadmeShotTest`). A new one also goes into `sitemap.xml` and `GUIDES` in `SiteExamplesTest`.
  The text field for SQL (`#sql`, #244) and the schemas below it: `site/app.js` hands the text to the web editor, `assemble-site.sh` copies the scripts the pages link to from `corpus/public/`, `browserTest`
  goes the whole way. Numbers and "left out" follow `expected.txt`; the column on the export follows the database tests (`own SQL of imported scripts`, `known-differences-conversion.tsv`): check it when the
  importer or those change. `site/queries/<database>.sql` read a schema (`SchemaQuery` in the database tests; a change runs that database, `affected.sh`): what they leave out stands beside them in both pages, keep it true. The German page says "du".
  Its SQL examples are exports of the models in `site/examples/` (`SiteExamplesTest` in `cli` compares them); its clip comes from `AiClipTest` in `app` (`.claude/rules/app.md`).
