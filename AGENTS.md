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
- Keep `README.md`, `doc/TECHNICAL_SUMMARY.md`, `doc/GUIDANCE_ARCHITECTURE.md`, `doc/TESTING.md`, Javadoc, `AgentGuide` plugins, `.agents/skills/` (including `.agents/skills/deploy-fiji-local/`, `.agents/skills/verify-fiji-app/`, and `.agents/skills/verify-fiji-mcp/`), and `doc/images/*.svg` in sync in the same change when modifying:
  - public APIs, agent-facing tool contracts, or `ToolScope` rules
  - core internal wiring, credential storage, or transport endpoints (such as `DefaultAssistantService`, `APIKeyService`, `DefaultMCPService`, or `fiji-mcp`)
  - added or removed dependencies in `pom.xml`
  - SciJava `@Plugin` extension points or provider families
  - product branding (`Fiji AI Connect`, `Fiji Chat`, `Fiji MCP`, `fiji-llm`)
- Keep `pom.xml` as the single source of truth for dependency versions. Do not duplicate pinned versions or exact tool/guide counts inside prose or SVG diagrams.
- Author repository diagrams in `doc/images/` as self-contained plain-text SVGs (inline styles synced with `doc/images/shared-styles.css`, system fonts, embedded `<symbol>` icons synced with `doc/images/shared-icons.svg` and referenced via local `<use href="#icon-..."/>`, explicit light background card for GitHub light and dark themes) or inline Mermaid in Markdown. Do not commit binary PNG exports generated for slide decks.
- Automated enforcement: `DocumentationSyncTest` (`mvn test`) verifies SVG XML validity, GitHub CSP safety, and conformance with `doc/images/shared-styles.css` (embedded shared `<style>` block, closed font-size scale and color palette, canonical marker sizes, and `#safeguards-bar` geometry) and `doc/images/shared-icons.svg` (canonical `<symbol>` definitions, no unused symbols, no duplicate icon reuse within a diagram, and no raw transformed icon `<g>` groups) under `doc/images/`, local Markdown image targets in `README.md` and `doc/`, and `doc/TECHNICAL_SUMMARY.md` provider, tool, extension-point, UI command, and `pom.xml` dependency references. After editing an SVG, also render it to PNG (for example with headless Chrome or Edge) and visually inspect the image for clipping, overlaps, and contrast.

## Validation
- This code is meant to run in a live Fiji app and interact with arbitrary LLMs. See `doc/TESTING.md` for the four-tier testing layout, triggers, and CI coverage.
- **When to run each tier:**
  - **Tier 1 (after every code edit):** Run `mvn test` for Java changes and `npm --prefix fiji-mcp test` for `fiji-mcp/` changes. Both are offline, headless, zero-socket, and sandbox-safe.
  - **Tier 2 (before committing heavy-boundary changes):** Run `mvn verify` when changing MCP HTTP endpoints, KeePass vault storage, visible Swing or AWT UI, `AiToolPlugin` discovery, or `pom.xml`. Run `npm --prefix fiji-mcp run test:integration` and `npm --prefix fiji-mcp run mcpb:validate` when changing `fiji-mcp/`.
  - **Tier 3 (before finishing user-facing live behavior changes, or on demand):** Read `.agents/skills/verify-fiji-app/SKILL.md` or `.agents/skills/verify-fiji-mcp/SKILL.md` directly (both set `disable-model-invocation: true`, so skill auto-routers will not auto-load them) and run only the matching `features/*.md` recipes. Tier 3 never runs in GitHub Actions CI. If no live Fiji session or required network access is available, report Tier 3 as skipped with the exact unmet precondition instead of claiming full verification.
- Keep unit tests (`*Test` in Java and `fiji-mcp/test/*.test.ts` in Node) fast, deterministic, offline, headless, and quiet. `mvn test` runs Surefire with `-Djava.awt.headless=true`, and `npm --prefix fiji-mcp test` runs offline zero-socket tests. Use `InMemoryPrefService` instead of mutating host `java.util.prefs.Preferences`.
- Put heavy automated tests in integration tests (`*IT` run by Failsafe during `mvn verify`, and `fiji-mcp/test/*.it.ts` run by `npm --prefix fiji-mcp run test:integration`). Heavy tests start servers (such as the MCP Jetty server), open loopback sockets, spawn fake-Fiji subprocesses, show visible Swing or AWT top-level windows, need full `Setup.context()` ImageJ Legacy or plugin discovery, or run slow cryptography or file-format round trips (such as KeePass vault reads and writes).
- Create a SciJava `Context` at most once per test class (`@BeforeClass`), never per test. Request only the services a test needs, for example `new Context(CommandService.class)`; reserve `Setup.context()` for `*IT` classes that genuinely need ImageJ Legacy or the complete plugin set.
- Tests must not flood build output. Test logging prints WARN and above (`src/test/resources/logback-test.xml`). To assert on log output, capture it in memory, for example with a private logback `LoggerContext` or a capturing `LogService`, instead of printing to the console.
- For deploying local unreleased Java builds into a local or disposable Fiji installation (stopping Fiji first, removing stale versions, avoiding `-sources.jar`/`-tests.jar`, and preserving Jackson 2/3 coexistence), follow `.agents/skills/deploy-fiji-local/SKILL.md`.
- For live end-to-end verification, use the project verification skills generated with `/create-verification-skill` from [`uw-loci/agent-skills`](https://github.com/uw-loci/agent-skills):
  - `.agents/skills/verify-fiji-app/` when modifying Fiji AI Connect tools, services, Fiji Chat UI, local Ollama integration, or guides.
  - `.agents/skills/verify-fiji-mcp/` when modifying `fiji-mcp/` provisioning, bridge lifecycle, supervisor meta-tools, `.mcpb` packaging, or `DefaultMCPService` `/health` and `/shutdown` endpoints.
  `/develop` prefers these `verify-*` skills for end-to-end verification, and `/maintain-verification-skill` audits and updates their feature maps as the repository changes. Add or update a feature file under those skills when a change affects behavior only a live Fiji session can verify; if an automated `*Test` or `*IT` can check it cleanly, write that automated test instead. For full `FijiAssistantChat` window workflows, verify via `.agents/skills/verify-fiji-app/features/fiji-chat-and-ollama.md` rather than writing stub-heavy `*IT` harnesses; keep automated tests for chat UI components headless in Tier 1 (`*Test`, such as `BottomScrollTrackerTest`, `ChatMessagePanelTest`, and `ActivityLogTest`).

## Writing agent tools
- See tool guidance in `README.md`
- Do not expose destructive or broadly state-changing operations without clear
  safeguards.
- Do not embed model-specific assumptions in tool implementations.
- `AiToolPlugin` implementations are the single source of tools, but can have distinct views through MCP or integrated chat.

## Installing the MCP Server
- If the user wants to connect Fiji's MCP server to their local IDE or client, read `fiji-mcp/README.md` (and the `Fiji MCP` section of `README.md` for manual HTTP tradeoffs and bundled `.github/agents/` and `.agents/skills/`) and pick the installation option that fits their client (`.mcpb` bundle, stdio wrapper from a local `fiji-mcp/` build or published `npx`, or manual direct HTTP).
- Before editing client configuration, interview the user on the key decision points:
  - **Fiji installation**: wrap an existing Java 17+ `Fiji-latest` install (`--fiji-dir` or `--prefer-existing`; run `status` first to inspect detected installs) vs. download a managed fresh copy (~540-675 MB). If wrapping an existing install without Fiji AI Connect (`fiji-llm`), ask whether to opt into `--auto-install-plugin` instead of modifying it silently.
  - **Client and runtime options**: project-scoped vs. user-global MCP config, port strategy (fixed `--port` defaulting to `9090` to attach to an open Fiji, vs. `--auto-port` / `--port auto` or the `.mcpb` **Automatically Choose a Free Port** toggle for an isolated Fiji instance), extra Fiji flags (e.g. `--mem=4g`), running `setup` up front to avoid first-download client timeouts, and whether to link the bundled `.github/agents/` and `.agents/skills/`.
- If your client does not auto-load `.agents/skills/`, check whether the requested skills are loaded and offer to link them into your client's skills directory or read each `SKILL.md` by path.
- If the user wants to set up or run the live interactive demo, read `.agents/skills/fiji-ai-connect-demo/PREFLIGHT.md` for optional `fiji-presenter` registration and platform setup.