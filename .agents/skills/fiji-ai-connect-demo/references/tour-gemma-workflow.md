# Tour 4. Chat tour, local Gemma4 Blobs analysis, macro export, and reset

Walk through Fiji Chat's in-app onboarding, run a local Blobs count with `Gemma4 S (12B)`, export an `.ijm` macro to the Script Editor, and reset between visitors.

## Stop 4a. Chat UI tour and inspect mode (45 s)

When `fiji-presenter` is connected, set `present_caption(step: "Stop 4a", text: "In-app 13-step tour and safe Inspect Mode")`, call `present_stage_fiji(raise_window: "Fiji Chat")` first so tour popups open inside the left 65% stage, and use `present_point_and_interact` on button centers so glide, arrival ring, and click run in one turn. Do not add standalone 1 to 2 second `present_wait` turns between clicks in `guided` mode because each LLM turn already gives visitors time to read the callout. Narrate 1 to 2 sentences before each click.

1. Confirm `"Fiji Chat"` control bounds via `fiji_ui_controls_read(window_title: "Fiji Chat")` (reuse bounds already read at the end of Stop `3` if `"Fiji Chat"` has not moved).
2. Click **Explain chat components** with `present_point_and_interact` (or `fiji_ui_control_interact`) to start the 13-step tour.
3. Step through 2 popups using blank-title targeting (because `fiji_ui_dialog_respond` rejects blank titles):
   - Call `fiji_ui_controls_read(window_title: "", window_class_name: "javax.swing.JDialog")` to confirm **Configure Chat Button (1 of 13)** and get **Next** bounds.
   - Click **Next** via `present_point_and_interact` (`window_title: ""`, `window_class_name: "javax.swing.JDialog"`).
   - Call `fiji_ui_controls_read(window_title: "", window_class_name: "javax.swing.JDialog")` to confirm **Image Privacy (2 of 13)** and get **Stop** bounds, and explain that cloud models obey the privacy toggle while local models keep pixels on the laptop.
   - Click **Stop** on the blank-titled `JDialog` and confirm `target_window_visibility.after == false` in the returned `snapshot.changes`.
4. Demonstrate **Inspect chat components** mode.
   - Toggle **Inspect chat components** (`action: "set_checked"`, `checked: true`) with `present_point_and_interact` to highlight controls and open the **Inspect Mode** callout.
   - Click one uncovered highlighted control (such as **Explain chat components**) with `present_point_and_interact` (`action: "click"`) to show its callout without firing its real action.
   - Click **Exit inspect mode** (`action: "click"`) with `present_point_and_interact` to turn Inspect Mode off and confirm `selected: false` in `snapshot.changes`.

### Pass / Fail (Stop 4a)

- **Pass.** Step 1 (**Configure Chat Button (1 of 13)**) and Step 2 (**Image Privacy (2 of 13)**) appeared in order, **Stop** closed the tour popup (`target_window_visibility.after == false` in `snapshot.changes` or no visible blank-titled `javax.swing.JDialog`), clicking a control in Inspect Mode showed its callout without firing its underlying action, and **Exit inspect mode** left `inspectButton` unselected.
- **Fail.** The tour dialog failed to open, advance, or close; an inspect click fired the control's real action; or Inspect Mode remains active.
- **Recovery.** Click **Stop** or **Exit inspect mode**, verify clean `"Fiji Chat"` state with `fiji_ui_controls_read`, and report what failed.

### Checkpoint (`guided` mode)

After confirming **Pass**, pause and ask: "Ready to watch local Gemma4 analyze a live sample image on battery power?" Present clickable options when supported (`Continue to Stop 4b`, `Branch to Update Site (1)`, `Branch to MCP Server (2)`, `Reset`) or show the single-token menu. In `auto` mode, call `present_wait(ms: 1800)` if available and continue to Stop `4b`.

## Stop 4b. Count objects in Blobs with local Gemma4 S (12B) (45 to 60 s)

Use `Make Binary` in the prompt rather than `Auto Threshold` (which defaults to `Try all` and opens a `Montage` window). When `fiji-presenter` is connected, set `present_caption(step: "Stop 4b", text: "Running local Gemma4 S (12B) on Blobs (zero cloud calls)")` before sending the prompt, and call `present_stage_fiji(raise_window: "Results")` after completion so `blobs.gif` and `Results` sit visibly beside `"Fiji Chat"`.

1. Confirm `Gemma4 S (12B)` is active and `inputArea.enabled` is `true` (reuse bounds from the previous turn if `"Fiji Chat"` stayed open and clean; click **Start a new conversation** if enabled).
2. Set this prompt in `inputArea` (`fiji_ui_control_interact` with `action: "set_text"`, no separate pointer glide needed for typing), then click **Send message** (`sendStopButton`) with `present_point_and_interact` (or `fiji_ui_control_interact`):
   ```text
   Open the Blobs sample image, run Make Binary, and count the objects with Analyze Particles.
   ```
3. Narrate during the run (about 35 to 55 seconds warm on Apple Silicon on battery): `Gemma4 S (12B)` runs locally with zero cloud calls, searches Fiji commands, opens `blobs.gif`, binarizes it, and runs **Analyze Particles...**.
4. Wait and poll `fiji_ui_controls_read(window_title: "Fiji Chat")` in single `present_wait(ms: 20000)` beats (then `15000 ms` if still running, instead of chaining `5000 ms` calls) until streaming finishes: `inputArea.enabled` is `true`, `sendStopButton.text` is `"Send message"`, and `ThinkingIndicator` is absent. Do not check `sendStopButton.enabled`, which stays `true` as `"Interrupt the assistant"` during streaming.
5. Verify real outputs before narrating the result (bundle `fiji_image_list`, `fiji_results_read`, and `present_stage_fiji(raise_window: "Results")` in one turn).
   - Read the newest `ChatMessagePanel$EdtTextPane` reply.
   - Optionally click the collapsed `ActivityLog` toggle (`▸ Thoughts and ...`) to show Gemma4's recorded tool calls, then collapse it again.
   - Confirm `blobs.gif` in `fiji_image_list` and `row_count: 64` in `fiji_results_read`.

### Pass / Fail (Stop 4b)

- **Pass.** Streaming finished cleanly (`inputArea.enabled == true`, `sendStopButton.text == "Send message"`, no `ThinkingIndicator`); `fiji_image_list` includes `blobs.gif` and no `Montage` window; `fiji_results_read` returns `row_count: 64`; and the assistant reply confirms completion without contradicting `64`. (Do not prompt `Gemma4 S (12B)` to read all `Results` rows directly, because unpaginated 64-row JSON stalls local 12B prefill; verify `row_count: 64` from the teacher's `fiji_results_read` call.)
- **Fail.** Model stalls past 90 seconds, an unresolved modal dialog blocks execution, `blobs.gif` is missing or a `Montage` opened, `fiji_results_read` is missing or has `row_count != 64`, or the reply contradicts `fiji_results_read`.
- **Recovery.** Click `"Interrupt the assistant"` if looping, inspect `fiji_ui_dialogs_read`, state the actual observed count or error (never claim `64` without observing it), and ask whether to `reset` or retry.

### Checkpoint (`guided` mode)

After confirming **Pass**, state the verified count (`64` rows in `Results`) and ask: "Would you like to turn those chat steps into a reusable ImageJ macro next?" Present clickable options when supported (`Continue to Stop 4c`, `Expand tool trace`, `Reset`) or show the single-token menu. In `auto` mode, call `present_wait(ms: 1800)` if available and continue to Stop `4c`.

## Stop 4c. Convert to a reusable ImageJ macro (35 to 45 s)

When `fiji-presenter` is connected, set `present_caption(step: "Stop 4c", text: "Exporting the workflow to a reusable .ijm macro in the Script Editor")` before sending, and call `present_stage_fiji(raise_window: ".ijm")` once the tab opens so visitors see the macro beside `"Fiji Chat"`.

1. Set this prompt in `inputArea` (`fiji_ui_control_interact` with `action: "set_text"`, bundled with `present_stage_fiji(raise_window: "Fiji Chat")` and `present_caption`), then click **Send message** with `present_point_and_interact` (or `fiji_ui_control_interact`):
   ```text
   Convert those steps into a reusable ImageJ macro (.ijm) in the Script Editor.
   ```
2. Narrate during the run (about 18 to 31 seconds warm on battery): Fiji AI Connect produces standard `.ijm` macros and Fiji scripts that labs can read, version-control, share, and run without an LLM.
3. Wait with one `present_wait(ms: 15000)` beat (then `10000 ms` if still running) and poll `fiji_ui_controls_read(window_title: "Fiji Chat")` bundled with `fiji_script_list` until `inputArea.enabled` is `true`, `sendStopButton.text` is `"Send message"`, and `ThinkingIndicator` is absent.
4. Bundle `fiji_script_read_content`, `present_stage_fiji(raise_window: ".ijm")`, and the wrap-up `present_caption` in one turn, summarize the macro lines, and deliver the 20-second wrap-up from `SKILL.md`.

### Pass / Fail (Stop 4c)

- **Pass.** Streaming finished cleanly, `fiji_script_list` shows an open `.ijm` tab in the Script Editor, and `fiji_script_read_content` contains all three workflow steps (`Blobs`, `Make Binary`, and `Analyze Particles`) in valid ImageJ macro syntax.
- **Fail.** No `.ijm` tab opened, the script is empty or written in another language, or one of the three workflow commands is missing.
- **Recovery.** Report what `fiji_script_list` and `fiji_script_read_content` returned, and ask whether to send one follow-up fix prompt to Gemma4 or move to wrap-up.

## Reset flow (about 10 s)

1. Run **File > Close All** via `fiji_command_search(query: "Close All")` and `fiji_command_run` to close images without save prompts.
2. Call `fiji_ui_windows_read` and close remaining demo windows one at a time.
   - **Results.** Call `fiji_ui_window_close(window_title: "Results")`; on `"(Fiji Is Just) ImageJ"` ("Save ... measurements?"), respond `"Don't Save"` and poll `fiji_ui_window_close_status`.
   - **Script Editor (`org.scijava.ui.swing.script.TextEditor`).** Close by exact `window_title` (unsaved tabs start with `*`); on `"Save Changes?"`, respond `"No"` and poll `fiji_ui_window_close_status`.
   - **Recorder.** Call `fiji_macro_close_recorder`.
   - **ROI Manager.** Call `fiji_ui_window_close(window_title: "ROI Manager")`.
3. If `"Fiji Chat"` (`javax.swing.JFrame`) is open, click `configureChatButton` to reopen `"Fiji Chat..."`.
4. When `fiji-presenter` is connected, call `present_caption(text: "")` to clear the banner and `present_stage_fiji(raise_window: "Fiji Chat...")` so the fresh selector is centered in the left stage for the next visitor.
5. In the reset completion message, remind the presenter to run `/compact` (or start a fresh chat) before the next visitor so conversation context stays small and per-turn latency stays fast.

### Pass / Fail (`reset`)

- **Pass.** `fiji_image_list` is empty; `fiji_ui_windows_read` shows no `Results`, `ROI Manager`, `Recorder`, `TextEditor`, or `"Fiji Chat"` frame; and `"Fiji Chat..."` (`javax.swing.JDialog`) is visible.
- **Fail.** Any sample image, save dialog, demo window, or `"Fiji Chat"` frame remains open, or `"Fiji Chat..."` is not visible.
- **Recovery.** Inspect `fiji_ui_dialogs_read` and `fiji_ui_windows_read`, dismiss the remaining dialog or window explicitly, and re-verify.
