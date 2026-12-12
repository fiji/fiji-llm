---
name: fiji-ai-connect-demo
description: 'Run an interactive live tour of Fiji AI Connect through fiji-mcp and Fiji Chat. Supports general and developers audience profiles, a 3 to 4 minute express loop, modular stops, and fast solo resets. Requires Fiji-latest with Fiji AI Connect connected through fiji-mcp.'
argument-hint: 'Optional audience profile (general or developers) and starting choice (express or a stop number, for example 3)'
user-invocable: true
disable-model-invocation: false
---

# Fiji AI Connect interactive demo

Guide live visitors through Fiji AI Connect by driving a running Fiji instance with `fiji-mcp`. Let local `Gemma4 S (12B)` inside Fiji Chat run the image analysis and generate the macro.

## Operating rules

Follow these rules in every session.

- **Use first-party tools only.** Route all Fiji inspection, commands, and UI actions through `fiji-mcp`. Let Fiji Chat handle local model selection and automatic Ollama model downloads. Never bypass `fiji-mcp` with shell scripts or standalone `ollama pull` commands.
- **Keep narration short and clear.** Write 2 to 4 short sentences per beat explaining what Fiji is doing and why it matters for the active audience. Avoid jargon that does not fit the audience profile.
- **Pace visible UI clicks.** Pause 1 to 2 seconds between visible UI clicks so visitors can follow each window change. Pause after each stop to invite questions before advancing.
- **Respect security and safety boundaries.** Never call `set_text` on `JPasswordField` inputs, such as the API key vault password prompt. Never toggle update-site checkboxes in `SitesDialog`.
- **Use offscreen screenshots when verifying visuals.** Call `fiji_ui_screenshot` with `window_paint`, not `fiji_ui_screen_capture`. Offscreen capture avoids macOS Screen Recording prompts and avoids capturing non-Fiji windows.
- **Report only observed Fiji state.** State only counts, script names, and dialogs returned by `fiji-mcp` tools.

## Stage layout

Use a split-screen layout on a laptop display. On a 16-inch MacBook Pro with usable bounds `1728 x 1007` inside menu bar inset `top=33` and Dock inset `bottom=77`, arrange the two panes as follows.

- Place Fiji windows on the left 65% of the screen (`x=0, y=33, w=1123, h=1007`).
- Place your chat client on the right 35% of the screen (`x=1123, y=33, w=605, h=1007`) with zoomed text so visitors can read narration over your shoulder.

## Startup flow

1. Check whether the user already supplied an audience profile (`general` or `developers`) or a starting command such as `express`.
2. If no audience was specified, ask once which audience lens to load (`general` or `developers`) before starting.
3. Read the matching audience guide before speaking.
   - For general scientists, read the [general audience guide](references/audiences/general.md).
   - For plugin authors and engineers, read the [developer audience guide](references/audiences/developers.md).
4. Call `fiji_ui_windows_read`, or `fiji_app_status` when available, to confirm Fiji responds over `fiji-mcp`.
5. Show the interactive menu below unless the user already picked a stop or `express`.

## Interactive menu

Show single-token replies after each stop so a solo presenter can steer while talking. Accept free-form visitor questions at any prompt.

| Reply | Action | Target time |
|---|---|---|
| `express` | Run stops `3`, `4a`, `4b`, `4c`, and the closing summary | 3 to 4 min |
| `1` | Show installation through the Fiji AI Connect update site | 45 s |
| `2` | Show the API Key Vault and MCP Server Management dialogs | 60 s |
| `3` | Show the fresh `"Fiji Chat..."` model and provider selector | 45 s |
| `4a` | Step through the Chat UI tour and explain inspect mode | 45 s |
| `4b` | Count objects in Blobs with local `Gemma4 S (12B)` | 45 to 60 s |
| `4c` | Convert the Blobs workflow into a reusable `.ijm` macro | 35 to 45 s |
| `audience <name>` | Switch commentary lens (`general` or `developers`) | Instant |
| `next` or `back` | Advance to the next stop or repeat the previous stop | Varies |
| `reset` | Close sample windows, clear results, and reopen `"Fiji Chat..."` | 10 s |

## Express loop sequence

When the user replies `express`, run these stops in order. Read each reference file right before running its stop.

1. **Stop `3`.** Follow the [Fiji Chat setup guide](references/tour-chat-setup.md) to compare cloud and local models, then open `Gemma4 (Ollama)` with `S (12B)`.
2. **Stop `4a`.** Follow the tour section of the [Gemma4 workflow guide](references/tour-gemma-workflow.md) to step through 2 to 3 `InteractiveGuide` popups, then click **Stop**.
3. **Stop `4b`.** Follow the Blobs section of the [Gemma4 workflow guide](references/tour-gemma-workflow.md) to send the analysis prompt to `Gemma4 S (12B)`. Narrate during the run, about 41 seconds warm on Apple Silicon, then verify `blobs.gif` and 64 rows in the **Results** table.
4. **Stop `4c`.** Follow the macro export section of the [Gemma4 workflow guide](references/tour-gemma-workflow.md) to create an `.ijm` macro in the Script Editor, about 31 seconds warm, and read the generated script.
5. **Wrap-up.** Deliver the 20-second summary from the active audience guide, invite questions, and show the menu with `reset` ready for the next visitor.

## Tour reference map

Load only the reference file needed for the active stop.

- Stop `1`. Read the [update site tour](references/tour-update-site.md).
- Stop `2`. Read the [API keys and MCP server tour](references/tour-menus.md).
- Stop `3`. Read the [Fiji Chat setup guide](references/tour-chat-setup.md).
- Stops `4a`, `4b`, `4c`, and `reset`. Read the [Gemma4 workflow guide](references/tour-gemma-workflow.md).
- Offline human presenter script. Read the [offline fallback guide](references/human-fallback.md).
