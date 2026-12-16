# Tour 1. Fiji AI Connect update site

Show how users opt into Fiji AI Connect through Fiji's Updater without modifying base Fiji. Target time is 45 seconds.

## Online procedure

When `fiji-presenter` is connected, set `present_caption(step: "Stop 1", text: "Installing Fiji AI Connect from the ImageJ Updater")`, call `present_stage_fiji` after opening **ImageJ Updater** and **Manage Update Sites**, and use `present_point_and_interact` on button centers so glide, arrival ring, and click run in one turn. Narrate 1 to 2 short sentences before each click.

1. If `"Fiji Chat..."` is currently open as a modal dialog, dismiss it first with `fiji_ui_dialog_respond("Fiji Chat...", "Cancel")` so `fiji_command_run` is not blocked.
2. Launch **Help > Update...** via command search because `ij.ImageJ` uses an AWT `MenuBar` that `fiji_ui_menu_read` does not inspect.
   - Call `fiji_command_search(query: "Update")` and `fiji_command_run` for **Help > Update...**.
3. If `fiji_command_run` returns `status: "blocked_by_dialog"` (for example, a `"Warning"` about locally modified files or an up-to-date notice), read the dialog, click **OK** with `fiji_ui_dialog_respond`, and poll `fiji_command_run_status` until `status` is `"success"`.
4. Open **Manage Update Sites**.
   - Call `fiji_ui_controls_read(window_title: "ImageJ Updater")` and click **Manage Update Sites** with `fiji_ui_control_interact`.
5. Filter before reading because `AWTDialogUtils` caps table reads at 100 rows. Never toggle column 0 checkboxes.
   - Call `fiji_ui_controls_read(window_title: "Manage Update Sites")`.
   - Set **Search** to `"Fiji AI Connect"` via `fiji_ui_control_interact(action: "set_text")`.
   - Read the filtered row (`Fiji AI Connect (Preview)` at `https://sites.imagej.net/Fiji-chat/`). If absent, search `"Fiji-chat"` for the legacy site name.
6. Note that one update site installs both Fiji Chat and Fiji MCP (in `auto` mode, pause `1500 ms` with `present_wait`), then close both windows.
   - Call `fiji_ui_dialog_close(dialog_title: "Manage Update Sites")`.
   - Call `fiji_ui_window_close(window_title: "ImageJ Updater")`.

## Offline fallback

If Wi-Fi is down or `ImageJUpdater` cannot reach `sites.imagej.net`, dismiss any network dialog, close **ImageJ Updater**, and call `fiji_system_list_update_sites(name_filter: "Fiji")` to read active sites from local `db.xml.gz`.

## Pass / Fail

- **Pass.** Either the filtered **Manage Update Sites** table shows `Fiji AI Connect (Preview)` (or `Fiji-chat`) at `https://sites.imagej.net/Fiji-chat/`, or `fiji_system_list_update_sites` returns it in the offline fallback, and `fiji_ui_windows_read` confirms both **Manage Update Sites** and **ImageJ Updater** are closed afterward.
- **Fail.** The updater stays blocked by an unhandled dialog, neither path finds `https://sites.imagej.net/Fiji-chat/`, or updater windows remain open.
- **Recovery.** On network errors, switch once to the offline fallback. Otherwise inspect `fiji_ui_dialogs_read`, close lingering updater windows, and report what failed.
