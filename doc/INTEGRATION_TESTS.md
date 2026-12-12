# Script and Macro Integration Tests

This is the repeatable live regression checklist for script and ImageJ macro
execution through Fiji AI Connect. These are integration tests: run them against a
live Fiji instance with the Script Editor and MCP tools available. For testing
the standalone external `fiji-mcp` launcher and `.mcpb` bundle (provisioning,
cached reuse, attach mode, graceful restart/shutdown, and headless runs), see
[MCPB_TESTING.md](MCPB_TESTING.md).

## Test Setup

- Start Fiji with Fiji AI Connect (`fiji-llm`) installed and the Fiji MCP server available.
- For script execution tests, open the Fiji Script Editor through
  `fiji_script_open_editor`. Create or open one test script, then use
  `fiji_script_activate` before each run as needed.
- For the macro-recorder transfer test, close all Script Editor windows before
  starting the recorder; see the macro regression setup below.
- Run non-`.ijm` code through `fiji_script_run`; run `.ijm` macros through
      `fiji_macro_run`. Never bypass the Script Editor with a direct ImageJ macro
      execution path.
- Before a diagnostic case, note or clear the current ImageJ Log and SciJava
  log state so that new output can be distinguished from older output.
- When a case may show a blocking dialog, inspect it with
  `fiji_ui_dialogs_read` before taking any manual action.
- `fiji_command_run` returns an optional `environment_impact` object with
      changes-only metadata and a nested `changes` object; verify those fields for command cases that open,
      close, or modify images or Results table metadata.

## Fiji Chat Window (Out of Scope for Fiji MCP Testing)

This section applies only to the Fiji Chat window, not to testing
the exposed `fiji-mcp` tool surface. Chat attachment actions and their context
suppliers are in-process Fiji UI functionality; they are not exposed as MCP
tools. Skip this section when evaluating `fiji-mcp` tool availability or
MCP-only workflows, and do not treat the absence of attachment tools as a
failure. Run these checks separately when testing the integrated chat window.

### Context Testing
Manually test the Fiji Chat window's attachment workflow with at least one item
from each currently supported context category:

- Script: attach an open script, including a selected range when available, and
      ask the model to identify or summarize the attached code.
- Image: attach a visible image without overlays and ask the model to describe
      the attached image.
- Annotated image: add a visible ROI or overlay, attach the annotated image, and
      ask the model to account for the annotation.

For each category, send this prompt:
	```text
	Do you see any recommended tools/guides with this message?
	Please describe the attached item.
	```

### Image privacy mode (manual hosted-model check)
- [ ] Select a hosted model and verify that the image privacy control reports
      that the AI can view images when access is enabled.
- [ ] Turn image privacy off, verify that the control reports that images are
      kept local, and attach an image. Confirm that the attachment still adds
      image metadata but does not send image pixels.
- [ ] With the lock enabled, ask the hosted model to use `fiji_image_view`,
      `fiji_image_preview`, `fiji_ui_screenshot`, and `fiji_ui_screen_capture`.
      Each pixel-producing tool should return the privacy error instead of an image result; metadata-only
      tools such as `fiji_image_list` and `fiji_image_details` should continue
      to work.
- [ ] Re-enable image access and repeat the image and UI screenshot checks,
      verifying that the hosted model can receive the resulting image content.
- [ ] Optionally select a local model and verify that image analysis and UI
      screenshots remain available regardless of the hosted-model preference.

### Conversation renaming testing
- [ ] Start a new conversation and verify that its UUID is stable while its
      display label initially falls back to that UUID.
- [ ] Send a message and verify that the outgoing request contains
      `conversation_stats: unnamed` and a top-level `required_tool_calls` array
      before the user's text, containing `tool: "fiji_conversation_name"` and
      the new conversation's `conversation_id`.
- [ ] Verify that the assistant can name the conversation from its history, the
      result contains the same conversation ID and a timestamped display name,
      and the chat selector updates without reopening the conversation.
- [ ] Verify that the name persists after restarting or reloading the
      conversation, that later messages contain `conversation_stats: named` and
      do not repeat the required naming action, and that a second naming attempt
      returns an error.

## Cross-Cutting Evaluation Criteria

Apply these checks while reviewing tool specifications and observing live tool
calls. Record a failure when a tool's description, parameters, or result makes
the workflow ambiguous even if the underlying operation succeeds.

- [ ] Tool names are clear, consistent, and describe the operation without
      requiring model-specific or implementation-specific knowledge.
- [ ] Every parameter has a meaningful name and description, with required or
      optional status, valid values, units, defaults, and index conventions
      stated where applicable.
- [ ] Tool descriptions identify relevant scope, side effects, prerequisites,
      and the expected result or state change.
- [ ] Results use structured fields for status, outputs, errors, warnings, and
      relevant state changes. A completed run with only known non-fatal
      diagnostics reports `status: "finished_with_warnings"` and does not put
      those diagnostics in `errors`. Optional empty data is omitted when it is
      not meaningful.
- [ ] Multi-stage workflows identify the next action when one is needed. Verify
      that `recommended_tools`, `recommended_tool`, or `guide_recommendations`
      names an available follow-up tool or guide, includes enough context to
      continue, and is omitted when no follow-up is needed.
- [ ] Paused, asynchronous, dialog-driven, and stateful workflows expose the
      identifiers and status fields needed to resume or inspect the operation.
- [ ] Start one run in each category (script, macro, command, and UI action).
      Verify a second same-category start is rejected with the active `run_id`
      and correct status tool, while different categories remain independent.
      Verify UI control interaction and frame close share one category. Terminal
      results are retained for ten minutes from completion; verify exact expiry
      with the registry's clock-controlled unit test.
- [ ] Errors explain what failed and provide a useful recovery path without
      claiming success or hiding relevant partial state.
- [ ] Destructive or broadly state-changing operations expose appropriate
      confirmation, scope, or impact metadata.
- [ ] Model-facing descriptions do not duplicate details already present in
      structured result JSON, and irrelevant logs, fields, and tool listings
      are not included merely for completeness.

## Guidance and Recommendations

- [ ] Call `fiji_guide_list` and verify each guide includes its ID, title,
      summary, topics when available, and authority.
- [ ] Call `fiji_guide_read` with a returned guide ID and verify that it returns
      the matching metadata and guide content. An unknown guide ID should
      return a useful error that recommends `fiji_guide_list`.
- [ ] For every `recommended_tool`, `recommended_tools`, or
      `guide_recommendations` value observed in another tool result, verify
      that the referenced tool or guide exists and is appropriate for the
      reported state. Verify that conditional recommendations are absent when
      the follow-up is not needed.

## Image Content

With at least two visible images open, use the MCP server as an external client
would:

1. Call `fiji_image_list` and note the active image and a different returned `id`.
2. Call `fiji_image_activate` with the different `image_id`.
3. Call `fiji_image_list` again and verify that the selected image is now active.
4. Call `fiji_image_details` with that `image_id` and verify the title, active
      state, pixel type, and dimension metadata. Verify each dimension reports
      its `axis_index`, and verify `index_base: 0` declares that all axis,
      channel, and plane-position indices are zero-based.

5. Call `fiji_image_view` with that `image_id`.
6. Verify that the result contains a text render-metadata content block and an
      MCP `image` content block with MIME type `image/png` and non-empty base64
      data.
7. Call `fiji_image_preview` with the same `image_id`.
8. Verify that the preview result contains an MCP `image` content block and no
      render-metadata content block.
9. Add a visible ROI or image overlay, then call `fiji_image_view` again with
      the same `image_id`.
10. Verify that the view result's metadata reports `render_mode: "flattened"`,
      includes `roi_included` and `overlay_included` when applicable, and is
      accompanied by the MCP `image` content block.
11. Verify that an unknown image id returns a useful text error instead of an
      image block or a server failure. The error should identify the requested
      id and recommend `fiji_image_list`, both when no images are open and when
      a different image is open.
12. Open a large lazily loaded image whose third axis is channels, for example
      a remote Zarr array through File > Import > HDF5/N5/Zarr/OME-NGFF with
      Virtual checked. Call `fiji_image_list`, `fiji_image_details`, and
      `fiji_image_view` for it. With another image active, call
      `fiji_image_activate` for the virtual image, then run a short script with
      `fiji_script_run`.
      Verify that each returns within a few seconds and that the Fiji status
      bar does not show "computing min/max".
13. Open a real multi-channel composite image with distinct channel labels,
      LUTs, display ranges, and non-unit spatial calibration. Call
      `fiji_image_details` and `fiji_image_view` for the same `image_id`.
      Verify that both results have matching `dimensions`, `index_base`,
      `plane_position`, `channel_index`, `channel_count`, `is_composite`,
      `display_mode`, `channels`, and `spatial_calibration` values. Check that
      channel entries report the expected zero-based `channel_index`, label, active
      state, display range, and LUT color, and that calibration reports the
      expected pixel sizes and units.
14. Verify `index_base` is `0` in both results and that `axis_index`, channel
      indices, and `plane_position` values are zero-based. Confirm that
      `fiji_image_view` additionally reports render-specific fields and image
      content, while `fiji_image_details` does not render pixels.

## Tool Sequence and Common Checks

Keep these tool calls explicit so that a regression run can be repeated in the
same order:

1. `fiji_script_list` reports the expected editor, tab, and active script.
2. `fiji_script_read_content` returns the code that is about to run.
3. `fiji_script_run` returns `status` and optional non-empty `output` and
      `errors` fields. A dialog-paused run returns `blocked_by_dialog` and a
      `run_id`; poll it with `fiji_script_run_status` after responding with
      `fiji_ui_dialog_respond` or closing with `fiji_ui_dialog_close`.
      Console writes are returned as optional
      `environment_impact.console_stdout` and
      `environment_impact.console_stderr` fields; stderr is also included in
      `errors`.
4. Output from an earlier run is not repeated in the next run's delta.
5. `fiji_log_imagej_read` exposes ImageJ macro `print()` output when
      applicable.
6. SciJava messages are observable by starting a capture with
      `fiji_log_scijava_start_capture` before the operation, reading the active
      capture with `fiji_log_scijava_read`, and stopping it with
      `fiji_log_scijava_stop_capture` afterward.
7. `fiji_ui_dialogs_read` reports visible error or confirmation dialogs,
      including their titles, messages, buttons, and modal state.
8. When a test intentionally proceeds through a dialog, call
      `fiji_ui_dialog_respond` with the exact observed title and button, or
      `fiji_ui_dialog_close` with the exact title, then call
      `fiji_ui_dialogs_read` again to verify the resulting state.

- [ ] Dialog without a suitable button: close it with
      `fiji_ui_dialog_close` and verify the reported visibility.

## UI Inspection and Screenshots

With Fiji showing at least one ordinary AWT or Swing window:

1. Call `fiji_ui_windows_read` and verify visible windows include their title,
      class, type, bounds, active state, and modality metadata.
2. Call `fiji_ui_controls_read` with an exact window title and verify that
      supported labels, buttons, text fields, checkboxes, choices, combo boxes, and
      showing controls include roles and state metadata. Omit `window_title` to
      target the active window; pass `window_title: ""` to target a blank-titled
      window. Supply `window_class_name` to filter matches, and verify the result
      echoes the supplied title, including an empty string, and class. Confirm
      multiple matching windows return an ambiguity error. Confirm controls beneath a
      non-showing container and buttons without a usable label, accessible name,
      tooltip, or action command are omitted. Confirm described icon buttons
      remain available.
3. In the Script Editor, call `fiji_ui_menu_read` without `parent_path` and
      verify it returns only top-level menu entries with paths, roles, labels,
      and enabled state. Open `Templates` with `fiji_ui_control_interact` using
      its returned path (polling `fiji_ui_control_interact_status` only if still
      running). Verify its delta lists only immediate menu entries as added
      controls. Read
      that menu with `fiji_ui_menu_read` using its path, then repeat for
      `ImageJ 1.x` and verify the `Batch` submenu appears without its
      descendants. Verify reading a closed submenu does not expose its children.
4. Call `fiji_ui_screenshot` for a visible window and verify the result contains
      JSON metadata with `capture_method: "window_paint"` plus an MCP `image`
      content block with PNG data. Verify it does not request focus and is
      unaffected by an overlapping window.
5. Open an ImageJ image window and call `fiji_ui_screenshot` by its exact window
      title and class. Verify its image canvas is visible in the rendered window.
      Then call `fiji_ui_screen_capture` for an inactive window and verify the
      result contains `capture_method: "screen_pixels"`; focus changes are best
      effort and the pixels may include occluding windows.
6. With a disposable unmodified frame (test both a Swing frame and an ImageJ
      1.x `ImageWindow`, such as an unmodified sample image), call
      `fiji_ui_window_close` with its exact title and class. Verify it returns
      `status: "completed"` directly (with a `run_id`) and that the delta
      reports the target frame visibility changing from true to false and
      includes the frame in `windows_closed`.
7. Test closing a frame with unsaved state for both a disposable unsaved Script
      Editor tab and a modified ImageJ 1.x `ImageWindow` (for example, after
      running `Edit > Invert`). Request each frame close with
      `fiji_ui_window_close`. Verify the call returns `status: "blocked_by_dialog"`
      inline with `run_id` and the save prompt in `dialogs`, and that the frame
      remains available while the prompt is unresolved. Respond with the chosen
      exact button, poll `fiji_ui_window_close_status`, and verify the final
      delta reports the frame closing after the dialog is dismissed.
      Discard only the disposable test script and test image during cleanup.
8. Open the N5 importer with a small local test container. Call
      `fiji_ui_windows_read` and `fiji_ui_controls_read` to identify its frame and
      container field. Re-read controls immediately before each action, then use
      `fiji_ui_control_interact` with `action: "set_text"` and the test path as
      `text`. Verify `status: "completed"` (polling only if still running) and
      that `changes.controls` contains the text field path with its resulting
      `state.value`. Use a fresh control snapshot to target the enabled
      `Detect datasets` button with `action: "click"`, verifying the dataset
      tree appears or updates. Confirm `fiji_ui_controls_read` recommends
      `fiji_ui_control_interact` when it reports an interactable control.
9. In a controlled window with a text field, editable checkbox, `JComboBox`,
      AWT `Choice`, `JList`, `JTable`, and `JTree`, test `set_text`, `set_checked`
      with both true and false, and `select` with valid zero-based indices.
      Verify `changes.controls` lists affected paths with their resulting states,
      omits unchanged paths, and uses `state: null` after a fixture control is
      removed. Also verify combo-box and choice snapshots include bounded
      `data.items` with option indices,
      values, and selection state. Test missing action arguments, an action
      incompatible with the target control, an out-of-range index, a nonexistent
      path, and an ambiguous window; verify each run reports `status: "failed"`
      and its error
      without acting on another control. Verify password fields are not offered for
      interaction. Confirm `fiji_ui_dialog_respond` still handles exact buttons
      in dialogs. For a button that opens a modal dialog, verify the interaction
      returns a `run_id` promptly, polling reports `blocked_by_dialog` and its
      details, and after responding the run completes with a state delta.
      For a macro using `showMessage`, verify the dialog has an empty title; read
      its controls with `window_title: ""` and the exact class, then interact with
      its returned button path and verify the macro completes. With two visible
      blank-titled windows of the same class, verify reads report ambiguity and
      interactions fail without acting on either window.
10. Exercise collection controls with `fiji_ui_controls_read`. Use the N5
      importer window for the dataset tree: expand a branch, select a node, and
      verify role `tree`, `data.visible_row_count`, and `data.nodes`. Each node
      should report `row`, `value`, `path`, `path_indices`, `selected`,
      `expanded`, and `leaf`. Confirm collapsed descendants are not reported as
      visible nodes.
11. Use a controlled window with a small `JList`, `JTable`, and `JTree` fixture
      with known contents and selections. Lists should report role `list`,
      `data.item_count`, and `data.items` with `index`, `value`, and `selected`.
      Tables should report role `table`, `data.row_count`, `data.column_count`,
      `data.columns`, and `data.rows` with `index`, `values`, and `selected`.
      Check counts remain accurate and `data.truncated` is true when a widget
      exceeds the reporting limit.
12. Open `"Fiji Chat"` to verify glass-pane click routing and `ActivityLog`
      accessibility via `fiji_ui_controls_read` and `fiji_ui_control_interact`.
      - Click the Inspect Mode toggle (`"Inspect chat components"`) and confirm
        Inspect Mode activates with its blank-titled callout dialog.
      - Click a highlighted toolbar control (for example `"Explain chat components"`
        or `"Get help on the Image.sc forum"`) while Inspect Mode is active.
        Confirm the callout updates to explain that control without triggering
        its underlying action.
      - Click the Inspect Mode toggle (`"Exit inspect mode"`) again and confirm
        Inspect Mode turns off and the callout closes.
      - After an assistant reply that executes at least one tool, verify the
        collapsed `ActivityLog` header is reported with role `"button"`. Click it
        with `fiji_ui_control_interact` to confirm the tool trace expands, then
        click it again to collapse it.

## Scripts

Run these cases with at least one supported Script Editor language used by the
project, such as Python. Repeat the language-independent cases for another
available language when practical.

- [ ] Call `fiji_script_list_languages` and verify the language and extension
      used for the test are available before renaming the script.
- [ ] Call `fiji_script_read_lines` on a known range and verify that the
      response reports the requested 1-indexed inclusive bounds and content.
      Verify that an invalid or out-of-range range returns a useful error.
- [ ] After a run, call `fiji_script_read_logs` and verify that retained output
      and errors are reported without internal start banners.
- [ ] Create a script with `fiji_script_create` using no arguments (blank tab)
      and with optional `script_name` and `content` arguments; verify the tab
      name, language extension, initial content, and `total_lines`.
- [ ] On a disposable script, use `fiji_script_insert_content`,
      `fiji_script_delete_lines`, and `fiji_script_replace_content`, reading
      the content after each operation to verify the requested source change
      and reported line counts.

For each script case, repeat this tool sequence:

1. Call `fiji_script_open_editor` if no Script Editor is open (or pass
      `script_name` and `content` directly to `fiji_script_create`).
2. Call `fiji_script_create` (with optional `script_name` / `content`, or
      followed by `fiji_script_rename` to set the language-specific extension)
      and `fiji_script_activate` to select the test script.
3. Call `fiji_script_list` and `fiji_script_read_content` to verify the active
      editor tab and the exact source under test.
4. For cases that should produce SciJava diagnostics, start a capture with
      `fiji_log_scijava_start_capture`.
5. Call `fiji_script_run` and check `status` plus optional `output`, `errors`,
      and `warnings`. A completed run with only known non-fatal diagnostics
      reports `status: "finished_with_warnings"`; actionable failures report
      `status: "finished_with_errors"`. If a parameter or other modal dialog appears,
      inspect it with `fiji_ui_dialogs_read`, respond with
      `fiji_ui_dialog_respond` or close with `fiji_ui_dialog_close`, and poll
      with `fiji_script_run_status`. Do not
      use it for `.ijm` tabs; it must direct the caller to `fiji_macro_run`.
6. Read the final SciJava messages with
      `fiji_log_scijava_stop_capture`, and inspect ImageJ Log or visible dialogs
      when the case is expected to produce them.

Keep the execution path through the Script Editor for every case, including
syntax failures, runtime failures, and timeouts.

- [ ] Successful image-processing script that creates or modifies an image.
- [ ] With a multi-plane ImageJ virtual stack open, run a short script that does
      not access it. Verify the run returns promptly and final
      `environment_impact.changes.pixel_changes` is `inconclusive`, without
      loading every plane from the stack's backing source. Reset and inspect the
      backing loader's plane-request counter around the run when available; the
      count should not increase. Prompt completion and an `inconclusive` result
      alone do not prove that no planes were loaded.
- [ ] Malformed syntax: verify a non-success result and useful error text.
- [ ] Runtime exception after partial image processing: verify that output or
      images produced before the exception remain observable and the error is
      reported.
- [ ] Console exception: write an exception to the language console or stderr
      and verify that the diagnostic is captured in `errors` and
      `console_stderr` or another relevant log.
- [ ] Long-running script: run a script longer than 30 seconds and verify the
      initial result reports `status: "running"`, `wait_expired: true`, and a
      `run_id`; verify that wait expiry
      does not populate `errors` or cancel the Script Editor task. Poll the run
      until it reaches a terminal result.

### Startup wait expiry while Fiji's event thread is busy

This live regression intentionally holds Fiji's event thread for 40 seconds.
Run it only against a disposable Fiji session.

1. Create two Groovy tabs named `startup-blocker.groovy` and
   `startup-target.groovy`. Set the target tab's content to:

   ```groovy
   println("STARTUP_TARGET_RAN")
   ```

2. Set the blocker tab's content to the following. Its timer selects the
      target tab after the blocker script body has finished, then holds the
      event thread so no UI action is needed while Fiji is busy.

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

3. Activate the blocker tab and call `fiji_script_run`. Verify that it returns
   promptly with `status: "success"` and `EDT_BLOCK_SCHEDULED`.
4. Wait three seconds, then call `fiji_script_run` for the now-active target tab.
   Verify that it returns within the normal 30-second wait with
   `status: "running"`, `wait_expired: true`, and a `run_id`, rather than a
   tool timeout without an ID.
5. While the event thread is still held, call `fiji_script_run_status` with
   that ID and verify it returns the same run as `running`. After the 40-second
   stall ends, poll again until it reports success and
   `output: "STARTUP_TARGET_RAN"`.

## ImageJ Macros

For the macro-recorder transfer regression, begin with all Script Editor
windows closed and verify `fiji_script_list` returns an empty `editors` array.
Keep the editor closed while recording; `fiji_macro_create_script` should open
it and create the transferred `.ijm` tab.

Start each macro regression run by deriving the test macro from recorded Fiji
commands:

Before recording, call `fiji_macro_list_categories`, select a returned
category, and call `fiji_macro_list_functions` with that category. Verify the
function names and descriptions, and verify that an empty or unknown category
returns a useful error.

1. Call `fiji_macro_start_recorder` and verify the recorder state with
      `fiji_macro_recorder_state`, including an empty buffer when no commands
      have been recorded yet and `script_mode: false` for Macro (IJM) mode.
      When the recorder was previously set to another language, verify that an
      empty recorder is switched to Macro mode and that the prior language is
      restored after transfer or recorder close.
2. Run a small image-processing workflow through Fiji, using the normal Fiji
      UI or `fiji_command_search` and `fiji_command_run`. Include commands that
      create or modify an image so the recorded macro has a useful baseline.
      Call `fiji_macro_recorder_state` again and verify the recorded buffer has
            changed.
3. Call `fiji_macro_create_script` to transfer the recorder contents into an
      `.ijm` tab in the Script Editor. Verify the result reports
      `script_language: "ijm"` and `recorder_mode_restored: true`, then verify
      the new tab with `fiji_script_list` and inspect its source with
      `fiji_script_read_content`. Also verify that a non-empty recorder buffer
      recorded in another language returns a useful conversion error instead of
      creating a misleading `.ijm` tab.
4. Stop the recorder with `fiji_macro_close_recorder`.
5. Use the transferred macro as the successful baseline, then edit copies of
      it to create the error, dialog, and timeout cases below. Run every case with
      `fiji_macro_run`; verify optional `warnings` separately from `errors`.
      A completed run with only known non-fatal diagnostics reports
      `status: "finished_with_warnings"`; actionable failures report
      `status: "finished_with_errors"`. Do not bypass the Script Editor with
      direct ImageJ macro execution.

This workflow keeps the recorded command syntax grounded in the Fiji instance
under test while allowing the Script Editor, ImageJ Log, and UI dialogs to be
inspected together.

- [ ] Successful image-processing macro with `print()`.
- [ ] A dialog-paused macro returns `blocked_by_dialog`, a `run_id`, and dialog
      details. `fiji_macro_run_status` reports the same paused run without
      clicking; after `fiji_ui_dialog_respond`, status eventually becomes a
      completed result. Include `showMessage` to cover its blank-title modal:
      target its button with `fiji_ui_controls_read` and
      `fiji_ui_control_interact` using `window_title: ""` plus the dialog class.
- [ ] No-image failure: run an image-dependent command without an open image
      and verify the error and any blocking dialog.
- [ ] Malformed macro syntax: verify the actual macro error rather than only a
      generic Script Editor failure.
- [ ] Macro error after partial image processing: verify that the partial
      image state and the later error are both observable.
- [ ] Command invoking `Close All`: when possible, first create a disposable
      dirty or unsaved image to exercise the confirmation path. If Fiji shows a
      confirmation dialog, verify its title, message, buttons, and modal state
      with `fiji_ui_dialogs_read`; when proceeding is intentional, respond with
      `fiji_ui_dialog_respond` using the exact title and button, then verify
      that the dialog state changed. If there is no dirty or unsaved state, the
      command may proceed without a dialog; treat that as a valid result rather
      than a failed confirmation test.
- [ ] Console exception: trigger a macro exception or error after `print()`
      output and compare the Script Editor, ImageJ Log, and SciJava results.
- [ ] Long-running macro: run a macro longer than 30 seconds and verify the
      initial result reports `status: "running"`, `wait_expired: true`, and a
      `run_id`; verify that wait expiry
      does not populate `errors` or cancel the Script Editor task. Poll the run
      until it reaches a terminal result.

## Commands

- [ ] Use `fiji_command_search` to find a known command, verify runnable results
      include `command_id`, `name`, and `menu_path` (while non-menu modules omit
      `command_id`), and run it with `fiji_command_run` using that `command_id`;
      verify `status: "success"`, `executed_command` metadata (`command_id`,
      `name`, `menu_path`), and an optional changes-only `environment_impact`
      report. Also verify that an unknown or blank `command_id` returns an error
      recommending `fiji_command_search`.
- [ ] Run a command that opens an image and verify `changes.images_opened` and
      the active-image metadata.
- [ ] Run a command that changes or closes an image and verify
      `changes.images_changed` or `changes.images_closed`; for in-place pixel
      edits, verify final `changes.pixel_changes: "changed"` and captured
      `pixel_hash_status` values. For large or lazy images, verify sampled or
      skipped hashes produce `pixel_changes: "inconclusive"`.
- [ ] Run a measurement command and verify the Results table row/heading
      metadata in `changes.results_table`.
- [ ] Run a command that emits ImageJ or SciJava log output and verify the
      corresponding log delta in `environment_impact`.
- [ ] Search for `File > New > Image...` with `fiji_command_search`, run its
      `command_id` with `fiji_command_run`, and verify the initial result
      reports `status: "blocked_by_dialog"`, a `run_id`, the New Image dialog
      details, and recommendations for `fiji_ui_dialog_respond` or
      `fiji_ui_dialog_close`. Call `fiji_command_run_status` without interacting
      and verify the command is still blocked. Respond with the exact observed
      dialog title and button, then poll the status until a terminal result and
      verify the final image and `environment_impact`.

## ImageJ Data Objects

These read-only tools inspect common ImageJ data objects directly. Use a live
Fiji instance with the ImageJ legacy layer active.

- [ ] Results Table: create at least one measurement row, call
      `fiji_results_read`, and verify `row_count`,
      `column_count`, `columns`, and `rows`. Confirm the returned row values
      and headings match the visible Results Table.
- [ ] Results Table empty state: clear or reset the table, call
      `fiji_results_read`, and verify it returns `{}`.
- [ ] ROI Manager: open the ROI Manager, add at least two named ROIs, and call
      `fiji_rois_read`. Verify `present`, `count`, and each ROI's
      `roi_index`, `name`, `selected`, `type`, and `bounds` fields. Verify each
      bounding box contains `x`, `y`, `width`, and `height`.
- [ ] ROI Manager details: call `fiji_rois_read_details` with a valid ROI
      index and verify the returned `shape`, `bounds`, and `coordinates`.
      Call it with an invalid index and verify that it returns a useful error.
- [ ] ROI Manager selection: call `fiji_rois_select` with a valid zero-based
      index and verify the selected `roi_index`, `selected`, and
      `applied_to_active_image` state. With an active image, verify the ROI is
      restored there and any reported slice change is expected.
- [ ] ROI Manager unavailable state: close the ROI Manager, call
      `fiji_rois_read`, and verify it reports `present: false` without empty
      `count` or `rois` fields.

## System Information

- [ ] Call `fiji_system_read` and verify it returns ImageJ 1.x and application
      versions, the Java version, JVM memory values in bytes, and operating
      system name, version, and architecture. Verify `active_update_sites`
      contains the enabled sites with their names and URLs.
- [ ] Call `fiji_system_list_update_sites` with no arguments and verify it
      returns `active_only: true`, `total_update_sites`, and only active sites
      (each containing `active`, `name`, and `url`). Call it again with
      `active_only: false` and a case-insensitive `name_filter` (such as a known
      inactive site name) and verify that `active_only: false`, `name_filter`,
      and matching inactive entries are returned without dumping the full
      catalog.