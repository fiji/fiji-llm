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

import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;

import org.scijava.ItemVisibility;
import org.scijava.command.Command;
import org.scijava.command.DynamicCommand;
import org.scijava.module.MutableModuleItem;
import org.scijava.plugin.Menu;
import org.scijava.plugin.Parameter;
import org.scijava.plugin.Plugin;
import org.scijava.prefs.PrefService;
import org.scijava.ui.UIService;
import org.scijava.widget.Button;

import sc.fiji.llm.mcp.MCPService;
import sc.fiji.llm.ui.MCPToolViewer;

/**
 * Manage MCP (Model Context Protocol) server settings. Provides a user
 * interface to configure the MCP server port and view its status.
 */
@Plugin(type = Command.class, description = "Manage Fiji MCP Server settings",
	iconPath = "/icons/robot-icon-32.png", menu = { @Menu(label = "Help"), @Menu(
		label = "Assistants"), @Menu(label = "Manage Fiji MCP Server...") })
public class Manage_MCP extends DynamicCommand {

	private static final String WIDTH = "300";
	private static final String COPY_PLACEHOLDER = "Choose...";
	private static final String COPY_SERVER_URL = "Server URL";
	private static final String COPY_VS_CODE_CONFIG = "VS Code Config";
	private static final String COPY_CLAUDE_CODE_COMMAND = "Claude Code Command";

	@Parameter
	private MCPService mcpService;

	@Parameter
	private PrefService prefService;

	@Parameter
	private UIService uiService;

	@Parameter
	private MCPToolViewer mcpToolViewer;

	@Parameter(label = "", visibility = ItemVisibility.MESSAGE, persist = false,
		required = false)
	private String welcomeMessage = "";

	@Parameter(label = "Server Status", visibility = ItemVisibility.MESSAGE,
		persist = false, required = false)
	private String serverStatus = "";

	@Parameter(label = "MCP Server URL", visibility = ItemVisibility.MESSAGE,
		persist = false, required = false)
	private String mcpServerUrl = "";

	@Parameter(label = "Available tools", visibility = ItemVisibility.MESSAGE,
		persist = false, required = false)
	private String availableTools = "";

	@Parameter(label = "View tools...", persist = false, callback = "showTools")
	private Button viewToolsButton;

	@Parameter(label = "Port Configuration",
		description = "Port for MCP server (1-65535)", min = "1", max = "65535",
		persist = false)
	private int port;

	@Parameter(label = "Port Configuration", visibility = ItemVisibility.MESSAGE,
		persist = false, required = false)
	private String portOverrideMessage = "";

	@Parameter(label = "Copy:", description = "Select an item to copy it to the clipboard",
		choices = { COPY_PLACEHOLDER, COPY_SERVER_URL, COPY_VS_CODE_CONFIG,
			COPY_CLAUDE_CODE_COMMAND }, persist = false,
		callback = "copySelectionChanged")
	private String copySelection = COPY_PLACEHOLDER;

	@Parameter(label = "Launch MCP on Startup",
		description = "Automatically launch MCP server when Fiji starts",
		persist = false)
	private boolean launchOnStartup;

	@Parameter(label = "Launch MCP on Startup",
		visibility = ItemVisibility.MESSAGE, persist = false, required = false)
	private String launchOnStartupOverrideMessage = "";

	@Parameter(label = "Start Server", persist = false, callback = "startServer")
	private Button startServerButton;

	private MCPService.ConfigValue<Integer> portConfig;
	private MCPService.ConfigValue<Boolean> launchOnStartupConfig;

	@Override
	public void initialize() {
		StringBuilder welcomeMsg = new StringBuilder();
		welcomeMsg.append("<body style='width: " + WIDTH + "px'>");
		welcomeMsg.append("<h2 style='text-align: center'>Fiji MCP Server</h2>");
		welcomeMsg.append(
			"<p>The <b>Model Context Protocol (MCP)</b> server exposes Fiji tools to AI assistants.</p>");
		welcomeMsg.append(
			"<p>Configure the server port and check its status here.</p>");
		welcomeMsg.append(
			"<p>To use Fiji MCP from your assistant software, such as Claude Desktop or VS Code, it's often easiest to ask the built-in agent to help connect and follow its instructions. If it asks for connection details, use the <code>Copy:</code> selector below.</p>");
		welcomeMsg.append("</body>");
		welcomeMessage = welcomeMsg.toString();

		portConfig = mcpService.getPortConfig();
		launchOnStartupConfig = mcpService.getLaunchOnStartupConfig();

		final int savedPort = prefService.getInt(MCPService.class,
			MCPService.PORT_KEY, MCPService.DEFAULT_PORT);
		port = (savedPort >= 1 && savedPort <= 65535) ? savedPort
			: MCPService.DEFAULT_PORT;

		launchOnStartup = prefService.getBoolean(MCPService.class,
			MCPService.LAUNCH_ON_START_KEY, MCPService.DEFAULT_LAUNCH_ON_START);

		configureOverrideVisibility();
		updateServerStatus();
		updateOverrideMessages();
	}

	private void configureOverrideVisibility() {
		if (portConfig.isLaunchOverride()) {
			resolveInput("port");
			getInfo().getMutableInput("port", Integer.class).setVisibility(
				ItemVisibility.INVISIBLE);
		}
		else {
			resolveInput("portOverrideMessage");
			getInfo().getMutableInput("portOverrideMessage", String.class)
				.setVisibility(ItemVisibility.INVISIBLE);
		}

		if (launchOnStartupConfig.isLaunchOverride()) {
			resolveInput("launchOnStartup");
			getInfo().getMutableInput("launchOnStartup", Boolean.class).setVisibility(
				ItemVisibility.INVISIBLE);
		}
		else {
			resolveInput("launchOnStartupOverrideMessage");
			getInfo().getMutableInput("launchOnStartupOverrideMessage", String.class)
				.setVisibility(ItemVisibility.INVISIBLE);
		}
	}

	private void updateOverrideMessages() {
		if (portConfig != null && portConfig.isLaunchOverride()) {
			final int savedPort = prefService.getInt(MCPService.class,
				MCPService.PORT_KEY, MCPService.DEFAULT_PORT);
			final String activePortText;
			if (portConfig.value() == 0) {
				activePortText = mcpService.isServerRunning()
					? "Auto-assigned (port " + mcpService.getServerPort() + ")"
					: "Auto-assigned on start";
			}
			else {
				activePortText = String.valueOf(portConfig.value());
			}
			portOverrideMessage = "<body style='width: " + WIDTH + "px'><p><b>" +
				activePortText + "</b> (set by " + formatOverrideSource(portConfig) +
				")</p><p style='color: gray;'>Saved preference: " + savedPort +
				". Unset <code>" + portConfig.sourceKey() +
				"</code> to edit here.</p></body>";
			getInfo().getMutableInput("portOverrideMessage", String.class).setValue(
				this, portOverrideMessage);
		}

		if (launchOnStartupConfig != null && launchOnStartupConfig
			.isLaunchOverride())
		{
			final boolean savedLaunch = prefService.getBoolean(MCPService.class,
				MCPService.LAUNCH_ON_START_KEY, MCPService.DEFAULT_LAUNCH_ON_START);
			launchOnStartupOverrideMessage = "<body style='width: " + WIDTH +
				"px'><p><b>" + (launchOnStartupConfig.value() ? "Enabled" : "Disabled") +
				"</b> (set by " + formatOverrideSource(launchOnStartupConfig) +
				")</p><p style='color: gray;'>Saved preference: " +
				(savedLaunch ? "Enabled" : "Disabled") + ". Unset <code>" +
				launchOnStartupConfig.sourceKey() + "</code> to edit here.</p></body>";
			getInfo().getMutableInput("launchOnStartupOverrideMessage", String.class)
				.setValue(this, launchOnStartupOverrideMessage);
		}
	}

	private static String formatOverrideSource(
		final MCPService.ConfigValue<?> config)
	{
		if (config.source() == MCPService.ConfigSource.SYSTEM_PROPERTY) {
			return "JVM property <code>-D" + config.sourceKey() + "</code>";
		}
		return "environment variable <code>" + config.sourceKey() + "</code>";
	}

	/**
	 * Updates the server status message display.
	 */
	private void updateServerStatus() {
		StringBuilder statusMsg = new StringBuilder();
		statusMsg.append("<body style='width: " + WIDTH + "px'>");

		if (mcpService.isServerRunning()) {
			statusMsg.append("<p style='color: green;'><b>✓ Server Running</b></p>");
			availableTools = "<p>" + toolCountText(mcpService.getToolCount()) + "</p>";

			// Update MCP Server URL display
			final int serverPort = mcpService.getServerPort();
			StringBuilder urlMsg = new StringBuilder();
			urlMsg.append("<p>http://localhost:" + serverPort + "/mcp</p>");
			mcpServerUrl = urlMsg.toString();
		} else {
			statusMsg.append("<p style='color: orange;'><b>⚠ Server Not Running</b></p>");
			statusMsg.append("<p>Click 'Start Server' to initialize.</p>");
			availableTools = "<p style='color: gray;'>Unavailable until the server is running.</p>";

			// Clear MCP Server URL when server is not running
			mcpServerUrl = "<p style='color: gray;'>Server URL will appear here when running.</p>";
		}

		statusMsg.append("</body>");
		serverStatus = statusMsg.toString();

		// Update the UI display
		final MutableModuleItem<String> statusItem = getInfo().getMutableInput(
			"serverStatus", String.class);
		statusItem.setValue(this, serverStatus);

		// Update the MCP Server URL display
		final MutableModuleItem<String> urlItem = getInfo().getMutableInput(
			"mcpServerUrl", String.class);
		urlItem.setValue(this, mcpServerUrl);

		// Update the available tools display
		final MutableModuleItem<String> toolsItem = getInfo().getMutableInput(
			"availableTools", String.class);
		toolsItem.setValue(this, availableTools);
	}

	private String toolCountText(final int count) {
		return count + (count == 1 ? " tool" : " tools");
	}

	@Override
	public void run() {
		final boolean portOverridden = portConfig != null && portConfig
			.isLaunchOverride();
		if (!portOverridden) {
			final int previousPort = prefService.getInt(MCPService.class,
				MCPService.PORT_KEY, MCPService.DEFAULT_PORT);
			if (port != previousPort) {
				prefService.put(MCPService.class, MCPService.PORT_KEY, port);

				if (mcpService.isServerRunning() &&
					mcpService.getServerPort() != port)
				{
					uiService.showDialog(
						"Port configuration updated to " + port + ".\n\n"
							+ "Please restart Fiji for the new port to take effect.",
						"MCP Server Port Changed");
				}
			}
		}

		final boolean launchOverridden = launchOnStartupConfig != null &&
			launchOnStartupConfig.isLaunchOverride();
		if (!launchOverridden) {
			final boolean previousLaunchOnStartup = prefService.getBoolean(
				MCPService.class, MCPService.LAUNCH_ON_START_KEY,
				MCPService.DEFAULT_LAUNCH_ON_START);
			if (launchOnStartup != previousLaunchOnStartup) {
				prefService.put(MCPService.class, MCPService.LAUNCH_ON_START_KEY,
					launchOnStartup);
			}
		}
	}

	/**
	 * Callback triggered when the Start Server button is clicked.
	 */
	@SuppressWarnings( "unused" )
	private void startServer() {
		if (mcpService.isServerRunning()) {
			uiService.showDialog("MCP Server is already running on port " +
				mcpService.getServerPort());
			return;
		}

		final boolean portOverridden = portConfig != null && portConfig
			.isLaunchOverride();
		if (!portOverridden && port >= 1 && port <= 65535) {
			final int previousPort = prefService.getInt(MCPService.class,
				MCPService.PORT_KEY, MCPService.DEFAULT_PORT);
			if (port != previousPort) {
				prefService.put(MCPService.class, MCPService.PORT_KEY, port);
			}
		}

		try {
			mcpService.startServer();
			updateServerStatus();
			updateOverrideMessages();
			uiService.showDialog("MCP Server started successfully on port " +
				mcpService.getServerPort());
		} catch (final Exception e) {
			uiService.showDialog("Failed to start MCP Server: " + e.getMessage(),
				"Error");
		}
	}

	private void copyToClipboard(final String value, final String description) {
		// TODO replace with SystemClipboard. See https://github.com/scijava/scijava-common/issues/492
		try {
			Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
				new StringSelection(value), null);
			uiService.showDialog(description + " copied to the clipboard.");
		} catch (final RuntimeException e) {
			uiService.showDialog("Could not copy " + description.toLowerCase() + ": " +
				e.getMessage(), "Clipboard Error");
		}
	}

	private String getRunningServerUrl() {
		if (!mcpService.isServerRunning()) {
			uiService.showDialog("Start the MCP server before copying its connection details.",
				"MCP Server Not Running");
			return null;
		}
		return "http://localhost:" + mcpService.getServerPort() + "/mcp";
	}

	@SuppressWarnings("unused")
	private void copySelectionChanged() {
		if (COPY_PLACEHOLDER.equals(copySelection)) return;

		try {
			final String url = getRunningServerUrl();
			if (url == null) return;

			switch (copySelection) {
				case COPY_SERVER_URL:
					copyToClipboard(url, "MCP server URL");
					break;
				case COPY_VS_CODE_CONFIG:
					copyToClipboard("""
						{
						  "servers": {
						    "fiji": {
						      "type": "http",
						      "url": "%s"
						    }
						  }
						}
						""".formatted(url), "VS Code MCP configuration");
					break;
				case COPY_CLAUDE_CODE_COMMAND:
					copyToClipboard(
						"claude mcp add --transport http fiji --scope user " + url,
						"Claude Code command");
					break;
				default:
					break;
			}
		}
		finally {
			copySelection = COPY_PLACEHOLDER;
			getInfo().getMutableInput("copySelection", String.class).setValue(this,
				copySelection);
		}
	}

	@SuppressWarnings("unused")
	private void showTools() {
		if (!mcpService.isServerRunning()) {
			uiService.showDialog("Start the MCP server before viewing its tools.",
				"MCP Server Not Running");
			return;
		}

		mcpToolViewer.show(mcpService.getToolNames());
	}
}
