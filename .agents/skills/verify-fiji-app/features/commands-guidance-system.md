# Commands, guidance, and system info

Command tools discover and invoke Fiji menu commands with structured `environment_impact` diffs, guidance tools expose built-in `AgentGuide` documentation, and system tools report live JVM, ImageJ, and update-site state.

## Sub-features

- `command-search-and-run` distinguishes runnable menu commands (with `command_id`, `name`, `menu_path`) from non-menu modules (omitting `command_id`), runs valid commands, and rejects blank or unknown IDs with a `fiji_command_search` recommendation.
- `command-environment-impact` captures opened, modified, and closed images, in-place `pixel_changes: "changed"` vs. lazy `"inconclusive"`, Results Table changes, and ImageJ/SciJava log deltas.
- `command-dialog-pause` pauses on interactive commands such as `File > New > Image...`, supports status polling without acting, and completes with final impact after dialog response.
- `guidance-list-read-and-refs` lists guide metadata, reads full guide content, rejects unknown IDs cleanly, and keeps all tool-emitted `recommended_tool` / `recommended_tools` / `guide_recommendations` valid and conditional.
- `system-info-and-sites` returns versions, JVM memory in bytes, OS info, active update sites, and filtered inactive update-site lookup.

## How to get to it (user POV)

- Search and launch commands from Fiji's **Search Bar** (`L`) or menus, and inspect system/update sites via **Help > About ImageJ...** and **Help > Update...**.

## Driving it with fiji-mcp

Preconditions:

- Fiji is running and Doctor checks pass.

Steps:

- **Guidance list and read (`guidance-list-read-and-refs`).** Call `fiji_guide_list` and verify every entry includes ID, title, summary, topics when available, and authority. Call `fiji_guide_read` with a returned guide ID and verify matching metadata and content. Call `fiji_guide_read` with an unknown guide ID and confirm an error recommending `fiji_guide_list`. Throughout every verification run, confirm every `recommended_tool`, `recommended_tools`, and `guide_recommendations` entry observed in tool results names a real tool or guide and is omitted when no follow-up is needed.
- **System info and update sites (`system-info-and-sites`).** Call `fiji_system_read` and verify ImageJ 1.x version, application version, Java version, JVM memory values in bytes, OS name/version/architecture, and `active_update_sites` (names and URLs). Call `fiji_system_list_update_sites` with no arguments and confirm `active_only: true`, `total_update_sites`, and only active entries (`active`, `name`, `url`). Call it again with `active_only: false` and a case-insensitive `name_filter` (for a known inactive site) and confirm `active_only: false`, `name_filter`, and only matching entries are returned without dumping the full catalog.
- **Command search and execution (`command-search-and-run`).** Call `fiji_command_search` for a known command, verifying runnable results include `command_id`, `name`, and `menu_path` while non-menu modules omit `command_id`. Call `fiji_command_run` with a valid `command_id` and confirm `status: "success"`, `executed_command` (`command_id`, `name`, `menu_path`), and optional changes-only `environment_impact`. Call `fiji_command_run` with a blank and an unknown `command_id` and confirm an error recommending `fiji_command_search`.
- **Environment impact diffs (`command-environment-impact`).** Run a command that opens an image (confirm `changes.images_opened` and active-image metadata). Run an in-place pixel edit such as `Edit > Invert` (confirm `changes.images_changed`, `changes.pixel_changes: "changed"`, and `pixel_hash_status` values; for large or lazy images confirm `"inconclusive"`). Run a measurement command (confirm `changes.results_table` row and heading metadata). Run a command that closes an image (confirm `changes.images_closed`). Run a command emitting ImageJ or SciJava log output and confirm the matching log delta in `environment_impact`.
- **Interactive dialog command (`command-dialog-pause`).** Search for `File > New > Image...` with `fiji_command_search` and invoke its `command_id` with `fiji_command_run`. Confirm `status: "blocked_by_dialog"`, a `run_id`, the New Image dialog details, and recommendations for `fiji_ui_dialog_respond` or `fiji_ui_dialog_close`. Call `fiji_command_run_status` without interacting and confirm it remains `blocked_by_dialog`. Respond using `fiji_ui_dialog_respond` with the exact observed title and button, poll `fiji_command_run_status` until terminal, and confirm the created image appears in `environment_impact`.

## Gotchas

- `fiji_command_run` omits empty `environment_impact` fields intentionally; assert presence only for state that actually changed.
- Close any images created by `File > New > Image...` during cleanup.
