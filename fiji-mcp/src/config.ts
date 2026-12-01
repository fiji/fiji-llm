import path from "node:path";
import { resolveDefaultDataDir } from "./platform.js";
import {
  type CliCommand,
  DEFAULT_DOWNLOAD_BASE_URL,
  DEFAULT_HOST,
  DEFAULT_PORT,
  DEFAULT_SHUTDOWN_TIMEOUT_MS,
  DEFAULT_STARTUP_TIMEOUT_MS,
  DEFAULT_UPDATE_SITE_NAME,
  DEFAULT_UPDATE_SITE_URL,
  type LauncherConfig,
  type PortSpec,
} from "./types.js";

const VALID_COMMANDS: ReadonlySet<string> = new Set([
  "serve",
  "setup",
  "status",
  "update",
  "headless",
]);

/**
 * Parses CLI arguments and environment variables into a validated LauncherConfig.
 */
export function parseConfig(
  argv: string[],
  env: NodeJS.ProcessEnv = process.env,
): LauncherConfig {
  let command: CliCommand = "serve";
  let index = 0;

  if (argv.length > 0 && !argv[0].startsWith("-") && VALID_COMMANDS.has(argv[0])) {
    command = argv[0] as CliCommand;
    index = 1;
  }

  let fijiDir = normalizeOptionalPath(env.FIJI_MCP_FIJI_DIR || env.FIJI_DIR);
  let preferExisting = parseEnvBoolean(env.FIJI_MCP_PREFER_EXISTING, false);
  let dataDir = normalizeOptionalPath(env.FIJI_MCP_DATA_DIR) ?? resolveDefaultDataDir();
  let portSpec: PortSpec = env.FIJI_MCP_PORT
    ? parsePortSpec(env.FIJI_MCP_PORT, "FIJI_MCP_PORT")
    : { mode: "fixed", port: DEFAULT_PORT };
  if (parseEnvBoolean(env.FIJI_MCP_AUTO_PORT, false)) {
    portSpec = { mode: "auto" };
  }
  let downloadBaseUrl = (env.FIJI_MCP_DOWNLOAD_URL || DEFAULT_DOWNLOAD_BASE_URL).replace(/\/+$/, "");
  let updateSiteName = env.FIJI_MCP_UPDATE_SITE_NAME || DEFAULT_UPDATE_SITE_NAME;
  let updateSiteUrl = env.FIJI_MCP_UPDATE_SITE_URL || DEFAULT_UPDATE_SITE_URL;
  let autoInstallPlugin = parseEnvBoolean(env.FIJI_MCP_AUTO_INSTALL_PLUGIN, false);
  let forceUpdate = command === "update";
  let startupTimeoutMs = env.FIJI_MCP_STARTUP_TIMEOUT_MS
    ? parsePositiveInt(env.FIJI_MCP_STARTUP_TIMEOUT_MS, "FIJI_MCP_STARTUP_TIMEOUT_MS")
    : DEFAULT_STARTUP_TIMEOUT_MS;
  let shutdownTimeoutMs = env.FIJI_MCP_SHUTDOWN_TIMEOUT_MS
    ? parsePositiveInt(env.FIJI_MCP_SHUTDOWN_TIMEOUT_MS, "FIJI_MCP_SHUTDOWN_TIMEOUT_MS")
    : DEFAULT_SHUTDOWN_TIMEOUT_MS;
  const fijiArgs: string[] = splitExtraArgs(env.FIJI_MCP_EXTRA_ARGS);
  const headlessArgs: string[] = [];

  while (index < argv.length) {
    const arg = argv[index];
    if (arg === "--") {
      const rest = argv.slice(index + 1);
      if (command === "headless") {
        headlessArgs.push(...rest);
      } else {
        fijiArgs.push(...rest);
      }
      break;
    }

    const [flag, inlineValue] = splitFlag(arg);
    const readValue = (): string => {
      if (inlineValue !== undefined) return inlineValue;
      const next = argv[++index];
      if (next === undefined) {
        throw new Error(`Missing value for option ${flag}`);
      }
      return next;
    };

    switch (flag) {
      case "--fiji-dir":
        fijiDir = normalizeOptionalPath(readValue());
        break;
      case "--prefer-existing":
        preferExisting = true;
        break;
      case "--data-dir":
        dataDir = path.resolve(readValue());
        break;
      case "--port":
        portSpec = parsePortSpec(readValue(), "--port");
        break;
      case "--auto-port":
        portSpec = { mode: "auto" };
        break;
      case "--download-url":
        downloadBaseUrl = readValue().replace(/\/+$/, "");
        break;
      case "--update-site-name":
        updateSiteName = readValue().trim();
        break;
      case "--update-site-url":
        updateSiteUrl = readValue().trim();
        break;
      case "--auto-install-plugin":
        autoInstallPlugin = true;
        break;
      case "--update":
        forceUpdate = true;
        break;
      case "--startup-timeout-ms":
        startupTimeoutMs = parsePositiveInt(readValue(), "--startup-timeout-ms");
        break;
      case "--shutdown-timeout-ms":
        shutdownTimeoutMs = parsePositiveInt(readValue(), "--shutdown-timeout-ms");
        break;
      case "--fiji-arg":
        fijiArgs.push(readValue());
        break;
      default:
        if (command === "headless") {
          headlessArgs.push(arg);
        } else {
          throw new Error(`Unknown option: ${arg}`);
        }
        break;
    }
    index++;
  }

  return {
    command,
    fijiDir,
    preferExisting,
    dataDir,
    host: DEFAULT_HOST,
    portSpec,
    downloadBaseUrl,
    updateSiteName,
    updateSiteUrl,
    autoInstallPlugin,
    forceUpdate,
    startupTimeoutMs,
    shutdownTimeoutMs,
    fijiArgs,
    headlessArgs,
  };
}

function splitFlag(arg: string): [string, string | undefined] {
  const eq = arg.indexOf("=");
  if (eq === -1) return [arg, undefined];
  return [arg.slice(0, eq), arg.slice(eq + 1)];
}

function normalizeOptionalPath(raw: string | undefined): string | undefined {
  if (!raw) return undefined;
  const trimmed = raw.trim();
  // MCPB leaves unresolved ${user_config.*} placeholders intact when empty.
  if (!trimmed || /^\$\{user_config\.[^}]+\}$/.test(trimmed)) return undefined;
  return path.resolve(trimmed);
}

function parsePortSpec(raw: string, label: string): PortSpec {
  const trimmed = raw.trim();
  if (!trimmed || /^\$\{user_config\.[^}]+\}$/.test(trimmed)) {
    return { mode: "fixed", port: DEFAULT_PORT };
  }
  if (trimmed.toLowerCase() === "auto") {
    return { mode: "auto" };
  }
  const parsed = Number.parseInt(trimmed, 10);
  if (!Number.isInteger(parsed) || String(parsed) !== trimmed || parsed < 1 || parsed > 65535) {
    throw new Error(
      `Invalid port for ${label}: ${raw} (expected integer 1-65535 or "auto")`,
    );
  }
  return { mode: "fixed", port: parsed };
}

function parsePositiveInt(raw: string, label: string): number {
  const trimmed = raw.trim();
  const parsed = Number.parseInt(trimmed, 10);
  if (!Number.isInteger(parsed) || String(parsed) !== trimmed || parsed <= 0) {
    throw new Error(`Invalid positive integer for ${label}: ${raw}`);
  }
  return parsed;
}

function parseEnvBoolean(raw: string | undefined, fallback: boolean): boolean {
  if (!raw || !raw.trim() || /^\$\{user_config\.[^}]+\}$/.test(raw.trim())) {
    return fallback;
  }
  const normalized = raw.trim().toLowerCase();
  if (normalized === "true" || normalized === "1" || normalized === "yes") return true;
  if (normalized === "false" || normalized === "0" || normalized === "no") return false;
  throw new Error(`Invalid boolean value: ${raw}`);
}

/**
 * Splits whitespace-delimited CLI arguments, respecting single and double quotes.
 */
export function splitExtraArgs(raw: string | undefined): string[] {
  if (!raw) return [];
  const trimmed = raw.trim();
  if (!trimmed || /^\$\{user_config\.[^}]+\}$/.test(trimmed)) return [];

  const result: string[] = [];
  let current = "";
  let quote: "'" | '"' | null = null;
  for (let i = 0; i < trimmed.length; i++) {
    const ch = trimmed[i];
    if (quote) {
      if (ch === quote) {
        quote = null;
      } else {
        current += ch;
      }
      continue;
    }
    if (ch === "'" || ch === '"') {
      quote = ch;
    } else if (/\s/.test(ch)) {
      if (current.length > 0) {
        result.push(current);
        current = "";
      }
    } else {
      current += ch;
    }
  }
  if (current.length > 0) {
    result.push(current);
  }
  return result;
}
