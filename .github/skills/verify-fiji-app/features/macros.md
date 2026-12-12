# ImageJ macros

Macro tools discover built-in ImageJ macro functions, drive the Fiji Macro Recorder with language-mode restoration, transfer recorded macros into `.ijm` Script Editor tabs, and execute macros with full dialog and error diagnostics.

## Sub-features

- `macro-function-discovery` lists macro categories and category functions, and returns a clear error on empty or unknown categories.
- `macro-recorder-transfer` opens the recorder with all Script Editors closed, switches an empty non-IJM recorder to Macro mode, transfers recorded commands to an `.ijm` tab, restores the prior recorder language, and rejects converting a non-empty non-IJM buffer.
- `macro-run-and-logs` executes `.ijm` macros through the Script Editor via `fiji_macro_run`, exposing `print()` in `fiji_log_imagej_read` alongside Script Editor and SciJava logs.
- `macro-dialogs-and-errors` handles dialog pause and resume (including blank-title `showMessage`), no-image errors, malformed syntax, partial-processing errors, `Close All` confirmation, and >30 s `wait_expired: true` runs.

## How to get to it (user POV)

- Open **Plugins > Macros > Record...** to record Fiji commands, click **Create** to open the macro in the Script Editor, and click **Run** to execute the `.ijm` macro.

## Driving it with fiji-mcp

Preconditions:

- Fiji is running and Doctor checks pass.
- Close all Script Editor windows before starting `macro-recorder-transfer` so `fiji_script_list` returns an empty `editors` array.

Steps:

- **Function discovery (`macro-function-discovery`).** Call `fiji_macro_list_categories`, pick one returned category, and call `fiji_macro_list_functions` with it. Verify function names and descriptions appear. Call `fiji_macro_list_functions` with an empty or unknown category and confirm a clear error.
- **Recorder mode switching and transfer (`macro-recorder-transfer`).** With all Script Editors closed, call `fiji_macro_start_recorder` and verify `fiji_macro_recorder_state` reports an empty buffer and `script_mode: false`. When testing mode restoration, set the empty recorder to another language first and verify `fiji_macro_start_recorder` switches it to Macro mode. Run a small image-processing workflow (creating or modifying an image via `fiji_command_search` and `fiji_command_run`) and verify `fiji_macro_recorder_state` shows the recorded commands. Call `fiji_macro_create_script` and confirm it opens the Script Editor, returns `script_language: "ijm"` and `recorder_mode_restored: true`, and creates the `.ijm` tab visible in `fiji_script_list` and `fiji_script_read_content`. Also verify that attempting to transfer a non-empty recorder buffer recorded in another language returns a conversion error instead of creating a misleading `.ijm` tab. Close the recorder with `fiji_macro_close_recorder`.
- **Baseline execution and diagnostics (`macro-run-and-logs`, `macro-dialogs-and-errors`).** Edit copies of the transferred baseline `.ijm` macro and run every case through `fiji_macro_run` (never bypassing the Script Editor), verifying `warnings` separately from `errors` (`finished_with_warnings` vs. `finished_with_errors`):
  - **Success with `print()`.** Run an image-processing macro with `print()` and verify output appears in `fiji_log_imagej_read`.
  - **Dialog-paused macro including `showMessage`.** Verify `fiji_macro_run` returns `status: "blocked_by_dialog"`, a `run_id`, and dialog details. Call `fiji_macro_run_status` to confirm the run stays paused without clicking. Respond with `fiji_ui_dialog_respond`, and for `showMessage`'s blank-title modal target its button via `fiji_ui_controls_read` and `fiji_ui_control_interact` using `window_title: ""` plus the exact dialog class. Poll `fiji_macro_run_status` until terminal.
  - **No-image failure.** Close images, run an image-dependent command, and verify the error and any blocking dialog.
  - **Malformed macro syntax.** Verify the actual ImageJ macro syntax error is reported, not only a generic editor failure.
  - **Error after partial image processing.** Confirm both the partial image state and the later error remain observable.
  - **`Close All` confirmation.** Create a disposable dirty or unsaved image, run `Close All`, inspect any confirmation dialog with `fiji_ui_dialogs_read`, respond with `fiji_ui_dialog_respond` using exact title and button text, and verify the dialog state updates. When no dirty image exists, proceeding without a dialog is valid.
  - **Console exception after `print()`.** Trigger an error after `print()` and compare Script Editor output, `fiji_log_imagej_read`, and `fiji_log_scijava_read`.
  - **Long-running macro (>30 s).** Verify the first response returns `status: "running"`, `wait_expired: true`, and `run_id` with no `errors` and without cancelling, then poll `fiji_macro_run_status` until completion.

## Gotchas

- Keep all Script Editor windows closed while recording during `macro-recorder-transfer` so the test exercises `fiji_macro_create_script` opening the editor itself.
- Never run `.ijm` code through `fiji_script_run` or direct IJ1 macro APIs; keep the Script Editor execution path for every case.
