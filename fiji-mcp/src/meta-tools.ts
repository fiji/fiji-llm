import type { CallToolResult, Tool } from "@modelcontextprotocol/sdk/types.js";
import type { FijiProcessManager } from "./fiji-process.js";
import {
  DEFAULT_HEADLESS_TIMEOUT_MS,
  MAX_HEADLESS_TIMEOUT_MS,
  type PortSpec,
} from "./types.js";

export const META_TOOLS: readonly Tool[] = [
  {
    name: "fiji_app_status",
    description:
      "Inspect the status and ownership mode of the Fiji application managed or attached by fiji-mcp, including whether lifecycle control (restart/shutdown) is permitted.",
    inputSchema: {
      type: "object",
      properties: {},
      additionalProperties: false,
    },
  },
  {
    name: "fiji_app_restart",
    description:
      "Gracefully quit and relaunch the Fiji application started by fiji-mcp (or launch Fiji if it is not currently running), then reconnect the MCP session. Optionally specify port or auto_port to restart on a different port. Refuses while attached to a running externally started Fiji instance.",
    inputSchema: {
      type: "object",
      properties: {
        port: {
          type: "integer",
          description:
            "Optional localhost port (1-65535) for the restarted Fiji MCP server. Omit to keep the current port setting.",
        },
        auto_port: {
          type: "boolean",
          description:
            "Set to true to let Fiji automatically choose an unused localhost port on restart. Cannot be combined with port.",
        },
      },
      additionalProperties: false,
    },
  },
  {
    name: "fiji_app_shutdown",
    description:
      "Request graceful shutdown (File > Quit) of the Fiji application started by fiji-mcp. Prompts in Fiji are respected instead of force-killing the process. Refuses when attached to an externally started Fiji instance.",
    inputSchema: {
      type: "object",
      properties: {},
      additionalProperties: false,
    },
  },
  {
    name: "fiji_headless_run",
    description:
      "Run the provisioned Fiji installation in an isolated headless subprocess (--headless) to execute a script or CLI arguments without disturbing the live interactive Fiji window or MCP server.",
    inputSchema: {
      type: "object",
      properties: {
        script_path: {
          type: "string",
          description:
            "Path to a Fiji script or macro file to execute via --run (for example, /path/to/analysis.py or .ijm).",
        },
        script_args: {
          type: "string",
          description:
            "Optional key=value parameter string passed directly after --run <script_path> (for example, \"input='/data/a.tif',threshold=50\").",
        },
        args: {
          type: "array",
          items: { type: "string" },
          description:
            "Optional additional Fiji CLI arguments appended as discrete argv elements (no shell interpolation).",
        },
        timeout_ms: {
          type: "integer",
          description: `Execution timeout in milliseconds (default ${DEFAULT_HEADLESS_TIMEOUT_MS}, max ${MAX_HEADLESS_TIMEOUT_MS}).`,
        },
        working_directory: {
          type: "string",
          description: "Optional working directory for the headless Fiji subprocess.",
        },
      },
      additionalProperties: false,
    },
  },
];

const META_TOOL_NAMES: ReadonlySet<string> = new Set(META_TOOLS.map((t) => t.name));

export function isMetaTool(name: string): boolean {
  return META_TOOL_NAMES.has(name);
}

export interface MetaToolHooks {
  onBeforeRestart: () => Promise<void>;
  onAfterRestart: (mcpUrl: string) => Promise<void>;
  onAfterShutdown: () => Promise<void>;
}

/**
 * Executes a fiji-mcp supervisor meta-tool and returns a structured JSON MCP CallToolResult.
 */
export async function executeMetaTool(
  name: string,
  args: Record<string, unknown>,
  processManager: FijiProcessManager,
  hooks: MetaToolHooks,
): Promise<CallToolResult> {
  try {
    switch (name) {
      case "fiji_app_status":
        return await handleStatus(processManager);
      case "fiji_app_restart":
        return await handleRestart(args, processManager, hooks);
      case "fiji_app_shutdown":
        return await handleShutdown(processManager, hooks);
      case "fiji_headless_run":
        return await handleHeadlessRun(args, processManager);
      default:
        return jsonToolResult({ error: `Unknown fiji-mcp tool: ${name}` }, true);
    }
  } catch (error) {
    return jsonToolResult(
      { error: error instanceof Error ? error.message : String(error) },
      true,
    );
  }
}

async function handleStatus(processManager: FijiProcessManager): Promise<CallToolResult> {
  const probe = await processManager.syncOwnership();
  const ownership = processManager.getOwnership();
  const install = processManager.getInstallation();
  const running = probe.kind === "fiji" || probe.kind === "legacy_fiji";
  const mcpUrl = processManager.getMcpUrl();

  const payload: Record<string, unknown> = {
    ownership: ownership.kind,
    can_manage_lifecycle: ownership.kind !== "attached",
    port_mode: processManager.getPortSpec().mode,
    running,
  };
  if (mcpUrl !== null) {
    payload.mcp_url = mcpUrl;
  }

  if (install) {
    payload.fiji_dir = install.fijiDir;
    payload.launcher = install.launcherPath;
    payload.installation_source = install.kind;
  }
  if (probe.kind === "fiji") {
    payload.ready = probe.health.ready;
    payload.port = probe.health.port;
    payload.fiji_tools = probe.health.tools;
    if (probe.health.pid !== undefined) payload.pid = probe.health.pid;
    if (probe.health.managed !== undefined) payload.managed_shutdown_enabled = probe.health.managed;
  } else if (processManager.getActivePort() !== null) {
    payload.port = processManager.getActivePort();
  }
  if (ownership.kind === "managed") {
    payload.log_path = ownership.logPath;
  }
  if (probe.kind === "not_running") {
    payload.recommended_tools = ["fiji_app_restart"];
  }

  return jsonToolResult(payload, false);
}

async function handleRestart(
  args: Record<string, unknown>,
  processManager: FijiProcessManager,
  hooks: MetaToolHooks,
): Promise<CallToolResult> {
  const portOverride = parseRestartPortOverride(args);

  await processManager.syncOwnership();
  if (processManager.getOwnership().kind === "attached") {
    return jsonToolResult(
      {
        status: "refused",
        error:
          "Cannot restart Fiji because fiji-mcp attached to an externally started Fiji instance.",
      },
      true,
    );
  }

  await hooks.onBeforeRestart();
  const ownership = await processManager.restart(portOverride);
  if (ownership.kind !== "managed") {
    return jsonToolResult(
      { status: "error", error: `Unexpected ownership state after restart: ${ownership.kind}` },
      true,
    );
  }
  await hooks.onAfterRestart(ownership.url);

  return jsonToolResult(
    {
      status: "restarted",
      port: ownership.port,
      port_mode: processManager.getPortSpec().mode,
      mcp_url: ownership.url,
      fiji_dir: ownership.fijiDir,
      fiji_tools: ownership.health.tools,
      pid: ownership.health.pid,
    },
    false,
  );
}

function parseRestartPortOverride(args: Record<string, unknown>): PortSpec | undefined {
  const hasPort = args.port !== undefined;
  const hasAutoPort = args.auto_port !== undefined;

  if (hasAutoPort && typeof args.auto_port !== "boolean") {
    throw new Error("Invalid auto_port: expected a boolean.");
  }
  if (hasPort && args.auto_port === true) {
    throw new Error("Specify either port or auto_port: true, not both.");
  }
  if (hasPort) {
    if (
      typeof args.port !== "number" ||
      !Number.isInteger(args.port) ||
      args.port < 1 ||
      args.port > 65535
    ) {
      throw new Error(`Invalid port: ${String(args.port)} (expected integer 1-65535).`);
    }
    return { mode: "fixed", port: args.port };
  }
  if (args.auto_port === true) {
    return { mode: "auto" };
  }
  return undefined;
}

async function handleShutdown(
  processManager: FijiProcessManager,
  hooks: MetaToolHooks,
): Promise<CallToolResult> {
  const result = await processManager.gracefulShutdown();
  if (result.status === "stopped" || result.status === "already_stopped") {
    await hooks.onAfterShutdown();
    const payload: Record<string, unknown> = {
      status: result.status,
      message: result.message,
      recommended_tools: ["fiji_app_restart"],
    };
    if (result.exitCode !== undefined && result.exitCode !== null) {
      payload.exit_code = result.exitCode;
    }
    return jsonToolResult(payload, false);
  }

  return jsonToolResult(
    {
      status: result.status,
      error: result.message,
    },
    true,
  );
}

async function handleHeadlessRun(
  args: Record<string, unknown>,
  processManager: FijiProcessManager,
): Promise<CallToolResult> {
  const scriptPath = typeof args.script_path === "string" ? args.script_path : undefined;
  const scriptArgs = typeof args.script_args === "string" ? args.script_args : undefined;
  const workingDirectory =
    typeof args.working_directory === "string" ? args.working_directory : undefined;
  const timeoutMs = typeof args.timeout_ms === "number" ? args.timeout_ms : undefined;

  let cliArgs: string[] | undefined;
  if (args.args !== undefined) {
    if (!Array.isArray(args.args) || !args.args.every((item) => typeof item === "string")) {
      return jsonToolResult({ error: "args must be an array of strings." }, true);
    }
    cliArgs = args.args;
  }

  const result = await processManager.runHeadless({
    scriptPath,
    scriptArgs,
    args: cliArgs,
    timeoutMs,
    workingDirectory,
  });

  const payload: Record<string, unknown> = {
    status: result.timedOut
      ? "timed_out"
      : result.exitCode === 0
        ? "success"
        : "failed",
    exit_code: result.exitCode,
    duration_ms: result.durationMs,
  };
  if (result.signal) payload.signal = result.signal;
  if (result.stdout.length > 0) payload.stdout = result.stdout;
  if (result.stderr.length > 0) payload.stderr = result.stderr;
  if (result.stdoutTruncated) payload.stdout_truncated = true;
  if (result.stderrTruncated) payload.stderr_truncated = true;

  return jsonToolResult(payload, result.timedOut || result.exitCode !== 0);
}

function jsonToolResult(payload: Record<string, unknown>, isError: boolean): CallToolResult {
  return {
    content: [
      {
        type: "text",
        text: JSON.stringify(payload),
      },
    ],
    ...(isError ? { isError: true } : {}),
  };
}
