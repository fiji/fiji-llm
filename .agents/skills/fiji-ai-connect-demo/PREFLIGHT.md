# Pre-flight checklist for the live demo

Complete these checks 15 to 20 minutes before a live session so local `Gemma4 S (12B)` stays warm, Fiji windows stay clean, and you can switch offline without losing momentum.

Cross-platform steps work on macOS, Windows, and Linux. macOS-specific sections are labeled explicitly.

## 1. Power, battery, and notifications (cross-platform)

1. Charge the laptop to 100% before unplugging for battery operation.
2. Disable battery saver or Low Power Mode so GPU clocks do not throttle local inference.
3. Set display turn-off and sleep on battery to at least **1 hour** so the screen stays awake between visitors.
4. Enable **Do Not Disturb** or Focus mode to block notification banners during screen-side demos.

### macOS specifics

- Open **System Settings > Battery** and set **Low Power Mode** to **Never**.
- Open **System Settings > Lock Screen** and set display turn-off on battery to at least **1 hour**, or run `caffeinate -di -t 5400` in a background terminal tab to block display and idle sleep during the booth session.

## 2. Keep Ollama and Gemma4 S (12B) warm (cross-platform)

Ollama unloads idle models after 5 minutes by default. Set `OLLAMA_KEEP_ALIVE=90m` before starting Ollama so each visitor sees warm inference times (about 31 to 32 seconds for Blobs and 22 to 23 seconds for macro export) instead of a cold reload.

1. Start Ollama with `OLLAMA_KEEP_ALIVE=90m`:
   - **Cross-platform terminal (Linux, macOS, or Windows Git Bash):**
     ```bash
     OLLAMA_KEEP_ALIVE=90m ollama serve
     ```
   - **Windows PowerShell:**
     ```powershell
     $env:OLLAMA_KEEP_ALIVE = "90m"; ollama serve
     ```
   - **macOS menu-bar app (`launchd`):**
     ```bash
     launchctl setenv OLLAMA_KEEP_ALIVE 90m
     ```
     Quit and reopen the Ollama menu-bar app if it was already running so it picks up the new value.
2. Verify `Gemma4 S (12B)` is already downloaded locally (7.15 GB):
   ```bash
   ollama list
   ```
   Confirm `hf.co/google/gemma-4-12B-it-qat-q4_0-gguf:latest` appears in the output. If it is absent, open **Fiji Chat...**, choose **Gemma4 (Ollama)** and **S (12B)**, click **OK**, and confirm the download dialog while on reliable Wi-Fi.
3. Warm up the model once through Fiji Chat before the session starts:
   - Open **Help > Assistants > Fiji Chat...**, select **Gemma4 (Ollama)** and **S (12B)**, and click **OK**.
   - Send one short test prompt (or run one guided tour) and wait for the reply so weights stay resident in unified memory.
   - Verify with `ollama ps` that `hf.co/google/gemma-4-12B-it-qat-q4_0-gguf:latest` is loaded and its `UNTIL` column exceeds the demo window.

## 3. Verify Fiji installation and update sites (cross-platform)

1. Confirm `fiji_app_status` reports `ready: true`, `fiji_dir` points to the expected `Fiji-latest` installation (for example `/Applications/FijiLLM` on macOS), and `fiji_tools` is positive.
2. Call `fiji_system_list_update_sites(name_filter: "Fiji")` and confirm `Fiji AI Connect (Preview)` at `https://sites.imagej.net/Fiji-chat/` is `active: true` with no duplicate legacy `Fiji-chat` entry.
3. If an older installation has duplicate or stale update-site rows, shut down Fiji (`fiji_app_shutdown`), provision a clean `Fiji-latest` copy with `fiji-mcp`:
   ```bash
   node fiji-mcp/dist/fiji-mcp.mjs setup --data-dir /tmp/fiji-clean --update-site-name "Fiji AI Connect (Preview)"
   ```
   Then replace the target Fiji directory with `/tmp/fiji-clean/Fiji` and restart Fiji.

## 4. Pre-unlock the API key vault (optional, cross-platform)

Only needed if you plan to run Stop `2a` (`Manage API Keys...`) showing stored cloud keys directly. Local `Gemma4 (Ollama)` requires no API keys.

1. In Fiji, open **Help > Assistants > Manage API Keys...**.
2. Type the master password for `.fiji-llm/api-keys.kdbx` to unlock the vault for the current Fiji session (`fiji-mcp` blocks text entry into `JPasswordField` inputs by design).
3. Click **Cancel** to close the dialog while leaving the vault unlocked in memory.

## 5. Enable optional presenter sidecar (`fiji-presenter`)

The presenter package separates the cross-platform MCP server from OS-specific overlay backends:

- **Cross-platform entrypoint:** `.agents/skills/fiji-ai-connect-demo/presenter/fiji-presenter-mcp.mjs` (runs on Node.js with zero dependencies; `present_wait` up to `30000 ms` and `present_point_and_interact` Fiji forwarding work on macOS, Windows, and Linux).
- **macOS backend:** `.agents/skills/fiji-ai-connect-demo/presenter/macos/fiji-presenter.lua` (Hammerspoon backend for `present_stage_fiji`, `present_point_to`, cursor glide and arrival ring in `present_point_and_interact`, and `present_caption`).
- **Windows and Linux status:** OS window-tiling and cursor-overlay backends are not implemented yet (`present_wait`, `present_point_and_interact` without OS cursor animation, and all `fiji-mcp` demo stops work cross-platform; macOS-only overlay calls degrade cleanly with a platform notice).

### Cross-platform MCP registration

Register `fiji-presenter` in your MCP client configuration file (using the full path to `node` so GUI clients find it):

```json
{
  "mcpServers": {
    "fiji-presenter": {
      "command": "/path/to/node",
      "args": ["/absolute/path/to/fiji-llm/.agents/skills/fiji-ai-connect-demo/presenter/fiji-presenter-mcp.mjs"]
    }
  }
}
```

### macOS-only backend setup (Hammerspoon)

1. Install and launch Hammerspoon once:
   ```bash
   brew install --cask hammerspoon
   open -a Hammerspoon
   ```
2. Open **System Settings > Privacy & Security > Accessibility** and enable **Hammerspoon**. If Hammerspoon still reports Accessibility disabled afterward, quit and reopen Hammerspoon so macOS refreshes the grant.
3. Load the macOS Lua backend from `~/.hammerspoon/init.lua`:
   ```lua
   dofile("/absolute/path/to/fiji-llm/.agents/skills/fiji-ai-connect-demo/presenter/macos/fiji-presenter.lua")
   ```
   Reload Hammerspoon config from its menu-bar icon.
4. Press **Cmd+Ctrl+Option+F** at any time during the booth session to raise and re-tile Fiji windows inside the left stage without resizing your chat client.

## 6. Arrange split-screen layout and font zoom (cross-platform)

Reserve the left 65% of the display for Fiji windows and keep the teacher chat pane visible on the right 35%. On a 16-inch MacBook Pro (`1728 x 1007` usable area inside top menu bar `33 px` and bottom Dock `77 px`):

1. Choose one of two chat-client layouts:
   - **Right-column chat window (zero overlap).** Collapse sidebars and editors so only the chat pane occupies the right 35% (`x=1123, y=33, w=605, h=1007`). Clicking in chat never covers Fiji, and `present_stage_fiji` automatically fits Fiji into the exact space to the left of your chat window.
   - **Wide background client.** Keep your IDE or chat client wide in the background with its chat panel docked on the right 35%. `present_stage_fiji` leaves its window size untouched and re-raises Fiji into the left 65% (`x=0, y=33, w=1123, h=1007`) at the start of each beat after you click a checkpoint.
2. Zoom the chat client font (`Cmd+=` on macOS, `Ctrl+=` on Windows and Linux, typically 2 to 3 steps) so visitors standing 1 meter back can read prompts, checkpoint choices, and verification summaries.
3. Keep visual verification on `fiji_ui_screenshot` (`window_paint`) and `present_stage_fiji` z-order checks, both of which avoid OS screen-recording prompts.

## 7. Stage the starting state (cross-platform)

1. Run `reset` from [tour-gemma-workflow.md](references/tour-gemma-workflow.md) (or verify manually) so:
   - `fiji_image_list` is empty.
   - No **Results**, **ROI Manager**, **Recorder**, **Script Editor**, or `"Fiji Chat"` frame is open.
   - Any floating stage caption is cleared (`present_caption(text: "")`).
   - `"Fiji Chat..."` (`javax.swing.JDialog`) is visible and ready for Stop `3`.
2. Run `/compact` (or open a fresh chat) before the first visitor and after each `reset` so controller context stays small and per-turn latency stays fast.
3. Open [references/human-fallback.md](references/human-fallback.md) in a background tab or printed sheet so you can read it immediately if conference Wi-Fi drops.

## 8. Switch to offline mode if Wi-Fi drops (cross-platform)

If the cloud MCP controller stalls or disconnects during the event:

1. Say: "Wi-Fi just dropped, which lets us prove something better live. Fiji AI Connect runs local open-weight models offline on laptop battery power."
2. Leave Fiji and local Ollama running untouched.
3. Drive the same 3 to 4 minute loop directly in Fiji using [references/human-fallback.md](references/human-fallback.md) (Steps 1 through 5 and the 10-second manual reset).
4. If a visitor asks about installation while offline, explain the `Fiji AI Connect (Preview)` update site (`https://sites.imagej.net/Fiji-chat/`) rather than opening **Help > Update...**, which requires network access to refresh remote sites.
