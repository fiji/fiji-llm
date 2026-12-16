# Tour 2. API Key Vault and MCP Server Management

Show the two dialogs under **Help > Assistants** for managing cloud credentials and external MCP connections. Target time is 60 seconds.

If `"Fiji Chat..."` is currently open as a modal dialog, dismiss it first with `fiji_ui_dialog_respond("Fiji Chat...", "Cancel")` so `fiji_command_run` is not blocked. When `fiji-presenter` is connected, set `present_caption(step: "Stop 2", text: "Managing cloud API keys and the Fiji MCP server")` and call `present_stage_fiji` after opening each dialog so it stays centered in the left stage.

Call `fiji_command_search(query: "Assistants")` once to get `command_id` values for **Help > Assistants > Manage API Keys...** and **Help > Assistants > Manage Fiji MCP Server...**.

## Stop 2a. Manage API Keys (`Manage_Keys`)

1. Run **Help > Assistants > Manage API Keys...** with `fiji_command_run`.
2. Inspect the returned blocking dialog (never call `set_text` on `JPasswordField`).
   - **If `"Unlock API Key Vault"` opens.** Explain that cloud keys live in a local password-protected KeePass vault (`api-keys.kdbx`) unlocked once per session. Let the presenter type the password, or dismiss via `fiji_ui_dialog_respond("Unlock API Key Vault", "Cancel")` and poll `fiji_command_run_status`.
   - **If `"Manage API Keys..."` opens directly.** Point out that stored keys display masked as `"********"` and local Ollama models need no API key. Close via `fiji_ui_dialog_respond("Manage API Keys...", "Cancel")` and poll `fiji_command_run_status`.

### Pass / Fail (Stop 2a)

- **Pass.** Either `"Unlock API Key Vault"` or `"Manage API Keys..."` opened, the dialog was dismissed cleanly (or unlocked by the presenter and then canceled), `fiji_command_run_status` returned `"success"`, and `fiji_ui_dialogs_read` shows no open key dialog.
- **Fail.** Neither dialog appeared, `fiji_command_run_status` errored, or a modal dialog remains open.
- **Recovery.** Check `fiji_ui_dialogs_read`, cancel or close the lingering dialog, and report the error.

## Stop 2b. Manage Fiji MCP Server (`Manage_MCP`)

1. Run **Help > Assistants > Manage Fiji MCP Server...** with `fiji_command_run` (returns `status: "blocked_by_dialog"`).
2. Read and narrate the live fields: **Server Status** (`Server Running`), **MCP Server URL**, exact **Available tools** count, **Copy** presets, and read-only `FIJI_MCP_PORT` / `FIJI_MCP_LAUNCH_ON_STARTUP` overrides when launched by `fiji-mcp`.
3. Open **Fiji MCP Tools** with async `fiji_ui_control_interact` (never `fiji_ui_dialog_respond`, which blocks on the nested modal dialog).
   - Call `fiji_ui_controls_read(window_title: "Manage Fiji MCP Server...")` to find **View tools...**.
   - Click **View tools...** with `present_point_and_interact` or `fiji_ui_control_interact` (returns `status: "blocked_by_dialog"` and `run_id`).
   - Point out the tool families (`command`, `guide`, `image`, `log`, `macro`, `results`, `rois`, `script`, `system`, `ui`; in `auto` mode, pause `1500 ms` with `present_wait`).
   - Close with `fiji_ui_dialog_close(dialog_title: "Fiji MCP Tools")` (no **Close** button exists) and poll `fiji_ui_control_interact_status` until `"completed"`.
4. Close `"Manage Fiji MCP Server..."` with `fiji_ui_dialog_respond("Manage Fiji MCP Server...", "Cancel")` and poll `fiji_command_run_status` until `"success"`.

### Pass / Fail (Stop 2b)

- **Pass.** `"Manage Fiji MCP Server..."` reported `Server Running` and a positive tool count, `"Fiji MCP Tools"` opened and closed cleanly (`fiji_ui_control_interact_status` returned `"completed"`), `fiji_command_run_status` returned `"success"`, and neither dialog remains open.
- **Fail.** Server is not running, `"Fiji MCP Tools"` fails to open or close, or either async status poll stays blocked or errors.
- **Recovery.** Call `fiji_ui_dialogs_read`, close `"Fiji MCP Tools"` before canceling `"Manage Fiji MCP Server..."`, and report what stayed open.
