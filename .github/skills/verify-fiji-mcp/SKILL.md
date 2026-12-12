---
name: verify-fiji-mcp
description: 'Verify the standalone fiji-mcp launcher CLI, provisioning, update-site management, process supervisor meta-tools, attach isolation, headless runner, and .mcpb bundle packaging. Run after changes to fiji-mcp/ or DefaultMCPService lifecycle endpoints (/health, /shutdown, launch overrides).'
argument-hint: 'Optional feature file name to verify (for example packaging-and-provisioning, lifecycle-and-bridge, or all)'
user-invocable: true
disable-model-invocation: true
---

# Verify Fiji MCP launcher and MCPB bundle

Verify the standalone `fiji-mcp/` Node/TypeScript launcher and `.mcpb` bundle end to end against real builds, temporary data directories, and live Fiji processes. Read [`features/README.md`](features/README.md) first, then run only the feature files that match your change.

## Launch

1. **Verify prerequisites.** Require Node.js 20+ (`node --version`), npm (`npm --version`), and internet access for live provisioning against `https://downloads.imagej.net/fiji/latest/` and `https://sites.imagej.net/Fiji-chat/`. When verifying unreleased Java edits to `DefaultMCPService`, also require Maven 3.9+ and JDK 17+.
2. **Build and pack `fiji-mcp/`.** Run inside `fiji-mcp/`:
   ```bash
   npm install
   npm test
   npm run test:integration
   npm run mcpb:pack
   ```
   `npm test` runs offline zero-socket unit tests. `npm run test:integration` runs fake-Fiji loopback HTTP and child-process tests. `npm run mcpb:pack` builds `dist/fiji-mcp.mjs`, validates `.mcpb-stage/manifest.json`, and creates `fiji-mcp/fiji-mcp.mcpb`.
3. **Isolate every run.** Create a fresh temporary data directory `<tmp-data-dir>` (for example `/tmp/fiji-mcp-verify-<run-id>` on macOS and Linux, or `%TEMP%\fiji-mcp-verify-<run-id>` on Windows) and use dedicated test ports (such as `19091` and `19092`, or `--auto-port`) so you never touch a user's default managed Fiji or port `9090`.

## Doctor

Run these read-only checks before driving live provisioning or managed launch flows:

1. Run `node --version` (confirm v20+) and `node fiji-mcp/dist/fiji-mcp.mjs --help` (confirm exit `0`).
2. Run `node fiji-mcp/dist/fiji-mcp.mjs status --port 19099` and inspect the returned JSON (`portMode`, `mcpUrl`, `probe`, and `discoveredInstallations`).
3. Inspect `fiji-mcp/fiji-mcp.mcpb` archive contents (for example `unzip -l fiji-mcp/fiji-mcp.mcpb`) and confirm it contains `manifest.json`, `server/fiji-mcp.mjs`, `README.md`, `LICENSE`, and `icon.png`, with no `node_modules/`.

## Drive

Load the matching feature file from [`features/README.md`](features/README.md):

- [`features/packaging-and-provisioning.md`](features/packaging-and-provisioning.md)
- [`features/lifecycle-and-bridge.md`](features/lifecycle-and-bridge.md)
- [`features/existing-install-and-clients.md`](features/existing-install-and-clients.md)

## Evidence

Record proof artifacts in a separate directory from `<tmp-data-dir>` (for example `/tmp/fiji-mcp-verify-proof-<run-id>/`) so removing `<tmp-data-dir>` during cleanup never deletes proof.

Every verified feature requires:

- Exact CLI command, exit code, and stdout/stderr JSON (such as `setup`, `update`, `status`, or `mcpb:pack` output).
- Live supervisor tool outputs (`fiji_app_status`, `fiji_app_restart`, `fiji_app_shutdown`, `fiji_headless_run`) and `/health` HTTP status checks for lifecycle tests.
- Explicit skip reporting with the exact unmet precondition whenever offline or host-specific checks (such as fresh 540 to 675 MB downloads or Claude Desktop `.mcpb` clicks) are skipped.

## Cleanup

Clean up temporary processes and directories while keeping proof artifacts intact:

1. Shut down every managed Fiji started during testing via `fiji_app_shutdown` or by closing the owning `fiji-mcp` client, and confirm `GET http://127.0.0.1:<test-port>/health` stops responding. Never kill Fiji by process name.
2. Delete `<tmp-data-dir>` and any temporary test scripts once the managed Fiji process has exited.
3. Confirm saved proof files remain readable after cleanup.

## Human-only checks

Desktop and IDE client UI smoke checks require human interaction with the host application UI (see [`features/existing-install-and-clients.md`](features/existing-install-and-clients.md)):

- Double-clicking `fiji-mcp/fiji-mcp.mcpb` in Claude Desktop, enabling the extension, verifying tools appear, and confirming closing Claude Desktop triggers graceful Fiji shutdown.
- Configuring `fiji-mcp` as a stdio server in VS Code or Claude Code UI and running one interactive tool plus `fiji_headless_run`.
