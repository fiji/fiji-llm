---
name: fiji-ai-connect-demo
description: 'Run an interactive live tour of Fiji AI Connect through fiji-mcp and Fiji Chat. Includes a 3 to 4 minute express loop, modular stops with pass/fail criteria, and fast resets.'
argument-hint: 'Optional starting choice (express or a stop number, for example 3)'
user-invocable: true
disable-model-invocation: false
---

# Fiji AI Connect interactive demo

Guide visitors through Fiji AI Connect by driving Fiji through `fiji-mcp`. Local `Gemma4 S (12B)` inside Fiji Chat runs the image analysis and writes the ImageJ macro.

## Operating rules

Apply these rules across every stop.

- **Use first-party tools only.** Drive Fiji through `fiji-mcp` (which attaches to a running Fiji or provisions `Fiji-latest` with Fiji AI Connect automatically). Let Fiji Chat handle local model selection and Ollama downloads instead of running shell commands or standalone `ollama pull`.
- **Keep narration brief and accessible.** Use 2 to 4 short sentences per beat in plain language for bench scientists and Fiji users.
- **Pace visible clicks.** Pause 1 to 2 seconds between visible UI clicks, and pause after each stop for questions.
- **Respect safety boundaries.** Never call `set_text` on `JPasswordField` inputs (such as the API key vault prompt), and never toggle update-site checkboxes in `SitesDialog`.
- **Use offscreen screenshots.** When verifying visuals, call `fiji_ui_screenshot` (`window_paint`), not `fiji_ui_screen_capture`.
- **Enforce pass/fail criteria.** Every stop defines observable **Pass** and **Fail** checks. Verify each check against real `fiji-mcp` tool outputs before claiming success. On failure, report the observed state, run the stop's recovery step once, and ask the presenter whether to retry or move on.

## Core framing

- **Problem.** Fiji includes thousands of plugins and menu commands, which makes onboarding slow for new users.
- **Solution.** Fiji AI Connect adds natural-language help through **Fiji Chat** (built into Fiji with local open-weight models) and **Fiji MCP** (connecting Fiji to external AI tools).
- **Privacy.** Local models such as `Gemma4 S (12B)` run on your computer with no API keys, no per-token fees, and no image pixels leaving the machine. Cloud models respect the image privacy toggle.
- **Reproducibility.** Exploratory chat steps export to standard `.ijm` macros and Fiji scripts that you can read, share, version-control, and run without AI.

## Stage layout

Use a split-screen layout on a laptop display. On a 16-inch MacBook Pro (usable bounds `1728 x 1007` inside menu bar `top=33` and Dock `bottom=77`):

- Left 65% (`x=0, y=33, w=1123, h=1007`): Fiji windows.
- Right 35% (`x=1123, y=33, w=605, h=1007`): teacher chat client with zoomed text.

## Startup flow

1. Call `fiji_app_status` (when available) or `fiji_ui_windows_read` to confirm Fiji responds over `fiji-mcp`.
2. If the user already passed `express` or a stop number, start it immediately.
3. Otherwise show the interactive menu below.

## Interactive menu

Show single-token replies after each stop so a solo presenter can steer while talking. Answer free-form visitor questions at any prompt.

| Reply | Action | Target time |
|---|---|---|
| `express` | Run stops `3`, `4a`, `4b`, `4c`, and wrap-up | 3 to 4 min |
| `1` | Show installation via the Fiji AI Connect update site | 45 s |
| `2` | Show the API Key Vault and MCP Server Management dialogs | 60 s |
| `3` | Show the fresh `"Fiji Chat..."` model and provider selector | 45 s |
| `4a` | Step through the Chat UI tour and inspect mode | 45 s |
| `4b` | Count objects in Blobs with local `Gemma4 S (12B)` | 45 to 60 s |
| `4c` | Convert the Blobs workflow into a reusable `.ijm` macro | 35 to 45 s |
| `next` or `back` | Advance to the next stop or repeat the previous stop | Varies |
| `reset` | Close sample windows, clear results, and reopen `"Fiji Chat..."` | 10 s |

## Express loop and reference map

Read only the reference file needed for the active stop. For `express`, run stops `3`, `4a`, `4b`, `4c`, then deliver the wrap-up below and show the menu with `reset` ready.

- Pre-flight setup: [pre-flight checklist](PREFLIGHT.md).
- Stop `1`: [update site tour](references/tour-update-site.md).
- Stop `2`: [API keys and MCP server tour](references/tour-menus.md).
- Stop `3`: [Fiji Chat setup guide](references/tour-chat-setup.md).
- Stops `4a`, `4b`, `4c`, and `reset`: [Gemma4 workflow guide](references/tour-gemma-workflow.md).
- Offline human fallback: [offline presenter script](references/human-fallback.md).

## 20-second wrap-up

> Fiji AI Connect turns a plain-language analysis question into verified results and a standard Fiji macro or script. You can run private open-weight models like Gemma4 on your own laptop, or connect external AI assistants through Fiji MCP. Everything runs inside Fiji's familiar windows, Results table, and Script Editor so you stay in control of the science.
