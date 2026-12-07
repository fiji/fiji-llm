import type { ChildProcess } from "node:child_process";

export const DEFAULT_HOST = "127.0.0.1";
export const DEFAULT_PORT = 9090;
export const DEFAULT_DOWNLOAD_BASE_URL = "https://downloads.imagej.net/fiji/latest";
export const DEFAULT_UPDATE_SITE_NAME = "Fiji-chat";
export const DEFAULT_UPDATE_SITE_URL = "https://sites.imagej.net/Fiji-chat/";
export const DEFAULT_STARTUP_TIMEOUT_MS = 120_000;
export const DEFAULT_SHUTDOWN_TIMEOUT_MS = 15_000;
export const DEFAULT_HEADLESS_TIMEOUT_MS = 120_000;
export const MAX_HEADLESS_TIMEOUT_MS = 600_000;
export const PROVISION_MARKER_FILENAME = ".fiji-mcp-provisioned.json";

export type CliCommand = "serve" | "setup" | "status" | "update" | "headless";

export type PortSpec =
  | { mode: "fixed"; port: number }
  | { mode: "auto" };

export interface LauncherConfig {
  command: CliCommand;
  /** Optional user-supplied existing Fiji installation path (directory or launcher). */
  fijiDir?: string;
  /** Try to discover and wrap an existing compatible local Fiji before downloading. */
  preferExisting: boolean;
  /** Managed directory for downloaded Fiji, cache, logs, and locks. */
  dataDir: string;
  host: string;
  portSpec: PortSpec;
  downloadBaseUrl: string;
  updateSiteName: string;
  updateSiteUrl: string;
  /** Allow installing the Fiji AI Connect update site into an existing local Fiji. */
  autoInstallPlugin: boolean;
  /** Run the Fiji updater even when a managed Fiji already exists. */
  forceUpdate: boolean;
  startupTimeoutMs: number;
  shutdownTimeoutMs: number;
  /** Extra CLI arguments passed when launching Fiji. */
  fijiArgs: string[];
  /** Arguments forwarded to Fiji in `fiji-mcp headless -- ...` mode. */
  headlessArgs: string[];
}

export interface ExistingFijiCandidate {
  fijiDir: string;
  launcherPath: string;
  hasFijiLlm: boolean;
  isJaunch: boolean;
  javaMajorVersion: number | null;
  compatible: boolean;
  reason?: string;
  source: "explicit" | "path" | "standard_dir";
}

export interface ProvisionMarker {
  schemaVersion: 1;
  platformShort: string;
  archiveFilename: string;
  archiveSha256: string;
  updateSiteName: string;
  updateSiteUrl: string;
  provisionedAt: string;
  updatedAt: string;
}

export type ProvisionedInstallation =
  | {
      kind: "user_existing";
      source: "explicit" | "discovered";
      fijiDir: string;
      launcherPath: string;
      hasFijiLlm: boolean;
    }
  | {
      kind: "managed_reused";
      fijiDir: string;
      launcherPath: string;
      marker: ProvisionMarker;
    }
  | {
      kind: "managed_provisioned";
      fijiDir: string;
      launcherPath: string;
      marker: ProvisionMarker;
    };

export interface FijiHealth {
  server: string;
  version: string;
  ready: boolean;
  port: number;
  tools: number;
  pid?: number;
  managed?: boolean;
}

export type RuntimeOwnership =
  | { kind: "stopped" }
  | {
      kind: "attached";
      port: number;
      url: string;
      health: FijiHealth | null;
    }
  | {
      kind: "managed";
      port: number;
      url: string;
      fijiDir: string;
      launcherPath: string;
      child: ChildProcess;
      controlToken: string;
      health: FijiHealth;
      logPath: string;
    };

export interface HeadlessRunRequest {
  scriptPath?: string;
  scriptArgs?: string;
  args?: string[];
  timeoutMs?: number;
  workingDirectory?: string;
}

export interface HeadlessRunResult {
  exitCode: number | null;
  signal: NodeJS.Signals | null;
  timedOut: boolean;
  durationMs: number;
  stdout: string;
  stderr: string;
  stdoutTruncated: boolean;
  stderrTruncated: boolean;
  command: string[];
}

export interface Logger {
  info(message: string): void;
  warn(message: string): void;
  error(message: string): void;
}
