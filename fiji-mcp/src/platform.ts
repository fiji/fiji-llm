import { type ChildProcess, type SpawnOptions, spawn, spawnSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import type { ExistingFijiCandidate } from "./types.js";

const MIN_JAVA_MAJOR_VERSION = 17;

export interface FijiPlatformSpec {
  /** Short name used by Fiji downloads and fiji-updater (e.g. win64, macos-arm64). */
  shortName: string;
  /** Long name used by Jaunch native launchers (e.g. windows-x64, macos-arm64). */
  longName: string;
  /** Archive name hosted under https://downloads.imagej.net/fiji/latest/. */
  archiveFilename: string;
  /** Ordered candidate launcher paths relative to Fiji root directory. */
  launcherCandidates: string[];
}

const PLATFORM_SPECS: Record<string, FijiPlatformSpec> = {
  "win32:x64": {
    shortName: "win64",
    longName: "windows-x64",
    archiveFilename: "fiji-latest-win64-jdk.zip",
    launcherCandidates: [
      "fiji-windows-x64-console.exe",
      "fiji-windows-x64.exe",
      "fiji-windows-x64-gui.exe",
      "Fiji-windows-x64.exe",
      "ImageJ-win64.exe",
      "fiji.exe",
      "fiji.bat",
    ],
  },
  "win32:arm64": {
    shortName: "win-arm64",
    longName: "windows-arm64",
    archiveFilename: "fiji-latest-win-arm64-jdk.zip",
    launcherCandidates: [
      "fiji-windows-arm64-console.exe",
      "fiji-windows-arm64.exe",
      "fiji-windows-arm64-gui.exe",
      "Fiji-windows-arm64.exe",
      "fiji-windows-x64.exe",
      "ImageJ-win64.exe",
      "fiji.exe",
      "fiji.bat",
    ],
  },
  "darwin:arm64": {
    shortName: "macos-arm64",
    longName: "macos-arm64",
    archiveFilename: "fiji-latest-macos-arm64-jdk.zip",
    launcherCandidates: [
      "Fiji.app/Contents/MacOS/fiji-macos-arm64",
      "Fiji.app/Contents/MacOS/fiji-macos",
      "Contents/MacOS/fiji-macos-arm64",
      "Contents/MacOS/fiji-macos",
      "fiji-macos-arm64",
      "Contents/MacOS/ImageJ-macosx",
      "fiji",
    ],
  },
  "darwin:x64": {
    shortName: "macos64",
    longName: "macos-x64",
    archiveFilename: "fiji-latest-macos64-jdk.zip",
    launcherCandidates: [
      "Fiji.app/Contents/MacOS/fiji-macos-x64",
      "Fiji.app/Contents/MacOS/fiji-macos",
      "Contents/MacOS/fiji-macos-x64",
      "Contents/MacOS/fiji-macos",
      "fiji-macos-x64",
      "Contents/MacOS/ImageJ-macosx",
      "fiji",
    ],
  },
  "linux:x64": {
    shortName: "linux64",
    longName: "linux-x64",
    archiveFilename: "fiji-latest-linux64-jdk.zip",
    launcherCandidates: [
      "fiji-linux-x64",
      "ImageJ-linux64",
      "fiji",
    ],
  },
  "linux:arm64": {
    shortName: "linux-arm64",
    longName: "linux-arm64",
    archiveFilename: "fiji-latest-linux-arm64-jdk.zip",
    launcherCandidates: [
      "fiji-linux-arm64",
      "ImageJ-linux64",
      "fiji",
    ],
  },
};

/**
 * Resolves the Fiji download archive and launcher naming for a Node platform/arch pair.
 */
export function resolvePlatformSpec(
  platform: NodeJS.Platform = process.platform,
  arch: string = process.arch,
): FijiPlatformSpec {
  const key = `${platform}:${arch}`;
  const spec = PLATFORM_SPECS[key];
  if (!spec) {
    throw new Error(
      `Unsupported platform/architecture combination: ${platform}/${arch}. ` +
        `Supported targets: ${Object.keys(PLATFORM_SPECS).join(", ")}.`,
    );
  }
  return spec;
}

/**
 * Returns the default OS-standard data directory for managed Fiji installations and logs.
 */
export function resolveDefaultDataDir(
  platform: NodeJS.Platform = process.platform,
  env: NodeJS.ProcessEnv = process.env,
  homeDir: string = os.homedir(),
): string {
  if (platform === "win32") {
    const base = env.LOCALAPPDATA || path.join(homeDir, "AppData", "Local");
    return path.join(base, "fiji-mcp");
  }
  if (platform === "darwin") {
    return path.join(homeDir, "Library", "Application Support", "fiji-mcp");
  }
  const xdg = env.XDG_DATA_HOME || path.join(homeDir, ".local", "share");
  return path.join(xdg, "fiji-mcp");
}

/**
 * Locates the platform Fiji launcher executable inside an installation directory.
 */
export function findFijiLauncher(
  fijiDir: string,
  spec: FijiPlatformSpec = resolvePlatformSpec(),
): string | null {
  for (const relativeCandidate of spec.launcherCandidates) {
    const candidate = path.join(fijiDir, relativeCandidate);
    if (isExistingFile(candidate)) {
      return candidate;
    }
  }
  return null;
}

/**
 * Checks whether a Fiji installation contains the fiji-llm plugin JAR.
 */
export function hasFijiLlmInstalled(fijiDir: string): boolean {
  for (const subdir of ["jars", "plugins"]) {
    const dir = path.join(fijiDir, subdir);
    if (!fs.existsSync(dir)) continue;
    try {
      const entries = fs.readdirSync(dir);
      if (entries.some((name) => /^fiji-llm-.*\.jar$/i.test(name))) {
        return true;
      }
    } catch {
    }
  }
  return false;
}

/**
 * Normalizes a user-supplied or discovered path into a Fiji root directory.
 * Accepts a Fiji root directory, a macOS inner Fiji.app bundle whose parent
 * holds jars/ and config/jaunch/, a launcher executable file, or a parent
 * directory containing Fiji/ or Fiji.app/.
 */
export function normalizeFijiRoot(
  inputPath: string,
  spec: FijiPlatformSpec = resolvePlatformSpec(),
): string | null {
  if (!fs.existsSync(inputPath)) return null;

  let resolved = path.resolve(inputPath);
  try {
    resolved = fs.realpathSync(resolved);
  } catch {
  }

  let stat: fs.Stats;
  try {
    stat = fs.statSync(resolved);
  } catch {
    return null;
  }

  if (stat.isFile()) {
    const fileDir = path.dirname(resolved);
    if (
      path.basename(fileDir).toLowerCase() === "macos" &&
      path.basename(path.dirname(fileDir)).toLowerCase() === "contents"
    ) {
      const appBundleDir = path.dirname(path.dirname(fileDir));
      return normalizeMacAppBundle(appBundleDir, spec);
    }
    if (findFijiLauncher(fileDir, spec)) {
      return fileDir;
    }
    return null;
  }

  if (!stat.isDirectory()) return null;

  if (resolved.toLowerCase().endsWith(".app")) {
    return normalizeMacAppBundle(resolved, spec);
  }

  if (findFijiLauncher(resolved, spec)) {
    return resolved;
  }

  for (const childName of ["Fiji", "Fiji.app"]) {
    const childDir = path.join(resolved, childName);
    if (isExistingDirectory(childDir) && findFijiLauncher(childDir, spec)) {
      return childDir;
    }
  }

  return null;
}

function normalizeMacAppBundle(
  appBundleDir: string,
  spec: FijiPlatformSpec,
): string | null {
  const parentDir = path.dirname(appBundleDir);
  if (
    hasFijiAppMarkers(parentDir) &&
    findFijiLauncher(parentDir, spec)
  ) {
    return parentDir;
  }
  if (findFijiLauncher(appBundleDir, spec)) {
    return appBundleDir;
  }
  return null;
}

function hasFijiAppMarkers(dir: string): boolean {
  return (
    isExistingFile(path.join(dir, "config", "jaunch", "fiji.toml")) ||
    isExistingDirectory(path.join(dir, "jars")) ||
    isExistingFile(path.join(dir, "db.xml.gz"))
  );
}

/**
 * Inspects a path and returns compatibility metadata if it points to a Fiji installation.
 */
export function inspectFijiInstallation(
  candidatePath: string,
  spec: FijiPlatformSpec = resolvePlatformSpec(),
  source: ExistingFijiCandidate["source"] = "explicit",
): ExistingFijiCandidate | null {
  const fijiDir = normalizeFijiRoot(candidatePath, spec);
  if (!fijiDir) return null;

  const launcherPath = findFijiLauncher(fijiDir, spec);
  if (!launcherPath) return null;

  const hasFijiLlm = hasFijiLlmInstalled(fijiDir);
  const isJaunch = isExistingFile(path.join(fijiDir, "config", "jaunch", "fiji.toml"));
  const javaMajorVersion = detectBundledJavaMajorVersion(fijiDir, spec);

  if (javaMajorVersion !== null && javaMajorVersion < MIN_JAVA_MAJOR_VERSION) {
    return {
      fijiDir,
      launcherPath,
      hasFijiLlm,
      isJaunch,
      javaMajorVersion,
      compatible: false,
      reason: `Bundled Java ${javaMajorVersion} is incompatible with Fiji AI Connect (requires Fiji-latest with Java ${MIN_JAVA_MAJOR_VERSION}+).`,
      source,
    };
  }

  if (!isJaunch && !hasFijiLlm) {
    return {
      fijiDir,
      launcherPath,
      hasFijiLlm,
      isJaunch,
      javaMajorVersion,
      compatible: false,
      reason: `Fiji installation does not use the Jaunch launcher (Fiji-latest with Java ${MIN_JAVA_MAJOR_VERSION}+ is required for Fiji AI Connect).`,
      source,
    };
  }

  return {
    fijiDir,
    launcherPath,
    hasFijiLlm,
    isJaunch,
    javaMajorVersion,
    compatible: true,
    source,
  };
}

/**
 * Infers the major Java version from bundled JDK directory names under java/.
 */
export function detectBundledJavaMajorVersion(
  fijiDir: string,
  spec: FijiPlatformSpec = resolvePlatformSpec(),
): number | null {
  const searchDirs = [
    path.join(fijiDir, "java", spec.shortName),
    path.join(fijiDir, "java"),
  ];
  const detected: number[] = [];

  for (const dir of searchDirs) {
    if (!isExistingDirectory(dir)) continue;
    let entries: string[];
    try {
      entries = fs.readdirSync(dir);
    } catch {
      continue;
    }
    for (const entry of entries) {
      const version = parseJavaMajorFromName(entry);
      if (version !== null) detected.push(version);
    }
    if (detected.length > 0) break;
  }

  if (detected.length === 0) return null;
  return Math.max(...detected);
}

function parseJavaMajorFromName(dirName: string): number | null {
  const legacyMatch = dirName.match(/(?:jdk|jre)1\.(\d+)/i);
  if (legacyMatch) {
    return Number.parseInt(legacyMatch[1], 10);
  }
  const modernMatch = dirName.match(/(?:jdk|jre|zulu|temurin|corretto|openjdk|graalvm)[^0-9]*(\d{1,2})(?:\D|$)/i);
  if (modernMatch) {
    return Number.parseInt(modernMatch[1], 10);
  }
  return null;
}

export interface DiscoverOptions {
  platform?: NodeJS.Platform;
  env?: NodeJS.ProcessEnv;
  homeDir?: string;
  extraSearchDirs?: string[];
  excludeDirs?: string[];
}

/**
 * Searches standard OS installation locations and PATH for existing local Fiji
 * installations, excluding the managed dataDir.
 */
export function discoverExistingFijiInstallations(
  spec: FijiPlatformSpec = resolvePlatformSpec(),
  options: DiscoverOptions = {},
): ExistingFijiCandidate[] {
  const platform = options.platform ?? process.platform;
  const env = options.env ?? process.env;
  const homeDir = options.homeDir ?? os.homedir();
  const excludedRoots = (options.excludeDirs ?? []).map((d) => canonicalizePath(d));

  const seen = new Set<string>();
  const results: ExistingFijiCandidate[] = [];

  const consider = (rawPath: string, source: ExistingFijiCandidate["source"]) => {
    const candidate = inspectFijiInstallation(rawPath, spec, source);
    if (!candidate) return;
    const key = canonicalizePath(candidate.fijiDir);
    if (seen.has(key)) return;
    if (excludedRoots.some((ex) => key === ex || key.startsWith(ex + path.sep))) {
      return;
    }
    seen.add(key);
    results.push(candidate);
  };

  for (const dir of options.extraSearchDirs ?? []) {
    consider(dir, "standard_dir");
  }

  for (const pathHit of findFijiOnPath(platform, env, spec)) {
    consider(pathHit, "path");
  }

  for (const standardDir of standardFijiInstallPaths(platform, env, homeDir)) {
    consider(standardDir, "standard_dir");
  }

  results.sort((a, b) => {
    const score = (c: ExistingFijiCandidate) =>
      (c.compatible ? 4 : 0) + (c.hasFijiLlm ? 2 : 0) + (c.isJaunch ? 1 : 0);
    return score(b) - score(a);
  });

  return results;
}

function standardFijiInstallPaths(
  platform: NodeJS.Platform,
  env: NodeJS.ProcessEnv,
  homeDir: string,
): string[] {
  if (platform === "darwin") {
    return [
      "/Applications/Fiji",
      "/Applications/Fiji.app",
      path.join(homeDir, "Applications", "Fiji"),
      path.join(homeDir, "Applications", "Fiji.app"),
      path.join(homeDir, "Fiji"),
      path.join(homeDir, "Fiji.app"),
      path.join(homeDir, "Desktop", "Fiji"),
      path.join(homeDir, "Desktop", "Fiji.app"),
    ];
  }
  if (platform === "win32") {
    const paths: string[] = [];
    if (env.LOCALAPPDATA) {
      paths.push(path.join(env.LOCALAPPDATA, "Fiji"), path.join(env.LOCALAPPDATA, "Fiji.app"));
    }
    paths.push(
      path.join(homeDir, "Fiji"),
      path.join(homeDir, "Fiji.app"),
      path.join(homeDir, "Desktop", "Fiji"),
      path.join(homeDir, "Desktop", "Fiji.app"),
      "C:\\Fiji",
      "C:\\Fiji.app",
    );
    if (env.ProgramFiles) {
      paths.push(path.join(env.ProgramFiles, "Fiji"), path.join(env.ProgramFiles, "Fiji.app"));
    }
    return paths;
  }
  const xdgData = env.XDG_DATA_HOME || path.join(homeDir, ".local", "share");
  return [
    path.join(homeDir, "Fiji"),
    path.join(homeDir, "Fiji.app"),
    path.join(xdgData, "Fiji"),
    path.join(xdgData, "Fiji.app"),
    "/opt/Fiji",
    "/opt/Fiji.app",
    "/usr/local/Fiji",
    "/usr/local/Fiji.app",
  ];
}

function findFijiOnPath(
  platform: NodeJS.Platform,
  env: NodeJS.ProcessEnv,
  spec: FijiPlatformSpec,
): string[] {
  const pathEnv = env.PATH || env.Path;
  if (!pathEnv) return [];

  const executableNames = new Set<string>(
    spec.launcherCandidates.map((c) => path.basename(c)),
  );
  if (platform === "win32") {
    executableNames.add("fiji.bat");
  } else {
    executableNames.add("fiji");
  }

  const hits: string[] = [];
  for (const dir of pathEnv.split(path.delimiter)) {
    if (!dir) continue;
    for (const exe of executableNames) {
      const candidate = path.join(dir, exe);
      if (isExistingFile(candidate)) {
        hits.push(candidate);
      }
    }
  }
  return hits;
}

/**
 * Checks whether the current process can create files inside a Fiji directory.
 */
export function isWritableDirectory(dirPath: string): boolean {
  try {
    fs.accessSync(dirPath, fs.constants.W_OK);
    const probeFile = path.join(dirPath, `.fiji-mcp-write-probe-${process.pid}-${Date.now()}`);
    fs.writeFileSync(probeFile, "", "utf8");
    fs.rmSync(probeFile, { force: true });
    return true;
  } catch {
    return false;
  }
}

function canonicalizePath(targetPath: string): string {
  let resolved = path.resolve(targetPath);
  try {
    resolved = fs.realpathSync(resolved);
  } catch {
  }
  return process.platform === "win32" ? resolved.toLowerCase() : resolved;
}

function isExistingFile(filePath: string): boolean {
  try {
    return fs.statSync(filePath).isFile();
  } catch {
    return false;
  }
}

function isExistingDirectory(dirPath: string): boolean {
  try {
    return fs.statSync(dirPath).isDirectory();
  } catch {
    return false;
  }
}

/**
 * Spawns a Fiji launcher executable. On Windows, Node 20+ rejects direct
 * spawn() of .bat/.cmd scripts without cmd.exe, so batch launchers are invoked
 * through cmd.exe while native executables run directly without a shell.
 */
export function spawnLauncher(
  launcherPath: string,
  args: string[],
  options: SpawnOptions,
  spawnFn: typeof spawn = spawn,
): ChildProcess {
  if (process.platform === "win32" && /\.(bat|cmd)$/i.test(launcherPath)) {
    const comspec = process.env.ComSpec || "cmd.exe";
    return spawnFn(comspec, ["/d", "/c", launcherPath, ...args], {
      ...options,
      shell: false,
    });
  }
  const effectiveArgs = isWindowsJaunchGuiLauncher(launcherPath)
    ? ["--jaunch-skip-console-check", ...args]
    : args;
  return spawnFn(launcherPath, effectiveArgs, { ...options, shell: false });
}

export function isWindowsJaunchGuiLauncher(launcherPath: string): boolean {
  return (
    process.platform === "win32" &&
    /^fiji-windows-.*\.exe$/i.test(path.basename(launcherPath)) &&
    !/-console\.exe$/i.test(path.basename(launcherPath))
  );
}

export interface ConsoleJvmInvocation {
  javaExe: string;
  argfilePath: string;
  cleanup: () => void;
}

/**
 * On Windows, fiji-windows-*.exe is a GUI-subsystem binary that does not write
 * stdout/stderr to redirected pipes. When Jaunch's configurator binary is
 * available, ask Jaunch for the exact JVM plan and invoke the sibling console
 * java.exe via a temporary @argfile so headless runs capture stdout/stderr.
 */
export function resolveWindowsConsoleJvmInvocation(
  fijiDir: string,
  launcherPath: string,
  fijiArgs: string[],
): ConsoleJvmInvocation | null {
  if (!isWindowsJaunchGuiLauncher(launcherPath)) {
    return null;
  }

  const jaunchDir = path.join(fijiDir, "config", "jaunch");
  const cfgCandidates =
    process.arch === "arm64"
      ? ["jaunch-windows-arm64.exe", "jaunch-windows-x64.exe"]
      : ["jaunch-windows-x64.exe"];
  const jaunchCfg = cfgCandidates
    .map((name) => path.join(jaunchDir, name))
    .find((candidate) => isExistingFile(candidate));
  if (!jaunchCfg) {
    return null;
  }

  const probe = spawnSync(jaunchCfg, [launcherPath, ...fijiArgs], {
    cwd: fijiDir,
    encoding: "utf8",
    windowsHide: true,
  });
  if (probe.status !== 0 || !probe.stdout) {
    return null;
  }

  const parsed = parseJaunchJvmDirective(probe.stdout);
  if (!parsed) {
    return null;
  }

  const javaExe = path.resolve(path.dirname(parsed.jvmLibPath), "..", "java.exe");
  if (!isExistingFile(javaExe)) {
    return null;
  }

  const javaArgs: string[] = [];
  for (const arg of parsed.jvmArgs) {
    if (arg.startsWith("-Djava.class.path=")) {
      javaArgs.push("-cp", arg.slice("-Djava.class.path=".length));
    } else {
      javaArgs.push(arg);
    }
  }
  javaArgs.push(parsed.mainClass.replace(/\//g, "."), ...parsed.mainArgs);

  const argfilePath = path.join(
    os.tmpdir(),
    `fiji-mcp-java-${process.pid}-${Date.now()}-${Math.random().toString(16).slice(2)}.args`,
  );
  fs.writeFileSync(
    argfilePath,
    javaArgs.map(quoteJavaArgfileToken).join("\n") + "\n",
    "utf8",
  );

  return {
    javaExe,
    argfilePath,
    cleanup: () => {
      try {
        fs.rmSync(argfilePath, { force: true });
      } catch {
      }
    },
  };
}

/**
 * Parses Jaunch's line-oriented configurator stdout to extract the JVM directive.
 */
export function parseJaunchJvmDirective(output: string): {
  jvmLibPath: string;
  jvmArgs: string[];
  mainClass: string;
  mainArgs: string[];
} | null {
  const lines = output.split(/\r?\n/);
  let i = 0;
  while (i < lines.length) {
    const directive = lines[i++];
    if (!directive) continue;
    const countLine = lines[i++];
    const blockLen = Number.parseInt(countLine ?? "", 10);
    if (!Number.isInteger(blockLen) || blockLen < 0) return null;

    const block = lines.slice(i, i + blockLen);
    i += blockLen;

    if (directive === "JVM" && block.length >= 3) {
      const jvmLibPath = block[0];
      const jvmArgCount = Number.parseInt(block[1], 10);
      if (!Number.isInteger(jvmArgCount) || jvmArgCount < 0) return null;
      const jvmArgs = block.slice(2, 2 + jvmArgCount);
      const mainClass = block[2 + jvmArgCount];
      if (!mainClass) return null;
      const mainArgs = block.slice(3 + jvmArgCount);
      return { jvmLibPath, jvmArgs, mainClass, mainArgs };
    }
  }
  return null;
}

function quoteJavaArgfileToken(token: string): string {
  const escaped = token.replace(/\\/g, "\\\\").replace(/"/g, '\\"');
  return `"${escaped}"`;
}
