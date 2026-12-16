# OS4LS interactive demo plan

## Goal and event constraints

Deliver a repeatable, LLM-guided live demonstration of Fiji AI Connect for the Open Source for Science Fund (OS4LS) Project Demonstration on Wednesday, December 16, 2026 (4:00 to 5:00 PM PT), packaged as a reusable user-facing teaching skill at `.agents/skills/fiji-ai-connect-demo/`.

Constraints and locked-in setup:

- **Hardware and staffing.** Solo table demo for 60 minutes on a 32 GB Apple Silicon MacBook Pro on battery power, serving drop-in visitors for 3 to 5 minutes per loop.
- **Single user-facing focus.** Focus on the Fiji Chat UI and everyday bioimage workflows. Skip separate audience profiles (add a developer demo separately later if needed).
- **Locked-in stack.** Antigravity with Gemini 4 Neon (`Medium`) driving local `Gemma4 S (12B)` in Fiji Chat through `fiji-mcp`, paired with a zero-Wi-Fi manual script (`references/human-fallback.md`) if conference Wi-Fi drops.
- **First-party tools only.** Route all Fiji actions through `fiji-mcp` (which attaches to a running Fiji or provisions `Fiji-latest` with Fiji AI Connect automatically), and let Fiji Chat handle local model selection and Ollama downloads.

## OS4LS grant roadmap

Proposal: *Extensible AI Support for Reproducible Workflows in Fiji* (Kevin Eliceiri, UW-Madison and LOCI). Base Fiji maintenance is funded by NIH COBA and workshop logistics are leveraged through COBA, BINA ATLAS, and Morgridge and UW-Madison, so OS4LS funds directly support AI framework engineering, testing, and release.

| Grant goal | Working today (demo live) | Planned next (OS4LS milestones) |
|---|---|---|
| 1. Core agentic tools | Script Editor, command execution, macro recorder, UI inspection, open images, Results Table, ROIs, and update-site tools (1.1 to 1.3). | Fiji Agentic Evaluation Harness (Fiji-AEH) across 3 difficulty tiers (1.4; Year 2 frontier targets 90% Pass@5 on Tiers 1 and 2, 70% on Tier 3). |
| 2. Integrated local chat | Fiji Chat with curated local `Gemma4 (Ollama)` defaults, privacy controls, and bounded `AgentGuide` guidance (2.1 started). | Expand RAG and documentation retrieval, and publish Fiji-tuned local model configs on Hugging Face (2.1 and 2.2; Year 2 local targets 80% / 60% Pass@5). |
| 3. LLM-first workshop | In-app 13-step tour, workshop outline (`WORKSHOP-PLAN.md`), and this teacher skill. | Pilot workshop at I2K 2026 and UW-Madison, run BINA ATLAS UX hackathons, and establish semi-annual curriculum targeting over 80% confidence (3.1 and 3.2). |
| 4. Release and deployment | Opt-in `Fiji AI Connect` update site (`https://sites.imagej.net/Fiji-chat/`). | Release stable 1.0 Maven artifacts and bundle into `fiji-latest` and the main Fiji download (4.1 and 4.2). |
| 5. Community adoption | SciJava `@Plugin` extension points (`AiToolPlugin`, `LLMProvider`, `AgentGuide`, `ContextItemSupplier`). | Port an existing ecosystem AI project (such as CopilotJ), ship a reference plugin integration (such as TrackMate or BigStitcher), and run developer sprints (5.1 and 5.2). |

## Measured MacBook baseline (Phase 0)

Measured December 11, 2026 on the 32 GB Apple Silicon MacBook Pro on `Battery Power`:

| Model and prompt variant | Prompt 1 (Blobs) | Prompt 2 (Macro) | Warm total | Outcome |
|---|---|---|---|---|
| `Gemma4 S (12B)` (`Make Binary` + `.ijm`) | 41 s (7 tools) | 31 s (3 tools) | 72 s | Clean run: `blobs.gif`, 64 `Results` rows, valid `.ijm` in Script Editor. |
| `Gemma4 S (12B)` (bare prompts) | 70 s (cold, 12 tools) | 43 s (4 tools) | 113 s | Retried threshold modal 5 times; wrote Python 3 f-strings. |
| `Gemma4 XS (4B)` (tested 3 variants) | 11 to 80 s | Interrupted | Failed | Asked user to open image, hit `Montage` loop, or opened 6 `blobs.gif` copies. |

Additional verified baseline facts:

- **Controller latency.** Gemini 4 Neon `Medium` completed a 5-step MCP probe in 22 s total (11 s tool time, 0 errors), matching `Low` (32 s total, 16 s tool time) with stronger Q&A and dialog recovery.
- **Stage geometry and Antigravity IDE layout.** Display 1 logical bounds are `1728 x 1117` (`2.0x`), insets `top=33` (menu bar) and `bottom=77` (Dock), usable area `1728 x 1007`. Left 65% Fiji stage is `x=0, y=33, w=1123, h=1007`; right 35% chat pane is `x=1123, y=33, w=605, h=1007`. Two Antigravity IDE setups work cleanly with `present_stage_fiji` (which leaves Antigravity's size untouched by default and checks z-order occlusion on every beat):
  - **Recommended for zero flicker (right-column chat view).** Hide the left explorer sidebar (`Cmd+B`), close or collapse editor tabs so the Agent chat panel takes the window width, park Antigravity on the right (`x=1123, w=605`), and zoom text (`Cmd+=` 2 to 3 steps). Clicking `ask_question` checkpoints never covers Fiji, and `present_stage_fiji` adapts `stage_width` automatically to `client.x`.
  - **Wide background IDE.** Keep Antigravity wide in the background with the Agent chat panel on the right 35%. Clicking a checkpoint briefly raises Antigravity over Fiji while you click or type, and the next `present_stage_fiji` beat immediately raises Fiji back to the front on the left 65%.
  - **MCP config location.** Antigravity registers both `fiji-mcp` and `fiji-presenter` in `~/.gemini/config/mcp_config.json`.
- **macOS permissions.** `fiji_ui_screenshot` (`window_paint`) runs offscreen with no macOS Screen Recording prompt. Avoid `fiji_ui_screen_capture`.
- **Verified UI quirks encoded in the skill.**
  - Launch menu commands with `fiji_command_search` and `fiji_command_run` because `ij.ImageJ` uses an AWT `MenuBar`.
  - Filter **Search** in `Manage Update Sites` before reading (`AWTDialogUtils` caps table reads at 100 rows); re-provisioning `/Applications/FijiLLM` with `--update-site-name "Fiji AI Connect (Preview)"` eliminated the duplicate legacy `Fiji-chat` entry.
  - Dismiss `"Fiji Chat..."` (`Cancel`) before running Stop `1` or Stop `2`, because `"Fiji Chat..."` is application-modal and blocks `fiji_command_run`.
  - Keep Stop `4b` focused on running `Analyze Particles` without prompting `Gemma4 S (12B)` to read the `Results` table directly; unpaginated `fiji_results_read` JSON (64 rows x 19 columns, ~25 KB) stalls local 12B prefill past 111 s, whereas the teacher verifies `row_count: 64` via `fiji_results_read` in 4 ms.
  - Pre-unlock `.fiji-llm/api-keys.kdbx` in pre-flight if demonstrating `Manage_Keys`, because `AWTDialogUtils` blocks `set_text` on `JPasswordField`.
  - Click **View tools...** inside `Manage Fiji MCP Server...` with async `fiji_ui_control_interact` (not `fiji_ui_dialog_respond`) because `"Fiji MCP Tools"` is a nested modal dialog, and close it with `fiji_ui_dialog_close`.
  - Target the fresh selector with its ellipsis (`"Fiji Chat..."`), re-verify `S (12B)` after contrasting cloud providers (switching back to `Gemma4 (Ollama)` resets `Chat Model` to `XS (4B)`), and target `InteractiveGuide` popups via `window_title: ""` and `window_class_name: "javax.swing.JDialog"`.
  - Use `Make Binary` instead of `Auto Threshold` (which defaults to `Try all` and opens `Montage`); tune guidance later so a natural goal prompt works without naming `Make Binary`.

## Skill package and tour menu

| File | Role |
|---|---|
| `.agents/skills/fiji-ai-connect-demo/SKILL.md` | Operating rules, core user-facing framing, stage bounds, interactive menu, and 20-second wrap-up. |
| `.agents/skills/fiji-ai-connect-demo/PROMPT.md` | Compact copy-paste prompt for MCP clients that do not discover `.agents/skills/`. |
| `.agents/skills/fiji-ai-connect-demo/PREFLIGHT.md` | Pre-session checklist (cross-platform steps separated from macOS-only Hammerspoon, `launchctl`, and `caffeinate` setup). |
| `.agents/skills/fiji-ai-connect-demo/presenter/fiji-presenter-mcp.mjs` | Cross-platform zero-dependency Node MCP sidecar exposing `present_stage_fiji`, `present_point_to`, single-turn `present_point_and_interact` (glide, ring pulse, then loopback Fiji MCP forwarding), `present_caption`, and cross-platform `present_wait` (up to `30000 ms`). |
| `.agents/skills/fiji-ai-connect-demo/presenter/macos/fiji-presenter.lua` | macOS Hammerspoon backend for foreground window staging, smooth cursor glide with ring flash, floating stage captions, and `Cmd+Ctrl+Option+F` re-tile hotkey. |
| `.agents/skills/fiji-ai-connect-demo/references/tour-update-site.md` | Stop `1`: update site tour, offline fallback, and Pass / Fail checks. |
| `.agents/skills/fiji-ai-connect-demo/references/tour-menus.md` | Stop `2`: API Key Vault (`2a`), MCP Server Management (`2b`), and Pass / Fail checks. |
| `.agents/skills/fiji-ai-connect-demo/references/tour-chat-setup.md` | Stop `3`: `"Fiji Chat..."` cloud vs. local selector and Pass / Fail checks. |
| `.agents/skills/fiji-ai-connect-demo/references/tour-gemma-workflow.md` | Stops `4a` (tour and inspect), `4b` (Blobs count), `4c` (`.ijm` macro), `reset`, and Pass / Fail checks. |
| `.agents/skills/fiji-ai-connect-demo/references/human-fallback.md` | Zero-Wi-Fi manual script matching the 3 to 4 minute express loop (`3`, `4a`, `4b`, `4c`, `reset`). |

## Codebase issues and safety boundaries

| Item | Detail | Status / target |
|---|---|---|
| `Conversation` combo labels and welcome `TOUR_LINK` | Added `Conversation.toString()` and fixed `.formatted(...)` argument order. | Fixed on `main` (`92440f0`) |
| `ActivityLog` toggle and Inspect Mode clicks | Converted toggle to accessible borderless `JButton` and routed Swing glass-pane clicks for Inspect Mode. | Fixed on `main` (`9a1e649`) |
| Bouncing model-preparation bubble | Replaced legacy HTML-rewriting `updateThinking()` and `preparationTimer` with `ThinkingIndicator` fixed status (`startWorking(String)`) so the icon rotates without resizing the bubble. | Fixed on `os4ls-demo` (cherry-pick to `main`) |
| Blank-title dialog tools | Allow `dialog_title: ""` plus `dialog_class_name` in `fiji_ui_dialog_respond` and `fiji_ui_dialog_close`. | Phase 5 |
| Async nested modal dialogs | Make `fiji_ui_dialog_respond` non-blocking when a button opens another modal dialog (such as **View tools...**). | Phase 5 |
| Interrupt draining in-flight tools | Stop queued background tool calls cleanly after clicking **Interrupt the assistant**. | Phase 5 |
| `JTree`, `JTable`, `JPopupMenu`, links, AWT `MenuBar` | Expand/collapse `JTree` + `SwingMCPToolViewer` Close button, `JTable` pagination, `JPopupMenu` inspection, `EdtTextPane` link activation, read-only AWT `MenuBar` listing, and MCP Prompt discovery. | Phase 5 |
| `fiji_results_read` pagination and summary | Add optional row limits and a summary-only mode to `fiji_results_read` so local 12B models do not ingest ~25 KB of unpaginated JSON on 64-row tables. | Phase 5 |
| Password fields and update-site toggling | `AWTDialogUtils` redacts and blocks `JPasswordField`; `SitesDialog` boolean cells stay non-mutable. | Keep as-is (intentional safety boundary) |

## Phases and verification status

### Phase 0. Empirical prototype and MacBook timing probe (Done)

- Verified `Gemma4 S (12B)` (72 s warm on battery), Gemini 4 Neon `Medium` (22 s on 5-step sequence), display geometry, offscreen screenshots, and macOS dialog paths.

### Phase 1. MVP teacher skill and offline fallback (Done, Wi-Fi-off dry run pending)

- Shipped `.agents/skills/fiji-ai-connect-demo/` (`SKILL.md`, `PROMPT.md`, `references/tour-*.md`, `references/human-fallback.md`) and linked it in `README.md`.
- Verified live express loop (`3`, `4a`, `4b`, `4c`, `reset`) through `fiji-mcp` on `/Applications/FijiLLM` and `DocumentationSyncTest`.
- Removed audience profiles, added observable Pass / Fail criteria to every stop, and trimmed duplicated prose.
- [ ] Run one Wi-Fi-off dry run of `references/human-fallback.md` on the MacBook Pro (target under 4 minutes).

### Phase 2. Pre-demo Fiji Chat UI fixes (Done)

- Landed `92440f0`, `086094d`, and `9a1e649` on `main` (`mvn clean verify`: 163 unit tests, 19 ITs) and verified live on `/Applications/FijiLLM`.
- Fixed the bouncing `"Getting your assistant ready..."` preparation bubble by reusing `ThinkingIndicator` (`ChatMessagePanel.startWorking(String)`) and removing `preparationTimer` / `updateThinking()`.
- [x] Deployed updated `fiji-llm-0.2.0-SNAPSHOT.jar` (`c84f01f`) to freshly provisioned `/Applications/FijiLLM` and confirmed `ThinkingIndicator` stays steady (`height: 20 px`, rotating `StarIcon`) live on macOS.

### Phase 3. macOS deployment, rehearsals, and pre-flight (In progress, human Wi-Fi-off dry run pending)

- [x] Added `.agents/skills/fiji-ai-connect-demo/PREFLIGHT.md` (battery, `caffeinate -di`, `OLLAMA_KEEP_ALIVE`, Gemma4 warmup, vault unlock, Antigravity font zoom, split-screen layout, clean Fiji provisioning, offline switch) and linked it in `SKILL.md` and `README.md`.
- [x] Removed old `/Applications/FijiLLM`, re-provisioned a clean `Fiji-latest` with `Fiji AI Connect (Preview)` via `fiji-mcp setup`, deployed `fiji-llm-0.2.0-SNAPSHOT.jar` (582,817 bytes alongside Jackson 2 and Jackson 3), and verified live through `fiji-mcp` (54 tools ready, single active `Fiji AI Connect (Preview)` update site, clean startup log, steady `ThinkingIndicator`).
- [x] Ran 3 consecutive timed express loops on `Battery Power` plus 1 cold-start loop and 1 ad-hoc branch through Stops `1`, `2a`, and `2b`:
  - Cold baseline loop: 3 min 55 s (`235 s` including reset; Stop `4b`: 48 s, 9 tools; Stop `4c`: 21 s, 3 tools).
  - Warm Loop 1: 3 min 37 s (`217 s` including reset; Stop `4b`: 32 s, 8 tools; Stop `4c`: 23 s, 3 tools; 64 Results rows, valid `.ijm`).
  - Warm Loop 2: Stop `4b`: 32 s (8 tools), Stop `4c`: 23 s (3 tools), 64 Results rows, valid `.ijm`, clean reset (about 3 min 50 s active; 5 min 35 s wall clock due to ~105 s timer-wait delay).
  - Warm Loop 3: 3 min 34 s (`214 s` including reset; Stop `4b`: 31 s, 8 tools; Stop `4c`: 22 s, 4 tools; 64 Results rows, valid `.ijm`).
  - Ad-hoc branch: Stop `1` (`Manage Update Sites` filtered to 1 active `Fiji AI Connect (Preview)` row), Stop `2a` (`Unlock API Key Vault` opened and canceled), Stop `2b` (`Manage Fiji MCP Server...` + async `Fiji MCP Tools` opened and closed cleanly).
- [ ] Run 1 human Wi-Fi-off recovery dry run of `references/human-fallback.md` on the MacBook Pro (target under 4 minutes).

### Phase 4. MCP-level and OS presenter tooling (Done, optional QR prop pending)

Keep presenter and demo mechanics out of Fiji's Java layer (`fiji-llm`). Do not add Java `ToolScope.PRESENTER` or `PresenterToolPlugin`. Existing `fiji_ui_windows_read` and `fiji_ui_controls_read` already return exact screen `bounds` (`x`, `y`, `width`, `height`), and existing `fiji-mcp` tools already run `reset` in about 10 seconds.

Live Phase 3 rehearsals exposed three audience-facing gaps that Phase 4 solved:

1. **Teacher narrative visibility.** Tool-calling chat clients collapse multi-call turns and delay prose until clicks finish, and standing visitors watching Fiji on the left do not read dense chat text on the right.
2. **Fiji visibility, foreground focus, and stage overlap.** `AWTDialogUtils` does not raise Fiji above other macOS apps, and default Fiji windows spilled behind the right 35% chat pane (`x = 1123`): `(Fiji Is Just) ImageJ` reached `x = 1246`, `Fiji Chat` reached `x = 1313`, `Results` reached `x = 1361`, `*BlobsAnalysis.ijm` reached `x = 1220`, and tour callouts opened at `x = 1137..1433` completely behind the chat pane.
3. **Pacing and interactive checkpoints.** `fiji-mcp` has no bounded wait helper for 1 to 2 second beats between clicks, and `express` in `SKILL.md` needed explicit stop-boundary checkpoints (`express` with questions and clickable choices where supported, plus `express-auto` for hands-free loops).

Phase 4 deliverables and verification:

- **Skill protocol updates (client-portable, works with `fiji-mcp` alone).**
  - [x] Enforced the "Narrate, then act" beat rule in `SKILL.md`, `PROMPT.md`, and `references/tour-*.md` (1 to 2 plain-language sentences before every visible UI action or `Gemma4` run).
  - [x] Split `express` into explicit checkpoints between stops with a visitor question prompt and single-click steering (`ask_question` when supported, single-token text fallback otherwise), and added `express-auto` for paced hands-free runs.
  - [x] Referenced optional presenter tools gracefully so the skill degrades cleanly when only `fiji-mcp` is connected or on platforms without an OS overlay backend.
- **Cross-platform presenter MCP sidecar with macOS Hammerspoon backend (zero Java or `fiji-mcp` changes).**
  - [x] Built zero-dependency cross-platform MCP entrypoint `.agents/skills/fiji-ai-connect-demo/presenter/fiji-presenter-mcp.mjs` (`node --test` unit suite passing) and isolated macOS backend `.agents/skills/fiji-ai-connect-demo/presenter/macos/fiji-presenter.lua` (clearly separated from cross-platform instructions in `PREFLIGHT.md`).
  - [x] Installed Hammerspoon 1.1.1 via Homebrew, enabled macOS Accessibility, wired `~/.hammerspoon/init.lua`, and registered `fiji-presenter` in `~/.gemini/config/mcp_config.json`.
  - [x] Verified all four `fiji-presenter` MCP tools live through Antigravity against `/Applications/FijiLLM`: `present_stage_fiji` fails fast when Fiji is stopped, leaves the chat client's size untouched by default when running, auto-adapts `stage_width` to right-parked clients or defaults to 65% over wide background clients, returns fast z-order occlusion (`occluded_by`, waiting briefly for macOS WindowServer activation) and `inside_stage` checks, snaps `(Fiji Is Just) ImageJ` to `x=8..617`, `Fiji Chat` to `x=8..768`, and keeps tour callouts at `x=592..888` (235 px inside the left stage). Bound `Cmd+Ctrl+Option+F` re-tile hotkey without resizing the chat client.
  - [x] Verified `present_point_to` live (`(566, 185)` on **Explain chat components**, smooth glide + highlight flash), `present_caption` show and clear (`x=16, y=986, w=1091, h=46`), and cross-platform `present_wait` (`600 ms`) over MCP stdio.
- [x] **Timing optimization after two live guided rehearsals.** Transcript analysis showed 80% of active core-tour time (`361 s` of `450 s` on Gemini 4 Neon `Medium` over 54 turns at `6.7 s/turn` in a 108K to 166K-token chat) came from serial LLM round-trips created by splitting `present_point_to`, clicks, standalone 1 to 2 s pacing `present_wait` turns, and chained `5000 ms` polling waits. Added `present_point_and_interact` (350 ms glide + 320 ms ring pulse, then loopback HTTP `/mcp` forwarding of `fiji_ui_control_interact` in one turn), raised `MAX_WAIT_MS` to `30000 ms` for single-turn Gemma4 polling, removed standalone pacing waits and redundant re-reads in `guided` mode, and added a `/compact` or fresh-chat reminder after `reset`.
- **Booth takeaway prop (optional, zero code).**
  - [ ] Prepare a small table QR code or bottom-corner link pointing to `https://github.com/fiji/fiji-llm` and `https://sites.imagej.net/Fiji-chat/` for the 20-second wrap-up.

### Phase 5. Post-OS4LS polish

Address the remaining UI and MCP limitations from the backlog above in small, independently verified PRs after December 16, keeping password-field redaction and update-site mutation guards intact.
