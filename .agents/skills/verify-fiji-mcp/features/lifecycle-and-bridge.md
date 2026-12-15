# Lifecycle and bridge

The `fiji-mcp` bridge launches or attaches to Fiji, forwards live Fiji tools and multimodal PNG image blocks, exposes supervisor meta-tools (`fiji_app_status`, `fiji_app_restart`, `fiji_app_shutdown`, `fiji_headless_run`), enforces attach isolation, and protects unsaved work on quit.

## Sub-features

- `bridge-managed-launch` starts Fiji on an isolated port without mutating saved `Manage_MCP` preferences and forwards Fiji tools, supervisor meta-tools, and PNG image blocks.
- `bridge-restart-and-rebind` restarts Fiji gracefully via `File > Quit`, reconnects the upstream session transparently, and supports restarting onto a new explicit port or `auto_port: true`.
- `bridge-headless-run` executes a script in a headless child Fiji with `FIJI_MCP_LAUNCH_ON_STARTUP=false` while leaving the interactive Fiji process untouched.
- `bridge-attach-isolation` attaches a second client without launching another Fiji, forbids `fiji_app_shutdown` and `fiji_app_restart`, and leaves Fiji running when the second client disconnects.
- `bridge-graceful-shutdown` quits a clean managed Fiji on shutdown and reports `"status": "still_running"` without force-killing when a user cancels a save prompt on an unsaved image.

## How to get to it (user POV)

- Configure `fiji-mcp` in an MCP client, invoke Fiji tools and supervisor meta-tools from chat, or inspect **Help > Assistants > Manage Fiji MCP Server...** inside the launched Fiji window.

## Driving it with fiji-mcp

Preconditions:

- `<tmp-data-dir>` contains a provisioned `Fiji` (or use `--fiji-dir "<compatible-fiji-dir>"`).
- Test ports `19091` and `19092` are unused.

Steps:

- **Managed launch and tool forwarding (`bridge-managed-launch`).** Start `fiji-mcp` from an MCP client or stdio harness:
  ```text
  node fiji-mcp/dist/fiji-mcp.mjs --data-dir "<tmp-data-dir>" --port 19091
  ```
  Verify Fiji launches with MCP on `http://127.0.0.1:19091/mcp` without altering saved `Manage_MCP` preferences. Confirm `tools/list` returns both live `AiToolPlugin` tools and the four supervisor meta-tools (`fiji_app_status`, `fiji_app_restart`, `fiji_app_shutdown`, `fiji_headless_run`). Call `fiji_app_status` and confirm `"ownership": "managed"`, `"can_manage_lifecycle": true`, `"managed_shutdown_enabled": true`, `"installation_source": "managed_reused"`, and a positive `pid`. Call `fiji_system_read` to confirm live JVM and update-site details. Open a sample image and call `fiji_image_preview` to confirm the PNG image block arrives intact. Open **Help > Assistants > Manage Fiji MCP Server...** in the launched Fiji and confirm **Port Configuration** and **Launch MCP on Startup** display as read-only with their `FIJI_MCP_*` override source and untouched saved preferences.
- **Restart and port rebind (`bridge-restart-and-rebind`).** Call `fiji_app_restart` with `{}` and verify the first Fiji exits cleanly via `File > Quit`, a new Fiji starts with a different `pid`, and an immediate follow-up `fiji_system_read` succeeds on the same MCP client without reconnecting. Call `fiji_app_restart` with `{ "port": 19092 }` and then `{ "auto_port": true }`, confirming each reports the updated `port` and `mcp_url` and supports immediate follow-up tool calls.
- **Headless execution (`bridge-headless-run`).** Write a small Groovy or Python script (for example `println("HEADLESS_OK:" + (21 * 2))`) and call `fiji_headless_run` with `script_path`. Verify `"status": "success"`, `"exit_code": 0`, and `"stdout"` containing `HEADLESS_OK:42`. Confirm the interactive Fiji keeps the same `pid` and MCP session, and the headless child runs with `FIJI_MCP_LAUNCH_ON_STARTUP=false`.
- **Attach isolation (`bridge-attach-isolation`).** While Fiji runs on port `19091`, connect a second MCP client running `node fiji-mcp/dist/fiji-mcp.mjs --data-dir "<tmp-data-dir>" --port 19091`. Verify it attaches immediately without starting another Fiji, `fiji_app_status` reports `"ownership": "attached"`, `"can_manage_lifecycle": false`, and the same `pid`, `fiji_app_shutdown` and `fiji_app_restart` return `isError: true` leaving Fiji running, and disconnecting the second client leaves `GET http://127.0.0.1:19091/health` returning HTTP `200`.
- **Graceful shutdown and unsaved-work protection (`bridge-graceful-shutdown`).** First, with no unsaved images open, call `fiji_app_shutdown` (or disconnect the owning client) and verify Fiji exits cleanly via `File > Quit` and `http://127.0.0.1:19091/health` stops responding. Next, restart Fiji, create and modify an unsaved image (for example `File > New > Image...` and `Edit > Invert`), call `fiji_app_shutdown`, and click **Cancel** on Fiji's save prompt (via `fiji_ui_dialog_respond` or UI click). Verify Fiji stays open with the image intact and `fiji_app_shutdown` reports `"status": "still_running"` with an actionable message about open dialogs or unsaved changes.

## Gotchas

- Never run `bridge-graceful-shutdown` against a user's attached Fiji session; verify `"ownership": "managed"` first.
- After the unsaved-work cancel check, discard the disposable modified image before calling `fiji_app_shutdown` for cleanup.
