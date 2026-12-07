import { spawn } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import zlib from "node:zlib";
import yauzl from "yauzl";
import { withFileLock } from "./lock.js";
import {
  type DiscoverOptions,
  type FijiPlatformSpec,
  discoverExistingFijiInstallations,
  findFijiLauncher,
  hasFijiLlmInstalled,
  inspectFijiInstallation,
  isWritableDirectory,
  resolvePlatformSpec,
  resolveWindowsConsoleJvmInvocation,
  spawnLauncher,
} from "./platform.js";
import {
  type ExistingFijiCandidate,
  type LauncherConfig,
  type Logger,
  PROVISION_MARKER_FILENAME,
  type ProvisionMarker,
  type ProvisionedInstallation,
} from "./types.js";

const UPDATER_TIMEOUT_MS = 10 * 60_000;

export interface ProvisionOptions {
  platformSpec?: FijiPlatformSpec;
  logger?: Logger;
  fetchFn?: typeof fetch;
  discoverFn?: (
    spec: FijiPlatformSpec,
    options: DiscoverOptions,
  ) => ExistingFijiCandidate[];
}

/**
 * Ensures a usable Fiji installation with the Fiji AI Connect update site exists.
 * Honors an explicit fijiDir first, optional existing-installation discovery
 * second, and managed Fiji-latest provisioning last. Never mutates an existing
 * user installation unless autoInstallPlugin or forceUpdate is explicitly set.
 */
export async function ensureFijiProvisioned(
  config: LauncherConfig,
  options: ProvisionOptions = {},
): Promise<ProvisionedInstallation> {
  const logger = options.logger ?? stderrLogger;
  const spec = options.platformSpec ?? resolvePlatformSpec();
  const fetchFn = options.fetchFn ?? fetch;
  const discoverFn = options.discoverFn ?? discoverExistingFijiInstallations;

  if (config.fijiDir) {
    return resolveExplicitFijiInstallation(config, spec, logger);
  }

  if (config.preferExisting) {
    const discovered = await tryUseDiscoveredFiji(config, spec, discoverFn, logger);
    if (discovered) {
      return discovered;
    }
  }

  fs.mkdirSync(config.dataDir, { recursive: true });
  const lockPath = path.join(config.dataDir, "provision.lock");

  return withFileLock(lockPath, async () => {
    const managedDir = resolveExistingManagedDir(config.dataDir, spec) ??
      path.join(config.dataDir, "Fiji");
    const existingMarker = readProvisionMarker(managedDir);
    const existingLauncher = fs.existsSync(managedDir)
      ? findFijiLauncher(managedDir, spec)
      : null;

    if (
      existingMarker &&
      existingLauncher &&
      existingMarker.updateSiteUrl === config.updateSiteUrl &&
      hasFijiLlmInstalled(managedDir)
    ) {
      if (!config.forceUpdate) {
        logger.info(`Reusing provisioned Fiji installation at ${managedDir}`);
        return {
          kind: "managed_reused",
          fijiDir: managedDir,
          launcherPath: existingLauncher,
          marker: existingMarker,
        };
      }

      logger.info(`Updating provisioned Fiji installation at ${managedDir}`);
      await syncUpdateSite(existingLauncher, managedDir, config, logger);
      if (!hasFijiLlmInstalled(managedDir)) {
        throw new Error(
          `Fiji updater finished, but no fiji-llm JAR was found in ${managedDir}.`,
        );
      }
      const updatedMarker: ProvisionMarker = {
        ...existingMarker,
        updatedAt: new Date().toISOString(),
      };
      writeProvisionMarker(managedDir, updatedMarker);
      return {
        kind: "managed_reused",
        fijiDir: managedDir,
        launcherPath: existingLauncher,
        marker: updatedMarker,
      };
    }

    const archiveUrl = `${config.downloadBaseUrl}/${spec.archiveFilename}`;
    const checksumUrl = `${archiveUrl}.sha256`;
    const cacheDir = path.join(config.dataDir, "cache");
    fs.mkdirSync(cacheDir, { recursive: true });
    const cachedArchivePath = path.join(cacheDir, spec.archiveFilename);

    const expectedSha256 = await fetchOptionalSha256(checksumUrl, fetchFn, logger);
    const actualSha256 = await ensureArchiveDownloaded(
      archiveUrl,
      cachedArchivePath,
      expectedSha256,
      fetchFn,
      logger,
    );

    const stagingRoot = path.join(
      config.dataDir,
      `staging-${process.pid}-${Date.now()}`,
    );
    fs.mkdirSync(stagingRoot, { recursive: true });

    try {
      logger.info(`Extracting ${spec.archiveFilename} to staging directory...`);
      await extractZipSecurely(cachedArchivePath, stagingRoot);

      const stagedFijiDir = locateExtractedFijiDir(stagingRoot, spec);
      if (!stagedFijiDir) {
        throw new Error(
          `Extracted archive ${spec.archiveFilename} did not contain a recognizable Fiji launcher.`,
        );
      }

      const launcherInStaging = findFijiLauncher(stagedFijiDir, spec);
      if (!launcherInStaging) {
        throw new Error(
          `Could not locate Fiji launcher inside extracted directory ${stagedFijiDir}.`,
        );
      }

      if (fs.existsSync(managedDir)) {
        fs.rmSync(managedDir, { recursive: true, force: true });
      }
      moveDirectory(stagedFijiDir, managedDir);
    } finally {
      fs.rmSync(stagingRoot, { recursive: true, force: true });
    }

    const launcherPath = findFijiLauncher(managedDir, spec);
    if (!launcherPath) {
      throw new Error(`Fiji launcher missing after installation at ${managedDir}.`);
    }

    logger.info(
      `Enabling update site "${config.updateSiteName}" (${config.updateSiteUrl}) and syncing files...`,
    );
    await syncUpdateSite(launcherPath, managedDir, config, logger);

    if (!hasFijiLlmInstalled(managedDir)) {
      throw new Error(
        `Update site "${config.updateSiteName}" (${config.updateSiteUrl}) synced, ` +
          `but no fiji-llm-*.jar was found in ${managedDir}/jars or ${managedDir}/plugins.`,
      );
    }

    const now = new Date().toISOString();
    const marker: ProvisionMarker = {
      schemaVersion: 1,
      platformShort: spec.shortName,
      archiveFilename: spec.archiveFilename,
      archiveSha256: actualSha256,
      updateSiteName: config.updateSiteName,
      updateSiteUrl: config.updateSiteUrl,
      provisionedAt: now,
      updatedAt: now,
    };
    writeProvisionMarker(managedDir, marker);
    logger.info(`Provisioned Fiji with ${config.updateSiteName} at ${managedDir}`);

    return {
      kind: "managed_provisioned",
      fijiDir: managedDir,
      launcherPath,
      marker,
    };
  });
}

function resolveExistingManagedDir(
  dataDir: string,
  spec: FijiPlatformSpec,
): string | null {
  for (const name of ["Fiji", "Fiji.app"]) {
    const candidate = path.join(dataDir, name);
    if (readProvisionMarker(candidate) && findFijiLauncher(candidate, spec)) {
      return candidate;
    }
  }
  return null;
}

async function resolveExplicitFijiInstallation(
  config: LauncherConfig,
  spec: FijiPlatformSpec,
  logger: Logger,
): Promise<ProvisionedInstallation> {
  const configuredPath = config.fijiDir!;
  if (!fs.existsSync(configuredPath)) {
    throw new Error(
      `Configured Fiji path does not exist: ${configuredPath}. ` +
        `Set --fiji-dir to a valid Fiji folder (or macOS Fiji.app bundle) or omit it to let fiji-mcp provision a managed copy.`,
    );
  }

  const candidate = inspectFijiInstallation(configuredPath, spec, "explicit");
  if (!candidate) {
    throw new Error(
      `No Fiji launcher executable found at ${configuredPath}. ` +
        `Checked: ${spec.launcherCandidates.join(", ")}.`,
    );
  }

  if (!candidate.compatible) {
    throw new Error(
      `Configured Fiji installation at ${candidate.fijiDir} is incompatible: ${candidate.reason} ` +
        `Omit --fiji-dir to let fiji-mcp provision a managed Fiji-latest copy.`,
    );
  }

  let hasPlugin = candidate.hasFijiLlm;
  if (!hasPlugin && !config.autoInstallPlugin) {
    throw new Error(
      `fiji-llm is not installed in ${candidate.fijiDir}. ` +
        `Enable the "${config.updateSiteName}" update site (${config.updateSiteUrl}) in Fiji ` +
        `or pass --auto-install-plugin (FIJI_MCP_AUTO_INSTALL_PLUGIN=true) to install it automatically.`,
    );
  }

  if ((!hasPlugin && config.autoInstallPlugin) || config.forceUpdate) {
    if (!isWritableDirectory(candidate.fijiDir)) {
      throw new Error(
        `Cannot update Fiji installation at ${candidate.fijiDir} because the directory is not writable. ` +
          `Install "${config.updateSiteName}" manually, move Fiji to a writable folder, or omit --fiji-dir for a managed copy.`,
      );
    }
    logger.info(
      `Updating user-configured Fiji at ${candidate.fijiDir} with "${config.updateSiteName}"...`,
    );
    await syncUpdateSite(candidate.launcherPath, candidate.fijiDir, config, logger);
    hasPlugin = hasFijiLlmInstalled(candidate.fijiDir);
    if (!hasPlugin) {
      throw new Error(
        `Fiji updater completed for ${candidate.fijiDir}, but fiji-llm-*.jar is still missing.`,
      );
    }
  }

  return {
    kind: "user_existing",
    source: "explicit",
    fijiDir: candidate.fijiDir,
    launcherPath: candidate.launcherPath,
    hasFijiLlm: hasPlugin,
  };
}

async function tryUseDiscoveredFiji(
  config: LauncherConfig,
  spec: FijiPlatformSpec,
  discoverFn: (spec: FijiPlatformSpec, options: DiscoverOptions) => ExistingFijiCandidate[],
  logger: Logger,
): Promise<ProvisionedInstallation | null> {
  const candidates = discoverFn(spec, { excludeDirs: [config.dataDir] });
  if (candidates.length === 0) {
    logger.info("No existing local Fiji installation found; falling back to managed Fiji.");
    return null;
  }

  const ready = candidates.find((c) => c.compatible && c.hasFijiLlm);
  if (ready) {
    if (config.forceUpdate) {
      if (isWritableDirectory(ready.fijiDir)) {
        logger.info(`Updating discovered Fiji installation at ${ready.fijiDir}...`);
        await syncUpdateSite(ready.launcherPath, ready.fijiDir, config, logger);
      } else {
        logger.warn(
          `Skipping updater for discovered Fiji at ${ready.fijiDir} because the directory is not writable.`,
        );
      }
    }
    logger.info(`Using existing local Fiji installation at ${ready.fijiDir}`);
    return {
      kind: "user_existing",
      source: "discovered",
      fijiDir: ready.fijiDir,
      launcherPath: ready.launcherPath,
      hasFijiLlm: true,
    };
  }

  const compatibleWithoutPlugin = candidates.filter((c) => c.compatible && !c.hasFijiLlm);
  if (compatibleWithoutPlugin.length > 0) {
    if (config.autoInstallPlugin) {
      const writable = compatibleWithoutPlugin.find((c) => isWritableDirectory(c.fijiDir));
      if (writable) {
        logger.info(
          `Installing "${config.updateSiteName}" into discovered Fiji at ${writable.fijiDir}...`,
        );
        await syncUpdateSite(writable.launcherPath, writable.fijiDir, config, logger);
        if (hasFijiLlmInstalled(writable.fijiDir)) {
          return {
            kind: "user_existing",
            source: "discovered",
            fijiDir: writable.fijiDir,
            launcherPath: writable.launcherPath,
            hasFijiLlm: true,
          };
        }
        logger.warn(
          `Fiji updater ran for ${writable.fijiDir} but fiji-llm-*.jar was not installed; falling back to managed Fiji.`,
        );
        return null;
      }
      logger.warn(
        `Discovered Fiji at ${compatibleWithoutPlugin[0].fijiDir} is not writable for --auto-install-plugin; falling back to managed Fiji.`,
      );
      return null;
    }

    logger.info(
      `Found existing Fiji at ${compatibleWithoutPlugin[0].fijiDir} without fiji-llm; ` +
        `pass --auto-install-plugin to install Fiji AI Connect there, or falling back to managed Fiji.`,
    );
    return null;
  }

  const incompatible = candidates[0];
  logger.info(
    `Skipped existing Fiji at ${incompatible.fijiDir} (${incompatible.reason}); falling back to managed Fiji.`,
  );
  return null;
}

async function ensureArchiveDownloaded(
  archiveUrl: string,
  targetPath: string,
  expectedSha256: string | null,
  fetchFn: typeof fetch,
  logger: Logger,
): Promise<string> {
  if (fs.existsSync(targetPath)) {
    const existingHash = await computeFileSha256(targetPath);
    if (!expectedSha256 || existingHash === expectedSha256) {
      logger.info(`Using cached Fiji archive at ${targetPath}`);
      return existingHash;
    }
    logger.warn(
      `Cached archive checksum mismatch at ${targetPath}; downloading fresh copy.`,
    );
  }

  const partPath = `${targetPath}.${process.pid}.part`;
  logger.info(`Downloading ${archiveUrl}...`);

  const response = await fetchFn(archiveUrl, { redirect: "follow" });
  if (!response.ok || !response.body) {
    throw new Error(
      `Failed to download Fiji archive from ${archiveUrl} (HTTP ${response.status} ${response.statusText})`,
    );
  }

  const totalBytes = Number.parseInt(response.headers.get("content-length") ?? "0", 10);
  const hash = crypto.createHash("sha256");
  let downloadedBytes = 0;
  let lastLoggedPercent = -1;

  const outStream = fs.createWriteStream(partPath);
  try {
    const nodeStream = Readable.fromWeb(
      response.body as unknown as import("node:stream/web").ReadableStream,
    );
    nodeStream.on("data", (chunk: Buffer) => {
      hash.update(chunk);
      downloadedBytes += chunk.length;
      if (totalBytes > 0) {
        const percent = Math.floor((downloadedBytes / totalBytes) * 100);
        const bucket = Math.floor(percent / 10) * 10;
        if (bucket > lastLoggedPercent && bucket > 0) {
          lastLoggedPercent = bucket;
          logger.info(
            `Download progress: ${bucket}% (${formatMegabytes(downloadedBytes)} / ${formatMegabytes(totalBytes)})`,
          );
        }
      }
    });
    await pipeline(nodeStream, outStream);
  } catch (error) {
    fs.rmSync(partPath, { force: true });
    throw error;
  }

  const actualSha256 = hash.digest("hex");
  if (expectedSha256 && actualSha256 !== expectedSha256) {
    fs.rmSync(partPath, { force: true });
    throw new Error(
      `SHA-256 verification failed for ${archiveUrl}: expected ${expectedSha256}, got ${actualSha256}`,
    );
  }

  fs.renameSync(partPath, targetPath);
  logger.info(`Downloaded and verified ${path.basename(targetPath)} (${formatMegabytes(downloadedBytes)})`);
  return actualSha256;
}

async function fetchOptionalSha256(
  checksumUrl: string,
  fetchFn: typeof fetch,
  logger: Logger,
): Promise<string | null> {
  try {
    const response = await fetchFn(checksumUrl, { redirect: "follow" });
    if (!response.ok) {
      logger.warn(`Checksum file unavailable at ${checksumUrl} (HTTP ${response.status}); proceeding without remote hash.`);
      return null;
    }
    const text = (await response.text()).trim();
    const match = text.match(/^([0-9a-fA-F]{64})\b/);
    if (!match) {
      logger.warn(`Could not parse SHA-256 checksum from ${checksumUrl}`);
      return null;
    }
    return match[1].toLowerCase();
  } catch (error) {
    logger.warn(`Could not fetch checksum from ${checksumUrl}: ${(error as Error).message}`);
    return null;
  }
}

async function computeFileSha256(filePath: string): Promise<string> {
  const hash = crypto.createHash("sha256");
  const stream = fs.createReadStream(filePath);
  for await (const chunk of stream) {
    hash.update(chunk as Buffer);
  }
  return hash.digest("hex");
}

/**
 * Extracts a ZIP archive entry-by-entry using constant memory, rejecting
 * path traversal entries and preserving POSIX executable bits and symlinks.
 */
export async function extractZipSecurely(
  zipPath: string,
  destDir: string,
): Promise<void> {
  const resolvedDest = path.resolve(destDir);
  fs.mkdirSync(resolvedDest, { recursive: true });

  await new Promise<void>((resolve, reject) => {
    yauzl.open(zipPath, { lazyEntries: true }, (openErr, zipfile) => {
      if (openErr || !zipfile) {
        reject(openErr ?? new Error(`Failed to open zip archive: ${zipPath}`));
        return;
      }

      const fail = (err: Error) => {
        try {
          zipfile.close();
        } catch {
        }
        reject(err);
      };

      zipfile.on("error", fail);
      zipfile.on("end", () => resolve());

      zipfile.on("entry", (entry: yauzl.Entry) => {
        const entryName = entry.fileName.replace(/\\/g, "/");
        if (entryName.startsWith("/") || /^[a-zA-Z]:/.test(entryName)) {
          fail(new Error(`Unsafe absolute zip entry path: ${entry.fileName}`));
          return;
        }
        const targetPath = path.resolve(resolvedDest, entryName);
        if (
          targetPath !== resolvedDest &&
          !targetPath.startsWith(resolvedDest + path.sep)
        ) {
          fail(new Error(`Unsafe zip entry escapes target directory: ${entry.fileName}`));
          return;
        }

        if (entryName.endsWith("/")) {
          fs.mkdirSync(targetPath, { recursive: true });
          zipfile.readEntry();
          return;
        }

        fs.mkdirSync(path.dirname(targetPath), { recursive: true });
        const unixMode = (entry.externalFileAttributes >>> 16) & 0xffff;
        const isSymlink = (unixMode & 0o170000) === 0o120000;

        zipfile.openReadStream(entry, (streamErr, readStream) => {
          if (streamErr || !readStream) {
            fail(streamErr ?? new Error(`Failed to read zip entry: ${entry.fileName}`));
            return;
          }

          if (isSymlink && process.platform !== "win32") {
            const chunks: Buffer[] = [];
            readStream.on("data", (chunk: Buffer) => chunks.push(chunk));
            readStream.on("error", fail);
            readStream.on("end", () => {
              try {
                const linkTarget = Buffer.concat(chunks).toString("utf8").trim();
                const resolvedLink = path.resolve(path.dirname(targetPath), linkTarget);
                if (
                  resolvedLink !== resolvedDest &&
                  !resolvedLink.startsWith(resolvedDest + path.sep)
                ) {
                  fail(
                    new Error(
                      `Unsafe symlink target in zip entry ${entry.fileName}: ${linkTarget}`,
                    ),
                  );
                  return;
                }
                fs.rmSync(targetPath, { force: true });
                fs.symlinkSync(linkTarget, targetPath);
                zipfile.readEntry();
              } catch (err) {
                fail(err as Error);
              }
            });
            return;
          }

          const writeStream = fs.createWriteStream(targetPath);
          pipeline(readStream, writeStream)
            .then(() => {
              const permBits = unixMode & 0o777;
              if (process.platform !== "win32" && permBits !== 0) {
                fs.chmodSync(targetPath, permBits);
              }
              zipfile.readEntry();
            })
            .catch((err) => fail(err as Error));
        });
      });

      zipfile.readEntry();
    });
  });
}

function locateExtractedFijiDir(
  stagingRoot: string,
  spec: FijiPlatformSpec,
): string | null {
  if (findFijiLauncher(stagingRoot, spec)) {
    return stagingRoot;
  }
  for (const name of ["Fiji", "Fiji.app"]) {
    const candidate = path.join(stagingRoot, name);
    if (fs.existsSync(candidate) && findFijiLauncher(candidate, spec)) {
      return candidate;
    }
  }
  for (const entry of fs.readdirSync(stagingRoot, { withFileTypes: true })) {
    if (!entry.isDirectory()) continue;
    const candidate = path.join(stagingRoot, entry.name);
    if (findFijiLauncher(candidate, spec)) {
      return candidate;
    }
  }
  return null;
}

interface ExistingUpdateSite {
  name: string;
  url: string;
  active: boolean;
}

async function syncUpdateSite(
  launcherPath: string,
  fijiDir: string,
  config: LauncherConfig,
  logger: Logger,
): Promise<void> {
  await ensureUpdateSiteEnabled(launcherPath, fijiDir, config, logger);

  const updateResult = await runUpdaterCommand(
    launcherPath,
    fijiDir,
    ["--update", "update"],
    logger,
  );
  if (updateResult.exitCode !== 0) {
    const combined = `${updateResult.stdout}\n${updateResult.stderr}`;
    throw new Error(
      `Fiji updater failed (exit ${updateResult.exitCode}):\n${tailText(combined)}`,
    );
  }

  // Fiji's updater stages downloaded files under Fiji.app/update/ until the
  // next Jaunch launch applies them via its apply-update directive.
  if (fs.existsSync(path.join(fijiDir, "update"))) {
    logger.info("Applying staged Fiji updates...");
    const applyResult = await runUpdaterCommand(
      launcherPath,
      fijiDir,
      ["--version"],
      logger,
      { useConsoleJvm: false },
    );
    if (applyResult.exitCode !== 0) {
      const combined = `${applyResult.stdout}\n${applyResult.stderr}`;
      throw new Error(
        `Failed to apply staged Fiji updates (exit ${applyResult.exitCode}):\n${tailText(combined)}`,
      );
    }
  }
}

async function ensureUpdateSiteEnabled(
  launcherPath: string,
  fijiDir: string,
  config: LauncherConfig,
  logger: Logger,
): Promise<void> {
  const existing = findUpdateSiteByUrl(fijiDir, config.updateSiteUrl, logger);
  if (existing?.active) {
    logger.info(
      `Update site "${existing.name}" (${existing.url}) is already active; skipping registration.`,
    );
    return;
  }

  if (existing) {
    logger.info(
      `Re-enabling disabled update site "${existing.name}" (${config.updateSiteUrl})...`,
    );
    const editResult = await runUpdaterCommand(
      launcherPath,
      fijiDir,
      ["--update", "edit-update-site", existing.name, config.updateSiteUrl],
      logger,
    );
    if (editResult.exitCode !== 0) {
      throw new Error(
        `Failed to re-enable update site "${existing.name}" (exit ${editResult.exitCode}):\n${tailText(editResult.stdout + "\n" + editResult.stderr)}`,
      );
    }
    return;
  }

  const addResult = await runUpdaterCommand(
    launcherPath,
    fijiDir,
    ["--update", "add-update-site", config.updateSiteName, config.updateSiteUrl],
    logger,
  );
  if (addResult.exitCode === 0) return;

  const combined = `${addResult.stdout}\n${addResult.stderr}`;
  if (/already (?:exists|added)/i.test(combined)) {
    const editResult = await runUpdaterCommand(
      launcherPath,
      fijiDir,
      ["--update", "edit-update-site", config.updateSiteName, config.updateSiteUrl],
      logger,
    );
    if (editResult.exitCode !== 0) {
      throw new Error(
        `Failed to configure update site "${config.updateSiteName}" (exit ${editResult.exitCode}):\n${tailText(editResult.stdout + "\n" + editResult.stderr)}`,
      );
    }
    return;
  }

  throw new Error(
    `Failed to add update site "${config.updateSiteName}" (exit ${addResult.exitCode}):\n${tailText(combined)}`,
  );
}

/**
 * Finds an update site in Fiji's local db.xml.gz matching targetUrl after URL
 * normalization, preferring an active <update-site> over <disabled-update-site>.
 */
function findUpdateSiteByUrl(
  fijiDir: string,
  targetUrl: string,
  logger: Logger,
): ExistingUpdateSite | null {
  const dbPath = path.join(fijiDir, "db.xml.gz");
  if (!fs.existsSync(dbPath)) return null;

  let xml: string;
  try {
    xml = zlib.gunzipSync(fs.readFileSync(dbPath)).toString("utf8");
  } catch (error) {
    logger.warn(
      `Could not read ${dbPath} (${(error as Error).message}); falling back to Fiji updater registration.`,
    );
    return null;
  }

  const normalizedTarget = normalizeUpdateSiteUrl(targetUrl);
  const withoutComments = xml.replace(/<!--[\s\S]*?-->/g, "");
  let disabledMatch: ExistingUpdateSite | null = null;

  for (const match of withoutComments.matchAll(/<(disabled-)?update-site(?=[\s/>])([^>]*)>/g)) {
    const active = match[1] === undefined;
    const attrs = parseXmlAttributes(match[2]);
    const name = attrs.name?.trim();
    const url = attrs.url?.trim();
    if (!name || !url) continue;
    if (normalizeUpdateSiteUrl(url) !== normalizedTarget) continue;

    if (active) {
      return { name, url, active: true };
    }
    if (!disabledMatch) {
      disabledMatch = { name, url, active: false };
    }
  }

  return disabledMatch;
}

function parseXmlAttributes(rawAttrs: string): Record<string, string> {
  const attrs: Record<string, string> = {};
  for (const match of rawAttrs.matchAll(/([A-Za-z_][\w:.-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')/g)) {
    attrs[match[1]] = decodeXmlEntities(match[2] ?? match[3] ?? "");
  }
  return attrs;
}

function decodeXmlEntities(value: string): string {
  return value.replace(/&(amp|lt|gt|quot|apos|#\d+|#x[0-9a-fA-F]+);/g, (entity, body: string) => {
    switch (body) {
      case "amp":
        return "&";
      case "lt":
        return "<";
      case "gt":
        return ">";
      case "quot":
        return '"';
      case "apos":
        return "'";
      default: {
        const codePoint = body.startsWith("#x")
          ? Number.parseInt(body.slice(2), 16)
          : Number.parseInt(body.slice(1), 10);
        return Number.isInteger(codePoint) && codePoint >= 0 && codePoint <= 0x10ffff
          ? String.fromCodePoint(codePoint)
          : entity;
      }
    }
  });
}

function normalizeUpdateSiteUrl(rawUrl: string): string {
  const trimmed = rawUrl.trim();
  try {
    const parsed = new URL(trimmed);
    const pathname = parsed.pathname.replace(/\/+$/, "");
    return `${parsed.protocol}//${parsed.host}${pathname}${parsed.search}`;
  } catch {
    return trimmed.replace(/\/+$/, "");
  }
}

async function runUpdaterCommand(
  launcherPath: string,
  fijiDir: string,
  updaterArgs: string[],
  logger: Logger,
  options: { useConsoleJvm?: boolean } = {},
): Promise<{ exitCode: number | null; stdout: string; stderr: string }> {
  logger.info(`Running Fiji updater: ${path.basename(launcherPath)} ${updaterArgs.join(" ")}`);

  const useConsoleJvm = options.useConsoleJvm ?? true;
  const consoleJvm = useConsoleJvm
    ? resolveWindowsConsoleJvmInvocation(fijiDir, launcherPath, updaterArgs)
    : null;
  const env = {
    ...process.env,
    FIJI_MCP_LAUNCH_ON_STARTUP: "false",
  };

  return new Promise((resolve, reject) => {
    const child = consoleJvm
      ? spawn(consoleJvm.javaExe, [`@${consoleJvm.argfilePath}`], {
          cwd: fijiDir,
          stdio: ["ignore", "pipe", "pipe"],
          windowsHide: true,
          shell: false,
          env,
        })
      : spawnLauncher(launcherPath, updaterArgs, {
          cwd: fijiDir,
          stdio: ["ignore", "pipe", "pipe"],
          windowsHide: true,
          env,
        });

    let stdout = "";
    let stderr = "";
    let settled = false;

    const timer = setTimeout(() => {
      if (settled) return;
      settled = true;
      child.kill("SIGTERM");
      consoleJvm?.cleanup();
      reject(
        new Error(
          `Fiji updater timed out after ${UPDATER_TIMEOUT_MS}ms running: ${updaterArgs.join(" ")}`,
        ),
      );
    }, UPDATER_TIMEOUT_MS);

    child.stdout?.on("data", (chunk: Buffer) => {
      stdout = appendBounded(stdout, chunk.toString("utf8"), 256_000);
    });
    child.stderr?.on("data", (chunk: Buffer) => {
      stderr = appendBounded(stderr, chunk.toString("utf8"), 256_000);
    });
    child.on("error", (err) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      consoleJvm?.cleanup();
      reject(err);
    });
    child.on("close", (code) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      consoleJvm?.cleanup();
      resolve({ exitCode: code, stdout, stderr });
    });
  });
}

export function readProvisionMarker(fijiDir: string): ProvisionMarker | null {
  const markerPath = path.join(fijiDir, PROVISION_MARKER_FILENAME);
  if (!fs.existsSync(markerPath)) return null;
  try {
    const parsed = JSON.parse(fs.readFileSync(markerPath, "utf8")) as Partial<ProvisionMarker>;
    if (
      parsed.schemaVersion === 1 &&
      typeof parsed.platformShort === "string" &&
      typeof parsed.archiveFilename === "string" &&
      typeof parsed.updateSiteUrl === "string"
    ) {
      return parsed as ProvisionMarker;
    }
    return null;
  } catch {
    return null;
  }
}

function writeProvisionMarker(fijiDir: string, marker: ProvisionMarker): void {
  const markerPath = path.join(fijiDir, PROVISION_MARKER_FILENAME);
  const tmpPath = `${markerPath}.${process.pid}.tmp`;
  fs.writeFileSync(tmpPath, JSON.stringify(marker, null, 2) + "\n", "utf8");
  fs.renameSync(tmpPath, markerPath);
}

function moveDirectory(source: string, target: string): void {
  try {
    fs.renameSync(source, target);
  } catch (error) {
    if ((error as NodeJS.ErrnoException).code !== "EXDEV") {
      throw error;
    }
    fs.cpSync(source, target, { recursive: true, verbatimSymlinks: true });
    fs.rmSync(source, { recursive: true, force: true });
  }
}

function formatMegabytes(bytes: number): string {
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function appendBounded(existing: string, next: string, maxChars: number): string {
  const combined = existing + next;
  if (combined.length <= maxChars) return combined;
  return combined.slice(combined.length - maxChars);
}

function tailText(text: string, maxChars = 2000): string {
  const trimmed = text.trim();
  if (trimmed.length <= maxChars) return trimmed;
  return trimmed.slice(trimmed.length - maxChars);
}

export const stderrLogger: Logger = {
  info: (message) => process.stderr.write(`[fiji-mcp] ${message}\n`),
  warn: (message) => process.stderr.write(`[fiji-mcp] WARN: ${message}\n`),
  error: (message) => process.stderr.write(`[fiji-mcp] ERROR: ${message}\n`),
};
