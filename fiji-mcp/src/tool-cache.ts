import fs from "node:fs";
import path from "node:path";
import type { Tool } from "@modelcontextprotocol/sdk/types.js";
import type { Logger } from "./types.js";

export const TOOL_CACHE_FILENAME = "tools-cache.json";

export interface CachedServerInfo {
  name: string;
  version: string;
}

export interface ToolListCacheEntry {
  schemaVersion: 1;
  fijiDir: string | null;
  pluginFingerprint: string | null;
  serverInfo?: CachedServerInfo;
  instructions?: string;
  tools: Tool[];
  updatedAt: string;
}

/**
 * Computes a lightweight fingerprint of installed fiji-llm JARs inside a Fiji
 * directory so rebuilding or updating the plugin invalidates cached tools.
 */
export function computePluginFingerprint(fijiDir: string | null | undefined): string | null {
  if (!fijiDir) return null;
  const entries: string[] = [];
  for (const subdir of ["jars", "plugins"]) {
    const dir = path.join(fijiDir, subdir);
    try {
      if (!fs.existsSync(dir)) continue;
      for (const name of fs.readdirSync(dir)) {
        if (/^fiji-llm.*\.jar$/i.test(name)) {
          const stat = fs.statSync(path.join(dir, name));
          entries.push(`${subdir}/${name}:${stat.size}:${Math.trunc(stat.mtimeMs)}`);
        }
      }
    } catch {
      return null;
    }
  }
  entries.sort();
  return entries.length > 0 ? entries.join("|") : null;
}

/**
 * Persists the last observed Fiji MCP tool list and server metadata on disk so
 * fiji-mcp can serve initialize and tools/list without launching Fiji on every
 * client restart.
 */
export class ToolListCache {
  readonly cachePath: string;
  private readonly logger?: Logger;

  constructor(dataDir: string, logger?: Logger) {
    this.cachePath = path.join(dataDir, TOOL_CACHE_FILENAME);
    this.logger = logger;
  }

  /**
   * Loads the cached tool snapshot if it exists, parses cleanly, and matches
   * the configured Fiji directory and fiji-llm JAR fingerprint.
   */
  load(expectedFijiDir?: string | null): ToolListCacheEntry | null {
    let raw: string;
    try {
      if (!fs.existsSync(this.cachePath)) return null;
      raw = fs.readFileSync(this.cachePath, "utf8");
    } catch {
      return null;
    }

    let parsed: unknown;
    try {
      parsed = JSON.parse(raw);
    } catch {
      return null;
    }

    if (!isValidCacheEntry(parsed)) {
      return null;
    }

    if (expectedFijiDir) {
      const normalizedExpected = path.resolve(expectedFijiDir);
      const normalizedCached = parsed.fijiDir ? path.resolve(parsed.fijiDir) : null;
      if (normalizedCached !== normalizedExpected) {
        return null;
      }
    }

    if (parsed.fijiDir && parsed.pluginFingerprint) {
      const currentFingerprint = computePluginFingerprint(parsed.fijiDir);
      if (currentFingerprint !== parsed.pluginFingerprint) {
        return null;
      }
    }

    return parsed;
  }

  /**
   * Writes the tool snapshot atomically via a temporary file in the same directory.
   */
  save(entry: Omit<ToolListCacheEntry, "schemaVersion" | "updatedAt">): void {
    if (entry.tools.length === 0) return;

    const fullEntry: ToolListCacheEntry = {
      schemaVersion: 1,
      fijiDir: entry.fijiDir,
      pluginFingerprint: entry.pluginFingerprint,
      ...(entry.serverInfo ? { serverInfo: entry.serverInfo } : {}),
      ...(entry.instructions ? { instructions: entry.instructions } : {}),
      tools: entry.tools,
      updatedAt: new Date().toISOString(),
    };

    const dir = path.dirname(this.cachePath);
    const tmpPath = `${this.cachePath}.${process.pid}.${Date.now()}.tmp`;
    try {
      fs.mkdirSync(dir, { recursive: true });
      fs.writeFileSync(tmpPath, JSON.stringify(fullEntry, null, 2) + "\n", "utf8");
      fs.renameSync(tmpPath, this.cachePath);
    } catch (error) {
      try {
        if (fs.existsSync(tmpPath)) fs.unlinkSync(tmpPath);
      } catch {
      }
      this.logger?.warn(`Failed to write Fiji tool cache: ${(error as Error).message}`);
    }
  }
}

function isValidCacheEntry(value: unknown): value is ToolListCacheEntry {
  if (!value || typeof value !== "object") return false;
  const obj = value as Record<string, unknown>;
  if (obj.schemaVersion !== 1) return false;
  if (obj.fijiDir !== null && typeof obj.fijiDir !== "string") return false;
  if (obj.pluginFingerprint !== null && typeof obj.pluginFingerprint !== "string") return false;
  if (!Array.isArray(obj.tools) || obj.tools.length === 0) return false;
  for (const tool of obj.tools) {
    if (!tool || typeof tool !== "object" || typeof (tool as Record<string, unknown>).name !== "string") {
      return false;
    }
  }
  if (obj.serverInfo !== undefined) {
    if (!obj.serverInfo || typeof obj.serverInfo !== "object") return false;
    const info = obj.serverInfo as Record<string, unknown>;
    if (typeof info.name !== "string" || typeof info.version !== "string") return false;
  }
  if (obj.instructions !== undefined && typeof obj.instructions !== "string") {
    return false;
  }
  return true;
}
