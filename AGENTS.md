# Agent instructions
This is an experimental Fiji integration for LLM-assisted workflows. See
`README.md` and `doc/TECHNICAL_SUMMARY.md` for the project goals and current
architecture.

## Coding Style
- Do not manually create or edit license headers.
- After creating a new Java source file, run `mvn license:update-file-header`.
- Add Javadoc with appropriate @ tags to new or changed public and protected API.
- Document private methods when their behavior is non-obvious.
- Always use import statements instead of fully qualified names when referencing classes from other packages (exception: strings for reflection)
- Never add trailing whitespace to any line
- Empty lines must not have spaces or tabs

## Architecture
- Keep model connectivity separate from agent tools and application behavior.
- Before implementing new infrastructure, check whether SciJava, ImageJ, Fiji,
  langchain4j, MCP, or another well-maintained library already provides it.
- Prefer small, focused methods with descriptive names.
- Consolidate duplicated logic when it represents a shared concept

## Compatibility
- Do not preserve backward compatibility unless the task explicitly requests it.
- When changing an API or agent-facing tool contract, update affected Javadoc, guides, skills, and `.md` docs in the same change.

## Validation
- This code is meant to run in a live Fiji app and interact with arbitrary LLMs.
- Keep isolated unit tests fast and deterministic
- Use focused integration tests for Fiji behavior

## Writing agent tools
- See tool guidance in `README.md`
- Do not expose destructive or broadly state-changing operations without clear
  safeguards.
- Do not embed model-specific assumptions in tool implementations.
- `AiToolPlugin` implementations are the single source of tools, but can have distinct views through MCP or integrated chat.

## Installing the MCP Server
- If the user wants to connect Fiji's MCP server to their local IDE or client, read `fiji-mcp/README.md` (and the `MCP Server` section of `README.md` for manual HTTP tradeoffs and bundled `.github/` agent/skills) and pick the installation option that fits their client (`.mcpb` bundle, stdio wrapper from a local `fiji-mcp/` build or published `npx`, or manual direct HTTP).
- Before editing client configuration, interview the user on the key decision points:
  - **Fiji installation**: wrap an existing Java 17+ `Fiji-latest` install (`--fiji-dir` or `--prefer-existing`; run `status` first to inspect detected installs) vs. download a managed fresh copy (~540-675 MB). If wrapping an existing install without `Fiji-chat`, ask whether to opt into `--auto-install-plugin` instead of modifying it silently.
  - **Client and runtime options**: project-scoped vs. user-global MCP config, port strategy (fixed `--port` defaulting to `9090` to attach to an open Fiji, vs. `--auto-port` / `--port auto` or the `.mcpb` **Automatically Choose a Free Port** toggle for an isolated Fiji instance), extra Fiji flags (e.g. `--mem=4g`), running `setup` up front to avoid first-download client timeouts, and whether to link the bundled `.github/agents/` and `.github/skills/`.