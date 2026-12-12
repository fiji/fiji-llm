# Tour 2. API Key Vault and MCP Server Management

Show the two administrative dialogs under **Help > Assistants** for managing cloud credentials and external MCP connections. Target time is 60 seconds.

Call `fiji_command_search` with `query: "Assistants"` once to find the `command_id` values for **Help > Assistants > Manage API Keys...** and **Help > Assistants > Manage Fiji MCP Server...**.

## Stop 2a. Manage API Keys (`Manage_Keys`)

Never call `set_text` on `JPasswordField` inputs because `AWTDialogUtils` redacts and blocks password fields by design.

1. Run **Help > Assistants > Manage API Keys...** with `fiji_command_run`.
2. Check the returned blocking dialog.
   - **If `"Unlock API Key Vault"` opens.** Explain that cloud API keys stay in a local password-protected KeePass vault (`api-keys.kdbx`) unlocked once per session. Let the presenter type the password, or click **Cancel** with `fiji_ui_dialog_respond("Unlock API Key Vault", "Cancel")` and poll `fiji_command_run_status`.
   - **If `"Manage API Keys..."` opens directly.** Point out that stored keys display masked as `"********"`, and local Ollama models require no API keys. Close the dialog with `fiji_ui_dialog_respond("Manage API Keys...", "Cancel")` and poll `fiji_command_run_status`.

## Stop 2b. Manage Fiji MCP Server (`Manage_MCP`)

1. Run **Help > Assistants > Manage Fiji MCP Server...** with `fiji_command_run`. The tool returns `status: "blocked_by_dialog"` with modal dialog `"Manage Fiji MCP Server..."`.
2. Narrate the live server fields from the dialog snapshot.
   - **Server Status** (`Server Running`).
   - **MCP Server URL** (`http://localhost:9090/mcp`).
   - **Available tools** (state the exact tool count shown in the dialog).
   - **Copy** presets (`Server URL`, `VS Code Config`, `Claude Code Command`).
   - Read-only launch overrides (`FIJI_MCP_PORT` and `FIJI_MCP_LAUNCH_ON_STARTUP`) when Fiji was launched by `fiji-mcp`.
3. Show the **Fiji MCP Tools** catalog. Always click **View tools...** with async `fiji_ui_control_interact`, never `fiji_ui_dialog_respond`. Clicking **View tools...** opens modal `"Fiji MCP Tools"`, which blocks synchronous `fiji_ui_dialog_respond` on the Swing Event Dispatch Thread.
   - Call `fiji_ui_controls_read(window_title: "Manage Fiji MCP Server...")` to get the `component_path` for **View tools...**.
   - Click **View tools...** with `fiji_ui_control_interact`. It returns `status: "blocked_by_dialog"` and a `run_id`.
   - Pause 1 to 2 seconds so visitors can see the tool families (`command`, `guide`, `image`, `log`, `macro`, `results`, `rois`, `script`, `system`, `ui`).
   - Dismiss `"Fiji MCP Tools"` with `fiji_ui_dialog_close(dialog_title: "Fiji MCP Tools")`, because the dialog has no **Close** button.
   - Poll `fiji_ui_control_interact_status` with the returned `run_id` until `status` is `"completed"`.
4. Close `"Manage Fiji MCP Server..."`.
   - Call `fiji_ui_dialog_respond(dialog_title: "Manage Fiji MCP Server...", button_text: "Cancel")`.
   - Poll `fiji_command_run_status` with the command `run_id` until `status` is `"success"`.
