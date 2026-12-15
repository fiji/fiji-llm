# `@fiji/fiji-mcp`

Standalone launcher for Fiji MCP, the Model Context Protocol integration in Fiji AI Connect. It provisions a local `Fiji-latest` installation with the Fiji AI Connect update site (`https://sites.imagej.net/Fiji-chat/`), launches or attaches to Fiji's localhost Streamable HTTP MCP server, and forwards MCP messages without duplicating Fiji tool definitions or converting tool payloads across languages.

This package lives in `fiji-mcp/` with no Maven dependency so it can be built, packaged as an `.mcpb` bundle, published to npm, or split into a standalone repository.

## How it works

1. `fiji-mcp` answers `initialize` locally and serves `tools/list` from a cached tool snapshot (`tools-cache.json` in the data directory) when valid, so IDE reloads do not launch Fiji. The cache is keyed to the Fiji directory and `fiji-llm` JAR fingerprint.
2. When a Fiji tool is called, `fiji_app_restart` is invoked, or the tool cache is missing or stale, `fiji-mcp` probes `http://127.0.0.1:<port>/health` in fixed-port mode (default `9090`, falling back to `/mcp` for older `fiji-llm` builds).
3. If Fiji's MCP server is already running on that fixed port, `fiji-mcp` attaches in read-only ownership mode. It does not start a second Fiji process, refuses managed shutdown or restart requests, and leaves the existing Fiji window open when the client disconnects.
4. If no Fiji MCP server is running on that port, or when automatic free-port selection (`--auto-port` or `--port auto`) is enabled, `fiji-mcp` resolves a local installation in this order: an explicit `--fiji-dir` path (accepting a `Fiji` folder, a macOS `Fiji.app` bundle, or a launcher binary), optional auto-discovery across standard OS paths and `PATH` when `--prefer-existing` is enabled, or its managed `Fiji` copy under OS app-data storage. When no managed installation exists yet, `fiji-mcp` downloads the matching `fiji-latest-*-jdk.zip` from `https://downloads.imagej.net/fiji/latest/`, verifies its SHA-256 checksum, extracts it atomically under a lockfile (preserving POSIX executable bits and symlinks), enables the Fiji AI Connect update site, runs Fiji's updater, and applies staged updates.
5. `fiji-mcp` launches Fiji with `FIJI_MCP_LAUNCH_ON_STARTUP=true`, `FIJI_MCP_PORT` (`<port>` in fixed mode, or `0` paired with a temporary `FIJI_MCP_PORT_FILE` in auto-port mode), and a per-launch random `FIJI_MCP_CONTROL_TOKEN`.
6. All interactive Fiji tools pass verbatim between the MCP client transport and Fiji's Streamable HTTP endpoint (`http://127.0.0.1:<port>/mcp`). When the MCP client disconnects, `fiji-mcp` requests graceful shutdown (`POST /shutdown`, equivalent to **File > Quit**) only for a Fiji process that `fiji-mcp` launched.

Existing Fiji installations are checked for `Fiji-latest` (Jaunch launcher and Java 17+) compatibility before use. Legacy Java 8 Fiji Stable installations are rejected with an actionable message rather than modified. Run `fiji-mcp status` to inspect which local Fiji installations are detected on your machine.

## Quick start

### Claude Desktop (`.mcpb` bundle)

1. Build `fiji-mcp.mcpb` with `npm run mcpb:pack` (or download a release `.mcpb` asset).
2. Open `fiji-mcp.mcpb` in Claude Desktop. Claude Desktop runs the bundle with its built-in Node.js runtime, so users do not need Node.js, Python, Java, or Fiji preinstalled.
3. Optional user settings in the extension dialog let you point to an existing `Fiji.app`, change the port or enable **Automatically Choose a Free Port**, opt into installing Fiji AI Connect into an existing `Fiji.app`, or pass extra Fiji flags such as `--mem=4g`.

First-run provisioning downloads roughly 540 to 675 MB of `Fiji-latest` and syncs the Fiji AI Connect update site. If Claude Desktop times out while downloading on a slow connection, the cached archive is verified and reused on retry. For CLI clients, run `fiji-mcp setup` first to watch progress in your terminal.

### VS Code, Claude Code, and other stdio MCP clients

#### From a local repository checkout

If you cloned this repository (or before `@fiji/fiji-mcp` is published to npm), build the single-file bundle inside `fiji-mcp/`:

```bash
cd fiji-mcp
npm install
npm run build
```

Inspect detected local Fiji installations and optionally pre-provision Fiji before connecting your client:

```bash
node dist/fiji-mcp.mjs status
node dist/fiji-mcp.mjs setup
```

Then register `node` with the absolute path to `fiji-mcp/dist/fiji-mcp.mjs` (plus any flags such as `--prefer-existing`, `--fiji-dir <path>`, or `--port <port>`) in your client's MCP configuration:

```json
{
  "servers": {
    "fiji-mcp": {
      "type": "stdio",
      "command": "node",
      "args": ["/absolute/path/to/fiji-llm/fiji-mcp/dist/fiji-mcp.mjs"]
    }
  }
}
```

#### From npm (when published)

Pre-provision Fiji (optional, recommended before first connection):

```bash
npx -y @fiji/fiji-mcp setup
```

Register with Claude Code:

```bash
claude mcp add fiji-mcp -- npx -y @fiji/fiji-mcp
```

Or configure `.vscode/mcp.json` (or `.mcp.json` / `.cursor/mcp.json`):

```json
{
  "servers": {
    "fiji-mcp": {
      "type": "stdio",
      "command": "npx",
      "args": ["-y", "@fiji/fiji-mcp"]
    }
  }
}
```

Use server name `fiji-mcp` if you also use the bundled `.github/agents/fiji-mcp.agent.md` definition (which grants `fiji-mcp/*`).

## Supervisor meta-tools

Fiji's `DefaultMCPService` remains the single source of truth for all interactive Fiji tools. `fiji-mcp` adds four lifecycle and CLI tools that must run outside Fiji's JVM:

- `fiji_app_status` reports ownership (`managed`, `attached`, or `stopped`), `fiji_dir`, `port`, `port_mode`, `pid`, tool count, and whether lifecycle actions are allowed.
- `fiji_app_restart` gracefully quits (`File > Quit`) and relaunches a managed Fiji instance (or launches Fiji if it is not currently running), then transparently re-initializes the upstream Streamable HTTP MCP session. Pass optional `port` (`1-65535`) or `auto_port: true` to restart onto a different port. Use it after enabling update sites, applying updates, changing ports, or after a previously attached Fiji exits. Refuses while attached to a running externally started Fiji.
- `fiji_app_shutdown` requests graceful `File > Quit` shutdown for a managed Fiji instance. Unsaved-change prompts in Fiji are respected instead of force-killing the process. Refuses when attached to an externally started Fiji.
- `fiji_headless_run` executes a script (`script_path` with optional `script_args`) or explicit CLI `args` in an isolated headless Fiji subprocess (`--headless`) with `FIJI_MCP_LAUNCH_ON_STARTUP=false`, capturing `exit_code`, `stdout`, `stderr`, and `duration_ms`. On Windows, it invokes Fiji's bundled console `java.exe` via Jaunch's configurator plan so stdout and stderr are captured cleanly.

## CLI reference

```text
fiji-mcp [serve] [options] [-- <fiji-args...>]
fiji-mcp setup [options]
fiji-mcp update [options]
fiji-mcp status [options]
fiji-mcp headless [options] -- <fiji-cli-args...>
```

| Flag | Environment variable | Default | Purpose |
|---|---|---|---|
| `--fiji-dir <path>` | `FIJI_MCP_FIJI_DIR` / `FIJI_DIR` | Managed OS app-data dir | Wrap an explicit existing `Fiji` folder, macOS `Fiji.app`, or launcher binary |
| `--prefer-existing` | `FIJI_MCP_PREFER_EXISTING` | `false` | Search standard OS folders and `PATH` for a compatible local `Fiji-latest` before downloading |
| `--data-dir <path>` | `FIJI_MCP_DATA_DIR` | OS app-data `fiji-mcp` dir | Storage for managed `Fiji`, archive/tool cache, logs, and lockfile |
| `--port <port\|auto>` | `FIJI_MCP_PORT` | `9090` | Loopback port (`1-65535`) for Fiji's Streamable HTTP MCP server, or `auto` for an OS-assigned free port |
| `--auto-port` | `FIJI_MCP_AUTO_PORT` | `false` | Let Fiji choose an unused localhost port automatically instead of using a fixed port |
| `--auto-install-plugin` | `FIJI_MCP_AUTO_INSTALL_PLUGIN` | `false` | Opt in to adding the Fiji AI Connect update site to an existing local Fiji installation |
| `--update` | none | `false` | Run Fiji's updater on an existing installation before starting |
| `--update-site-name <name>` | `FIJI_MCP_UPDATE_SITE_NAME` | `Fiji-chat` | Update site name passed to Fiji's updater |
| `--update-site-url <url>` | `FIJI_MCP_UPDATE_SITE_URL` | `https://sites.imagej.net/Fiji-chat/` | Update site URL passed to Fiji's updater |
| `--startup-timeout-ms <ms>` | `FIJI_MCP_STARTUP_TIMEOUT_MS` | `120000` | Maximum wait for Fiji MCP readiness |
| `--shutdown-timeout-ms <ms>` | `FIJI_MCP_SHUTDOWN_TIMEOUT_MS` | `15000` | Maximum wait for graceful `File > Quit` exit |
| `--fiji-arg <arg>` | `FIJI_MCP_EXTRA_ARGS` | none | Extra arguments forwarded when launching Fiji |

User-supplied `Fiji.app` directories are never modified automatically unless `--auto-install-plugin` (or `FIJI_MCP_AUTO_INSTALL_PLUGIN=true`) is explicitly set.

## Building, testing, and packaging

Run all commands inside `fiji-mcp/`:

```bash
npm install
npm test
npm run test:integration
npm run build
npm run mcpb:pack
```

- `npm test` compiles and runs the offline, zero-socket unit test suite (`test/*.test.ts`) with Node's built-in test runner.
- `npm run test:integration` runs the loopback HTTP and fake-Fiji process lifecycle tests (`test/*.it.ts`). Use `npm run test:all` to run both suites together.
- `npm run build` typechecks and produces the single-file ESM bundle `dist/fiji-mcp.mjs`.
- `npm run mcpb:pack` stages `manifest.json`, `server/fiji-mcp.mjs`, `icon.png`, and `LICENSE`, validates the manifest against MCPB schema v0.4, and creates `fiji-mcp.mcpb`.

See [../.agents/skills/verify-fiji-mcp/SKILL.md](../.agents/skills/verify-fiji-mcp/SKILL.md) for the live end-to-end verification skill and [../doc/TESTING.md](../doc/TESTING.md) for the repository testing tiers.

## Splitting into a separate repository

`fiji-mcp/` has no references to the parent Maven build. To extract it with full git history later:

```bash
git subtree split --prefix=fiji-mcp -b fiji-mcp-standalone
```
