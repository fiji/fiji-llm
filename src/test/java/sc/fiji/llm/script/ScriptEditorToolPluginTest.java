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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Map;

import org.junit.Test;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.service.tool.ToolExecutor;

/**
 * Unit tests for {@link ScriptEditorToolPlugin} schemas and parameter helpers.
 * Tests that open a visible {@code TextEditor} live in
 * {@link ScriptEditorToolPluginIT}.
 */
public class ScriptEditorToolPluginTest {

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

	private static Map.Entry<ToolSpecification, ToolExecutor> findTool(
		final ScriptEditorToolPlugin plugin, final String name)
	{
		return plugin.getTools().entrySet().stream()
			.filter(entry -> name.equals(entry.getKey().name()))
			.findFirst().orElseThrow();
	}
}
