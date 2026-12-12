# Existing installations and clients

`fiji-mcp` discovers and validates local Fiji installations without silently mutating them, rejects incompatible Java 8 Fiji Stable copies clearly, normalizes macOS `.app` paths, and integrates with desktop and IDE MCP clients.

## Sub-features

- `existing-opt-in-guard` refuses to mutate an existing `Fiji-latest` lacking `fiji-llm` until `--auto-install-plugin` is passed.
- `existing-macos-and-java8` normalizes macOS inner `Fiji/Fiji.app` paths and rejects Java 8 Fiji Stable installs with a Java 17+ compatibility error.
- `existing-status-and-prefer` reports local installations via `status` (`discoveredInstallations`, `compatible`, `hasFijiLlm`) and honors `--prefer-existing` safely.
- `client-desktop-smoke` verifies real Claude Desktop `.mcpb` and VS Code or Claude Code stdio client integration (human-only UI smoke tests).

## How to get to it (user POV)

- Run `fiji-mcp status`, pass `--fiji-dir` or `--prefer-existing` in CLI or client MCP config, or install `fiji-mcp.mcpb` in Claude Desktop.

## Driving it with fiji-mcp

Preconditions:

- `fiji-mcp/dist/fiji-mcp.mjs` is built (`npm run build` or `npm run mcpb:pack`).
- For mutation checks, work on a disposable copy `<unmodified-fiji-dir>` of `Fiji-latest` without `fiji-llm-*.jar`, never the user's primary Fiji.

Steps:

- **Opt-in mutation guard (`existing-opt-in-guard`).** Run:
  ```bash
  node fiji-mcp/dist/fiji-mcp.mjs setup --fiji-dir "<unmodified-fiji-dir>"
  ```
  Verify the command exits non-zero with an actionable error mentioning `--auto-install-plugin` and leaves `<unmodified-fiji-dir>` untouched. Re-run with `--auto-install-plugin` and confirm it enables the Fiji AI Connect update site, runs Fiji's updater, and succeeds.
- **macOS normalization and Java 8 rejection (`existing-macos-and-java8`).** On macOS, pass the inner `<fiji-dir>/Fiji.app` bundle to `--fiji-dir` and verify it normalizes to the outer `Fiji` root so `jars/` and `config/jaunch/` resolve cleanly. Point `--fiji-dir` at a Java 8 Fiji Stable installation (or a synthetic test directory with `java/*/jdk8` layout) and verify it fails with a clear Java 17+ compatibility error.
- **Discovery and `--prefer-existing` (`existing-status-and-prefer`).** Run:
  ```bash
  node fiji-mcp/dist/fiji-mcp.mjs status --port 19099
  ```
  Verify `discoveredInstallations` lists detected local installs with accurate `compatible` and `hasFijiLlm` flags. Verify `--prefer-existing` wraps a compatible local installation that already has `fiji-llm` without downloading, and falls back to managed provisioning without mutating an existing installation that lacks `fiji-llm` when `--auto-install-plugin` is omitted.
- **Desktop and IDE client smoke tests (`client-desktop-smoke`, human-only).**
  - **Claude Desktop (`.mcpb`).** Double-click `fiji-mcp/fiji-mcp.mcpb`, enable the extension, verify Fiji tools appear in a new conversation, and confirm closing Claude Desktop triggers graceful Fiji shutdown when `fiji-mcp` launched Fiji.
  - **VS Code and Claude Code.** Configure `fiji-mcp` as a stdio server, confirm Fiji tools plus the four supervisor meta-tools appear, and run one interactive tool plus `fiji_headless_run`.

## Gotchas

- Never point `--auto-install-plugin` at a user's personal Fiji installation during testing; copy it into `<tmp-data-dir>` first.
- Automated agents must report `client-desktop-smoke` as skipped (human-only) unless a human runs the host client UI steps.
