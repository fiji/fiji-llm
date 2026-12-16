# Testing architecture

Fiji AI Connect divides tests into four tiers so day-to-day unit runs stay fast and sandbox-safe while heavy integration tests, live Fiji verification, and external provider checks each have a clear home.

| Tier | Entry points | Environment rules | Coverage |
|---|---|---|---|
| 1. Unit tests | `mvn test`, `npm --prefix fiji-mcp test` | Headless (`-Djava.awt.headless=true`), offline, zero loopback sockets, zero host processes, zero host `Preferences` or workspace-root writes | Pure Java logic, schema validation, narrow `new Context(Service.class)` tests, headless-safe Swing components (`ActivityLogTest`, `BottomScrollTrackerTest`, `ChatMessagePanelTest`), offline `OllamaProcessManagerTest`, `DocumentationSyncTest`, and offline `fiji-mcp` config/lock/provisioner tests |
| 2. Automated integration tests | `mvn verify` (`*IT`), `npm --prefix fiji-mcp run test:integration` | Loopback sockets (`127.0.0.1`), local fake-Fiji subprocesses, full `Setup.context()` (ImageJ Legacy), visible Swing/AWT windows (desktop or Linux CI with `xvfb-run`), slow KeePass KDF crypto | `DefaultAPIKeyServiceIT`, `DefaultMCPServiceIT`, `DefaultAiToolServiceIT`, `UiToolPluginIT`, `ScriptEditorToolPluginIT`, and `fiji-mcp/test/lifecycle-and-bridge.it.ts` |
| 3. Live agentic verification | [`.agents/skills/verify-fiji-app/SKILL.md`](../.agents/skills/verify-fiji-app/SKILL.md), [`.agents/skills/verify-fiji-mcp/SKILL.md`](../.agents/skills/verify-fiji-mcp/SKILL.md) | Live Fiji JVM over `fiji-mcp`, real display, real local `ollama serve` where applicable, live internet for `fiji-mcp` download and update checks | End-to-end Fiji AI Connect tools, Fiji Chat UI driven via `fiji_ui_*` tools, local Ollama workflows, standalone `fiji-mcp` provisioning/lifecycle, and `.mcpb` packaging |
| 4. Out-of-band probes and blind evaluations | [`.github/workflows/provider-health.yml`](../.github/workflows/provider-health.yml), [GUIDANCE_EVALUATION.md](GUIDANCE_EVALUATION.md), [PROMPT_SUITE.md](PROMPT_SUITE.md) | Live external vendor docs or blind LLM evaluation where the evaluated agent must not inspect its own rubric | Scheduled hosted-provider docs check (`ProviderHealthProbe` + [`.agents/skills/provider-health-review/SKILL.md`](../.agents/skills/provider-health-review/SKILL.md)) and human-graded prompt/guidance suites |

## When to run each tier

Local git hooks do not run tests automatically. Coding agents and contributors follow the execution cadence below, and GitHub Actions enforces Tiers 1, 2, and the Tier 4 provider probe on pushes, pull requests, and schedule.

| Tier | Local trigger | Command or skill | Automated CI workflow |
|---|---|---|---|
| 1. Unit tests | After every code edit | `mvn test` (Java); `npm --prefix fiji-mcp test` (`fiji-mcp/`) | [`.github/workflows/build.yml`](../.github/workflows/build.yml) (Java); [`.github/workflows/fiji-mcp.yml`](../.github/workflows/fiji-mcp.yml) (Node on Ubuntu, macOS, Windows) |
| 2. Automated integration tests | Before committing changes to MCP HTTP endpoints, KeePass vault storage, visible Swing UI, `AiToolPlugin` discovery, `pom.xml`, or `fiji-mcp/` | `mvn verify` (Java); `npm --prefix fiji-mcp run test:integration` and `npm --prefix fiji-mcp run mcpb:validate` (`fiji-mcp/`) | [`.github/workflows/build.yml`](../.github/workflows/build.yml) (wraps `.github/build.sh` in `xvfb-run -a` when available); [`.github/workflows/fiji-mcp.yml`](../.github/workflows/fiji-mcp.yml) (runs unit, integration, and `mcpb:pack`) |
| 3. Live agentic verification | Before finishing user-facing live Fiji or `fiji-mcp` changes, or on demand via `/verify-fiji-app` and `/verify-fiji-mcp` | Read [`.agents/skills/verify-fiji-app/SKILL.md`](../.agents/skills/verify-fiji-app/SKILL.md) or [`.agents/skills/verify-fiji-mcp/SKILL.md`](../.agents/skills/verify-fiji-mcp/SKILL.md) directly and execute only the affected `features/*.md` recipes | None (requires live Fiji, display, optional local Ollama, or live update-site downloads) |
| 4. Out-of-band probes and blind evaluations | Daily schedule or provider metadata updates; human-run prompt evaluations on demand | [`.agents/skills/provider-health-review/SKILL.md`](../.agents/skills/provider-health-review/SKILL.md) (auto-invocable on provider review questions); [GUIDANCE_EVALUATION.md](GUIDANCE_EVALUATION.md) and [PROMPT_SUITE.md](PROMPT_SUITE.md) (human-run only) | [`.github/workflows/provider-health.yml`](../.github/workflows/provider-health.yml) (`cron: "17 6 * * *"` and pushes to `main` touching `provider/**`) |

Both Tier 3 skills set `disable-model-invocation: true` so normal user chats do not accidentally launch Fiji or run verification recipes. Coding agents invoke them when requested by the user, through `/develop`, or by following `AGENTS.md` directly. To deploy unreleased local Java builds into a target or disposable Fiji before running Tier 3 checks, follow [`.agents/skills/deploy-fiji-local/SKILL.md`](../.agents/skills/deploy-fiji-local/SKILL.md). If a live Fiji session or required network access is unavailable, report Tier 3 as skipped with the exact unmet precondition. Do not pass [GUIDANCE_EVALUATION.md](GUIDANCE_EVALUATION.md) to an agent under evaluation.

## Choosing the right tier

- **Write a `*Test` (or `fiji-mcp/test/*.test.ts`)** when behavior can be verified without opening sockets, spawning host daemons, mutating host preferences, or displaying top-level windows. Use `InMemoryPrefService` for preference assertions and narrow `new Context(Service.class)` when SciJava injection is needed.
- **Write a `*IT` (or `fiji-mcp/test/*.it.ts`)** when an automated check needs a real Jetty server, loopback sockets, fake-Fiji child processes, full `Setup.context()` plugin discovery, visible `JFrame`/`JDialog`/`TextEditor` windows, or production KeePass key derivation.
- **Add or update a feature file under `.agents/skills/verify-fiji-app/features/` or `.agents/skills/verify-fiji-mcp/features/`** when behavior requires a live Fiji application, full `FijiAssistantChat` window workflows (avoid stub-heavy `*IT` harnesses for `FijiAssistantChat`; keep chat component tests headless in Tier 1), real local `ollama serve`, live update-site downloads, or end-to-end agent interpretation of tool outputs.

## Human-only verification gates

Agents driving `fiji-mcp` cover almost all end-to-end workflows, including Fiji Chat UI interactions. Only two checks require a human operator:

- Entering API key vault passwords or hosted provider secrets into `JPasswordField` prompts (blocked from `fiji_ui_control_interact` by design).
- Desktop and IDE client UI smoke checks (double-clicking `fiji-mcp.mcpb` in Claude Desktop and registering `fiji-mcp` in VS Code or Claude Code UI).
