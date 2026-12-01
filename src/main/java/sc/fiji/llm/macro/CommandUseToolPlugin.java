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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.scijava.module.Module;
import org.scijava.module.ModuleInfo;
import org.scijava.module.ModuleService;
import org.scijava.plugin.Parameter;
import org.scijava.plugin.Plugin;
import org.scijava.plugin.PluginService;
import org.scijava.search.SearchListener;
import org.scijava.search.SearchOperation;
import org.scijava.search.SearchResult;
import org.scijava.search.SearchService;
import org.scijava.search.Searcher;
import org.scijava.search.module.ModuleSearchResult;
import org.scijava.search.module.ModuleSearcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import sc.fiji.llm.execution.AsyncRunRegistry;
import sc.fiji.llm.execution.EnvironmentSnapshotService;
import sc.fiji.llm.execution.EnvironmentSnapshotService.EnvironmentCapture;
import sc.fiji.llm.execution.EnvironmentSnapshotService.EnvironmentImpact;
import sc.fiji.llm.execution.EnvironmentSnapshotService.PixelChangeTracking;
import sc.fiji.llm.guidance.workflows.RunningCommandsGuide;
import sc.fiji.llm.tools.AbstractAiToolPlugin;
import sc.fiji.llm.tools.AiToolPlugin;
import sc.fiji.llm.tools.ToolRecommendationUtils;
import sc.fiji.llm.tools.ToolScope;

/**
 * AI tool collection for LLM discovery and execution of available commands.
 */
@Plugin(type = AiToolPlugin.class)
public class CommandUseToolPlugin extends AbstractAiToolPlugin {

	private static final int MAX_RESULTS = 10;
	private static final long UI_SETTLE_DELAY_MS = 250;
	private static final long COMMAND_WAIT_TIMEOUT_MS = 30000;
	private static final long COMMAND_POLL_INTERVAL_MS = 50;
	private static final String COMMAND_RUN_CATEGORY = "command";
	private static final String COMMAND_ID_PREFIX = "cmd-";

	@Parameter
	private SearchService searchService;

	@Parameter
	private ModuleService moduleService;

	@Parameter
	private PluginService pluginService;

	@Parameter
	private EnvironmentSnapshotService environmentSnapshotService;

	private final AsyncRunRegistry<String, CommandExecution> executions = new AsyncRunRegistry<>();
	private final CommandRegistry commandRegistry = new CommandRegistry();

	public CommandUseToolPlugin() {
		super(CommandUseToolPlugin.class);
	}

	@Override
	public String getToolScope() {
		return ToolScope.MACRO;
	}

	@Override
	public String getName() {
		return "Command Interaction Tools";
	}

	/**
	 * Executes a runnable Fiji command identified by a session-scoped
	 * {@code command_id} returned by {@link #searchCommands(String)}.
	 *
	 * @param commandId session-scoped command ID from {@code fiji_command_search}
	 * @return JSON string describing command status, {@code run_id}, and observed
	 *         environment impact, or an error payload
	 */
	@Tool(value = { "Execute a runnable ImageJ command by its command_id from fiji_command_search. Only one command run can be active at a time; if one is active, poll its run ID with fiji_command_run_status before starting another. Commands that need an image generally use Fiji's active image, so verify the intended image is active before running when multiple images are open. Returns command status, environment impact, and log output observed during the operation." },
		name = "fiji_command_run" )
	public String runCommand(@P(name = "command_id", value = "Command ID from fiji_command_search") String commandId) {
		EnvironmentCapture capture = null;
		CommandExecution execution = null;
		try {
			if (commandId == null || commandId.isBlank()) {
				return jsonError("command_id cannot be null or blank",
					ErrorOptions.with("fiji_command_search", RunningCommandsGuide.ID));
			}

			final String normalizedId = commandId.trim();
			final ModuleInfo moduleInfo = commandRegistry.lookup(normalizedId);
			if (moduleInfo == null) {
				return jsonError("Unknown command_id: " + normalizedId +
					". Search for the command first with fiji_command_search.",
					ErrorOptions.with("fiji_command_search", RunningCommandsGuide.ID));
			}
			if (!isRegisteredModule(moduleInfo)) {
				commandRegistry.evict(normalizedId, moduleInfo);
				return jsonError("Command is no longer available for command_id: " +
					normalizedId + ". Search again with fiji_command_search.",
					ErrorOptions.with("fiji_command_search", RunningCommandsGuide.ID));
			}

			final String menuPath = menuPathOf(moduleInfo);
			final String runID = newRunID();
			execution = new CommandExecution(runID, normalizedId, moduleInfo,
				menuPath);
			executions.start(COMMAND_RUN_CATEGORY, runID, execution);
			try {
				capture = environmentSnapshotService.capture(PixelChangeTracking.FINAL_SHA256);
				execution.capture = capture;
				// Run the module - this goes through the same path as the search panel
				// and includes automatic recorder integration.
				execution.future = moduleService.run(moduleInfo, true);
			}
			catch (final RuntimeException e) {
				executions.remove(runID);
				if (capture != null) return commandError(execution, capture.finish(),
					e.getMessage());
				throw e;
			}
			startCommandMonitor(execution);
			return awaitCommand(execution);
		}
		catch (final AsyncRunRegistry.RunInProgressException e) {
			return jsonError("A command run is already active. Poll fiji_command_run_status with run_id " +
				e.getActiveRunID() + " before starting another command.", ErrorOptions.withTool(
					"fiji_command_run_status"));
		}
		catch (RuntimeException e) {
			if (capture != null && execution != null) {
				return commandError(execution, capture.finish(), e.getMessage());
			}
			return jsonError("Failed to run fiji_command_run: " + e.getMessage(),
				ErrorOptions.withGuides(RunningCommandsGuide.ID));
		}
	}

	@Tool(value = { "Poll an asynchronous Fiji command run. Returns its current status, environment impact, and any blocking dialog. Continue polling until the command reaches a terminal status." },
		name = "fiji_command_run_status" )
	public String commandRunStatus(@P(name = "run_id", value = "Run ID from fiji_command_run") final String runID) {
		if (runID == null || runID.isBlank()) {
			return jsonError("run_id cannot be null or blank");
		}

		final CommandExecution execution = executions.get(runID);
		if (execution == null) {
			return jsonError("No command run found for run_id: " + runID);
		}
		if (execution.future == null) return startingCommandState(execution);
		return execution.future.isDone() ? finishCommand(execution) : currentCommandState(
			execution, false);
	}

	private String startingCommandState(final CommandExecution execution) {
		final JsonObject result = new JsonObject();
		result.add("executed_command", executedCommandJson(execution));
		result.addProperty("status", "running");
		result.addProperty("run_id", execution.runID);
		ToolRecommendationUtils.addToolRecommendations(result, "fiji_command_run_status");
		return result.toString();
	}

	private void startCommandMonitor(final CommandExecution execution) {
		final Thread monitor = new Thread(() -> {
			try {
				execution.future.get();
			}
			catch (final CancellationException | ExecutionException e) {
				// finishCommand captures the terminal failure.
			}
			catch (final InterruptedException e) {
				Thread.currentThread().interrupt();
				return;
			}
			finishCommand(execution);
		}, "Fiji-command-run-" + execution.runID);
		monitor.setDaemon(true);
		try {
			monitor.start();
		}
		catch (final RuntimeException e) {
			// Status polling can still observe and finalize the run.
		}
	}

	private String awaitCommand(final CommandExecution execution) {
		final long deadline = System.currentTimeMillis() + COMMAND_WAIT_TIMEOUT_MS;
		while (!execution.future.isDone()) {
			if (hasNewDialogs(execution.capture.current())) return currentCommandState(
				execution, false);

			final long remaining = deadline - System.currentTimeMillis();
			if (remaining <= 0) return currentCommandState(execution, true);
			try {
				Thread.sleep(Math.min(COMMAND_POLL_INTERVAL_MS, remaining));
			}
			catch (final InterruptedException e) {
				Thread.currentThread().interrupt();
				return currentCommandState(execution, true);
			}
		}
		return finishCommand(execution);
	}

	private String finishCommand(final CommandExecution execution) {
		synchronized (execution) {
			if (execution.finishedResult != null) return execution.finishedResult;

			String status = "success";
			String error = null;
			try {
				execution.future.get();
			}
			catch (final CancellationException | ExecutionException e) {
				status = "finished_with_errors";
				error = e.getCause() == null ? e.getMessage() : e.getCause().toString();
			}
			catch (final InterruptedException e) {
				Thread.currentThread().interrupt();
				status = "infrastructure_error";
				error = "Interrupted while waiting for command completion";
			}

			waitForUiToSettle();
			final EnvironmentImpact impact = execution.capture.finish();
			execution.finishedResult = commandResult(execution, status, impact, false,
				error);
			executions.complete(execution.runID);
			return execution.finishedResult;
		}
	}

	private String currentCommandState(final CommandExecution execution,
		final boolean waitExpired)
	{
		final EnvironmentImpact impact = execution.capture.current();
		final String status = hasNewDialogs(impact) ? "blocked_by_dialog" : "running";
		return commandResult(execution, status, impact, waitExpired, null);
	}

	private static String newRunID() {
		return UUID.randomUUID().toString().substring(0, 12);
	}

	private static boolean hasNewDialogs(final EnvironmentImpact impact) {
		return !impact.getNewModalDialogs().isEmpty();
	}

	private static String commandResult(final CommandExecution execution,
		final String status, final EnvironmentImpact impact, final boolean waitExpired,
		final String error)
	{
		final JsonObject result = new JsonObject();
		result.add("executed_command", executedCommandJson(execution));
		result.addProperty("status", status);
		result.addProperty("run_id", execution.runID);
		if (waitExpired) result.addProperty("wait_expired", true);
		if (error != null && !error.isBlank()) result.addProperty("errors", error);
		final JsonObject environment = impact.toJson();
		if (environment.size() > 0) result.add("environment_impact", environment);
		if ("blocked_by_dialog".equals(status)) ToolRecommendationUtils
			.addToolRecommendations(result, "fiji_ui_dialog_respond", "fiji_ui_dialog_close");
		else if ("running".equals(status)) ToolRecommendationUtils
			.addToolRecommendations(result, "fiji_command_run_status");
		else if (hasNewDialogs(impact)) ToolRecommendationUtils.addToolRecommendations(result,
			"fiji_ui_dialog_respond", "fiji_ui_dialog_close");
		if (hasErrorLog(environment)) ToolRecommendationUtils.addGuideRecommendations(
			result, RunningCommandsGuide.ID);
		return result.toString();
	}

	private static JsonObject executedCommandJson(
		final CommandExecution execution)
	{
		final JsonObject command = new JsonObject();
		command.addProperty("command_id", execution.commandID);
		final String title = execution.moduleInfo.getTitle();
		if (title != null && !title.isEmpty()) {
			command.addProperty("name", title);
		}
		if (execution.menuPath != null && !execution.menuPath.isEmpty()) {
			command.addProperty("menu_path", execution.menuPath);
		}
		return command;
	}

	private static void waitForUiToSettle() {
		try {
			Thread.sleep(UI_SETTLE_DELAY_MS);
		}
		catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static final class CommandExecution {
		private final String runID;
		private final String commandID;
		private final ModuleInfo moduleInfo;
		private final String menuPath;
		private volatile Future<Module> future;
		private volatile EnvironmentCapture capture;
		private String finishedResult;

		private CommandExecution(final String runID, final String commandID,
			final ModuleInfo moduleInfo, final String menuPath)
		{
			this.runID = runID;
			this.commandID = commandID;
			this.moduleInfo = moduleInfo;
			this.menuPath = menuPath;
		}
	}

	/**
	 * Session-scoped bidirectional map between runnable {@link ModuleInfo}
	 * instances and opaque {@code command_id} tokens. Uses object identity
	 * because SciJava module identifiers and menu paths are not unique across
	 * ImageJ 1.x legacy commands.
	 */
	private static final class CommandRegistry {
		private final Map<ModuleInfo, String> idsByModule = new IdentityHashMap<>();
		private final Map<String, ModuleInfo> modulesById = new HashMap<>();
		private int nextId = 1;

		synchronized String idFor(final ModuleInfo info) {
			String id = idsByModule.get(info);
			if (id == null) {
				id = COMMAND_ID_PREFIX + nextId++;
				idsByModule.put(info, id);
				modulesById.put(id, info);
			}
			return id;
		}

		synchronized ModuleInfo lookup(final String commandId) {
			return modulesById.get(commandId);
		}

		synchronized void evict(final String commandId, final ModuleInfo info) {
			if (modulesById.get(commandId) == info) {
				modulesById.remove(commandId);
				idsByModule.remove(info);
			}
		}
	}

	private boolean isRegisteredModule(final ModuleInfo target) {
		final List<ModuleInfo> modules = moduleService.getModules();
		if (modules == null) return false;
		for (final ModuleInfo candidate : modules) {
			if (candidate == target) return true;
		}
		return false;
	}

	private static String menuPathOf(final ModuleInfo info) {
		if (info == null || info.getMenuPath() == null ||
			info.getMenuPath().isEmpty())
		{
			return null;
		}
		return info.getMenuPath().getMenuString(true);
	}

	static boolean hasErrorLog(final JsonObject environment) {
		if (hasText(environment, "console_stderr")) return true;
		return hasDiagnosticText(environment, "imagej_log") || hasDiagnosticText(
			environment, "scijava_log");
	}

	private static boolean hasText(final JsonObject environment, final String key) {
		return environment.has(key) && !environment.get(key).getAsString().isBlank();
	}

	private static boolean hasDiagnosticText(final JsonObject environment,
		final String key)
	{
		if (!hasText(environment, key)) return false;
		final String log = environment.get(key).getAsString().toLowerCase(Locale.ROOT);
		return log.contains("error") || log.contains("exception") || log.contains(
			"syntax") || log.contains("traceback");
	}

	static String commandError(final CommandExecution execution,
		final EnvironmentImpact impact, final String diagnostic)
	{
		final JsonObject result = new JsonObject();
		result.add("executed_command", executedCommandJson(execution));
		result.addProperty("status", "infrastructure_error");
		if (diagnostic != null && !diagnostic.isBlank()) result.addProperty("diagnostic",
			diagnostic);
		final JsonObject environment = impact.toJson();
		if (environment.size() > 0) result.add("environment_impact", environment);
		ToolRecommendationUtils.addGuideRecommendations(result,
			RunningCommandsGuide.ID);
		return result.toString();
	}

	/**
	 * Searches available Fiji commands and assigns session-scoped
	 * {@code command_id} values to runnable menu-backed matches.
	 *
	 * @param query search term to match against command names and menus
	 * @return JSON string listing matching commands and any runnable
	 *         {@code command_id} handles, or an error payload
	 */
	@Tool(value = { "Search for available ImageJ commands, sorted by descending relevance. Returns matching command names, menu paths, and a command_id for each runnable command to pass to fiji_command_run." },
		name = "fiji_command_search" )
	public String searchCommands(@P(name = "query", value = "Term to match against command names") String query) {
		try {
			if (query == null || query.trim().isEmpty()) {
				return jsonError("Search query cannot be empty");
			}

			// Collect results with a timeout
			List<SearchResult> results = Collections.synchronizedList(
				new ArrayList<>());
			CountDownLatch searchComplete = new CountDownLatch(1);

			SearchListener listener = event -> {
				// Process results from this search event
				for (SearchResult result : event.results()) {
					if (results.size() < MAX_RESULTS) {
						results.add(result);
					}
					searchComplete.countDown();
				}
			};

			// Save state of all searchers by class
			Map<Searcher, Boolean> originalState = new HashMap<>();
			List<Searcher> allSearchers = pluginService.createInstancesOfType(
				Searcher.class);
			for (Searcher searcher : allSearchers) {
				originalState.put(searcher, searchService.enabled(searcher));
			}

			try {
				// Disable all except ModuleSearcher
				for (Searcher searcher : allSearchers) {
					searchService.setEnabled(searcher,
						searcher instanceof ModuleSearcher);
				}

				// Start the search operation
				SearchOperation operation = searchService.search(listener);
				operation.search(query);

				// Wait for results with timeout (2 seconds should be plenty)
				searchComplete.await(2, TimeUnit.SECONDS);
				operation.terminate();

			}
			finally {
				// Restore original state
				for (Map.Entry<Searcher, Boolean> entry : originalState.entrySet()) {
					searchService.setEnabled(entry.getKey(), entry.getValue());
				}
			}

			JsonArray commands = new JsonArray();
			boolean hasRunnableCommand = false;
			for (SearchResult result : results) {
				if (result instanceof ModuleSearchResult msr) {
					final JsonObject command = formatModuleResult(msr);
					commands.add(command);
					if (command.has("command_id")) hasRunnableCommand = true;
				}
			}

			JsonObject searchResult = new JsonObject();
			searchResult.addProperty("search_name", query);
			searchResult.add("commands", commands);
			if (hasRunnableCommand) ToolRecommendationUtils.addToolRecommendations(searchResult,
				"fiji_command_run");
			return searchResult.toString();
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return jsonError("Failed to run fiji_command_search: Search interrupted");
		}
		catch (RuntimeException e) {
			return jsonError("Failed to run fiji_command_search: " + e.getMessage());
		}
	}

	private JsonObject formatModuleResult(final ModuleSearchResult msr) {
		final JsonObject command = new JsonObject();
		final ModuleInfo info = msr.info();
		final String menuPath = menuPathOf(info);

		if (menuPath != null) {
			command.addProperty("command_id", commandRegistry.idFor(info));
		}

		command.addProperty("name", msr.name());

		if (menuPath != null) {
			command.addProperty("menu_path", menuPath);
			if (info.getMenuPath().getLeaf() != null &&
				info.getMenuPath().getLeaf().getAccelerator() != null)
			{
				command.addProperty("shortcut", info.getMenuPath().getLeaf()
					.getAccelerator().toString());
			}
		}

		return command;
	}
}
