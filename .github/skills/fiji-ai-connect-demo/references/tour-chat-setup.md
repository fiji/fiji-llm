# Tour 3. Fresh Fiji Chat model and provider selector

Show how Fiji Chat compares cloud providers and local open-weight models before starting a chat. Target time is 45 seconds.

## Procedure

1. Open the fresh `"Fiji Chat..."` selector dialog.
   - Call `fiji_ui_windows_read`.
   - If `"Fiji Chat..."` (`javax.swing.JDialog`) is visible, skip to step 2.
   - If `"Fiji Chat"` (`javax.swing.JFrame`) is open, call `fiji_ui_controls_read(window_title: "Fiji Chat")` and click the top-right model gear button (`configureChatButton`) with `fiji_ui_control_interact`. Clicking that button clears `AUTO_RUN`, closes `"Fiji Chat"`, and opens `"Fiji Chat..."`.
   - If neither window is open, search with `fiji_command_search(query: "Fiji Chat")` and run **Help > Assistants > Fiji Chat...** with `fiji_command_run`. Keep the returned `run_id` if `status` is `"blocked_by_dialog"`. If `"Fiji Chat"` opens directly because `AUTO_RUN` was saved, click the top-right gear button to reopen `"Fiji Chat..."`.
2. Inspect the selector dialog using its exact title with ellipsis (`"Fiji Chat..."`, not `"Fiji Chat"`).
   - Call `fiji_ui_controls_read(window_title: "Fiji Chat...")`.
   - Note the `component_path` for **AI Service**, **Chat Model**, and **OK**.
3. Compare cloud and local options (optional 10-second contrast beat).
   - Select `Gemini` or `ChatGPT` in **AI Service** to show the **Cloud AI service** privacy notice and **Relative API Cost** meter, then pause 1 to 2 seconds.
   - Select `Gemma4 (Ollama)` in **AI Service** using its exact index from the snapshot, usually `0`.
   - Point out that the notice switches to "Local AI service. Models run on your hardware. All data and messages stay on your computer." and the meter switches to **Relative Local Demand**.
4. Select `S (12B)` in **Chat Model**. Switching **AI Service** back to `Gemma4 (Ollama)` resets **Chat Model** to its first item (`XS (4B)`), so always verify the selection after step 3.
   - Read the updated **Chat Model** items from the interaction response or re-run `fiji_ui_controls_read(window_title: "Fiji Chat...")`.
   - Match `"S (12B)"` by value rather than hardcoding an index, and select it if not already selected.
5. Launch Fiji Chat.
   - Click **OK** with `fiji_ui_control_interact` or `fiji_ui_dialog_respond("Fiji Chat...", "OK")`.
   - If you opened the selector with `fiji_command_run`, poll `fiji_command_run_status` until `status` is `"success"`.
   - If `"ImageJ2"` (`ij.gui.GenericDialog`) asks to confirm downloading a remote model, click `"  OK  "` with `fiji_ui_dialog_respond` and wait for `TaskProgressFrame` to finish and open `"Fiji Chat"`.
6. Wait for initialization before typing.
   - Call `fiji_ui_controls_read(window_title: "Fiji Chat")`.
   - The `inputArea` (`FijiAssistantChat$3`) stays disabled for about 1 second after clicking **OK** while the assistant initializes. Re-read once if `enabled` is `false` before starting Stop `4a` or `4b`.
