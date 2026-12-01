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

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.jetty.server.Server;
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

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.langchain4j.agent.tool.ToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import sc.fiji.llm.Setup;
import sc.fiji.llm.tools.AiToolService;

/**
 * Unit tests for DefaultMCPService.
 */
public class DefaultMCPServiceTest {

	private static Context context;
	private MCPService mcpService;
	private AiToolService aiToolService;
	private PrefService prefService;
	private int originalPort;
	private int testPort;

	@BeforeClass
	public static void setUpContext() {
		context = Setup.context();
	}

	@AfterClass
	public static void disposeContext() {
		Setup.dispose(context);
	}

	@Before
	public void setUp() throws Exception {
		prefService = context.getService(PrefService.class);
		originalPort = prefService.getInt(MCPService.class, MCPService.PORT_KEY,
			MCPService.DEFAULT_PORT);
		prefService.put(MCPService.class, MCPService.PORT_KEY, 0);
		aiToolService = context.getService(AiToolService.class);
		mcpService = new DefaultMCPService();
		context.inject(mcpService);
	}

	@After
	public void tearDown() {
		if (mcpService != null) {
			mcpService.dispose();
		}
		if (prefService != null) {
			prefService.put(MCPService.class, MCPService.PORT_KEY, originalPort);
		}
	}

	@Test
	public void testMCPServiceInitialization() {
		// Given: a fresh MCPService
		assertNotNull(mcpService);

		// When/Then: service should not be running initially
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
	public void testStartServer() {
		// Given: a fresh MCPService
		assertNotNull(mcpService);

		// When: we start the server
		startMcpServer();

		// And: the server should be running after initialization
		assertTrue(mcpService.isServerRunning());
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
	public void testToolNamesMatchRegisteredTools() {
		startMcpServer();

		assertEquals(mcpService.getToolCount(), mcpService.getToolNames().size());
		assertEquals(mcpService.getToolNames(), mcpService.getToolNames().stream()
			.sorted().toList());
		assertTrue(mcpService.getToolNames().stream().allMatch(name -> name.startsWith(
			"fiji_")));
		assertTrue(aiToolService.getToolsWithExecutors().keySet().stream().anyMatch(
			specification -> "fiji_conversation_name".equals(specification.name())));
		assertFalse(mcpService.getToolNames().contains("fiji_conversation_name"));
	}

	@Test
	public void testServerRecoversAfterJettyStops() throws Exception {
		startMcpServer();
		final Field jettyServerField = DefaultMCPService.class
			.getDeclaredField("jettyServer");
		jettyServerField.setAccessible(true);
		final Server jettyServer = (Server) jettyServerField.get(mcpService);
		assertNotNull(jettyServer);

		jettyServer.stop();
		waitForServerState(false);
		waitForServerState(true);

		assertTrue(mcpService.isServerRunning());
	}

	@Test
	public void testRejectsExternalOrigin() throws Exception {
		startMcpServer();

		assertEquals(403, getMcpResponseCode("https://attacker.example"));
	}

	@Test
	public void testAllowsLoopbackOrigin() throws Exception {
		startMcpServer();

		assertTrue(getMcpResponseCode("http://127.0.0.1:" + testPort) != 403);
	}

	@Test
	public void testServerPort() {
		// When: we start the server and get its bound port
		startMcpServer();
		final int port = mcpService.getServerPort();

		// Then: it should be an ephemeral port assigned by the operating system
		assertTrue(port > 0);
		assertTrue(port == testPort);
	}

	@Test
	public void testServerWithTools() {
		// Given: an MCPService with available tools
		assertNotNull(aiToolService);

		// When: we start the server
		startMcpServer();

		// Then: the server should expose the discovered tools
		assertTrue(mcpService.isServerRunning());
		assertTrue(mcpService.getToolCount() > 0);
	}

	@Test
	public void testHealthEndpointReportsUnmanagedServer() throws Exception {
		((DefaultMCPService) mcpService).setEnvReader(key -> null);
		startMcpServer();

		final HttpResponse<String> response = httpGet(MCPService.HEALTH_ENDPOINT);
		assertEquals(200, response.statusCode());
		final JsonObject json = JsonParser.parseString(response.body())
			.getAsJsonObject();
		assertEquals("fiji-mcp-server", json.get("server").getAsString());
		assertTrue(json.get("ready").getAsBoolean());
		assertEquals(testPort, json.get("port").getAsInt());
		assertEquals(mcpService.getToolCount(), json.get("tools").getAsInt());
		assertTrue(json.get("pid").getAsLong() > 0);
		assertFalse(json.get("managed").getAsBoolean());
	}

	@Test
	public void testShutdownForbiddenWhenUnmanaged() throws Exception {
		final DefaultMCPService service = (DefaultMCPService) mcpService;
		service.setEnvReader(key -> null);
		final AtomicInteger shutdownCalls = new AtomicInteger();
		service.setShutdownHandler(shutdownCalls::incrementAndGet);
		startMcpServer();

		final HttpResponse<String> response = httpPost(MCPService.SHUTDOWN_ENDPOINT,
			null);
		assertEquals(403, response.statusCode());
		assertEquals(0, shutdownCalls.get());
	}

	@Test
	public void testShutdownRequiresValidControlTokenAndDispatchesGracefully()
		throws Exception
	{
		final String token = "secret-control-token-123";
		final DefaultMCPService service = (DefaultMCPService) mcpService;
		service.setEnvReader(key -> MCPService.CONTROL_TOKEN_ENV.equals(key) ? token
			: null);
		final CountDownLatch shutdownInvoked = new CountDownLatch(1);
		service.setShutdownHandler(shutdownInvoked::countDown);
		startMcpServer();

		final HttpResponse<String> health = httpGet(MCPService.HEALTH_ENDPOINT);
		assertEquals(200, health.statusCode());
		assertTrue(JsonParser.parseString(health.body()).getAsJsonObject()
			.get("managed").getAsBoolean());
		assertFalse(health.body().contains(token));

		assertEquals(401, httpPost(MCPService.SHUTDOWN_ENDPOINT, null).statusCode());
		assertEquals(401, httpPost(MCPService.SHUTDOWN_ENDPOINT, "Bearer wrong")
			.statusCode());
		assertEquals(1, shutdownInvoked.getCount());

		final HttpResponse<String> accepted = httpPost(MCPService.SHUTDOWN_ENDPOINT,
			"Bearer " + token);
		assertEquals(202, accepted.statusCode());
		assertTrue(shutdownInvoked.await(5, TimeUnit.SECONDS));
	}

	@Test
	public void testShutdownDisposesServerAfterCompletingAcceptedResponse()
		throws Exception
	{
		final String token = "secret-control-token-dispose";
		final DefaultMCPService service = (DefaultMCPService) mcpService;
		final CapturingLogService logCapture = installCapturingLogService(service);
		service.setEnvReader(key -> MCPService.CONTROL_TOKEN_ENV.equals(key) ? token
			: null);
		service.setShutdownHandler(service::dispose);
		startMcpServer();

		final HttpResponse<String> accepted = httpPost(MCPService.SHUTDOWN_ENDPOINT,
			"Bearer " + token);
		assertEquals(202, accepted.statusCode());
		final JsonObject json = JsonParser.parseString(accepted.body())
			.getAsJsonObject();
		assertEquals("shutdown_requested", json.get("status").getAsString());
		waitForServerState(false);
		assertFalse(logCapture.hasWarnContaining("did not shut down gracefully"));
	}

	@Test
	public void testDisposeDrainsInFlightRequestBeforeStopping() throws Exception {
		final CountDownLatch requestInFlight = new CountDownLatch(1);
		final CountDownLatch releaseRequest = new CountDownLatch(1);
		final DefaultMCPService service = new DefaultMCPService() {

			@Override
			public int getToolCount() {
				requestInFlight.countDown();
				try {
					releaseRequest.await(5, TimeUnit.SECONDS);
				}
				catch (final InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				return super.getToolCount();
			}
		};
		context.inject(service);
		mcpService = service;

		final CapturingLogService logCapture = installCapturingLogService(service);
		service.setEnvReader(key -> null);
		startMcpServer();

		final CompletableFuture<HttpResponse<String>> responseFuture =
			CompletableFuture.supplyAsync(() -> {
				try {
					return httpGet(MCPService.HEALTH_ENDPOINT);
				}
				catch (final Exception e) {
					throw new RuntimeException(e);
				}
			});

		assertTrue(requestInFlight.await(5, TimeUnit.SECONDS));

		final CountDownLatch disposeFinished = new CountDownLatch(1);
		final Thread disposeThread = new Thread(() -> {
			service.dispose();
			disposeFinished.countDown();
		}, "Test-Dispose");
		disposeThread.start();

		try {
			assertFalse("dispose() should wait for in-flight HTTP request to finish",
				disposeFinished.await(250, TimeUnit.MILLISECONDS));
		}
		finally {
			releaseRequest.countDown();
		}

		final HttpResponse<String> response = responseFuture.get(5,
			TimeUnit.SECONDS);
		assertEquals(200, response.statusCode());
		final JsonObject json = JsonParser.parseString(response.body())
			.getAsJsonObject();
		assertEquals("fiji-mcp-server", json.get("server").getAsString());
		assertTrue(json.get("ready").getAsBoolean());

		assertTrue(disposeFinished.await(5, TimeUnit.SECONDS));
		assertFalse(service.isServerRunning());
		assertFalse(logCapture.hasWarnContaining("did not shut down gracefully"));
	}

	@Test
	public void testLaunchOnStartupEnvOverrideStartsServerWithoutMutatingPrefs() {
		final DefaultMCPService service = (DefaultMCPService) mcpService;
		prefService.put(MCPService.class, MCPService.LAUNCH_ON_START_KEY, false);
		service.setEnvReader(Map.of(
			MCPService.LAUNCH_ON_START_ENV, "true",
			MCPService.PORT_ENV, "0"
		)::get);

		service.initialize();

		assertTrue(service.isServerRunning());
		assertTrue(service.getServerPort() > 0);
		assertFalse(prefService.getBoolean(MCPService.class,
			MCPService.LAUNCH_ON_START_KEY, false));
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
			if (originalLaunchPref == null) {
				prefService.remove(MCPService.class, MCPService.LAUNCH_ON_START_KEY);
			}
			else {
				prefService.put(MCPService.class, MCPService.LAUNCH_ON_START_KEY,
					Boolean.parseBoolean(originalLaunchPref));
			}
		}
	}

	@Test
	public void testAutoPortLogsDebugAndWritesPortFile() throws Exception {
		final DefaultMCPService service = (DefaultMCPService) mcpService;
		final CapturingLogService logCapture = new CapturingLogService();
		final Field logServiceField = DefaultMCPService.class
			.getDeclaredField("logService");
		logServiceField.setAccessible(true);
		logServiceField.set(service, logCapture);

		final Path tempDir = Files.createTempDirectory("fiji-mcp-port-file-");
		final Path portFile = tempDir.resolve("bound.port");
		try {
			service.setEnvReader(Map.of(
				MCPService.PORT_ENV, "auto",
				MCPService.PORT_FILE_ENV, portFile.toString()
			)::get);

			service.startServer();
			final int boundPort = service.getServerPort();
			assertTrue(boundPort > 0);
			assertTrue(Files.exists(portFile));
			assertEquals(String.valueOf(boundPort),
				Files.readString(portFile, StandardCharsets.UTF_8).trim());
			assertTrue(logCapture.hasDebugContaining("http://127.0.0.1:" + boundPort +
				"/mcp"));
			assertFalse(logCapture.hasInfoContaining("http://127.0.0.1:" + boundPort +
				"/mcp"));

			service.dispose();
			assertFalse(Files.exists(portFile));
		}
		finally {
			Files.deleteIfExists(portFile);
			Files.deleteIfExists(tempDir);
		}
	}

	@Test
	public void testBindFailureReportsPortOnStartServerAndDoesNotCrashInitialize()
		throws Exception
	{
		final DefaultMCPService service = (DefaultMCPService) mcpService;
		final CapturingLogService logCapture = new CapturingLogService();
		final Field logServiceField = DefaultMCPService.class
			.getDeclaredField("logService");
		logServiceField.setAccessible(true);
		logServiceField.set(service, logCapture);

		try (ServerSocket occupied = new ServerSocket(0)) {
			final int occupiedPort = occupied.getLocalPort();
			service.setEnvReader(Map.of(
				MCPService.PORT_ENV, String.valueOf(occupiedPort),
				MCPService.LAUNCH_ON_START_ENV, "true"
			)::get);

			service.initialize();
			assertFalse(service.isServerRunning());
			assertTrue(logCapture.hasErrorContaining(String.valueOf(occupiedPort)));

			boolean failedWithPort = false;
			try {
				service.startServer();
			}
			catch (final IllegalStateException e) {
				failedWithPort = e.getMessage() != null && e.getMessage().contains(
					String.valueOf(occupiedPort));
			}
			assertTrue(failedWithPort);
		}
	}

	private static CapturingLogService installCapturingLogService(
		final DefaultMCPService service) throws Exception
	{
		final CapturingLogService logCapture = new CapturingLogService();
		final Field logServiceField = DefaultMCPService.class
			.getDeclaredField("logService");
		logServiceField.setAccessible(true);
		logServiceField.set(service, logCapture);
		return logCapture;
	}

	private static void restoreProperty(final String key, final String previous) {
		if (previous == null) {
			System.clearProperty(key);
		}
		else {
			System.setProperty(key, previous);
		}
	}

	private HttpResponse<String> httpGet(final String path) throws Exception {
		final HttpRequest request = HttpRequest.newBuilder(
			URI.create("http://127.0.0.1:" + testPort + path)).GET().build();
		return HttpClient.newHttpClient().send(request,
			HttpResponse.BodyHandlers.ofString());
	}

	private HttpResponse<String> httpPost(final String path,
		final String authorization) throws Exception
	{
		final HttpRequest.Builder builder = HttpRequest.newBuilder(
			URI.create("http://127.0.0.1:" + testPort + path))
			.POST(HttpRequest.BodyPublishers.noBody());
		if (authorization != null) {
			builder.header("Authorization", authorization);
		}
		return HttpClient.newHttpClient().send(builder.build(),
			HttpResponse.BodyHandlers.ofString());
	}

	private void startMcpServer() {
		mcpService.startServer();
		testPort = mcpService.getServerPort();
		assertTrue(testPort > 0);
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

	private void waitForServerState(final boolean expected)
		throws InterruptedException
	{
		final long deadline = System.nanoTime() +
			TimeUnit.SECONDS.toNanos(5);
		while (mcpService.isServerRunning() != expected &&
			System.nanoTime() < deadline)
		{
			Thread.sleep(50);
		}
		assertTrue("Unexpected MCP server running state",
			mcpService.isServerRunning() == expected);
	}

	private static class SilentLogService extends AbstractLogService {

		SilentLogService() {
			setLevel(LogLevel.NONE);
		}

		@Override
		protected void messageLogged(final LogMessage message) {}
	}

	private static class CapturingLogService extends AbstractLogService {

		private final List<LogMessage> messages = new ArrayList<>();

		CapturingLogService() {
			setLevel(LogLevel.DEBUG);
		}

		@Override
		protected synchronized void messageLogged(final LogMessage message) {
			messages.add(message);
		}

		synchronized boolean hasDebugContaining(final String snippet) {
			return messages.stream().anyMatch(m -> m.level() == LogLevel.DEBUG &&
				m.text() != null && m.text().contains(snippet));
		}

		synchronized boolean hasInfoContaining(final String snippet) {
			return messages.stream().anyMatch(m -> m.level() == LogLevel.INFO &&
				m.text() != null && m.text().contains(snippet));
		}

		synchronized boolean hasWarnContaining(final String snippet) {
			return messages.stream().anyMatch(m -> m.level() == LogLevel.WARN &&
				m.text() != null && m.text().contains(snippet));
		}

		synchronized boolean hasErrorContaining(final String snippet) {
			return messages.stream().anyMatch(m -> m.level() == LogLevel.ERROR &&
				m.text() != null && m.text().contains(snippet));
		}
	}

	private int getMcpResponseCode(final String origin)
		throws Exception
	{
		try (Socket socket = new Socket("127.0.0.1", testPort)) {
			try (PrintWriter writer = new PrintWriter(new OutputStreamWriter(
				socket.getOutputStream(), StandardCharsets.US_ASCII)))
			{
				writer.print("GET /mcp HTTP/1.1\r\n");
				writer.print("Host: 127.0.0.1:" + testPort + "\r\n");
				writer.print("Origin: " + origin + "\r\n");
				writer.print("Accept: application/json, text/event-stream\r\n");
				writer.print("Connection: close\r\n\r\n");
				writer.flush();

				try (BufferedReader reader = new BufferedReader(new InputStreamReader(
					socket.getInputStream(), StandardCharsets.US_ASCII)))
				{
					final String statusLine = reader.readLine();
					return Integer.parseInt(statusLine.split(" ")[1]);
				}
			}
		}
	}
}
