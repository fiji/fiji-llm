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
package sc.fiji.llm.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.util.LinkedHashMap;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.scijava.Cancelable;
import org.scijava.Context;
import org.scijava.command.CommandInfo;
import org.scijava.command.CommandService;
import org.scijava.module.Module;
import org.scijava.module.ModuleService;

/**
 * Unit tests for the API key vault commands. Tests that read and write real
 * vault files live in {@link DefaultAPIKeyServiceIT}.
 */
public class DefaultAPIKeyServiceTest {

	private static Context context;

	@BeforeClass
	public static void setUpContext() {
		context = new Context(CommandService.class, ModuleService.class,
			APIKeyService.class);
	}

	@AfterClass
	public static void tearDownContext() {
		context.dispose();
	}

	@Test
	public void testPasswordInputDynamicCommandRunsThroughModuleService()
		throws Exception
	{
		final CommandInfo commandInfo = context.getService(CommandService.class)
			.getCommand(VaultPasswordInputCommand.class);
		final LinkedHashMap<String, Object> inputs = new LinkedHashMap<>();
		inputs.put("creatingVault", true);
		inputs.put("masterPassword", "test-password");
		inputs.put("confirmation", "test-password");
		final Module module = context.getService(ModuleService.class).run(commandInfo,
			false, inputs).get();

		assertEquals("test-password", module.getInput("masterPassword"));
		assertFalse(((Cancelable) module).isCanceled());
		module.setInput("masterPassword", "");
		module.setInput("confirmation", "");
	}
}
