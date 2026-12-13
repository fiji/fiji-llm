# Packaging and provisioning

Packaging and provisioning verify that `fiji-mcp` builds a self-contained `.mcpb` bundle without `node_modules/`, downloads and checksum-verifies `Fiji-latest`, installs Fiji AI Connect, reuses cached installations immediately, and updates in place cleanly.

## Sub-features

- `mcpb-build-and-pack` passes offline unit tests, fake-Fiji integration tests, manifest validation, and `.mcpb` archive layout checks.
- `provision-fresh` downloads `fiji-latest-*-jdk.zip`, verifies `.sha256`, extracts `Fiji`, enables `Fiji-chat`, applies staged updates, and writes `.fiji-mcp-provisioned.json`.
- `provision-reuse-and-update` reuses the cached directory in under one second and handles both active and deactivated update-site entries during `update`.
- `provision-local-jar-overlay` stages unreleased local `fiji-llm` JAR changes into a provisioned test `Fiji` directory.

## How to get to it (user POV)

- Install `fiji-mcp.mcpb` in Claude Desktop, or run `npx -y @fiji/fiji-mcp setup` and `npx -y @fiji/fiji-mcp update` in a terminal.

## Driving it with fiji-mcp

Preconditions:

- Node.js 20+ and npm are installed.
- Internet access is available for `provision-fresh` and `provision-reuse-and-update`.
- A fresh empty directory `<tmp-data-dir>` is created outside the proof directory.

Steps:

- **Build, test, and pack (`mcpb-build-and-pack`).** Run inside `fiji-mcp/` without invoking Maven:
  ```bash
  npm install
  npm test
  npm run test:integration
  npm run mcpb:pack
  ```
  Verify `npm test` (offline unit tests) and `npm run test:integration` (loopback fake-Fiji tests) pass, `npm run mcpb:pack` prints `Manifest schema validation passes!`, and `fiji-mcp/fiji-mcp.mcpb` contains `manifest.json`, `server/fiji-mcp.mjs`, `README.md`, `LICENSE`, and `icon.png` with no `node_modules/` directory.
- **Fresh provisioning (`provision-fresh`).** Run:
  ```bash
  node fiji-mcp/dist/fiji-mcp.mjs setup --data-dir "<tmp-data-dir>"
  ```
  Verify the platform-matching `fiji-latest-*-jdk.zip` downloads and passes `.sha256` verification, `Fiji` extracts into `<tmp-data-dir>/Fiji`, the Fiji AI Connect update site (`https://sites.imagej.net/Fiji-chat/`) is enabled and synced, `<tmp-data-dir>/Fiji/jars/` contains `fiji-llm-*.jar`, `<tmp-data-dir>/Fiji/update/` is empty or removed, `<tmp-data-dir>/Fiji/.fiji-mcp-provisioned.json` exists, and stdout prints `"kind": "managed_provisioned"`.
- **Cached reuse (`provision-reuse-and-update`).** Run the exact same `setup` command a second time. Verify it returns `"kind": "managed_reused"` in under one second with no archive download and no updater invocation.
- **In-place update and disabled-site recovery (`provision-reuse-and-update`).** Run:
  ```bash
  node fiji-mcp/dist/fiji-mcp.mjs update --data-dir "<tmp-data-dir>"
  ```
  Verify `fiji-mcp` skips site registration for the active update-site URL, runs `--update update`, exits `0`, returns `"kind": "managed_reused"`, and refreshes `marker.updatedAt`. Next, deactivate the site:
  ```bash
  node fiji-mcp/dist/fiji-mcp.mjs headless --data-dir "<tmp-data-dir>" -- --update deactivate-update-site Fiji-chat
  ```
  Re-run `update` and verify it re-enables the existing entry via `edit-update-site` without adding a duplicate entry to `db.xml.gz`.
- **Optional local Java overlay (`provision-local-jar-overlay`).** Skip if `https://sites.imagej.net/Fiji-chat/` already hosts the build under test. Otherwise follow [`../../deploy-fiji-local/SKILL.md`](../../deploy-fiji-local/SKILL.md) targeting `<tmp-data-dir>/Fiji` so Fiji is stopped first, prior `fiji-llm*.jar` versions are removed from `jars/` and `plugins/`, and only the main artifact (not `-sources.jar` or `-tests.jar`) or full `-Dscijava.app.directory` install is deployed.

## Gotchas

- Fresh provisioning downloads 540 to 675 MB; skip `provision-fresh` explicitly if offline or bandwidth-constrained and run `mcpb-build-and-pack` plus local `--fiji-dir` checks instead.
- Check `unzip -l fiji-mcp/fiji-mcp.mcpb` (or equivalent archive listing) rather than assuming `.mcpb-stage` matches the packed archive.
