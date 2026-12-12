# Testing architecture

Fiji AI Connect divides tests into four tiers so day-to-day unit runs stay fast and sandbox-safe while heavy integration tests, live Fiji verification, and external provider checks each have a clear home.

| Tier | Entry points | Environment rules | Coverage |
|---|---|---|---|
| 1. Unit tests | `mvn test`, `npm --prefix fiji-mcp test` | Headless (`-Djava.awt.headless=true`), offline, zero loopback sockets, zero host processes, zero host `Preferences` or workspace-root writes | Pure Java logic, schema validation, narrow `new Context(Service.class)` tests, headless-safe Swing components (`ActivityLogTest`, `ChatMessagePanelTest`), offline `OllamaProcessManagerTest`, `DocumentationSyncTest`, and offline `fiji-mcp` config/lock/provisioner tests |
| 2. Automated integration tests | `mvn verify` (`*IT`), `npm --prefix fiji-mcp run test:integration` | Loopback sockets (`127.0.0.1`), local fake-Fiji subprocesses, full `Setup.context()` (ImageJ Legacy), visible Swing/AWT windows (desktop or Linux CI with `xvfb-run`), slow KeePass KDF crypto | `DefaultAPIKeyServiceIT`, `DefaultMCPServiceIT`, `DefaultAiToolServiceIT`, `UiToolPluginIT`, `ScriptEditorToolPluginIT`, and `fiji-mcp/test/lifecycle-and-bridge.it.ts` |
| 3. Live agentic verification | [`.github/skills/verify-fiji-app/SKILL.md`](../.github/skills/verify-fiji-app/SKILL.md), [`.github/skills/verify-fiji-mcp/SKILL.md`](../.github/skills/verify-fiji-mcp/SKILL.md) | Live Fiji JVM over `fiji-mcp`, real display, real local `ollama serve` where applicable, live internet for `fiji-mcp` download and update checks | End-to-end Fiji AI Connect tools, Fiji Chat UI driven via `fiji_ui_*` tools, local Ollama workflows, standalone `fiji-mcp` provisioning/lifecycle, and `.mcpb` packaging |
| 4. Out-of-band probes and blind evaluations | [`.github/workflows/provider-health.yml`](../.github/workflows/provider-health.yml), [GUIDANCE_EVALUATION.md](GUIDANCE_EVALUATION.md), [PROMPT_SUITE.md](PROMPT_SUITE.md) | Live external vendor docs or blind LLM evaluation where the evaluated agent must not inspect its own rubric | Scheduled hosted-provider docs check (`ProviderHealthProbe` + [`.github/skills/provider-health-review/SKILL.md`](../.github/skills/provider-health-review/SKILL.md)) and human-graded prompt/guidance suites |

## Choosing the right tier

- **Write a `*Test` (or `fiji-mcp/test/*.test.ts`)** when behavior can be verified without opening sockets, spawning host daemons, mutating host preferences, or displaying top-level windows. Use `InMemoryPrefService` for preference assertions and narrow `new Context(Service.class)` when SciJava injection is needed.
- **Write a `*IT` (or `fiji-mcp/test/*.it.ts`)** when an automated check needs a real Jetty server, loopback sockets, fake-Fiji child processes, full `Setup.context()` plugin discovery, visible `JFrame`/`JDialog`/`TextEditor` windows, or production KeePass key derivation.
- **Add or update a feature file under `.github/skills/verify-fiji-app/features/` or `.github/skills/verify-fiji-mcp/features/`** when behavior requires a live Fiji application, real local `ollama serve`, live update-site downloads, or end-to-end agent interpretation of tool outputs.

## Human-only verification gates

Agents driving `fiji-mcp` cover almost all end-to-end workflows, including Fiji Chat UI interactions. Only two checks require a human operator:

- Entering API key vault passwords or hosted provider secrets into `JPasswordField` prompts (blocked from `fiji_ui_control_interact` by design).
- Desktop and IDE client UI smoke checks (double-clicking `fiji-mcp.mcpb` in Claude Desktop and registering `fiji-mcp` in VS Code or Claude Code UI).
