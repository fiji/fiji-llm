# Fiji Chat and local Ollama

Fiji Chat embeds a Swing assistant window inside Fiji with context attachments, image privacy controls, persisted conversation naming, an interactive component guide, expandable tool activity logs, and lazy local Ollama model startup.

## Sub-features

- `chat-attachments` attaches an open script (with selection), a plain image, and an annotated image with ROI or overlay from Fiji Chat's attachment menu.
- `chat-image-privacy` blocks pixel-producing tools and image pixel payloads for hosted models when pixel sharing is locked, while preserving metadata tools and local model vision.
- `chat-conversation-naming` starts unnamed conversations with UUID display labels, triggers `fiji_conversation_name` once, updates the selector live, persists across reload, and rejects a second rename.
- `chat-inspect-and-activity` routes clicks through the Interactive Guide glass pane without firing underlying actions and expands or collapses `ActivityLog` tool traces.
- `chat-auto-scroll` keeps the outer Fiji Chat scroll pane pinned to the bottom when `ActivityLog` expands during live thinking or tool activity on an overflowing conversation, while pausing auto-scroll if the user scrolls up.
- `chat-ollama-lazy-start` starts `ollama serve` lazily when selecting a local Ollama provider, shows the model preparation bubble, completes local inference, and leaves external Ollama running or stops Fiji-started Ollama on quit.

## How to get to it (user POV)

- Open **Help > Assistants > Fiji Chat...** in Fiji to select a provider and model, then launch the `"Fiji Chat"` window.
- Use the attachment menu button, image privacy lock control, conversation selector, and Inspect Mode toolbar toggle inside `"Fiji Chat"`.

## Driving it with fiji-mcp

Preconditions:

- Fiji is running with Fiji AI Connect installed and Doctor checks pass.
- For `chat-image-privacy` with a hosted provider, a human has already unlocked the API key vault and configured a hosted provider key.
- For `chat-ollama-lazy-start`, Ollama is installed on the host machine with at least one small local model available (or `Gemma4 S (12B)` pulled).

Steps:

- **Open Fiji Chat.** Find `"Fiji Chat..."` with `fiji_command_search` and launch it with `fiji_command_run`. When the `"Fiji Chat..."` selector dialog opens, inspect it with `fiji_ui_controls_read`, select the target provider and model with `fiji_ui_control_interact`, and click **OK** with `fiji_ui_dialog_respond`. Confirm `"Fiji Chat"` appears in `fiji_ui_windows_read`.
- **Context attachments (`chat-attachments`).** Prepare an open Script Editor tab (selecting a line range when available), a visible image without overlays, and a visible image with an ROI or overlay. Inside `"Fiji Chat"`, inspect the attachment controls with `fiji_ui_controls_read` and `fiji_ui_menu_read`, attach one item from each category, and send:
  ```text
  Do you see any recommended tools/guides with this message?
  Please describe the attached item.
  ```
  Verify the assistant identifies the attached code, plain image, and ROI or overlay annotation.
- **Image privacy mode (`chat-image-privacy`).** With a hosted model active in `"Fiji Chat"`, verify the image privacy control indicates AI can view images when enabled. Toggle the privacy lock off using `fiji_ui_control_interact`, confirm the control states images stay local, attach an image, and verify only image metadata (no pixels) is sent. Ask the hosted model to call `fiji_image_view`, `fiji_image_preview`, `fiji_ui_screenshot`, and `fiji_ui_screen_capture`; confirm every pixel-producing tool returns the privacy error while `fiji_image_list` and `fiji_image_details` still succeed. Re-enable image access and confirm image and screenshot tools succeed again. Optionally switch to a local Ollama model and verify vision and screenshots remain available regardless of the hosted-model privacy setting.
- **Conversation naming (`chat-conversation-naming`).** Start a new conversation in `"Fiji Chat"` and verify its initial selector label is a stable UUID. Send a message and confirm the assistant calls `fiji_conversation_name` once (prompted by `conversation_stats: unnamed` and `required_tool_calls`), updates the selector live to a timestamped name without reopening the conversation, and preserves the name after reopening `"Fiji Chat"`. Verify later turns report `conversation_stats: named` without repeating the naming call, and confirm a second naming attempt returns an error.
- **Inspect mode and `ActivityLog` (`chat-inspect-and-activity`).** Call `fiji_ui_controls_read` on `"Fiji Chat"`. Click the Inspect Mode toggle (`"Inspect chat components"`) with `fiji_ui_control_interact` and confirm its blank-titled callout dialog opens (`fiji_ui_dialogs_read`). Click a highlighted toolbar button (such as `"Explain chat components"` or `"Get help on the Image.sc forum"`) while Inspect Mode is active; verify the callout updates to explain that button without triggering its normal action. Click `"Exit inspect mode"` and confirm the callout closes. After an assistant reply that runs at least one tool, verify the collapsed `ActivityLog` header reports role `"button"`, click it to confirm tool details expand, and click it again to collapse. Capture offscreen visual proof with `fiji_ui_screenshot`.
- **Thinking auto-scroll (`chat-auto-scroll`).** In a `"Fiji Chat"` conversation that already overflows vertically (after two or more turns, or by loading a multi-turn conversation), send a prompt to a thinking-capable model (such as `Gemma4 S (12B)`). While `▾ Thoughts` is expanded and before response text arrives, inspect bounds with `fiji_ui_controls_read` and capture offscreen visual proof with `fiji_ui_screenshot`. Confirm the expanded thinking box and `ThinkingIndicator` remain inside the chat viewport with the outer vertical scrollbar pinned to the bottom.
- **Lazy local Ollama lifecycle (`chat-ollama-lazy-start`).** Confirm starting Fiji without selecting an Ollama provider does not spawn `ollama serve`. Open `"Fiji Chat..."` and switch the provider dropdown to `Gemma4 (Ollama)` (or `Ollama`). Confirm `ollama serve` starts lazily, installed models appear in the model dropdown, starting the chat shows the preparation bubble without layout jitter, and a simple prompt (such as listing open images or counting Blobs) completes with real tool execution.

## Gotchas

- Fiji Chat attachment buttons are in-process Swing UI controls, not standalone MCP tools. Drive them with `fiji_ui_controls_read` and `fiji_ui_control_interact`.
- Never attempt `set_text` on `JPasswordField` inputs in the API key vault dialog. Ask the user to unlock the vault manually before hosted-provider checks.
- On systems without a hosted API key configured, mark hosted-model `chat-image-privacy` checks as skipped with the exact unmet precondition rather than claiming they passed.
