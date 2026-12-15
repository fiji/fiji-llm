# Fiji MCP launcher verification map

This directory is the maintained feature map for verifying the standalone `fiji-mcp/` launcher and `.mcpb` bundle. Read this index first, then run the feature files relevant to your change.

## Baseline preconditions

- Node.js 20+ and npm are installed.
- `fiji-mcp/` builds cleanly (`npm test`, `npm run test:integration`, and `npm run mcpb:pack` pass).
- A fresh disposable `<tmp-data-dir>` and isolated test port (`19091` / `19092` or `--auto-port`) are allocated for live runs.
- Proof artifacts are stored outside `<tmp-data-dir>` so cleanup preserves them.

## Driving conventions

- Run CLI subcommands with `node fiji-mcp/dist/fiji-mcp.mjs <subcommand> ...` so you test the actual bundled ESM artifact shipped in `.mcpb` and npm.
- When testing unreleased Java changes to `DefaultMCPService`, follow [`../../deploy-fiji-local/SKILL.md`](../../deploy-fiji-local/SKILL.md) to stop Fiji, clear stale `fiji-llm*.jar` files, and deploy only the main JAR (or full `-Dscijava.app.directory` install when dependencies changed) into `<tmp-data-dir>/Fiji`.
- Never mutate a user's real Fiji installation unless testing against a disposable copy.

## Proof and skip reporting

- Capture CLI command, exit code, and JSON output for every subcommand check.
- Capture `fiji_app_status`, `tools/list`, `/health`, and PID changes for managed launch, restart, attach, and shutdown checks.
- Report skipped live-network or human-only client checks explicitly with their unmet precondition.

## Features

- [Packaging and provisioning](./packaging-and-provisioning.md) covers automated unit/IT runs, `.mcpb` validation, fresh download and SHA-256 verification, cached reuse, in-place `update`, and local JAR staging.
- [Lifecycle and bridge](./lifecycle-and-bridge.md) covers managed launch, tool and image forwarding, read-only override dialog, `fiji_app_restart`, `fiji_headless_run`, attach isolation, and graceful shutdown with unsaved-work protection.
- [Existing installations and clients](./existing-install-and-clients.md) covers `--fiji-dir`, `--auto-install-plugin`, macOS `Fiji.app` normalization, Java 8 rejection, `status` discovery, `--prefer-existing`, and desktop/IDE client smoke tests.
