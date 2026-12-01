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
package sc.fiji.llm.commands;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.scijava.Context;
import org.scijava.ItemVisibility;
import org.scijava.command.CommandInfo;
import org.scijava.command.CommandService;
import org.scijava.prefs.PrefService;
import org.scijava.service.AbstractService;
import org.scijava.ui.UIService;

import sc.fiji.llm.Setup;
import sc.fiji.llm.mcp.MCPService;
import sc.fiji.llm.mcp.MCPService.ConfigSource;
import sc.fiji.llm.mcp.MCPService.ConfigValue;

public class ManageMCPTest {

	private static Context context;
	private PrefService prefService;
	private CommandInfo commandInfo;
	private String originalPortPref;
	private String originalLaunchPref;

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
		commandInfo = context.getService(CommandService.class)
			.getCommand(Manage_MCP.class);
		originalPortPref = prefService.get(MCPService.class, MCPService.PORT_KEY);
		originalLaunchPref = prefService.get(MCPService.class,
			MCPService.LAUNCH_ON_START_KEY);
		prefService.put(MCPService.class, MCPService.PORT_KEY, 9090);
		prefService.put(MCPService.class, MCPService.LAUNCH_ON_START_KEY, false);
	}

	@After
	public void tearDown() {
		restorePref(MCPService.PORT_KEY, originalPortPref);
		restorePref(MCPService.LAUNCH_ON_START_KEY, originalLaunchPref);
	}

	@Test
	public void testEditablePreferencesWhenNoOverridesActive() throws Exception {
		final StubMCPService stubMcp = new StubMCPService(
			new ConfigValue<>(9090, ConfigSource.PREFERENCE, MCPService.PORT_KEY),
			new ConfigValue<>(false, ConfigSource.PREFERENCE,
				MCPService.LAUNCH_ON_START_KEY));
		final List<String> dialogs = new ArrayList<>();
		final Manage_MCP command = createCommand(stubMcp, dialogs);

		command.initialize();

		assertEquals(ItemVisibility.NORMAL,
			command.getInfo().getInput("port").getVisibility());
		assertEquals(ItemVisibility.INVISIBLE,
			command.getInfo().getInput("portOverrideMessage").getVisibility());
		assertEquals(ItemVisibility.NORMAL,
			command.getInfo().getInput("launchOnStartup").getVisibility());
		assertEquals(ItemVisibility.INVISIBLE, command.getInfo()
			.getInput("launchOnStartupOverrideMessage").getVisibility());
		assertFalse(command.isInputResolved("port"));

		command.setInput("port", 9123);
		command.setInput("launchOnStartup", true);
		command.run();

		assertEquals(9123, prefService.getInt(MCPService.class, MCPService.PORT_KEY,
			0));
		assertTrue(prefService.getBoolean(MCPService.class,
			MCPService.LAUNCH_ON_START_KEY, false));
	}

	@Test
	public void testReadOnlyDisplayAndPreservedPreferencesWhenOverridden()
		throws Exception
	{
		final StubMCPService stubMcp = new StubMCPService(
			new ConfigValue<>(9191, ConfigSource.ENVIRONMENT, MCPService.PORT_ENV),
			new ConfigValue<>(true, ConfigSource.SYSTEM_PROPERTY,
				MCPService.LAUNCH_ON_START_KEY));
		stubMcp.running = true;
		stubMcp.livePort = 9191;

		final List<String> dialogs = new ArrayList<>();
		final Manage_MCP command = createCommand(stubMcp, dialogs);

		command.initialize();

		assertEquals(ItemVisibility.INVISIBLE,
			command.getInfo().getInput("port").getVisibility());
		assertTrue(command.isInputResolved("port"));
		assertEquals(ItemVisibility.MESSAGE,
			command.getInfo().getInput("portOverrideMessage").getVisibility());

		assertEquals(ItemVisibility.INVISIBLE,
			command.getInfo().getInput("launchOnStartup").getVisibility());
		assertTrue(command.isInputResolved("launchOnStartup"));
		assertEquals(ItemVisibility.MESSAGE, command.getInfo()
			.getInput("launchOnStartupOverrideMessage").getVisibility());

		final String portMessage = String.valueOf(command.getInput(
			"portOverrideMessage"));
		assertTrue(portMessage.contains("9191"));
		assertTrue(portMessage.contains(MCPService.PORT_ENV));
		assertTrue(portMessage.contains("Saved preference: 9090"));

		final String launchMessage = String.valueOf(command.getInput(
			"launchOnStartupOverrideMessage"));
		assertTrue(launchMessage.contains("Enabled"));
		assertTrue(launchMessage.contains("-D" + MCPService.LAUNCH_ON_START_KEY));
		assertTrue(launchMessage.contains("Saved preference: Disabled"));

		command.setInput("port", 9999);
		command.setInput("launchOnStartup", true);
		command.run();

		assertEquals(9090, prefService.getInt(MCPService.class, MCPService.PORT_KEY,
			0));
		assertFalse(prefService.getBoolean(MCPService.class,
			MCPService.LAUNCH_ON_START_KEY, true));
		assertTrue(dialogs.isEmpty());
	}

	@Test
	public void testStartServerUsesEditedPortAndReportsLiveBoundPort()
		throws Exception
	{
		final StubMCPService stubMcp = new StubMCPService(
			new ConfigValue<>(9090, ConfigSource.PREFERENCE, MCPService.PORT_KEY),
			new ConfigValue<>(false, ConfigSource.PREFERENCE,
				MCPService.LAUNCH_ON_START_KEY));
		stubMcp.onStart = () -> {
			stubMcp.running = true;
			stubMcp.livePort = prefService.getInt(MCPService.class,
				MCPService.PORT_KEY, MCPService.DEFAULT_PORT);
		};

		final List<String> dialogs = new ArrayList<>();
		final Manage_MCP command = createCommand(stubMcp, dialogs);
		command.initialize();
		command.setInput("port", 9234);

		invokeStartServer(command);

		assertEquals(9234, prefService.getInt(MCPService.class, MCPService.PORT_KEY,
			0));
		assertEquals(1, dialogs.size());
		assertTrue(dialogs.get(0).contains("9234"));

		command.run();
		assertEquals(1, dialogs.size());
	}

	@Test
	public void testStartServerWithAutoPortOverrideReportsBoundEphemeralPort()
		throws Exception
	{
		final StubMCPService stubMcp = new StubMCPService(
			new ConfigValue<>(0, ConfigSource.ENVIRONMENT, MCPService.PORT_ENV),
			new ConfigValue<>(false, ConfigSource.DEFAULT,
				MCPService.LAUNCH_ON_START_KEY));
		final AtomicInteger ephemeral = new AtomicInteger(54321);
		stubMcp.onStart = () -> {
			stubMcp.running = true;
			stubMcp.livePort = ephemeral.get();
		};

		final List<String> dialogs = new ArrayList<>();
		final Manage_MCP command = createCommand(stubMcp, dialogs);
		command.initialize();

		assertTrue(String.valueOf(command.getInput("portOverrideMessage"))
			.contains("Auto-assigned on start"));

		invokeStartServer(command);

		assertEquals(1, dialogs.size());
		assertTrue(dialogs.get(0).contains("54321"));
		assertTrue(String.valueOf(command.getInput("portOverrideMessage"))
			.contains("Auto-assigned (port 54321)"));
		assertEquals(9090, prefService.getInt(MCPService.class, MCPService.PORT_KEY,
			0));
	}

	private Manage_MCP createCommand(final MCPService mcpService,
		final List<String> dialogs) throws Exception
	{
		final Manage_MCP command = (Manage_MCP) commandInfo.createModule();
		context.inject(command);
		setField(command, "mcpService", mcpService);
		setField(command, "prefService", prefService);
		setField(command, "uiService", recordingUiService(dialogs));
		return command;
	}

	private static void invokeStartServer(final Manage_MCP command)
		throws Exception
	{
		final Method startServer = Manage_MCP.class.getDeclaredMethod("startServer");
		startServer.setAccessible(true);
		startServer.invoke(command);
	}

	private static void setField(final Object target, final String name,
		final Object value) throws Exception
	{
		final Field field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		field.set(target, value);
	}

	private static UIService recordingUiService(final List<String> dialogs) {
		return (UIService) Proxy.newProxyInstance(UIService.class.getClassLoader(),
			new Class<?>[] { UIService.class }, (proxy, method, args) -> {
				if ("showDialog".equals(method.getName()) && args != null &&
					args.length > 0)
				{
					dialogs.add(String.valueOf(args[0]));
					return null;
				}
				return defaultReturnValue(method.getReturnType());
			});
	}

	private static Object defaultReturnValue(final Class<?> type) {
		final Map<Class<?>, Object> defaults = Map.of(
			boolean.class, false,
			int.class, 0,
			long.class, 0L,
			double.class, 0.0
		);
		return defaults.get(type);
	}

	private void restorePref(final String key, final String original) {
		if (original == null) {
			prefService.remove(MCPService.class, key);
		}
		else {
			prefService.put(MCPService.class, key, original);
		}
	}

	private static final class StubMCPService extends AbstractService implements
		MCPService
	{

		private final ConfigValue<Integer> portConfig;
		private final ConfigValue<Boolean> launchConfig;
		private boolean running;
		private int livePort;
		private Runnable onStart = () -> running = true;

		private StubMCPService(final ConfigValue<Integer> portConfig,
			final ConfigValue<Boolean> launchConfig)
		{
			this.portConfig = portConfig;
			this.launchConfig = launchConfig;
			this.livePort = portConfig.value();
		}

		@Override
		public void startServer() {
			onStart.run();
		}

		@Override
		public boolean isServerRunning() {
			return running;
		}

		@Override
		public int getServerPort() {
			return running ? livePort : portConfig.value();
		}

		@Override
		public ConfigValue<Integer> getPortConfig() {
			return portConfig;
		}

		@Override
		public ConfigValue<Boolean> getLaunchOnStartupConfig() {
			return launchConfig;
		}

		@Override
		public int getToolCount() {
			return running ? 5 : 0;
		}

		@Override
		public List<String> getToolNames() {
			return running ? List.of("fiji_system_read") : List.of();
		}
	}
}
