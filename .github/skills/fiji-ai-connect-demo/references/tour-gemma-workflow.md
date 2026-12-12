# Tour 4. Chat tour, local Gemma4 Blobs analysis, macro export, and reset

Walk visitors through Fiji Chat's built-in onboarding, run a local Blobs analysis with `Gemma4 S (12B)`, convert that analysis into an ImageJ macro in the Script Editor, and reset cleanly between visitors.

## Stop 4a. Chat UI tour and inspect mode (45 s)

1. Confirm `"Fiji Chat"` is open with `fiji_ui_controls_read(window_title: "Fiji Chat")`.
2. Start the 13-step built-in tour by clicking **Explain chat components** with `fiji_ui_control_interact`.
3. Step through 2 to 3 popups using blank-title window targeting, because `fiji_ui_dialog_respond` rejects blank titles.
   - Call `fiji_ui_controls_read(window_title: "", window_class_name: "javax.swing.JDialog")`.
   - Pause 1 to 2 seconds on Step 1 (**Configure Chat Button (1 of 13)**).
   - Click **Next** with `fiji_ui_control_interact` using `window_title: ""` and `window_class_name: "javax.swing.JDialog"`.
   - Pause on Step 2 (**Image Privacy (2 of 13)**) and explain that hosted models respect the image privacy toggle while local models keep pixels on the laptop.
   - Optionally click **Next** once more for Step 3, then click **Stop** on the blank-titled `JDialog`.
4. Demonstrate on-demand **Inspect chat components** mode.
   - Click **Inspect chat components** with `fiji_ui_control_interact` to highlight chat controls and open the **Inspect Mode** callout.
   - Click one highlighted control (such as **Explain chat components** or **Local AI in use**) to show its callout without triggering the underlying button action.
   - Click **Exit inspect mode** to turn Inspect Mode off before starting Stop `4b`.

## Stop 4b. Count objects in Blobs with local Gemma4 S (12B) (45 to 60 s)

Use `Make Binary` in the demo prompt instead of `Auto Threshold`. `Auto Threshold` defaults to `Try all` and produces a `Montage` image instead of thresholding `blobs.gif`.

1. Call `fiji_ui_controls_read(window_title: "Fiji Chat")`.
   - Confirm the model gear button shows `Gemma4 S (12B)` and `inputArea` (`FijiAssistantChat$3`) has `enabled: true`.
   - If **Start a new conversation** is enabled, click it first so the demo starts on a clean welcome screen.
2. Enter and send the Blobs prompt.
   - Call `fiji_ui_control_interact` with `action: "set_text"` on `inputArea`:
     ```text
     Open the Blobs sample image, run Make Binary, and count the objects with Analyze Particles.
     ```
   - Click **Send message** (`sendStopButton`).
3. Narrate while local `Gemma4 S (12B)` runs, about 41 seconds warm on Apple Silicon on battery.
   - Explain that `Gemma4 S (12B)` runs locally on the laptop with zero cloud calls. It searches Fiji commands, opens `blobs.gif`, binarizes the image, and runs **Analyze Particles...**.
4. Wait for completion without spamming tool calls.
   - Poll `fiji_ui_controls_read(window_title: "Fiji Chat")` every 10 to 15 seconds, or use a timer if your client provides one.
   - Streaming is complete when `inputArea.enabled` returns to `true`, `sendStopButton.text` returns to `"Send message"`, and `ThinkingIndicator` is absent. Do not check `sendStopButton.enabled`, because it stays `true` as `"Interrupt the assistant"` during streaming.
5. Verify real Fiji outputs before reporting the result.
   - Read the assistant reply HTML from the newest `ChatMessagePanel$EdtTextPane`.
   - Optionally click the collapsed `ActivityLog` toggle button (`▸ Thoughts and ...`) with `fiji_ui_control_interact` to show visitors Gemma4's recorded reasoning and tool calls, then click it again to collapse.
   - Call `fiji_image_list` (expect `blobs.gif`) and `fiji_results_read` (expect `row_count: 64`).
   - If a modal dialog blocks execution, inspect it with `fiji_ui_dialogs_read` before continuing.
   - Report the observed count (64 objects) and invite a quick question before Stop `4c`.

## Stop 4c. Convert to a reusable ImageJ macro (35 to 45 s)

1. Enter and send the macro prompt in `"Fiji Chat"`.
   - Call `fiji_ui_control_interact` with `action: "set_text"` on `inputArea`:
     ```text
     Convert those steps into a reusable ImageJ macro (.ijm) in the Script Editor.
     ```
   - Click **Send message**.
2. Narrate while `Gemma4 S (12B)` writes the macro, about 31 seconds warm on battery.
   - Explain that Fiji AI Connect outputs standard `.ijm` macros and Fiji scripts instead of a custom AI workflow format. Scientists can save, version-control, share, and run the file without an LLM.
3. Wait until `inputArea.enabled` returns to `true` and `sendStopButton.text` returns to `"Send message"`.
4. Verify the generated macro.
   - Call `fiji_script_list` to confirm the Script Editor opened an active `.ijm` tab.
   - Call `fiji_script_read_content` to inspect the generated Blobs, `Make Binary`, and `Analyze Particles...` commands.
   - Read the script name, summarize the macro lines, and deliver the 20-second wrap-up from the active audience guide.

## Reset flow (about 10 s)

Run these steps between visitors to return Fiji to the clean `"Fiji Chat..."` selector.

1. Close all open sample images without save prompts.
   - Call `fiji_command_search(query: "Close All")` and run **File > Close All** with `fiji_command_run`.
2. Call `fiji_ui_windows_read` and close leftover windows one at a time.
   - **Results (`window_title: "Results"`).** Call `fiji_ui_window_close(window_title: "Results")`. When `blocked_by_dialog` reports `"(Fiji Is Just) ImageJ"` ("Save ... measurements?"), call `fiji_ui_dialog_respond("(Fiji Is Just) ImageJ", "Don't Save")` and poll `fiji_ui_window_close_status`.
   - **Script Editor (`window_class_name: "org.scijava.ui.swing.script.TextEditor"`).** Call `fiji_ui_window_close` on its exact `window_title` (unsaved tabs start with `*`). When `blocked_by_dialog` reports `"Save Changes?"`, call `fiji_ui_dialog_respond("Save Changes?", "No")` and poll `fiji_ui_window_close_status`.
   - **Macro Recorder (`window_title: "Recorder"`).** Call `fiji_macro_close_recorder`.
   - **ROI Manager (`window_title: "ROI Manager"`).** Call `fiji_ui_window_close(window_title: "ROI Manager")`.
3. Reset Fiji Chat to the fresh selector.
   - If `"Fiji Chat"` (`javax.swing.JFrame`) is open, call `fiji_ui_controls_read(window_title: "Fiji Chat")` and click the top-right model gear button (`configureChatButton`) with `fiji_ui_control_interact`.
   - Confirm `"Fiji Chat..."` (`javax.swing.JDialog`) is visible with `fiji_ui_windows_read`.
