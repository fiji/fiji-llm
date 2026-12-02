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
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.modelcontextprotocol.server.McpAsyncServer;
import io.modelcontextprotocol.spec.McpTransport;
import io.modelcontextprotocol.util.KeepAliveScheduler;
import io.modelcontextprotocol.util.ToolInputValidator;

/**
 * Tests {@link MCPSdkLogFilter} against the logback configuration Fiji uses.
 */
public class MCPSdkLogFilterTest {

	private static final String SESSION = "c42e2d88-3d7a-4b55-b19f-92b9bf7c6777";

	private LoggerContext context;
	private ListAppender<ILoggingEvent> appender;

	@Before
	public void setUp() {
		context = (LoggerContext) LoggerFactory.getILoggerFactory();
		appender = new ListAppender<>();
		appender.setContext(context);
		appender.start();
		context.getLogger(Logger.ROOT_LOGGER_NAME).addAppender(appender);
		MCPSdkLogFilter.install();
	}

	@After
	public void tearDown() {
		context.getLogger(Logger.ROOT_LOGGER_NAME).detachAppender(appender);
		appender.stop();
		context.getLogger("io.modelcontextprotocol").setLevel(null);
	}

	@Test
	public void testRoutineMessagesAreHiddenAtDefaultLevel() {
		logRoutineMessages();

		assertEquals(List.of(), appender.list);
	}

	@Test
	public void testRoutineMessagesAppearAtDebugWhenEnabled() {
		context.getLogger("io.modelcontextprotocol").setLevel(Level.DEBUG);

		logRoutineMessages();

		assertEquals(5, appender.list.size());
		assertTrue(appender.list.stream().allMatch(event -> event
			.getLevel() == Level.DEBUG));
		assertEquals("Failed to send message to session " + SESSION +
			": Client disconnected", appender.list.get(1).getFormattedMessage());
	}

	@Test
	public void testUnexpectedSendFailureStillLogsError() {
		transportLogger().error("Failed to send message to session {}: {}",
			SESSION, "Serialization failed");

		assertEquals(1, appender.list.size());
		assertEquals(Level.ERROR, appender.list.get(0).getLevel());
	}

	@Test
	public void testOtherSdkWarningsAreUnchanged() {
		sdkLogger(McpAsyncServer.class).warn("Replace existing Tool with name '{}'",
			"fiji_image_view");

		assertEquals(1, appender.list.size());
		assertEquals(Level.WARN, appender.list.get(0).getLevel());
	}

	@Test
	public void testInstallIsIdempotent() {
		MCPSdkLogFilter.install();
		context.getLogger("io.modelcontextprotocol").setLevel(Level.DEBUG);

		transportLogger().error("Failed to send message to session {}: {}",
			SESSION, "Client disconnected");

		assertEquals(1, appender.list.size());
	}

	/**
	 * Logs the messages MCP SDK 2.1.0 emits for a client handshake, a client
	 * dropping its notification stream, and an argument failing schema
	 * validation.
	 */
	private void logRoutineMessages() {
		sdkLogger(McpAsyncServer.class).info(
			"Client initialize request - Protocol: {}, Capabilities: {}, Info: {}",
			"2025-11-25", "ClientCapabilities[]", "antigravity-client");
		transportLogger().error("Failed to send message to session {}: {}",
			SESSION, "Client disconnected");
		transportLogger().warn("Failed to complete async context for session {}: {}",
			SESSION, "s=HANDLING rs=COMPLETING os=ABORTED");
		sdkLogger(KeepAliveScheduler.class).warn(
			"Keep-alive ping to session {} failed: {}", SESSION,
			"Failed to send message to session " + SESSION);
		sdkLogger(ToolInputValidator.class).warn(
			"Tool (fiji_command_search) input validation failed: " +
				"[/query: integer found, string expected]");
	}

	/**
	 * Returns the logger the streamable session transport writes to. The
	 * transport inherits the {@code logger} constant from {@link McpTransport}.
	 */
	private Logger transportLogger() {
		return sdkLogger(McpTransport.class);
	}

	private Logger sdkLogger(final Class<?> sdkClass) {
		return context.getLogger(sdkClass);
	}
}
