# Contributing to ERMaster2

Thank you for your interest! ERMaster2 is a small project maintained in spare time, so answers can take a few days.
Everyone taking part is expected to follow the [code of conduct](CODE_OF_CONDUCT.md).

## Questions, bugs and ideas

- **Bugs and feature requests:** open an [issue](https://github.com/retsb/ermaster2/issues/new/choose) with one of
  the templates. Please write in English if you can; German is fine too.
- **Security problems:** please do not open a public issue; see [SECURITY.md](SECURITY.md).
- **Model files:** a small `.erm2`, `.erm` or SQL file that shows a problem helps a lot. Remove anything confidential
  first: table and column names, comments and view queries end up in the issue.

For larger changes, please open an issue first, so we can agree on the approach before you put work into it.

## Building and testing

Requirement: JDK 25; Gradle comes with the wrapper.

```bash
./gradlew build          # compile and run the tests, except those in database servers
./gradlew databaseTest   # those: PostgreSQL, MySQL, MariaDB, Oracle, SQL Server (needs Docker, several minutes)
./gradlew :app:run       # start the app
```

- `databaseTest` starts the newest version of each database in Docker (Testcontainers), every supported one with
  `-PdatabaseVersions=all`. You rarely need all: `sh .github/affected.sh` names the databases your change affects, and
  `./gradlew :dialect:oracle:databaseTest` runs one of them.
  SQLite runs in-process.
- Test coverage: `./gradlew coverageReport -Pcoverage` prints a table per module and writes an HTML report to
  `build/reports/kover/html`. The current numbers are in the summary of the newest
  [build of `develop`](https://github.com/retsb/ermaster2/actions/workflows/build.yml?query=branch%3Adevelop), the HTML report
  among its artifacts. The tests in database servers do not count, so the importers for servers look worse than they are.
- UI tests run headless and write screenshots to `app/build/test-output/`.
- Tests with real models use the test corpus in `corpus/` (see its `README.md`). `corpus/erm/` holds anonymized
  files of the old ERMaster and stays as it is; `corpus/showcase/` is maintained by hand: when the model gains a
  feature, add it there.

## Guidelines

- **Language:** code, comments, commit messages, tests and documentation are in English.
- **User interface texts** exist in German and English: every user-visible text is a key in the text catalog, one
  file per language in `core/model/src/commonMain/texts` (see the README there), used as `Txt.area.name` in the code.
  Tests check the German texts verbatim.
- **User interface:** look and behavior follow [docs/ux-guidelines.md](docs/ux-guidelines.md).
- **Manual:** a user-visible change also updates both manuals, `docs/manual.md` (German) and `docs/manual.en.md`
  (English). Screenshots come from UI tests: `manualShot("name")` writes the German and the English image to
  `app/build/test-output/`, from where they are copied to `docs/images/`.
- **Architecture:** see the module table in the [README](README.md#modules). The core modules have no UI; every
  diagram change in the app goes through `EditorState.edit`. Database knowledge that is data (types, reserved words,
  features) belongs in the database's configuration file (`core/dialect/src/commonMain/dialects/<id>.json`), not in
  code.
- **SQL features:** every new feature of a DDL generator is added to that dialect's database test, which runs the
  generated SQL in the real database and reads it back.
- **New database:** follow the checklist [docs/adding-a-database.md](docs/adding-a-database.md).
- **File formats:** `.erm` files are only read, never written. A model change is reflected in the `.erm2` format
  (`core/format`, `docs/format.md`, `docs/erm2.schema.json`).
- **Dependencies:** new libraries need a license compatible with Apache 2.0 and an entry in
  [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

## Issues, branches and commits

- Every change has an issue, also a small one: open it first. Branch `feature/<number>-<short-name>` from `develop`.
- Every commit message names its issue in the subject, e.g. `Add the minimap (#8)`, so that `git blame` leads from a line to the
  issue. The `commit-msg` hook in `.githooks/` checks this (merges, reverts, `fixup!`/`squash!` and `Release <version>`
  are exempt); `./gradlew build` activates it (`core.hooksPath`), `./gradlew installGitHooks` does only that.
- Your mail address in a commit is public for good. The hooks ask before one is used that is not a
  [noreply address of GitHub](https://github.com/settings/emails), and remember a yes for your clone (`ermaster2.allowedMail`).
- A check on every pull request makes sure of the same: the branch is named after an existing issue, the description
  says `Closes #<number>` (or `Part of #<number>`), and every commit names an issue.

## Code format

The Kotlin code follows ktlint (IntelliJ style, rules in [.editorconfig](.editorconfig)); other text files only need
a final newline and no trailing whitespace. `./gradlew spotlessApply` formats everything, `./gradlew build` checks it.
IntelliJ IDEA and most editors read `.editorconfig` themselves. `git blame` skips the reformatting commits listed in
`.git-blame-ignore-revs` (GitHub by itself, locally once `./gradlew build` has set `blame.ignoreRevsFile`).

## Pull requests

- Keep a pull request focused on one topic, with tests for the change.
- `./gradlew build` passes locally. The CI runs it on Linux for every pull request, with the affected databases, and on
  Windows where that matters; everything on all systems runs weekly and before a release.
- Add a line to the unreleased section of [CHANGELOG.md](CHANGELOG.md) for user-visible changes.

## License

By contributing, you agree that your contribution is licensed under the [Apache License 2.0](LICENSE), like the rest
of the project.
