# Fiji and ImageJ plugin developers

Use this lens for bioimage software engineers, plugin authors, and AI tool builders. Focus on SciJava extension points, single-source tool registration, scope boundaries, and MCP transport.

## Core architecture

- **Single source of truth (`AiToolPlugin`).** Annotate methods with LangChain4j `@Tool` and `@P(name = ..., value = ...)` inside a SciJava `@Plugin(type = AiToolPlugin.class)`. One plugin serves both Fiji Chat and external MCP clients.
- **Four SciJava extension points.**
  - `AiToolPlugin` registers executable tools that return structured JSON or multimodal `Content` outputs.
  - `LLMProvider` separates model connectivity and cost or demand metadata from tools, supporting Ollama, curated Gemma4 aliases, Gemini, Anthropic, and OpenAI.
  - `AgentGuide` provides bounded domain guidance fetched on demand through `fiji_guide_list` and `fiji_guide_read` without injecting full documentation into every prompt.
  - `ContextItemSupplier` exposes live Fiji objects, such as images or scripts, as user-attached chat context.
- **Scope and safety isolation (`ToolScope`).** Default `ANY` tools are shared across chat and MCP. `ToolScope.CHAT` stays private to integrated Fiji Chat, for example conversation naming. `AWTDialogUtils` redacts and blocks writes to password fields, and update-site checkboxes cannot be toggled autonomously.
- **MCP transport and lifecycle (`fiji-mcp`).** Fiji embeds a localhost Streamable HTTP MCP server at `http://localhost:9090/mcp`. The `fiji-mcp` launcher wraps it over stdio or `.mcpb` with cached tool discovery (`tools-cache.json`), auto-provisioning, graceful **File > Quit** shutdown, and headless execution (`fiji_headless_run`).

## Per-stop commentary cues

- **Stop `1`.** Plugins ship as standard SciJava Maven artifacts through `https://sites.imagej.net/Fiji-chat/`, targeting Java 17 and `Fiji-latest`.
- **Stop `2`.** Show `Manage_MCP` and the **Fiji MCP Tools** tree grouped by `fiji_<scope>_<operation>` prefixes. Note the read-only `FIJI_MCP_PORT` and `FIJI_MCP_LAUNCH_ON_STARTUP` launch overrides set by `fiji-mcp`.
- **Stop `3`.** `LLMProvider` plugins declare privacy notices, local memory demand or API cost tiers, and curated model aliases independently of tool plugins.
- **Stop `4a`.** `UiToolPlugin` and `AWTDialogUtils` give external agents structured read and interact access to Swing and AWT controls while handling modal dialogs asynchronously.
- **Stop `4b`.** `fiji_command_run` returns structured `environment_impact` diffs with opened or changed images, SHA-256 pixel fingerprints, modal dialog interception, and **Results** table reads.
- **Stop `4c`.** `fiji_guide_read` supplies script and macro guidance on demand (`scripts-and-macros`, `scripting`, `creating-macros`), and `ScriptEditorToolPlugin` manages tabs through SciJava's `TextEditor`.

## 20-second wrap-up

> Fiji AI Connect gives plugin authors four BSD-2-Clause SciJava `@Plugin` extension points (`AiToolPlugin`, `LLMProvider`, `AgentGuide`, and `ContextItemSupplier`). One plugin joins both Fiji Chat and any external MCP client without a custom LLM stack. Everything builds on standard SciJava Maven artifacts so community plugins can extend the shared tool registry.
