# Tour 1. Fiji AI Connect update site

Show how users opt into Fiji AI Connect through Fiji's standard update site mechanism without modifying base Fiji. Target time is 45 seconds.

## Online procedure

1. Search for the updater command because `ij.ImageJ` uses an AWT `MenuBar` that `fiji_ui_menu_read` does not inspect.
   - Call `fiji_command_search` with `query: "Update"`.
   - Call `fiji_command_run` with the `command_id` for **Help > Update...**.
2. If `fiji_command_run` returns `status: "blocked_by_dialog"`, handle the modal dialog before continuing.
   - Local development builds open a modal **Warning** dialog ("There are locally modified files!"), and up-to-date installs may open an informational dialog.
   - Read the dialog, click **OK** with `fiji_ui_dialog_respond`, and poll `fiji_command_run_status` until `status` is `"success"`.
3. Open **Manage Update Sites**.
   - Call `fiji_ui_controls_read` with `window_title: "ImageJ Updater"`.
   - Click **Manage Update Sites** with `fiji_ui_control_interact`.
4. Filter the update site table before reading it because `AWTDialogUtils` caps table reads at 100 rows. Do not toggle the column 0 checkbox because autonomous update-site mutation is intentionally blocked.
   - Call `fiji_ui_controls_read` with `window_title: "Manage Update Sites"`.
   - Set the **Search** text field to `"Fiji AI Connect"` with `fiji_ui_control_interact` (`action: "set_text"`).
   - Read the filtered row (`Fiji AI Connect (Preview)` at `https://sites.imagej.net/Fiji-chat/`). If the install uses the legacy site name `"Fiji-chat"`, search `"Fiji-chat"` instead.
5. Pause 1 to 2 seconds while explaining that one update site installs both Fiji Chat and Fiji MCP, then close both windows.
   - Call `fiji_ui_dialog_close` with `dialog_title: "Manage Update Sites"`.
   - Call `fiji_ui_window_close` with `window_title: "ImageJ Updater"`.

## Offline fallback

If Wi-Fi is down or `ImageJUpdater` cannot reach `sites.imagej.net`, read the local update-site cache instead.

1. Dismiss any network warning dialog and close **ImageJ Updater** if open.
2. Call `fiji_system_list_update_sites` with `name_filter: "Fiji"` to read active update sites from local `db.xml.gz`.
3. Point out the returned `Fiji-Latest` and `https://sites.imagej.net/Fiji-chat/` entries and explain that Fiji AI Connect ships as an opt-in update site today.
