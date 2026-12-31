---
paths:
  - ".github/**"
---

# CI

`.github/workflows/build.yml` (#144) tests what a change probably affects, and everything only weekly and for a release
(decided 2026-12-22, builds had become too slow):

- **Pull request:** Linux with the web editor in three browsers (`browserTest`, #227), the affected databases (one job each, newest version), Windows only for `cli`, `mcp`, files,
  launchers and the build.
- **`develop`:** Linux and Windows, no databases.
- **Weekly** (Saturday), **by hand** (`gh workflow run build.yml --ref <branch>`) and **release:** Linux, Windows, macOS and every
  database in every version, without the build cache.
- **Test coverage** (#56): the job `coverage` on `develop`, weekly and in runs by hand writes a table per module into the summary of the
  run and offers the HTML report as the artifact `coverage-report`. No minimum, no badge (reasons in the issue). It does not run in
  pull requests: after adding generated code, run `./gradlew coverageReport -Pcoverage` locally, which fails until the filter in
  `build.gradle.kts` leaves it out.
- Documentation-only changes and pushes to `main` are skipped (the tag tests the release).
- The Gradle build cache comes from the `develop` builds; pull requests only read it.
- The database jobs save no Gradle cache; they read the one of the job `build` on Linux (`GRADLE_BUILD_ACTION_CACHE_KEY_JOB`, a variable of
  the Gradle action that is not documented; #174). It holds their libraries too, because `jvmTest` has the same classpath as
  `databaseTest`. The log of a job names the cache it found (`Cache hit for restore-key: gradle-home-v2|Linux-X64|build[…`;
  the line `Restored cache entry with key` names only the one it asked for). Therefore no other Linux job called `build` may save a cache:
  the one in `pages.yml` only reads.
  A pull request that changes a library still downloads it in every job; when Maven Central refuses ("429: Too Many Requests"),
  run it again with `gh run rerun <id> --failed`.
- `browserTest` installs the browsers and their system libraries itself (`--with-deps` when `CI` is set), only when its result is not in the build cache.
  They are downloaded in every such run (about 300 MB) and not cached; when that server or apt fails: `gh run rerun <id> --failed`.
  The runners have no graphics card: Firefox then has WebGL2 only in a window, hence `xvfb-run` and `ermaster2.firefoxWindow` (set when `CI` is `true`).
  Screenshots of failed tests: artifact `web-editor-screenshots`.
- Packages and the web editor's files are kept on `develop`, weekly and by hand, not in pull requests: Linux (`.deb`, `.rpm`),
  Windows (`.msi`, `.exe`) and macOS (`.dmg`, unsigned) as artifacts. `.github/check-packages.sh` then checks
  that they open `.erm2` files (#5); a change to packaging is tried on all systems with a run by hand on the branch.

The user works mostly on Linux, so faults on Windows show in CI first.

A macOS job that is cancelled after 15 minutes without a single step got no runner; that is no fault of the code, and
`--log-failed` prints nothing for it. Run it again with `gh run rerun <id> --failed`.
