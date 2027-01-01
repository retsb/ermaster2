---
name: finish-feature
description: Definition of done for ERMaster2. Use when a feature, fix or issue is about to be committed, pushed or turned into a pull request ("commit", "push", "PR", "fertig", "committen und pushen"), and before telling the user a change is finished. Walks through tests, texts, manuals, format, docs, changelog, issue and PR in the right order. Also use after the pull request is merged ("PR ist gemerged", "merged") for the follow-up (issue, branches, project, CI, clean-up).
---

# Finish a change in ERMaster2

Go through the steps in this order. Skip a step only when it clearly does not apply, and say which ones you skipped.
Commit and push only when the user asked for it (CLAUDE.md).

## 1. Code and tests

- The change has tests; a new SQL feature is in the dialect's database test (runs the DDL in the real database and
  reads it back), a new model-check rule also has a Docker-free unit test (`build` runs no containers).
- Format the code: `./gradlew spotlessApply` (ktlint, rules in `.editorconfig`; what it cannot fix, e.g. mixed
  `&&`/`||` without parentheses, fix by hand). `./gradlew build` fails otherwise, in CI too.
- Run the targeted tests first (table "Which tests for which change" in CLAUDE.md), then `./gradlew build` and
  the databases `sh .github/affected.sh` names (`./gradlew :dialect:<name>:databaseTest`; not part of `build`, #144).
  Report failures with their output; do not call the change done while anything is red.
- Every diagram change in the app goes through `EditorState.edit(mergeKey)`; no PostgreSQL hard-coded outside
  `dialect/postgres` and its configuration.

## 2. User-visible texts

- Every new visible text is a key in the text catalog, in every language file of `core/model/src/commonMain/texts`
  (rules in the README there), used as `Txt.area.name` with named arguments; status messages that should follow a
  language switch use `editor.say { Txt.… }`. Tests check the German text verbatim.
- Check `git diff` for string literals in UI code that do not come from `Txt`.
- UI behavior follows `docs/ux-guidelines.md`.

## 3. Manuals and screenshots (every user-visible change)

- `docs/manual.md` (German, original) and `docs/manual.en.md` (English, labels from `en.properties`) changed in
  step: same sections, same order.
- New or changed screens: a UI test takes them with `manualShot(name)`; copy `<name>.png` and `<name>-en.png` from
  `app/build/test-output/` to `docs/images/` and look at both images (opaque menus, nothing cut off).
- Saving for another database changed (`DatabaseConversion`, `types.portable`)? Also `docs/conversion.md` and
  `docs/conversion.en.md`.

## 4. Format, configuration, dependencies

- Model changed → `core/format` transfer classes, `docs/format.md`, `docs/erm2.schema.json`; incompatible →
  raise `FORMAT_VERSION` (no migration unless the user asks).
- New setting in a dialect JSON → `DialectConfig.kt` and `dialect.schema.json`.
- New library → license compatible with Apache 2.0 and an entry in `THIRD-PARTY-NOTICES.md`.
- New database → every box of `docs/adding-a-database.md`, and extend the checklist with what this one taught.

## 5. Project documents

- A project-wide decision or a lasting limitation → `docs/decisions.md` (with the date).
- Module responsibilities or build/test commands changed → CLAUDE.md (and the `.claude/rules/` file of the module).
- Issue text up to date: what was done, dated decisions, links to commits and the pull request. Open problems
  found on the way: weigh them as in step 8, a new issue is the last choice (with issue type and priority).

## 5a. Independent technical review (before the commit)

For every feature and bug fix (not for text-only or other trivial changes; say so when it is skipped): a fresh agent
(Agent tool, not a fork) checks the work without knowing how it came about.

- It gets the issue number, the base (`git diff develop`, plus untracked files) and the documents to read (CLAUDE.md,
  `docs/decisions.md`, the `.claude/rules/` of the modules). It does not get your conclusions, doubts or test results.
- It checks: is every point of the issue done, or left out with a stated reason; errors in the code (with concrete
  input → wrong result); missing tests; manuals, changelog and rules in step with the code.
- It only reads: no edits, no commits, nothing on GitHub, and no Gradle run while another one is going on.
- Verify each finding yourself (a test or a run) before acting on it. Fix the confirmed ones in the same pull request,
  and go through all of them with the user in the chat, also the rejected ones with the reason in a few words.
- After larger fixes, have the fixes reviewed once more, not everything.
- Do not wait idle: let the review (also the second round) run while the full build runs. If it leads to code changes,
  build again before the commit.

## 6. Changelog with the pull request number in the same commit

The entry needs the PR number, which exists only after the PR. Avoid the follow-up commit:

1. Predict the number (issues and PRs share the counter):
   `echo $(( $(gh api 'repos/retsb/ermaster2/issues?state=all&per_page=1&sort=created&direction=desc' -q '.[0].number') + 1 ))`
2. Add the entry to `## [Unreleased]` in `CHANGELOG.md` under Added/Changed/Fixed, in the style of the existing
   entries (user's view, menu paths in English), ending with `(#<issue>) (#<predicted pr>)`.
3. Commit, push, create the PR. If its number differs from the prediction, fix the entry in one more commit.

## 7. Commit, push, pull request

- Branch `feature/<issue>-<short-name>` from `develop`; commit messages in English, imperative, with `(#<issue>)`.
  Every change has an issue, also a small one: create it first (issue type, priority, project; a Task is a sub-issue).
  The `commit-msg` hook (`.githooks/`, activated by the build) refuses messages without `#<number>`; never work
  around it with `--no-verify`.
- Before every commit and push: no names of the test corpus anywhere (CLAUDE.local.md). A local hook in `.git/hooks`
  may check this too (the hooks in `.githooks/` run it first); never work around it.
- PR into `develop` with `Closes #<issue>` (or `Part of #<issue>`), body in English following
  `.github/pull_request_template.md` with the checklist ticked honestly. Change PRs with
  `gh api -X PATCH repos/retsb/ermaster2/pulls/<n>`, not `gh pr edit`.
- Right after creating the PR (and after every later push): check that it can be merged,
  `gh api repos/retsb/ermaster2/pulls/<n> -q .mergeable_state`. `dirty` means conflicts with `develop` (other work
  was merged meanwhile): GitHub then starts no CI at all and reports nothing. Merge `origin/develop` into the branch,
  resolve, run the tests of what both sides touched, push.
- The workflow "Pull request" checks branch name, `Closes`/`Part of` and every commit message; when it fails, fix
  the description (`gh api -X PATCH …`) or the commit messages before anything else.
- After pushing: `gh run list --branch <branch>` / `gh pr checks <n>`; report the CI result or that it still runs.
- Merging is the maintainer's step unless they ask for it.

## 8. Review: findings and follow-ups

At the end of every PR, collect explicitly, as a short review of the work:

- **Findings:** what went wrong, surprised or took longer than it should, and why (bugs found on the way, gaps in
  tests, tools or process).
- **Follow-ups:** future work that came up. The aim is to finish issues, not to turn three into six (2026-12-22).
  Weigh each finding, in this order:
  1. Small, or needed for the issue to be really solved: do it now, in the same pull request, also if unplanned.
  2. Nobody needs it at present: leave it out on purpose, but always raise it with the user; a lasting limitation goes
     into `docs/decisions.md`.
  3. Belongs to the issue but not in this pull request: first a sub-issue (Task) of it. If it looks too large for that,
     say so in its text; it can still become a Feature later.
  4. Only a need of its own: a new Feature or Bug, with priority Low if it can wait. Propose it to the user with the
     reason before creating it.

  Nothing stays only in the conversation, and closing the issue must not be held up by leftovers.
- **Lessons for how we work:** a lasting rule goes where it is read next time: this skill, CLAUDE.md, the
  `.claude/rules/` file of the module or `docs/decisions.md`.

Go through them with the user in the chat before the merge, each in a line or two with a proposed action (do it now, issue,
leave out), and let the user decide; the PR is only the record.

Write them into the PR body (section "Findings and follow-ups" of the template) with the issue links.

## 9. Report

Tell the user in German: what changed, which tests ran (with result), what was skipped and why, the PR link,
the findings and follow-ups of step 8, and what is still open.

## 10. After the merge

When the user says the pull request is merged:

- Check it: `gh pr view <n> --json state,mergedAt` is `MERGED`, and the issue closed by `Closes #…` is `CLOSED`.
- Update locally: `git checkout develop`, `git pull --ff-only`, `git branch -d feature/<issue>-<name>`,
  `git fetch --prune` (the remote branch is deleted on merging; delete it with `git push origin --delete …` if not).
- `Closes #…`: finish the issue text: the merge commit and date, the section on the progress becomes the result. What is
  left over is weighed as in step 8 (normally settled before the merge); a new issue only after asking the user, linked
  from the old one.
- `Part of #…`: the issue stays open and "In Progress". Enter the finished part with the merge commit and date, tick its
  boxes, and name the parts still open. When nothing is open any more, propose to close it.
- GitHub project: the item of a closed issue is on "Done" (GraphQL needs the `read:project` scope; if `gh` lacks it, ask
  the user to run `! gh auth refresh -h github.com -s read:project,project`).
- Page of the GitHub project (https://github.com/users/retsb/projects/2?pane=info): after a larger feature bring its README ("Done, in the next release", "Next topics"), the short
  description and the status update up to date (`gh project edit 2 --owner retsb --readme … --description …`, GraphQL `createProjectV2StatusUpdate`).
- CI: `gh run list --branch develop --limit 1`; report the result, or that it still runs.
- Clean up what this session started: probe containers (by name, never other containers), background tasks,
  files in the scratchpad. Container images the database tests use stay; mention their size if asked.
- Report in German: what is merged, the state of issue, project and CI, and what is still open.
