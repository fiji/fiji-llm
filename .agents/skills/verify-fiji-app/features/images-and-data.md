# Images and ImageJ data objects

Image and data tools let an agent inspect, activate, render, and read metadata from open Fiji images, the ImageJ Results Table, and the ROI Manager without corrupting pixel data or stalling on lazy stacks.

## Sub-features

- `image-list-activate` lists open images and switches Fiji's active image by `image_id`.
- `image-details-and-indexing` returns dimensions, zero-based `axis_index`, `index_base: 0`, pixel type, and active state without rendering pixels.
- `image-view-and-preview` returns `image/png` MCP blocks, distinguishing metadata-rich `fiji_image_view` from lightweight `fiji_image_preview` and flattened ROI/overlay renders.
- `image-error-handling` returns structured text errors recommending `fiji_image_list` for unknown IDs.
- `image-lazy-and-composite` inspects virtual Zarr/N5 stacks promptly without computing min/max and reports matching multi-channel composite calibration and LUT metadata.
- `data-results-and-rois` reads populated and empty Results Tables, lists ROIs, inspects ROI geometry details, selects ROIs onto the active image, and reports absent ROI Manager cleanly.

## How to get to it (user POV)

- Open sample images through **File > Open Samples**, run measurements via **Analyze > Measure**, and manage selections in **Analyze > Tools > ROI Manager...**.

## Driving it with fiji-mcp

Preconditions:

- Fiji is running and Doctor checks pass.
- At least two visible images are open for the core image checks (for example Blobs and Boats via `fiji_command_search` and `fiji_command_run`).

Steps:

- **List and activate (`image-list-activate`).** Call `fiji_image_list` and record the active image and a second `image_id`. Call `fiji_image_activate` with the second `image_id`. Call `fiji_image_list` again and verify the second image is now active.
- **Details and zero-based indexing (`image-details-and-indexing`).** Call `fiji_image_details` for the active `image_id`. Verify title, active state, pixel type, dimension `axis_index` values, and `index_base: 0`, and confirm no image pixels are rendered.
- **View, preview, and flattened overlays (`image-view-and-preview`).** Call `fiji_image_view` for the same `image_id` and confirm the response includes both a text render-metadata block and a non-empty `image/png` block. Call `fiji_image_preview` and confirm it returns an `image/png` block without a render-metadata block. Add a visible ROI or overlay to the image, call `fiji_image_view` again, and confirm metadata reports `render_mode: "flattened"` with `roi_included` or `overlay_included` as applicable.
- **Unknown ID error (`image-error-handling`).** Call `fiji_image_details` or `fiji_image_view` with a nonexistent `image_id` both when images are open and when none are open. Confirm a text error names the requested ID and recommends `fiji_image_list` instead of returning an image block or server crash.
- **Virtual stack safety (`image-lazy-and-composite`).** Open a large lazily loaded image whose third axis is channels (for example a remote Zarr array via **File > Import > HDF5/N5/Zarr/OME-NGFF** with **Virtual** checked). Call `fiji_image_list`, `fiji_image_details`, and `fiji_image_view`. With another image active, call `fiji_image_activate` on the virtual image and run a short script with `fiji_script_run`. Verify every call returns within a few seconds and Fiji's status bar does not display `"computing min/max"`.
- **Composite metadata parity (`image-lazy-and-composite`).** Open a multi-channel composite image with distinct channel labels, LUTs, display ranges, and non-unit spatial calibration. Call both `fiji_image_details` and `fiji_image_view` for its `image_id`. Confirm both match on `dimensions`, `index_base` (`0`), `plane_position`, `channel_index`, `channel_count`, `is_composite`, `display_mode`, `channels` (zero-based `channel_index`, label, active state, display range, LUT color), and `spatial_calibration` (pixel sizes and units).
- **Results Table (`data-results-and-rois`).** Create at least one measurement row, call `fiji_results_read`, and confirm `row_count`, `column_count`, `columns`, and `rows` match the visible Results Table. Clear the Results Table, call `fiji_results_read`, and confirm it returns `{}`.
- **ROI Manager (`data-results-and-rois`).** Open the ROI Manager, add at least two named ROIs, and call `fiji_rois_read`. Confirm `present: true`, `count`, and each ROI's `roi_index`, `name`, `selected`, `type`, and `bounds` (`x`, `y`, `width`, `height`). Call `fiji_rois_read_details` with a valid index to verify `shape`, `bounds`, and `coordinates`, and with an invalid index to verify a clear error. Call `fiji_rois_select` with a valid zero-based index and confirm `roi_index`, `selected`, `applied_to_active_image`, and ROI restoration on the active image. Close the ROI Manager, call `fiji_rois_read`, and confirm `present: false` with no empty `count` or `rois` fields.

## Gotchas

- Skip the remote Zarr check explicitly if no network or Zarr fixture is available; do not mark it passed using a tiny in-memory image.
- Close sample images and clear temporary Results rows and ROI Manager entries during cleanup.
