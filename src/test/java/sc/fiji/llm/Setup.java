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
package sc.fiji.llm;

import org.scijava.Context;
import org.scijava.launcher.ReflectionUnlocker;

import sc.fiji.llm.mcp.MCPService;

/**
 * Helper class for setting up full SciJava {@link Context}s with ImageJ Legacy
 * support in Java 17+. Intended for Maven integration tests ({@code *IT});
 * unit tests ({@code *Test}) should create narrow contexts with only the
 * services they need.
 */
public final class Setup {

	static {
		// NB: Necessary for ImageJ Legacy support in Java 17+.
		ReflectionUnlocker.unlockAll();
	}

	/**
	 * Creates a full test context without launching the MCP server or mutating
	 * host user preferences.
	 *
	 * @return a new SciJava context
	 */
	public static synchronized Context context() {
		final String previous = System.getProperty(MCPService.LAUNCH_ON_START_KEY);
		System.setProperty(MCPService.LAUNCH_ON_START_KEY, "false");
		try {
			return new Context();
		}
		finally {
			if (previous == null) {
				System.clearProperty(MCPService.LAUNCH_ON_START_KEY);
			}
			else {
				System.setProperty(MCPService.LAUNCH_ON_START_KEY, previous);
			}
		}
	}

	/**
	 * Disposes a test context created by {@link #context()}.
	 *
	 * @param context the test context to dispose
	 */
	public static void dispose(final Context context) {
		if (context != null) {
			context.dispose();
		}
	}
}
