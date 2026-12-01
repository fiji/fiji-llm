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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;
import org.scijava.MenuEntry;
import org.scijava.MenuPath;
import org.scijava.module.AbstractModuleInfo;
import org.scijava.module.Module;
import org.scijava.module.ModuleInfo;
import org.scijava.module.ModuleService;
import org.scijava.plugin.PluginService;
import org.scijava.search.SearchEvent;
import org.scijava.search.SearchListener;
import org.scijava.search.SearchOperation;
import org.scijava.search.SearchResult;
import org.scijava.search.SearchService;
import org.scijava.search.Searcher;
import org.scijava.search.module.ModuleSearchResult;
import org.scijava.search.module.ModuleSearcher;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.service.tool.ToolExecutor;
import sc.fiji.llm.execution.EnvironmentSnapshotService;
import sc.fiji.llm.execution.EnvironmentSnapshotService.EnvironmentCapture;
import sc.fiji.llm.execution.EnvironmentSnapshotService.EnvironmentImpact;
import sc.fiji.llm.guidance.workflows.RunningCommandsGuide;
import sc.fiji.llm.ui.AWTDialogUtils;

public class CommandUseToolPluginTest {

	@Test
	public void testCommandRunToolSchemaRequiresCommandId() {
		final CommandUseToolPlugin plugin = new CommandUseToolPlugin();
		final ToolSpecification spec = findTool(plugin, "fiji_command_run")
			.getKey();
		final JsonObjectSchema params = spec.parameters();
		assertNotNull(params);
		assertTrue(params.properties().containsKey("command_id"));
		assertFalse(params.properties().containsKey("menu_path"));
		assertTrue(params.required().contains("command_id"));
	}

	@Test
	public void testSearchAndRunDisambiguatesDuplicateIdsMenusAndTrailingSpaces()
		throws Exception
	{
		final ModuleInfo selectAll = fakeModule("legacy:ij.plugin.Selection",
			"Select All", menu("Edit", "Selection", "Select All"));
		final ModuleInfo selectNone = fakeModule("legacy:ij.plugin.Selection",
			"Select None", menu("Edit", "Selection", "Select None"));
		final ModuleInfo fireLegacy = fakeModule("legacy:ij.plugin.LutLoader",
			"Fire", menu("Image", "Lookup Tables", "Fire"));
		final ModuleInfo fireSciJava = fakeModule(
			"command:net.imagej.lut.FireLUT", "Fire", menu("Image", "Lookup Tables",
				"Fire"));
		final ModuleInfo trailingSpace = fakeModule("legacy:zarr.Import",
			"HDF5/N5/Zarr/OME-NGFF ... ", menu("File", "Import",
				"HDF5/N5/Zarr/OME-NGFF ... "));
		final ModuleInfo nonMenuOp = fakeModule(
			"command:net.imagej.ops.geom.ConvexHull", "Convex Hull Op",
			new MenuPath());

		final List<ModuleInfo> modules = new ArrayList<>(List.of(selectAll,
			selectNone, fireLegacy, fireSciJava, trailingSpace, nonMenuOp));
		final AtomicReference<ModuleInfo> lastRun = new AtomicReference<>();
		final CommandUseToolPlugin plugin = createPlugin(modules, lastRun);
		final ToolExecutor search = findTool(plugin, "fiji_command_search")
			.getValue();
		final ToolExecutor run = findTool(plugin, "fiji_command_run").getValue();

		final JsonObject firstSearch = execute(search, "{\"query\":\"all\"}");
		final JsonArray commands = firstSearch.getAsJsonArray("commands");
		assertEquals(6, commands.size());
		assertTrue(containsString(firstSearch.getAsJsonArray("recommended_tools"),
			"fiji_command_run"));

		final String selectAllId = commands.get(0).getAsJsonObject().get(
			"command_id").getAsString();
		final String selectNoneId = commands.get(1).getAsJsonObject().get(
			"command_id").getAsString();
		final String fireLegacyId = commands.get(2).getAsJsonObject().get(
			"command_id").getAsString();
		final String fireSciJavaId = commands.get(3).getAsJsonObject().get(
			"command_id").getAsString();
		final String trailingSpaceId = commands.get(4).getAsJsonObject().get(
			"command_id").getAsString();
		final JsonObject opEntry = commands.get(5).getAsJsonObject();

		assertNotEquals(selectAllId, selectNoneId);
		assertNotEquals(fireLegacyId, fireSciJavaId);
		assertEquals("Image > Lookup Tables > Fire", commands.get(2)
			.getAsJsonObject().get("menu_path").getAsString());
		assertEquals("Image > Lookup Tables > Fire", commands.get(3)
			.getAsJsonObject().get("menu_path").getAsString());
		assertEquals("File > Import > HDF5/N5/Zarr/OME-NGFF ... ", commands.get(4)
			.getAsJsonObject().get("menu_path").getAsString());
		assertFalse(opEntry.has("command_id"));
		assertFalse(opEntry.has("menu_path"));
		assertEquals("Convex Hull Op", opEntry.get("name").getAsString());

		final JsonObject secondSearch = execute(search, "{\"query\":\"all\"}");
		final JsonArray secondCommands = secondSearch.getAsJsonArray("commands");
		assertEquals(selectAllId, secondCommands.get(0).getAsJsonObject().get(
			"command_id").getAsString());
		assertEquals(fireSciJavaId, secondCommands.get(3).getAsJsonObject().get(
			"command_id").getAsString());

		final JsonObject runSelectNone = execute(run, "{\"command_id\":\"" +
			selectNoneId + "\"}");
		assertSame(selectNone, lastRun.get());
		assertEquals("success", runSelectNone.get("status").getAsString());
		assertEquals(selectNoneId, runSelectNone.getAsJsonObject(
			"executed_command").get("command_id").getAsString());
		assertEquals("Edit > Selection > Select None", runSelectNone
			.getAsJsonObject("executed_command").get("menu_path").getAsString());

		final JsonObject runFireSciJava = execute(run, "{\"command_id\":\" " +
			fireSciJavaId + " \"}");
		assertSame(fireSciJava, lastRun.get());
		assertEquals("success", runFireSciJava.get("status").getAsString());
		assertEquals(fireSciJavaId, runFireSciJava.getAsJsonObject(
			"executed_command").get("command_id").getAsString());

		final JsonObject runTrailingSpace = execute(run, "{\"command_id\":\"" +
			trailingSpaceId + "\"}");
		assertSame(trailingSpace, lastRun.get());
		assertEquals("success", runTrailingSpace.get("status").getAsString());
		assertEquals("File > Import > HDF5/N5/Zarr/OME-NGFF ... ", runTrailingSpace
			.getAsJsonObject("executed_command").get("menu_path").getAsString());
	}

	@Test
	public void testSearchWithOnlyNonMenuModulesOmitsRunRecommendation()
		throws Exception
	{
		final ModuleInfo nonMenuOp = fakeModule(
			"command:net.imagej.ops.geom.ConvexHull", "Convex Hull Op",
			new MenuPath());
		final CommandUseToolPlugin plugin = createPlugin(List.of(nonMenuOp),
			new AtomicReference<>());
		final ToolExecutor search = findTool(plugin, "fiji_command_search")
			.getValue();

		final JsonObject result = execute(search, "{\"query\":\"convex\"}");
		final JsonArray commands = result.getAsJsonArray("commands");
		assertEquals(1, commands.size());
		assertFalse(commands.get(0).getAsJsonObject().has("command_id"));
		assertFalse(result.has("recommended_tools"));
	}

	@Test
	public void testRunCommandRejectsBlankUnknownAndRemovedCommandIds()
		throws Exception
	{
		final ModuleInfo blur = fakeModule("legacy:ij.plugin.filter.GaussianBlur",
			"Gaussian Blur...", menu("Process", "Filters", "Gaussian Blur..."));
		final List<ModuleInfo> modules = new ArrayList<>(List.of(blur));
		final AtomicReference<ModuleInfo> lastRun = new AtomicReference<>();
		final CommandUseToolPlugin plugin = createPlugin(modules, lastRun);
		final ToolExecutor search = findTool(plugin, "fiji_command_search")
			.getValue();
		final ToolExecutor run = findTool(plugin, "fiji_command_run").getValue();

		final JsonObject blankError = execute(run, "{\"command_id\":\"   \"}");
		assertTrue(blankError.has("error"));
		assertEquals("fiji_command_search", blankError.get("recommended_tool")
			.getAsString());
		assertTrue(containsGuideRecommendation(blankError.getAsJsonArray(
			"guide_recommendations"), RunningCommandsGuide.ID));

		final JsonObject unknownError = execute(run,
			"{\"command_id\":\"Process > Filters > Gaussian Blur...\"}");
		assertTrue(unknownError.get("error").getAsString().contains(
			"Unknown command_id"));
		assertEquals("fiji_command_search", unknownError.get("recommended_tool")
			.getAsString());

		final JsonObject searchResult = execute(search, "{\"query\":\"blur\"}");
		final String blurId = searchResult.getAsJsonArray("commands").get(0)
			.getAsJsonObject().get("command_id").getAsString();

		modules.clear();
		final JsonObject removedError = execute(run, "{\"command_id\":\"" + blurId +
			"\"}");
		assertTrue(removedError.get("error").getAsString().contains(
			"no longer available"));
		assertEquals("fiji_command_search", removedError.get("recommended_tool")
			.getAsString());
		assertEquals(null, lastRun.get());
	}

	private static CommandUseToolPlugin createPlugin(
		final List<ModuleInfo> modules, final AtomicReference<ModuleInfo> lastRun)
		throws Exception
	{
		final CommandUseToolPlugin plugin = new CommandUseToolPlugin();
		final Searcher moduleSearcher = new ModuleSearcher();

		final PluginService pluginService = (PluginService) Proxy.newProxyInstance(
			PluginService.class.getClassLoader(), new Class<?>[] {
				PluginService.class
			}, (proxy, method, args) -> {
				if ("createInstancesOfType".equals(method.getName())) {
					return List.of(moduleSearcher);
				}
				return defaultValue(method.getReturnType());
			});

		final SearchService searchService = (SearchService) Proxy.newProxyInstance(
			SearchService.class.getClassLoader(), new Class<?>[] {
				SearchService.class
			}, (proxy, method, args) -> {
				if ("enabled".equals(method.getName())) return true;
				if ("search".equals(method.getName())) {
					final SearchListener[] listeners = (SearchListener[]) args[0];
					return new SearchOperation() {

						@Override
						public void terminate() {
						}

						@Override
						public void search(final String text) {
							final List<SearchResult> results = new ArrayList<>();
							for (final ModuleInfo info : modules) {
								results.add(new ModuleSearchResult(info, ""));
							}
							final SearchEvent event = new SearchEvent(moduleSearcher, results,
								false);
							for (final SearchListener listener : listeners) {
								listener.searchCompleted(event);
							}
						}

						@Override
						public void setFuzzy(final boolean fuzzy) {
						}
					};
				}
				return defaultValue(method.getReturnType());
			});

		final ModuleService moduleService = (ModuleService) Proxy.newProxyInstance(
			ModuleService.class.getClassLoader(), new Class<?>[] {
				ModuleService.class
			}, (proxy, method, args) -> {
				if ("getModules".equals(method.getName())) return modules;
				if ("run".equals(method.getName()) && args.length >= 1 &&
					args[0] instanceof ModuleInfo info)
				{
					lastRun.set(info);
					return CompletableFuture.completedFuture((Module) null);
				}
				return defaultValue(method.getReturnType());
			});

		final EnvironmentImpact emptyImpact = new EnvironmentImpact() {

			@Override
			public List<AWTDialogUtils.DialogInfo> getNewModalDialogs() {
				return Collections.emptyList();
			}

			@Override
			public String getImageJLog() {
				return "";
			}

			@Override
			public String getSciJavaLog() {
				return "";
			}

			@Override
			public String getConsoleStdout() {
				return "";
			}

			@Override
			public String getConsoleStderr() {
				return "";
			}

			@Override
			public JsonObject toJson() {
				return new JsonObject();
			}
		};

		final EnvironmentCapture emptyCapture = new EnvironmentCapture() {

			@Override
			public EnvironmentImpact current() {
				return emptyImpact;
			}

			@Override
			public EnvironmentImpact finish() {
				return emptyImpact;
			}

			@Override
			public void close() {
			}
		};

		final EnvironmentSnapshotService snapshotService =
			(EnvironmentSnapshotService) Proxy.newProxyInstance(
				EnvironmentSnapshotService.class.getClassLoader(), new Class<?>[] {
					EnvironmentSnapshotService.class
				}, (proxy, method, args) -> {
					if ("capture".equals(method.getName())) return emptyCapture;
					return defaultValue(method.getReturnType());
				});

		setField(plugin, "pluginService", pluginService);
		setField(plugin, "searchService", searchService);
		setField(plugin, "moduleService", moduleService);
		setField(plugin, "environmentSnapshotService", snapshotService);
		return plugin;
	}

	private static MenuPath menu(final String... segments) {
		final List<MenuEntry> entries = new ArrayList<>(segments.length);
		for (final String segment : segments) {
			entries.add(new MenuEntry(segment));
		}
		return new MenuPath(entries);
	}

	private static ModuleInfo fakeModule(final String identifier,
		final String label, final MenuPath menuPath)
	{
		final AbstractModuleInfo info = new AbstractModuleInfo() {

			@Override
			public String getDelegateClassName() {
				return CommandUseToolPluginTest.class.getName();
			}

			@Override
			public Class<?> loadDelegateClass() {
				return CommandUseToolPluginTest.class;
			}

			@Override
			public Module createModule() {
				throw new UnsupportedOperationException();
			}

			@Override
			public String getIdentifier() {
				return identifier;
			}

			@Override
			public String getLocation() {
				return "";
			}

			@Override
			public String getVersion() {
				return "0";
			}
		};
		info.setLabel(label);
		info.setMenuPath(menuPath);
		return info;
	}

	private static Map.Entry<ToolSpecification, ToolExecutor> findTool(
		final CommandUseToolPlugin plugin, final String toolName)
	{
		for (final Map.Entry<ToolSpecification, ToolExecutor> entry : plugin
			.getTools().entrySet())
		{
			if (toolName.equals(entry.getKey().name())) return entry;
		}
		throw new AssertionError("Tool not found: " + toolName);
	}

	private static JsonObject execute(final ToolExecutor executor,
		final String argumentsJson)
	{
		final ToolExecutionRequest request = ToolExecutionRequest.builder().name(
			"test").arguments(argumentsJson).build();
		return JsonParser.parseString(executor.execute(request, null))
			.getAsJsonObject();
	}

	private static boolean containsString(final JsonArray array,
		final String expected)
	{
		if (array == null) return false;
		for (final JsonElement element : array) {
			if (expected.equals(element.getAsString())) return true;
		}
		return false;
	}

	private static boolean containsGuideRecommendation(final JsonArray array,
		final String guideId)
	{
		if (array == null) return false;
		for (final JsonElement element : array) {
			final JsonObject rec = element.getAsJsonObject();
			if (rec.has("arguments") && guideId.equals(rec.getAsJsonObject(
				"arguments").get("guide_id").getAsString()))
			{
				return true;
			}
		}
		return false;
	}

	private static void setField(final Object target, final String fieldName,
		final Object value) throws Exception
	{
		final Field field = target.getClass().getDeclaredField(fieldName);
		field.setAccessible(true);
		field.set(target, value);
	}

	private static Object defaultValue(final Class<?> returnType) {
		if (!returnType.isPrimitive()) return null;
		if (returnType == boolean.class) return false;
		if (returnType == int.class) return 0;
		if (returnType == long.class) return 0L;
		if (returnType == double.class) return 0.0;
		if (returnType == float.class) return 0.0f;
		if (returnType == short.class) return (short) 0;
		if (returnType == byte.class) return (byte) 0;
		if (returnType == char.class) return '\0';
		return null;
	}
}
