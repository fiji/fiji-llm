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
package sc.fiji.llm.mcp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.scijava.Context;
import org.scijava.log.AbstractLogService;
import org.scijava.log.LogLevel;
import org.scijava.log.LogMessage;
import org.scijava.prefs.PrefService;

import dev.langchain4j.agent.tool.ToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import sc.fiji.llm.Setup;
import sc.fiji.llm.tools.AiToolService;

/**
 * Unit tests for DefaultMCPService that never start the HTTP server. Tests
 * that start Jetty live in {@link DefaultMCPServiceIT}.
 */
public class DefaultMCPServiceTest {

	private static Context context;
	private MCPService mcpService;
	private AiToolService aiToolService;
	private PrefService prefService;

	@BeforeClass
	public static void setUpContext() {
		context = Setup.context();
	}

	@AfterClass
	public static void disposeContext() {
		Setup.dispose(context);
	}

	@Before
	public void setUp() {
		prefService = context.getService(PrefService.class);
		aiToolService = context.getService(AiToolService.class);
		mcpService = new DefaultMCPService();
		context.inject(mcpService);
	}

	@After
	public void tearDown() {
		mcpService.dispose();
	}

	@Test
	public void testMCPServiceInitialization() {
		assertNotNull(mcpService);
		assertFalse(mcpService.isServerRunning());
	}

	@Test
	public void testInputSchemasUseToolParameterNames() {
		for (final ToolSpecification spec : aiToolService.getToolsWithExecutors()
			.keySet())
		{
			if (spec.parameters() == null) continue;
			final McpSchema.JsonSchema schema = ((DefaultMCPService) mcpService)
				.toInputSchema(spec);
			assertEquals(spec.name(), spec.parameters().properties().keySet(), schema
				.properties().keySet());
			assertEquals(spec.name(), spec.parameters().required(), schema
				.required());
		}
	}

	@Test
	public void testToolDiscoveryFailureCanBeRetried() throws Exception {
		final Field logServiceField = DefaultMCPService.class
			.getDeclaredField("logService");
		logServiceField.setAccessible(true);
		logServiceField.set(mcpService, new SilentLogService());

		final AtomicInteger discoveryAttempts = new AtomicInteger();
		final AiToolService failingToolService = (AiToolService) Proxy
			.newProxyInstance(AiToolService.class.getClassLoader(),
				new Class[] { AiToolService.class }, (proxy, method, args) -> {
					if ("getToolsWithExecutors".equals(method.getName())) {
						discoveryAttempts.incrementAndGet();
						throw new IllegalStateException("tool discovery failed");
					}
					throw new UnsupportedOperationException(method.getName());
				});
		final Field toolServiceField = DefaultMCPService.class
			.getDeclaredField("aiToolService");
		toolServiceField.setAccessible(true);
		toolServiceField.set(mcpService, failingToolService);

		assertStartupFailure();
		assertStartupFailure();

		assertEquals(2, discoveryAttempts.get());
	}

	@Test
	public void testSystemPropertyOverridesEnvAndRejectsInvalidValues() {
		final DefaultMCPService service = (DefaultMCPService) mcpService;
		service.setEnvReader(Map.of(MCPService.PORT_ENV, "12345")::get);
		final String previousPortProp = System.getProperty(MCPService.PORT_KEY);
		final String previousLaunchProp = System.getProperty(
			MCPService.LAUNCH_ON_START_KEY);
		try {
			final MCPService.ConfigValue<Integer> envConfig = service.getPortConfig();
			assertEquals(Integer.valueOf(12345), envConfig.value());
			assertEquals(MCPService.ConfigSource.ENVIRONMENT, envConfig.source());
			assertEquals(MCPService.PORT_ENV, envConfig.sourceKey());
			assertTrue(envConfig.isLaunchOverride());

			System.setProperty(MCPService.PORT_KEY, "auto");
			final MCPService.ConfigValue<Integer> propConfig = service.getPortConfig();
			assertEquals(Integer.valueOf(0), propConfig.value());
			assertEquals(MCPService.ConfigSource.SYSTEM_PROPERTY, propConfig.source());
			assertEquals(MCPService.PORT_KEY, propConfig.sourceKey());
			assertTrue(propConfig.isLaunchOverride());
			assertEquals(0, service.getServerPort());

			System.setProperty(MCPService.PORT_KEY, "99999");
			boolean portFailed = false;
			try {
				service.getServerPort();
			}
			catch (final IllegalArgumentException expected) {
				portFailed = true;
			}
			assertTrue(portFailed);

			System.setProperty(MCPService.PORT_KEY, "0");
			System.setProperty(MCPService.LAUNCH_ON_START_KEY, "maybe");
			boolean launchFailed = false;
			try {
				service.initialize();
			}
			catch (final IllegalArgumentException expected) {
				launchFailed = true;
			}
			assertTrue(launchFailed);
		}
		finally {
			restoreProperty(MCPService.PORT_KEY, previousPortProp);
			restoreProperty(MCPService.LAUNCH_ON_START_KEY, previousLaunchProp);
		}
	}

	@Test
	public void testConfigReportsPreferenceAndDefaultSources() {
		final DefaultMCPService service = (DefaultMCPService) mcpService;
		service.setEnvReader(key -> null);
		final String previousPortProp = System.getProperty(MCPService.PORT_KEY);
		final String previousLaunchProp = System.getProperty(
			MCPService.LAUNCH_ON_START_KEY);
		final String originalPortPref = prefService.get(MCPService.class,
			MCPService.PORT_KEY);
		final String originalLaunchPref = prefService.get(MCPService.class,
			MCPService.LAUNCH_ON_START_KEY);
		try {
			System.clearProperty(MCPService.PORT_KEY);
			System.clearProperty(MCPService.LAUNCH_ON_START_KEY);

			prefService.put(MCPService.class, MCPService.PORT_KEY, 9123);
			final MCPService.ConfigValue<Integer> prefPort = service.getPortConfig();
			assertEquals(Integer.valueOf(9123), prefPort.value());
			assertEquals(MCPService.ConfigSource.PREFERENCE, prefPort.source());
			assertFalse(prefPort.isLaunchOverride());

			prefService.remove(MCPService.class, MCPService.PORT_KEY);
			final MCPService.ConfigValue<Integer> defaultPort = service.getPortConfig();
			assertEquals(Integer.valueOf(MCPService.DEFAULT_PORT),
				defaultPort.value());
			assertEquals(MCPService.ConfigSource.DEFAULT, defaultPort.source());
			assertFalse(defaultPort.isLaunchOverride());

			prefService.remove(MCPService.class, MCPService.LAUNCH_ON_START_KEY);
			final MCPService.ConfigValue<Boolean> defaultLaunch = service
				.getLaunchOnStartupConfig();
			assertEquals(Boolean.valueOf(MCPService.DEFAULT_LAUNCH_ON_START),
				defaultLaunch.value());
			assertEquals(MCPService.ConfigSource.DEFAULT, defaultLaunch.source());
			assertFalse(defaultLaunch.isLaunchOverride());

			service.setEnvReader(Map.of(MCPService.LAUNCH_ON_START_ENV, "true")::get);
			final MCPService.ConfigValue<Boolean> envLaunch = service
				.getLaunchOnStartupConfig();
			assertEquals(Boolean.TRUE, envLaunch.value());
			assertEquals(MCPService.ConfigSource.ENVIRONMENT, envLaunch.source());
			assertEquals(MCPService.LAUNCH_ON_START_ENV, envLaunch.sourceKey());
			assertTrue(envLaunch.isLaunchOverride());
		}
		finally {
			restoreProperty(MCPService.PORT_KEY, previousPortProp);
			restoreProperty(MCPService.LAUNCH_ON_START_KEY, previousLaunchProp);
			restorePreference(MCPService.PORT_KEY, originalPortPref);
			restorePreference(MCPService.LAUNCH_ON_START_KEY, originalLaunchPref);
		}
	}

	private void assertStartupFailure() {
		try {
			mcpService.startServer();
			throw new AssertionError("Expected MCP server startup to fail");
		}
		catch (final RuntimeException e) {
			Throwable cause = e;
			while (cause != null && !"tool discovery failed".equals(cause.getMessage())) {
				cause = cause.getCause();
			}
			assertNotNull(cause);
		}
	}

	private void restorePreference(final String key, final String previous) {
		if (previous == null) {
			prefService.remove(MCPService.class, key);
		}
		else {
			prefService.put(MCPService.class, key, previous);
		}
	}

	private static void restoreProperty(final String key, final String previous) {
		if (previous == null) {
			System.clearProperty(key);
		}
		else {
			System.setProperty(key, previous);
		}
	}

	private static class SilentLogService extends AbstractLogService {

		SilentLogService() {
			setLevel(LogLevel.NONE);
		}

		@Override
		protected void messageLogged(final LogMessage message) {}
	}
}
