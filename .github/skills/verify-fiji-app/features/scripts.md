# Scripts

Script tools manage Fiji Script Editor windows and tabs, edit source code, run non-`.ijm` scripts through the Script Editor, capture output and diagnostics, and track asynchronous or dialog-blocked runs.

## Sub-features

- `script-editor-crud` lists languages, opens the editor, creates blank and pre-populated tabs, renames, activates, reads lines, edits content, and reads retained logs.
- `script-run-diagnostics` runs non-`.ijm` scripts through `fiji_script_run` and reports `status`, `output`, `warnings`, `errors`, `environment_impact`, and SciJava log deltas.
- `script-virtual-stack-safety` runs a short script while a multi-plane virtual stack is open without loading backing planes and reports `pixel_changes: "inconclusive"`.
- `script-async-and-dialogs` pauses on modal dialogs (`blocked_by_dialog`), supports `wait_expired: true` past 30 seconds without cancelling, and rejects `.ijm` tabs with a redirect to `fiji_macro_run`.
- `script-edt-blocked-startup` returns `running` with `wait_expired: true` and a `run_id` when Fiji's event dispatch thread is busy at startup, then completes cleanly once the EDT unblocks.

## How to get to it (user POV)

- Open **File > New > Script...** in Fiji to launch the Script Editor, choose a language from the **Language** menu, edit code, and click **Run**.

## Driving it with fiji-mcp

Preconditions:

- Fiji is running and Doctor checks pass.
- Use at least one supported Script Editor language such as Python or Groovy (repeat language-independent cases in a second language when practical).
- Run `script-edt-blocked-startup` only against a disposable isolated Fiji session because it intentionally blocks the EDT for 40 seconds.

Steps:

- **Languages and editor CRUD (`script-editor-crud`).** Call `fiji_script_list_languages` and confirm the target language and extension exist. Call `fiji_script_open_editor` if no editor is open. Call `fiji_script_create` once with no arguments (blank tab) and once with `script_name` and `content`, verifying tab name, extension, content, and `total_lines`. Exercise `fiji_script_rename`, `fiji_script_activate`, `fiji_script_list`, and `fiji_script_read_content`. Call `fiji_script_read_lines` with a valid 1-indexed inclusive range and an invalid out-of-range range (confirming a clear error). On a disposable tab, run `fiji_script_insert_content`, `fiji_script_delete_lines`, and `fiji_script_replace_content`, verifying source content and line counts after each call.
- **Standard execution loop (`script-run-diagnostics`).** For each script case below, verify the active tab with `fiji_script_list` and `fiji_script_read_content`, start `fiji_log_scijava_start_capture` when checking SciJava logs, call `fiji_script_run`, check `fiji_script_read_logs` (confirming retained output without internal start banners and no stale output repeated across runs), and call `fiji_log_scijava_stop_capture`:
  - **Successful image processing:** create or modify an image and verify `status: "success"` and `environment_impact.changes`.
  - **Non-fatal warning vs. error:** confirm non-fatal diagnostics report `status: "finished_with_warnings"` in `warnings` (not `errors`) and actionable failures report `status: "finished_with_errors"`.
  - **Malformed syntax:** verify a non-success status and clear syntax error text.
  - **Runtime exception after partial work:** verify images or output created before the exception remain observable and the exception is reported.
  - **Console stderr exception:** write to stderr or language console and confirm `environment_impact.console_stderr` and `errors` capture it.
  - **`.ijm` guard:** activate an `.ijm` tab and call `fiji_script_run`; verify it directs the caller to `fiji_macro_run`.
- **Virtual stack safety (`script-virtual-stack-safety`).** With a multi-plane ImageJ virtual stack open, run a short script that does not touch the stack. Verify prompt return, `environment_impact.changes.pixel_changes: "inconclusive"`, and when a plane-request counter is available on the backing loader, verify the counter does not increase.
- **Dialogs and >30 s wait expiry (`script-async-and-dialogs`).** Run a script with a parameter or modal dialog; verify `status: "blocked_by_dialog"` and `run_id`, inspect with `fiji_ui_dialogs_read`, respond with `fiji_ui_dialog_respond` or `fiji_ui_dialog_close`, and poll `fiji_script_run_status` until terminal. Next, run a script sleeping longer than 30 seconds; confirm the first reply returns `status: "running"`, `wait_expired: true`, and `run_id` with no `errors` and without cancelling execution, then poll `fiji_script_run_status` until terminal.
- **EDT-blocked startup wait expiry (`script-edt-blocked-startup`).** In a disposable Fiji session, create two Groovy tabs named `startup-blocker.groovy` and `startup-target.groovy`. Set `startup-target.groovy` to:
  ```groovy
  println("STARTUP_TARGET_RAN")
  ```
  Set `startup-blocker.groovy` to:
  ```groovy
  def editor = org.scijava.ui.swing.script.TextEditor.instances.find { it.isVisible() }
  def panes = []
  def visit
  visit = { component ->
        if (component instanceof javax.swing.JTabbedPane) panes << component
        if (component instanceof java.awt.Container) {
              component.components.each { child -> visit(child) }
        }
  }
  visit(editor)
  def scriptTabs = panes.find { pane ->
        (0..<pane.tabCount).any { index ->
              pane.getTitleAt(index).contains("startup-target.groovy")
        }
  }
  if (scriptTabs == null) throw new IllegalStateException("Target tab not found")
  def targetIndex = (0..<scriptTabs.tabCount).find { index ->
        scriptTabs.getTitleAt(index).contains("startup-target.groovy")
  }
  def timer = new javax.swing.Timer(2500, {
        scriptTabs.selectedIndex = targetIndex
        Thread.sleep(40000)
  } as java.awt.event.ActionListener)
  timer.setRepeats(false)
  timer.start()
  println("EDT_BLOCK_SCHEDULED")
  ```
  Activate `startup-blocker.groovy` and call `fiji_script_run`; verify prompt `status: "success"` with `EDT_BLOCK_SCHEDULED`. Wait 3 seconds, then call `fiji_script_run` for the now-active `startup-target.groovy`; verify it returns within the normal 30-second wait with `status: "running"`, `wait_expired: true`, and a `run_id` (not a tool timeout without an ID). Poll `fiji_script_run_status` while the EDT is still blocked to confirm `running`, then poll after the 40-second stall ends until `status: "success"` and `output` contains `STARTUP_TARGET_RAN`.

## Gotchas

- Prompt completion and `pixel_changes: "inconclusive"` alone do not prove zero planes were loaded from a virtual stack; inspect the loader's plane counter when testing with an instrumented virtual stack.
- Always keep execution routed through the visible Script Editor, including syntax errors, runtime failures, and timeouts.
