---
name: release
description: Prepare a release of ERMaster2 (changelog section, merge into main, version tag, packages, draft release). Use when the user asks for a release or a new version.
---

# Release

Only when the user asks for it. `main` holds releases only: a release merges `develop` into `main` and tags it there.
The version lives in `gradle.properties` only.

- Release: add the version's section to `CHANGELOG.md`, push tag `v<version>` → `.github/workflows/release.yml` runs all tests, builds the packages (when only macOS got no runner: `gh run rerun <id> --failed`) and
  creates a draft release (notes from `CHANGELOG.md` plus `.github/release-footer.md`, `SHA256SUMS.txt`); publishing stays manual.
