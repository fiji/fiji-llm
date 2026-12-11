# OS4LS interactive demo plan

## Goal and event constraints

Deliver a repeatable, LLM-guided live demonstration of Fiji AI Connect for the Open Source for Science Fund (OS4LS) Project Demonstration on Wednesday, December 16, 2026, from 4:00 to 5:00 PM PT.

Event requirements from the OS4LS README constrain the design:

- Table format on a personal laptop running on battery.
- Drop-in and drop-out visitors who stay for 3 to 5 minutes per loop.
- Hands-on walkthrough showing what Fiji AI Connect does today and what the grant funds next.
- Optional swap with a colleague at the 30 minute mark.

Product goals for the demo system:

- An external "teacher" LLM controls Fiji through Fiji MCP and narrates the tour through its own chat window.
- Visitors and presenters can run an express 3 to 5 minute loop or jump to any mini-tour from a menu, step back, ask questions, or reset to a clean starting state.
- The teacher paces actions at human speed rather than clicking through menus instantaneously.
- Tour instructions stay portable across MCP clients (Antigravity, Claude Desktop, Claude Code, VS Code Copilot, and Cursor) and models.
- The tour ships in this repository so other instructors can run or adapt it.
- Optional stretch goal adds opt-in presenter tools for screen geometry, animated window arrangement, clean waiting, and deterministic state resets.

## Codebase feasibility audit

All findings below were verified against `main` before planning.

| Mini-tour stop | Current status | Verified behavior and limits |
|---|---|---|
| Fiji main menu (`Help > Update...`, `Help > Assistants > ...`) | Partial workaround | `ij.ImageJ` uses an AWT `MenuBar`, not a Swing `JMenuBar`. `fiji_ui_menu_read` and `fiji_ui_control_interact` reject it (`AWTDialogUtils.java:329-333`). Launch commands directly with `fiji_command_search` and `fiji_command_run` instead. |
| 1. Update site (`Fiji AI Connect`) | Works with search filter | `ImageJUpdater` runs via `fiji_command_run` and may open a modal `JOptionPane` (`blocked_by_dialog`), handled by `fiji_ui_dialog_respond`. Click `Manage Update Sites` to open `SitesDialog`. Because `AWTDialogUtils.tableData()` caps reads at 100 rows (`AWTDialogUtils.java:95, 601`), set the `Search:` field to `"Fiji AI Connect"` first. `UiToolPlugin` selects rows only and cannot toggle the column 0 boolean checkbox (`AWTDialogUtils.java:955-964`), which is safe because the demo install already has the site enabled. If conference Wi-Fi fails, fall back to `fiji_system_list_update_sites(name_filter: "Fiji")`. |
| 2a. API key management (`Manage_Keys`) | Blocked if vault is locked | If `.fiji-llm/api-keys.kdbx` is locked, `Manage_Keys.initialize()` (`Manage_Keys.java:203`) opens `"Unlock API Key Vault"` with a `JPasswordField`. `AWTDialogUtils` redacts and blocks `set_text` on password fields (`AWTDialogUtils.java:900-902`). Unlock the vault during pre-flight, or pause for the human presenter to enter the master password. Once unlocked, display is safe because `Manage_Keys.providerChanged()` (`Manage_Keys.java:320`) masks stored keys as literal `"********"`. |
| 2b. MCP server management (`Manage_MCP`) | Works with two minor quirks | Opens as a modal dialog via `fiji_command_run`. When Fiji launches through `fiji-mcp`, port and startup inputs render as read-only override notices (`Manage_MCP.java:155-215`). Clicking `View tools...` opens modal `"Fiji MCP Tools"` with a collapsed `JTree` (`SwingMCPToolViewer.java:107-119`) that `UiToolPlugin` cannot expand, and with no Close button, so dismiss it with `fiji_ui_dialog_close("Fiji MCP Tools")`. |
| 3. Fresh `Fiji_Chat` model selector | Works via gear button reset | `Fiji_Chat` skips the selector dialog when `PrefService` key `sc.fiji.chat.autoRunChat` (`Fiji_Chat.AUTO_RUN`) is `true` (`Fiji_Chat.java:158-162`). Clicking the top-right gear button (`configureChatButton`) clears `AUTO_RUN`, closes chat, and reopens the `"Fiji Chat"` selector dialog (`FijiAssistantChat.java:1556-1563`). Disambiguate the selector `JDialog` and chat `JFrame` using `window_class_name` because both use title `"Fiji Chat"`. |
| 4a. Chat UI tour and inspect mode | Tour works; inspect clicks fail | Clicking `guideButton` starts the 13 step `InteractiveGuide` tour. Its popups are blank-titled `JDialog`s (`InteractiveGuide.java:344-346`), which `fiji_ui_dialog_respond` rejects (`UiToolPlugin.java:854`). Click `Next`, `Stop`, or `Done` via `fiji_ui_controls_read(window_title: "", window_class_name: "javax.swing.JDialog")` and `fiji_ui_control_interact`. Toggling `inspectButton` highlights controls visually, but `fiji_ui_control_interact` calls `AbstractButton.doClick()` directly and bypasses `InteractiveGuide.inspectGlassPane` (`InteractiveGuide.java:106-125`), triggering real button actions instead of inspect callouts. |
| 4b and 4c. Gemma4 on Blobs and script export | Works today | Type into `inputArea` with `set_text` and click `sendStopButton` (`"Send message"`). Detect streaming completion via `fiji_ui_controls_read("Fiji Chat")` when `inputArea.enabled` returns to `true`, `sendStopButton.text` returns to `"Send message"`, and `ThinkingIndicator` hides. Do not check `sendStopButton.enabled`, which stays `true` as `"Interrupt the assistant"` during streaming (`FijiAssistantChat.java:1282-1295`). Read full untruncated assistant HTML from `ChatMessagePanel$EdtTextPane` (`UiToolPlugin.java:954`) and verify outputs via `fiji_image_list`, `fiji_results_read`, `fiji_script_list`, and `fiji_script_read_content`. |
| Tool trace, conversation list, and welcome link | Small UI defects | `ActivityLog` toggle is a `JLabel` with a `MouseAdapter` (`ActivityLog.java:72, 93-99`), so `UiToolPlugin` cannot click it to show Gemma4 tool calls. `Conversation` lacks `toString()`, so `ConversationComboBox` lists object identities (`AWTDialogUtils.java:543`). `FijiAssistantChat.java:159-161` passes `TOUR_LINK` as the 5th `.formatted(...)` argument instead of the 1st. |
| Window positioning, pacing, and scope gating | Missing today | `fiji_ui_windows_read` returns window bounds, but no tool reports monitor geometry, moves or resizes windows, pauses between UI beats, or resets `Fiji_Chat` preferences. `DefaultAssistantService.createAssistant()` (`DefaultAssistantService.java:79`) passes `aiToolService.getToolsWithExecutors()` unfiltered to integrated chat, so adding presenter-only tools requires filtering them out of integrated chat and gating them in `DefaultMCPService`. |

## Architecture and design choices

### 1. Packaging format

Store the teacher workflow as an Agent Skill at `.github/skills/fiji-ai-connect-demo/` with modular progressive-disclosure reference files.

| File | Responsibility |
|---|---|
| `.github/skills/fiji-ai-connect-demo/SKILL.md` | Presenter persona, pacing rules, interactive menu, reset flow, stage layout conventions, and tool-use guardrails. |
| `.github/skills/fiji-ai-connect-demo/references/tour-update-site.md` | Update site mini-tour and offline fallback. |
| `.github/skills/fiji-ai-connect-demo/references/tour-menus.md` | API key vault and MCP server management mini-tours. |
| `.github/skills/fiji-ai-connect-demo/references/tour-chat-setup.md` | Fresh model and provider selector mini-tour. |
| `.github/skills/fiji-ai-connect-demo/references/tour-gemma-workflow.md` | Chat UI tour, inspect mode, Gemma4 Blobs analysis, and script conversion. |
| `.github/skills/fiji-ai-connect-demo/references/grant-roadmap.md` | OS4LS grant context, talking points, and next-phase summary. |
| `.github/skills/fiji-ai-connect-demo/PROMPT.md` | Compact copy-paste kickoff prompt for MCP clients that do not auto-discover `.github/skills/` (such as Claude Desktop with `.mcpb`). |

Rationale:

- `doc/GUIDANCE_ARCHITECTURE.md` keeps shared scientific Fiji knowledge in `AgentGuide` plugins and keeps external-client workflows in `.github/skills/`. Keeping demo instructions out of `AgentGuide` avoids polluting local Gemma4's guidance catalog.
- One canonical skill folder prevents drift across AI clients while `PROMPT.md` covers clients without skill discovery.
- Progressive disclosure loads only the mini-tour the audience selects, keeping teacher latency low.

### 2. Tour menu, pacing, and audience interaction

Use a split-screen layout on the demo laptop. Fiji occupies the left 65% of the primary monitor (the stage) and the teacher chat window occupies the right 35% with enlarged font size so standing visitors can read prompts and commentary.

Default express loop (target 3 to 4 minutes):

1. Open the fresh `"Fiji Chat"` selector to compare local Gemma4 privacy and demand meters against cloud providers.
2. Enter Gemma4 chat, walk through 2 to 3 key steps of the interactive tour and inspect mode, and close the tour.
3. Ask Gemma4 to open Blobs and count the objects, narrate the tool execution, and inspect the image and Results Table.
4. Ask Gemma4 to turn the workflow into a reusable Fiji script and display the generated script in the Script Editor.
5. Share a 20 second OS4LS roadmap wrap-up and invite questions.

Menu choices presented after each stage keep table interactions brisk through single-token replies.

| Choice | Tour stop | Target time |
|---|---|---|
| `1` | Installation via the `Fiji AI Connect` update site (optional) | 45 s |
| `2` | New menu items, API Key Vault and MCP Server Management (optional) | 60 s |
| `3` | Fresh Fiji Chat model and provider selector | 45 s |
| `4a` | Chat UI guided tour and inspect mode | 45 s |
| `4b` | Count objects in Blobs with local Gemma4 | 60 to 90 s |
| `4c` | Convert the Blobs analysis into a reproducible script | 45 to 60 s |
| `express` | Run the default 3 to 4 minute loop (stops 3, 4a, 4b, and 4c) | 3 to 4 min |
| `next` or `back` | Step forward or repeat the previous stop | Varies |
| `reset` | Close sample windows, clear results, and reset Fiji Chat to the selector | 10 s |

Visitors can also ask a free-form question at any prompt.

Commentary and pacing rules:

- Emit 2 to 4 short sentences per beat explaining what Fiji is doing and why it matters.
- Pause 1 to 2 seconds between visible UI clicks so visitors can follow each window change.
- Pause between mini-tour stops to invite visitor questions before advancing.
- Keep local Gemma4 pre-pulled and pre-warmed in Ollama before the demonstration hour starts.

### 3. Opt-in presenter tool scope (stretch goal)

If implemented in Phase 3, isolate presenter-only tools cleanly behind an opt-in `ToolScope`:

- Add `ToolScope.PRESENTER = "fiji:presenter"` in `src/main/java/sc/fiji/llm/tools/ToolScope.java`.
- Gate MCP exposure behind an explicit launch override (`-Dsc.fiji.mcp.presenterTools=true` or `FIJI_MCP_PRESENTER_TOOLS=true`, default `false`).
- Update `DefaultAssistantService` to exclude `ToolScope.PRESENTER` unconditionally so integrated Fiji Chat (Gemma4) never receives presenter tools.
- Update `DefaultMCPService.getMcpTools()` to exclude `ToolScope.CHAT` always and exclude `ToolScope.PRESENTER` unless the opt-in flag is enabled.
- Add `PresenterToolPlugin` (`src/main/java/sc/fiji/llm/ui/PresenterToolPlugin.java`, scope `ToolScope.PRESENTER`) with four focused tools prefixed `fiji_presenter_` to satisfy `DefaultMCPServiceIT`.
  - **`fiji_presenter_screen_info`.** Returns screen device IDs, bounds, usable desktop insets, and suggested stage bounds. Reports geometry only and captures no desktop pixels, which avoids accidental exposure of non-Fiji windows.
  - **`fiji_presenter_window_arrange`.** Moves, resizes, and optionally raises one uniquely matched Fiji-owned window, with bounded `animate_ms` (0 to 1500 ms, default 450 ms) driven by an ease-in-out Swing timer for human-speed movement without taking over the OS mouse cursor.
  - **`fiji_presenter_wait`.** Performs a bounded pause (`duration_ms`, 100 to 5000 ms) for human pacing, or waits for chat idle (`wait_for_chat_idle: true`, `timeout_ms` up to 30000 ms) so any MCP client without shell access can wait for Gemma4 without spamming polling turns.
  - **`fiji_presenter_chat_reset`.** Removes `Fiji_Chat.AUTO_RUN`, closes open `Fiji Chat` cleanly if requested, and optionally closes open sample images and Results tables so resets between visitors are deterministic.

## Phase dependency graph

```text
Phase 0: Empirical prototype and timing probe (no code edits)
   |
   +--> Phase 1: MVP teacher skill and portable kickoff prompt (existing MCP tools only)
   |       |
   |       +--> Phase 4: Integration, timed rehearsals, offline fallback, and pre-flight
   |               ^
   +--> Phase 2: General Fiji Chat UI fixes (ActivityLog, Conversation.toString, TOUR_LINK, inspect mode)
   |       |
   +--> Phase 3 (Stretch): Opt-in ToolScope.PRESENTER and PresenterToolPlugin
           |
           +--> Phase 4
```

Phases 1, 2, and 3 can proceed in sequence or parallel after Phase 0. Finishing Phase 1 first guarantees a working, rehearsable demo before touching any Java code.

## Detailed verifiable phases

### Phase 0. Empirical prototype and laptop timing probe

- **Prerequisites.** Demo laptop with `Fiji-latest`, `fiji-llm` installed, Ollama running with `Gemma4 (Ollama)` models pulled, and an MCP client connected to Fiji MCP.
- **Files touched.** None. Record timing findings in this plan.
- **Single change delivered.** Measure real end-to-end timings and verify every tricky UI interaction on the actual demo hardware before writing skill scripts or Java fixes.
- **Observable outcome.** Recorded timing table comparing Gemma4 `XS (4B)` and `S (12B)` warmup, Blobs analysis, and script generation on battery power, plus verified UI paths for `SitesDialog`, `Manage_Keys`, `Manage_MCP`, `Fiji_Chat`, and `InteractiveGuide`.
- **Verification checklist.**
  - [ ] Measure wall-clock time on battery for Gemma4 `XS (4B)` and `S (12B)` on "open blobs and count the objects" followed by "convert this to a Fiji script". Confirm which alias fits inside the 3 to 5 minute table budget.
  - [ ] Verify `fiji_command_run` for `ImageJUpdater`, then `Manage Update Sites`, then filtering `Search:` for `"Fiji AI Connect"`, reading the row, and closing cleanly.
  - [ ] Verify `fiji_command_run` for `Manage_MCP` (including `View tools...` and `fiji_ui_dialog_close("Fiji MCP Tools")`) and `Manage_Keys` (after vault unlock).
  - [ ] Verify `InteractiveGuide` blank-title popup interaction (`window_title: ""`, `window_class_name: "javax.swing.JDialog"`) through `Next` and `Stop`.
  - [ ] Verify driving Gemma4 in `Fiji Chat` via `set_text` and `click`, detecting idle via `inputArea.enabled`, and reading full reply HTML from `EdtTextPane`.
  - [ ] Record exact screen resolution and split-screen stage dimensions for the demo laptop.
- **Review gate.** Confirm target Gemma4 model size, whether Phase 2 UI fixes are needed, and whether Phase 3 presenter tools fit the pre-December 16 schedule.

### Phase 1. MVP teacher skill and portable kickoff prompt

- **Prerequisites.** Phase 0 timing results and OS4LS grant context (or a placeholder roadmap section).
- **Files touched.**
  - `.github/skills/fiji-ai-connect-demo/SKILL.md`
  - `.github/skills/fiji-ai-connect-demo/PROMPT.md`
  - `.github/skills/fiji-ai-connect-demo/references/tour-update-site.md`
  - `.github/skills/fiji-ai-connect-demo/references/tour-menus.md`
  - `.github/skills/fiji-ai-connect-demo/references/tour-chat-setup.md`
  - `.github/skills/fiji-ai-connect-demo/references/tour-gemma-workflow.md`
  - `.github/skills/fiji-ai-connect-demo/references/grant-roadmap.md`
  - `README.md` (link bundled skill in `Bundled agent and workflow skills`)
- **Single change delivered.** Ship a complete, MCP-client-agnostic teacher skill that runs all proposed mini-tours, menu navigation, commentary, Q&A pauses, and clean resets using today's existing MCP tools.
- **Observable outcome.** Any MCP-connected AI client can load the skill or `PROMPT.md`, present the menu, execute the express 3 to 4 minute loop or individual mini-tours against live Fiji, and reset back to the fresh selector screen.
- **Verification checklist.**
  - [ ] Run `mvn -Dtest=DocumentationSyncTest test` to confirm all Markdown links remain valid.
  - [ ] Run one full live express loop (stops 3, 4a, 4b, 4c, then reset) from an external MCP client against live Fiji without manual intervention.
  - [ ] Test at least two different MCP clients or models (for example Antigravity and Claude Desktop or VS Code Copilot) to verify instructions are not client-specific.
  - [ ] Verify the offline fallback path for Tour 1 (`fiji_system_list_update_sites`) when network access is unavailable.
- **Review gate.** Human review of tone, commentary brevity, Q&A cadence, and grant talking points before rehearsing or adding Java changes.

### Phase 2. General Fiji Chat UI accessibility and inspect-mode fixes

- **Prerequisites.** Phase 0 confirms which UI gaps affect the demo; user approves modifying Java UI classes.
- **Files touched.**
  - `src/main/java/sc/fiji/llm/ui/ActivityLog.java` (make toggle an accessible borderless `JButton` or expose button semantics so `UiToolPlugin` and keyboard users can expand Gemma4 tool traces)
  - `src/main/java/sc/fiji/llm/chat/Conversation.java` (override `toString()` to return display name so `ConversationComboBox` reports readable labels)
  - `src/main/java/sc/fiji/llm/ui/FijiAssistantChat.java` (fix `.formatted(...)` `TOUR_LINK` argument order at lines 159 to 161)
  - `src/main/java/sc/fiji/llm/ui/InteractiveGuide.java` and `src/main/java/sc/fiji/llm/ui/AWTDialogUtils.java` (ensure inspect mode intercepts or handles simulated inspection clicks safely instead of firing the underlying button action)
  - Unit and integration tests under `src/test/java/sc/fiji/llm/ui/` and `src/test/java/sc/fiji/llm/chat/`
  - `doc/INTEGRATION_TESTS.md` (when observable agent UI behavior changes)
- **Single change delivered.** Fix four concrete Fiji Chat UI defects so both human keyboard users and MCP agents can expand Activity Logs, read conversation names, click the welcome tour link, and safely trigger Inspect Mode callouts.
- **Observable outcome.** Clicking `ActivityLog` expands Gemma4's tool call trace in `Fiji Chat`. `ConversationComboBox` lists readable names. Clicking a control while Inspect Mode is active shows its orange inspect callout rather than executing the underlying action.
- **Verification checklist.**
  - [ ] Add focused unit tests (`*Test`) for `Conversation.toString()`, `ActivityLog` button accessibility, `FijiAssistantChat` welcome HTML formatting, and inspect-mode dispatch.
  - [ ] Run `mvn test` and confirm all unit tests pass quickly and quietly.
  - [ ] Run `mvn verify` (including `*IT` Swing and MCP tests) and confirm a green pass.
  - [ ] Verify live in Fiji via MCP: toggle Inspect Mode on, inspect a toolbar button (confirm the callout appears and the underlying action does not fire), then expand Gemma4's `ActivityLog` after a Blobs run.
- **Review gate.** Code diff review and `/audit-comments` pass before merging into the demo build or starting Phase 3.

### Phase 3 (Stretch). Opt-in presenter tool scope and stage control tools

- **Prerequisites.** Phase 1 works cleanly; user confirms that window arrangement, built-in pacing, and one-call reset fit the remaining time before December 16.
- **Files touched.**
  - `src/main/java/sc/fiji/llm/tools/ToolScope.java` (add `PRESENTER = "fiji:presenter"`)
  - `src/main/java/sc/fiji/llm/assistant/DefaultAssistantService.java` (exclude `ToolScope.PRESENTER` from integrated chat tools)
  - `src/main/java/sc/fiji/llm/mcp/MCPService.java` and `src/main/java/sc/fiji/llm/mcp/DefaultMCPService.java` (read `sc.fiji.mcp.presenterTools` and `FIJI_MCP_PRESENTER_TOOLS` opt-in flag, default `false`, and gate `ToolScope.PRESENTER` exposure)
  - `src/main/java/sc/fiji/llm/ui/PresenterToolPlugin.java` (new `@Plugin(type = AiToolPlugin.class)` with `fiji_presenter_screen_info`, `fiji_presenter_window_arrange`, `fiji_presenter_wait`, and `fiji_presenter_chat_reset`; run `mvn license:update-file-header`)
  - `src/test/java/sc/fiji/llm/tools/DefaultAiToolServiceTest.java` (verify snake_case `@P` names and scope registration)
  - `src/test/java/sc/fiji/llm/assistant/DefaultAssistantServiceTest.java` (verify `PRESENTER` tools are never given to integrated chat)
  - `src/test/java/sc/fiji/llm/mcp/DefaultMCPServiceIT.java` (verify `PRESENTER` tools are absent by default and present when opted in)
  - `src/test/java/sc/fiji/llm/ui/PresenterToolPluginIT.java` (verify screen info, animated window bounds update, bounded wait, and chat reset)
  - `doc/TECHNICAL_SUMMARY.md`, `README.md`, `doc/INTEGRATION_TESTS.md`, and `doc/GUIDANCE_ARCHITECTURE.md` (sync docs per `AGENTS.md` and `DocumentationSyncTest`)
- **Single change delivered.** Add opt-in, scope-protected presenter tools that give an external teacher LLM screen geometry, smooth human-speed Fiji window positioning, cross-client pacing and Gemma4 idle waiting, and one-call chat reset without affecting default Fiji users or integrated Gemma4 chat.
- **Observable outcome.** With default Fiji startup, zero presenter tools appear in MCP or integrated chat. With `FIJI_MCP_PRESENTER_TOOLS=true`, the teacher arranges `ImageJ`, `Fiji Chat`, `blobs.gif`, `Results`, and `Script Editor` cleanly inside the left stage region using smooth animated moves without covering the right-hand chat pane.
- **Verification checklist.**
  - [ ] Run `mvn license:update-file-header` on all new Java files.
  - [ ] Run `mvn test` (including `DocumentationSyncTest` and `DefaultAiToolServiceTest`).
  - [ ] Run `mvn verify` (including `DefaultMCPServiceIT` for both default-off and opted-in presenter modes, plus `PresenterToolPluginIT`).
  - [ ] Verify live via MCP on the demo laptop: confirm `fiji_presenter_window_arrange` animates `Fiji Chat` and `blobs.gif` inside the left 65% stage without occluding the right 35% teacher chat window, and confirm `fiji_presenter_chat_reset` cleanly returns to the fresh model selector.
- **Review gate.** Security and scope review confirming default-off behavior, no pixel capture of non-Fiji desktop windows, bounded animation and wait caps, and full `DocumentationSyncTest` compliance.

### Phase 4. Integration, live rehearsal, and pre-flight checklist

- **Prerequisites.** Phase 1 complete (plus Phase 2 and Phase 3 if executed); OS4LS grant context provided.
- **Files touched.**
  - `.github/skills/fiji-ai-connect-demo/SKILL.md` and `references/*.md` (auto-use `fiji_presenter_*` tools when present, fall back gracefully to Phase 1 steps when absent, and finalize grant roadmap messaging)
  - `.github/skills/fiji-ai-connect-demo/PREFLIGHT.md` (day-of setup checklist for the demo laptop and optional colleague handoff at the 30 minute swap)
- **Single change delivered.** Finalize the rehearsed, timed demonstration package and day-of operational runbook.
- **Observable outcome.** Three consecutive timed runs complete within 3 to 5 minutes each on battery power, including reset between runs, with verified recovery steps for Wi-Fi loss and Gemma4 latency spikes.
- **Verification checklist.**
  - [ ] Complete three timed end-to-end express runs on battery power (target under 4 minutes including commentary and reset).
  - [ ] Practice one ad-hoc branch into Tour 1 (Update site) and Tour 2 (`Manage_Keys` and `Manage_MCP`) and return to the menu.
  - [ ] Simulate conference Wi-Fi drop: confirm local Fiji Chat with Gemma4 still runs standalone if the external cloud teacher loses connectivity, and confirm Tour 1 falls back to `fiji_system_list_update_sites`.
  - [ ] Verify colleague handoff using `PREFLIGHT.md` if swapping at the 30 minute mark.
- **Review gate.** Final user sign-off on demo script, pacing, and whether to merge or keep temporary planning artifacts separate before releasing.

## Open questions and grant context needed

Before starting Phase 0 and Phase 1, confirm these items:

1. **Grant submission and roadmap context.** What concrete OS4LS grant goals, milestones, and upcoming deliverables do you want the teacher to highlight?
2. **Audience profile.** Expect mostly funders, open-source maintainers, bioimage scientists, or a mix?
3. **Demo laptop environment.** Operating system, GPU and VRAM (to size Gemma4 `XS` vs `S`), screen resolution, and battery behavior under Ollama load.
4. **Teacher AI client and staffing.** Which client and model will play the teacher on December 16 (Antigravity, Claude Desktop, VS Code Copilot, or Claude Code), and will you staff the table solo or swap with a colleague?
5. **Scope target before December 16.** Confirm locking in Phases 0 and 1 first, and decide whether to target Phase 2 (general UI fixes) and Phase 3 (opt-in presenter tools) in the same sprint or treat Phase 3 as post-MVP polish.

## Progress tracker

- [x] Codebase feasibility audit completed against `main`
- [x] Branch `os4ls-demo` created and initial plan committed
- [ ] Phase 0. Empirical prototype and laptop timing probe
- [ ] Phase 1. MVP teacher skill and portable kickoff prompt
- [ ] Phase 2. General Fiji Chat UI fixes (pending confirmation)
- [ ] Phase 3. Opt-in presenter tools (stretch, pending confirmation)
- [ ] Phase 4. Rehearsal, offline fallback, and pre-flight checklist
