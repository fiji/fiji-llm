import crypto from "node:crypto";
import { type ChildProcess, spawn } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import {
  resolveWindowsConsoleJvmInvocation,
  spawnLauncher,
} from "./platform.js";
import { ensureFijiProvisioned, stderrLogger } from "./provisioner.js";
import {
  DEFAULT_HEADLESS_TIMEOUT_MS,
  type FijiHealth,
  type HeadlessRunRequest,
  type HeadlessRunResult,
  type LauncherConfig,
  type Logger,
  MAX_HEADLESS_TIMEOUT_MS,
  type PortSpec,
  type ProvisionedInstallation,
  type RuntimeOwnership,
} from "./types.js";

const HEALTH_PROBE_TIMEOUT_MS = 2_000;
const READY_POLL_INTERVAL_MS = 300;
const MAX_CAPTURE_BYTES = 128 * 1024;

export type HealthProbeResult =
  | { kind: "fiji"; health: FijiHealth }
  | { kind: "legacy_fiji" }
  | { kind: "not_running" }
  | { kind: "port_in_use"; status: number; detail: string };

export interface ShutdownResult {
  status: "stopped" | "already_stopped" | "refused" | "still_running" | "unsupported";
  message: string;
  exitCode?: number | null;
}

export interface ProcessManagerDeps {
  provisionFn?: (config: LauncherConfig, logger: Logger) => Promise<ProvisionedInstallation>;
  spawnFn?: typeof spawn;
  fetchFn?: typeof fetch;
  logger?: Logger;
}

/**
 * Manages discovery, launching, health probing, graceful File > Quit shutdown,
 * restart, and isolated headless execution of a local Fiji installation.
 */
export class FijiProcessManager {
  private readonly config: LauncherConfig;
  private readonly provisionFn: (
    config: LauncherConfig,
    logger: Logger,
  ) => Promise<ProvisionedInstallation>;
  private readonly spawnFn: typeof spawn;
  private readonly fetchFn: typeof fetch;
  private readonly logger: Logger;

  private installation: ProvisionedInstallation | null = null;
  private ownership: RuntimeOwnership = { kind: "stopped" };
  private targetPortSpec: PortSpec;
  private activePort: number | null;

  constructor(config: LauncherConfig, deps: ProcessManagerDeps = {}) {
    this.config = config;
    this.targetPortSpec = config.portSpec;
    this.activePort = config.portSpec.mode === "fixed" ? config.portSpec.port : null;
    this.provisionFn =
      deps.provisionFn ??
      ((cfg, log) => ensureFijiProvisioned(cfg, { logger: log, fetchFn: deps.fetchFn }));
    this.spawnFn = deps.spawnFn ?? spawn;
    this.fetchFn = deps.fetchFn ?? fetch;
    this.logger = deps.logger ?? stderrLogger;
  }

  getConfig(): LauncherConfig {
    return this.config;
  }

  getPortSpec(): PortSpec {
    return this.targetPortSpec;
  }

  getActivePort(): number | null {
    return this.activePort;
  }

  getBaseUrl(port?: number): string | null {
    const resolvedPort = port ?? this.activePort;
    return resolvedPort === null ? null : `http://${this.config.host}:${resolvedPort}`;
  }

  getMcpUrl(port?: number): string | null {
    const baseUrl = this.getBaseUrl(port);
    return baseUrl === null ? null : `${baseUrl}/mcp`;
  }

  getOwnership(): RuntimeOwnership {
    return this.ownership;
  }

  getInstallation(): ProvisionedInstallation | null {
    return this.installation;
  }

  /**
   * Probes the target loopback port to identify whether Fiji's MCP server
   * is running, an older Fiji MCP build without /health is running, nothing is
   * listening, or an unrelated service occupies the port.
   */
  async probeHealth(port?: number): Promise<HealthProbeResult> {
    const targetPort = port ?? this.activePort;
    if (targetPort === null) {
      return { kind: "not_running" };
    }
    const baseUrl = `http://${this.config.host}:${targetPort}`;
    try {
      const response = await this.fetchFn(`${baseUrl}/health`, {
        method: "GET",
        signal: AbortSignal.timeout(HEALTH_PROBE_TIMEOUT_MS),
      });

      if (response.ok) {
        try {
          const data = (await response.json()) as Partial<FijiHealth>;
          if (data && data.server === "fiji-mcp-server") {
            return {
              kind: "fiji",
              health: {
                server: data.server,
                version: typeof data.version === "string" ? data.version : "unknown",
                ready: Boolean(data.ready),
                port: typeof data.port === "number" ? data.port : targetPort,
                tools: typeof data.tools === "number" ? data.tools : 0,
                pid: typeof data.pid === "number" ? data.pid : undefined,
                managed: typeof data.managed === "boolean" ? data.managed : undefined,
              },
            };
          }
        } catch {
        }
        return {
          kind: "port_in_use",
          status: response.status,
          detail: "Non-Fiji HTTP service responded on /health",
        };
      }

      if (response.status === 404) {
        const mcpProbe = await this.fetchFn(`${baseUrl}/mcp`, {
          method: "GET",
          headers: { Accept: "application/json, text/event-stream" },
          signal: AbortSignal.timeout(HEALTH_PROBE_TIMEOUT_MS),
        });
        const serverHeader = mcpProbe.headers.get("server") ?? "";
        const contentType = mcpProbe.headers.get("content-type") ?? "";
        if (
          mcpProbe.status === 400 ||
          mcpProbe.status === 405 ||
          mcpProbe.status === 200 ||
          /jetty/i.test(serverHeader) ||
          /event-stream|json/i.test(contentType)
        ) {
          return { kind: "legacy_fiji" };
        }
      }

      return {
        kind: "port_in_use",
        status: response.status,
        detail: `HTTP ${response.status} from ${baseUrl}/health`,
      };
    } catch (error) {
      if (isConnectionRefusedOrTimeout(error)) {
        return { kind: "not_running" };
      }
      return { kind: "not_running" };
    }
  }

  /**
   * Probes live Fiji health and reconciles tracked runtime ownership with the
   * observed process state. Transitions stale attached or exited managed state
   * to stopped, and attaches when an external Fiji becomes ready on a fixed port.
   */
  async syncOwnership(): Promise<HealthProbeResult> {
    const probe = await this.probeHealth();

    if (this.ownership.kind === "attached") {
      if (probe.kind === "not_running") {
        this.ownership = { kind: "stopped" };
      } else if (probe.kind === "fiji") {
        this.ownership = { ...this.ownership, health: probe.health };
      }
    } else if (this.ownership.kind === "managed") {
      if (!isChildAlive(this.ownership.child) && probe.kind === "not_running") {
        this.ownership = { kind: "stopped" };
        if (this.targetPortSpec.mode === "auto") {
          this.activePort = null;
        }
      } else if (probe.kind === "fiji") {
        this.ownership = { ...this.ownership, health: probe.health };
      }
    } else if (this.ownership.kind === "stopped" && this.targetPortSpec.mode === "fixed") {
      const targetPort = this.targetPortSpec.port;
      if (probe.kind === "fiji" && probe.health.ready) {
        this.activePort = probe.health.port;
        this.ownership = {
          kind: "attached",
          port: probe.health.port,
          url: `http://${this.config.host}:${probe.health.port}/mcp`,
          health: probe.health,
        };
      } else if (probe.kind === "legacy_fiji") {
        this.activePort = targetPort;
        this.ownership = {
          kind: "attached",
          port: targetPort,
          url: `http://${this.config.host}:${targetPort}/mcp`,
          health: null,
        };
      }
    }

    return probe;
  }

  /**
   * Attaches to an already-running Fiji MCP server on a fixed target port, or
   * provisions and launches a managed Fiji instance when none is running (or
   * when automatic free-port selection is enabled).
   */
  async ensureRunning(): Promise<RuntimeOwnership> {
    if (this.ownership.kind === "managed" && isChildAlive(this.ownership.child)) {
      const probe = await this.probeHealth(this.ownership.port);
      if (probe.kind === "fiji" && probe.health.ready) {
        this.ownership = { ...this.ownership, health: probe.health };
        return this.ownership;
      }
    }

    if (this.targetPortSpec.mode === "fixed") {
      const targetPort = this.targetPortSpec.port;
      this.activePort = targetPort;
      const probe = await this.probeHealth(targetPort);
      if (probe.kind === "fiji" && probe.health.ready) {
        const mcpUrl = `http://${this.config.host}:${probe.health.port}/mcp`;
        this.logger.info(
          `Attached to existing Fiji MCP server at ${mcpUrl} (${probe.health.tools} tools)`,
        );
        this.ownership = {
          kind: "attached",
          port: probe.health.port,
          url: mcpUrl,
          health: probe.health,
        };
        return this.ownership;
      }
      if (probe.kind === "legacy_fiji") {
        const mcpUrl = `http://${this.config.host}:${targetPort}/mcp`;
        this.logger.info(`Attached to existing Fiji MCP server at ${mcpUrl}`);
        this.ownership = {
          kind: "attached",
          port: targetPort,
          url: mcpUrl,
          health: null,
        };
        return this.ownership;
      }
      if (probe.kind === "port_in_use") {
        throw new Error(
          `Port ${targetPort} on ${this.config.host} is already in use by another service (${probe.detail}). ` +
            `Choose a different port with --port <port>, --auto-port, or FIJI_MCP_PORT.`,
        );
      }
    }

    const install = await this.ensureInstallation();
    return this.launchManagedFiji(install, this.targetPortSpec);
  }

  async ensureInstallation(): Promise<ProvisionedInstallation> {
    if (!this.installation) {
      this.installation = await this.provisionFn(this.config, this.logger);
    }
    return this.installation;
  }

  /**
   * Requests graceful shutdown (File > Quit) when fiji-mcp launched the Fiji
   * process itself. Refuses to shut down externally started Fiji instances and
   * never force-kills Fiji if a save prompt keeps the app open.
   */
  async gracefulShutdown(): Promise<ShutdownResult> {
    await this.syncOwnership();

    if (this.ownership.kind === "stopped") {
      return { status: "already_stopped", message: "Fiji is not running." };
    }
    if (this.ownership.kind === "attached") {
      return {
        status: "refused",
        message:
          "Cannot shut down Fiji because fiji-mcp attached to an externally started Fiji instance.",
      };
    }

    const managed = this.ownership;
    if (!isChildAlive(managed.child)) {
      this.ownership = { kind: "stopped" };
      if (this.targetPortSpec.mode === "auto") {
        this.activePort = null;
      }
      return {
        status: "already_stopped",
        message: "Managed Fiji process had already exited.",
        exitCode: managed.child.exitCode,
      };
    }

    this.logger.info("Requesting graceful Fiji shutdown via File > Quit endpoint...");
    const exitPromise = waitForChildExit(managed.child, this.config.shutdownTimeoutMs);

    try {
      const response = await this.fetchFn(
        `http://${this.config.host}:${managed.port}/shutdown`,
        {
          method: "POST",
          headers: {
            Authorization: `Bearer ${managed.controlToken}`,
          },
          signal: AbortSignal.timeout(5_000),
        },
      );

      if (response.status === 404) {
        return {
          status: "unsupported",
          message:
            "Installed fiji-llm version does not expose the graceful /shutdown endpoint. " +
            "Update the Fiji AI Connect update site or close Fiji manually.",
        };
      }
      if (!response.ok) {
        const body = await response.text().catch(() => "");
        return {
          status: "still_running",
          message: `Fiji rejected graceful shutdown request (HTTP ${response.status}): ${body}`,
        };
      }
    } catch (error) {
      this.logger.warn(
        `Shutdown HTTP request interrupted (${(error as Error).message}); checking process state.`,
      );
    }

    const exited = await exitPromise;
    if (exited.exited) {
      this.ownership = { kind: "stopped" };
      if (this.targetPortSpec.mode === "auto") {
        this.activePort = null;
      }
      return {
        status: "stopped",
        message: "Fiji shut down gracefully.",
        exitCode: exited.exitCode,
      };
    }

    // Check if the health endpoint went away even if a launcher wrapper process lingered.
    const postProbe = await this.probeHealth(managed.port);
    if (postProbe.kind === "not_running") {
      this.ownership = { kind: "stopped" };
      if (this.targetPortSpec.mode === "auto") {
        this.activePort = null;
      }
      return {
        status: "stopped",
        message: "Fiji MCP server stopped cleanly.",
      };
    }

    return {
      status: "still_running",
      message:
        `Fiji did not exit within ${this.config.shutdownTimeoutMs}ms after File > Quit was requested. ` +
        `Check Fiji for an unsaved-changes confirmation dialog or active modal window.`,
    };
  }

  /**
   * Gracefully shuts down the managed Fiji instance (if running) and launches a
   * fresh managed Fiji process on the requested or configured port. Refuses
   * while attached to a running externally started Fiji instance.
   */
  async restart(portOverride?: PortSpec): Promise<RuntimeOwnership> {
    await this.syncOwnership();

    if (this.ownership.kind === "attached") {
      throw new Error(
        "Cannot restart Fiji because fiji-mcp attached to an externally started Fiji instance. " +
          "Restart Fiji manually or let fiji-mcp launch Fiji directly.",
      );
    }

    const nextPortSpec = portOverride ?? this.targetPortSpec;
    if (nextPortSpec.mode === "fixed") {
      const reusingCurrentManagedPort =
        this.ownership.kind === "managed" && this.ownership.port === nextPortSpec.port;
      if (!reusingCurrentManagedPort) {
        const targetProbe = await this.probeHealth(nextPortSpec.port);
        if (targetProbe.kind === "port_in_use") {
          throw new Error(
            `Port ${nextPortSpec.port} on ${this.config.host} is already in use by another service (${targetProbe.detail}). ` +
              `Choose a different port or set auto_port to true.`,
          );
        }
        if (targetProbe.kind === "fiji" || targetProbe.kind === "legacy_fiji") {
          throw new Error(
            `Port ${nextPortSpec.port} on ${this.config.host} is already in use by another Fiji MCP server. ` +
              `Choose a different port or set auto_port to true.`,
          );
        }
      }
    }

    if (this.ownership.kind === "managed") {
      const shutdown = await this.gracefulShutdown();
      if (shutdown.status !== "stopped" && shutdown.status !== "already_stopped") {
        throw new Error(`Restart aborted: ${shutdown.message}`);
      }
    }

    this.targetPortSpec = nextPortSpec;
    this.activePort = nextPortSpec.mode === "fixed" ? nextPortSpec.port : null;

    const install = await this.ensureInstallation();
    return this.launchManagedFiji(install, nextPortSpec);
  }

  /**
   * Runs Fiji headlessly in an isolated subprocess without disturbing the live
   * interactive Fiji GUI or MCP HTTP port.
   */
  async runHeadless(request: HeadlessRunRequest): Promise<HeadlessRunResult> {
    const install = await this.ensureInstallation();
    const args: string[] = ["--headless"];

    if (request.scriptPath) {
      args.push("--run", request.scriptPath);
      if (request.scriptArgs !== undefined && request.scriptArgs.length > 0) {
        args.push(request.scriptArgs);
      }
    }
    if (request.args && request.args.length > 0) {
      args.push(...request.args);
    }

    if (args.length === 1) {
      throw new Error(
        "Headless execution requires script_path or at least one entry in args.",
      );
    }

    const timeoutMs = request.timeoutMs ?? DEFAULT_HEADLESS_TIMEOUT_MS;
    if (!Number.isInteger(timeoutMs) || timeoutMs < 1 || timeoutMs > MAX_HEADLESS_TIMEOUT_MS) {
      throw new Error(
        `Invalid timeout_ms: ${timeoutMs} (expected integer 1-${MAX_HEADLESS_TIMEOUT_MS}).`,
      );
    }

    const cwd = request.workingDirectory
      ? path.resolve(request.workingDirectory)
      : install.fijiDir;
    if (!fs.existsSync(cwd)) {
      throw new Error(`Working directory does not exist: ${cwd}`);
    }

    const consoleJvm = resolveWindowsConsoleJvmInvocation(
      install.fijiDir,
      install.launcherPath,
      args,
    );

    const startTime = Date.now();
    return new Promise<HeadlessRunResult>((resolve, reject) => {
      const env = {
        ...process.env,
        FIJI_MCP_LAUNCH_ON_STARTUP: "false",
      };
      const child = consoleJvm
        ? this.spawnFn(consoleJvm.javaExe, [`@${consoleJvm.argfilePath}`], {
            cwd,
            stdio: ["ignore", "pipe", "pipe"],
            windowsHide: true,
            shell: false,
            env,
          })
        : spawnLauncher(
            install.launcherPath,
            args,
            {
              cwd,
              stdio: ["ignore", "pipe", "pipe"],
              windowsHide: true,
              env,
            },
            this.spawnFn,
          );

      const stdoutChunks: Buffer[] = [];
      const stderrChunks: Buffer[] = [];
      let stdoutBytes = 0;
      let stderrBytes = 0;
      let stdoutTruncated = false;
      let stderrTruncated = false;
      let timedOut = false;
      let settled = false;

      const timer = setTimeout(() => {
        timedOut = true;
        child.kill("SIGTERM");
      }, timeoutMs);

      child.stdout?.on("data", (chunk: Buffer) => {
        const remaining = MAX_CAPTURE_BYTES - stdoutBytes;
        if (remaining > 0) {
          stdoutChunks.push(chunk.subarray(0, remaining));
          stdoutBytes += Math.min(chunk.length, remaining);
        }
        if (chunk.length > remaining) {
          stdoutTruncated = true;
        }
      });

      child.stderr?.on("data", (chunk: Buffer) => {
        const remaining = MAX_CAPTURE_BYTES - stderrBytes;
        if (remaining > 0) {
          stderrChunks.push(chunk.subarray(0, remaining));
          stderrBytes += Math.min(chunk.length, remaining);
        }
        if (chunk.length > remaining) {
          stderrTruncated = true;
        }
      });

      child.on("error", (err) => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        consoleJvm?.cleanup();
        reject(err);
      });

      child.on("close", (code, signal) => {
        if (settled) return;
        settled = true;
        clearTimeout(timer);
        consoleJvm?.cleanup();
        resolve({
          exitCode: code,
          signal,
          timedOut,
          durationMs: Date.now() - startTime,
          stdout: Buffer.concat(stdoutChunks).toString("utf8"),
          stderr: Buffer.concat(stderrChunks).toString("utf8"),
          stdoutTruncated,
          stderrTruncated,
          command: [install.launcherPath, ...args],
        });
      });
    });
  }

  private async launchManagedFiji(
    install: ProvisionedInstallation,
    portSpec: PortSpec,
  ): Promise<RuntimeOwnership> {
    const controlToken = crypto.randomBytes(32).toString("hex");
    const logsDir = path.join(this.config.dataDir, "logs");
    fs.mkdirSync(logsDir, { recursive: true });
    const logPath = path.join(logsDir, `fiji-${Date.now()}.log`);
    const logFd = fs.openSync(logPath, "a");
    const portFilePath =
      portSpec.mode === "auto"
        ? path.join(
            logsDir,
            `port-${process.pid}-${Date.now()}-${crypto.randomBytes(4).toString("hex")}.txt`,
          )
        : null;

    const portLabel = portSpec.mode === "fixed" ? String(portSpec.port) : "auto";
    this.logger.info(
      `Launching Fiji from ${install.launcherPath} (MCP port ${portLabel}, log: ${logPath})`,
    );

    const launchEnv: NodeJS.ProcessEnv = {
      ...process.env,
      FIJI_MCP_LAUNCH_ON_STARTUP: "true",
      FIJI_MCP_PORT: portSpec.mode === "fixed" ? String(portSpec.port) : "0",
      FIJI_MCP_CONTROL_TOKEN: controlToken,
    };
    if (portFilePath) {
      launchEnv.FIJI_MCP_PORT_FILE = portFilePath;
    }

    const child = spawnLauncher(
      install.launcherPath,
      this.config.fijiArgs,
      {
        cwd: install.fijiDir,
        stdio: ["ignore", logFd, logFd],
        env: launchEnv,
      },
      this.spawnFn,
    );
    fs.closeSync(logFd);

    const cleanupPortFile = () => {
      if (!portFilePath) return;
      try {
        fs.rmSync(portFilePath, { force: true });
      } catch {
      }
    };

    const startupState: {
      earlyExit: { code: number | null; signal: NodeJS.Signals | null } | null;
      spawnError: Error | null;
    } = {
      earlyExit: null,
      spawnError: null,
    };
    child.once("exit", (code, signal) => {
      startupState.earlyExit = { code, signal };
      cleanupPortFile();
      if (this.ownership.kind === "managed" && this.ownership.child === child) {
        this.ownership = { kind: "stopped" };
        if (this.targetPortSpec.mode === "auto") {
          this.activePort = null;
        }
      }
    });
    child.once("error", (err) => {
      startupState.spawnError = err;
      cleanupPortFile();
    });

    const deadline = Date.now() + this.config.startupTimeoutMs;
    while (Date.now() < deadline) {
      if (startupState.spawnError) {
        cleanupPortFile();
        throw new Error(
          `Failed to spawn Fiji (${install.launcherPath}): ${startupState.spawnError.message}`,
        );
      }

      const candidatePort =
        portSpec.mode === "fixed"
          ? portSpec.port
          : discoverBoundPort(portFilePath, logPath);

      if (candidatePort !== null) {
        const probe = await this.probeHealth(candidatePort);
        if (probe.kind === "fiji" && probe.health.ready) {
          const boundPort = probe.health.port || candidatePort;
          const mcpUrl = `http://${this.config.host}:${boundPort}/mcp`;
          this.activePort = boundPort;
          this.ownership = {
            kind: "managed",
            port: boundPort,
            url: mcpUrl,
            fijiDir: install.fijiDir,
            launcherPath: install.launcherPath,
            child,
            controlToken,
            health: probe.health,
            logPath,
          };
          this.logger.info(
            `Fiji MCP server ready at ${mcpUrl} (${probe.health.tools} tools, pid ${probe.health.pid ?? child.pid})`,
          );
          return this.ownership;
        }
        if (probe.kind === "legacy_fiji") {
          const mcpUrl = `http://${this.config.host}:${candidatePort}/mcp`;
          this.activePort = candidatePort;
          this.ownership = {
            kind: "managed",
            port: candidatePort,
            url: mcpUrl,
            fijiDir: install.fijiDir,
            launcherPath: install.launcherPath,
            child,
            controlToken,
            health: {
              server: "fiji-mcp-server",
              version: "unknown",
              ready: true,
              port: candidatePort,
              tools: 0,
              pid: child.pid,
              managed: false,
            },
            logPath,
          };
          this.logger.info(`Fiji MCP server ready at ${mcpUrl} (legacy endpoint)`);
          return this.ownership;
        }
      }

      if (startupState.earlyExit) {
        cleanupPortFile();
        const logTail = readLogTail(logPath);
        throw new Error(
          `Fiji exited before MCP server became ready (code=${startupState.earlyExit.code}, signal=${startupState.earlyExit.signal}).` +
            (logTail ? `\nRecent Fiji log (${logPath}):\n${logTail}` : ""),
        );
      }

      await sleep(READY_POLL_INTERVAL_MS);
    }

    cleanupPortFile();
    const logTail = readLogTail(logPath);
    const waitingTarget =
      portSpec.mode === "fixed"
        ? `http://${this.config.host}:${portSpec.port}/mcp`
        : "an auto-assigned port";
    throw new Error(
      `Timed out after ${this.config.startupTimeoutMs}ms waiting for Fiji MCP server at ${waitingTarget}.` +
        (logTail ? `\nRecent Fiji log (${logPath}):\n${logTail}` : ""),
    );
  }
}

function discoverBoundPort(portFilePath: string | null, logPath: string): number | null {
  if (portFilePath) {
    try {
      const raw = fs.readFileSync(portFilePath, "utf8").trim();
      const parsed = parseBoundPort(raw);
      if (parsed !== null) return parsed;
    } catch {
    }
  }

  try {
    const logContent = fs.readFileSync(logPath, "utf8");
    const matches = [
      ...logContent.matchAll(
        /Fiji MCP server listening on http:\/\/(?:127\.0\.0\.1|localhost):(\d+)\/mcp/g,
      ),
    ];
    if (matches.length > 0) {
      return parseBoundPort(matches[matches.length - 1][1]);
    }
  } catch {
  }
  return null;
}

function parseBoundPort(raw: string): number | null {
  if (!/^\d+$/.test(raw)) return null;
  const parsed = Number.parseInt(raw, 10);
  return Number.isInteger(parsed) && parsed >= 1 && parsed <= 65535 ? parsed : null;
}

function isChildAlive(child: ChildProcess): boolean {
  return child.exitCode === null && child.signalCode === null;
}

function waitForChildExit(
  child: ChildProcess,
  timeoutMs: number,
): Promise<{ exited: boolean; exitCode: number | null }> {
  if (!isChildAlive(child)) {
    return Promise.resolve({ exited: true, exitCode: child.exitCode });
  }
  return new Promise((resolve) => {
    let settled = false;
    const onExit = (code: number | null) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      resolve({ exited: true, exitCode: code });
    };
    const timer = setTimeout(() => {
      if (settled) return;
      settled = true;
      child.off("exit", onExit);
      resolve({ exited: false, exitCode: null });
    }, timeoutMs);
    child.once("exit", onExit);
  });
}

function isConnectionRefusedOrTimeout(error: unknown): boolean {
  if (!(error instanceof Error)) return false;
  const cause = (error as Error & { cause?: { code?: string } }).cause;
  return (
    error.name === "TimeoutError" ||
    error.name === "AbortError" ||
    cause?.code === "ECONNREFUSED" ||
    cause?.code === "ECONNRESET" ||
    cause?.code === "UND_ERR_CONNECT_TIMEOUT"
  );
}

function readLogTail(logPath: string, maxChars = 2000): string {
  try {
    const content = fs.readFileSync(logPath, "utf8").trim();
    if (content.length <= maxChars) return content;
    return content.slice(content.length - maxChars);
  } catch {
    return "";
  }
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}
