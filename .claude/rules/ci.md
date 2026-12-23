---
paths:
  - ".github/**"
---

# CI

- CI (`.github/workflows/build.yml`, #144) tests what a change probably affects, and everything only weekly and for a release
  (decided 2026-12-22, builds had become too slow): **pull request** Linux, the affected databases (one job each, newest version), Windows only
  for `cli`, `mcp`, files, launchers and the build; **`develop`** Linux and Windows, no databases; **weekly** (Saturday), **by hand**
  (`gh workflow run build.yml --ref <branch>`) and **release** Linux, Windows, macOS and every database in every version, without the build cache.
  Documentation-only changes and pushes to `main` are skipped (the tag tests the release). The user works mostly on Linux, so faults on Windows show in CI first;
  the Gradle build cache comes from the `develop` builds (pull requests only read it); packages and the web viewer only after merging, not in pull requests;
  packages for Linux (`.deb`, `.rpm`),
  Windows (`.msi`, `.exe`) and macOS (`.dmg`, unsigned) as artifacts. The version lives in `gradle.properties` only;
  the Windows `upgradeUuid` in `app/build.gradle.kts` must never change. Check results with `gh run list` / `gh run view <id> --log-failed`.
