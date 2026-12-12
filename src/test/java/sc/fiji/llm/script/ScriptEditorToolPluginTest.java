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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import java.awt.GraphicsEnvironment;
import java.lang.reflect.Field;
import java.util.Map;

import javax.swing.SwingUtilities;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.scijava.Context;
import org.scijava.ui.swing.script.EditorPane;
import org.scijava.ui.swing.script.TextEditor;
import org.scijava.ui.swing.script.TextEditorTab;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.service.tool.ToolExecutor;
import sc.fiji.llm.Setup;
import sc.fiji.llm.ui.TextEditorUtils;

public class ScriptEditorToolPluginTest {

	private static Context context;

	@BeforeClass
	public static void setUpContext() {
		if (!GraphicsEnvironment.isHeadless()) {
			context = Setup.context();
		}
	}

	@AfterClass
	public static void tearDownContext() {
		if (context != null) {
			Setup.dispose(context);
			context = null;
		}
	}

	@Test
	public void testCreateScriptToolSchemaHasOptionalParameters() {
		final ScriptEditorToolPlugin plugin = new ScriptEditorToolPlugin();
		final ToolSpecification spec = findTool(plugin, "fiji_script_create")
			.getKey();
		final JsonObjectSchema params = spec.parameters();
		assertNotNull(params);
		assertTrue(params.properties().containsKey("script_name"));
		assertTrue(params.properties().containsKey("content"));
		assertTrue(params.required() == null || params.required().isEmpty());
	}

	@Test
	public void testOptionalCreateParameterHelpers() {
		assertNull(ScriptEditorToolPlugin.normalizeOptionalScriptName(null));
		assertNull(ScriptEditorToolPlugin.normalizeOptionalScriptName(""));
		assertNull(ScriptEditorToolPlugin.normalizeOptionalScriptName("   "));
		assertEquals("analysis.groovy", ScriptEditorToolPlugin
			.normalizeOptionalScriptName("  analysis.groovy  "));

		assertFalse(ScriptEditorToolPlugin.hasInitialContent(null));
		assertFalse(ScriptEditorToolPlugin.hasInitialContent(""));
		assertTrue(ScriptEditorToolPlugin.hasInitialContent("println 1"));

		assertEquals(1, ScriptEditorToolPlugin.countLines("println 1"));
		assertEquals(2, ScriptEditorToolPlugin.countLines("a\nb"));
		assertEquals(3, ScriptEditorToolPlugin.countLines("a\r\nb\r\n"));
	}

	@Test(timeout = 10000)
	public void testCreateScriptWithOptionalNameAndContent() throws Exception {
		assumeFalse(GraphicsEnvironment.isHeadless());
		final TextEditor[] holder = new TextEditor[1];
		try {
			final ScriptEditorToolPlugin plugin = new ScriptEditorToolPlugin();
			context.inject(plugin);
			final ToolExecutor executor = findTool(plugin, "fiji_script_create")
				.getValue();

			SwingUtilities.invokeAndWait(() -> {
				final TextEditor editor = new TextEditor(context);
				editor.setVisible(true);
				TextEditorUtils.recordLastFocusedEditor(editor);
				holder[0] = editor;
			});

			final JsonObject blank = execute(executor, "{}");
			assertTrue(blank.get("is_active").getAsBoolean());
			assertFalse(blank.has("total_lines"));
			final String firstId = blank.get("script_id").getAsString();

			final JsonObject namedAndPopulated = execute(executor,
				"{\"script_name\":\"  demo.ijm  \",\"content\":\"print(\\\"a\\\");\\nprint(\\\"b\\\");\"}");
			assertEquals(firstId, namedAndPopulated.get("script_id").getAsString());
			assertEquals("demo.ijm", namedAndPopulated.get("script_name")
				.getAsString());
			assertTrue(namedAndPopulated.get("is_active").getAsBoolean());
			assertEquals(2, namedAndPopulated.get("total_lines").getAsInt());
			assertEquals("print(\"a\");\nprint(\"b\");", readContent(plugin));

			final JsonObject secondTab = execute(executor,
				"{\"script_name\":\"notes.txt\",\"content\":\"line 1\\nline 2\"}");
			final String secondId = secondTab.get("script_id").getAsString();
			assertNotEquals(firstId, secondId);
			assertEquals("notes.txt", secondTab.get("script_name").getAsString());
			assertEquals(2, secondTab.get("total_lines").getAsInt());
			assertEquals("line 1\nline 2", readContent(plugin));

			final JsonObject blankFromEmptyArgs = execute(executor,
				"{\"script_name\":\"   \",\"content\":\"\"}");
			final String thirdId = blankFromEmptyArgs.get("script_id").getAsString();
			assertNotEquals(secondId, thirdId);
			assertFalse(blankFromEmptyArgs.has("total_lines"));
			assertEquals("", readContent(plugin));
		}
		finally {
			if (holder[0] != null) {
				SwingUtilities.invokeAndWait(() -> {
					clearUnsavedState(holder[0]);
					holder[0].setVisible(false);
					holder[0].dispose();
					TextEditor.instances.remove(holder[0]);
				});
			}
		}
	}

	private static void clearUnsavedState(final TextEditor editor) {
		try {
			final Field modifyCount = EditorPane.class.getDeclaredField(
				"modifyCount");
			modifyCount.setAccessible(true);
			for (int i = 0;; i++) {
				final TextEditorTab tab = editor.getTab(i);
				if (tab == null) break;
				modifyCount.setInt(tab.getEditorPane(), 0);
			}
		}
		catch (final IndexOutOfBoundsException e) {
			// All tabs cleared.
		}
		catch (final ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	private static Map.Entry<ToolSpecification, ToolExecutor> findTool(
		final ScriptEditorToolPlugin plugin, final String name)
	{
		return plugin.getTools().entrySet().stream()
			.filter(entry -> name.equals(entry.getKey().name()))
			.findFirst().orElseThrow();
	}

	private static JsonObject execute(final ToolExecutor executor,
		final String arguments)
	{
		final ToolExecutionRequest request = ToolExecutionRequest.builder()
			.name("fiji_script_create")
			.arguments(arguments)
			.build();
		return JsonParser.parseString(executor.execute(request, null))
			.getAsJsonObject();
	}

	private static String readContent(final ScriptEditorToolPlugin plugin) {
		return JsonParser.parseString(plugin.readScript()).getAsJsonObject()
			.getAsJsonObject("read_content").get("content").getAsString();
	}
}
