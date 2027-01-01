# User interface guidelines

Collected from the feedback on the app so far; confirmed by the maintainer on 2026-12-19.

These rules decide how a feature looks and behaves when nothing more specific is said. They complement
[gui-concept.md](gui-concept.md) (which ERMaster workflows are adopted) and [ACCESSIBILITY.md](../ACCESSIBILITY.md).
When a rule here and a concrete request differ, the request wins; then update this file.

## 1. The two goals

1. **Fast, pleasant, uncomplicated work without clutter.** This is what made ERMaster good. A feature that
   needs more clicks, more dialogs or more visible controls than necessary is not finished.
2. **Everything the concrete database can do.** ERMaster stopped at a common subset. ERMaster2 offers the
   features of the database the model is bound to: types, index methods, constraints, options. It also offers only what
   that database accepts.

The two goals work against each other: many features mean many controls. Resolve that by showing what fits the current
selection and database, and putting rarely used settings behind a fold, not by leaving the feature out.

## 2. Workflow

- **Keep ERMaster's workflows**, not its look. Palette on the left, canvas in the middle, properties panel on the
  right. After an element is placed, the tool goes back to "Select".
- **Edit in place, not in modal dialogs.** Model elements (tables, columns, indexes, relationships, notes, categories)
  are edited in the non-modal properties panel or directly in the column grid. A dialog is for a separate step that
  has a start and an end: import, export, converting for another database, the driver download, settings.
  This is the default. Who prefers ERMaster's way can choose dialogs instead of the panel (2026-12-28, #184): a double click opens
  the properties, tabs take the place of the folded sections (list at the left, the selected element at the right), changes work at
  once, OK makes one undo step of them and Cancel takes them back. **A new property has to appear in both**: they share the
  composables of the fields (`PropertiesPanel.kt`, `TableItems.kt`), only the arrangement differs (`PropertiesDialog.kt`).
- **A list whose entries lead to elements stands beside the canvas** (comparison with an older version, 2026-12-29, #178), not in a dialog: a dialog
  would cover what the click shows, or have to be opened anew for every entry.
- **Direct manipulation everywhere it makes sense.** Whatever is drawn on the canvas and has a shape can be selected,
  moved and, where sensible, resized: relationship lines and self relationships too, not only tables.
- **Context menu on right click** with the frequent steps for what is under the pointer (as in ERMaster). It repeats
  menu entries; it never holds the only way to do something.
- **Explicit commands first, automatic behavior second** (decision 2026-12-19). Where something can happen
  automatically (snapping, arranging, creating indexes …), first offer the command the user triggers on purpose;
  the automatic variant follows and can be switched off.
- **Helpers snap only to meaningful targets.** Alignment snaps to tables and views, not to notes or category areas.
- **An action shows its effect where the user is looking** (feedback 2026-12-23, #109): a double click on a name edits it
  there, in a framed field on the canvas, and does not move the cursor into the panel. After an element is created, this
  field is open at once, so creating several needs no detour with the mouse.
- **A field with the cursor has a blue frame**, also in the panel.
- **Shortcuts are visible where the command is**: every tool has a single key (the same in every language), shown beside
  its name in the palette; menu entries show theirs. A tooltip alone is not enough.
- **A click must not switch the keys off** (2026-12-24, #165): a control that acts on the diagram or the view (palette, category
  tabs, status bar, align, color, delete …) gives the keyboard focus back to the canvas with `editor.focusCanvas()`. So does a
  button that disappears with its click, because the focus would be nowhere. Fields, check boxes and lists of the panel keep it, so
  that Tab goes on from there; Esc leads back to the canvas.
- Every change is one undo step (`EditorState.edit(mergeKey)`); typing into a field merges into one step.
- **Dialogs end the same way** (decision 2026-12-23, #109): buttons at the bottom right, the main action rightmost and filled,
  Cancel or Close to the left of the actions; what does not end the dialog, and its progress, at the bottom left. The footer
  stays in view while the content scrolls, and Esc closes. Use `AppDialog`, `DialogBody` and `DialogFooter` (`AppDialog.kt`);
  the questions of Swing follow the same order.
- **Dialogs remember their last settings** (decision 2026-12-19): what belongs to the model (e.g. the SQL export
  options) is stored in the `.erm2` file; what belongs to the machine or the user (server connections, folders,
  the language) stays in the user's preferences, per database where it differs between databases. Passwords are never
  stored. A setting in the model is changed as any other part of it (undo step, unsaved change); without one, the
  defaults hold, not what the user chose in another model (#81).

## 3. Never block, ask

- **Errors in the model do not stop saving or exporting.** The app shows the errors (name them, not just a count)
  and asks whether to go on anyway. The same check serves saving and exporting.
- Checks run live and show up as hints in the panel and in the hint list, marked with ✖ (error) or ⚠ (warning)
  besides the color. A hint says what is wrong and, where it can, what to do.
- Do not offer what the database refuses or ignores (MySQL's `SET DEFAULT`, identity on a `varchar`, an option the
  index method does not have). If an existing model has it anyway (import, conversion), keep it and warn instead
  of dropping it silently.
- Destructive steps that cannot be undone (overwriting a file that is not the model's own, discarding unsaved
  changes) ask first. Steps that can be undone do not ask.

## 4. Text fields and defaults

- **A generated default must not get in the way of typing.** Names like `column1` or `table1` are selected on focus,
  so the first key replaces them (`selectAllOnFocus` with `DiagramEdits.isGeneratedName`).
- Defaults are the sensible standard of the database (`newTable` in its configuration), not ERMaster's.
- Free text with completion is preferred over long drop-down lists (types, operator classes). A list worth browsing opens as a whole with **▾** or ↓ (types, 2027-01-01, #260);
  nothing in it is marked for an empty field, so that Tab and Enter do not fill it.
- **Several values out of a known set** (PostgreSQL extensions, 2026-12-27, #175) are listed with an icon that removes each, and a
  drop-down list below adds one. Its field on top filters the list and also takes a name that is not in it.
- **What has no place on the canvas** (own SQL, 2026-12-28, #177) is listed in the overview, and a click opens it in the panel as if it were selected
  on the canvas. Esc leads back to the overview at once.
- **A mark in the title of a table** ("view", "RLS", 2026-12-28, #177) is short, stands at the right and says something that changes how the whole table is to be read. Everything else belongs in the panel.
- **The properties panel shows the frequent things, details on demand** (decision 2026-12-19): columns, indexes and
  constraints are compact rows; a click opens the details of one element, and only one is open at a time. Rarely
  used settings that belong to no element (table options such as STRICT, storage parameters) go into a folded
  "Erweitert"/"Advanced" section. No fixed number of fields.
- **What takes room in the panel has content** (decision 2026-12-23, #109): kind and name of the element stay in view while
  it scrolls, sections without content share one row of "+ …" buttons, more than two hints are folded into one line with
  their numbers, frequent row actions (up, down, delete) are icons with a tooltip. They stand in a line of their own or beside "+ …",
  never beside the label of a field, where they would seem to change its value (2026-12-30, #231).
- Fields keep their content while it is invalid; the hint explains the problem. Never revert what the user typed.

## 5. Orientation on the canvas

- **The user always sees that there is more than the visible part.** Scroll bars are present, but calm: thin,
  low contrast, the platform's standard behavior. The same holds in the side panel and in dialogs: what scrolls is a `ScrollColumn`, which shows its bar
  as soon as something does not fit (2026-12-29, #186).
- A step that changes the visible content must not leave an empty screen: switching to a category tab, opening a
  file or importing shows the content ("show everything" if it lies outside).
- The widths of the side panes can be dragged; they and the size of the window are remembered per user.
- Zoom with Ctrl+mouse wheel around the pointer; "show everything" and "actual size" are one shortcut away.

## 6. Look

- **Calm and standard.** Use the Material 3 color roles of `Theme.kt` (`MaterialTheme.colorScheme.*`), not hard-coded
  colors in components. Combinations that look odd in the default (violet text on light violet) are adjusted in the
  theme, once, not per component.
- When in doubt between a custom style and the framework's standard values, take the standard values first.
- Secondary elements (scroll bars, grid, handles, hints) stay in the background; the diagram is the content.
- Light and dark appearance both work; check both. Color is never the only carrier of meaning (key symbols,
  `(NN)`/`(UNN)`, ✖/⚠).
- **Colors have a fixed meaning** (decision 2026-12-23, #109): red only for errors, amber only for warnings, gold for
  primary keys, teal for foreign keys, blue for the selection and what can be clicked. The key colors are defined once,
  in `DiagramStyle.Colors`; the panel and the web editor take them from there.
- **Text is readable:** at least 4.5:1 against its background, placeholders and hints included (`ThemeUiTest`,
  `DiagramColorsTest`).
- **SQL is colored wherever it is written or shown** (2026-12-29, #187): a field for SQL gets `outputTransformation = sqlColors(editor)`. Words that are usual
  names too (`type`, `state`) are colored only in capitals, unless the database reserves them.
- **Symbols are drawn icons, not characters:** the system's emoji font shows ✖ and ⚠ in colors of its own
  (`HintIcon`).
- Icons are own vector drawings in the spirit of ERMaster's (`ToolIcons.kt`).
- Screenshots for the manual show opaque menus and dialogs (no checkered transparency) in both languages.

## 7. Feedback and language

- Every step that has no visible result on the canvas (saving, export, import, copying) says what happened in the
  status bar, via `editor.say { Txt.… }` so that the message follows a language switch. Failures say why.
- The right side of the status bar shows the lasting state, whatever is selected: errors, warnings, zoom, database. A
  click leads to the matching list or commands; what is zero is not shown (decision 2026-12-23, #109).
- Every visible text is a key in the text catalog (`core/model/src/commonMain/texts`, one file per language). Labels
  are short; a translation is not word for word. One term per concept in every language (see the manuals).
- Menu entries show their keyboard shortcut; the common steps have one. Tab moves through the fields of the panel.

## 8. How UI work is done

- **Build the interface first, then the maintainer tries it.** Show screenshots of the real app (Xvfb, see CLAUDE.md)
  or the UI test output before asking for a commit; UI behavior is accepted by trying it, not by reading code.
- When there are real alternatives (scroll bars or another overview, buttons or snapping), present them briefly with a
  recommendation and let the maintainer pick. Do not ask about details that this file already decides.
- A UI change is not done before the UI test covers it, the manuals describe it and `manualShot` screenshots are
  updated.
