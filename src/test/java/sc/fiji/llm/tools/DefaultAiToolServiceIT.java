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
package sc.fiji.llm.tools;

import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.scijava.Context;

import dev.langchain4j.agent.tool.ToolSpecification;
import sc.fiji.llm.Setup;

/**
 * Integration tests for {@link DefaultAiToolService} that discover every
 * {@link AiToolPlugin} in a full SciJava context.
 */
public class DefaultAiToolServiceIT {

	private static Context context;

	@BeforeClass
	public static void setUpContext() {
		context = Setup.context();
	}

	@AfterClass
	public static void disposeContext() {
		Setup.dispose(context);
		context = null;
	}

	/**
	 * Without {@code @P(name = ...)}, LangChain4j names parameters after the
	 * Java parameters, which are {@code arg0}, {@code arg1}, etc. unless
	 * compiled with {@code -parameters}.
	 */
	@Test
	public void testToolParametersHaveSnakeCaseNames() {
		final AiToolService service = context.getService(AiToolService.class);
		final List<String> badNames = new ArrayList<>();
		for (final ToolSpecification spec : service.getToolsWithExecutors()
			.keySet())
		{
			if (spec.parameters() == null) continue;
			for (final String param : spec.parameters().properties().keySet()) {
				if (!param.matches("[a-z][a-z0-9]*(_[a-z0-9]+)*") || param.matches(
					"arg[0-9]+"))
				{
					badNames.add(spec.name() + "." + param);
				}
			}
		}
		assertTrue("Tool parameters need @P(name = ...): " + badNames, badNames
			.isEmpty());
	}
}
