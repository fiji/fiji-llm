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

package sc.fiji.llm.script;

import java.io.File;
import java.util.List;
import java.util.StringJoiner;

import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;

import org.scijava.command.CommandService;
import org.scijava.plugin.Parameter;
import org.scijava.plugin.Plugin;
import org.scijava.script.ScriptLanguage;
import org.scijava.script.ScriptService;
import org.scijava.ui.swing.script.EditorPane;
import org.scijava.ui.swing.script.ScriptEditor;
import org.scijava.ui.swing.script.TextEditor;
import org.scijava.ui.swing.script.TextEditorTab;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import sc.fiji.llm.execution.AsyncRunRegistry;
import sc.fiji.llm.guidance.workflows.ScriptingGuide;
import sc.fiji.llm.log.TextLogs;
import sc.fiji.llm.tools.AbstractAiToolPlugin;
import sc.fiji.llm.tools.AiToolPlugin;
import sc.fiji.llm.tools.ToolScope;
import sc.fiji.llm.ui.TextEditorUtils;

/**
 * AI tool collection that allows the LLM to interact with the Fiji script editor.
 * Provides capabilities to open the editor and create/update scripts.
 */
@Plugin(type = AiToolPlugin.class)
public class ScriptEditorToolPlugin extends AbstractAiToolPlugin {

	private static final String IS_ACTIVE_KEY = "is_active";
	private static final String ERROR_KEY = "errors";
	private static final String OUTPUT_KEY = "output";

	@Parameter
	private CommandService commandService;

	@Parameter
	private ScriptService scriptService;

	@Parameter
	private ScriptExecutionService scriptExecutionService;

	@Override
	public String getName() {
		return "Script Editor Tools";
	}

	public ScriptEditorToolPlugin() {
		super(ScriptEditorToolPlugin.class);
	}

	@Override
	public String getToolScope() {
		return ToolScope.SCRIPT;
	}

	@Tool(value = { "Open a script editor UI with an active blank script, if no editor is currently open; no-op if an editor is open" }, name = "fiji_script_open_editor")
	public String startEditor() {
		try {
			TextEditor textEditor = TextEditorUtils.getMostRecentVisibleEditor();

			if (textEditor == null) {
				textEditor = launchEditor();
				if (textEditor == null) {
					return jsonError("Failed to run fiji_script_open_editor");
				}
			}

			// Get the editor and default tab indices
			int editorIndex = TextEditor.instances.indexOf(textEditor);
			int tabIndex = 0; // Default to the first tab 0

			// Return indication of active tab
			return activeScriptString(editorIndex, tabIndex);
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_open_editor: " + e.getMessage());
		}
	}

	/** Launches the Script Editor on the EDT and waits until a visible window appears. */
	private TextEditor launchEditor() throws Exception {
		if (SwingUtilities.isEventDispatchThread()) {
			commandService.run(ScriptEditor.class, true);
		}
		else {
			SwingUtilities.invokeAndWait(() -> commandService.run(
				ScriptEditor.class, true));
		}

		// Poll for up to 5 seconds for editor to become available
		final long startTime = System.currentTimeMillis();
		final long timeoutMs = 5000;
		while (System.currentTimeMillis() - startTime < timeoutMs) {
			final TextEditor textEditor = TextEditorUtils
				.getMostRecentVisibleEditor();
			if (textEditor != null) {
				return textEditor;
			}
			Thread.sleep(100);
		}
		return null;
	}

	@Tool(value = { "Select a script as active. Tools operating on an unspecified script use the active script." }, name = "fiji_script_activate")
	public String setActiveScript(@P(name = "script_id", value = "Script ID from fiji_script_list") final String scriptId)
	{
		try {
			// Validate input
			if (scriptId == null || scriptId.trim().isEmpty()) {
				return jsonError("script_id cannot be null or empty");
			}

			// Parse the id string
			final ScriptID scriptID = parseID(scriptId);
			if (scriptID == null) {
				return jsonError("Invalid script_id format. Expected e.g., 0:1");
			}

			// Validate editor index
			if (scriptID.editorIndex < 0 ||
				scriptID.editorIndex >= TextEditor.instances.size())
			{
				return jsonError("Invalid script_id. No editor found at index: " + scriptID.editorIndex,
					ErrorOptions.withTool("fiji_script_list"));
			}

			final TextEditor textEditor = TextEditor.instances.get(
				scriptID.editorIndex);

			// Perform UI operations on EDT
			final String[] result = new String[1];
			if (SwingUtilities.isEventDispatchThread()) {
				result[0] = performSetActiveScript(textEditor, scriptID);
			}
			else {
				SwingUtilities.invokeAndWait(() -> {
					result[0] = performSetActiveScript(textEditor, scriptID);
				});
			}
			return result[0];
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_activate: " + e.getMessage());
		}
	}

	private String performSetActiveScript(final TextEditor textEditor, final ScriptID scriptID)
	{
		try {
			TextEditorTab tab = null;

			try {
				// Validate tab index
				tab = textEditor.getTab(scriptID.tabIndex);
			} catch (ArrayIndexOutOfBoundsException e) {
				// No-op, handled below
			}

			if (tab == null) {
				return jsonError("Invalid script_id. No script found at index " + scriptID.tabIndex,
					ErrorOptions.withTool("fiji_script_list"));
			}

			// Switch to the specified tab
			textEditor.switchTo(scriptID.tabIndex);
			TextEditorUtils.recordLastFocusedEditor(textEditor);
			textEditor.toFront();
			textEditor.requestFocus();

			// Return indication of active tab
			return activeScriptString(scriptID.editorIndex, scriptID.tabIndex);
		}
		catch (Exception e) {
			return jsonError("Failed to perform fiji_script_activate: " + e.getMessage());
		}
	}

	@Tool(value = { "List all scripts in visible Script Editor windows, including their script_id values, grouped by editor" }, name = "fiji_script_list")
	public String listOpenScripts() {
		try {
			JsonArray editors = new JsonArray();
			List<TextEditor> instances = TextEditor.instances;
			if (instances != null) {
				final ScriptID activeScriptID = TextEditorUtils.getActiveScriptID();

				for (int editorIndex = 0; editorIndex < instances.size(); editorIndex++) {
					TextEditor textEditor = instances.get(editorIndex);
					if (!textEditor.isVisible()) continue;
					JsonObject editorJson = new JsonObject();
					editorJson.addProperty("editor_id", editorIndex);
					JsonArray tabs = new JsonArray();
					int tabIndex = 0;
					try {
						while (true) {
							JsonObject tabJson = getTabJson(editorIndex, tabIndex);
							tabJson.addProperty(IS_ACTIVE_KEY, activeScriptID != null && editorIndex == activeScriptID.editorIndex && tabIndex == activeScriptID.tabIndex);
							tabs.add(tabJson);
							tabIndex++;
						}
					}
					catch (IndexOutOfBoundsException e) {
						// all tabs collected
					}
					editorJson.add("scripts", tabs);

					editorJson.addProperty(IS_ACTIVE_KEY, activeScriptID != null && editorIndex == activeScriptID.editorIndex);

					editors.add(editorJson);
				}
			}
			JsonObject result = new JsonObject();
			result.add("editors", editors);
			return result.toString();
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_list: " + e.getMessage());
		}
	}

	@Tool(value = { "Return all available script languages and their file extensions" }, name = "fiji_script_list_languages")
	public String listScriptLanguages() {
		try {
			final JsonArray languages = new JsonArray();
			for (final ScriptLanguage language : scriptService.getLanguages()) {
				final JsonObject languageJson = new JsonObject();
				languageJson.addProperty("name", language.getLanguageName());

				final JsonArray extensions = new JsonArray();
				for (final String extension : language.getExtensions()) {
					extensions.add(extension);
				}
				languageJson.add("extensions", extensions);
				languages.add(languageJson);
			}

			final JsonObject result = new JsonObject();
			result.add("languages", languages);
			return result.toString();
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_list_languages: " + e
				.getMessage());
		}
	}

	/**
	 * Creates and activates a script tab in the Script Editor, opening the editor
	 * first if needed, and optionally sets its filename and initial content.
	 *
	 * @param scriptName optional script name including file extension; null or
	 *          blank keeps the default name
	 * @param content optional initial script content; null or empty leaves the
	 *          tab blank
	 * @return JSON describing the active created script or an error payload
	 */
	@Tool(value = { "Create and activate a new script in the Script Editor, opening the editor if needed. Optionally set its name (including file extension to select the language) and initial content. Reuses an unmodified blank active tab if one is already active. The new script becomes the active script." }, name = "fiji_script_create")
	public String createScript(
		@P(name = "script_name", value = "Optional script name including its file extension (for example, analysis.groovy or macro.ijm); omit to keep the default blank tab name. See fiji_script_list_languages for supported extensions", required = false) final String scriptName,
		@P(name = "content", value = "Optional initial script content; omit to create a blank script", required = false) final String content)
	{
		try {
			final String normalizedName = normalizeOptionalScriptName(scriptName);

			// Check if editor is open; launch it if not
			TextEditor textEditor = TextEditorUtils.getLastFocusedVisibleEditor();
			if (textEditor == null) {
				textEditor = launchEditor();
				if (textEditor == null) {
					return jsonError("Failed to run fiji_script_create");
				}
			}

			// Create new tab (or reuse an unmodified blank active tab) on EDT
			final TextEditor editor = textEditor;
			final String[] result = new String[1];
			if (SwingUtilities.isEventDispatchThread()) {
				result[0] = performCreateNewTab(editor, normalizedName, content);
			}
			else {
				SwingUtilities.invokeAndWait(() -> {
					result[0] = performCreateNewTab(editor, normalizedName, content);
				});
			}
			return result[0];
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_create: " + e.getMessage());
		}
	}

	private String performCreateNewTab(final TextEditor textEditor,
		final String scriptName, final String content)
	{
		try {
			// Create new tab with default empty content and no extension.
			// NB: TextEditor.newTab reuses the active tab if it is unmodified and blank.
			final TextEditorTab tab = textEditor.newTab("", "");
			TextEditorUtils.recordLastFocusedEditor(textEditor);

			final int editorIndex = TextEditor.instances.indexOf(textEditor);
			final int tabIndex = TextEditorUtils.getTabIndex(textEditor, tab);

			if (scriptName != null) {
				textEditor.switchTo(tabIndex);
				applyScriptName(textEditor, tab, scriptName);
			}
			final boolean hasContent = hasInitialContent(content);
			if (hasContent) {
				final EditorPane editorPane = (EditorPane) tab.getEditorPane();
				editorPane.setText(content);
			}

			final JsonObject activeTabJson = activeScriptJson(editorIndex, tabIndex);
			if (hasContent) {
				activeTabJson.addProperty("total_lines", countLines(content));
			}
			return activeTabJson.toString();
		}
		catch (Exception e) {
			return jsonError("Failed to perform fiji_script_create: " + e
				.getMessage());
		}
	}

	static String normalizeOptionalScriptName(final String scriptName) {
		if (scriptName == null) return null;
		final String trimmed = scriptName.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	static boolean hasInitialContent(final String content) {
		return content != null && !content.isEmpty();
	}

	static int countLines(final String content) {
		return content.split("\\R", -1).length;
	}

	@Tool(value = { "Start the active non-macro script through the visible Script Editor and return output and errors produced by this run, plus console stdout/stderr and ImageJ/SciJava logs. Only one non-macro script run may be active; if one is active, poll its run ID with fiji_script_run_status before starting another. This call waits up to 30 seconds for the script to finish or pause on a new modal dialog." }, name = "fiji_script_run")
	public String runScript() {
		try {
			final ScriptID scriptID = TextEditorUtils.getActiveScriptID();
			if (scriptID == null) {
				return jsonError("No active script found",
					ErrorOptions.withTool("fiji_script_create"));
			}

			final String scriptName = ScriptContextUtilities.buildScriptContextItem(
				scriptID.editorIndex, scriptID.tabIndex).getScriptName();
			if (ScriptExecutionService.isMacroScript(scriptName)) {
				return jsonError("The active script is an ImageJ macro (.ijm) and must be run with fiji_macro_run",
					ErrorOptions.withTool("fiji_macro_run"));
			}

			final ScriptExecutionService.ExecutionResult execution = scriptExecutionService
				.run(scriptID, ScriptExecutionService.RunKind.SCRIPT, true);
			return stringProp("ran_script", execution.toJson());
		}
		catch (final AsyncRunRegistry.RunInProgressException e) {
			return jsonError("A script run is already active. Poll fiji_script_run_status with run_id " +
				e.getActiveRunID() + " before starting another script.", ErrorOptions.withTool(
					"fiji_script_run_status"));
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_run: " + e.getMessage(),
				ErrorOptions.withGuides(ScriptingGuide.ID));
		}
	}

	@Tool(value = { "Poll an asynchronous non-macro script run. This action is read-only, returning its status and the output and errors from that run, plus logs and any blocking dialog. Continue polling until the run reaches a terminal state." }, name = "fiji_script_run_status")
	public String scriptRunStatus(@P(name = "run_id", value = "Run ID from fiji_script_run") final String runID) {
		if (runID == null || runID.isBlank()) {
			return jsonError("run_id cannot be null or blank");
		}

		try {
			final ScriptExecutionService.ExecutionResult execution = scriptExecutionService
				.status(runID, ScriptExecutionService.RunKind.SCRIPT);
			if (execution == null) {
				return jsonError("No script run found for run_id: " + runID);
			}
			return execution.toJson().toString();
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_run_status: " + e.getMessage());
		}
	}

	@Tool(value = { "Rename the active script." }, name = "fiji_script_rename")
	public String renameScript(@P(name = "script_name", value = "New script name, including its file extension; See fiji_script_list_languages for supported extensions") final String scriptName)
	{
		try {
			// Validate filename
			if (scriptName == null || scriptName.isEmpty()) {
				return jsonError("New script_name cannot be null or empty");
			}

			final ScriptID scriptID = TextEditorUtils.getActiveScriptID();
			if (scriptID == null) {
				return jsonError("No active script found",
					ErrorOptions.withTool("fiji_script_create"));
			}

			// Perform UI operations on EDT
			final String[] result = new String[1];
			if (SwingUtilities.isEventDispatchThread()) {
				result[0] = performRenameScript(scriptID, scriptName);
			}
			else {
				SwingUtilities.invokeAndWait(() -> {
					result[0] = performRenameScript(scriptID, scriptName);
				});
			}
			return result[0];
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_rename: " + e.getMessage());
		}
	}

	private String performRenameScript(final ScriptID scriptID, final String name)
	{
		try {
			final TextEditor textEditor = TextEditor.instances.get(scriptID.editorIndex);
			final TextEditorTab tab = textEditor.getTab(scriptID.tabIndex);

			String oldName = ScriptContextUtilities.buildScriptContextItem(scriptID.editorIndex, scriptID.tabIndex).getScriptName();
			applyScriptName(textEditor, tab, name);

			JsonObject renameState = new JsonObject();
			renameState.addProperty(ScriptContextItem.SCRIPT_ID_KEY, scriptID.toString());
			renameState.addProperty("old_name", oldName);
			renameState.addProperty("new_name", name);
			return stringProp("renamed_script", renameState);
		}
		catch (Exception e) {
			return jsonError("Failed to perform fiji_script_rename: " + e
				.getMessage());
		}
	}

	@Tool(value = { "Return the content of the active script." }, name = "fiji_script_read_content")
	public String readScript() {
		try {
			ScriptContextItem scriptContext = ScriptContextUtilities.getActiveScriptContext();
			if (scriptContext == null) {
				return jsonError("No active script found",
					ErrorOptions.withTool("fiji_script_create"));
			}

			JsonObject readScript = getTabJson(scriptContext.getEditorIndex(), scriptContext.getTabIndex());
			readScript.addProperty(ScriptContextItem.CONTENT_KEY, scriptContext.getScriptBody());
			return stringProp("read_content", readScript);
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_read_content: " + e.getMessage());
		}
	}

	@Tool(value = { "Return selected lines from the active script, preserving line breaks between returned lines." }, name = "fiji_script_read_lines")
	public String readLines(@P(name = "start_line", value = "First line, 1-indexed and inclusive") final int startLine, @P(name = "end_line", value = "Last line, 1-indexed and inclusive") final int endLine)
	{
		try {
			// Validate line numbers
			if (startLine < 1 || endLine < 1 || startLine > endLine) {
				return jsonError("Invalid line range. Lines must be >= 1 and start_line <= end_line");
			}

			final ScriptID scriptID = TextEditorUtils.getActiveScriptID();
			if (scriptID == null) {
				return jsonError("No active script found",
					ErrorOptions.withTool("fiji_script_create"));
			}

			final TextEditor textEditor = TextEditor.instances.get(scriptID.editorIndex);
			final TextEditorTab tab = textEditor.getTab(scriptID.tabIndex);

			final EditorPane editorPane = (EditorPane) tab.getEditorPane();
			final String content = editorPane.getText();
			final String[] lines = content.split("\\R", -1);

			// Validate that requested lines exist
			if (startLine > lines.length) {
				return jsonError("start_line exceeds total number of lines (" + lines.length + ")");
			}

			// Extract the requested lines (1-indexed)
			final int actualEndLine = Math.min(endLine, lines.length);
			final String extractedContent = extractLines(content, startLine,
				actualEndLine);

			JsonObject readState = getTabJson(scriptID);
			readState.addProperty("start_line", startLine);
			readState.addProperty("end_line", actualEndLine);
			readState.addProperty("content", extractedContent);
			return stringProp("read_lines", readState);
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_read_lines: " + e.getMessage());
		}
	}

	static String extractLines(final String content, final int startLine,
		final int endLine)
	{
		final String[] lines = content.split("\\R", -1);
		final StringJoiner extractedContent = new StringJoiner("\n");
		for (int i = startLine - 1; i < Math.min(endLine, lines.length); i++) {
			extractedContent.add(lines[i]);
		}
		return extractedContent.toString();
	}

	@Tool(value = { "Return the cumulative output and error logs currently retained by the active Script Editor across runs; the user can clear them." }, name = "fiji_script_read_logs")
	public String readLogs() {
		try {
			final ScriptID scriptID = TextEditorUtils.getActiveScriptID();
			if (scriptID == null) {
				return jsonError("No active script found",
					ErrorOptions.withTool("fiji_script_create"));
			}

			final TextEditor textEditor = TextEditor.instances.get(scriptID.editorIndex);
			final TextEditorTab tab = textEditor.getTab(scriptID.tabIndex);
			final TextLogs[] logs = new TextLogs[1];
			final Runnable readLogs = () -> logs[0] = TextEditorUtils.getLogs(textEditor, tab);
			if (SwingUtilities.isEventDispatchThread()) {
				readLogs.run();
			}
			else {
				SwingUtilities.invokeAndWait(readLogs);
			}

			final TextLogs cleanedLogs = logs[0].withoutStartedBanners();
			JsonObject scriptLog = getTabJson(scriptID);
			if (!cleanedLogs.getErrors().isBlank()) scriptLog.addProperty(ERROR_KEY,
				cleanedLogs.getErrors());
			if (!cleanedLogs.getOutput().isBlank()) scriptLog.addProperty(OUTPUT_KEY,
				cleanedLogs.getOutput());
			return stringProp("read_logs", scriptLog);
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_read_logs: " + e.getMessage());
		}
	}

	@Tool(value = { "Delete selected lines from the active script." }, name = "fiji_script_delete_lines")
	public String deleteLines(@P(name = "start_line", value = "First line, 1-indexed and inclusive") final Integer startLine, @P(name = "end_line", value = "Last line, 1-indexed and inclusive") final Integer endLine)
	{
		try {
			// Validate line numbers
			if (startLine < 1 || endLine < 1 || startLine > endLine) {
				return jsonError("Invalid line range. Lines must be >= 1 and start_line <= end_line");
			}

			final ScriptID scriptID = TextEditorUtils.getActiveScriptID();
			if (scriptID == null) {
				return jsonError("No active script found",
					ErrorOptions.withTool("fiji_script_create"));
			}

			final TextEditor textEditor = TextEditor.instances.get(scriptID.editorIndex);
			final TextEditorTab tab = textEditor.getTab(scriptID.tabIndex);

			// Perform UI operations on EDT
			final String[] result = new String[1];
			if (SwingUtilities.isEventDispatchThread()) {
				result[0] = performDeleteLines(tab, scriptID, startLine, endLine);
			}
			else {
				SwingUtilities.invokeAndWait(() -> {
					result[0] = performDeleteLines(tab, scriptID, startLine, endLine);
				});
			}
			return result[0];
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_delete_lines: " + e.getMessage());
		}
	}

	private String performDeleteLines(final TextEditorTab tab, final ScriptID scriptID, final int startLine, final int endLine)
	{
		try {
			final EditorPane editorPane = (EditorPane) tab.getEditorPane();
			final String content = editorPane.getText();
			final String[] lines = content.split("\n", -1);

			// Validate that requested lines exist
			if (startLine > lines.length) {
				return jsonError("start_line exceeds total number of lines (" + lines.length + ")");
			}

			// Delete the specified lines (1-indexed)
			final int actualEndLine = Math.min(endLine, lines.length);
			final StringJoiner newContent = new StringJoiner("\n");
			for (int i = 0; i < lines.length; i++) {
				if (i < startLine - 1 || i >= actualEndLine) {
					newContent.add(lines[i]);
				}
			}

			editorPane.setText(newContent.toString());

			JsonObject deleteState = getTabJson(scriptID);
			deleteState.addProperty("deleted_start_line", startLine);
			deleteState.addProperty("deleted_end_line", actualEndLine);
			deleteState.addProperty("total_lines_remaining", lines.length - (actualEndLine - startLine + 1));
			return stringProp("deleted_lines", deleteState);
		}
		catch (Exception e) {
			return jsonError("Failed to perform fiji_script_delete_lines: " + e.getMessage());
		}
	}

	@Tool(value = { "Insert content into the active script." }, name = "fiji_script_insert_content")
	public String insertAt(@P(name = "content", value = "Content to insert") final String content, @P(name = "before_line", value = "Line number, 1-indexed, before which to insert") final Integer beforeLine)
	{
		try {
			// Validate content
			if (content == null) {
				return jsonError("Content cannot be null");
			}

			// Validate line number
			if (beforeLine < 1) {
				return jsonError("before_line must be >= 1");
			}

			final ScriptID scriptID = TextEditorUtils.getActiveScriptID();
			if (scriptID == null) {
				return jsonError("No active script found",
					ErrorOptions.withTool("fiji_script_create"));
			}

			final TextEditor textEditor = TextEditor.instances.get(scriptID.editorIndex);
			final TextEditorTab tab = textEditor.getTab(scriptID.tabIndex);

			// Perform UI operations on EDT
			final String[] result = new String[1];
			if (SwingUtilities.isEventDispatchThread()) {
				result[0] = performInsert(tab, scriptID, content, beforeLine);
			}
			else {
				SwingUtilities.invokeAndWait(() -> {
					result[0] = performInsert(tab, scriptID, content, beforeLine);
				});
			}
			return result[0];
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_insert_content: " + e.getMessage());
		}
	}

	private String performInsert(final TextEditorTab tab, final ScriptID scriptID, final String content, final int beforeLine)
	{
		try {
			final EditorPane editorPane = (EditorPane) tab.getEditorPane();
			final String[] existingLines = editorPane.getText().split("\n", -1);
			final String[] newLines = content.split("\n", -1);

			StringJoiner newContent = new StringJoiner("\n");

			// Validate that insertion line is valid (allow inserting at end)
			if (beforeLine > existingLines.length + 1) {
				return jsonError("before_line exceeds total number of lines + 1 (" + (existingLines.length + 1) + ")");
			}

			for (int i=0; i<existingLines.length; i++) {
				if (i+1 == beforeLine) {
					for (int j=0; j<newLines.length; j++) {
						newContent.add(newLines[j]);
					}
				}
				newContent.add(existingLines[i]);
			}
			if (beforeLine > existingLines.length) {
				for (final String line : newLines) {
					newContent.add(line);
				}
			}

			editorPane.setText(newContent.toString());

			JsonObject insertState = getTabJson(scriptID);
			insertState.addProperty("inserted_before_line", beforeLine);
			insertState.addProperty("new_total_lines", newLines.length + existingLines.length);
			return stringProp("inserted_content", insertState);
		}
		catch (Exception e) {
			return jsonError("Failed to perform fiji_script_insert_content: " + e.getMessage());
		}
	}

	@Tool(value = { "Completely replace the content of the active script." }, name = "fiji_script_replace_content")
	public String replaceScript(@P(name = "content", value = "New script content") final String content)
	{
		try {
			// Validate content
			if (content == null) {
				return jsonError("New script content cannot be null");
			}

			final ScriptID scriptID = TextEditorUtils.getActiveScriptID();
			if (scriptID == null) {
				return jsonError("No active script found",
					ErrorOptions.withTool("fiji_script_create"));
			}

			final TextEditor textEditor = TextEditor.instances.get(scriptID.editorIndex);
			final TextEditorTab tab = textEditor.getTab(scriptID.tabIndex);

			final String[] result = new String[1];
			if (SwingUtilities.isEventDispatchThread()) {
				result[0] = performReplaceScript(tab, scriptID, content);
			}
			else {
				SwingUtilities.invokeAndWait(() -> {
					result[0] = performReplaceScript(tab, scriptID, content);
				});
			}
			return result[0];
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_script_replace_content: " + e.getMessage());
		}
	}

	private String performReplaceScript(TextEditorTab tab, ScriptID scriptID, String content )
	{
		int oldLines =
			ScriptContextUtilities.buildScriptContextItem(scriptID.editorIndex,
			scriptID.tabIndex).getScriptBody().split("\n", -1).length;

		// Update the tab content
		final EditorPane editorPane = (EditorPane) tab.getEditorPane();
		editorPane.setText(content);

		JsonObject replaceState = getTabJson(scriptID);
		replaceState.addProperty("old_total_lines", oldLines);
		replaceState.addProperty("new_total_lines", content.split("\n", -1).length);
		return stringProp("replaced_content", replaceState);
	}

	private ScriptID parseID(final String idString) {
		if (idString == null || idString.trim().isEmpty()) {
			return null;
		}
		try {
			// Expected format: "editorIndex:tabIndex"
			final String trimmed = idString.trim();
			final String[] parts = trimmed.split(":");
			if (parts.length != 2) {
				return null;
			}
			final int editorIndex = Integer.parseInt(parts[0].trim());
			final int tabIndex = Integer.parseInt(parts[1].trim());
			return new ScriptID(editorIndex, tabIndex);
		}
		catch (Exception e) {
			return null;
		}
	}

	private JsonObject getTabJson(ScriptID scriptID) {
		return getTabJson(scriptID.editorIndex, scriptID.tabIndex);
	}

	private JsonObject getTabJson(int editorIndex, int tabIndex) {
		ScriptContextItem scriptContext = ScriptContextUtilities.buildScriptContextItem(editorIndex, tabIndex);
        JsonObject tabJson = new JsonObject();
        tabJson.addProperty(ScriptContextItem.NAME_KEY, scriptContext.getScriptName());
        tabJson.addProperty(ScriptContextItem.SCRIPT_ID_KEY, scriptContext.getId().toString());
		return tabJson;
	}

	private void applyScriptName(final TextEditor textEditor,
		final TextEditorTab tab, final String name)
	{
		textEditor.setEditorPaneFileName(new File(name));
		textEditor.stateChanged(new ChangeEvent(tab));
	}

	private JsonObject activeScriptJson(int editorIndex, int tabIndex) {
		JsonObject activeTabJson = getTabJson(editorIndex, tabIndex);
		activeTabJson.addProperty(IS_ACTIVE_KEY, true);
		return activeTabJson;
	}

	private String activeScriptString(int editorIndex, int tabIndex) {
		return activeScriptJson(editorIndex, tabIndex).toString();
	}

}
