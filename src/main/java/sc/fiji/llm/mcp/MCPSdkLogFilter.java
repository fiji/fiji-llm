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

import java.util.List;
import java.util.function.Predicate;

import org.slf4j.ILoggerFactory;
import org.slf4j.LoggerFactory;
import org.slf4j.Marker;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.spi.FilterReply;
import io.modelcontextprotocol.server.McpAsyncServer;
import io.modelcontextprotocol.spec.McpTransport;
import io.modelcontextprotocol.util.KeepAliveScheduler;
import io.modelcontextprotocol.util.ToolInputValidator;

/**
 * Logback filter that demotes routine MCP Java SDK log messages to DEBUG.
 * <p>
 * The SDK logs ordinary client behavior at INFO, WARN, or ERROR: every
 * session handshake, a client dropping its notification stream, an
 * unanswered keep-alive ping, and tool arguments that fail schema validation
 * (which the client already receives as a tool error). Fiji's logback
 * configuration prints INFO and above, so these messages reach the console
 * even though nothing needs attention. This filter re-logs each matching
 * message at DEBUG on its original logger and denies the original event.
 * Enabling DEBUG for {@code io.modelcontextprotocol} still shows them.
 * </p>
 */
public class MCPSdkLogFilter extends TurboFilter {

	/**
	 * Logger used by the streamable session transport. Its class is nested in
	 * {@code HttpServletStreamableServerTransportProvider}, but it inherits the
	 * {@code logger} constant declared on {@link McpTransport}, which shadows the
	 * provider's own logger.
	 */
	private static final String SESSION_TRANSPORT = McpTransport.class.getName();

	/**
	 * Message the SDK uses when writing to a closed notification stream.
	 * NB: workaround for https://github.com/modelcontextprotocol/java-sdk/issues/1374
	 */
	private static final String CLIENT_DISCONNECTED = "Client disconnected";

	private static final List<Rule> RULES = List.of(
		new Rule(McpAsyncServer.class.getName(), "Client initialize request"),
		new Rule(SESSION_TRANSPORT, "Failed to send message to session {}: {}",
			params -> params != null && params.length > 1 &&
				CLIENT_DISCONNECTED.equals(params[1])),
		new Rule(SESSION_TRANSPORT, "Failed to complete async context for session"),
		new Rule(KeepAliveScheduler.class.getName(), "Keep-alive ping to session"),
		new Rule(ToolInputValidator.class.getName(), "Tool ("));

	/**
	 * Adds this filter to the active logback context, unless SLF4J is bound to
	 * a different backend or the filter is already installed.
	 */
	public static void install() {
		final ILoggerFactory factory = LoggerFactory.getILoggerFactory();
		if (factory instanceof LoggerContext) install((LoggerContext) factory);
	}

	/**
	 * Adds this filter to the given logback context, unless it is already
	 * installed there.
	 *
	 * @param context the logback context to filter
	 */
	static void install(final LoggerContext context) {
		if (context.getTurboFilterList().stream().anyMatch(
			MCPSdkLogFilter.class::isInstance)) return;
		final MCPSdkLogFilter filter = new MCPSdkLogFilter();
		filter.setContext(context);
		filter.start();
		context.addTurboFilter(filter);
	}

	@Override
	public FilterReply decide(final Marker marker, final Logger logger,
		final Level level, final String format, final Object[] params,
		final Throwable t)
	{
		if (format == null || logger == null || !level.isGreaterOrEqual(
			Level.INFO)) return FilterReply.NEUTRAL;
		for (final Rule rule : RULES) {
			if (rule.matches(logger.getName(), format, params)) {
				// Re-entering at DEBUG skips this filter because of the level check
				logger.debug(format, params);
				return FilterReply.DENY;
			}
		}
		return FilterReply.NEUTRAL;
	}

	/**
	 * A routine SDK message, identified by its logger, the start of its message
	 * format, and a condition on its arguments.
	 */
	private record Rule(String loggerName, String formatPrefix,
		Predicate<Object[]> paramsCondition)
	{

		private Rule(final String loggerName, final String formatPrefix) {
			this(loggerName, formatPrefix, params -> true);
		}

		private boolean matches(final String name, final String format,
			final Object[] params)
		{
			return loggerName.equals(name) && format.startsWith(formatPrefix) &&
				paramsCondition.test(params);
		}
	}
}
