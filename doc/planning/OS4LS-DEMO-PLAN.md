# OS4LS interactive demo plan

## Goal and event constraints

Deliver a repeatable, LLM-guided live demonstration of Fiji AI Connect for the Open Source for Science Fund (OS4LS) Project Demonstration on Wednesday, December 16, 2026, from 4:00 to 5:00 PM PT, built as a reusable teaching skill that other labs and instructors can also run.

Event and operational constraints:

- Table format on a 32 GB Apple Silicon MacBook Pro running on battery power.
- Solo staffing for the full 60 minute session, so resets and navigation between visitors must stay fast and low-effort.
- Drop-in and drop-out visitors staying 3 to 5 minutes per loop.
- Primary OS4LS audience of peer grant recipients and funder staff, while keeping the skill flexible for general lab demos and developer audiences.
- Primary teacher setup is Antigravity with Gemini 4 Neon (`Medium`, locked in during Phase 0) driving local `Gemma4 S (12B)` in Fiji Chat, paired with a manual human-teacher fallback script if conference Wi-Fi fails.
- First-party tool directive: use the architecture we built end-to-end. Route all Fiji actions and updates through `fiji-mcp` without bypassing the MCP bridge, and let Fiji Chat marshal local model selection and automatic Ollama downloads rather than introducing standalone CLI pull or probe paths.
- Hands-on walkthrough showing what Fiji AI Connect does today and what the OS4LS grant funds next.

## OS4LS grant context and roadmap mapping

The grant proposal is *Extensible AI Support for Reproducible Workflows in Fiji* (Applicant Kevin Eliceiri, UW-Madison and LOCI).

Core thesis for visitors:

- Fiji has thousands of community plugins, creating a steep onboarding barrier for new scientists.
- Existing AI projects in the ecosystem (such as CopilotJ, Agentic-J, and ImageJ Pipeline Builder) validate strong demand, yet isolated toolsets and custom workflow formats risk fragmentation and maintenance abandonment.
- As core Fiji maintainers, the team is building a BSD-2-clause, SciJava `@Plugin`-based framework directly into Fiji with three unified layers. Those layers are a central annotated tool registry, a native MCP server (giving external AI clients and IDEs a "machine-eye view" of Fiji), and an integrated Fiji Chat UI prioritizing local open-weight models and standard reproducible scripts.
- **High-leverage co-funding.** Base Fiji maintenance is funded by NIH COBA, and workshop logistics are leveraged through COBA, BINA ATLAS, and Morgridge and UW-Madison, so 100% of OS4LS funds directly power engineering, testing, and release of the AI framework.

What exists today vs. what the OS4LS grant builds next across all five goals:

| Grant goal | Working today (demo live) | Planned next (OS4LS milestones) |
|---|---|---|
| Goal 1. Core agentic tool support | Script Editor, command execution, macro recorder, UI inspection, open images, Results Table, ROIs, and update-site tools (Milestones 1.1 to 1.3). | Build the Fiji Agentic Evaluation Harness (Fiji-AEH) across three difficulty tiers (Milestone 1.4; Year 2 targets of 90% Pass@5 on Tiers 1 and 2, and 70% on Tier 3 for frontier cloud models). |
| Goal 2. Integrated chat prioritizing local LLMs | Integrated Fiji Chat with curated local `Gemma4 (Ollama)` defaults, privacy controls, and bounded `AgentGuide` shared guidance (Milestone 2.1 started). | Expand documentation and RAG retrieval tuning, and publish Fiji-specific instruction-tuned local model configurations on Hugging Face (Milestones 2.1 and 2.2; Year 2 local targets of 80% Pass@5 on Tiers 1 and 2, and 60% on Tier 3). |
| Goal 3. LLM-first intro to Fiji workshop | In-app interactive tour, workshop outline (`WORKSHOP-PLAN.md`), and this reusable teacher skill. | Pilot the "LLM-First" Intro to Fiji workshop at I2K 2026 and UW-Madison, run BINA ATLAS UI/UX hackathons, and establish a semi-annual "Using LLMs in Fiji" curriculum targeting over 80% participant confidence (Milestones 3.1 and 3.2). |
| Goal 4. Libraries released and deployed | Opt-in `Fiji AI Connect` update site (`https://sites.imagej.net/Fiji-chat/`) for rapid testing without destabilizing Fiji. | Release stable 1.0 artifacts to SciJava Maven and Maven Central, and bundle into the primary `fiji-latest` update site and main Fiji download so 100% of up-to-date users get Fiji Chat and Fiji MCP automatically (Milestones 4.1 and 4.2). |
| Goal 5. Community adoption and integration | Formalized SciJava `@Plugin` extension points (`AiToolPlugin`, `LLMProvider`, `AgentGuide`, `ContextItemSupplier`). | Refactor at least one existing ecosystem AI project (such as CopilotJ) onto this framework, publish a reference plugin integration (such as TrackMate or BigStitcher), and run developer sprints targeting at least two independent community adopters (Milestones 5.1 and 5.2). |

## Hardware and platform re-assessment

Running on a **32 GB Apple Silicon MacBook Pro** removes the primary hardware bottleneck while introducing four macOS-specific checks:

1. **Local Gemma4 capacity and battery.** 32 GB unified memory comfortably runs both `Gemma4 XS (4B)` and `Gemma4 S (12B)` on Apple Metal with strong battery endurance. Phase 0 timed both aliases on battery and locked in `Gemma4 S (12B)` (72s warm across Blobs analysis and `.ijm` macro export).
2. **Antigravity + Gemini 4 Neon thinking latency.** High thinking levels add silent pauses before each tool call. Phase 0 compared `Low` and `Medium` on a 5-step MCP sequence and locked in `Medium` (22s total, 0 tool errors) for brisk narration and strong live Q&A.
3. **macOS Screen Recording and menu-bar behavior.** `fiji_ui_screen_capture` uses `java.awt.Robot.createScreenCapture` and triggers a macOS Screen Recording permission check if ungranted, whereas `fiji_ui_screenshot` paints offscreen and needs no OS permission. ImageJ's AWT menu bar sits in the macOS system menu bar, and window placement must respect the macOS menu bar and Dock via `Toolkit.getScreenInsets()`.
4. **Deploying local Java changes to the Mac.** Any Phase 2 or Phase 3 Java changes built during this sprint must be deployed to the MacBook Pro's `Fiji.app` (via local JAR install or update-site publish) and verified directly on macOS before December 16.

## Codebase feasibility audit

All findings below were verified against `main` before planning.

| Mini-tour stop | Current status | Verified behavior and limits |
|---|---|---|
| Fiji main menu (`Help > Update...`, `Help > Assistants > ...`) | Partial workaround | `ij.ImageJ` uses an AWT `MenuBar`, not a Swing `JMenuBar`. `fiji_ui_menu_read` and `fiji_ui_control_interact` reject it (`AWTDialogUtils.java:329-333`). Launch commands directly with `fiji_command_search` and `fiji_command_run` instead. |
| 1. Update site (`Fiji AI Connect`) | Works with search filter | `ImageJUpdater` runs via `fiji_command_run` and may open a modal `JOptionPane` (`blocked_by_dialog`), handled by `fiji_ui_dialog_respond`. Click `Manage Update Sites` to open `SitesDialog`. Because `AWTDialogUtils.tableData()` caps reads at 100 rows (`AWTDialogUtils.java:95, 601`), set the `Search:` field to `"Fiji AI Connect"` first. `UiToolPlugin` selects rows only and cannot toggle the column 0 boolean checkbox (`AWTDialogUtils.java:955-964`), which is safe because the demo install already has the site enabled. If conference Wi-Fi fails, fall back to `fiji_system_list_update_sites(name_filter: "Fiji")`. |
| 2a. API key management (`Manage_Keys`) | Blocked if vault is locked | If `.fiji-llm/api-keys.kdbx` is locked, `Manage_Keys.initialize()` (`Manage_Keys.java:203`) opens `"Unlock API Key Vault"` with a `JPasswordField`. `AWTDialogUtils` redacts and blocks `set_text` on password fields (`AWTDialogUtils.java:900-902`). Unlock the vault during pre-flight, or pause for the human presenter to enter the master password. Once unlocked, display is safe because `Manage_Keys.providerChanged()` (`Manage_Keys.java:320`) masks stored keys as literal `"********"`. |
| 2b. MCP server management (`Manage_MCP`) | Works with two minor quirks | Opens as a modal dialog via `fiji_command_run`. When Fiji launches through `fiji-mcp`, port and startup inputs render as read-only override notices (`Manage_MCP.java:155-215`). Clicking `View tools...` opens modal `"Fiji MCP Tools"` with a collapsed `JTree` (`SwingMCPToolViewer.java:107-119`) that `UiToolPlugin` cannot expand, and with no Close button, so dismiss it with `fiji_ui_dialog_close("Fiji MCP Tools")`. |
| 3. Fresh `Fiji_Chat` model selector | Works via gear button reset | `Fiji_Chat` skips the selector dialog when `PrefService` key `sc.fiji.chat.autoRunChat` (`Fiji_Chat.AUTO_RUN`) is `true` (`Fiji_Chat.java:158-162`). Clicking the top-right gear button (`configureChatButton`) clears `AUTO_RUN`, closes chat, and reopens the `"Fiji Chat..."` selector `JDialog` (`FijiAssistantChat.java:1556-1563`). The fresh selector dialog title is `"Fiji Chat..."` (with ellipsis), not `"Fiji Chat"`, and `inputArea` stays briefly disabled right after clicking `OK` while the assistant initializes. |
| 4a. Chat UI tour and inspect mode | Tour works; inspect clicks fail | Clicking `guideButton` starts the 13 step `InteractiveGuide` tour. Its popups are blank-titled `JDialog`s (`InteractiveGuide.java:344-346`), which `fiji_ui_dialog_respond` rejects (`UiToolPlugin.java:854`). Click `Next`, `Stop`, or `Done` via `fiji_ui_controls_read(window_title: "", window_class_name: "javax.swing.JDialog")` and `fiji_ui_control_interact`. Toggling `inspectButton` highlights controls visually, but `fiji_ui_control_interact` calls `AbstractButton.doClick()` directly and bypasses `InteractiveGuide.inspectGlassPane` (`InteractiveGuide.java:106-125`), triggering real button actions instead of inspect callouts. |
| 4b and 4c. Gemma4 on Blobs and script export | Works today | Type into `inputArea` with `set_text` and click `sendStopButton` (`"Send message"`). Detect streaming completion via `fiji_ui_controls_read("Fiji Chat")` when `inputArea.enabled` returns to `true`, `sendStopButton.text` returns to `"Send message"`, and `ThinkingIndicator` hides. Do not check `sendStopButton.enabled`, which stays `true` as `"Interrupt the assistant"` during streaming (`FijiAssistantChat.java:1282-1295`). Read full untruncated assistant HTML from `ChatMessagePanel$EdtTextPane` (`UiToolPlugin.java:954`) and verify outputs via `fiji_image_list`, `fiji_results_read`, `fiji_script_list`, and `fiji_script_read_content`. |
| Tool trace, conversation list, and welcome link | Small UI defects | `ActivityLog` toggle is a `JLabel` with a `MouseAdapter` (`ActivityLog.java:72, 93-99`), so `UiToolPlugin` cannot click it to show Gemma4 tool calls. `Conversation` lacks `toString()`, so `ConversationComboBox` lists object identities (`AWTDialogUtils.java:543`). `FijiAssistantChat.java:159-161` passes `TOUR_LINK` as the 5th `.formatted(...)` argument instead of the 1st. |
| Window positioning, pacing, and scope gating | Missing today | `fiji_ui_windows_read` returns window bounds, but no tool reports monitor geometry, moves or resizes windows, pauses between UI beats, or resets `Fiji_Chat` preferences. `DefaultAssistantService.createAssistant()` (`DefaultAssistantService.java:79`) passes `aiToolService.getToolsWithExecutors()` unfiltered to integrated chat, so adding presenter-only tools requires filtering them out of integrated chat and gating them in `DefaultMCPService`. |

## Architecture and design choices

### 1. Reusable skill structure and flexible audience profiles

Store the teacher workflow as an Agent Skill at `.github/skills/fiji-ai-connect-demo/` with modular progressive-disclosure reference files. Separate the core demo mechanics from audience framing so other labs, workshop instructors, and plugin developers can run the same skill without editing tour procedures.

| File | Responsibility |
|---|---|
| `.github/skills/fiji-ai-connect-demo/SKILL.md` | Presenter persona, audience profile selection (`general`, `os4ls`, `developers`), pacing rules, interactive menu, reset flow, stage layout conventions, and tool-use guardrails. |
| `.github/skills/fiji-ai-connect-demo/references/tour-update-site.md` | Update site mini-tour and offline fallback. |
| `.github/skills/fiji-ai-connect-demo/references/tour-menus.md` | API key vault and MCP server management mini-tours. |
| `.github/skills/fiji-ai-connect-demo/references/tour-chat-setup.md` | Fresh model and provider selector mini-tour. |
| `.github/skills/fiji-ai-connect-demo/references/tour-gemma-workflow.md` | Chat UI tour, inspect mode, Gemma4 Blobs analysis, and script conversion. |
| `.github/skills/fiji-ai-connect-demo/references/audiences/general.md` | Framing for biology labs and bench scientists (onboarding, privacy, reproducible scripts), and the default demo profile for OS4LS table visitors. |
| `.github/skills/fiji-ai-connect-demo/references/audiences/developers.md` | Framing for Fiji/ImageJ plugin developers (`AiToolPlugin`, `LLMProvider`, `AgentGuide`, `ToolScope`, MCP transport). |
| `.github/skills/fiji-ai-connect-demo/references/human-fallback.md` | Printable, zero-Wi-Fi human-teacher script with exact clicks, copy-paste Gemma4 prompts, talking points, and manual reset steps if the remote cloud controller drops offline. |
| `.github/skills/fiji-ai-connect-demo/PROMPT.md` | Compact copy-paste kickoff prompt for MCP clients that do not auto-discover `.github/skills/` (such as Claude Desktop with `.mcpb`). |

Rationale:

- `doc/GUIDANCE_ARCHITECTURE.md` keeps shared scientific Fiji knowledge in `AgentGuide` plugins and keeps external-client workflows in `.github/skills/`. Keeping demo instructions out of `AgentGuide` avoids polluting local Gemma4's guidance catalog.
- Audience profiles in `references/audiences/` let the teacher ask once at startup (or accept `general` or `developers`) and adapt commentary without duplicating tour steps. Keeping grant-specific details out of the bundled skill avoids over-fitting; use `general` for standard demos (including OS4LS) and answer grant questions directly in conversation.
- `references/human-fallback.md` turns a conference Wi-Fi outage into a live proof of Goal 2 (completely offline local LLM assistance on a MacBook Pro).

### 2. Tour menu, pacing, and solo-staffing workflow

Use a split-screen layout on the MacBook Pro. Fiji occupies the left 65% of the screen (the stage) and Antigravity's chat pane occupies the right 35% with zoomed text so standing visitors can read prompts and commentary over your shoulder.

Default express loop (target 3 to 4 minutes):

1. Open the fresh `"Fiji Chat"` selector to compare local Gemma4 privacy and demand meters against cloud providers.
2. Enter Gemma4 chat, walk through 2 to 3 key steps of the interactive tour and inspect mode, and close the tour.
3. Ask Gemma4 to open Blobs and count the objects, narrate the tool execution, and inspect the image and Results Table.
4. Ask Gemma4 to turn the workflow into a reusable Fiji script and display the generated script in the Script Editor.
5. Share a 20 second audience-tailored wrap-up and invite questions.

Menu choices presented after each stage keep solo table interactions brisk through single-token replies.

| Choice | Tour stop | Target time |
|---|---|---|
| `1` | Installation via the `Fiji AI Connect` update site (optional) | 45 s |
| `2` | New menu items, API Key Vault and MCP Server Management (optional) | 60 s |
| `3` | Fresh Fiji Chat model and provider selector | 45 s |
| `4a` | Chat UI guided tour and inspect mode | 45 s |
| `4b` | Count objects in Blobs with local Gemma4 | 60 to 90 s |
| `4c` | Convert the Blobs analysis into a reproducible script | 45 to 60 s |
| `express` | Run the default 3 to 4 minute loop (stops 3, 4a, 4b, and 4c) | 3 to 4 min |
| `audience <name>` | Switch commentary lens (`general` or `developers`) | Instant |
| `next` or `back` | Step forward or repeat the previous stop | Varies |
| `reset` | Close sample windows, clear results, and reset Fiji Chat to the selector | 10 s |

Visitors can also ask a free-form question at any prompt.

Commentary and pacing rules:

- Emit 2 to 4 short sentences per beat explaining what Fiji is doing and why it matters.
- Pause 1 to 2 seconds between visible UI clicks so visitors can follow each window change.
- Pause between mini-tour stops to invite visitor questions before advancing.
- Keep local Gemma4 pre-pulled and pre-warmed in Ollama (`OLLAMA_KEEP_ALIVE`) before the demonstration hour starts.

### 3. Opt-in presenter tool scope (Phase 3)

Isolate presenter-only tools cleanly behind an opt-in `ToolScope`:

- Add `ToolScope.PRESENTER = "fiji:presenter"` in `src/main/java/sc/fiji/llm/tools/ToolScope.java`.
- Gate MCP exposure behind an explicit launch override (`-Dsc.fiji.mcp.presenterTools=true` or `FIJI_MCP_PRESENTER_TOOLS=true`, default `false`).
- Update `DefaultAssistantService` to exclude `ToolScope.PRESENTER` unconditionally so integrated Fiji Chat (Gemma4) never receives presenter tools.
- Update `DefaultMCPService.getMcpTools()` to exclude `ToolScope.CHAT` always and exclude `ToolScope.PRESENTER` unless the opt-in flag is enabled.
- Add `PresenterToolPlugin` (`src/main/java/sc/fiji/llm/ui/PresenterToolPlugin.java`, scope `ToolScope.PRESENTER`) with four focused tools prefixed `fiji_presenter_` to satisfy `DefaultMCPServiceIT`.
  - **`fiji_presenter_screen_info`.** Returns screen device IDs, logical bounds, usable desktop insets (accounting for macOS menu bar and Dock), and suggested stage bounds. Reports geometry only and captures no desktop pixels, which avoids accidental exposure of non-Fiji windows and avoids macOS Screen Recording prompts.
  - **`fiji_presenter_window_arrange`.** Moves, resizes, and optionally raises one uniquely matched Fiji-owned window, with bounded `animate_ms` (0 to 1500 ms, default 450 ms) driven by an ease-in-out Swing timer for human-speed movement without taking over the OS mouse cursor.
  - **`fiji_presenter_wait`.** Performs a bounded pause (`duration_ms`, 100 to 5000 ms) for human pacing, or waits for chat idle (`wait_for_chat_idle: true`, `timeout_ms` up to 30000 ms) so any MCP client without shell access can wait for Gemma4 without spamming polling turns.
  - **`fiji_presenter_chat_reset`.** Removes `Fiji_Chat.AUTO_RUN`, closes open `Fiji Chat` cleanly if requested, and optionally closes open sample images and Results tables so resets between visitors are deterministic.

### 4. Addressable codebase limitations backlog and safety boundaries

Track every limitation identified in the audit by target phase so none get lost, while explicitly preserving security boundaries.

| Item | Current limitation | Target phase |
|---|---|---|
| Inspect Mode clicks | `fiji_ui_control_interact` calls `AbstractButton.doClick()` and bypasses `InteractiveGuide.inspectGlassPane`. | Fixed on `main` (`9a1e649`) |
| ActivityLog toggle | `ActivityLog` uses a `JLabel` with a `MouseAdapter`, so agents and keyboard users cannot expand Gemma4 tool traces. | Fixed on `main` (`9a1e649`) |
| Conversation combo labels | `Conversation` lacks `toString()`, so `ConversationComboBox` lists object identities. | Fixed on `main` (`92440f0`) |
| Welcome tour link formatting | `FijiAssistantChat.java:159-161` passes `TOUR_LINK` in the wrong `.formatted(...)` argument position. | Fixed on `main` (`92440f0`) |
| Presenter scope and stage tools | No opt-in `ToolScope.PRESENTER`, screen geometry, animated window arrange, bounded wait, or chat reset tool; `DefaultAssistantService` does not filter scopes. | Phase 3 (stretch pre-Dec 16) |
| Blank-title dialog tools | `fiji_ui_dialog_respond` and `fiji_ui_dialog_close` reject blank `dialog_title`, forcing a workaround on `InteractiveGuide` popups. Allow `dialog_title: ""` plus `dialog_class_name` to match `fiji_ui_controls_read`. | Phase 5 (polish) |
| Nested modal dialog clicks in `fiji_ui_dialog_respond` | Clicking a button that opens another modal dialog (such as `"View tools..."` inside `"Manage Fiji MCP Server..."`) blocks synchronously on the EDT until the nested dialog closes. Use async `fiji_ui_control_interact` in Phase 1; make `fiji_ui_dialog_respond` async or non-blocking in Phase 5. | Phase 5 (polish) |
| Chat interrupt draining in-flight tool calls | Clicking `"Interrupt the assistant"` while a local model loops cancels the response stream, yet in-flight background tool calls can still fire briefly afterward. | Phase 5 (polish) |
| `JTree` expand/collapse and `SwingMCPToolViewer` Close button | `fiji_ui_control_interact` cannot expand collapsed tree nodes (such as `"Fiji MCP Tools"`), and `SwingMCPToolViewer` has no visible Close button. | Phase 5 (polish) |
| `JTable` row slicing and pagination | `AWTDialogUtils.tableData()` hard-caps reads at 100 rows; support bounded offset/limit or filter metadata so large tables stay inspectable without workarounds. | Phase 5 (polish) |
| `JPopupMenu` inspection | `fiji_ui_menu_read` inspects Swing `JMenuBar` only, omitting context popup menus such as `attachContextButton` (`Choose Image` and `Choose Script`). | Phase 5 (polish) |
| HTML link activation in `EdtTextPane` | Non-editable `JTextPane` hyperlinks (starter prompts and `"Take a quick tour"`) cannot be triggered via `UiToolPlugin`. | Phase 5 (polish) |
| Read-only AWT `MenuBar` structure | `ij.ImageJ` AWT `MenuBar` exposes top-level labels only; read-only submenu listing would help teaching where commands live in Fiji's menus (while keeping execution on `fiji_command_run`). | Phase 5 (polish) |
| MCP Prompt discoverability | Expose the demo skill entry point through MCP Prompts or `fiji-mcp` helper documentation so `.mcpb` desktop clients can start the demo without pasting `PROMPT.md`. | Phase 5 (polish) |
| Password field redaction and blocking | `AWTDialogUtils` redacts and blocks `set_text` on `JPasswordField` (`Manage_Keys` and vault unlock). | Keep as-is (intentional security boundary) |
| Autonomous update-site toggling | `UiToolPlugin` cannot toggle `SitesDialog` boolean cells; `UpdateSitesGuide` forbids agent mutation of update sites. | Keep as-is (intentional safety boundary) |

## Phase dependency graph

```text
Phase 0. Empirical prototype and MacBook timing probe (no code edits)
   |
   +--> Phase 1. MVP teacher skill, audience profiles, and human fallback (zero Java edits)
   |       |
   |       +--> Phase 4. Integration, macOS deployment, solo rehearsals, and pre-flight
   |               ^
   +--> Phase 2. Pre-demo Fiji Chat UI fixes (ActivityLog, Conversation, TOUR_LINK, inspect mode)
   |       |
   +--> Phase 3 (Stretch). Opt-in ToolScope.PRESENTER and PresenterToolPlugin
           |
           +--> Phase 4
                   |
                   +--> Phase 5 (Post-OS4LS polish). Remaining addressable UI and MCP limitations
```

Finishing Phase 1 first guarantees a complete, rehearsable demo (plus a zero-Wi-Fi human fallback) before changing any Java code. Phases 2 and 3 can be deployed to the MacBook Pro as independent upgrades before Phase 4, and Phase 5 captures post-event codebase hardening without crowding the five-day runway.

## Detailed verifiable phases

### Phase 0. Empirical prototype and MacBook timing probe

- **Prerequisites.** 32 GB Apple Silicon MacBook Pro with `Fiji-latest`, `fiji-llm` installed, Ollama running with `Gemma4 (Ollama)` models pulled (`XS (4B)` and `S (12B)`), and Antigravity connected to Fiji MCP with Gemini 4 Neon.
- **Files touched.** None. Record measured timings and settings in this plan.
- **Single change delivered.** Measure real end-to-end timings on the actual MacBook Pro on battery and confirm macOS UI behavior before writing skill scripts or Java fixes.
- **Observable outcome.** Recorded timing table comparing Gemma4 `XS (4B)` vs. `S (12B)` and Gemini 4 Neon thinking levels (Low vs. Medium) on Blobs analysis and script generation on battery, plus verified macOS paths for `SitesDialog`, `Manage_Keys`, `Manage_MCP`, `Fiji_Chat`, and `InteractiveGuide`.
- **Verification checklist.**
  - [x] Measure wall-clock time on battery on the MacBook Pro for Gemma4 `XS (4B)` and `S (12B)` on "open blobs and count the objects" followed by "convert this to a Fiji script". Choose the alias that fits comfortably inside the 3 to 4 minute loop.
  - [x] Compare Gemini 4 Neon thinking levels in Antigravity on a 5-step MCP sequence to pick the fastest level with zero tool-call errors.
  - [x] Verify `fiji_command_run` for `ImageJUpdater`, then `Manage Update Sites`, then filtering `Search:` for `"Fiji AI Connect"`, reading the row, and closing cleanly on macOS.
  - [x] Verify `fiji_command_run` for `Manage_MCP` (including `View tools...` and `fiji_ui_dialog_close("Fiji MCP Tools")`) and `Manage_Keys` (vault creation prompt confirmed; unlock in pre-flight).
  - [x] Verify `InteractiveGuide` blank-title popup interaction (`window_title: ""`, `window_class_name: "javax.swing.JDialog"`) through `Next` and `Stop`.
  - [x] Verify driving Gemma4 in `Fiji Chat` via `set_text` and `click`, detecting idle via `inputArea.enabled`, and reading full reply HTML from `EdtTextPane`.
  - [x] Record MacBook Pro logical screen resolution and split-screen stage dimensions (respecting macOS menu bar and Dock), and confirm whether macOS Screen Recording permission is needed (expect no if using `fiji_ui_screenshot` and geometry-only stage info).
- **Phase 0 measured results (December 11, 2026, 32 GB Apple Silicon MacBook Pro on `Battery Power`).**
  - **Local model lock-in:** `Gemma4 S (12B)` with explicit `Make Binary` and `.ijm` prompts (`"Open the Blobs sample image, run Make Binary, and count the objects with Analyze Particles."` followed by `"Convert those steps into a reusable ImageJ macro (.ijm) in the Script Editor."`). Warm execution finished both prompts in **72s** (41s + 31s) on battery, populated 64 rows in `Results`, and produced a clean `blobs_analysis.ijm` in the Script Editor.

    | Model and prompt variant | Prompt 1 (Blobs) | Prompt 2 (Script/macro) | Warm total | Outcome |
    |---|---|---|---|---|
    | `Gemma4 S (12B)` (bare prompts) | 70s (cold, 12 tools) | 43s (warm, 4 tools) | 113s (incl. cold) | Retried `Analyze > Particles` 5 times and hit threshold modal error; wrote `count_blobs.py` with Python 3 f-strings. |
    | `Gemma4 S (12B)` (`Make Binary` + `.ijm`) | 41s (warm, 7 tools) | 31s (warm, 3 tools) | 72s (1m 12s) | Clean end-to-end run: 64 rows in `Results` and clean `blobs_analysis.ijm`. |
    | `Gemma4 XS (4B)` (bare prompt) | 11s (1 tool) | Not run | Failed | Did not search commands; asked user to open an image. |
    | `Gemma4 XS (4B)` (`Auto Threshold`) | Interrupted at 80s | Not run | Failed | `Auto Threshold` defaulted to `Try all` (`Montage`), causing a retry loop on the threshold error dialog. |
    | `Gemma4 XS (4B)` (`Make Binary` + `.ijm`) | 54s (warm, 10 tools) | Interrupted at 38s | Failed | Prompt 1 succeeded (64 objects); Prompt 2 looped opening 6 copies of `blobs.gif` inside Macro Recorder. |

  - **Controller thinking level lock-in:** Gemini 4 Neon (`Medium`). Both `Low` (16s tool execution, 32s total, 0 errors) and `Medium` (11s tool execution, 22s total, 0 errors) completed the 5-step MCP sequence (`fiji_ui_windows_read`, `fiji_command_search`, open `Blobs`, `fiji_image_list`, `Close All`) briskly with zero tool errors. `Medium` gives stronger live Q&A and dialog recovery at equivalent speed.
  - **Display geometry and permissions:** Display 1 logical bounds are `1728 x 1117` at `2.0x` scale with macOS insets `top=33` (menu bar) and `bottom=77` (Dock), giving a usable desktop area of `x=0, y=33, w=1728, h=1007`. Suggested 65% left Fiji stage is `x=0, y=33, w=1123, h=1007`, leaving `x=1123, y=33, w=605, h=1007` on the right for Antigravity. `fiji_ui_screenshot` (`window_paint`) succeeded on macOS with no Screen Recording permission prompt.
  - **Verified macOS UI quirks and operational directives to encode in Phase 1 and pre-flight:**
    - Use first-party tools exclusively: route all Fiji interaction and updates through `fiji-mcp` without bypassing the MCP bridge, and let Fiji Chat marshal local model selection and automatic Ollama model downloads when a model is absent.
    - The fresh selector dialog title is `"Fiji Chat..."` (with ellipsis), not `"Fiji Chat"`, and `inputArea` stays briefly disabled right after clicking `OK` while the assistant initializes.
    - `Make Binary` is the clean zero-dialog thresholding step for the Blobs demo (avoid `Auto Threshold`, which defaults to `Try all` and produces a `Montage` window).
    - Prompt tuning note: using `Make Binary` in the demo prompt works reliably now, yet ideally Fiji Chat should complete the Blobs count from a natural goal prompt without being told to run `Make Binary` over `Auto Threshold`. Tune Fiji guidance or model instructions later if time allows so a less prescriptive prompt succeeds reliably.
    - Use async `fiji_ui_control_interact` (not `fiji_ui_dialog_respond`) to click `"View tools..."` inside `"Manage Fiji MCP Server..."`, because `"Fiji MCP Tools"` is a nested modal dialog.
    - Handle modal `"Warning"` (`"There are locally modified files!"`) after `Help > Update...` when running a local JAR build. On `/Applications/FijiLLM`, the official site appears as `"Fiji AI Connect (Preview)"` (unchecked) while the legacy `"Fiji-chat"` site (`webdav:Hinerm`) is active for `https://sites.imagej.net/Fiji-chat/`; clean up that site entry during pre-flight so visitors see a checked `"Fiji AI Connect (Preview)"` row.
    - Reset cleanly via `File > Close All` (no image save prompts), closing `"Results"` (`"(Fiji Is Just) ImageJ"` -> `"Don't Save"`), closing unsaved Script Editor tabs (`"Save Changes?"` -> `"No"`), and clicking the top-right model gear button to reopen `"Fiji Chat..."`.
- **Review gate.** Locked in `Gemma4 S (12B)` and Gemini 4 Neon (`Medium`) as the internal demo plan. Confirm whether to execute Phases 2 and 3 before December 16.

### Phase 1. MVP teacher skill, audience profiles, and human fallback

- **Prerequisites.** Phase 0 timing results and OS4LS grant context (captured above).
- **Files touched.**
  - `.github/skills/fiji-ai-connect-demo/SKILL.md`
  - `.github/skills/fiji-ai-connect-demo/PROMPT.md`
  - `.github/skills/fiji-ai-connect-demo/references/tour-update-site.md`
  - `.github/skills/fiji-ai-connect-demo/references/tour-menus.md`
  - `.github/skills/fiji-ai-connect-demo/references/tour-chat-setup.md`
  - `.github/skills/fiji-ai-connect-demo/references/tour-gemma-workflow.md`
  - `.github/skills/fiji-ai-connect-demo/references/audiences/general.md`
  - `.github/skills/fiji-ai-connect-demo/references/audiences/developers.md`
  - `.github/skills/fiji-ai-connect-demo/references/human-fallback.md`
  - `README.md` (link bundled skill in `Bundled agent and workflow skills`)
- **Single change delivered.** Ship a complete, MCP-client-agnostic teacher skill with selectable audience lenses (`general`, `developers`) and a zero-Wi-Fi human-teacher fallback cheat sheet, using today's existing MCP tools.
- **Observable outcome.** Antigravity (or any other MCP client via the skill or `PROMPT.md`) loads the chosen audience lens, presents the menu, runs the express 3 to 4 minute loop or individual mini-tours against live Fiji, and resets cleanly back to the fresh selector screen; a human presenter can run the exact same loop offline from `human-fallback.md`.
- **Verification checklist.**
  - [x] Run `mvn -Dtest=DocumentationSyncTest test` to confirm all Markdown links remain valid.
  - [x] Run one full live express loop (stops 3, 4a, 4b, 4c, then reset) from Antigravity against live Fiji without manual intervention.
  - [x] Verify `audience: general` and the skill files stay free of OS4LS-only jargon.
  - [ ] Dry-run `references/human-fallback.md` with Wi-Fi turned off to confirm a solo presenter can complete the offline Gemma4 demo in under 4 minutes.
- **Phase 1 verification results (December 11, 2026).**
  - `mvn -Dtest=DocumentationSyncTest test` passed (`Tests run: 12, Failures: 0, Errors: 0, Skipped: 0`).
  - Live express loop (`audience: os4ls`) ran end to end through `fiji-mcp` on `/Applications/FijiLLM` with zero manual intervention: Stop `3` (`"Fiji Chat..."` selector -> `Gemma4 (Ollama)` / `S (12B)` -> `"Fiji Chat"` ready, also verified live `ConversationComboBox` display names and fixed `TOUR_LINK`), Stop `4a` (`Explain chat components` -> `Next` to `Image Privacy (2 of 13)` -> `Stop`), Stop `4b` (55s cold load on battery, 8 tool uses, `blobs.gif` binarized and 64 rows in `Results`), Stop `4c` (23s warm, 3 tool uses, `BlobsAnalysis.ijm` opened in Script Editor), and `reset` (`File > Close All`, `"Results"` -> `"Don't Save"`, `"ROI Manager"`, `"*BlobsAnalysis.ijm"` -> `"No"`, model gear button -> `"Fiji Chat..."` open cleanly).
  - Live cloud-vs-local contrast spot check on `"Fiji Chat..."` confirmed switching to `Gemini` displays the cloud privacy notice and `Relative API Cost` meter, and switching back to `Gemma4 (Ollama)` resets `Chat Model` to `XS (4B)`, which is now explicitly called out in `references/tour-chat-setup.md`. Audited `references/audiences/general.md` to confirm zero OS4LS-only jargon.
  - Remaining human verification: offline Wi-Fi-off dry run of `.github/skills/fiji-ai-connect-demo/references/human-fallback.md`.
- **Review gate.** Human review of tone, commentary brevity, audience framing accuracy against the OS4LS proposal, and human-fallback usability before touching Java code.

### Phase 2. Pre-demo Fiji Chat UI accessibility and inspect-mode fixes

- **Prerequisites.** Phase 0 confirms which UI gaps affect the demo; user approves modifying Java UI classes and deploying the updated JAR to the MacBook Pro.
- **Files touched.**
  - `src/main/java/sc/fiji/llm/ui/ActivityLog.java` (make toggle an accessible borderless `JButton` so `UiToolPlugin` and keyboard users can expand Gemma4 tool traces)
  - `src/main/java/sc/fiji/llm/chat/Conversation.java` (override `toString()` to return display name so `ConversationComboBox` reports readable labels)
  - `src/main/java/sc/fiji/llm/ui/FijiAssistantChat.java` (fix `.formatted(...)` `TOUR_LINK` argument order at lines 159 to 161)
  - `src/main/java/sc/fiji/llm/ui/InteractiveGuide.java` and/or `src/main/java/sc/fiji/llm/ui/AWTDialogUtils.java` (route simulated clicks through inspect-mode handling when inspect mode is active so inspecting a control shows its callout instead of executing the underlying button action)
  - Unit and integration tests under `src/test/java/sc/fiji/llm/ui/` and `src/test/java/sc/fiji/llm/chat/`
  - `doc/INTEGRATION_TESTS.md` (update for new observable UI interaction behavior)
- **Single change delivered.** Fix four concrete Fiji Chat UI defects so both human keyboard users and MCP agents can expand Activity Logs, read conversation names, click the welcome tour link, and safely trigger Inspect Mode callouts.
- **Observable outcome.** Clicking `ActivityLog` expands Gemma4's tool call trace in `Fiji Chat`. `ConversationComboBox` lists readable names. Clicking a control while Inspect Mode is active shows its orange inspect callout rather than executing the underlying action.
- **Verification checklist.**
  - [x] Add focused unit tests (`*Test`) for `Conversation.toString()`, `ActivityLog` button accessibility, `FijiAssistantChat` welcome HTML formatting, and inspect-mode dispatch.
  - [x] Run `mvn test` and confirm all unit tests pass quickly and quietly.
  - [x] Run `mvn verify` (including `*IT` Swing and MCP tests) and confirm a green pass.
  - [x] Verify live in Fiji via MCP. Toggle Inspect Mode on, inspect a toolbar button to confirm the callout appears without firing the underlying action, and expand Gemma4's `ActivityLog` after a Blobs run.
- **Phase 2 verification results (December 12, 2026).**
  - Landed `Conversation.toString()` and welcome `TOUR_LINK` fixes on `main` (`92440f0`), fixed `DefaultMCPServiceIT`'s macOS loopback bind address (`086094d`), and landed `ActivityLog` `JButton` accessibility plus Swing glass-pane click routing (`9a1e649`).
  - `mvn clean verify` passed on `main` (`Tests run: 163` unit tests and `Tests run: 19` integration tests, 0 failures, 0 errors).
  - Verified live on `/Applications/FijiLLM` strictly through `fiji-mcp`. Toggled **Inspect chat components** on, clicked **Explain chat components** and disabled **Local AI in use** to confirm the `"Guide Button"` and `"Image Privacy"` callouts appeared without executing underlying actions, clicked **Exit inspect mode** to exit cleanly, ran the Blobs prompt with `Gemma4 S (12B)` (45s, 8 tool uses, 64 rows in `Results`), expanded and collapsed `ActivityLog` (`▸ Thoughts and 8 tool uses (45s)`), and confirmed borderless transparent left-aligned styling via `fiji_ui_screenshot`.
- **Review gate.** Code diff review and `/audit-comments` pass before deploying the JAR to the MacBook Pro or starting Phase 3.

### Phase 3 (Stretch). Opt-in presenter tool scope and stage control tools

- **Prerequisites.** Phase 1 works cleanly; sufficient runway remains before December 16 to build, test, and deploy to the MacBook Pro.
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
- **Observable outcome.** With default Fiji startup, zero presenter tools appear in MCP or integrated chat. With `FIJI_MCP_PRESENTER_TOOLS=true`, the teacher arranges `ImageJ`, `Fiji Chat`, `blobs.gif`, `Results`, and `Script Editor` cleanly inside the left stage region on macOS using smooth animated moves without covering Antigravity's chat pane.
- **Verification checklist.**
  - [ ] Run `mvn license:update-file-header` on all new Java files.
  - [ ] Run `mvn test` (including `DocumentationSyncTest` and `DefaultAiToolServiceTest`).
  - [ ] Run `mvn verify` (including `DefaultMCPServiceIT` for both default-off and opted-in presenter modes, plus `PresenterToolPluginIT`).
  - [ ] Verify live on the MacBook Pro via MCP. Confirm `fiji_presenter_screen_info` respects macOS menu bar and Dock insets, `fiji_presenter_window_arrange` animates `Fiji Chat` and `blobs.gif` inside the left 65% stage without occluding Antigravity, and `fiji_presenter_chat_reset` returns cleanly to the fresh model selector.
- **Review gate.** Security and scope review confirming default-off behavior, no pixel capture of non-Fiji desktop windows, bounded animation and wait caps, and full `DocumentationSyncTest` compliance.

### Phase 4. Integration, macOS deployment, solo rehearsals, and pre-flight

- **Prerequisites.** Phase 1 complete (plus Phase 2 and Phase 3 if executed).
- **Files touched.**
  - `.github/skills/fiji-ai-connect-demo/SKILL.md` and `references/*.md` (auto-use `fiji_presenter_*` tools when present, fall back gracefully to Phase 1 steps when absent)
  - `.github/skills/fiji-ai-connect-demo/PREFLIGHT.md` (day-of solo setup checklist for the MacBook Pro covering full battery charge, Ollama keep-alive, Gemma4 warmup, vault pre-unlock, Antigravity font zoom, split-screen check, and quick switch to `human-fallback.md` if Wi-Fi fails)
- **Single change delivered.** Deploy the demo build to the MacBook Pro, finalize the timed demonstration package, and rehearse solo table execution including offline recovery.
- **Observable outcome.** Three consecutive timed runs complete within 3 to 5 minutes each on battery power on the MacBook Pro, including reset between visitors, plus one verified offline human-teacher recovery run.
- **Verification checklist.**
  - [ ] Deploy the target `fiji-llm` JAR (if Phases 2 or 3 ran) to the MacBook Pro and verify `fiji_app_status` and tool list in Antigravity.
  - [ ] Complete three timed end-to-end express runs (`audience: os4ls`) on battery power on the MacBook Pro (target under 4 minutes including commentary and reset).
  - [ ] Practice one ad-hoc branch into Tour 1 (Update site) and Tour 2 (`Manage_Keys` and `Manage_MCP`), then return cleanly to the menu.
  - [ ] Turn Wi-Fi off mid-session and switch smoothly to `references/human-fallback.md` using local Fiji Chat and Gemma4, confirming uninterrupted live analysis and script generation.
- **Review gate.** Final solo sign-off before December 16 on pacing, reset reliability, and battery headroom.

### Phase 5 (Post-OS4LS polish). Remaining addressable UI and MCP limitations

- **Prerequisites.** December 16 OS4LS event complete; Phase 2 and Phase 3 changes stabilized and reviewed for `main`.
- **Files touched.**
  - `src/main/java/sc/fiji/llm/ui/UiToolPlugin.java` and `src/main/java/sc/fiji/llm/ui/AWTDialogUtils.java` (blank-title dialog support in `fiji_ui_dialog_respond` / `fiji_ui_dialog_close`, `JTree` expand/collapse actions, bounded `JTable` row slicing, `JPopupMenu` inspection in `fiji_ui_menu_read`, optional `EdtTextPane` link activation, and read-only AWT `MenuBar` structure)
  - `src/main/java/sc/fiji/llm/ui/SwingMCPToolViewer.java` (add accessible `Close` button)
  - `src/main/java/sc/fiji/llm/mcp/DefaultMCPService.java` or `fiji-mcp/` (optional MCP Prompt registration for `.mcpb` desktop discoverability of the demo skill)
  - Matching `*Test`, `*IT`, `doc/TECHNICAL_SUMMARY.md`, `README.md`, and `doc/INTEGRATION_TESTS.md` updates
- **Single change delivered.** Remove the remaining UI-automation workarounds discovered during demo planning in small, independently verifiable PRs, while keeping password-field redaction and update-site mutation guards intact.
- **Observable outcome.** Agents can dismiss blank-titled dialogs with standard dialog tools, expand `JTree` viewers like `"Fiji MCP Tools"`, inspect context popup menus and large tables without search workarounds, and discover the teaching skill directly from `.mcpb` clients.
- **Verification checklist.**
  - [ ] Split into one focused PR per capability (blank-title dialogs, `JTree` expand/collapse + Close button, `JPopupMenu` / `JTable` slicing, MCP Prompt discovery) so each unit passes `mvn test` and `mvn verify` independently.
  - [ ] Confirm `AWTDialogUtils` password-field redaction/blocking tests and update-site safety boundaries remain strictly enforced.
  - [ ] Simplify any now-unnecessary workaround notes in `.github/skills/fiji-ai-connect-demo/references/*.md` once the corresponding PR lands.
- **Review gate.** Per-PR code review and live `doc/INTEGRATION_TESTS.md` verification against `Fiji-latest`.

## Ready-to-start confirmation

All open questions from the initial planning pass are resolved. Confirm which execution track to begin first:

1. Start **Phase 0** (run the timing and UI probe against a live Fiji instance now, or record timings from the MacBook Pro) and immediately draft **Phase 1** (`.github/skills/fiji-ai-connect-demo/` with `general`, `os4ls`, and `developers` profiles plus `human-fallback.md`).
2. Confirm whether to proceed straight into **Phase 2** (general Fiji Chat UI fixes) and **Phase 3** (opt-in `ToolScope.PRESENTER` tools) once Phase 1 is verified.

## Progress tracker

- [x] Codebase feasibility audit completed against `main`
- [x] Branch `os4ls-demo` created and initial plan committed
- [x] OS4LS proposal, work plan, MacBook Pro hardware, solo staffing, audience flexibility, human fallback, and Phase 5 polish integrated into plan
- [x] Phase 0. Empirical prototype and MacBook timing probe
- [ ] Phase 1. MVP teacher skill, audience profiles, and human fallback
- [x] Phase 2. Pre-demo Fiji Chat UI fixes
- [ ] Phase 3. Opt-in presenter tools (stretch)
- [ ] Phase 4. Integration, macOS deployment, solo rehearsals, and pre-flight
- [ ] Phase 5. Post-OS4LS polish for remaining addressable UI and MCP limitations
