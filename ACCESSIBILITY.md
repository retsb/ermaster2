# Accessibility

ERMaster2 should be usable by as many people as possible. This file says honestly what works today, what does not,
and how to report barriers.

## What works

- **Appearance:** light and dark scheme ("Settings → Appearance"), by default following the operating system.
- **Language:** English, German and Japanese user interface ("Settings → Language").
- **Not color alone:** primary and foreign keys are marked by key symbols and `(NN)`/`(UNN)` as well as by color;
  hints in the panel carry ✖ or ⚠ besides their color.
- **Keyboard:** the menus and the common steps have shortcuts (undo/redo, copy/paste, duplicate, delete, select all,
  search, zoom, show everything, actual size, choosing a tool, moving the selection with the arrow keys); see the manual's
  [keyboard shortcuts](docs/manual.en.md#keyboard-shortcuts). Text fields in the properties panel are reached with Tab.
- **Zoom:** the diagram zooms with Ctrl+mouse wheel, Ctrl++ and Ctrl+-.
- **Supported environments:** Linux (x64), Windows (x64) and macOS (Apple silicon) desktop; the web editor (beta) in
  current browsers with WebGL2.

## Known limitations

- The diagram is drawn on a canvas. Screen readers cannot read tables, columns or relationships from it; the properties
  panel shows the details of the selected element as regular text and fields.
- Creating elements and drawing relationships needs a mouse or another pointing device.
- The size of text and controls cannot be set in the app; it follows the system's scaling. There is no high-contrast
  scheme of its own.
- The menu bar and the system dialogs (file chooser, color chooser) follow the operating system.
- The web editor (beta) draws its whole user interface, not only the diagram, on a canvas. Menus, buttons and fields are described to
  screen readers as well, but this has not been tried with one yet; the diagram is not described.

## Reporting barriers

Please open an [issue](https://github.com/retsb/ermaster2/issues/new/choose) and describe what you tried to do, what
stood in the way and which assistive technology you use, if any. Barriers are treated like bugs.
