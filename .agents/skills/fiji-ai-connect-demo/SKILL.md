---
name: fiji-ai-connect-demo
description: 'Run a live Fiji AI Connect demo through fiji-mcp and Fiji Chat. Run with no arguments for the interactive menu, or pass guided (3 to 4 min core tour that pauses at checkpoints), auto (same tour hands-free), a single stop (1, 2, 3, 4a, 4b, or 4c), or reset.'
argument-hint: '[guided | auto | 1 | 2 | 3 | 4a | 4b | 4c | reset] (leave blank for menu)'
user-invocable: true
disable-model-invocation: true
---

# Fiji AI Connect interactive demo

Guide visitors through Fiji AI Connect by driving Fiji through `fiji-mcp`. Local `Gemma4 S (12B)` inside Fiji Chat runs the image analysis and writes the ImageJ macro.

## Operating rules

Apply these rules across every stop.

- **Use first-party tools only.** Drive Fiji through `fiji-mcp` (which attaches to a running Fiji or provisions `Fiji-latest` with Fiji AI Connect automatically). Let Fiji Chat handle local model selection and Ollama downloads instead of running shell commands or standalone `ollama pull`.
- **Narrate, then act.** Emit 1 to 2 short plain-language sentences for bench scientists *before* each visible UI click or `Gemma4` run so visitors know what is about to happen instead of watching silent collapsed tool calls. Never batch multiple stops into one silent turn.
- **Avoid extra pacing and pointer turns.** When `present_point_and_interact` is available from `fiji-presenter`, use it to glide to control center (`x + width/2`, `y + height/2`), finish the arrival ring, and run `fiji_ui_control_interact` in one turn (passing `mcp_url` from `fiji_app_status` when non-default). Do not split `present_point_to` and `fiji_ui_control_interact` across two turns, and do not add standalone 1 to 2 second `present_wait` turns between UI clicks in `guided` mode because each LLM turn already paces the click. Reserve `present_wait` (up to `30000 ms`) for single-turn `Gemma4` polling waits in Stops `4b` and `4c`, and for between-stop beats in `auto` mode.
- **Pause at checkpoints in `guided`.** After stops `3`, `4a`, and `4b`, verify Pass/Fail, ask one short visitor question, and wait before advancing. In clients with a clickable question tool, show quick-pick choices (`Next stop`, branch to `1` or `2`, `Reset`, plus free-text `Other` for visitor questions) so a solo presenter advances with one click. Otherwise show the single-token menu. After stop `4c`, verify Pass/Fail, deliver the wrap-up, and show the menu.
- **Keep Fiji visible and staged.** When the optional `fiji-presenter` MCP sidecar is connected (`presenter/fiji-presenter-mcp.mjs`, currently backed by `presenter/macos/fiji-presenter.lua` on macOS), call `present_stage_fiji` at startup, at the start of every stop after a checkpoint reply (so Fiji rises back in front even when a wide chat client stays in the background), and after opening new windows (`blobs.gif`, `Results`, Script Editor). Leave `arrange_client` omitted so the presenter respects your chat client size and adapts automatically to a right-parked client window. Check the returned `occluded_by` and `inside_stage` fields for a fast space assessment instead of taking repeated screenshots. Use `present_point_and_interact` for visible clicks (and `present_point_to` only when highlighting a region without clicking), update `present_caption` per beat, and clear `present_caption(text: "")` on `reset`. If `fiji-presenter` is not connected (or an OS overlay backend is unavailable on the current platform), fall back to `fiji_ui_control_interact` and skip OS-overlay calls silently while still using `present_wait` when available.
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

- Left 65% (`x=0, y=33, w=1123, h=1007`): Fiji windows (keep `Fiji Chat` at `w<=760` on the left edge so tour callouts and `blobs.gif` fit beside it inside `1123 px`, with `56 px` reserved at the bottom for the optional stage caption pill).
- Right 35% (`x=1123, y=33, w=605, h=1007`): teacher chat client with zoomed text.

## Startup flow

1. Call `fiji_app_status` (when available) or `fiji_ui_windows_read` to confirm Fiji responds over `fiji-mcp`, and note `pid` and `mcp_url` for presenter calls.
2. If `present_stage_fiji` is available, call `present_stage_fiji(pid: <pid>)` to assess desktop geometry and z-order, raise Fiji into the left stage without resizing your chat client, and confirm `occluded_by` is empty.
3. Route the starting argument if provided:
   - **`guided`.** Start the 3 to 4 minute core tour (`3`, `4a`, `4b`, `4c`, and wrap-up) with checkpoints between stops.
   - **`auto`.** Run the same core tour continuously with paced waits and no checkpoint pauses.
   - **A single stop (`1`, `2`, `3`, `4a`, `4b`, or `4c`).** Run that stop, then show the menu.
   - **`reset`.** Run the reset flow to clear demo windows and reopen `"Fiji Chat..."`.
4. If no argument was passed, or if the argument is unrecognized, show the interactive menu below (using clickable options when supported).

## Interactive menu

The 3 to 4 minute **core tour** runs stops `3`, `4a`, `4b`, and `4c`, followed by the wrap-up. Stops `1` and `2` are optional setup topics that you can start directly or branch into at any checkpoint.

Pass any argument below after `/fiji-ai-connect-demo`, or run `/fiji-ai-connect-demo` with no arguments to pick from this menu. Show clickable options when the client supports them, or single-token replies otherwise.

| Argument or reply | Action | Target time |
|---|---|---|
| `guided` | Run the core tour (`3`, `4a`, `4b`, `4c`, and wrap-up) with checkpoints between stops | 3 to 4 min |
| `auto` | Run the core tour (`3`, `4a`, `4b`, `4c`, and wrap-up) continuously with paced waits | 3 to 4 min |
| `1` | Optional stop. Show installation via the Fiji AI Connect update site | 45 s |
| `2` | Optional stop. Show the API Key Vault (`2a`) and MCP Server Management (`2b`) dialogs | 60 s |
| `3` | Core stop. Show the fresh `"Fiji Chat..."` model and provider selector | 45 s |
| `4a` | Core stop. Step through the Chat UI tour and Inspect Mode | 45 s |
| `4b` | Core stop. Count objects in Blobs with local `Gemma4 S (12B)` | 45 to 60 s |
| `4c` | Core stop. Convert the Blobs workflow into a reusable `.ijm` macro | 35 to 45 s |
| `reset` | Close sample windows, clear results and captions, reopen `"Fiji Chat..."`, and remind presenter to run `/compact` | 10 s |

During an active tour, also accept `next` (advance to the next stop), `back` (repeat the previous stop), or any free-form visitor question.

## Core tour modes and reference map

Read only the reference file needed for the active stop.

- **`guided`.** Run one stop at a time (`3`, checkpoint, `4a`, checkpoint, `4b`, checkpoint, `4c`, wrap-up, then offer `reset` or the menu).
- **`auto`.** Run stops `3`, `4a`, `4b`, and `4c` continuously with 1.5 to 2 second beats between clicks and stops, then deliver the wrap-up and show the menu.

Use these reference guides:

- Pre-flight setup: [pre-flight checklist](PREFLIGHT.md).
- Stop `1`: [update site tour](references/tour-update-site.md).
- Stop `2`: [API keys and MCP server tour](references/tour-menus.md).
- Stop `3`: [Fiji Chat setup guide](references/tour-chat-setup.md).
- Stops `4a`, `4b`, `4c`, and `reset`: [Gemma4 workflow guide](references/tour-gemma-workflow.md).
- Offline human fallback: [offline presenter script](references/human-fallback.md).

## 20-second wrap-up

> Fiji AI Connect turns a plain-language analysis question into verified results and a standard Fiji macro or script. You can run private open-weight models like Gemma4 on your own laptop, or connect external AI assistants through Fiji MCP. Everything runs inside Fiji's familiar windows, Results table, and Script Editor so you stay in control of the science.
