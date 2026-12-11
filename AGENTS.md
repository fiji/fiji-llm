# Agent instructions
The `fiji-llm` repository implements Fiji AI Connect, an extensible framework
for AI-assisted image analysis in Fiji accessed through Fiji Chat and Fiji MCP.
See `README.md` and `doc/TECHNICAL_SUMMARY.md` for the project goals and current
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

## Documentation and Diagrams
- Keep `README.md`, `doc/TECHNICAL_SUMMARY.md`, `doc/GUIDANCE_ARCHITECTURE.md`, `doc/INTEGRATION_TESTS.md`, Javadoc, `AgentGuide` plugins, `.github/` skills, and `doc/images/*.svg` in sync in the same change when modifying:
  - public APIs, agent-facing tool contracts, or `ToolScope` rules
  - core internal wiring, credential storage, or transport endpoints (such as `DefaultAssistantService`, `APIKeyService`, `DefaultMCPService`, or `fiji-mcp`)
  - added or removed dependencies in `pom.xml`
  - SciJava `@Plugin` extension points or provider families
  - product branding (`Fiji AI Connect`, `Fiji Chat`, `Fiji MCP`, `fiji-llm`)
- Keep `pom.xml` as the single source of truth for dependency versions. Do not duplicate pinned versions or exact tool/guide counts inside prose or SVG diagrams.
- Author repository diagrams in `doc/images/` as self-contained plain-text SVGs (inline styles synced with `doc/images/shared-styles.css`, system fonts, embedded `<symbol>` icons synced with `doc/images/shared-icons.svg` and referenced via local `<use href="#icon-..."/>`, explicit light background card for GitHub light and dark themes) or inline Mermaid in Markdown. Do not commit binary PNG exports generated for slide decks.
- Automated enforcement: `DocumentationSyncTest` (`mvn test`) verifies SVG XML validity, GitHub CSP safety, and conformance with `doc/images/shared-styles.css` (embedded shared `<style>` block, closed font-size scale and color palette, canonical marker sizes, and `#safeguards-bar` geometry) and `doc/images/shared-icons.svg` (canonical `<symbol>` definitions, no unused symbols, no duplicate icon reuse within a diagram, and no raw transformed icon `<g>` groups) under `doc/images/`, local Markdown image targets in `README.md` and `doc/`, and `doc/TECHNICAL_SUMMARY.md` provider, tool, extension-point, UI command, and `pom.xml` dependency references. After editing an SVG, also render it to PNG (for example with headless Chrome or Edge) and visually inspect the image for clipping, overlaps, and contrast.

## Validation
- This code is meant to run in a live Fiji app and interact with arbitrary LLMs.
- Keep unit tests (`*Test`) fast, deterministic, and quiet. `mvn test` runs them on every build.
- Put heavy automated tests in Maven integration tests (`*IT`), which failsafe runs during `mvn verify`. Heavy tests start servers (such as the MCP Jetty server), open sockets, show Swing or other GUI components, drive a live Fiji, or run slow cryptography or file-format round trips (such as KeePass vault reads and writes). These are separate from the live agent-run checklist in `doc/INTEGRATION_TESTS.md`.
- Create a SciJava `Context` at most once per test class (`@BeforeClass`), never per test. Request only the services a test needs, for example `new Context(PrefService.class)`; use the full `Setup.context()` only when a test needs ImageJ legacy or the complete plugin set.
- Tests must not flood build output. Test logging prints WARN and above (`src/test/resources/logback-test.xml`). To assert on log output, capture it in memory, for example with a private logback `LoggerContext` or a capturing `LogService`, instead of printing to the console.
- Add or update a case in `doc/INTEGRATION_TESTS.md` when a change affects behavior that only a live Fiji session driven by an agent can verify, such as a new or changed agent-facing tool, Script Editor or macro execution, dialogs, or results an agent must interpret. If an automated `*Test` or `*IT` can check the behavior, write that test instead.

## Writing agent tools
- See tool guidance in `README.md`
- Do not expose destructive or broadly state-changing operations without clear
  safeguards.
- Do not embed model-specific assumptions in tool implementations.
- `AiToolPlugin` implementations are the single source of tools, but can have distinct views through MCP or integrated chat.

## Installing the MCP Server
- If the user wants to connect Fiji's MCP server to their local IDE or client, read `fiji-mcp/README.md` (and the `Fiji MCP` section of `README.md` for manual HTTP tradeoffs and bundled `.github/` agent/skills) and pick the installation option that fits their client (`.mcpb` bundle, stdio wrapper from a local `fiji-mcp/` build or published `npx`, or manual direct HTTP).
- Before editing client configuration, interview the user on the key decision points:
  - **Fiji installation**: wrap an existing Java 17+ `Fiji-latest` install (`--fiji-dir` or `--prefer-existing`; run `status` first to inspect detected installs) vs. download a managed fresh copy (~540-675 MB). If wrapping an existing install without Fiji AI Connect (`fiji-llm`), ask whether to opt into `--auto-install-plugin` instead of modifying it silently.
  - **Client and runtime options**: project-scoped vs. user-global MCP config, port strategy (fixed `--port` defaulting to `9090` to attach to an open Fiji, vs. `--auto-port` / `--port auto` or the `.mcpb` **Automatically Choose a Free Port** toggle for an isolated Fiji instance), extra Fiji flags (e.g. `--mem=4g`), running `setup` up front to avoid first-download client timeouts, and whether to link the bundled `.github/agents/` and `.github/skills/`.