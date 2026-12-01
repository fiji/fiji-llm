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

import net.imagej.ImageJService;

/**
 * Service for managing MCP (Model Context Protocol) server integration.
 * <p>
 * This service exposes tools discovered by AiToolService through an MCP server
 * running on localhost, making them available to external MCP clients.
 * </p>
 */
public interface MCPService extends ImageJService {

	/**
	 * Preference key for the MCP server port configuration.
	 */
	String PORT_KEY = "sc.fiji.mcp.port";

	/**
	 * Environment variable override for the MCP server port configuration.
	 */
	String PORT_ENV = "FIJI_MCP_PORT";

	/**
	 * Default port for the MCP server.
	 */
	int DEFAULT_PORT = 9090;

	/**
	 * Preference key for the MCP launch on startup setting.
	 */
	String LAUNCH_ON_START_KEY = "sc.fiji.mcp.launchOnStartup";

	/**
	 * Environment variable override for the MCP launch on startup setting.
	 */
	String LAUNCH_ON_START_ENV = "FIJI_MCP_LAUNCH_ON_STARTUP";

	/**
	 * Default value for launch on startup (false).
	 */
	boolean DEFAULT_LAUNCH_ON_START = false;

	/**
	 * System property key for the per-launch managed shutdown control token.
	 */
	String CONTROL_TOKEN_KEY = "sc.fiji.mcp.controlToken";

	/**
	 * Environment variable for the per-launch managed shutdown control token.
	 */
	String CONTROL_TOKEN_ENV = "FIJI_MCP_CONTROL_TOKEN";

	/**
	 * System property key for an optional file path where the bound MCP server
	 * port is written once the server is ready.
	 */
	String PORT_FILE_KEY = "sc.fiji.mcp.portFile";

	/**
	 * Environment variable for an optional file path where the bound MCP server
	 * port is written once the server is ready.
	 */
	String PORT_FILE_ENV = "FIJI_MCP_PORT_FILE";

	/**
	 * Loopback HTTP path for server readiness and identity checks.
	 */
	String HEALTH_ENDPOINT = "/health";

	/**
	 * Loopback HTTP path for token-authenticated graceful application shutdown.
	 */
	String SHUTDOWN_ENDPOINT = "/shutdown";

	/**
	 * Origin of a resolved MCP configuration setting.
	 */
	enum ConfigSource {
		SYSTEM_PROPERTY,
		ENVIRONMENT,
		PREFERENCE,
		DEFAULT
	}

	/**
	 * Resolved MCP configuration value together with where it came from.
	 *
	 * @param <T> the value type
	 * @param value the resolved value
	 * @param source where the value was resolved from
	 * @param sourceKey the system property name, environment variable name, or
	 *          preference key associated with the value
	 */
	record ConfigValue<T>(T value, ConfigSource source, String sourceKey) {

		/**
		 * Returns true when this setting came from a per-launch system property or
		 * environment variable override rather than saved preferences or defaults.
		 *
		 * @return true if overridden for the current launch
		 */
		public boolean isLaunchOverride() {
			return source == ConfigSource.SYSTEM_PROPERTY ||
				source == ConfigSource.ENVIRONMENT;
		}
	}

	/**
	 * Starts the MCP server if it is not already running.
	 * <p>
	 * This method lazy-initializes the MCP server on first call.
	 * </p>
	 */
	void startServer();

	/**
	 * Checks if the MCP server is currently running.
	 *
	 * @return true if the server is running, false otherwise
	 */
	boolean isServerRunning();

	/**
	 * Gets the port on which the MCP server is running, or the configured port
	 * when the server is stopped.
	 *
	 * @return the live bound server port when running, or the configured port
	 *         (default 9090; 0 requests an OS-assigned free port)
	 */
	int getServerPort();

	/**
	 * Resolves the configured MCP server port and where it came from.
	 * <p>
	 * Resolution precedence is JVM system property ({@link #PORT_KEY}),
	 * environment variable ({@link #PORT_ENV}), saved user preference, and
	 * {@link #DEFAULT_PORT}. A resolved value of {@code 0} requests an
	 * OS-assigned free port when the server starts.
	 * </p>
	 *
	 * @return the configured port and its source
	 */
	ConfigValue<Integer> getPortConfig();

	/**
	 * Resolves the configured launch-on-startup setting and where it came from.
	 * <p>
	 * Resolution precedence is JVM system property ({@link #LAUNCH_ON_START_KEY}),
	 * environment variable ({@link #LAUNCH_ON_START_ENV}), saved user preference,
	 * and {@link #DEFAULT_LAUNCH_ON_START}.
	 * </p>
	 *
	 * @return the configured launch-on-startup flag and its source
	 */
	ConfigValue<Boolean> getLaunchOnStartupConfig();

	/**
	 * Gets the number of tools currently available in the MCP server.
	 *
	 * @return the tool count (0 if server is not running)
	 */
	int getToolCount();

	/**
	 * Gets the names of tools currently exposed by the MCP server.
	 *
	 * @return an alphabetically sorted list of tool names, or an empty list when
	 *         the server is not running
	 */
	List<String> getToolNames();
}
