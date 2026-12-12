# Fiji AI Connect Technical Summary

## Overview

![Fiji AI Connect architecture overview showing Fiji Chat, Fiji MCP, Shared SciJava Core with Domain Knowledge and Agent Tools, verifiable Fiji script output, community plugin extensibility, and safeguards](images/fiji-ai-connect-architecture.svg)

The `fiji-llm` repository contains the implementation of Fiji AI Connect, Fiji's extensible framework for AI-assisted image analysis. It provides Fiji Chat, the integrated user interface, and Fiji MCP, which exposes agentic tools to external AI assistants.

- **Language**: Java 17+
- **Build**: Maven, parent POM `org.scijava:pom-scijava` (see [`pom.xml`](../pom.xml) for pinned dependency versions)
- **License**: BSD-2-Clause

For the user-facing overview diagram, see [fiji-ai-connect-overview.svg](images/fiji-ai-connect-overview.svg).

---

## Guidance and Knowledge

The shared guidance architecture defines how Fiji-specific knowledge
is made available to the integrated chatbot and external MCP clients without
loading the full documentation corpus into every request. A compact baseline
is used by both routes, while detailed guidance is retrieved on demand through
read-only tools. Both routes direct unfamiliar Fiji-specific workflows to the
curated `onboarding` document before other Fiji tools are used. Current
installation and session facts remain the responsibility of live Fiji tools
and application context.

The knowledge boundary, document metadata, authority rules, retrieval contract,
and future directions are described in the [Shared Guidance Architecture](GUIDANCE_ARCHITECTURE.md).
Built-in guide plugins use the explicit `AgentGuide.Topic` vocabulary when
declaring topics. Metadata remains string-based so third-party guide plugins can
add topic keywords without extending the enum.

---

## Core LLM Integration

![Fiji Chat and AI Models architecture showing extensible LLMProvider connectivity, automated provider health, guided Fiji Chat workspace, live context, and shared in-process tools](images/fiji-ai-connect-chat-and-models.svg)

### Abstraction Layer

**LangChain4j** is the sole LLM integration framework. It provides:
- `ChatModel` / `StreamingChatModel` interfaces per provider
- `AiServices` builder for wiring models, memory, and tools into a typed assistant
- `TokenWindowChatMemory` for sliding-window context management
- `@Tool` annotation-driven tool specification and execution

### Provider Plugin System

`LLMProvider` is a **SciJava `SingletonPlugin`** interface. Each provider creates LangChain4j model instances on demand. Providers are discovered at runtime via SciJava's annotation-based plugin registry.
Providers can supply model-specific default request parameters, which the
integrated chat applies when constructing assistant requests.

| Provider | Backend | Local/Cloud |
|---|---|---|
| `OpenAIProvider` | `langchain4j-open-ai` | Cloud |
| `AnthropicProvider` | `langchain4j-anthropic` | Cloud |
| `GeminiProvider` | `langchain4j-google-ai-gemini` | Cloud |
| `OllamaProvider` | `langchain4j-ollama` | Local |
| `Gemma4Provider`, `GlimmerProviderIQ2` | Ollama (managed subprocess) | Local |

Ollama providers manage the local Ollama server lifecycle lazily via `OllamaProcessManager` when selected or prepared in Fiji Chat. `AbstractCuratedModelProvider` centralizes curated model aliases, local-model discovery, and remote-model validation for discoverable provider plugins.

Each provider reports the date on which its models documentation was last checked
against the models it supplies through `LLMProvider.getModelsDocumentationLastModified()`. The scheduled
`ProviderHealthProbe` checks provider documentation and API-key URLs,
records HTTP revision metadata when available, and requests a model review when
a parsed model fact changes. The probe logs exact added, removed, and changed
facts. API-key URL changes are validated against
the current live response rather than the previous local snapshot. It is compiled from test sources and
launched directly by the GitHub Actions provider-health workflow. The focused
`ProviderCapabilityTest` covers provider fact fixtures,
documentation baselines, costs, and vision assumptions; it does not perform
the live URL checks. When that provider date equals the current UTC run date,
the run establishes a new documentation baseline. The GitHub Actions provider-health workflow
publishes the resulting per-hosted-provider badges used in the README; local
Ollama providers are intentionally excluded. The workflow commits the
`provider-status` branch when the overall status, a hosted provider's health
status, or stable check/baseline metadata changes; volatile check timestamps
alone do not create a commit.

Model preparation is asynchronous. `LLMProvider.prepare()` completes with an optional user-facing message while preparation failures complete exceptionally. Ollama uses `/api/ps` after preparation to compare `size_vram` with `size`; partial GPU residency produces a performance warning in the chat UI.

Cloud providers extend `AbstractHostedProvider`, a subclass of `AbstractLLMProvider`. They retrieve API keys from `APIKeyService`, which stores credentials in a password-protected KeePass KDBX vault at `.fiji-llm/api-keys.kdbx` and migrates legacy SciJava `PrefService` entries on first unlock.

Both `AbstractLLMProvider` and `AbstractOllamaProvider` attach a `ChatModelLogger` (a LangChain4j `ChatModelListener`) to every model they create. At SciJava debug level it logs a summary of each API call: message and tool counts, duration, finish reason, token usage, and requested tool calls. At trace level it also logs the thinking and response text. `DefaultAiToolService` logs each tool call and result from the `beforeToolExecution` and `onToolExecuted` hooks the same way. Ollama models set `returnThinking(true)`, so thinking text is parsed when the server reports it separately.

Providers report model image-input support through `LLMProvider.VisionSupport`. Hosted providers maintain this classification for their fixed model lists. Ollama queries `/api/show` after preparing a model and caches the reported capabilities; unavailable capability metadata is represented as `UNKNOWN`.

Providers expose at-a-glance selection metadata for `Fiji_Chat`. Hosted providers extending `AbstractHostedProvider` report standard token pricing via `LLMProvider.ModelCost`, which `Fiji_Chat` renders as a three-segment Relative API Cost meter. Curated local providers extending `AbstractCuratedModelProvider` (`Gemma4Provider` and `GlimmerProviderIQ2`) pull quantized Hugging Face GGUF models through Ollama, map them to size aliases such as `XS`, `S`, `M`, and `L`, and report memory demand via `LLMProvider.ModelDemand` for a three-segment Relative Local Demand meter alongside plain-language cloud versus local privacy notices.

### Assistant Construction

`DefaultAssistantService.createAssistant()` wires together a typed assistant using LangChain4j's `AiServices` builder:

```
AiServices.builder(assistantInterface)
  .streamingChatModel(provider.createStreamingChatModel(modelName))
  .tools(aiToolService.getToolsWithExecutors())
  .toolExecutionErrorHandler(aiToolService::handleExecutionError)
  .toolArgumentsErrorHandler(aiToolService::handleArgumentError)
  .chatModel(provider.createChatModel(modelName))
  .chatRequestTransformer(...)  // default parameters and image tool result normalization
  .chatMemory(chatMemory)       // when non-null
  .build()
```

`FijiAssistant` exposes both blocking (`chat()`) and streaming (`chatStreaming()` → `TokenStream`) modes.

---

## Tool Use

![Agent Tools and Domain Knowledge in Fiji AI Connect showing extensible SciJava plugins and safeguards](images/fiji-ai-connect-tools-and-knowledge.svg)

### AiToolPlugin

`AiToolPlugin` is a SciJava `SingletonPlugin` interface. Implementations annotate methods with LangChain4j's `@Tool` to define callable tools. `AiToolService` aggregates all discovered `AiToolPlugin` instances and exposes their `ToolSpecification` / `ToolExecutor` maps. Tool parameters must be named with `@P(name = ...)`, which a unit test enforces; `@P("...")` alone sets only the description, leaving the parameter named `arg0`, `arg1`, etc. When a tool call fails, `DefaultAiToolService` returns an error to the model naming any missing or unexpected parameters and listing the expected ones, so the model can correct its call.

Tool behavior and workflow guidance are declared in each `@Tool` description;
parameter-specific input requirements belong in the corresponding `@P(value =
...)` description.
The plugin contract does not include a separate namespace-level usage string;
shared Fiji workflow guidance is maintained in the packaged guidance catalog.

Tools are scoped via a `ToolScope` string (e.g. `MACRO`) to allow context-sensitive filtering. The `CHAT` scope is reserved for tools used by the integrated chat and is excluded from MCP registration.

Structured tool responses omit optional empty, default, and failure-only fields
unless their absence would hide actionable state. Field presence is therefore
meaningful; counts and status fields remain available when they explain an empty
or unsuccessful result. Multi-stage success responses may include a
`recommended_tools` string array when a concrete next tool is indicated. Error
responses retain the singular `recommended_tool` field for recovery guidance.

Built-in tools include:
- **`ImageJMacroToolPlugin`** — macro recorder integration, macro function discovery
- **`CommandUseToolPlugin`** — ImageJ command discovery and execution with a lightweight before/after environment report and dialog-aware run status
- **`ScriptEditorToolPlugin`** — script editor interaction
- **`GuidanceToolPlugin`** — catalog listing and bounded reads of curated `AgentGuide` plugins (`fiji_guide_list`, `fiji_guide_read`)
- **`ImageToolPlugin`** — open image listing, metadata, and rendered image content
- **`ResultsTableToolPlugin`** — read-only Results Table inspection
- **`RoiManagerToolPlugin`** — ROI Manager inspection and explicit ROI selection
- **`SystemInfoToolPlugin`** — read-only host, JVM, application version, and update-site inspection
- **`LogToolPlugin`** — ImageJ and SciJava log inspection
- **`ConversationToolPlugin`** — one-time conversation naming from a supplied UUID, with an automatic timestamp
- **`UiToolPlugin`** — visible AWT and Swing window/control inspection, screenshots, typed path-targeted control interactions, asynchronous frame closing, exact dialog responses, and explicit dialog closing
- **`ScriptExecutionService`** — shared Script Editor execution, bounded initial waits, state snapshots, and dialog-aware run status for scripts and `.ijm` macros

`.ijm` macros are executed only by calling `TextEditor.runText()` on the active tab in a visible Script Editor. `fiji_script_run` rejects active `.ijm` tabs and directs callers to `fiji_macro_run`. Script and macro runs return `running`, `success`, `finished_with_errors`, `blocked_by_dialog`, or `infrastructure_error`. The initial run call waits up to 30 seconds; a still-running operation reports `wait_expired: true` and remains addressable by its `run_id`, without cancelling the Script Editor task or treating the wait expiry as an execution error. The matching status tool, `fiji_script_run_status` or `fiji_macro_run_status`, is read-only and should be polled until a terminal result. Only one run of each kind can be active at a time; a conflicting start is rejected with the active run ID and status-tool recommendation. Blocked runs direct callers to `fiji_ui_dialog_respond` or `fiji_ui_dialog_close` for the intentional UI action.

Command runs have one active slot, and UI interactions and frame closes share one active slot. Terminal run results remain pollable for ten minutes from completion; active runs do not expire, and polling does not extend terminal retention.

`fiji_macro_recorder_state` is a read-only snapshot of the current recorder,
including whether it is open, whether it is recording, its script mode, and the
current buffer text. Recording and script-mode fields are omitted when the
recorder is closed, and an empty buffer is omitted.

`fiji_ui_windows_read` and `fiji_ui_controls_read` inspect visible Java-owned
AWT and Swing UI state on the event-dispatch thread. Control paths are snapshot
selectors and should be re-read before any future state-changing UI action.
Omitting `window_title` from `fiji_ui_controls_read` selects the active window;
an explicit empty string matches blank-titled windows. The exact
`window_class_name` filters candidates, and the result echoes supplied title and
class selectors. An ambiguous match is an error. `fiji_ui_control_interact`
requires an explicit title (which may be empty) and uses the same unique-match
rule.
Control traversal stops at non-showing components and omits buttons without a
usable label, accessible name, tooltip, or action command. `fiji_ui_menu_read`
returns the top-level Swing menus or the immediate entries of one currently open
submenu; use `fiji_ui_control_interact` to open each submenu before reading it.
`fiji_ui_control_interact` supports `click`, `set_text`, `set_checked`, and
zero-based `select` actions on compatible enabled, showing controls at an exact
path in a uniquely matched visible window, including frames. When a Swing window
has an active visible glass pane with mouse listeners covering the target,
`click` dispatches pointer events through that glass pane instead of invoking
`AbstractButton.doClick()` directly. It waits up to 5
seconds for completion, failure, or a new modal dialog, returning `completed`,
`failed`, `blocked_by_dialog`, or `running` (with `wait_expired: true`) plus a
`run_id`. Poll `fiji_ui_control_interact_status` until terminal when the
initial call returns `running` or `blocked_by_dialog`; it observes new modal
dialogs without blocking the poll call on the EDT. Completion reports only
observed changes to controls, windows, and dialogs; `changes.controls` lists
changed component paths with their resulting states, using `null` when a path
no longer exists. Opening a submenu reports its immediate entries in that list.
Control inspection includes bounded option values for combo boxes and AWT
choices. `fiji_ui_dialog_respond` remains the dialog-specific action by exact
button text.
`fiji_ui_window_close` dispatches the normal `WINDOW_CLOSING` event to one
exact visible frame and waits up to 5 seconds for completion, failure, or a
blocking save prompt. A save prompt is reported inline as `blocked_by_dialog`
and must be handled explicitly; poll `fiji_ui_window_close_status` until
terminal when not yet finished.
`fiji_ui_screenshot` paints the whole visible window offscreen as an MCP image
content block without requesting focus or including overlapping windows. It
repaints visible AWT `Canvas` children into the window image because heavyweight
children may not appear in a parent paint. Some native or accelerated UI may still
render incompletely. `fiji_ui_screen_capture` captures the window's current screen
pixels instead; it may include occluding windows and requests focus when the target
is inactive. Inspect `focus_requested` and `focus_restored` in its metadata.

`fiji_command_search` assigns a session-scoped `command_id` to each menu-backed command, and `fiji_command_run` executes commands by that `command_id`. `fiji_command_run` can return `running` or `blocked_by_dialog` with a `run_id`; `fiji_command_run_status` reports the current state until the command completes. A wait expiry does not cancel the command. `fiji_command_run`, `fiji_script_run`, and `fiji_macro_run` use `EnvironmentSnapshotService` for lightweight operation-impact reporting, serialized in the optional `environment_impact` field. The report omits unchanged and empty values, and includes only changed image, active-image, Results table, and dialog metadata, plus non-empty ImageJ/SciJava log deltas and run-scoped ConsoleService stdout/stderr. Audited command and script captures also include bounded SHA-256 fingerprints of ImgLib2 native storage or pixel values; live snapshots defer pixel hashing and report `pixel_changes: "deferred"`. Large samples report `pixel_changes: "inconclusive"` when their sampled prefix matches, and lazy images (cell-backed images and ImageJ virtual stacks) are skipped. No image pixels are copied into the report. Script execution also includes captured stderr in its `errors` field.

`fiji_results_read` returns structured Results Table metadata and numeric
rows, including `present`, `title`, `row_count`, `column_count`, `columns`, and
`rows`; empty `columns` and `rows` are omitted. `fiji_rois_read` returns the
current manager availability and ROI summaries including index, name, selection
state, and type. `fiji_rois_read_details` returns exact geometry for one entry,
and `fiji_rois_select` selects an entry and restores it to the active image,
potentially changing the active stack position. The read and details tools are
read-only; an absent manager omits empty count and list fields. ImageJ 1.x
access for these tools and image compatibility helpers is centralized in the
high-priority `ImageJ1HelperService`.

`fiji_system_read` returns ImageJ 1.x and application versions, the Java
version, operating system details, JVM memory values in bytes, and active update
sites with their names and URLs. Its
`available_jvm_memory_bytes` value is the estimated remaining JVM heap based on
the configured maximum heap, not a measurement of physical system RAM.
`fiji_system_list_update_sites` reads update sites from the local `db.xml.gz`
with their active status, names, and URLs, plus `active_only` and
`total_update_sites`. It returns active sites only by default, and accepts
optional `active_only` (`false` to include inactive sites) and case-insensitive
`name_filter` parameters.

### MCP (Model Context Protocol) Bridge

![Fiji MCP architecture showing external AI clients, fiji-mcp launcher, local Fiji MCP server, and safeguards](images/fiji-ai-connect-mcp.svg)

`DefaultMCPService` runs an **embedded Jetty HTTP server** (default port 9090) that exposes `AiToolPlugin` tools as a Streamable HTTP MCP server using `io.modelcontextprotocol.sdk`. The SDK checks each tool's input schema against JSON Schema 2020-12 at registration and rejects tool calls whose arguments do not match that schema before the tool runs. `MCPSdkLogFilter` demotes the SDK's routine handshake, client-disconnect, keep-alive, and argument-validation messages to DEBUG; set `io.modelcontextprotocol` to DEBUG in logback to see them. External MCP clients (such as Claude Desktop, VS Code, or `fiji-mcp`) connect over localhost HTTP, while the integrated chat window invokes `AiToolService` directly without looping back over HTTP. The MCP bridge preserves text and base64-backed image tool results as MCP content blocks; `fiji_image_view` returns a display-faithful PNG plus structured render metadata for Fiji display adjustments, visible ROI, and overlay state, while `fiji_image_preview` returns minimal image-only PNG content.

MCP registration excludes tools with the `CHAT` scope. Those tools remain available to the integrated assistant through `AiToolService` but are not exposed to external clients.

`DefaultMCPService` honors per-launch JVM system property and environment variable overrides (`sc.fiji.mcp.launchOnStartup` / `FIJI_MCP_LAUNCH_ON_STARTUP`, `sc.fiji.mcp.port` / `FIJI_MCP_PORT`, `sc.fiji.mcp.portFile` / `FIJI_MCP_PORT_FILE`, and `sc.fiji.mcp.controlToken` / `FIJI_MCP_CONTROL_TOKEN`) in precedence order system property > environment variable > saved `PrefService` preference > default without mutating saved preferences. Port overrides accept `0` or `auto` for an OS-assigned free port; once started, `DefaultMCPService` logs the bound endpoint at `DEBUG` level (`Fiji MCP server listening on http://127.0.0.1:<port>/mcp`) and atomically writes the bound port to `portFile` when configured (deleting it on shutdown). `MCPService.getPortConfig()` and `MCPService.getLaunchOnStartupConfig()` expose typed `ConfigValue<T>` records with their `ConfigSource` so `Manage_MCP` renders overridden settings read-only while leaving saved preferences intact. The loopback Jetty server exposes a read-only `GET /health` readiness endpoint and a token-authenticated `POST /shutdown` endpoint that triggers Fiji's graceful `File > Quit` path (`IJ1Helper.appQuit()` in legacy mode or `AppEventService.quit()`) only when a control token was configured at launch.

The standalone external launcher in [`fiji-mcp/`](../fiji-mcp/README.md) (Node.js/TypeScript, packaged as both `@fiji/fiji-mcp` and a cross-platform `.mcpb` bundle) provisions `Fiji-latest` with the Fiji AI Connect update site (`https://sites.imagej.net/Fiji-chat/`), serves `initialize` and `tools/list` from a JAR-fingerprinted `tools-cache.json` to defer launching Fiji until a tool runs, attaches read-only to an already-running Fiji on a fixed port or spawns a managed one (including `--auto-port` / `--port auto` and the `.mcpb` **Automatically Choose a Free Port** toggle using `FIJI_MCP_PORT=0` and `FIJI_MCP_PORT_FILE`), forwards interactive Fiji tools directly over localhost Streamable HTTP without duplicating schemas, and adds supervisor meta-tools (`fiji_app_status`, `fiji_app_restart` with optional `port` or `auto_port`, `fiji_app_shutdown`, and `fiji_headless_run`).

The MCP server instructions retain only MCP and live-session behavior and
direct clients to read the shared `onboarding` guidance document for
unfamiliar Fiji workflows. The integrated chat system message uses the same
onboarding entry point while retaining chat role and context framing.

---

## Context Injection

`ContextItem` is a JSON-serializable interface for attaching domain-specific context to chat messages. Implementations:

- **`ImageMetaContextItem`** — active image metadata (dimensions, type, calibration)
- **`ScriptContextItem`** — script editor content with line range selection

`ContextItem` supports merging (multiple items of the same type collapse into one) before being serialized into the user message payload.
Context items may also provide tooltip text for the chat attachment menu.

Each chat message also carries a `SessionSnapshot`: the current output of `fiji_script_list` and `fiji_image_list` (names and IDs only, at most 20 images with the active one always kept), appended to the text sent to the model along with optional `PromptRecommendations` for attached context. It lets the model know which scripts and images are open without sending their content; the system prompt tells it to read relevant items with tools. Like attached context, the snapshot is neither displayed nor saved with the conversation. The active script falls back to the most recent visible Script Editor tab when no editor focus has been recorded.

`ImageRenderingService` is the separate transient image payload layer. `DefaultImageRenderingService.isPixelSharingAllowed()` gates pixel and screenshot rendering for hosted models behind an explicit user opt-in preference while allowing local models offline; image metadata remains readable when pixel sharing is disabled. When permitted, the service copies the plane currently shown for an `ImagePlus`, preserving its LUTs, channel ranges, composite mode, and channel/slice/frame position, then bounds and encodes it as a PNG-backed LangChain4j `ImageContent`. `RenderedImageResult` keeps that payload separate from `ImageRenderMetadata`; optional ROI drawing uses the image's ImageJ ROI. `ImageToolResultNormalizer` converts multimodal image tool results for models that do not accept images directly inside tool responses.

Image tools, context suppliers, rendering, and environment snapshots obtain open
images through `IJ1Helper` via `ImageJ1HelperService`. The service keeps those
ImageJ 1.x objects opaque and uses reflection for IJ1-specific operations. When
ImageJ2 axes or pixel types are needed, it reflectively wraps the image with
imglib2-ij's `VirtualStackAdapter` to create a lazy `ImgPlus`. These paths do not
ask `ImageDisplayService` for displays. Building an ImageJ2 display for an
ImageJ 1.x image autoscales every channel, which for a lazily loaded image with
many channels reads one plane per channel.

---

## Conversation Management

`Conversation` holds a list of `Message` pairs — a **display string** (rendered in the UI) and a **`ChatMessage`** (stored in LangChain4j memory). This dual representation allows UI formatting to diverge from what the model sees. An assistant message may also carry an `ActivityRecord` of the thinking and tool calls that produced it (tool results truncated); it is display-only and never added to chat memory. It is stored as an optional `activity` field, so conversation files without it still load.

`ConversationService` persists conversations to disk as JSON (`SerializedConversation`/`SerializedMessage`) and manages their lifecycle (create, load, delete, and one-time naming). Each conversation has a stable ID (a UUID for new conversations) that keys the service and names its file, `<id>.json`, plus an optional display name. New conversations begin unnamed and the integrated chat shows the UUID until `fiji_conversation_name` assigns a timestamped display name using the conversation UUID supplied in the required naming action. While a conversation remains unnamed, each outgoing message includes `conversation_stats: unnamed` and repeats the required action before the user's text; named conversations report `conversation_stats: named` and omit that action. Files saved before IDs existed use their file name as their ID, so they load and save in place.

---

## Extension Points

| Extension Point | Mechanism |
|---|---|
| New LLM provider | Implement `LLMProvider`, add `@Plugin(type = LLMProvider.class)` |
| New tool | Implement `AiToolPlugin`, add `@Plugin(type = AiToolPlugin.class)` |
| New guidance document | Implement `AgentGuide`, add `@Plugin(type = AgentGuide.class)` |
| New context supplier | Implement `ContextItemSupplier`, add `@Plugin(type = ContextItemSupplier.class)` |
| New context type | Implement `ContextItem` |
| New conversation serialization format | Implement `SerializedConversation` |

All extension discovery is handled by SciJava's classpath-scanning plugin registry — no manual registration required.

---

## UI and Entry Points

Swing-based UI integrated into Fiji as SciJava `Command` plugins:
- **`Fiji_Chat`** — main chat window
- **`Manage_Keys`** — API key management dialog
- **`Manage_MCP`** — MCP server status and configuration

Markdown responses are rendered in the chat UI via **flexmark**. `FijiAssistantChat` includes clickable starter scientific prompts and an `InteractiveGuide` tour with an inspect-mode overlay explaining each toolbar control.

While a response streams, `ChatMessagePanel` shows a `ThinkingIndicator` (animated status line with elapsed time and the running tool) and an `ActivityLog` (collapsible record of streamed thinking and tool calls, fed by the `TokenStream` thinking and tool hooks in `FijiAssistantChat`). The resulting `ActivityRecord` is saved with the conversation (see [Conversation Management](#conversation-management)).

---

## Key Dependencies Summary

See [`pom.xml`](../pom.xml) as the single source of truth for pinned dependency versions.

| Library | Role |
|---|---|
| `langchain4j` | LLM abstraction, tool use, memory, streaming |
| `io.modelcontextprotocol.sdk:mcp` | MCP server implementation |
| `scijava-common` | Plugin system, services, DI |
| `imagej-legacy` | ImageJ1 macro/command interop |
| `ij`, `imglib2-ij` | ImageJ1 image access; lazy `ImgPlus` views of `ImagePlus` |
| `KeePassJava2.kdbx.database` | Password-protected KDBX vault for provider API keys |
| `jsoup` | HTML parsing |
| `jackson-core`, `jackson-databind` (Jackson 2 and 3) | JSON serialization |
| `jetty-server` | Embedded MCP HTTP server |
| `flexmark` | Markdown rendering |
