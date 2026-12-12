import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import zlib from "node:zlib";
import { parseConfig } from "../src/config.js";
import { withFileLock } from "../src/lock.js";
import type { FijiPlatformSpec } from "../src/platform.js";
import { ensureFijiProvisioned, extractZipSecurely } from "../src/provisioner.js";
import type { Logger } from "../src/types.js";

const silentLogger: Logger = {
  info: () => {},
  warn: () => {},
  error: () => {},
};

function buildZipBuffer(entries: Array<{ name: string; content: string | Buffer }>): Buffer {
  const localParts: Buffer[] = [];
  const centralParts: Buffer[] = [];
  let offset = 0;

  for (const entry of entries) {
    const nameBytes = Buffer.from(entry.name, "utf8");
    const dataBytes = Buffer.isBuffer(entry.content)
      ? entry.content
      : Buffer.from(entry.content, "utf8");
    const crc = crc32(dataBytes);

    const localHeader = Buffer.alloc(30);
    localHeader.writeUInt32LE(0x04034b50, 0);
    localHeader.writeUInt16LE(20, 4);
    localHeader.writeUInt16LE(0, 6);
    localHeader.writeUInt16LE(0, 8);
    localHeader.writeUInt16LE(0, 10);
    localHeader.writeUInt16LE(0, 12);
    localHeader.writeUInt32LE(crc >>> 0, 14);
    localHeader.writeUInt32LE(dataBytes.length, 18);
    localHeader.writeUInt32LE(dataBytes.length, 22);
    localHeader.writeUInt16LE(nameBytes.length, 26);
    localHeader.writeUInt16LE(0, 28);

    localParts.push(localHeader, nameBytes, dataBytes);

    const centralHeader = Buffer.alloc(46);
    centralHeader.writeUInt32LE(0x02014b50, 0);
    centralHeader.writeUInt16LE(0x031e, 4);
    centralHeader.writeUInt16LE(20, 6);
    centralHeader.writeUInt16LE(0, 8);
    centralHeader.writeUInt16LE(0, 10);
    centralHeader.writeUInt16LE(0, 12);
    centralHeader.writeUInt16LE(0, 14);
    centralHeader.writeUInt32LE(crc >>> 0, 16);
    centralHeader.writeUInt32LE(dataBytes.length, 20);
    centralHeader.writeUInt32LE(dataBytes.length, 24);
    centralHeader.writeUInt16LE(nameBytes.length, 28);
    centralHeader.writeUInt16LE(0, 30);
    centralHeader.writeUInt16LE(0, 32);
    centralHeader.writeUInt16LE(0, 34);
    centralHeader.writeUInt16LE(0, 36);
    centralHeader.writeUInt32LE((0o100755 << 16) >>> 0, 38);
    centralHeader.writeUInt32LE(offset, 42);

    centralParts.push(centralHeader, nameBytes);
    offset += localHeader.length + nameBytes.length + dataBytes.length;
  }

  const centralDir = Buffer.concat(centralParts);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(0, 4);
  eocd.writeUInt16LE(0, 6);
  eocd.writeUInt16LE(entries.length, 8);
  eocd.writeUInt16LE(entries.length, 10);
  eocd.writeUInt32LE(centralDir.length, 12);
  eocd.writeUInt32LE(offset, 16);
  eocd.writeUInt16LE(0, 20);

  return Buffer.concat([...localParts, centralDir, eocd]);
}

function crc32(buf: Buffer): number {
  let crc = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    crc ^= buf[i];
    for (let j = 0; j < 8; j++) {
      crc = (crc >>> 1) ^ (0xedb88320 & -(crc & 1));
    }
  }
  return (crc ^ 0xffffffff) >>> 0;
}

test("withFileLock serializes access and recovers from stale dead-PID lockfiles", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-lock-"));
  const lockPath = path.join(tmpDir, "provision.lock");
  try {
    fs.writeFileSync(lockPath, JSON.stringify({ pid: 999999999, createdAt: "2020-01-01T00:00:00Z" }));

    const order: string[] = [];
    await Promise.all([
      withFileLock(
        lockPath,
        async () => {
          order.push("start-1");
          await new Promise((r) => setTimeout(r, 80));
          order.push("end-1");
        },
        { pollMs: 10 },
      ),
      withFileLock(
        lockPath,
        async () => {
          order.push("start-2");
          await new Promise((r) => setTimeout(r, 20));
          order.push("end-2");
        },
        { pollMs: 10 },
      ),
    ]);

    assert.equal(fs.existsSync(lockPath), false);
    assert.ok(
      (order[0] === "start-1" && order[1] === "end-1" && order[2] === "start-2") ||
        (order[0] === "start-2" && order[1] === "end-2" && order[2] === "start-1"),
      `Expected serialized execution order, got: ${order.join(", ")}`,
    );
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("extractZipSecurely blocks zip-slip path traversal", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-zip-"));
  try {
    const evilZip = path.join(tmpDir, "evil.zip");
    fs.writeFileSync(evilZip, buildZipBuffer([{ name: "../escaped.txt", content: "bad" }]));

    await assert.rejects(
      () => extractZipSecurely(evilZip, path.join(tmpDir, "out")),
      /Unsafe zip entry|invalid relative path/,
    );
    assert.equal(fs.existsSync(path.join(tmpDir, "escaped.txt")), false);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("ensureFijiProvisioned refuses silent mutation of user-supplied Fiji without fiji-llm and rejects Java 8", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-user-"));
  try {
    const launcherName = process.platform === "win32" ? "fiji.bat" : "fiji";
    const latestDir = path.join(tmpDir, "Fiji");
    fs.mkdirSync(path.join(latestDir, "config", "jaunch"), { recursive: true });
    fs.writeFileSync(path.join(latestDir, "config", "jaunch", "fiji.toml"), "jaunch-version = 2\n");
    fs.writeFileSync(path.join(latestDir, launcherName), "echo ok\n");
    const spec: FijiPlatformSpec = {
      shortName: "test",
      longName: "test",
      archiveFilename: "fiji-test.zip",
      launcherCandidates: [launcherName],
    };

    const cfg = parseConfig(["--fiji-dir", latestDir]);
    await assert.rejects(
      () => ensureFijiProvisioned(cfg, { platformSpec: spec, logger: silentLogger }),
      /--auto-install-plugin/,
    );

    fs.mkdirSync(path.join(latestDir, "jars"), { recursive: true });
    fs.writeFileSync(path.join(latestDir, "jars", "fiji-llm-0.2.0.jar"), "jar");
    const result = await ensureFijiProvisioned(cfg, {
      platformSpec: spec,
      logger: silentLogger,
    });
    assert.equal(result.kind, "user_existing");
    if (result.kind === "user_existing") {
      assert.equal(result.source, "explicit");
    }
    assert.equal(result.hasFijiLlm, true);

    const java8Dir = path.join(tmpDir, "OldFiji");
    fs.mkdirSync(path.join(java8Dir, "java", "test", "zulu8.82-jdk8"), { recursive: true });
    fs.writeFileSync(path.join(java8Dir, launcherName), "echo old\n");
    const java8Cfg = parseConfig(["--fiji-dir", java8Dir]);
    await assert.rejects(
      () => ensureFijiProvisioned(java8Cfg, { platformSpec: spec, logger: silentLogger }),
      /incompatible.*Java 8/i,
    );
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("ensureFijiProvisioned prefers discovered local Fiji with fiji-llm and falls back safely when plugin is absent", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-pref-"));
  try {
    const launcherName = process.platform === "win32" ? "fiji.cmd" : "fiji";
    const spec: FijiPlatformSpec = {
      shortName: "test",
      longName: "test",
      archiveFilename: "fiji-test.zip",
      launcherCandidates: [launcherName],
    };

    const existingDir = path.join(tmpDir, "ExistingFiji");
    fs.mkdirSync(path.join(existingDir, "config", "jaunch"), { recursive: true });
    fs.mkdirSync(path.join(existingDir, "jars"), { recursive: true });
    fs.writeFileSync(path.join(existingDir, "config", "jaunch", "fiji.toml"), "jaunch-version = 2\n");
    const launcherPath = path.join(existingDir, launcherName);
    fs.writeFileSync(launcherPath, "echo ok\n");
    fs.writeFileSync(path.join(existingDir, "jars", "fiji-llm-0.2.0.jar"), "jar");

    let fetchCalled = false;
    const cfg = parseConfig([
      "--prefer-existing",
      "--data-dir",
      path.join(tmpDir, "managed"),
    ]);

    const reusedExisting = await ensureFijiProvisioned(cfg, {
      platformSpec: spec,
      logger: silentLogger,
      fetchFn: (async () => {
        fetchCalled = true;
        throw new Error("Should not download when compatible existing Fiji has fiji-llm");
      }) as typeof fetch,
      discoverFn: () => [
        {
          fijiDir: existingDir,
          launcherPath,
          hasFijiLlm: true,
          isJaunch: true,
          javaMajorVersion: 21,
          compatible: true,
          source: "standard_dir",
        },
      ],
    });

    assert.equal(fetchCalled, false);
    assert.equal(reusedExisting.kind, "user_existing");
    if (reusedExisting.kind === "user_existing") {
      assert.equal(reusedExisting.source, "discovered");
      assert.equal(reusedExisting.fijiDir, existingDir);
    }

    let fallbackFetchAttempted = false;
    await assert.rejects(
      () =>
        ensureFijiProvisioned(cfg, {
          platformSpec: spec,
          logger: silentLogger,
          fetchFn: (async () => {
            fallbackFetchAttempted = true;
            throw new Error("expected-fallback-download");
          }) as typeof fetch,
          discoverFn: () => [
            {
              fijiDir: existingDir,
              launcherPath,
              hasFijiLlm: false,
              isJaunch: true,
              javaMajorVersion: 21,
              compatible: true,
              source: "standard_dir",
            },
          ],
        }),
      /expected-fallback-download/,
    );
    assert.equal(fallbackFetchAttempted, true);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("ensureFijiProvisioned downloads, verifies SHA-256, syncs update site, and reuses on second run", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-prov-"));
  const launcherName = process.platform === "win32" ? "fiji.cmd" : "fiji";
  const fakeScript =
    process.platform === "win32"
      ? [
          "@echo off",
          "echo %* >> updater-invocations.log",
          "if not exist jars mkdir jars",
          "echo %* | findstr /C:\"update\" >nul && echo jar > jars\\fiji-llm-0.2.0-SNAPSHOT.jar",
          "exit /b 0",
          "",
        ].join("\r\n")
      : [
          "#!/bin/sh",
          "echo \"$@\" >> updater-invocations.log",
          "mkdir -p jars",
          "case \"$*\" in *update*) echo jar > jars/fiji-llm-0.2.0-SNAPSHOT.jar ;; esac",
          "exit 0",
          "",
        ].join("\n");

  const zipBuffer = buildZipBuffer([
    { name: `Fiji/${launcherName}`, content: fakeScript },
  ]);
  const zipSha256 = crypto.createHash("sha256").update(zipBuffer).digest("hex");

  let downloadRequests = 0;
  let serveCorruptHash = false;
  const baseUrl = "https://fiji-test.invalid";

  const mockFetch: typeof fetch = async (input) => {
    const url = typeof input === "string" ? input : input instanceof URL ? input.toString() : input.url;
    if (url === `${baseUrl}/fiji-test.zip`) {
      downloadRequests++;
      return new Response(new Uint8Array(zipBuffer), {
        status: 200,
        headers: {
          "Content-Type": "application/zip",
          "Content-Length": String(zipBuffer.length),
        },
      });
    }
    if (url === `${baseUrl}/fiji-test.zip.sha256`) {
      return new Response(`${serveCorruptHash ? "0".repeat(64) : zipSha256}  fiji-test.zip\n`, {
        status: 200,
        headers: { "Content-Type": "text/plain" },
      });
    }
    return new Response("not found", { status: 404 });
  };

  const spec: FijiPlatformSpec = {
    shortName: "test",
    longName: "test",
    archiveFilename: "fiji-test.zip",
    launcherCandidates: [launcherName],
  };

  try {
    serveCorruptHash = true;
    const corruptCfg = parseConfig([
      "--data-dir",
      path.join(tmpDir, "corrupt"),
      "--download-url",
      baseUrl,
    ]);
    await assert.rejects(
      () =>
        ensureFijiProvisioned(corruptCfg, {
          platformSpec: spec,
          fetchFn: mockFetch,
          logger: silentLogger,
        }),
      /SHA-256 verification failed/,
    );

    serveCorruptHash = false;
    downloadRequests = 0;
    const dataDir = path.join(tmpDir, "managed");
    const cfg = parseConfig(["--data-dir", dataDir, "--download-url", baseUrl]);

    const first = await ensureFijiProvisioned(cfg, {
      platformSpec: spec,
      fetchFn: mockFetch,
      logger: silentLogger,
    });
    assert.equal(first.kind, "managed_provisioned");
    assert.equal(downloadRequests, 1);

    const logContent = fs.readFileSync(
      path.join(first.fijiDir, "updater-invocations.log"),
      "utf8",
    );
    assert.match(logContent, /add-update-site Fiji-chat https:\/\/sites\.imagej\.net\/Fiji-chat\//);
    assert.match(logContent, /--update update/);

    const second = await ensureFijiProvisioned(cfg, {
      platformSpec: spec,
      fetchFn: mockFetch,
      logger: silentLogger,
    });
    assert.equal(second.kind, "managed_reused");
    assert.equal(second.fijiDir, first.fijiDir);
    assert.equal(downloadRequests, 1);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

function createFakeFijiForUpdate(
  baseDir: string,
  options: { dbXml?: string; failAddWithAlreadyAdded?: boolean } = {},
): { fijiDir: string; spec: FijiPlatformSpec; logPath: string } {
  const fijiDir = path.join(baseDir, "Fiji");
  fs.mkdirSync(path.join(fijiDir, "config", "jaunch"), { recursive: true });
  fs.mkdirSync(path.join(fijiDir, "jars"), { recursive: true });
  fs.writeFileSync(path.join(fijiDir, "config", "jaunch", "fiji.toml"), "jaunch-version = 2\n");
  fs.writeFileSync(path.join(fijiDir, "jars", "fiji-llm-0.2.0.jar"), "jar");

  if (options.dbXml !== undefined) {
    fs.writeFileSync(path.join(fijiDir, "db.xml.gz"), zlib.gzipSync(Buffer.from(options.dbXml, "utf8")));
  }

  const launcherName = process.platform === "win32" ? "fiji.cmd" : "fiji";
  const failAdd = options.failAddWithAlreadyAdded === true;
  const script =
    process.platform === "win32"
      ? [
          "@echo off",
          "echo %* >> updater-invocations.log",
          ...(failAdd
            ? [
                "if \"%2\"==\"add-update-site\" goto already_added",
                "exit /b 0",
                ":already_added",
                "echo [ERROR] Site '%~3' was already added! 1>&2",
                "exit /b 1",
              ]
            : ["exit /b 0"]),
          "",
        ].join("\r\n")
      : [
          "#!/bin/sh",
          "echo \"$@\" >> updater-invocations.log",
          ...(failAdd
            ? [
                "if [ \"$2\" = \"add-update-site\" ]; then",
                "  echo \"[ERROR] Site '$3' was already added!\" >&2",
                "  exit 1",
                "fi",
              ]
            : []),
          "exit 0",
          "",
        ].join("\n");

  const launcherPath = path.join(fijiDir, launcherName);
  fs.writeFileSync(launcherPath, script, "utf8");
  if (process.platform !== "win32") {
    fs.chmodSync(launcherPath, 0o755);
  }

  return {
    fijiDir,
    spec: {
      shortName: "test",
      longName: "test",
      archiveFilename: "fiji-test.zip",
      launcherCandidates: [launcherName],
    },
    logPath: path.join(fijiDir, "updater-invocations.log"),
  };
}

test("fiji-mcp update skips site registration when db.xml.gz has an active site matching the URL under another name", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-upd-active-"));
  try {
    const dbXml = [
      "<pluginRecords>",
      "  <!-- <disabled-update-site name=\"Ignored\" url=\"https://sites.imagej.net/Fiji-chat/\"/> -->",
      "  <disabled-update-site name=\"Old-Alias\" url=\"https://sites.imagej.net/Fiji-chat/\" timestamp=\"0\"/>",
      "  <update-site name=\"Fiji AI Connect (Preview)\" url=\"HTTPS://SITES.IMAGEJ.NET/Fiji-chat\" timestamp=\"20261207000000\"/>",
      "</pluginRecords>",
    ].join("\n");
    const { fijiDir, spec, logPath } = createFakeFijiForUpdate(tmpDir, { dbXml });

    const cfg = parseConfig(["update", "--fiji-dir", fijiDir]);
    const result = await ensureFijiProvisioned(cfg, { platformSpec: spec, logger: silentLogger });
    assert.equal(result.kind, "user_existing");

    const lines = fs.readFileSync(logPath, "utf8").trim().split(/\r?\n/).map((l) => l.trim());
    assert.deepEqual(lines, ["--update update"]);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("fiji-mcp update re-enables a disabled db.xml.gz site matching the URL by its existing name", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-upd-disabled-"));
  try {
    const dbXml = [
      "<pluginRecords>",
      "  <disabled-update-site name=\"Fiji AI Connect (Preview)\" url=\"https://sites.imagej.net/Fiji-chat/\" timestamp=\"0\"/>",
      "</pluginRecords>",
    ].join("\n");
    const { fijiDir, spec, logPath } = createFakeFijiForUpdate(tmpDir, { dbXml });

    const cfg = parseConfig(["update", "--fiji-dir", fijiDir]);
    const result = await ensureFijiProvisioned(cfg, { platformSpec: spec, logger: silentLogger });
    assert.equal(result.kind, "user_existing");

    const lines = fs.readFileSync(logPath, "utf8").trim().split(/\r?\n/).map((l) => l.trim());
    assert.equal(lines.length, 2);
    assert.match(
      lines[0],
      /^--update edit-update-site "?Fiji AI Connect \(Preview\)"? https:\/\/sites\.imagej\.net\/Fiji-chat\/$/,
    );
    assert.equal(lines[1], "--update update");
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("fiji-mcp update falls back to edit-update-site when add-update-site reports site was already added", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-upd-added-"));
  try {
    const dbXml = [
      "<pluginRecords>",
      "  <update-site name=\"Fiji-chat\" url=\"https://example.invalid/old-mirror/\" timestamp=\"0\"/>",
      "</pluginRecords>",
    ].join("\n");
    const { fijiDir, spec, logPath } = createFakeFijiForUpdate(tmpDir, {
      dbXml,
      failAddWithAlreadyAdded: true,
    });

    const cfg = parseConfig(["update", "--fiji-dir", fijiDir]);
    const result = await ensureFijiProvisioned(cfg, { platformSpec: spec, logger: silentLogger });
    assert.equal(result.kind, "user_existing");

    const lines = fs.readFileSync(logPath, "utf8").trim().split(/\r?\n/).map((l) => l.trim());
    assert.deepEqual(lines, [
      "--update add-update-site Fiji-chat https://sites.imagej.net/Fiji-chat/",
      "--update edit-update-site Fiji-chat https://sites.imagej.net/Fiji-chat/",
      "--update update",
    ]);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
