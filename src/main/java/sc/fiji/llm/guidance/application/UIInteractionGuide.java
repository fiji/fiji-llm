/*-
 * #%L
 * Fiji software for LLM integration.
 * %%
 * Copyright (C) 2025 - 2026 Fiji developers.
 * %%
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 * 
 * 1. Redistributions of source code must retain the above copyright notice,
 *    this list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 * 
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 * #L%
 */
package sc.fiji.llm.guidance.application;

import org.scijava.plugin.Plugin;

import sc.fiji.llm.guidance.AbstractAgentGuide;
import sc.fiji.llm.guidance.AgentGuide;
import sc.fiji.llm.guidance.AgentGuideMetadata.Authority;

/** Guidance for interacting with the Fiji UI. */
@Plugin(type = AgentGuide.class)
public class UIInteractionGuide extends AbstractAgentGuide {

	public static final String ID = "ui-interaction";

	private static final String CONTENT = """
			# Fiji UI Interaction

			The `fiji_ui_*` tools inspect and, in limited cases, interact with visible Fiji
			windows and dialogs.
			
			Use them to support image analysis workflow development: when application state
			or a blocked workflow is exposed only through the UI. Remember that scripts and
			macros are artifacts that can be saved, edited, shared, and re-run. Clicks in a
			UI are transient.

			## Choosing a UI tool

			- Use `fiji_ui_windows_read` to discover visible windows when the target or its
			  exact title is unknown.
			- Use `fiji_ui_controls_read` to inspect the controls in one identified window.
			  Select the window using its exact title and, when needed, its class name.
			  The snapshot omits controls under non-showing components and buttons without
			  a usable label, accessible name, tooltip, or action command. Paths are positional,
			  so refresh the snapshot after the UI changes.
			- Use `fiji_ui_menu_read` to inspect top-level Swing menus or the immediate
			  entries of an open submenu. Open a submenu with `fiji_ui_control_interact`,
			  poll only if still running, then read that submenu using its returned path.
			- Use `fiji_ui_control_interact` for an explicitly requested click, text entry,
			  checkbox change, or indexed selection. It waits up to 5 seconds for
			  completion, failure, or a new modal dialog. If the response is `running`
			  (with `wait_expired: true`) or `blocked_by_dialog`, handle any reported
			  dialog explicitly and poll `fiji_ui_control_interact_status` with `run_id`
			  until terminal. Use `changes.controls` to see changed paths and their
			  resulting states; a `null` state means that path no longer exists. Refresh
			  control paths after UI changes. Only one UI action may run at a time;
			  control interactions and frame closes share that slot. If a start is
			  rejected, poll the active run using the recommended status tool.
			- Use `fiji_ui_window_close` only when closing a frame is explicitly requested.
			  It requests normal window-manager close handling and waits up to 5 seconds
			  for completion, failure, or a blocking save prompt. Handle any reported save
			  dialog explicitly and poll `fiji_ui_window_close_status` until terminal.
			- Use `fiji_ui_dialogs_read` when a dialog may be blocking an operation or when
			  its message and available buttons must be identified.
			- Use `fiji_ui_dialog_respond` only after reading the dialogs, with the exact
			  title and button; use `fiji_ui_dialog_close` with the exact title when closing
			  without selecting a button. Check post-action state afterward.
			- Use `fiji_ui_screenshot` for offscreen rendering of the whole window when
			  visual context is useful. It does not request focus or include overlapping
			  windows; some native or accelerated components may render incompletely.
			- Use `fiji_ui_screen_capture` only when actual screen pixels are needed.
			  Other windows may occlude the target, and requested focus changes are best
			  effort.
			""".strip();

	public UIInteractionGuide() {
		super(ID, "UI Interaction",
			"Inspect and interact with Fiji windows, controls, dialogs, and blocking user interfaces.",
			AgentGuide.topics(Topic.APPLICATION, Topic.UI, Topic.DIALOGS,
			Topic.INPUT, Topic.ERRORS), Authority.PROJECT_AUTHORED);
	}

	@Override
	public String content() {
		return CONTENT;
	}
}
