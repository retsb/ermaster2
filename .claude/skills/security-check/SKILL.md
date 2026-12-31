---
name: security-check
description: Check the security of ERMaster2 (what changed since the last release, known vulnerabilities in the dependencies, the attack surfaces). Use before every release (step 0 of the skill release) and when the user asks for a security check ("Security prüfen", "Sicherheitslücke", "CVE").
---

# Security check

Before a release, look at what changed since the last tag; the whole project only when the user asks for it or the last full check
is long ago (the first one: 2026-12-24, #169). Accepted risks are in `docs/decisions.md` ("Security") and `SECURITY.md`: do not report them again.

**A hole in a released version stays private.** Nothing about it goes into an issue, a pull request, a commit message or a pushed branch (a
branch with the fix shows the hole) before the user decides. Tell the user at once: what an attacker needs, what happens, which versions. Fix it
locally, create a draft advisory after asking (`gh api -X POST repos/retsb/ermaster2/security-advisories`), push only right before the release,
publish the advisory after it. A hole that was never released is an ordinary bug.

## 1. Known vulnerabilities

- `python3 -I .claude/skills/security-check/dependencies.py`: every library the app and the command line ship, and the JDBC drivers they
  download, against osv.dev.
- `gh api repos/retsb/ermaster2/dependabot/alerts -q '.[]|select(.state=="open")|[.security_advisory.severity,.dependency.package.name,.security_advisory.summary]|@tsv'`,
  the same with `secret-scanning/alerts`.

## 2. What changed

`git diff $(git describe --tags --abbrev=0 origin/main)..HEAD --stat`, then read the changes that touch one of these:

| Surface | Must hold | Where |
|---|---|---|
| `.erm`, `.erm2`, SQL files | no DTDs or external entities; deep nesting and long input end in an error or in time that grows with the size | `ErmImporter`, `NativeFormat`, `DdlImporter`, `SqlTokens`, `SqlText`, `OwnSql…`; measure with 100 KB of one repeated piece, repeated groups in regular expressions are possessive (`(?:[^']\|'')*+`), otherwise long text ends in a StackOverflowError (#216) |
| Database files (SQLite, H2) | opened read-only, active content does not run, the file name adds no options to the URL | `JdbcDrivers`, `H2ActiveContentTest` |
| Database servers | nothing is written, no password stored or logged, the server gets no local files | the importers, `AppSettings` |
| Driver download | HTTPS, pinned SHA-256 checked before loading | `JdbcDrivers` |
| AI interface (MCP) | 127.0.0.1 only, token on every request; a new tool that takes a path goes through the checks for extension, links and overwriting | `McpServer`, `McpTools`, `FileHost` |
| Generated SQL | names and comments are always quoted or escaped, also in `--` comments (line breaks) | dialect generators, `Naming` |
| Web editor, website | texts of a model never become HTML or script; no new third-party requests | `web`, `site/app.js` |
| Workflows | least permissions; branch names, titles and descriptions only through `env`; new actions only from GitHub or Gradle | `.github/workflows` |
| Repository | no secrets or private data | `git log -p <tag>..HEAD` |

A new H2, SQLite or JDBC version can bring new functions that reach files or the network: read its release notes and extend
`H2ActiveContentTest`. A new way in (file format, server, tool, download) gets a row in the table.

## 3. Confirm and report

- Confirm a suspicion with a harmless file or test on this machine before calling it a finding; with the fix comes a regression test that fails
  without it. Experiments stay in the scratchpad.
- Report in German: what was checked, findings with severity (what an attacker needs, what happens), what was left out, and whether anything
  speaks against the release. "Nothing found" is a result; do not pad it.
