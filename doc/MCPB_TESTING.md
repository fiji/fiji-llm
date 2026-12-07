# Fiji MCP Launcher and MCPB Testing Guide

This document is the repeatable test checklist for the standalone `fiji-mcp/` entry point and `.mcpb` bundle. Run these checks when changing provisioning logic, Fiji launcher flags, the transport bridge, supervisor meta-tools, or `DefaultMCPService` lifecycle endpoints (`/health`, `/shutdown`, and launch overrides).

## Prerequisites

- Node.js 20 or newer (`node --version`) and npm (`npm --version`)
- Internet access for live provisioning checks against `https://downloads.imagej.net/fiji/latest/` and `https://sites.imagej.net/Fiji-chat/`
- If testing local unreleased Java changes to `DefaultMCPService`, Maven 3.9+ and JDK 17+ so you can package `target/fiji-llm-*.jar` into the provisioned test `Fiji.app`

## 1. Standalone package build, tests, and MCPB validation

Run inside `fiji-mcp/` without invoking Maven:

```bash
npm install
npm test
npm run mcpb:pack
```

Verify:

- [ ] `npm test` passes all unit tests (config and platform mapping, lockfile serialization and stale-lock recovery, zip-slip rejection, SHA-256 mismatch rejection, provisioning and second-run reuse, in-place update-site URL matching and re-enabling, managed lifecycle and restart, attach isolation, and headless runs).
- [ ] `npm run mcpb:pack` reports `Manifest schema validation passes!` and creates `fiji-mcp/fiji-mcp.mcpb`.
- [ ] The packed `.mcpb` archive contains `manifest.json`, `server/fiji-mcp.mjs`, `LICENSE`, and `icon.png` with no `node_modules/` directory.

## 2. Fresh provisioning from `downloads.imagej.net` and Fiji AI Connect

Choose an empty temporary directory `<tmp-data-dir>` and run:

```bash
node fiji-mcp/dist/fiji-mcp.mjs setup --data-dir "<tmp-data-dir>"
```

Verify:

- [ ] `fiji-mcp` downloads the platform-matching `fiji-latest-*-jdk.zip` and verifies its `.sha256` checksum.
- [ ] `fiji-mcp` extracts `Fiji` into `<tmp-data-dir>/Fiji`, enables the Fiji AI Connect update site (`https://sites.imagej.net/Fiji-chat/`), runs `--update update`, and applies staged files from `Fiji/update/`.
- [ ] `<tmp-data-dir>/Fiji/jars/` contains `fiji-llm-*.jar` and `<tmp-data-dir>/Fiji/update/` is empty or removed.
- [ ] `<tmp-data-dir>/Fiji/.fiji-mcp-provisioned.json` exists and the command prints `"kind": "managed_provisioned"`.

## 3. Cached reuse and in-place updates

Run the exact same command a second time:

```bash
node fiji-mcp/dist/fiji-mcp.mjs setup --data-dir "<tmp-data-dir>"
```

Verify:

- [ ] The command returns `"kind": "managed_reused"` in under one second.
- [ ] No archive download occurs and Fiji's updater is not invoked.

Run an in-place update against the same directory:

```bash
node fiji-mcp/dist/fiji-mcp.mjs update --data-dir "<tmp-data-dir>"
```

Verify:

- [ ] `fiji-mcp` skips site registration for the active update site URL, runs `--update update`, exits `0`, returns `"kind": "managed_reused"`, and refreshes `marker.updatedAt`.
- [ ] After deactivating the site (`node fiji-mcp/dist/fiji-mcp.mjs headless --data-dir "<tmp-data-dir>" -- --update deactivate-update-site Fiji-chat`), re-running `update` re-enables the existing entry via `edit-update-site` without adding a duplicate entry to `db.xml.gz`.

## 4. Installing local `fiji-llm` changes (when testing unreleased Java edits)

Skip this section if `https://sites.imagej.net/Fiji-chat/` already hosts the `DefaultMCPService` build you are testing. Otherwise, package the local JAR and copy it into the test `Fiji` directory:

```bash
mvn package -DskipTests
```

Copy `target/fiji-llm-*.jar` over `<tmp-data-dir>/Fiji/jars/fiji-llm-*.jar` (or run `mvn install -DskipTests -Dscijava.app.directory="<tmp-data-dir>/Fiji"` when dependencies also changed).

## 5. Managed launch, live tool forwarding, and restart

Start `fiji-mcp` from an MCP client (or test harness) using:

```text
node fiji-mcp/dist/fiji-mcp.mjs --data-dir "<tmp-data-dir>" --port 19091
```

Verify:

- [ ] Fiji launches automatically with MCP active on `http://127.0.0.1:19091/mcp` without altering the user's saved `Manage_MCP` preferences.
- [ ] `tools/list` returns both Fiji's live `AiToolPlugin` tools and the four supervisor meta-tools (`fiji_app_status`, `fiji_app_restart`, `fiji_app_shutdown`, `fiji_headless_run`).
- [ ] `fiji_app_status` reports `"ownership": "managed"`, `"can_manage_lifecycle": true`, `"managed_shutdown_enabled": true`, `"installation_source": "managed_reused"`, and a positive `pid`.
- [ ] Calling a Fiji tool such as `fiji_system_read` returns real Java, ImageJ, and active update-site details from the live Fiji process.
- [ ] Calling a multimodal image tool (such as `fiji_image_preview` after opening a sample image) returns the PNG image content block intact.
- [ ] Calling `fiji_app_restart` gracefully closes the first Fiji process (`File > Quit`), starts a fresh Fiji process with a new `pid`, reconnects the upstream Streamable HTTP session transparently, and allows immediate follow-up `fiji_system_read` calls on the same MCP client without reconnecting.
- [ ] Calling `fiji_app_restart` with `{ "port": 19092 }` or `{ "auto_port": true }` restarts Fiji on the new port, reports the updated `port` and `mcp_url`, and allows immediate follow-up tool calls without reconnecting.
- [ ] Opening **Help > Assistants > Manage Fiji MCP Server...** in a `fiji-mcp`-launched Fiji displays **Port Configuration** and **Launch MCP on Startup** as read-only with their `FIJI_MCP_*` override source and untouched saved preferences.

## 6. Headless execution meta-tool

Create a small Groovy or Python test script (for example `println("HEADLESS_OK:" + (21 * 2))`) and call `fiji_headless_run` with `script_path`.

Verify:

- [ ] `fiji_headless_run` returns `"status": "success"`, `"exit_code": 0`, and `"stdout"` containing `HEADLESS_OK:42`.
- [ ] The interactive Fiji instance on port `19091` remains running with the same `pid` and MCP session.
- [ ] The headless child does not start an MCP HTTP server (`FIJI_MCP_LAUNCH_ON_STARTUP=false`).

## 7. Attach mode for an already-running Fiji

While Fiji is already running on port `19091`, connect a second MCP client running `fiji-mcp --data-dir "<tmp-data-dir>" --port 19091`.

Verify:

- [ ] The second client attaches immediately without launching another Fiji process.
- [ ] `fiji_app_status` on the second client reports `"ownership": "attached"`, `"can_manage_lifecycle": false`, and the same `pid`.
- [ ] Calling `fiji_app_shutdown` or `fiji_app_restart` from the second client returns an error (`isError: true`) and leaves Fiji running.
- [ ] Disconnecting the second client leaves Fiji running and healthy (`GET http://127.0.0.1:19091/health` still returns `200`).

## 8. Graceful shutdown and unsaved-work protection

1. With no unsaved images open in the managed Fiji window, disconnect the owning (first) MCP client (or call `fiji_app_shutdown`).
   - [ ] Fiji exits cleanly via `File > Quit` and `http://127.0.0.1:19091/health` stops responding.
2. Repeat with an unsaved modified image open in Fiji (for example, `File > New > Image...` and draw on it), then call `fiji_app_shutdown` and click **Cancel** in Fiji's save prompt.
   - [ ] Fiji remains open with the image intact instead of being force-killed.
   - [ ] `fiji_app_shutdown` reports `"status": "still_running"` with an actionable message about open dialogs or unsaved changes.

## 9. Wrapping an existing local Fiji installation

1. Point `fiji-mcp` at a copy of `Fiji-latest` that does not have `fiji-llm-*.jar` installed:

```bash
node fiji-mcp/dist/fiji-mcp.mjs setup --fiji-dir "<unmodified-fiji-dir>"
```

Verify:

- [ ] The command exits with an actionable error mentioning `--auto-install-plugin` and does not modify `<unmodified-fiji-dir>`.
- [ ] Re-running with `--auto-install-plugin` adds the Fiji AI Connect update site, runs the updater, and succeeds.
- [ ] On macOS, passing the inner `Fiji/Fiji.app` bundle normalizes to the outer `Fiji` root so `jars/` and `config/jaunch/` resolve cleanly.
- [ ] Pointing `--fiji-dir` at a Java 8 Fiji Stable installation fails with a clear Java 17+ compatibility error.
- [ ] Running `node fiji-mcp/dist/fiji-mcp.mjs status` lists detected local installations under `discoveredInstallations` with `compatible` and `hasFijiLlm` flags.
- [ ] Running with `--prefer-existing` wraps a compatible local installation with `fiji-llm` without downloading, and falls back to managed provisioning without mutating an existing installation that lacks `fiji-llm` when `--auto-install-plugin` is omitted.

## 10. Desktop and IDE client smoke tests

- [ ] **Claude Desktop (`.mcpb`):** Double-click `fiji-mcp.mcpb`, enable the extension, verify tools appear in a new conversation, and confirm closing Claude Desktop triggers graceful Fiji shutdown when `fiji-mcp` launched Fiji.
- [ ] **VS Code / Claude Code:** Configure `fiji-mcp` as a stdio server, verify Fiji tools plus the four supervisor meta-tools appear, and run one interactive tool plus `fiji_headless_run`.
- [ ] Clean up `<tmp-data-dir>` after testing.
