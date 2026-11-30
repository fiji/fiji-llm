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

package sc.fiji.llm.macro;

import java.awt.Button;
import java.awt.Choice;
import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.event.ActionEvent;
import java.awt.event.ItemEvent;
import java.awt.event.WindowEvent;
import java.util.HashSet;
import java.util.Set;

import javax.swing.SwingUtilities;

import org.scijava.log.LogService;
import org.scijava.plugin.Parameter;
import org.scijava.plugin.Plugin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import net.imagej.legacy.LegacyService;
import sc.fiji.llm.data.ImageJ1HelperService;
import sc.fiji.llm.execution.AsyncRunRegistry;
import sc.fiji.llm.guidance.workflows.CreatingMacrosGuide;
import sc.fiji.llm.script.ScriptContextItem;
import sc.fiji.llm.script.ScriptContextUtilities;
import sc.fiji.llm.script.ScriptExecutionService;
import sc.fiji.llm.script.ScriptID;
import sc.fiji.llm.tools.AbstractAiToolPlugin;
import sc.fiji.llm.tools.AiToolPlugin;
import sc.fiji.llm.tools.ToolRecommendationUtils;
import sc.fiji.llm.tools.ToolScope;
import sc.fiji.llm.ui.TextEditorUtils;

/**
 * AI tool collection that provides macro recording capabilities for the LLM.
 * Allows the assistant to open the macro recorder and capture user actions.
 */
@Plugin(type = AiToolPlugin.class)
public class ImageJMacroToolPlugin extends AbstractAiToolPlugin {

	private static final String MACRO_RECORDER_MODE = "Macro";
	private static final long RECORDER_OPEN_TIMEOUT_MS = 5000;
	private static final long RECORDER_POLL_INTERVAL_MS = 100;
	private static final long SCRIPT_CREATION_TIMEOUT_MS = 5000;
	private static final long SCRIPT_CREATION_POLL_INTERVAL_MS = 100;

	@Parameter
	private LegacyService legacyService;

	@Parameter
	private ImageJ1HelperService imageJ1HelperService;

	@Parameter
	private LogService logService;

	@Parameter
	private ScriptExecutionService scriptExecutionService;

	private String recorderModeBeforeMacro;

	public ImageJMacroToolPlugin() {
		super(ImageJMacroToolPlugin.class);
	}

	@Override
	public String getToolScope() {
		return ToolScope.MACRO;
	}

	@Override
	public String getName() {
		return "Macro Writing Tools";
	}

	@Tool(value = { "List the built-in ImageJ macro function categories." }, name = "fiji_macro_list_categories")
	public String listMacroCategories() {
		try {
			JsonArray categories = new JsonArray();
			for (String category : MacroFunctionRegistry.getCategories()) {
				categories.add(category);
			}
			final JsonObject result = jsonProp("categories", categories);
			if (categories.size() > 0) ToolRecommendationUtils.addToolRecommendations(result,
				"fiji_macro_list_functions");
			return result.toString();
		}
		catch (RuntimeException e) {
			return jsonError("Failed to run fiji_macro_list_categories: " + e.getMessage());
		}
	}

	@Tool(value = { "List the built-in ImageJ macro functions; each result includes the function signature and description." }, name = "fiji_macro_list_functions")
	public String listMacroFunctionsByCategory(@P(name = "category", value = "Category from fiji_macro_list_categories") String category) {
		try {
			if (category == null || category.trim().isEmpty()) {
				return jsonError("Category cannot be empty");
			}
			final boolean knownCategory = MacroFunctionRegistry.getCategories().stream()
				.anyMatch(available -> available.equalsIgnoreCase(category));
			if (!knownCategory) {
				return jsonError("Unknown macro function category: " + category,
					ErrorOptions.withTool("fiji_macro_list_categories"));
			}

			JsonArray functions = new JsonArray();
			for (MacroFunctionRegistry.MacroFunction function : MacroFunctionRegistry
				.getByCategory(category))
			{
				JsonObject functionJson = new JsonObject();
				functionJson.addProperty("name", function.getName());
				functionJson.addProperty("description", function.getDescription());
				functions.add(functionJson);
			}

			JsonObject result = new JsonObject();
			result.addProperty("category", category);
			result.add("functions", functions);
			return result.toString();
		}
		catch (RuntimeException e) {
			return jsonError("Failed to run fiji_macro_list_functions: " + e.getMessage());
		}
	}

	@Tool(value = { "Start the ImageJ macro recorder in Macro (IJM) mode, or bring the existing recorder to the front. An empty recorder is switched to Macro mode so recorded commands can be transferred as .ijm. A non-empty buffer recorded in another language is rejected because ImageJ cannot convert it to IJM." }, name = "fiji_macro_start_recorder" )
	public String startRecorder() {
		try {
			String[] errors = new String[1];
			final boolean recorderWasOpen = findRecorderFrame() != null;
			if (!recorderWasOpen) recorderModeBeforeMacro = null;
			// Run the macro recorder command through ImageJ
			// The Recorder class will automatically handle bringing the existing
			// instance to front if it's already open (see ij.plugin.frame.Recorder
			// constructor)
			if (SwingUtilities.isEventDispatchThread()) {
				legacyService.runLegacyCommand("ij.plugin.frame.Recorder", "");
			}
			else {
				SwingUtilities.invokeAndWait(() -> {
					legacyService.runLegacyCommand("ij.plugin.frame.Recorder", "");
				});
			}

			Frame recorder = waitForRecorderFrame();
			if (recorder == null) {
				errors[0] = jsonError("ImageJ macro recorder could not be opened");
			}
			else {
				Choice mode = findRecorderMode(recorder);
				if (mode == null) {
					errors[0] = jsonError(
						"Could not locate the Macro Recorder's language selector; cannot guarantee IJM output.");
				}
				else if (!MACRO_RECORDER_MODE.equals(mode.getSelectedItem())) {
					if (hasRecorderContent()) {
						errors[0] = jsonError("The Macro Recorder already contains commands recorded in " +
							mode.getSelectedItem() + " mode. ImageJ cannot convert that buffer to IJM; " +
							"close the recorder and start a new recording in Macro mode.");
					}
					else {
						recorderModeBeforeMacro = mode.getSelectedItem();
						selectRecorderMode(mode, MACRO_RECORDER_MODE);
					}
				}
			}

			if (errors[0] != null) return errors[0];

			JsonObject result = new JsonObject();
			result.addProperty("recorder_started", true);
			result.addProperty("recorder_language", "ijm");
					ToolRecommendationUtils.addToolRecommendations(result,
				"fiji_macro_recorder_state");
			return result.toString();
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_macro_start_recorder: " + e.getMessage());
		}
	}

	@Tool(value = { "Check if the ImageJ macro recorder is currently open (recording in progress). If so, metadata and buffer content are included." }, name = "fiji_macro_recorder_state")
	public String getMacroRecorderState() {
		try {
			final ImageJ1HelperService.MacroRecorderState state =
				imageJ1HelperService == null ? ImageJ1HelperService.MacroRecorderState
					.closed() : imageJ1HelperService.getMacroRecorderState();
			return buildRecorderStateJson(state.isOpen(), state.isRecording(), state
				.isScriptMode(), state.getBuffer()).toString();
		}
		catch (RuntimeException e) {
			return jsonError("Failed to run fiji_macro_recorder_state: " + e.getMessage());
		}
	}

	static JsonObject buildRecorderStateJson(final boolean open,
		final boolean recording, final boolean scriptMode, final String buffer)
	{
		final JsonObject result = new JsonObject();
		result.addProperty("recorder_open", open);
		if (open) {
			result.addProperty("recording", recording);
			result.addProperty("script_mode", scriptMode);
			final boolean hasBuffer = buffer != null && !buffer.isBlank();
			if (hasBuffer) result.addProperty("buffer", buffer);
			if (!scriptMode && hasBuffer) ToolRecommendationUtils
				.addToolRecommendations(result, "fiji_macro_create_script");
		}
		return result;
	}

	@Tool(value = { "Close the ImageJ macro recorder and stop recording. Restore the recorder language that was selected before this workflow switched an empty recorder to Macro (IJM) mode." }, name = "fiji_macro_close_recorder")
	public String closeRecorder() {
		try {
			String[] errors = new String[1];
			boolean[] modeRestored = new boolean[] { true };
			Runnable closeAction = () -> {
				Frame recorder = findRecorderFrame();
				if (recorder == null) {
					errors[0] = jsonError("ImageJ macro recorder is not open",
						ErrorOptions.withTool("fiji_macro_start_recorder"));
					return;
				}

				modeRestored[0] = restoreRecorderMode(recorder);
				recorder.dispatchEvent(new WindowEvent(recorder,
					WindowEvent.WINDOW_CLOSING));
			};

			if (SwingUtilities.isEventDispatchThread()) {
				closeAction.run();
			}
			else {
				SwingUtilities.invokeAndWait(closeAction);
			}

			if (errors[0] != null) {
				return errors[0];
			}

			JsonObject result = new JsonObject();
			result.addProperty("recorder_closed", true);
			result.addProperty("recorder_mode_restored", modeRestored[0]);
			return result.toString();
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_macro_close_recorder: " + e
				.getMessage());
		}
	}

	@Tool(value = { "Transfer the current Macro Recorder buffer to the Script Editor as an .ijm ImageJ macro. The recorder must be in Macro mode because ImageJ does not convert an existing JavaScript, BeanShell, Python, or Java buffer; restore the previously selected recorder language after transfer when applicable." }, name = "fiji_macro_create_script")
	public String createScript() {
		try {
			String[] errors = new String[1];
			boolean[] modeRestored = new boolean[] { true };
			Set<ScriptID> existingScriptIDs = new HashSet<>();
			Runnable createAction = () -> {
				Frame recorder = findRecorderFrame();
				if (recorder == null) {
					errors[0] = jsonError("ImageJ macro recorder is not open",
					ErrorOptions.withTool("fiji_macro_start_recorder"));
					return;
				}

				Choice mode = findRecorderMode(recorder);
				if (mode == null) {
					errors[0] = jsonError(
						"Could not locate the Macro Recorder's language selector; cannot guarantee IJM output.");
					return;
				}
				if (!MACRO_RECORDER_MODE.equals(mode.getSelectedItem())) {
					errors[0] = jsonError("The Macro Recorder is set to " + mode.getSelectedItem() +
						" mode. Its existing buffer cannot be converted to IJM; start a new recording in Macro mode.");
					return;
				}

				try {
					existingScriptIDs.addAll(getAvailableScriptIDs());
					Button createButton = findButton(recorder, "Create");
					if (createButton == null) {
						logService.debug("fiji_macro_create_script failure: The macro recorder does not have a Create button");
						errors[0] = jsonError("Could not locate the Macro Recorder's Create button. Please instruct user to click Create manually.");
						return;
					}

					createButton.dispatchEvent(new ActionEvent(createButton,
						ActionEvent.ACTION_PERFORMED, createButton.getActionCommand()));
				}
				finally {
					modeRestored[0] = restoreRecorderMode(recorder);
				}
			};

			if (SwingUtilities.isEventDispatchThread()) {
				createAction.run();
			}
			else {
				SwingUtilities.invokeAndWait(createAction);
			}

			if (errors[0] != null) {
				return errors[0];
			}

			ScriptContextItem createdScript = waitForCreatedMacro(existingScriptIDs);
			if (createdScript == null) {
				return jsonError("Macro was created, but its new .ijm script did not become active",
					ErrorOptions.withTool("fiji_script_list"));
			}

			JsonObject result = new JsonObject();
			result.addProperty("macro_transferred", true);
			result.addProperty("script_language", "ijm");
			result.addProperty("recorder_mode_restored", modeRestored[0]);
			result.addProperty(ScriptContextItem.SCRIPT_ID_KEY, createdScript.getId()
				.toString());
					ToolRecommendationUtils.addToolRecommendations(result,
				"fiji_script_read_content");
			return result.toString();
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_macro_create_script: " + e
				.getMessage());
		}
	}

	@Tool(value = { "Start the active .ijm macro through the visible Script Editor and return output and errors produced by this run, plus logs. Only one macro run may be active; if one is active, poll its run ID with fiji_macro_run_status before starting another. This call waits up to 30 seconds for the macro to finish or pause on a new modal dialog." }, name = "fiji_macro_run")
	public String runMacro() {
		try {
			final ScriptID scriptID = TextEditorUtils.getActiveScriptID();
			if (scriptID == null) {
				return jsonError(
					"A visible Script Editor with an active .ijm script is required",
					ErrorOptions.withTool("fiji_script_open_editor"));
			}

			final String scriptName = ScriptContextUtilities.buildScriptContextItem(
				scriptID.editorIndex, scriptID.tabIndex).getScriptName();
			if (!ScriptExecutionService.isMacroScript(scriptName)) {
				return jsonError("The active script is not an ImageJ macro (.ijm) and must be run with fiji_script_run",
					ErrorOptions.withTool("fiji_script_run"));
			}

			return scriptExecutionService.run(scriptID,
				ScriptExecutionService.RunKind.MACRO, true).toJson().toString();
		}
		catch (final AsyncRunRegistry.RunInProgressException e) {
			return jsonError("A macro run is already active. Poll fiji_macro_run_status with run_id " +
				e.getActiveRunID() + " before starting another macro.", ErrorOptions.withTool(
					"fiji_macro_run_status"));
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_macro_run: " + e.getMessage(),
				ErrorOptions.withGuides(CreatingMacrosGuide.ID));
		}
	}

	@Tool(value = { "Poll an asynchronous macro run. This action is read-only, returning its status and the output and errors from that run, plus logs and any blocking dialog. Continue polling until the run reaches a terminal state." }, name = "fiji_macro_run_status")
	public String macroRunStatus(@P(name = "run_id", value = "Run ID from fiji_macro_run") final String runID) {
		if (runID == null || runID.isBlank()) {
			return jsonError("run_id cannot be null or blank");
		}

		try {
			final ScriptExecutionService.ExecutionResult execution = scriptExecutionService
				.status(runID, ScriptExecutionService.RunKind.MACRO);
			if (execution == null) {
				return jsonError("No macro run found for run_id: " + runID);
			}
			return execution.toJson().toString();
		}
		catch (Exception e) {
			return jsonError("Failed to run fiji_macro_run_status: " + e.getMessage());
		}
	}

	private static Frame findRecorderFrame() {
		for (Frame frame : Frame.getFrames()) {
			if (frame.isDisplayable() && "ij.plugin.frame.Recorder".equals(frame
				.getClass().getName()))
			{
				return frame;
			}
		}
		return null;
	}

	private static Set<ScriptID> getAvailableScriptIDs() {
		final Set<ScriptID> scriptIDs = new HashSet<>();
		for (ScriptContextItem script : ScriptContextUtilities.getAvailableScripts()) {
			scriptIDs.add(script.getId());
		}
		return scriptIDs;
	}

	private static ScriptContextItem waitForCreatedMacro(
		final Set<ScriptID> existingScriptIDs) throws Exception
	{
		ScriptContextItem createdScript = findCreatedMacro(existingScriptIDs);
		if (createdScript != null || SwingUtilities.isEventDispatchThread()) return createdScript;

		final long startTime = System.currentTimeMillis();
		while (System.currentTimeMillis() - startTime < SCRIPT_CREATION_TIMEOUT_MS) {
			Thread.sleep(SCRIPT_CREATION_POLL_INTERVAL_MS);
			createdScript = findCreatedMacro(existingScriptIDs);
			if (createdScript != null) return createdScript;
		}
		return null;
	}

	private static ScriptContextItem findCreatedMacro(
		final Set<ScriptID> existingScriptIDs) throws Exception
	{
		final ScriptContextItem[] createdScript = new ScriptContextItem[1];
		final Runnable findAction = () -> {
			final ScriptID activeScriptID = TextEditorUtils.getActiveScriptID();
			for (ScriptContextItem script : ScriptContextUtilities.getAvailableScripts()) {
				if (!existingScriptIDs.contains(script.getId()) &&
					ScriptExecutionService.isMacroScript(script.getScriptName()) &&
					script.getId().equals(activeScriptID))
				{
					createdScript[0] = script;
					return;
				}
			}
		};
		if (SwingUtilities.isEventDispatchThread()) findAction.run();
		else SwingUtilities.invokeAndWait(findAction);
		return createdScript[0];
	}

	private static Frame waitForRecorderFrame() throws InterruptedException {
		Frame recorder = findRecorderFrame();
		if (recorder != null || SwingUtilities.isEventDispatchThread()) return recorder;

		final long startTime = System.currentTimeMillis();
		while (System.currentTimeMillis() - startTime < RECORDER_OPEN_TIMEOUT_MS) {
			Thread.sleep(RECORDER_POLL_INTERVAL_MS);
			recorder = findRecorderFrame();
			if (recorder != null) return recorder;
		}
		return null;
	}

	private boolean hasRecorderContent() {
		if (imageJ1HelperService == null) return false;
		final ImageJ1HelperService.MacroRecorderState state = imageJ1HelperService
			.getMacroRecorderState();
		return state.isOpen() && !state.getBuffer().isBlank();
	}

	private boolean restoreRecorderMode(final Frame recorder) {
		if (recorderModeBeforeMacro == null) return true;
		final Choice mode = findRecorderMode(recorder);
		if (mode == null) return false;
		selectRecorderMode(mode, recorderModeBeforeMacro);
		final boolean restored = recorderModeBeforeMacro.equals(mode.getSelectedItem());
		if (restored) recorderModeBeforeMacro = null;
		return restored;
	}

	private static Choice findRecorderMode(final Container container) {
		for (Component component : container.getComponents()) {
			if (component instanceof Choice choice && hasChoiceItem(choice,
				MACRO_RECORDER_MODE)) return choice;
			if (component instanceof Container) {
				Choice mode = findRecorderMode((Container) component);
				if (mode != null) return mode;
			}
		}
		return null;
	}

	private static boolean hasChoiceItem(final Choice choice, final String item) {
		for (int i = 0; i < choice.getItemCount(); i++) {
			if (item.equals(choice.getItem(i))) return true;
		}
		return false;
	}

	private static void selectRecorderMode(final Choice mode,
		final String selectedMode)
	{
		mode.select(selectedMode);
		mode.dispatchEvent(new ItemEvent(mode, ItemEvent.ITEM_STATE_CHANGED,
			selectedMode, ItemEvent.SELECTED));
	}

	private static Button findButton(final Container container,
		final String label)
	{
		for (Component component : container.getComponents()) {
			if (component instanceof Button && label.equals(((Button) component)
				.getLabel()))
			{
				return (Button) component;
			}
			if (component instanceof Container) {
				Button button = findButton((Container) component, label);
				if (button != null) return button;
			}
		}
		return null;
	}

}
