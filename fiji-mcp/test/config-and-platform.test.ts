import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { parseConfig, splitExtraArgs } from "../src/config.js";
import {
  detectBundledJavaMajorVersion,
  discoverExistingFijiInstallations,
  findFijiLauncher,
  hasFijiLlmInstalled,
  inspectFijiInstallation,
  normalizeFijiRoot,
  parseJaunchJvmDirective,
  resolveDefaultDataDir,
  resolvePlatformSpec,
} from "../src/platform.js";
import { DEFAULT_PORT, DEFAULT_UPDATE_SITE_URL } from "../src/types.js";

test("parseConfig uses sensible defaults and ignores unresolved MCPB placeholders", () => {
  const cfg = parseConfig([], {
    FIJI_MCP_FIJI_DIR: "${user_config.fiji_dir}",
    FIJI_MCP_PREFER_EXISTING: "${user_config.prefer_existing_fiji}",
    FIJI_MCP_PORT: "${user_config.port}",
    FIJI_MCP_AUTO_PORT: "${user_config.auto_port}",
    FIJI_MCP_AUTO_INSTALL_PLUGIN: "${user_config.auto_install_plugin}",
    FIJI_MCP_EXTRA_ARGS: "${user_config.extra_args}",
  });
  assert.equal(cfg.command, "serve");
  assert.equal(cfg.fijiDir, undefined);
  assert.equal(cfg.preferExisting, false);
  assert.deepEqual(cfg.portSpec, { mode: "fixed", port: DEFAULT_PORT });
  assert.equal(cfg.autoInstallPlugin, false);
  assert.deepEqual(cfg.fijiArgs, []);
  assert.equal(cfg.updateSiteUrl, DEFAULT_UPDATE_SITE_URL);
});

test("parseConfig parses subcommands, flags, auto-port, and pass-through arguments", () => {
  const setupCfg = parseConfig([
    "setup",
    "--prefer-existing",
    "--port=9191",
    "--data-dir",
    "/tmp/fiji-test",
  ]);
  assert.equal(setupCfg.command, "setup");
  assert.equal(setupCfg.preferExisting, true);
  assert.deepEqual(setupCfg.portSpec, { mode: "fixed", port: 9191 });
  assert.equal(setupCfg.dataDir, path.resolve("/tmp/fiji-test"));

  const autoFlagCfg = parseConfig(["--auto-port"]);
  assert.deepEqual(autoFlagCfg.portSpec, { mode: "auto" });

  const autoPortWordCfg = parseConfig(["--port", "auto"]);
  assert.deepEqual(autoPortWordCfg.portSpec, { mode: "auto" });

  // MCPB passes both the default numeric port and auto_port=true when enabled.
  const mcpbAutoCfg = parseConfig([], {
    FIJI_MCP_PORT: "9090",
    FIJI_MCP_AUTO_PORT: "true",
  });
  assert.deepEqual(mcpbAutoCfg.portSpec, { mode: "auto" });

  const cliOverridesAutoEnv = parseConfig(["--port", "9192"], {
    FIJI_MCP_AUTO_PORT: "true",
  });
  assert.deepEqual(cliOverridesAutoEnv.portSpec, { mode: "fixed", port: 9192 });

  const headlessCfg = parseConfig([
    "headless",
    "--port",
    "9292",
    "--",
    "--run",
    "demo.py",
    "a=1",
  ]);
  assert.equal(headlessCfg.command, "headless");
  assert.deepEqual(headlessCfg.headlessArgs, ["--run", "demo.py", "a=1"]);

  const serveCfg = parseConfig(["--fiji-arg", "--mem=4g", "--", "-Dfoo=bar"]);
  assert.equal(serveCfg.command, "serve");
  assert.deepEqual(serveCfg.fijiArgs, ["--mem=4g", "-Dfoo=bar"]);
});

test("parseConfig rejects invalid ports and unknown flags", () => {
  assert.throws(() => parseConfig(["--port", "0"]), /Invalid port/);
  assert.throws(() => parseConfig(["--port", "70000"]), /Invalid port/);
  assert.throws(() => parseConfig(["--port", "abc"]), /Invalid port/);
  assert.throws(() => parseConfig(["--bogus"]), /Unknown option/);
});

test("splitExtraArgs handles quoted arguments", () => {
  assert.deepEqual(splitExtraArgs(`--mem=4g "-Dmy.prop=hello world" '--opt=a b'`), [
    "--mem=4g",
    "-Dmy.prop=hello world",
    "--opt=a b",
  ]);
});

test("resolvePlatformSpec maps all 6 Fiji-latest targets accurately", () => {
  assert.equal(resolvePlatformSpec("win32", "x64").archiveFilename, "fiji-latest-win64-jdk.zip");
  assert.equal(
    resolvePlatformSpec("win32", "arm64").archiveFilename,
    "fiji-latest-win-arm64-jdk.zip",
  );
  assert.equal(
    resolvePlatformSpec("darwin", "arm64").archiveFilename,
    "fiji-latest-macos-arm64-jdk.zip",
  );
  assert.equal(
    resolvePlatformSpec("darwin", "x64").archiveFilename,
    "fiji-latest-macos64-jdk.zip",
  );
  assert.equal(
    resolvePlatformSpec("linux", "x64").archiveFilename,
    "fiji-latest-linux64-jdk.zip",
  );
  assert.equal(
    resolvePlatformSpec("linux", "arm64").archiveFilename,
    "fiji-latest-linux-arm64-jdk.zip",
  );
  assert.throws(() => resolvePlatformSpec("freebsd", "x64"), /Unsupported platform/);
});

test("resolveDefaultDataDir follows OS conventions", () => {
  assert.equal(
    resolveDefaultDataDir("win32", { LOCALAPPDATA: "C:\\Users\\a\\AppData\\Local" }, "C:\\Users\\a"),
    path.join("C:\\Users\\a\\AppData\\Local", "fiji-mcp"),
  );
  assert.equal(
    resolveDefaultDataDir("darwin", {}, "/Users/a"),
    path.join("/Users/a", "Library", "Application Support", "fiji-mcp"),
  );
  assert.equal(
    resolveDefaultDataDir("linux", { XDG_DATA_HOME: "/home/a/.data" }, "/home/a"),
    path.join("/home/a/.data", "fiji-mcp"),
  );
});

test("findFijiLauncher and hasFijiLlmInstalled detect installation layout", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-plat-"));
  try {
    const spec = resolvePlatformSpec("linux", "x64");
    assert.equal(findFijiLauncher(tmpDir, spec), null);
    assert.equal(hasFijiLlmInstalled(tmpDir), false);

    const launcher = path.join(tmpDir, "fiji-linux-x64");
    fs.writeFileSync(launcher, "#!/bin/sh\n");
    assert.equal(findFijiLauncher(tmpDir, spec), launcher);

    fs.mkdirSync(path.join(tmpDir, "jars"), { recursive: true });
    fs.writeFileSync(path.join(tmpDir, "jars", "fiji-llm-0.2.0-SNAPSHOT.jar"), "jar");
    assert.equal(hasFijiLlmInstalled(tmpDir), true);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("parseJaunchJvmDirective extracts JVM lib, args, main class, and main args", () => {
  const sample = [
    "SETCWD",
    "1",
    "/tmp/Fiji.app",
    "JVM",
    "8",
    "/tmp/Fiji.app/java/win64/jdk/bin/server/jvm.dll",
    "2",
    "-Xmx2g",
    "-Djava.class.path=/tmp/a.jar;/tmp/b.jar",
    "org/scijava/launcher/ClassLauncher",
    "net.imagej.Main",
    "--run",
    "demo.groovy",
  ].join("\n");

  const parsed = parseJaunchJvmDirective(sample);
  assert.ok(parsed);
  assert.equal(parsed.jvmLibPath, "/tmp/Fiji.app/java/win64/jdk/bin/server/jvm.dll");
  assert.deepEqual(parsed.jvmArgs, ["-Xmx2g", "-Djava.class.path=/tmp/a.jar;/tmp/b.jar"]);
  assert.equal(parsed.mainClass, "org/scijava/launcher/ClassLauncher");
  assert.deepEqual(parsed.mainArgs, ["net.imagej.Main", "--run", "demo.groovy"]);
});

test("normalizeFijiRoot and inspectFijiInstallation handle macOS Fiji/Fiji.app, launchers, and universal binary", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-mac-"));
  try {
    const outerFiji = path.join(tmpDir, "Fiji");
    const innerApp = path.join(outerFiji, "Fiji.app");
    const macOsDir = path.join(innerApp, "Contents", "MacOS");
    fs.mkdirSync(macOsDir, { recursive: true });
    fs.mkdirSync(path.join(outerFiji, "config", "jaunch"), { recursive: true });
    fs.mkdirSync(path.join(outerFiji, "jars"), { recursive: true });
    fs.mkdirSync(
      path.join(outerFiji, "java", "macos-arm64", "zulu21.54.201-ca-jdk21.0.13.1-macosx_aarch64"),
      { recursive: true },
    );

    const universalLauncher = path.join(macOsDir, "fiji-macos");
    fs.writeFileSync(universalLauncher, "#!/bin/sh\n");
    fs.writeFileSync(path.join(outerFiji, "config", "jaunch", "fiji.toml"), "jaunch-version = 2\n");
    fs.writeFileSync(path.join(outerFiji, "jars", "fiji-llm-0.2.0-SNAPSHOT.jar"), "jar");

    const armSpec = resolvePlatformSpec("darwin", "arm64");
    const realOuter = fs.realpathSync(outerFiji);

    assert.equal(normalizeFijiRoot(outerFiji, armSpec), realOuter);
    assert.equal(normalizeFijiRoot(innerApp, armSpec), realOuter);
    assert.equal(normalizeFijiRoot(universalLauncher, armSpec), realOuter);
    assert.equal(normalizeFijiRoot(tmpDir, armSpec), realOuter);

    const inspected = inspectFijiInstallation(innerApp, armSpec, "explicit");
    assert.ok(inspected);
    assert.equal(inspected.fijiDir, realOuter);
    assert.equal(inspected.launcherPath, path.join(realOuter, "Fiji.app", "Contents", "MacOS", "fiji-macos"));
    assert.equal(inspected.compatible, true);
    assert.equal(inspected.hasFijiLlm, true);
    assert.equal(inspected.isJaunch, true);
    assert.equal(inspected.javaMajorVersion, 21);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("inspectFijiInstallation rejects Java 8 Fiji Stable installations with an actionable reason", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-java8-"));
  try {
    const fijiApp = path.join(tmpDir, "Fiji.app");
    fs.mkdirSync(path.join(fijiApp, "java", "win64", "zulu8.82.0.21-ca-jdk8.0.432-win_x64"), {
      recursive: true,
    });
    fs.writeFileSync(path.join(fijiApp, "ImageJ-win64.exe"), "exe");

    const winSpec = resolvePlatformSpec("win32", "x64");
    assert.equal(detectBundledJavaMajorVersion(fijiApp, winSpec), 8);

    const inspected = inspectFijiInstallation(fijiApp, winSpec, "explicit");
    assert.ok(inspected);
    assert.equal(inspected.compatible, false);
    assert.equal(inspected.javaMajorVersion, 8);
    assert.match(inspected.reason ?? "", /Java 8.*incompatible.*Java 17\+/i);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("discoverExistingFijiInstallations ranks compatible installs with fiji-llm first and excludes managed dataDir", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-disc-"));
  try {
    const linuxSpec = resolvePlatformSpec("linux", "x64");

    const makeLinuxFiji = (
      dir: string,
      opts: { jaunch: boolean; javaDir: string; fijiLlm: boolean; launcher?: string },
    ) => {
      fs.mkdirSync(path.join(dir, "java", "linux64", opts.javaDir), { recursive: true });
      fs.writeFileSync(path.join(dir, opts.launcher ?? "fiji-linux-x64"), "#!/bin/sh\n");
      if (opts.jaunch) {
        fs.mkdirSync(path.join(dir, "config", "jaunch"), { recursive: true });
        fs.writeFileSync(path.join(dir, "config", "jaunch", "fiji.toml"), "jaunch-version = 2\n");
      }
      if (opts.fijiLlm) {
        fs.mkdirSync(path.join(dir, "jars"), { recursive: true });
        fs.writeFileSync(path.join(dir, "jars", "fiji-llm-0.2.0.jar"), "jar");
      }
    };

    const java8Dir = path.join(tmpDir, "old-fiji");
    makeLinuxFiji(java8Dir, {
      jaunch: false,
      javaDir: "jdk1.8.0_392",
      fijiLlm: false,
      launcher: "ImageJ-linux64",
    });

    const plainLatest = path.join(tmpDir, "plain-latest");
    makeLinuxFiji(plainLatest, {
      jaunch: true,
      javaDir: "zulu21.54-jdk21",
      fijiLlm: false,
    });

    const readyLatest = path.join(tmpDir, "ready-latest");
    makeLinuxFiji(readyLatest, {
      jaunch: true,
      javaDir: "zulu21.54-jdk21",
      fijiLlm: true,
    });

    const managedDataDir = path.join(tmpDir, "managed-data");
    makeLinuxFiji(path.join(managedDataDir, "Fiji"), {
      jaunch: true,
      javaDir: "zulu21.54-jdk21",
      fijiLlm: true,
    });

    const found = discoverExistingFijiInstallations(linuxSpec, {
      platform: "linux",
      env: { PATH: readyLatest },
      homeDir: path.join(tmpDir, "empty-home"),
      extraSearchDirs: [java8Dir, plainLatest, path.join(managedDataDir, "Fiji")],
      excludeDirs: [managedDataDir],
    });

    assert.equal(found.length, 3);
    assert.equal(found[0].fijiDir, fs.realpathSync(readyLatest));
    assert.equal(found[0].compatible, true);
    assert.equal(found[0].hasFijiLlm, true);
    assert.equal(found[1].fijiDir, fs.realpathSync(plainLatest));
    assert.equal(found[1].compatible, true);
    assert.equal(found[1].hasFijiLlm, false);
    assert.equal(found[2].fijiDir, fs.realpathSync(java8Dir));
    assert.equal(found[2].compatible, false);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
