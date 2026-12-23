---
name: run-app
description: Start, operate and screenshot the ERMaster2 desktop app on a virtual X screen (Xvfb :99) without disturbing the developer's desktop. Use when asked to run or try the app, to check a UI change in the real app rather than only in UI tests, to reproduce a UI bug, or to take screenshots of the running app.
---

# Run ERMaster2 on a virtual screen

Use the helper next to this file (`.claude/skills/run-app/app.sh`, run from the repository root):

```bash
.claude/skills/run-app/app.sh start [model.erm2|model.erm] [--wm]   # Xvfb :99, app via ./gradlew :app:run, waits for the window
.claude/skills/run-app/app.sh shot <scratchpad>/screen.png          # then look at it with the Read tool
.claude/skills/run-app/app.sh do mousemove 400 300 click 1          # any xdotool arguments
.claude/skills/run-app/app.sh do key ctrl+s
.claude/skills/run-app/app.sh clip                                  # clipboard content (e.g. after copying SQL)
.claude/skills/run-app/app.sh stop                                  # always, when done
```

- Logs and PIDs are in `${TMPDIR:-/tmp}/ermaster2-run-app/`; the app log is `app.log`.
- Without a window manager the window sits at (48, 48) and has no focus: click into it before sending keys.
- Prefer shortcuts to arrow keys in menus; menus and dialogs open as separate windows (`xdotool search --name …`).
- For stacking or focus problems (dialogs behind the main window) start with `--wm` (Cinnamon's `muffin`) and
  inspect `xprop -root _NET_CLIENT_LIST_STACKING` and `xprop -id <window> WM_TRANSIENT_FOR`.
- Native file dialogs (GTK) are hard to drive with xdotool: pass the model file to `start` instead of opening it
  through the dialog, and type a full path plus Enter where a dialog cannot be avoided.
- Screenshots of the running app are for checking; images for the manual come from UI tests (`manualShot`, see
  CLAUDE.md), not from here.
- Stop only what the helper started (`stop`); do not kill other Java processes or the user's X server.

Other ways to look at the UI: UI tests write screenshots to `app/build/test-output/` (headless, faster, reproducible);
the web viewer is described in `.claude/rules/web.md`.
