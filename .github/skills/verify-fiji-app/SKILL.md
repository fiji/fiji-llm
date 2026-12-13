---
name: verify-fiji-app
description: 'Verify live Fiji application behavior with Fiji AI Connect installed through fiji-mcp tools. Covers Fiji Chat UI, local Ollama models, image and ROI/Results tools, Script Editor, ImageJ macros, commands, guidance, UI inspection, and async execution. Run after changes to Java tools, services, Fiji Chat UI, or guides.'
argument-hint: 'Optional feature file name to verify (for example scripts, fiji-chat-and-ollama, or all)'
user-invocable: true
disable-model-invocation: true
---

# Verify Fiji application

Drive a live Fiji installation with Fiji AI Connect (`fiji-llm`) installed through `fiji-mcp` tools to verify end-user behavior. Read [`features/README.md`](features/README.md) first, then load only the feature files that match the changed subsystem.

## Launch

Choose the launch mode that matches what you are verifying.

1. **Deploy unreleased Java changes (when editing `src/main/java` or `pom.xml`).** Follow [`.github/skills/deploy-fiji-local/SKILL.md`](../deploy-fiji-local/SKILL.md) to stop Fiji first, remove stale `fiji-llm*.jar` versions across `jars/` and `plugins/`, install only the main artifact (or run the full `-Dscijava.app.directory` install when dependencies changed), and verify a single JAR on disk.
2. **Start or connect through `fiji-mcp`.**
   - For read-only or non-destructive checks, connect to the active `fiji-mcp` session attached to a running Fiji.
   - For destructive or event-thread-blocking checks (such as the 40-second EDT stall in [`features/scripts.md`](features/scripts.md)), launch an isolated managed Fiji instance with `--auto-port` so you never disturb the user's open session:
     ```bash
     node fiji-mcp/dist/fiji-mcp.mjs --fiji-dir "<fiji-dir>" --auto-port
     ```
3. **Wait for usability, not only process start.** Confirm `fiji_system_read` returns Java 17+ and Fiji metadata before driving features.

## Doctor

Run these read-only checks before starting any feature recipe or whenever a tool behaves unexpectedly:

1. Call `fiji_app_status` when connected through the `fiji-mcp` supervisor. Record `ownership` (`managed` or `attached`), `port`, `pid`, and `installation_source`.
2. Call `fiji_system_read` and confirm Java 17+, ImageJ 1.x version, JVM memory, and active update sites.
3. Call `fiji_ui_windows_read`, `fiji_image_list`, and `fiji_script_list` to record baseline open windows, images, and Script Editor tabs.

Stop and report a failure if `fiji-mcp` cannot reach Fiji, Java is below 17, or an unexpected modal dialog blocks Fiji (`fiji_ui_dialogs_read`).

## Drive

Apply these driving rules across every feature file:

- **Use `fiji-mcp` tools only.** Never bypass the Script Editor with a direct macro execution path. Run non-`.ijm` code with `fiji_script_run` and `.ijm` macros with `fiji_macro_run`.
- **Drive Fiji Chat through UI tools.** Open `"Fiji Chat..."` with `fiji_command_run`, inspect controls with `fiji_ui_controls_read` and `fiji_ui_menu_read`, and act with `fiji_ui_control_interact`. Do not treat the absence of dedicated MCP attachment tools as a failure.
- **Refresh handles after UI changes.** Re-read `fiji_ui_controls_read` immediately before clicking or editing controls because component paths change when layouts update.
- **Inspect dialogs before acting.** Whenever a tool returns `blocked_by_dialog`, call `fiji_ui_dialogs_read`, respond with `fiji_ui_dialog_respond` using the exact title and button text (or `fiji_ui_dialog_close`), and poll the matching `*_status` tool until terminal.
- **Check cross-cutting tool contracts continuously.** Fail a run when tool names, parameter descriptions, structured `status` / `output` / `warnings` / `errors` fields, `environment_impact` deltas, or conditional `recommended_tools` and `guide_recommendations` mislead the caller even if the underlying operation succeeds.

Load the relevant feature file from [`features/README.md`](features/README.md):

- [`features/fiji-chat-and-ollama.md`](features/fiji-chat-and-ollama.md)
- [`features/images-and-data.md`](features/images-and-data.md)
- [`features/scripts.md`](features/scripts.md)
- [`features/macros.md`](features/macros.md)
- [`features/commands-guidance-system.md`](features/commands-guidance-system.md)
- [`features/ui-inspection-and-control.md`](features/ui-inspection-and-control.md)

## Evidence

Save a short verification summary and any captured artifacts under a per-run temporary directory (for example `/tmp/fiji-verify-<run-id>/` on macOS and Linux, or `%TEMP%\fiji-verify-<run-id>\` on Windows) or report the exact observed tool payloads in your final reply.

Every verified feature requires:

- Both the triggering call and the resulting read-only state confirmation (for example `fiji_image_list`, `fiji_script_read_content`, `fiji_results_read`, or `fiji_ui_controls_read`).
- Visual proof with offscreen `fiji_ui_screenshot` (`window_paint`) when verifying UI layout, overlays, or Fiji Chat rendering.
- Explicit separation of verified sub-features from skipped sub-features, with the unmet precondition stated for every skip.

## Cleanup

Clean up only state created by the verification run, and never delete saved evidence artifacts:

1. Stop any active SciJava log capture with `fiji_log_scijava_stop_capture`.
2. Close the Macro Recorder with `fiji_macro_close_recorder` if opened.
3. Close disposable images, Script Editor tabs, and test frames via `fiji_ui_window_close`, discarding unsaved disposable test buffers when prompted.
4. Clear temporary rows added to the Results Table or ROI Manager.
5. Shut down Fiji with `fiji_app_shutdown` only when `fiji_app_status` reports `"ownership": "managed"` for an instance started specifically for this verification run. Never kill Fiji by process name.

## Human-only checks

Two security and host-environment actions remain manual because `fiji-mcp` intentionally blocks or cannot supply them:

- **API key vault passwords and secrets.** `fiji_ui_control_interact` refuses `JPasswordField` inputs by design. A human must unlock the KeePass vault or enter hosted provider API keys before an agent verifies hosted-model privacy or cloud chat flows.
- **Clean-machine Ollama downloads.** Verifying first-time multi-gigabyte model downloads on a machine without cached Ollama weights requires host disk space, network bandwidth, and user approval.
