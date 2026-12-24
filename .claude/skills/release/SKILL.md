---
name: release
description: Prepare a release of ERMaster2 (version, changelog section, merge into main, version tag, packages, draft release). Use when the user asks for a release or a new version.
---

# Release

Only when the user asks for it. `main` holds releases only; `develop` takes changes only through pull requests, also from
admins. 1.2.0 was made this way; correct these steps when a release shows that something is different.

0. Run the skill `security-check` on what changed since the last release. An open finding is decided by the user before going on.
1. Branch `release/<version>` from the current `develop` (such branches need no issue: the check `issue-links` exempts them).
   A release that closes a hole nobody knows of takes the fix along in this branch (one pull request, `Closes #<issue>`), so that
   little time passes between the first push and the packages (1.2.1).
2. Raise `version` in `gradle.properties` (the only place; `release.yml` refuses a tag that differs from it).
   In `CHANGELOG.md` turn `## [Unreleased]` into `## [<version>] – <date>`, with a new empty `## [Unreleased]` above it:
   the release notes are the section whose heading contains `[<version>]`, and a missing one shows only in the last job,
   after all tests and packages. Check that `README.md` still fits.
3. Run the full build. Check for names of the test corpus (CLAUDE.local.md) before every commit, push and tag.
   Commit as `Release <version>`, push, pull request into `develop`. Start the full run on the branch
   (`gh workflow run build.yml --ref release/<version>`), so that macOS and the older database versions fail before the tag, not after it.
4. After the user has merged it: merge `develop` into `main` (`git merge --no-ff`, message `Merge release <version> into main`)
   and push `main`. This also publishes the website: landing page (`site/`) and web viewer under `/viewer/` (`pages.yml`).
5. Tag that merge commit on `main` as `v<version>` and push the tag. `release.yml` runs all tests on every system and
   database, builds the packages and creates a draft release (notes from `CHANGELOG.md` plus `.github/release-footer.md`,
   `SHA256SUMS.txt`).
6. Watch the run. When only macOS got no runner: `gh run rerun <id> --failed`, if need be several times (for 1.2.0 macOS
   took four attempts; the finished jobs stay). When the last job fails while uploading (HTTP 408), run it again the same way: it
   makes a new draft, and the incomplete one stays. The complete one has 7 files, all `uploaded`
   (`gh api repos/retsb/ermaster2/releases`). After asking the user, delete the other one by its id before anything is published:
   `gh api -X DELETE repos/retsb/ermaster2/releases/<id>`, never `gh release delete <tag>`, since both have the same tag.
7. Check the draft (notes, packages of all three systems, checksums) and give the user the link; publishing stays manual.
