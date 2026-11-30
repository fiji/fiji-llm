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
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

public class SystemInfoToolPluginTest {

	@Rule
	public final TemporaryFolder tempFolder = new TemporaryFolder();

	@Test
	public void testReadsActiveAndInactiveUpdateSitesFromLocalDb()
		throws Exception
	{
		final File appDir = tempFolder.newFolder("fiji-app");
		writeDbXmlGz(appDir, """
			<?xml version="1.0" encoding="UTF-8"?>
			<pluginRecords>
			  <update-site name="Fiji-Latest" url="https://sites.imagej.net/Fiji/" timestamp="20260101000000"/>
			  <update-site name="Fiji-chat" url="https://sites.imagej.net/Fiji-chat/" timestamp="20260102000000"/>
			  <disabled-update-site name="ImageJ" url="https://update.imagej.net/" timestamp="20250101000000"/>
			  <disabled-update-site name="Java-8" url="https://sites.imagej.net/Java-8/" timestamp="20250101000000"/>
			</pluginRecords>
			""");

		final JsonArray activeOnly = SystemInfoToolPlugin.readUpdateSites(appDir,
			null, true);
		final Map<String, JsonObject> activeMap = indexByName(activeOnly);
		assertEquals(2, activeMap.size());
		assertTrue(activeMap.get("Fiji-Latest").get("active").getAsBoolean());
		assertEquals("https://sites.imagej.net/Fiji/", activeMap.get("Fiji-Latest")
			.get("url").getAsString());
		assertTrue(activeMap.get("Fiji-chat").get("active").getAsBoolean());
		assertEquals("https://sites.imagej.net/Fiji-chat/", activeMap.get(
			"Fiji-chat").get("url").getAsString());

		final JsonArray allSites = SystemInfoToolPlugin.readUpdateSites(appDir,
			null, false);
		final Map<String, JsonObject> allMap = indexByName(allSites);
		assertEquals(4, allMap.size());
		assertTrue(allMap.get("Fiji-Latest").get("active").getAsBoolean());
		assertTrue(allMap.get("Fiji-chat").get("active").getAsBoolean());
		assertFalse(allMap.get("ImageJ").get("active").getAsBoolean());
		assertEquals("https://update.imagej.net/", allMap.get("ImageJ").get("url")
			.getAsString());
		assertFalse(allMap.get("Java-8").get("active").getAsBoolean());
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

		final JsonArray allSites = SystemInfoToolPlugin.readUpdateSites(appDir,
			null, false);
		assertEquals(1, allSites.size());
		assertEquals("Fiji-Latest", allSites.get(0).getAsJsonObject().get("name")
			.getAsString());
	}

	@Test
	public void testReturnsEmptyArrayWhenDbFileIsAbsentOrDirectoryIsNull()
		throws Exception
	{
		final File emptyDir = tempFolder.newFolder("no-db");
		assertEquals(0, SystemInfoToolPlugin.readUpdateSites(emptyDir, null, true)
			.size());
		assertEquals(0, SystemInfoToolPlugin.readUpdateSites(emptyDir, null, false)
			.size());
		assertEquals(0, SystemInfoToolPlugin.readUpdateSites(null, null, false)
			.size());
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
