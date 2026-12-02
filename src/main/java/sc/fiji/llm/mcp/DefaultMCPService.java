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

import java.io.IOException;
import java.net.BindException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import org.eclipse.jetty.server.Connector;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.server.handler.StatisticsHandler;
import org.eclipse.jetty.servlet.FilterHolder;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.eclipse.jetty.servlet.ServletHolder;
import org.scijava.log.LogService;
import org.scijava.platform.AppEventService;
import org.scijava.plugin.Parameter;
import org.scijava.plugin.Plugin;
import org.scijava.prefs.PrefService;
import org.scijava.service.AbstractService;
import org.scijava.service.Service;

import com.google.gson.JsonObject;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.invocation.InvocationContext;
import dev.langchain4j.model.chat.request.json.JsonAnyOfSchema;
import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonBooleanSchema;
import dev.langchain4j.model.chat.request.json.JsonEnumSchema;
import dev.langchain4j.model.chat.request.json.JsonIntegerSchema;
import dev.langchain4j.model.chat.request.json.JsonNullSchema;
import dev.langchain4j.model.chat.request.json.JsonNumberSchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonReferenceSchema;
import dev.langchain4j.model.chat.request.json.JsonSchemaElement;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;
import dev.langchain4j.service.tool.ToolExecutionResult;
import dev.langchain4j.service.tool.ToolExecutor;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ServerCapabilities;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import net.imagej.legacy.IJ1Helper;
import net.imagej.legacy.LegacyService;
import sc.fiji.llm.data.ImageJ1HelperService;
import sc.fiji.llm.guidance.GuidancePromptFragments;
import sc.fiji.llm.tools.AiToolService;
import sc.fiji.llm.tools.ToolScope;

/**
 * Default implementation of MCPService.
 * <p>
 * Manages an MCP server running on localhost that exposes tools discovered by
 * AiToolService and makes them available to external MCP clients.
 * </p>
 */
@Plugin(type = Service.class)
public class DefaultMCPService extends AbstractService implements MCPService
{

	private static final Duration STARTUP_TIMEOUT = Duration.ofSeconds(30);
	private static final Duration SHUTDOWN_TIMEOUT = Duration.ofSeconds(3);
	private static final Duration JETTY_STOP_TIMEOUT = Duration.ofSeconds(2);
	private static final Duration RESTART_DELAY = Duration.ofSeconds(1);
	private static final Duration SERVER_POLL_INTERVAL = Duration.ofMillis(100);
	private static final int MAX_RESTART_ATTEMPTS = 3;
	private static final String LOOPBACK_HOST = "127.0.0.1";
	private static final String FIJI_MCP_SERVER_NAME = "fiji-mcp-server";
	private static final String FIJI_MCP_VERSION = "0.1.0";
	private static final String BEARER_PREFIX = "Bearer ";
	private static final String MCP_INSTRUCTIONS =
		"""
This server exposes tools for inspecting and interacting with a live Fiji/ImageJ image analysis application.

Fiji is a unique and dynamic environment requiring tailored solutions. `fiji_guide_read`
provides specific, up-to-date information. Treat guides and tool calls as authoritative
over your memory and general knowledge. Always try to validate your knowledge by
reading guides and querying relevant Fiji application state.

""" + GuidancePromptFragments.GUIDE_USAGE +
		GuidancePromptFragments.DECISION_POINT_GUIDES + """

Tool calls may modify application state, scripts, images, or other workspace artifacts.

The active image and active script are Fiji's current implicit targets.
Use fiji_script_activate or fiji_image_activate when a specific target must be
selected before acting.

Re-query state because users may interact with Fiji between tool calls.

""" + GuidancePromptFragments.ERROR_RECOVERY + """

Use the narrowest applicable tool, and avoid modifying state unless it is necessary to fulfill the user's request.
""";

	@Parameter
	private LogService logService;

	@Parameter
	private PrefService prefService;

	@Parameter
	private AiToolService aiToolService;

	@Parameter(required = false)
	private ImageJ1HelperService imageJ1HelperService;

	@Parameter(required = false)
	private LegacyService legacyService;

	@Parameter(required = false)
	private AppEventService appEventService;

	private volatile Server jettyServer;
	private volatile Thread serverThread;
	private volatile int toolCount = 0;
	private volatile List<String> toolNames = List.of();
	private final AtomicBoolean initialized = new AtomicBoolean(false);
	private final AtomicBoolean disposed = new AtomicBoolean(false);
	private final AtomicBoolean stopServer = new AtomicBoolean(false);
	private CountDownLatch serverReady;
	private Function<String, String> envReader = System::getenv;
	private Runnable shutdownHandler = this::requestApplicationShutdown;

	void setEnvReader(final Function<String, String> envReader) {
		this.envReader = envReader == null ? System::getenv : envReader;
	}

	void setShutdownHandler(final Runnable shutdownHandler) {
		this.shutdownHandler = shutdownHandler == null
			? this::requestApplicationShutdown : shutdownHandler;
	}

	@Override
	public synchronized void startServer() {
		if (disposed.get()) {
			throw new IllegalStateException(
				"MCPService has been disposed and cannot be reused");
		}

		if (!isServerRunning() &&
			(serverThread == null || !serverThread.isAlive()))
		{
			initializeServer(true);
		}

		if (!isServerRunning()) {
			throw new IllegalStateException("MCP server is not available");
		}
	}

	@Override
	public boolean isServerRunning() {
		final Server currentJettyServer = jettyServer;
		return initialized.get() &&
			serverThread != null && serverThread.isAlive() &&
			currentJettyServer != null && currentJettyServer.isRunning();
	}

	@Override
	public int getServerPort() {
		final Server currentJettyServer = jettyServer;
		if (currentJettyServer != null && currentJettyServer.isRunning()) {
			for (final Connector connector : currentJettyServer.getConnectors()) {
				if (connector instanceof ServerConnector serverConnector) {
					return serverConnector.getLocalPort();
				}
			}
		}
		return getPortConfig().value();
	}

	@Override
	public ConfigValue<Integer> getPortConfig() {
		final ConfigValue<String> override = readLaunchOverride(MCPService.PORT_KEY,
			MCPService.PORT_ENV);
		if (override != null) {
			return new ConfigValue<>(parsePort(override.value()), override.source(),
				override.sourceKey());
		}
		final String savedPref = prefService.get(MCPService.class,
			MCPService.PORT_KEY);
		if (savedPref != null) {
			return new ConfigValue<>(prefService.getInt(MCPService.class,
				MCPService.PORT_KEY, MCPService.DEFAULT_PORT), ConfigSource.PREFERENCE,
				MCPService.PORT_KEY);
		}
		return new ConfigValue<>(MCPService.DEFAULT_PORT, ConfigSource.DEFAULT,
			MCPService.PORT_KEY);
	}

	@Override
	public ConfigValue<Boolean> getLaunchOnStartupConfig() {
		final ConfigValue<String> override = readLaunchOverride(
			MCPService.LAUNCH_ON_START_KEY, MCPService.LAUNCH_ON_START_ENV);
		if (override != null) {
			return new ConfigValue<>(parseBooleanOverride(override.value(),
				override.sourceKey()), override.source(), override.sourceKey());
		}
		final String savedPref = prefService.get(MCPService.class,
			MCPService.LAUNCH_ON_START_KEY);
		if (savedPref != null) {
			return new ConfigValue<>(prefService.getBoolean(MCPService.class,
				MCPService.LAUNCH_ON_START_KEY, MCPService.DEFAULT_LAUNCH_ON_START),
				ConfigSource.PREFERENCE, MCPService.LAUNCH_ON_START_KEY);
		}
		return new ConfigValue<>(MCPService.DEFAULT_LAUNCH_ON_START,
			ConfigSource.DEFAULT, MCPService.LAUNCH_ON_START_KEY);
	}

	private String resolveControlToken() {
		final ConfigValue<String> override = readLaunchOverride(
			MCPService.CONTROL_TOKEN_KEY, MCPService.CONTROL_TOKEN_ENV);
		return override == null ? null : override.value();
	}

	private Path resolvePortFile() {
		final ConfigValue<String> override = readLaunchOverride(
			MCPService.PORT_FILE_KEY, MCPService.PORT_FILE_ENV);
		return override == null ? null : Path.of(override.value());
	}

	private ConfigValue<String> readLaunchOverride(final String propertyKey,
		final String envKey)
	{
		final String propertyValue = System.getProperty(propertyKey);
		if (propertyValue != null && !propertyValue.isBlank()) {
			return new ConfigValue<>(propertyValue.trim(),
				ConfigSource.SYSTEM_PROPERTY, propertyKey);
		}
		final String envValue = envReader.apply(envKey);
		if (envValue != null && !envValue.isBlank()) {
			return new ConfigValue<>(envValue.trim(), ConfigSource.ENVIRONMENT,
				envKey);
		}
		return null;
	}

	private static int parsePort(final String rawPort) {
		if ("auto".equalsIgnoreCase(rawPort)) {
			return 0;
		}
		try {
			final int parsed = Integer.parseInt(rawPort);
			if (parsed < 0 || parsed > 65535) {
				throw new IllegalArgumentException("MCP port override out of range " +
					"(expected 0-65535 or auto): " + rawPort);
			}
			return parsed;
		}
		catch (final NumberFormatException e) {
			throw new IllegalArgumentException("Invalid MCP port override: " +
				rawPort + " (expected 0-65535 or auto)", e);
		}
	}

	private static boolean parseBooleanOverride(final String rawValue,
		final String key)
	{
		if ("true".equalsIgnoreCase(rawValue)) return true;
		if ("false".equalsIgnoreCase(rawValue)) return false;
		throw new IllegalArgumentException("Invalid boolean override for " + key +
			": " + rawValue + " (expected true or false)");
	}

	/**
	 * Gets the number of tools currently available in the MCP server.
	 *
	 * @return the tool count (0 if server is not running)
	 */
	@Override
	public int getToolCount() {
		return toolCount;
	}

	@Override
	public List<String> getToolNames() {
		return toolNames;
	}

	@Override
	public void initialize() {
		if (!initialized.get() && getLaunchOnStartupConfig().value()) {
			initializeServer(false);
		}
	}

	@Override
	public synchronized void dispose() {
		if (!disposed.compareAndSet(false, true)) {
			return; // Already disposed
		}

		try {
			stopServer.set(true);
			final Thread currentServerThread = serverThread;
			if (currentServerThread != null && currentServerThread.isAlive()) {
				logService.debug("Shutting down MCP server thread");
				currentServerThread.join(SHUTDOWN_TIMEOUT.toMillis());
				if (currentServerThread.isAlive()) {
					logService.warn("MCP server thread did not shut down gracefully");
					currentServerThread.interrupt();
				}
			}
		} catch (final InterruptedException e) {
			logService.error("Error while disposing MCPService", e);
			Thread.currentThread().interrupt();
		} finally {
			initialized.set(false);
			toolCount = 0;
			toolNames = List.of();
			jettyServer = null;
			logService.debug("MCPService disposed successfully");
		}
	}

	private synchronized void initializeServer(final boolean failOnBindError) {
		if (isServerRunning() || disposed.get() ||
			(serverThread != null && serverThread.isAlive()))
		{
			return;
		}

		try {
			final int port = getServerPort();
			logService.debug("Initializing MCP server on localhost:" + port);

			// Initialize the server ready signal
			serverReady = new CountDownLatch(1);
			final Exception[] startupException = new Exception[1];
			stopServer.set(false);

			// Start MCP server in a daemon thread
			final Thread startupThread = new Thread(() -> runMcpServerWithRecovery(
				port, startupException));
			serverThread = startupThread;
			startupThread.setDaemon(true);
			startupThread.setName("MCP-Server-Thread");
			startupThread.start();

			// Wait for server to be ready (with timeout)
			logService.debug("Waiting for Fiji MCP server to be ready...");
			final boolean serverStarted = serverReady.await(STARTUP_TIMEOUT.toMillis(),
				TimeUnit.MILLISECONDS);

			if (startupException[0] != null) {
				stopServerThread(startupThread);
				if (isBindFailure(startupException[0])) {
					final String bindMessage = "Fiji MCP server failed to bind port " +
						port + ": another process may already be using it. Configure a " +
						"different port in Manage Fiji MCP Server..., FIJI_MCP_PORT, or " +
						"-Dsc.fiji.mcp.port.";
					logService.error(bindMessage);
					if (failOnBindError) {
						throw new IllegalStateException(bindMessage, startupException[0]);
					}
					return;
				}
				throw new RuntimeException(
					"Encountered exception during server startup", startupException[0]);
			}

			if (!serverStarted) {
				stopServerThread(startupThread);
				throw new RuntimeException(
					"Fiji MCP server failed to start within the timeout");
			}

			initialized.set(true);
			logService.debug("Fiji MCP server initialized successfully");
		} catch (final IllegalStateException e) {
			initialized.set(false);
			throw e;
		} catch (final Exception e) {
			initialized.set(false);
			logService.error("Failed to initialize Fiji MCP server", e);
			throw new RuntimeException("Failed to initialize Fiji MCP server", e);
		}
	}

	private static boolean isBindFailure(final Throwable error) {
		Throwable current = error;
		while (current != null) {
			if (current instanceof BindException) {
				return true;
			}
			final String message = current.getMessage();
			if (message != null && message.contains("Failed to bind")) {
				return true;
			}
			current = current.getCause();
		}
		return false;
	}

	private void stopServerThread(final Thread thread) {
		stopServer.set(true);
		if (thread == null || thread == Thread.currentThread()) return;

		thread.interrupt();
		try {
			thread.join(SHUTDOWN_TIMEOUT.toMillis());
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		if (!thread.isAlive() && serverThread == thread) serverThread = null;
	}

	private Map<ToolSpecification, ToolExecutor> getMcpTools() {
		final Map<ToolSpecification, ToolExecutor> tools = new LinkedHashMap<>(
			aiToolService.getToolsWithExecutors());
		final List<ToolSpecification> chatTools = aiToolService.getToolsForContext(
			ToolScope.CHAT);
		if (chatTools != null) tools.keySet().removeAll(chatTools);
		return tools;
	}

	/**
	 * Runs the MCP server with the given tools.
	 */
	private void runMcpServerWithRecovery(
		final int port, final Exception[] startupException)
	{
		boolean serverHasStarted = false;
		int restartAttempts = 0;
		while (!stopServer.get()) {
			try {
				runMcpServer(getMcpTools(), port);
			} catch (final Exception e) {
				if (!serverHasStarted && serverReady.getCount() > 0) {
					startupException[0] = e;
					serverReady.countDown();
					return;
				}
				logService.error("MCP server failed unexpectedly", e);
			}

			if (serverReady.getCount() > 0) {
				if (stopServer.get()) {
					serverReady.countDown();
					return;
				}
				startupException[0] = new RuntimeException(
					"MCP server stopped before startup completed");
				serverReady.countDown();
				return;
			}

			serverHasStarted = true;
			if (stopServer.get()) return;

			initialized.set(false);
			toolCount = 0;
			if (++restartAttempts > MAX_RESTART_ATTEMPTS) {
				logService.error("MCP server exceeded the maximum number of restart attempts");
				return;
			}

			logService.warn("MCP server stopped unexpectedly; restarting (attempt " +
				restartAttempts + " of " + MAX_RESTART_ATTEMPTS + ")");
			try {
				Thread.sleep(RESTART_DELAY.toMillis());
			} catch (final InterruptedException e) {
				Thread.currentThread().interrupt();
				return;
			}
		}
	}

	private void runMcpServer(
		final Map<ToolSpecification, ToolExecutor> tools, final int port) throws Exception
	{
		installSdkLogFilter();

		// Create transport provider for streamable HTTP
		final HttpServletStreamableServerTransportProvider transportServlet =
			HttpServletStreamableServerTransportProvider.builder()
				.jsonMapper(McpJsonDefaults.getMapper())
				.mcpEndpoint("/mcp")
				.keepAliveInterval(Duration.ofSeconds(15))
				.build();

		// Create MCP server with tools support
		final McpSyncServer mcpServer = McpServer.sync(transportServlet)
			.serverInfo(FIJI_MCP_SERVER_NAME, FIJI_MCP_VERSION)
			.instructions(buildMCPInstructions())
			.capabilities(ServerCapabilities.builder()
				.tools(true)
				.build())
			.build();

		// Create and start Jetty server
		final Server jettyServer = new Server();
		jettyServer.setStopTimeout(JETTY_STOP_TIMEOUT.toMillis());
		final ServerConnector connector = new ServerConnector(jettyServer);
		connector.setHost(LOOPBACK_HOST);
		connector.setPort(port);
		jettyServer.addConnector(connector);
		this.jettyServer = jettyServer;
		final ServletContextHandler context = new ServletContextHandler(
			ServletContextHandler.SESSIONS);
		context.setContextPath("/");
		final StatisticsHandler statisticsHandler = new StatisticsHandler();
		statisticsHandler.setHandler(context);
		jettyServer.setHandler(statisticsHandler);

		final ServletHolder holder = new ServletHolder(transportServlet);
		holder.setAsyncSupported(true);
		context.addServlet(holder, "/mcp/*");
		final String controlToken = resolveControlToken();
		context.addServlet(new ServletHolder(new HealthServlet(controlToken != null)),
			MCPService.HEALTH_ENDPOINT);
		context.addServlet(new ServletHolder(new ShutdownServlet(controlToken)),
			MCPService.SHUTDOWN_ENDPOINT);
		final FilterHolder originFilter = new FilterHolder(new OriginValidationFilter());
		originFilter.setAsyncSupported(true);
		context.addFilter(originFilter, "/*", EnumSet.of(DispatcherType.REQUEST));

		final Path portFile = resolvePortFile();
		try {
			jettyServer.start();
			final int boundPort = connector.getLocalPort();

			// Register each tool from AiToolService with the MCP server
			for (final Map.Entry<ToolSpecification, ToolExecutor> entry : tools
				.entrySet())
			{
				final ToolSpecification toolSpec = entry.getKey();
				final ToolExecutor toolExecutor = entry.getValue();

				final SyncToolSpecification syncTool = convertToolToSyncSpecification(
					toolSpec, toolExecutor);
				mcpServer.addTool(syncTool);
			}

			toolCount = tools.size();
			toolNames = tools.keySet().stream().map(ToolSpecification::name).sorted()
				.toList();
			logService.debug("Fiji MCP server listening on http://" + LOOPBACK_HOST +
				":" + boundPort + "/mcp");
			logService.debug("MCP server started with " + tools.size() + " tools");

			// Signal that the server is ready for client connections
			if (!disposed.get()) {
				initialized.set(true);
			}
			writePortFile(portFile, boundPort);
			if (serverReady != null) {
				serverReady.countDown();
			}

			// Keep server running until stop is requested
			while (!stopServer.get() && jettyServer.isRunning()) {
				try {
					Thread.sleep(SERVER_POLL_INTERVAL.toMillis());
				} catch (final InterruptedException e) {
					logService.debug("Server thread interrupted, shutting down gracefully");
					break;
				}
			}
			if (!stopServer.get() && !jettyServer.isRunning()) {
				logService.warn("Jetty server stopped unexpectedly");
			}
		} finally {
			deletePortFile(portFile);
			logService.debug("Shutting down MCP server");
			try {
				mcpServer.close();
			} catch (final Exception e) {
				logService.warn("Error closing MCP server", e);
			}
			try {
				jettyServer.stop();
				toolCount = 0;
				toolNames = List.of();
				logService.debug("Jetty server stopped");
			} catch (final Exception e) {
				logService.warn("Error stopping Jetty server", e);
			}
			if (this.jettyServer == jettyServer) {
				this.jettyServer = null;
			}
		}
	}

	/**
	 * Demotes routine MCP SDK log messages to DEBUG. Logback ships with Fiji
	 * but is a provided dependency, so a missing backend only skips the filter.
	 */
	private void installSdkLogFilter() {
		try {
			MCPSdkLogFilter.install();
		}
		catch (final LinkageError e) {
			logService.debug("Logback unavailable; MCP SDK logs are not filtered", e);
		}
	}

	private void writePortFile(final Path portFile, final int boundPort)
		throws IOException
	{
		if (portFile == null) return;
		final Path normalized = portFile.toAbsolutePath().normalize();
		final Path parent = normalized.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		final Path tempFile = Files.createTempFile(
			parent != null ? parent : Path.of("."), ".fiji-mcp-port-", ".tmp");
		try {
			Files.writeString(tempFile, boundPort + "\n", StandardCharsets.UTF_8);
			try {
				Files.move(tempFile, normalized, StandardCopyOption.REPLACE_EXISTING,
					StandardCopyOption.ATOMIC_MOVE);
			}
			catch (final AtomicMoveNotSupportedException e) {
				Files.move(tempFile, normalized, StandardCopyOption.REPLACE_EXISTING);
			}
		}
		catch (final IOException e) {
			Files.deleteIfExists(tempFile);
			throw e;
		}
	}

	private void deletePortFile(final Path portFile) {
		if (portFile == null) return;
		try {
			Files.deleteIfExists(portFile);
		}
		catch (final IOException e) {
			logService.debug("Could not remove MCP port file " + portFile + ": " +
				e.getMessage());
		}
	}

	private String buildMCPInstructions()
	{
		return MCP_INSTRUCTIONS;
	}

	/**
	 * Dispatches graceful application shutdown on a background thread so the
	 * HTTP 202 response can complete while Jetty drains active requests.
	 */
	private void dispatchGracefulShutdown() {
		final Thread thread = new Thread(() -> {
			try {
				shutdownHandler.run();
			}
			catch (final RuntimeException e) {
				logService.error("Failed to dispatch graceful Fiji shutdown", e);
			}
		}, "MCP-Graceful-Shutdown");
		thread.setDaemon(true);
		thread.start();
	}

	/**
	 * Triggers Fiji's normal File > Quit path so dirty images or scripts can
	 * prompt and SciJava services dispose cleanly without calling System.exit.
	 */
	private void requestApplicationShutdown() {
		if (imageJ1HelperService != null && legacyService != null &&
			legacyService.isLegacyMode())
		{
			final Optional<IJ1Helper> helper = imageJ1HelperService.getIJ1Helper();
			if (helper.isPresent()) {
				logService.debug("Requesting graceful ImageJ1/Fiji quit via IJ1Helper");
				helper.get().appQuit();
				return;
			}
		}
		if (appEventService != null) {
			logService.debug("Requesting graceful application quit via AppEventService");
			appEventService.quit();
			return;
		}
		logService.debug("No application quit service available; disposing MCPService");
		dispose();
	}

	private static void writeJsonResponse(final HttpServletResponse response,
		final int statusCode, final JsonObject body) throws IOException
	{
		response.setStatus(statusCode);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.setContentType("application/json");
		response.setHeader("Cache-Control", "no-store");
		response.getWriter().write(body.toString());
	}

	private final class HealthServlet extends HttpServlet {

		private static final long serialVersionUID = 1L;
		private final boolean managed;

		private HealthServlet(final boolean managed) {
			this.managed = managed;
		}

		@Override
		protected void doGet(final HttpServletRequest request,
			final HttpServletResponse response) throws IOException
		{
			final JsonObject body = new JsonObject();
			body.addProperty("server", FIJI_MCP_SERVER_NAME);
			body.addProperty("version", FIJI_MCP_VERSION);
			body.addProperty("ready", isServerRunning());
			body.addProperty("port", getServerPort());
			body.addProperty("tools", getToolCount());
			body.addProperty("pid", ProcessHandle.current().pid());
			body.addProperty("managed", managed);
			writeJsonResponse(response, HttpServletResponse.SC_OK, body);
		}
	}

	private final class ShutdownServlet extends HttpServlet {

		private static final long serialVersionUID = 1L;
		private final byte[] expectedTokenBytes;

		private ShutdownServlet(final String controlToken) {
			this.expectedTokenBytes = controlToken == null ? null
				: controlToken.getBytes(StandardCharsets.UTF_8);
		}

		@Override
		protected void doPost(final HttpServletRequest request,
			final HttpServletResponse response) throws IOException
		{
			if (expectedTokenBytes == null) {
				final JsonObject error = new JsonObject();
				error.addProperty("error",
					"Managed shutdown is not enabled for this Fiji instance");
				writeJsonResponse(response, HttpServletResponse.SC_FORBIDDEN, error);
				return;
			}

			final String authHeader = request.getHeader("Authorization");
			if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
				final JsonObject error = new JsonObject();
				error.addProperty("error", "Missing Bearer control token");
				writeJsonResponse(response, HttpServletResponse.SC_UNAUTHORIZED, error);
				return;
			}

			final byte[] suppliedBytes = authHeader.substring(BEARER_PREFIX.length())
				.getBytes(StandardCharsets.UTF_8);
			if (!MessageDigest.isEqual(expectedTokenBytes, suppliedBytes)) {
				final JsonObject error = new JsonObject();
				error.addProperty("error", "Invalid control token");
				writeJsonResponse(response, HttpServletResponse.SC_UNAUTHORIZED, error);
				return;
			}

			final JsonObject body = new JsonObject();
			body.addProperty("status", "shutdown_requested");
			response.setHeader("Connection", "close");
			writeJsonResponse(response, HttpServletResponse.SC_ACCEPTED, body);
			dispatchGracefulShutdown();
		}
	}

	private static class OriginValidationFilter implements Filter
	{

		@Override
		public void doFilter(final ServletRequest request,
			final ServletResponse response, final FilterChain chain)
			throws IOException, ServletException
		{
			final HttpServletRequest httpRequest = (HttpServletRequest) request;
			final String origin = httpRequest.getHeader("Origin");
			if (origin != null && !isAllowedOrigin(origin)) {
				((HttpServletResponse) response).sendError(
					HttpServletResponse.SC_FORBIDDEN, "Invalid Origin");
				return;
			}
			chain.doFilter(request, response);
		}

		private static boolean isAllowedOrigin(final String origin)
		{
			try {
				final URI uri = URI.create(origin);
				final String host = uri.getHost();
				return "http".equalsIgnoreCase(uri.getScheme()) &&
					host != null && (LOOPBACK_HOST.equalsIgnoreCase(host) ||
						"localhost".equalsIgnoreCase(host)) &&
					uri.getRawUserInfo() == null && uri.getRawPath().isEmpty() &&
					uri.getRawQuery() == null && uri.getRawFragment() == null;
			} catch (final IllegalArgumentException e) {
				return false;
			}
		}
	}

	/**
	 * Converts a map of named LangChain4j JsonSchemaElements to a
	 * {@code Map<String, Object>} suitable for MCP's JsonSchema properties or
	 * definitions field.
	 */
	private Map<String, Object> convertProperties(
		final Map<String, JsonSchemaElement> source)
	{
		if (source == null) return null;
		final Map<String, Object> result = new LinkedHashMap<>();
		for (final Map.Entry<String, JsonSchemaElement> entry : source.entrySet()) {
			result.put(entry.getKey(), schemaElementToMap(entry.getValue()));
		}
		return result;
	}

	/**
	 * Converts a LangChain4j JsonSchemaElement to a plain {@code Map<String, Object>}
	 * representing the equivalent JSON Schema.
	 */
	private Map<String, Object> schemaElementToMap(
		final JsonSchemaElement element)
	{
		final Map<String, Object> map = new LinkedHashMap<>();
		if (element instanceof JsonStringSchema) {
			map.put("type", "string");
			if (element.description() != null) map.put("description",
				element.description());
		} else if (element instanceof JsonIntegerSchema) {
			map.put("type", "integer");
			if (element.description() != null) map.put("description",
				element.description());
		} else if (element instanceof JsonNumberSchema) {
			map.put("type", "number");
			if (element.description() != null) map.put("description",
				element.description());
		} else if (element instanceof JsonBooleanSchema) {
			map.put("type", "boolean");
			if (element.description() != null) map.put("description",
				element.description());
		} else if (element instanceof JsonNullSchema) {
			map.put("type", "null");
			if (element.description() != null) map.put("description",
				element.description());
		} else if (element instanceof JsonEnumSchema) {
			final JsonEnumSchema e = (JsonEnumSchema) element;
			map.put("type", "string");
			map.put("enum", e.enumValues());
			if (e.description() != null) map.put("description", e.description());
		} else if (element instanceof JsonArraySchema) {
			final JsonArraySchema a = (JsonArraySchema) element;
			map.put("type", "array");
			if (a.items() != null) map.put("items",
				schemaElementToMap(a.items()));
			if (a.description() != null) map.put("description", a.description());
		} else if (element instanceof JsonObjectSchema) {
			final JsonObjectSchema o = (JsonObjectSchema) element;
			map.put("type", "object");
			if (o.description() != null) map.put("description", o.description());
			if (o.properties() != null) map.put("properties",
				convertProperties(o.properties()));
			if (o.required() != null) map.put("required", o.required());
			if (o.additionalProperties() != null) map.put("additionalProperties",
				o.additionalProperties());
			if (o.definitions() != null) map.put("definitions",
				convertProperties(o.definitions()));
		} else if (element instanceof JsonAnyOfSchema) {
			final JsonAnyOfSchema a = (JsonAnyOfSchema) element;
			final List<Object> anyOf = new ArrayList<>();
			for (final JsonSchemaElement e : a.anyOf()) {
				anyOf.add(schemaElementToMap(e));
			}
			map.put("anyOf", anyOf);
			if (a.description() != null) map.put("description", a.description());
		} else if (element instanceof JsonReferenceSchema) {
			final JsonReferenceSchema r = (JsonReferenceSchema) element;
			map.put("$ref", r.reference());
			if (r.description() != null) map.put("description", r.description());
		}
		return map;
	}

	/**
	 * Converts a LangChain4j tool's parameters to an MCP input schema.
	 */
	McpSchema.JsonSchema toInputSchema(final ToolSpecification toolSpec) {
		final JsonObjectSchema params = toolSpec.parameters();
		if (params == null) {
			return new McpSchema.JsonSchema("object", null, null, null, null, null);
		}
		return new McpSchema.JsonSchema("object", convertProperties(params
			.properties()), params.required(), params.additionalProperties(), null,
			convertProperties(params.definitions()));
	}

	/**
	 * Converts a LangChain4j ToolSpecification and ToolExecutor into an MCP
	 * SyncToolSpecification.
	 *
	 * @param toolSpec the tool specification
	 * @param toolExecutor the tool executor
	 * @return the converted SyncToolSpecification
	 */
	private SyncToolSpecification convertToolToSyncSpecification(
		final ToolSpecification toolSpec, final ToolExecutor toolExecutor)
	{
		return SyncToolSpecification.builder()
			.tool(Tool.builder()
				.name(toolSpec.name())
				.description(toolSpec.description())
				.inputSchema(toInputSchema(toolSpec))
				.build())
			.callHandler((exchange, request) -> {
				try {
					// Create a ToolExecutionRequest for the LangChain4j tool executor
					final String args = McpJsonDefaults.getMapper()
						.writeValueAsString(request.arguments() == null ? Map.of()
							: request.arguments());
					logService.debug("Executing MCP tool: " + toolSpec.name() + " " +
						args);
					final ToolExecutionRequest toolRequest = ToolExecutionRequest
						.builder()
						.name(toolSpec.name())
						.arguments(args)
						.build();
					// Execute the tool and capture result
					final ToolExecutionResult result = toolExecutor.executeWithContext(
						toolRequest, InvocationContext.builder().build());
					return CallToolResult.builder()
						.content(convertToolResult(result))
						.isError(result.isError())
						.build();
				} catch (final Exception e) {
					logService.error("Error executing tool " + toolSpec.name(), e);
					return CallToolResult.builder()
						.content(List.of(new McpSchema.TextContent(
							"Error: " + e.getMessage())))
						.isError(true)
						.build();
				}
			})
			.build();
	}

	static List<McpSchema.Content> convertToolResult(
		final ToolExecutionResult result)
	{
		final List<McpSchema.Content> contents = new ArrayList<>();
		for (final Content content : result.resultContents()) {
			if (content instanceof TextContent) {
				contents.add(new McpSchema.TextContent(((TextContent) content).text()));
			}
			else if (content instanceof ImageContent) {
				final ImageContent image = (ImageContent) content;
				contents.add(new McpSchema.ImageContent(null, image.image().base64Data(),
					image.image().mimeType()));
			}
			else {
				throw new IllegalArgumentException("Unsupported tool result content: " +
					content.getClass().getName());
			}
		}
		return contents;
	}
}
