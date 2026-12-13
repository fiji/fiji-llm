# Pre-flight checklist for the live demo

Complete these checks 15 to 20 minutes before a live session so local `Gemma4 S (12B)` stays warm, Fiji windows stay clean, and you can switch offline without losing momentum.

## 1. Power, battery, and notifications

1. Charge the MacBook Pro to 100% before unplugging for battery operation.
2. Open **System Settings > Battery** and set **Low Power Mode** to **Never** (or **Only on Power Adapter** off) so Apple Silicon GPU clocks do not throttle local inference.
3. Open **System Settings > Lock Screen** and set display turn-off on battery to at least **1 hour** so the screen stays awake between visitors. You can also run `caffeinate -di -t 5400` in a background terminal tab during the booth session to block display and idle sleep automatically.
4. Enable **Do Not Disturb** in Control Center to block banners during screen-side demos.

## 2. Keep Ollama and Gemma4 S (12B) warm

Ollama unloads idle models after 5 minutes by default. Set `OLLAMA_KEEP_ALIVE` to cover the full 60-minute session so each visitor sees warm inference times (about 31 to 32 seconds for Blobs and 22 to 23 seconds for macro export) instead of a cold reload.

1. If you launch Ollama from the macOS app (`launchd`), set `OLLAMA_KEEP_ALIVE` before opening Ollama:
   ```bash
   launchctl setenv OLLAMA_KEEP_ALIVE 90m
   ```
   Quit and reopen the Ollama menu-bar app if it was already running so it picks up the new value.
2. If you launch Ollama from a terminal instead, start it with the environment variable set:
   ```bash
   OLLAMA_KEEP_ALIVE=90m ollama serve
   ```
3. Verify `Gemma4 S (12B)` is already downloaded locally (7.15 GB):
   ```bash
   ollama list
   ```
   Confirm `hf.co/google/gemma-4-12B-it-qat-q4_0-gguf:latest` appears in the output. If it is absent, open **Fiji Chat...**, choose **Gemma4 (Ollama)** and **S (12B)**, click **OK**, and confirm the download dialog while on reliable Wi-Fi.
4. Warm up the model once through Fiji Chat before the session starts:
   - Open **Help > Assistants > Fiji Chat...**, select **Gemma4 (Ollama)** and **S (12B)**, and click **OK**.
   - Send one short test prompt (or run one express loop) and wait for the reply so weights stay resident in unified memory.
   - Verify with `ollama ps` that `hf.co/google/gemma-4-12B-it-qat-q4_0-gguf:latest` is loaded and its `UNTIL` column exceeds the demo window.

## 3. Verify Fiji installation and update sites

1. Confirm `fiji_app_status` reports `ready: true`, `fiji_dir` points to the expected `Fiji-latest` installation (for example `/Applications/FijiLLM`), and `fiji_tools` is positive.
2. Call `fiji_system_list_update_sites(name_filter: "Fiji")` and confirm `Fiji AI Connect (Preview)` at `https://sites.imagej.net/Fiji-chat/` is `active: true` with no duplicate legacy `Fiji-chat` entry.
3. If an older installation has duplicate or stale update-site rows, shut down Fiji (`fiji_app_shutdown`), provision a clean `Fiji-latest` copy with `fiji-mcp`:
   ```bash
   node fiji-mcp/dist/fiji-mcp.mjs setup --data-dir /tmp/fiji-clean --update-site-name "Fiji AI Connect (Preview)"
   ```
   Then replace the target Fiji directory with `/tmp/fiji-clean/Fiji` and restart Fiji.

## 4. Pre-unlock the API key vault (optional)

Only needed if you plan to run Stop `2a` (`Manage API Keys...`) showing stored cloud keys directly. Local `Gemma4 (Ollama)` requires no API keys.

1. In Fiji, open **Help > Assistants > Manage API Keys...**.
2. Type the master password for `.fiji-llm/api-keys.kdbx` to unlock the vault for the current Fiji session (`fiji-mcp` blocks text entry into `JPasswordField` inputs by design).
3. Click **Cancel** to close the dialog while leaving the vault unlocked in memory.

## 5. Arrange split-screen layout and font zoom

Target the 16-inch MacBook Pro usable bounds (`1728 x 1007`, inside top menu bar `33 px` and bottom Dock `77 px`):

1. Position the Fiji toolbar, `"Fiji Chat..."` selector, and future image and Script Editor windows in the left 65% (`x=0, y=33, w=1123, h=1007`).
2. Position Antigravity (or your MCP teacher client) in the right 35% (`x=1123, y=33, w=605, h=1007`).
3. Zoom the chat client font with `Cmd+=` (typically 2 to 3 steps) so visitors standing 1 meter back can read prompts, single-token menu replies, and verification summaries.
4. Keep visual verification on `fiji_ui_screenshot` (`window_paint`), which runs offscreen without triggering macOS Screen Recording prompts.

## 6. Stage the starting state

1. Run `reset` from [tour-gemma-workflow.md](references/tour-gemma-workflow.md) (or verify manually) so:
   - `fiji_image_list` is empty.
   - No **Results**, **ROI Manager**, **Recorder**, **Script Editor**, or `"Fiji Chat"` frame is open.
   - `"Fiji Chat..."` (`javax.swing.JDialog`) is visible and ready for Stop `3`.
2. Open [references/human-fallback.md](references/human-fallback.md) in a background tab or printed sheet so you can read it immediately if conference Wi-Fi drops.

## 7. Switch to offline mode if Wi-Fi drops

If the cloud MCP controller stalls or disconnects during the event:

1. Say: "Wi-Fi just dropped, which lets us prove something better live. Fiji AI Connect runs local open-weight models offline on laptop battery power."
2. Leave Fiji and local Ollama running untouched.
3. Drive the same 3 to 4 minute loop directly in Fiji using [references/human-fallback.md](references/human-fallback.md) (Steps 1 through 5 and the 10-second manual reset).
4. If a visitor asks about installation while offline, explain the `Fiji AI Connect (Preview)` update site (`https://sites.imagej.net/Fiji-chat/`) rather than opening **Help > Update...**, which requires network access to refresh remote sites.
