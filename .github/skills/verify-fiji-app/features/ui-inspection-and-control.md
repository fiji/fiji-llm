# UI inspection and control

UI tools inspect visible AWT and Swing windows, controls, menus, and dialogs, render offscreen or screen-pixel screenshots, interact with controls asynchronously, close frames safely, and enforce per-category async execution slots.

## Sub-features

- `ui-windows-and-controls` reads visible window metadata and control snapshots, including active-window defaults, blank titles (`""`), class filtering, ambiguity errors, and omission of hidden or anonymous buttons while keeping described icon buttons.
- `ui-menus-one-level` reads Swing menus one open level at a time without exposing closed submenus.
- `ui-screenshots` distinguishes offscreen `fiji_ui_screenshot` (`window_paint`, non-focus-stealing, paints AWT `Canvas` children) from `fiji_ui_screen_capture` (`screen_pixels`).
- `ui-window-close` closes unmodified Swing frames and ImageJ `ImageWindow`s inline and pauses on save prompts (`blocked_by_dialog`) for dirty Script Editor tabs and modified images.
- `ui-control-interact-and-collections` drives text fields, checkboxes, combo boxes, AWT `Choice`, `JList`, `JTable`, and `JTree`, reports changes-only deltas, rejects invalid inputs and password fields, and handles modal dialogs and blank-titled dialogs.
- `ui-async-slot-exclusivity` enforces one active run per category (script, macro, command, and shared UI action slot for control interaction and frame close) while keeping different categories independent.

## How to get to it (user POV)

- Interact with Fiji's main bar, Script Editor menus, image windows, **File > Import > HDF5/N5/Zarr/OME-NGFF**, and AWT/Swing plugin dialogs directly on the desktop.

## Driving it with fiji-mcp

Preconditions:

- Fiji is running with at least one visible AWT or Swing window and Doctor checks pass.

Steps:

- **Windows and controls (`ui-windows-and-controls`).** Call `fiji_ui_windows_read` and verify title, class, type, bounds, active state, and modality metadata. Call `fiji_ui_controls_read` with an exact title to check roles and state metadata for labels, buttons, text fields, checkboxes, choices, and combo boxes. Omit `window_title` to target the active window, pass `window_title: ""` for a blank-titled window, and pass `window_class_name` to disambiguate, verifying the response echoes the supplied title (including `""`) and class. Confirm multiple matching windows return an ambiguity error. Confirm controls inside non-showing containers and buttons without a label, accessible name, tooltip, or action command are omitted while described icon buttons remain listed. Confirm `fiji_ui_controls_read` recommends `fiji_ui_control_interact` when an interactable control is reported.
- **One-level Swing menus (`ui-menus-one-level`).** In the Script Editor, call `fiji_ui_menu_read` without `parent_path` and verify only top-level menus appear (paths, roles, labels, enabled state). Open `Templates` with `fiji_ui_control_interact` using its returned path (polling `fiji_ui_control_interact_status` if still running) and verify its delta lists only immediate menu items as added controls. Read `Templates` with `fiji_ui_menu_read`, then repeat for `ImageJ 1.x` and verify `Batch` appears without its descendants. Confirm reading a closed submenu does not expose children.
- **Screenshots (`ui-screenshots`).** Call `fiji_ui_screenshot` on a visible window and confirm JSON metadata (`capture_method: "window_paint"`) plus a PNG `image` block, without stealing focus or capturing overlapping windows. Open an ImageJ image window, call `fiji_ui_screenshot` by exact title and class, and verify the image canvas is visible. Call `fiji_ui_screen_capture` on an inactive window and verify `capture_method: "screen_pixels"`.
- **Window closing (`ui-window-close`).** On both a disposable unmodified Swing frame and an unmodified ImageJ 1.x `ImageWindow`, call `fiji_ui_window_close` with exact title and class. Confirm inline `status: "completed"`, a `run_id`, target visibility `true` to `false`, and entry in `windows_closed`. Repeat on both a dirty disposable Script Editor tab and a modified `ImageWindow` (after `Edit > Invert`); confirm inline `status: "blocked_by_dialog"` with `run_id` and save prompt in `dialogs`, confirm the frame stays open while unresolved, respond with exact button text via `fiji_ui_dialog_respond`, and poll `fiji_ui_window_close_status` until closed. Also confirm `fiji_ui_dialog_close` dismisses a dialog lacking a suitable button and reports visibility.
- **N5 importer and collection controls (`ui-control-interact-and-collections`).** Open the N5 importer with a small local test container. Inspect its frame and controls with `fiji_ui_windows_read` and `fiji_ui_controls_read`, refresh controls before each action, set the container field with `fiji_ui_control_interact` (`action: "set_text"`), and verify `changes.controls` reflects the resulting `state.value`. Re-read controls, click `Detect datasets` (`action: "click"`), expand a tree branch, select a node, and verify role `tree`, `data.visible_row_count`, and `data.nodes` (`row`, `value`, `path`, `path_indices`, `selected`, `expanded`, `leaf`) with collapsed descendants omitted.
- **Controlled widget matrix and validation (`ui-control-interact-and-collections`).** Using a small controlled Swing/AWT fixture window containing a text field, password field, checkbox, `JComboBox`, AWT `Choice`, `JList`, `JTable`, and `JTree`, verify:
  - `set_text`, `set_checked` (`true` and `false`), and zero-based `select` report affected paths in `changes.controls`, omit unchanged paths, and emit `state: null` when a control is removed.
  - `JComboBox` and `Choice` include bounded `data.items` (`index`, `value`, `selected`); `JList` reports `item_count` and `items`; `JTable` reports `row_count`, `column_count`, `columns`, and `rows`; oversized collections set `data.truncated: true` with accurate total counts.
  - Password fields are never offered for interaction.
  - Missing arguments, incompatible actions, out-of-range indices, nonexistent paths, and ambiguous windows (including two visible blank-titled windows of the same class) return `status: "failed"` without acting on another control.
  - Clicking a button that opens a modal dialog returns a `run_id` promptly, reports `blocked_by_dialog` on status poll, and completes with a state delta after `fiji_ui_dialog_respond`.
- **Async slot exclusivity (`ui-async-slot-exclusivity`).** Start one active run in each category (script, macro, command, and UI action). Confirm a second same-category start is rejected with the active `run_id` and matching status tool, while different categories run independently. Confirm `fiji_ui_control_interact` and `fiji_ui_window_close` share the single UI action slot. Terminal results stay retained for ten minutes (exact expiry is verified by `AsyncRunRegistryTest` in `mvn test`).

## Gotchas

- Discard only disposable test scripts and sample images during cleanup; never close the user's unsaved work.
- Refresh `fiji_ui_controls_read` after every click or menu toggle before passing a `component_path` to `fiji_ui_control_interact`.
