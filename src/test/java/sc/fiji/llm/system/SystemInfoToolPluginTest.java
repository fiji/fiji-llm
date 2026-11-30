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
package sc.fiji.llm.system;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.scijava.app.App;
import org.scijava.app.AppService;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.service.tool.ToolExecutor;

public class SystemInfoToolPluginTest {

	@Rule
	public final TemporaryFolder tempFolder = new TemporaryFolder();

	@Test
	public void testListUpdateSitesToolSchemaHasOptionalParameters() {
		final SystemInfoToolPlugin plugin = new SystemInfoToolPlugin();
		final ToolSpecification spec = findTool(plugin,
			"fiji_system_list_update_sites").getKey();
		final JsonObjectSchema params = spec.parameters();
		assertNotNull(params);
		assertTrue(params.properties().containsKey("active_only"));
		assertTrue(params.properties().containsKey("name_filter"));
		assertTrue(params.required() == null || params.required().isEmpty());
	}

	@Test
	public void testListUpdateSitesDefaultsToActiveOnlyAndSupportsFiltering()
		throws Exception
	{
		final File appDir = tempFolder.newFolder("fiji-app");
		writeDbXmlGz(appDir, """
			<?xml version="1.0" encoding="UTF-8"?>
			<pluginRecords>
			  <update-site name="Fiji-Latest" url="https://sites.imagej.net/Fiji/" timestamp="20260101000000"/>
			  <update-site name="Fiji-chat" url="https://sites.imagej.net/Fiji-chat/" timestamp="20260102000000"/>
			  <disabled-update-site name="ImageJ" url="https://update.imagej.net/" timestamp="20250101000000"/>
			  <disabled-update-site name="StarDist" url="https://sites.imagej.net/StarDist/" timestamp="20250101000000"/>
			</pluginRecords>
			""");

		final SystemInfoToolPlugin plugin = pluginForDirectory(appDir);
		final ToolExecutor executor = findTool(plugin,
			"fiji_system_list_update_sites").getValue();

		final JsonObject defaultResult = execute(executor, "{}");
		assertTrue(defaultResult.get("active_only").getAsBoolean());
		assertFalse(defaultResult.has("name_filter"));
		assertEquals(4, defaultResult.get("total_update_sites").getAsInt());
		final Map<String, JsonObject> activeMap = indexByName(defaultResult
			.getAsJsonArray("update_sites"));
		assertEquals(2, activeMap.size());
		assertTrue(activeMap.get("Fiji-Latest").get("active").getAsBoolean());
		assertEquals("https://sites.imagej.net/Fiji/", activeMap.get("Fiji-Latest")
			.get("url").getAsString());
		assertTrue(activeMap.get("Fiji-chat").get("active").getAsBoolean());

		final JsonObject allResult = execute(executor, "{\"active_only\":false}");
		assertFalse(allResult.get("active_only").getAsBoolean());
		assertFalse(allResult.has("name_filter"));
		assertEquals(4, allResult.get("total_update_sites").getAsInt());
		final Map<String, JsonObject> allMap = indexByName(allResult.getAsJsonArray(
			"update_sites"));
		assertEquals(4, allMap.size());
		assertFalse(allMap.get("ImageJ").get("active").getAsBoolean());
		assertFalse(allMap.get("StarDist").get("active").getAsBoolean());

		final JsonObject activeFiltered = execute(executor,
			"{\"name_filter\":\"  CHAT  \"}");
		assertTrue(activeFiltered.get("active_only").getAsBoolean());
		assertEquals("CHAT", activeFiltered.get("name_filter").getAsString());
		assertEquals(4, activeFiltered.get("total_update_sites").getAsInt());
		final JsonArray activeFilteredSites = activeFiltered.getAsJsonArray(
			"update_sites");
		assertEquals(1, activeFilteredSites.size());
		assertEquals("Fiji-chat", activeFilteredSites.get(0).getAsJsonObject().get(
			"name").getAsString());

		final JsonObject inactiveUnderDefault = execute(executor,
			"{\"name_filter\":\"stardist\"}");
		assertTrue(inactiveUnderDefault.get("active_only").getAsBoolean());
		assertEquals("stardist", inactiveUnderDefault.get("name_filter")
			.getAsString());
		assertEquals(4, inactiveUnderDefault.get("total_update_sites").getAsInt());
		assertEquals(0, inactiveUnderDefault.getAsJsonArray("update_sites").size());

		final JsonObject inactiveWithOverride = execute(executor,
			"{\"active_only\":false,\"name_filter\":\"stardist\"}");
		assertFalse(inactiveWithOverride.get("active_only").getAsBoolean());
		assertEquals("stardist", inactiveWithOverride.get("name_filter")
			.getAsString());
		final JsonArray starDistSites = inactiveWithOverride.getAsJsonArray(
			"update_sites");
		assertEquals(1, starDistSites.size());
		assertEquals("StarDist", starDistSites.get(0).getAsJsonObject().get("name")
			.getAsString());
		assertFalse(starDistSites.get(0).getAsJsonObject().get("active")
			.getAsBoolean());

		final JsonObject blankFilter = execute(executor,
			"{\"active_only\":true,\"name_filter\":\"   \"}");
		assertFalse(blankFilter.has("name_filter"));
		assertEquals(2, blankFilter.getAsJsonArray("update_sites").size());

		final JsonObject systemInfo = JsonParser.parseString(plugin
			.readSystemInfo()).getAsJsonObject();
		assertEquals(2, systemInfo.getAsJsonArray("active_update_sites").size());
	}

	@Test
	public void testDoesNotIncludePhantomDefaultSiteWhenOmittedFromDb()
		throws Exception
	{
		final File appDir = tempFolder.newFolder("custom-fiji");
		writeDbXmlGz(appDir, """
			<?xml version="1.0" encoding="UTF-8"?>
			<pluginRecords>
			  <update-site name="Fiji-Latest" url="https://sites.imagej.net/Fiji/" timestamp="20260101000000"/>
			</pluginRecords>
			""");

		final ToolExecutor executor = findTool(pluginForDirectory(appDir),
			"fiji_system_list_update_sites").getValue();
		final JsonObject result = execute(executor, "{\"active_only\":false}");
		assertEquals(1, result.get("total_update_sites").getAsInt());
		final JsonArray allSites = result.getAsJsonArray("update_sites");
		assertEquals(1, allSites.size());
		assertEquals("Fiji-Latest", allSites.get(0).getAsJsonObject().get("name")
			.getAsString());
	}

	@Test
	public void testReturnsEmptyArrayWhenDbFileIsAbsentOrDirectoryIsNull()
		throws Exception
	{
		final File emptyDir = tempFolder.newFolder("no-db");
		final ToolExecutor emptyExecutor = findTool(pluginForDirectory(emptyDir),
			"fiji_system_list_update_sites").getValue();
		final JsonObject emptyActive = execute(emptyExecutor, "{}");
		assertEquals(0, emptyActive.getAsJsonArray("update_sites").size());
		assertEquals(0, emptyActive.get("total_update_sites").getAsInt());
		assertTrue(emptyActive.get("active_only").getAsBoolean());

		final JsonObject emptyAll = execute(emptyExecutor,
			"{\"active_only\":false}");
		assertEquals(0, emptyAll.getAsJsonArray("update_sites").size());
		assertEquals(0, emptyAll.get("total_update_sites").getAsInt());
		assertFalse(emptyAll.get("active_only").getAsBoolean());

		final ToolExecutor nullDirExecutor = findTool(new SystemInfoToolPlugin(),
			"fiji_system_list_update_sites").getValue();
		final JsonObject nullDirResult = execute(nullDirExecutor,
			"{\"active_only\":false}");
		assertEquals(0, nullDirResult.getAsJsonArray("update_sites").size());
		assertEquals(0, nullDirResult.get("total_update_sites").getAsInt());
	}

	private static SystemInfoToolPlugin pluginForDirectory(final File appDir)
		throws Exception
	{
		final App app = (App) Proxy.newProxyInstance(App.class.getClassLoader(),
			new Class<?>[] { App.class }, (proxy, method, args) -> {
				if ("getBaseDirectory".equals(method.getName())) return appDir;
				if ("getVersion".equals(method.getName())) return "2.18.0";
				return null;
			});
		final AppService appService = (AppService) Proxy.newProxyInstance(
			AppService.class.getClassLoader(), new Class<?>[] { AppService.class },
			(proxy, method, args) -> "getApp".equals(method.getName()) ? app : null);
		final SystemInfoToolPlugin plugin = new SystemInfoToolPlugin();
		final Field field = SystemInfoToolPlugin.class.getDeclaredField(
			"appService");
		field.setAccessible(true);
		field.set(plugin, appService);
		return plugin;
	}

	private static Map.Entry<ToolSpecification, ToolExecutor> findTool(
		final SystemInfoToolPlugin plugin, final String name)
	{
		return plugin.getTools().entrySet().stream()
			.filter(entry -> name.equals(entry.getKey().name()))
			.findFirst().orElseThrow();
	}

	private static JsonObject execute(final ToolExecutor executor,
		final String arguments)
	{
		final ToolExecutionRequest request = ToolExecutionRequest.builder()
			.name("fiji_system_list_update_sites")
			.arguments(arguments)
			.build();
		return JsonParser.parseString(executor.execute(request, null))
			.getAsJsonObject();
	}

	private static void writeDbXmlGz(final File appDir, final String xml)
		throws IOException
	{
		final File dbFile = new File(appDir, "db.xml.gz");
		try (GZIPOutputStream out = new GZIPOutputStream(new FileOutputStream(
			dbFile)))
		{
			out.write(xml.getBytes(StandardCharsets.UTF_8));
		}
	}

	private static Map<String, JsonObject> indexByName(final JsonArray array) {
		final Map<String, JsonObject> map = new LinkedHashMap<>();
		for (final JsonElement element : array) {
			final JsonObject obj = element.getAsJsonObject();
			map.put(obj.get("name").getAsString(), obj);
		}
		return map;
	}
}
