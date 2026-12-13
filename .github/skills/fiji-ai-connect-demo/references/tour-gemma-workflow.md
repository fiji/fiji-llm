# Tour 4. Chat tour, local Gemma4 Blobs analysis, macro export, and reset

Walk through Fiji Chat's in-app onboarding, run a local Blobs count with `Gemma4 S (12B)`, export an `.ijm` macro to the Script Editor, and reset between visitors.

## Stop 4a. Chat UI tour and inspect mode (45 s)

1. Confirm `"Fiji Chat"` is open via `fiji_ui_controls_read(window_title: "Fiji Chat")`.
2. Click **Explain chat components** to start the 13-step tour.
3. Step through 2 popups using blank-title targeting (because `fiji_ui_dialog_respond` rejects blank titles):
   - Call `fiji_ui_controls_read(window_title: "", window_class_name: "javax.swing.JDialog")` and pause 1 to 2 seconds on **Configure Chat Button (1 of 13)**.
   - Click **Next** via `fiji_ui_control_interact` (`window_title: ""`, `window_class_name: "javax.swing.JDialog"`).
   - Pause on **Image Privacy (2 of 13)** and explain that cloud models obey the privacy toggle while local models keep pixels on the laptop.
   - Click **Stop** on the blank-titled `JDialog`.
4. Demonstrate **Inspect chat components** mode.
   - Click **Inspect chat components** to highlight controls and open the **Inspect Mode** callout.
   - Click one highlighted control (such as **Explain chat components** or **Local AI in use**) to show its callout without firing its real action.
   - Click **Exit inspect mode** to turn Inspect Mode off.

### Pass / Fail (Stop 4a)

- **Pass.** Step 1 (**Configure Chat Button (1 of 13)**) and Step 2 (**Image Privacy (2 of 13)**) appeared in order, **Stop** closed the tour popup (`fiji_ui_controls_read(window_title: "", window_class_name: "javax.swing.JDialog")` finds no tour dialog), clicking a control in Inspect Mode showed its callout without firing its underlying action, and **Exit inspect mode** left `inspectButton` unselected.
- **Fail.** The tour dialog failed to open, advance, or close; an inspect click fired the control's real action; or Inspect Mode remains active.
- **Recovery.** Click **Stop** or **Exit inspect mode**, verify clean `"Fiji Chat"` state with `fiji_ui_controls_read`, and report what failed.

## Stop 4b. Count objects in Blobs with local Gemma4 S (12B) (45 to 60 s)

Use `Make Binary` in the prompt rather than `Auto Threshold` (which defaults to `Try all` and opens a `Montage` window).

1. Call `fiji_ui_controls_read(window_title: "Fiji Chat")`. Confirm `Gemma4 S (12B)` is active and `inputArea.enabled` is `true`. Click **Start a new conversation** if enabled so chat starts clean.
2. Send this prompt in `inputArea` (`action: "set_text"`) and click **Send message** (`sendStopButton`):
   ```text
   Open the Blobs sample image, run Make Binary, and count the objects with Analyze Particles.
   ```
3. Narrate during the run (about 41 seconds warm on Apple Silicon on battery): `Gemma4 S (12B)` runs locally with zero cloud calls, searches Fiji commands, opens `blobs.gif`, binarizes it, and runs **Analyze Particles...**.
4. Poll `fiji_ui_controls_read(window_title: "Fiji Chat")` every 10 to 15 seconds until streaming finishes: `inputArea.enabled` is `true`, `sendStopButton.text` is `"Send message"`, and `ThinkingIndicator` is absent. Do not check `sendStopButton.enabled`, which stays `true` as `"Interrupt the assistant"` during streaming.
5. Verify real outputs before narrating the result.
   - Read the newest `ChatMessagePanel$EdtTextPane` reply.
   - Optionally click the collapsed `ActivityLog` toggle (`▸ Thoughts and ...`) to show Gemma4's recorded tool calls, then collapse it again.
   - Call `fiji_image_list` and `fiji_results_read`.

### Pass / Fail (Stop 4b)

- **Pass.** Streaming finished cleanly (`inputArea.enabled == true`, `sendStopButton.text == "Send message"`, no `ThinkingIndicator`); `fiji_image_list` includes `blobs.gif` and no `Montage` window; `fiji_results_read` returns `row_count: 64`; and the assistant reply confirms completion without contradicting `64`. (Do not prompt `Gemma4 S (12B)` to read all `Results` rows directly, because unpaginated 64-row JSON stalls local 12B prefill; verify `row_count: 64` from the teacher's `fiji_results_read` call.)
- **Fail.** Model stalls past 90 seconds, an unresolved modal dialog blocks execution, `blobs.gif` is missing or a `Montage` opened, `fiji_results_read` is missing or has `row_count != 64`, or the reply contradicts `fiji_results_read`.
- **Recovery.** Click `"Interrupt the assistant"` if looping, inspect `fiji_ui_dialogs_read`, state the actual observed count or error (never claim `64` without observing it), and ask whether to `reset` or retry.

## Stop 4c. Convert to a reusable ImageJ macro (35 to 45 s)

1. Enter this prompt in `inputArea` and click **Send message**:
   ```text
   Convert those steps into a reusable ImageJ macro (.ijm) in the Script Editor.
   ```
2. Narrate during the run (about 31 seconds warm on battery): Fiji AI Connect produces standard `.ijm` macros and Fiji scripts that labs can read, version-control, share, and run without an LLM.
3. Wait until `inputArea.enabled` is `true`, `sendStopButton.text` is `"Send message"`, and `ThinkingIndicator` is absent.
4. Verify the generated script with `fiji_script_list` and `fiji_script_read_content`, summarize the macro lines, and deliver the 20-second wrap-up from `SKILL.md`.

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

### Pass / Fail (`reset`)

- **Pass.** `fiji_image_list` is empty; `fiji_ui_windows_read` shows no `Results`, `ROI Manager`, `Recorder`, `TextEditor`, or `"Fiji Chat"` frame; and `"Fiji Chat..."` (`javax.swing.JDialog`) is visible.
- **Fail.** Any sample image, save dialog, demo window, or `"Fiji Chat"` frame remains open, or `"Fiji Chat..."` is not visible.
- **Recovery.** Inspect `fiji_ui_dialogs_read` and `fiji_ui_windows_read`, dismiss the remaining dialog or window explicitly, and re-verify.
