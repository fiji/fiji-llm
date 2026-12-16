# Fiji application verification map

This directory is the maintained feature map for verifying live Fiji AI Connect behavior over `fiji-mcp`. Read this index before running a feature file, then execute only the files that cover your change.

## Baseline preconditions

- Fiji runs with Fiji AI Connect (`fiji-llm`) installed and the MCP server reachable through `fiji-mcp`.
- Doctor checks (`fiji_app_status` when available, `fiji_system_read`, `fiji_ui_windows_read`, `fiji_image_list`, `fiji_script_list`) succeed with no unexpected modal dialog blocking Fiji.
- Clear or record existing ImageJ Log, SciJava log, Results Table, and ROI Manager state before diagnostic checks so new output is distinguishable from prior output.
- Use a disposable isolated Fiji session (`--auto-port`) for tests that intentionally block Fiji's event dispatch thread or close all windows.

## Driving conventions

- Use exact tool names, exact window titles (including `""` for blank-titled dialogs), and exact button labels returned by read tools.
- Run non-`.ijm` code with `fiji_script_run` and `.ijm` macros with `fiji_macro_run`.
- Verify `environment_impact` and its nested `changes` object whenever a command, script, or macro opens, modifies, or closes images or updates Results Table metadata.
- Verify `status: "finished_with_warnings"` keeps non-fatal diagnostics in `warnings` rather than `errors`, and `status: "finished_with_errors"` reports actionable failures.
- Verify `recommended_tool`, `recommended_tools`, and `guide_recommendations` reference real tools or guides when follow-up is needed, and are omitted when no follow-up is needed.
- Restore workspace state during cleanup without deleting proof artifacts.

## Proof and skip reporting

- Record the feature ID, exact tool calls, and read-only verification outputs for every checked behavior.
- Use `fiji_ui_screenshot` (`window_paint`) for offscreen visual proof; use `fiji_ui_screen_capture` (`screen_pixels`) only when specifically testing screen-pixel capture.
- Report any skipped sub-feature with its exact unmet precondition (for example, no hosted API key unlocked or no remote Zarr fixture configured). Never mark a skipped check as passed.

## Features

- [Fiji Chat and local Ollama](./fiji-chat-and-ollama.md) covers chat attachments, image privacy mode, conversation naming, inspect mode, `ActivityLog`, thinking auto-scroll, and lazy local Ollama startup.
- [Images and ImageJ data objects](./images-and-data.md) covers image listing, activation, details, view/preview rendering, overlays, virtual stacks, composite metadata, Results Table, and ROI Manager.
- [Scripts](./scripts.md) covers Script Editor CRUD, languages, line reads, logs, execution diagnostics, virtual-stack safety, wait expiry, and EDT-blocked startup wait expiry.
- [ImageJ macros](./macros.md) covers macro function discovery, recorder mode switching and transfer, `.ijm` execution, dialogs, error diagnostics, and timeouts.
- [Commands, guidance, and system info](./commands-guidance-system.md) covers command search and execution, `environment_impact`, `fiji_guide_list` / `fiji_guide_read`, `fiji_system_read`, and update-site filtering.
- [UI inspection and control](./ui-inspection-and-control.md) covers windows, controls, menus, offscreen vs. screen capture, frame closing, widget interaction, collection widgets, and async slot exclusivity.
