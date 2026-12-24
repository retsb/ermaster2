---
name: new-issue
description: Create an issue for ERMaster2 or change its type, status or priority in the GitHub project. Use when a bug or feature is to be recorded ("Issue anlegen", "als Bug aufnehmen") or a project field has to be set.
---

# Issues and the GitHub project

The rules (every issue has a priority and an issue type, a Task is always a sub-issue) are in CLAUDE.md.

- GitHub project: https://github.com/users/retsb/projects/2 (views "Board" and "Backlog", fields Status Todo/In Progress/Done
  and Priority Very high/High/Normal/Low/Very low; README/short description via GraphQL `updateProjectV2`, status and priority via
  `updateProjectV2ItemFieldValue`). Work items are repository issues (since 2026-12-18, the former drafts converted; finished
  ones closed as completed); new items are created as issues and added to the project (`addProjectV2ItemById`).

Steps for a new issue:

1. Check the text for names of the test corpus (CLAUDE.local.md) in a command of its own, before the `gh` call.
2. `gh issue create --title … --body-file …`, in English; its node id: `gh issue view <n> --json id -q .id`.
3. Type: `updateIssueIssueType(input:{issueId, issueTypeId})`. A Task also needs `addSubIssue`.
4. Project: `addProjectV2ItemById(input:{projectId, contentId})` returns the item id; then status (Todo) and priority (Normal
   unless the user says otherwise) with `updateProjectV2ItemFieldValue(input:{projectId, itemId, fieldId, value:{singleSelectOptionId}})`.

Ids (read 2026-12-24; if one is refused, query them again):

| What | Id |
|---|---|
| Project | `PVT_kwHOC51qmM4BwAY-` |
| Types | Task `IT_kwDOC51qmM4gnXOh`, Bug `IT_kwDOC51qmM4gnXOi`, Feature `IT_kwDOC51qmM4gnXOj` |
| Field Status `PVTSSF_lAHOC51qmM4BwAY-zht-aHw` | Todo `f75ad846`, In Progress `47fc9ee4`, Done `98236657` |
| Field Priority `PVTSSF_lAHOC51qmM4BwAY-zhuVH40` | Very high `4e58b83b`, High `43355419`, Normal `7a6a3ead`, Low `5c5aebc5`, Very low `aa90cab5` |
