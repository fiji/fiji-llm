# Tour 3. Fresh Fiji Chat model and provider selector

Show how Fiji Chat compares cloud providers and local open-weight models before starting a chat. Target time is 45 seconds.

## Procedure

Narrate 1 to 2 short sentences before each selector change. When `fiji-presenter` is connected, call `present_caption(step: "Stop 3", text: "Comparing cloud APIs with local Gemma4 S (12B) in Fiji Chat")`, call `present_stage_fiji` after opening `"Fiji Chat..."` and `"Fiji Chat"`, and use `present_point_and_interact` on control centers so each glide, arrival ring, and click runs in one turn. Do not insert standalone 1 to 2 second `present_wait` turns between selector changes in `guided` mode because LLM turn latency already gives visitors a viewing pause.

1. Open the `"Fiji Chat..."` selector dialog (note the trailing ellipsis).
   - Call `fiji_ui_windows_read`.
   - If `"Fiji Chat..."` (`javax.swing.JDialog`) is already visible, go to step 2.
   - If `"Fiji Chat"` (`javax.swing.JFrame`) is open, call `fiji_ui_controls_read(window_title: "Fiji Chat")` and click the top-right model gear button (`configureChatButton`). That clears `AUTO_RUN`, closes `"Fiji Chat"`, and opens `"Fiji Chat..."`.
   - If neither is open, run **Help > Assistants > Fiji Chat...** via `fiji_command_search(query: "Fiji Chat")` and `fiji_command_run` (keep `run_id` if `blocked_by_dialog`). If `"Fiji Chat"` opens directly because `AUTO_RUN` was saved, click the model gear button.
2. Call `fiji_ui_controls_read(window_title: "Fiji Chat...")` to get `component_path` for **AI Service**, **Chat Model**, and **OK**.
3. Contrast cloud and local models (optional 10-second beat).
   - Select `Gemini` or `ChatGPT` in **AI Service** with `present_point_and_interact` (or `fiji_ui_control_interact`) to show the **Cloud AI service** privacy notice and **Relative API Cost** meter.
   - Select `Gemma4 (Ollama)` in **AI Service** and highlight the local privacy notice ("All data and messages stay on your computer") and **Relative Local Demand** meter.
4. Select `"S (12B)"` in **Chat Model** by matching its label, not a hardcoded index. Switching **AI Service** back to `Gemma4 (Ollama)` resets **Chat Model** to `XS (4B)`, so verify `"S (12B)"` is selected from the returned `snapshot.changes` (or a follow-up `fiji_ui_controls_read` if `snapshot.changes` is absent) before clicking **OK**.
5. Click **OK** with `present_point_and_interact` (or `fiji_ui_control_interact` / `fiji_ui_dialog_respond("Fiji Chat...", "OK")`).
   - If launched via `fiji_command_run`, poll `fiji_command_run_status` until `"success"`.
   - If `"ImageJ2"` (`ij.gui.GenericDialog`) asks to confirm downloading the model, click `"  OK  "` with `fiji_ui_dialog_respond` and wait for `TaskProgressFrame` to finish.
6. Call `present_stage_fiji(raise_window: "Fiji Chat")` and `fiji_ui_controls_read(window_title: "Fiji Chat")` (polling only if `"Fiji Chat"` is not ready yet) until `inputArea.enabled` is `true` and `ThinkingIndicator` is absent (typically under 1 second when warm).

## Pass / Fail

- **Pass.** `"Fiji Chat"` (`javax.swing.JFrame`) is open, the top-right model button shows `Gemma4 S (12B)`, `inputArea.enabled` is `true`, and `ThinkingIndicator` is absent.
- **Fail.** `"Fiji Chat..."` did not open, the model button shows `XS (4B)` or another model instead of `Gemma4 S (12B)`, a download or error dialog stays open, or `inputArea.enabled` stays `false`.
- **Recovery.** Check `fiji_ui_dialogs_read` (confirm any `"ImageJ2"` download prompt if appropriate). If the wrong model opened, click `configureChatButton` to reopen `"Fiji Chat..."` and select `S (12B)` once; otherwise report the blocker.

## Checkpoint (`guided` mode)

After confirming **Pass**, pause and ask one short question (for example: "Any questions on local vs. cloud privacy before we inspect the chat controls?"). Present clickable options when supported (`Continue to Stop 4a`, `Branch to Update Site (1)`, `Branch to MCP Server (2)`, `Reset`) or show the single-token menu. In `auto` mode, call `present_wait(ms: 1800)` if available and continue to Stop `4a`.
