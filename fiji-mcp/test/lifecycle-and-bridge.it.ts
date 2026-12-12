import assert from "node:assert/strict";
import fs from "node:fs";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import type { Transport } from "@modelcontextprotocol/sdk/shared/transport.js";
import type { JSONRPCMessage, JSONRPCResultResponse } from "@modelcontextprotocol/sdk/types.js";
import { FijiMcpBridge } from "../src/bridge.js";
import { parseConfig } from "../src/config.js";
import { FijiProcessManager } from "../src/fiji-process.js";
import type { Logger, ProvisionedInstallation } from "../src/types.js";

const silentLogger: Logger = {
  info: () => {},
  warn: () => {},
  error: () => {},
};

class InMemoryTransport implements Transport {
  onmessage?: (message: JSONRPCMessage) => void;
  onerror?: (error: Error) => void;
  onclose?: () => void;
  readonly sent: JSONRPCMessage[] = [];
  private readonly waiters: Array<{
    predicate: (msg: JSONRPCMessage) => boolean;
    resolve: (msg: JSONRPCMessage) => void;
  }> = [];

  async start(): Promise<void> {}

  async send(message: JSONRPCMessage): Promise<void> {
    this.sent.push(message);
    for (let i = 0; i < this.waiters.length; i++) {
      if (this.waiters[i].predicate(message)) {
        const waiter = this.waiters.splice(i, 1)[0];
        waiter.resolve(message);
        return;
      }
    }
  }

  async close(): Promise<void> {
    this.onclose?.();
  }

  inject(message: JSONRPCMessage): void {
    this.onmessage?.(message);
  }

  waitForResponse(id: string | number, timeoutMs = 10_000): Promise<JSONRPCMessage> {
    const existing = this.sent.find((m) => "id" in m && m.id === id);
    if (existing) return Promise.resolve(existing);

    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        reject(new Error(`Timed out waiting for response id=${id}`));
      }, timeoutMs);
      this.waiters.push({
        predicate: (m) => "id" in m && m.id === id,
        resolve: (m) => {
          clearTimeout(timer);
          resolve(m);
        },
      });
    });
  }
}

function createFakeFijiInstall(baseDir: string): {
  install: ProvisionedInstallation;
  stateFile: string;
} {
  const fijiDir = path.join(baseDir, "Fiji.app");
  fs.mkdirSync(path.join(fijiDir, "jars"), { recursive: true });
  fs.writeFileSync(path.join(fijiDir, "jars", "fiji-llm-0.2.0.jar"), "jar");

  const stateFile = path.join(baseDir, "fake-fiji-runs.log");
  const scriptPath = path.join(fijiDir, "fake-fiji.mjs");
  fs.writeFileSync(
    scriptPath,
    `
import fs from "node:fs";
import http from "node:http";

const args = process.argv.slice(2);
if (args.includes("--headless")) {
  process.stdout.write(JSON.stringify({
    headless: true,
    args,
    mcpEnv: process.env.FIJI_MCP_LAUNCH_ON_STARTUP,
  }) + "\\n");
  process.exit(0);
}

const requestedPort = Number.parseInt(process.env.FIJI_MCP_PORT || "9090", 10);
const portFile = process.env.FIJI_MCP_PORT_FILE || "";
const skipPortFile = process.env.FAKE_FIJI_SKIP_PORT_FILE === "true";
const token = process.env.FIJI_MCP_CONTROL_TOKEN || "";
const instanceId = "inst-" + process.pid + "-" + Date.now();
let boundPort = requestedPort;
fs.appendFileSync(${JSON.stringify(stateFile)}, "START:" + instanceId + "\\n");

let initializedSession = null;

const server = http.createServer((req, res) => {
  if (req.method === "GET" && req.url === "/health") {
    res.writeHead(200, { "Content-Type": "application/json" });
    res.end(JSON.stringify({
      server: "fiji-mcp-server",
      version: "0.1.0",
      ready: true,
      port: boundPort,
      tools: 1,
      pid: process.pid,
      managed: Boolean(token),
    }));
    return;
  }

  if (req.method === "POST" && req.url === "/shutdown") {
    if (!token) {
      res.writeHead(403, { "Content-Type": "application/json" });
      res.end(JSON.stringify({ error: "unmanaged" }));
      return;
    }
    if (req.headers.authorization !== "Bearer " + token) {
      res.writeHead(401, { "Content-Type": "application/json" });
      res.end(JSON.stringify({ error: "unauthorized" }));
      return;
    }
    res.writeHead(202, { "Content-Type": "application/json" });
    res.end(JSON.stringify({ status: "shutdown_requested" }));
    fs.appendFileSync(${JSON.stringify(stateFile)}, "GRACEFUL_QUIT:" + instanceId + "\\n");
    setTimeout(() => {
      server.close(() => process.exit(0));
    }, 30);
    return;
  }

  if (req.url === "/mcp") {
    if (req.method === "DELETE") {
      res.writeHead(200);
      res.end();
      return;
    }
    if (req.method === "GET") {
      res.writeHead(405);
      res.end();
      return;
    }
    if (req.method === "POST") {
      let body = "";
      req.on("data", (c) => (body += c));
      req.on("end", () => {
        const msg = JSON.parse(body);
        if (msg.method === "initialize") {
          initializedSession = "sess-" + instanceId;
          res.writeHead(200, {
            "Content-Type": "application/json",
            "Mcp-Session-Id": initializedSession,
          });
          res.end(JSON.stringify({
            jsonrpc: "2.0",
            id: msg.id,
            result: {
              protocolVersion: "2025-03-26",
              capabilities: { tools: { listChanged: true } },
              serverInfo: { name: "fiji-mcp-server", version: "0.1.0" },
              instructions: "Use Fiji tools carefully.",
            },
          }));
          return;
        }
        if (msg.method === "notifications/initialized") {
          res.writeHead(202, { "Mcp-Session-Id": initializedSession || "" });
          res.end();
          return;
        }
        if (msg.method === "tools/list") {
          res.writeHead(200, {
            "Content-Type": "application/json",
            "Mcp-Session-Id": initializedSession || "",
          });
          res.end(JSON.stringify({
            jsonrpc: "2.0",
            id: msg.id,
            result: {
              tools: [
                {
                  name: "fiji_echo_image",
                  description: "Returns instance id and image block",
                  inputSchema: { type: "object", properties: {} },
                },
              ],
            },
          }));
          return;
        }
        if (msg.method === "tools/call" && msg.params?.name === "fiji_echo_image") {
          res.writeHead(200, {
            "Content-Type": "application/json",
            "Mcp-Session-Id": initializedSession || "",
          });
          res.end(JSON.stringify({
            jsonrpc: "2.0",
            id: msg.id,
            result: {
              content: [
                { type: "text", text: JSON.stringify({ instanceId, session: req.headers["mcp-session-id"] }) },
                { type: "image", data: "iVBORw0KGgo=", mimeType: "image/png" },
              ],
            },
          }));
          return;
        }
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(JSON.stringify({
          jsonrpc: "2.0",
          id: msg.id,
          error: { code: -32601, message: "Method not found" },
        }));
      });
      return;
    }
  }

  res.writeHead(404);
  res.end();
});

server.listen(requestedPort, "127.0.0.1", () => {
  const addr = server.address();
  if (addr && typeof addr === "object") {
    boundPort = addr.port;
  }
  console.log("[DEBUG] Fiji MCP server listening on http://127.0.0.1:" + boundPort + "/mcp");
  if (portFile && !skipPortFile) {
    fs.writeFileSync(portFile, boundPort + "\\n", "utf8");
  }
});
`,
    "utf8",
  );

  const launcherPath =
    process.platform === "win32"
      ? path.join(fijiDir, "fiji-windows-x64.cmd")
      : path.join(fijiDir, "fiji-linux-x64");
  if (process.platform === "win32") {
    fs.writeFileSync(
      launcherPath,
      `@echo off\r\n"${process.execPath}" "${scriptPath}" %*\r\n`,
      "utf8",
    );
  } else {
    fs.writeFileSync(
      launcherPath,
      `#!/bin/sh\nexec "${process.execPath}" "${scriptPath}" "$@"\n`,
      "utf8",
    );
    fs.chmodSync(launcherPath, 0o755);
  }

  return {
    install: {
      kind: "managed_reused",
      fijiDir,
      launcherPath,
      marker: {
        schemaVersion: 1,
        platformShort: "test",
        archiveFilename: "test.zip",
        archiveSha256: "abc",
        updateSiteName: "Fiji-chat",
        updateSiteUrl: "https://sites.imagej.net/Fiji-chat/",
        provisionedAt: "2026-01-01T00:00:00Z",
        updatedAt: "2026-01-01T00:00:00Z",
      },
    },
    stateFile,
  };
}

async function getFreePort(): Promise<number> {
  return new Promise((resolve, reject) => {
    const srv = http.createServer();
    srv.listen(0, "127.0.0.1", () => {
      const addr = srv.address();
      if (!addr || typeof addr !== "object") {
        srv.close();
        reject(new Error("Failed to get free port"));
        return;
      }
      const port = addr.port;
      srv.close(() => resolve(port));
    });
  });
}

test("managed mode forwards Fiji tools verbatim, restarts gracefully, runs headless, and quits cleanly on close", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-managed-"));
  const port = await getFreePort();
  const { install, stateFile } = createFakeFijiInstall(tmpDir);

  const config = parseConfig([
    "--data-dir",
    tmpDir,
    "--port",
    String(port),
    "--startup-timeout-ms",
    "15000",
    "--shutdown-timeout-ms",
    "5000",
  ]);
  const manager = new FijiProcessManager(config, {
    provisionFn: async () => install,
    logger: silentLogger,
  });
  const clientTransport = new InMemoryTransport();
  const bridge = new FijiMcpBridge(manager, {
    clientTransport,
    logger: silentLogger,
  });

  try {
    await bridge.start();
    assert.equal(manager.getOwnership().kind, "stopped");

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 1,
      method: "initialize",
      params: {
        protocolVersion: "2025-03-26",
        capabilities: {},
        clientInfo: { name: "unit-test", version: "1.0.0" },
      },
    });
    const initResp = (await clientTransport.waitForResponse(1)) as JSONRPCResultResponse;
    assert.equal((initResp.result.serverInfo as { name: string }).name, "fiji-mcp-server");
    assert.equal(manager.getOwnership().kind, "stopped");
    clientTransport.inject({ jsonrpc: "2.0", method: "notifications/initialized" });

    clientTransport.inject({ jsonrpc: "2.0", id: 2, method: "tools/list", params: {} });
    const listResp = (await clientTransport.waitForResponse(2)) as JSONRPCResultResponse;
    assert.equal(manager.getOwnership().kind, "managed");
    const toolNames = (listResp.result.tools as Array<{ name: string }>).map((t) => t.name);
    assert.ok(toolNames.includes("fiji_echo_image"));
    assert.ok(toolNames.includes("fiji_app_status"));
    assert.ok(toolNames.includes("fiji_app_restart"));
    assert.ok(toolNames.includes("fiji_app_shutdown"));
    assert.ok(toolNames.includes("fiji_headless_run"));

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 3,
      method: "tools/call",
      params: { name: "fiji_echo_image", arguments: {} },
    });
    const call1 = (await clientTransport.waitForResponse(3)) as JSONRPCResultResponse;
    const content1 = call1.result.content as Array<{ type: string; text?: string; data?: string }>;
    assert.equal(content1[1].type, "image");
    assert.equal(content1[1].data, "iVBORw0KGgo=");
    const firstInstanceId = JSON.parse(content1[0].text!).instanceId as string;

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 4,
      method: "tools/call",
      params: { name: "fiji_app_restart", arguments: {} },
    });
    const restartResp = (await clientTransport.waitForResponse(4, 15_000)) as JSONRPCResultResponse;
    assert.equal(restartResp.result.isError, undefined);
    const restartBody = JSON.parse(
      (restartResp.result.content as Array<{ text: string }>)[0].text,
    );
    assert.equal(restartBody.status, "restarted");

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 5,
      method: "tools/call",
      params: { name: "fiji_echo_image", arguments: {} },
    });
    const call2 = (await clientTransport.waitForResponse(5)) as JSONRPCResultResponse;
    const secondInstanceId = JSON.parse(
      (call2.result.content as Array<{ text: string }>)[0].text,
    ).instanceId as string;
    assert.notEqual(secondInstanceId, firstInstanceId);

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 6,
      method: "tools/call",
      params: {
        name: "fiji_headless_run",
        arguments: { script_path: "test.py", script_args: "x=42" },
      },
    });
    const headlessResp = (await clientTransport.waitForResponse(6)) as JSONRPCResultResponse;
    assert.equal(headlessResp.result.isError, undefined);
    const headlessBody = JSON.parse(
      (headlessResp.result.content as Array<{ text: string }>)[0].text,
    );
    assert.equal(headlessBody.status, "success");
    const headlessStdout = JSON.parse(headlessBody.stdout);
    assert.equal(headlessStdout.mcpEnv, "false");
    assert.deepEqual(headlessStdout.args, [
      "--headless",
      "--run",
      "test.py",
      "x=42",
    ]);

    await bridge.shutdown();
    const runLog = fs.readFileSync(stateFile, "utf8");
    assert.match(runLog, new RegExp(`GRACEFUL_QUIT:${firstInstanceId}`));
    assert.match(runLog, new RegExp(`GRACEFUL_QUIT:${secondInstanceId}`));
  } finally {
    await bridge.shutdown();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("attach mode connects to existing external Fiji, refuses restart/shutdown, and leaves Fiji running on close", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-attach-"));
  let shutdownRequests = 0;

  const externalFiji = http.createServer((req, res) => {
    if (req.method === "GET" && req.url === "/health") {
      res.writeHead(200, { "Content-Type": "application/json" });
      res.end(
        JSON.stringify({
          server: "fiji-mcp-server",
          version: "0.1.0",
          ready: true,
          port,
          tools: 1,
          pid: process.pid,
          managed: false,
        }),
      );
      return;
    }
    if (req.method === "POST" && req.url === "/shutdown") {
      shutdownRequests++;
      res.writeHead(403);
      res.end();
      return;
    }
    if (req.url === "/mcp" && req.method === "POST") {
      let body = "";
      req.on("data", (c) => (body += c));
      req.on("end", () => {
        const msg = JSON.parse(body);
        res.writeHead(200, { "Content-Type": "application/json" });
        if (msg.method === "initialize") {
          res.end(
            JSON.stringify({
              jsonrpc: "2.0",
              id: msg.id,
              result: {
                protocolVersion: "2025-03-26",
                capabilities: { tools: {} },
                serverInfo: { name: "fiji-mcp-server", version: "0.1.0" },
              },
            }),
          );
          return;
        }
        res.end(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: {} }));
      });
      return;
    }
    res.writeHead(200);
    res.end();
  });

  await new Promise<void>((resolve) => externalFiji.listen(0, "127.0.0.1", resolve));
  const address = externalFiji.address();
  assert.ok(address && typeof address === "object");
  const port = address.port;

  let provisionCalled = false;
  const config = parseConfig([
    "--data-dir",
    tmpDir,
    "--port",
    String(port),
    "--startup-timeout-ms",
    "15000",
    "--shutdown-timeout-ms",
    "5000",
  ]);
  const manager = new FijiProcessManager(config, {
    provisionFn: async () => {
      provisionCalled = true;
      throw new Error("Should not provision when attaching");
    },
    logger: silentLogger,
  });
  const clientTransport = new InMemoryTransport();
  const bridge = new FijiMcpBridge(manager, {
    clientTransport,
    logger: silentLogger,
  });

  try {
    await bridge.start();
    assert.equal(provisionCalled, false);
    assert.equal(manager.getOwnership().kind, "stopped");

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 10,
      method: "tools/call",
      params: { name: "fiji_app_shutdown", arguments: {} },
    });
    const shutResp = (await clientTransport.waitForResponse(10)) as JSONRPCResultResponse;
    assert.equal(shutResp.result.isError, true);
    assert.equal(manager.getOwnership().kind, "attached");

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 11,
      method: "tools/call",
      params: { name: "fiji_app_restart", arguments: {} },
    });
    const restartResp = (await clientTransport.waitForResponse(11)) as JSONRPCResultResponse;
    assert.equal(restartResp.result.isError, true);

    await bridge.shutdown();
    assert.equal(shutdownRequests, 0);
  } finally {
    externalFiji.close();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("attached mode reconciles to stopped when external Fiji exits and lets fiji_app_restart launch a managed Fiji", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-recover-"));
  const { install } = createFakeFijiInstall(tmpDir);

  const externalFiji = http.createServer((req, res) => {
    if (req.method === "GET" && req.url === "/health") {
      res.writeHead(200, { "Content-Type": "application/json" });
      res.end(
        JSON.stringify({
          server: "fiji-mcp-server",
          version: "0.1.0",
          ready: true,
          port,
          tools: 1,
          pid: process.pid,
          managed: false,
        }),
      );
      return;
    }
    if (req.url === "/mcp" && req.method === "POST") {
      let body = "";
      req.on("data", (c) => (body += c));
      req.on("end", () => {
        const msg = JSON.parse(body);
        res.writeHead(200, {
          "Content-Type": "application/json",
          "Mcp-Session-Id": "ext-sess-1",
        });
        if (msg.method === "initialize") {
          res.end(
            JSON.stringify({
              jsonrpc: "2.0",
              id: msg.id,
              result: {
                protocolVersion: "2025-03-26",
                capabilities: { tools: {} },
                serverInfo: { name: "fiji-mcp-server", version: "0.1.0" },
              },
            }),
          );
          return;
        }
        res.end(JSON.stringify({ jsonrpc: "2.0", id: msg.id, result: {} }));
      });
      return;
    }
    res.writeHead(200);
    res.end();
  });

  await new Promise<void>((resolve) => externalFiji.listen(0, "127.0.0.1", resolve));
  const address = externalFiji.address();
  assert.ok(address && typeof address === "object");
  const port = address.port;

  const config = parseConfig([
    "--data-dir",
    tmpDir,
    "--port",
    String(port),
    "--startup-timeout-ms",
    "15000",
    "--shutdown-timeout-ms",
    "5000",
  ]);
  const manager = new FijiProcessManager(config, {
    provisionFn: async () => install,
    logger: silentLogger,
  });
  const clientTransport = new InMemoryTransport();
  const bridge = new FijiMcpBridge(manager, {
    clientTransport,
    logger: silentLogger,
  });

  try {
    await bridge.start();
    assert.equal(manager.getOwnership().kind, "stopped");

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 1,
      method: "initialize",
      params: {
        protocolVersion: "2025-03-26",
        capabilities: {},
        clientInfo: { name: "unit-test", version: "1.0.0" },
      },
    });
    await clientTransport.waitForResponse(1);
    clientTransport.inject({ jsonrpc: "2.0", method: "notifications/initialized" });

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 15,
      method: "tools/call",
      params: { name: "fiji_app_status", arguments: {} },
    });
    await clientTransport.waitForResponse(15);
    assert.equal(manager.getOwnership().kind, "attached");

    await new Promise<void>((resolve) => externalFiji.close(() => resolve()));

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 2,
      method: "tools/call",
      params: { name: "fiji_app_status", arguments: {} },
    });
    const statusResp = (await clientTransport.waitForResponse(2)) as JSONRPCResultResponse;
    const statusBody = JSON.parse(
      (statusResp.result.content as Array<{ text: string }>)[0].text,
    );
    assert.equal(statusBody.running, false);
    assert.equal(statusBody.ownership, "stopped");
    assert.equal(statusBody.can_manage_lifecycle, true);
    assert.deepEqual(statusBody.recommended_tools, ["fiji_app_restart"]);

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 4,
      method: "tools/call",
      params: { name: "fiji_app_restart", arguments: {} },
    });
    const restartResp = (await clientTransport.waitForResponse(4, 15_000)) as JSONRPCResultResponse;
    assert.equal(restartResp.result.isError, undefined);
    const restartBody = JSON.parse(
      (restartResp.result.content as Array<{ text: string }>)[0].text,
    );
    assert.equal(restartBody.status, "restarted");
    assert.equal(manager.getOwnership().kind, "managed");

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 5,
      method: "tools/call",
      params: { name: "fiji_echo_image", arguments: {} },
    });
    const callResp = (await clientTransport.waitForResponse(5)) as JSONRPCResultResponse;
    const content = callResp.result.content as Array<{ type: string; text?: string }>;
    assert.match(content[0].text ?? "", /inst-/);
  } finally {
    await bridge.shutdown();
    externalFiji.close();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("bridge transparently re-initializes stale upstream session when Fiji restarts with a new session", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-reinit-"));
  let currentEpoch = 1;
  let activeSession = "sess-epoch-1";

  const externalFiji = http.createServer((req, res) => {
    if (req.method === "GET" && req.url === "/health") {
      res.writeHead(200, { "Content-Type": "application/json" });
      res.end(
        JSON.stringify({
          server: "fiji-mcp-server",
          version: "0.1.0",
          ready: true,
          port,
          tools: 1,
          pid: process.pid,
          managed: false,
        }),
      );
      return;
    }
    if (req.url === "/mcp" && req.method === "POST") {
      let body = "";
      req.on("data", (c) => (body += c));
      req.on("end", () => {
        const msg = JSON.parse(body);
        if (msg.method === "initialize") {
          activeSession = `sess-epoch-${currentEpoch}`;
          res.writeHead(200, {
            "Content-Type": "application/json",
            "Mcp-Session-Id": activeSession,
          });
          res.end(
            JSON.stringify({
              jsonrpc: "2.0",
              id: msg.id,
              result: {
                protocolVersion: "2025-03-26",
                capabilities: { tools: {} },
                serverInfo: { name: "fiji-mcp-server", version: "0.1.0" },
              },
            }),
          );
          return;
        }
        if (msg.method === "notifications/initialized") {
          res.writeHead(202, { "Mcp-Session-Id": activeSession });
          res.end();
          return;
        }
        if (req.headers["mcp-session-id"] !== activeSession) {
          res.writeHead(404, { "Content-Type": "application/json" });
          res.end(JSON.stringify({ error: "Session not found" }));
          return;
        }
        res.writeHead(200, {
          "Content-Type": "application/json",
          "Mcp-Session-Id": activeSession,
        });
        res.end(
          JSON.stringify({
            jsonrpc: "2.0",
            id: msg.id,
            result: {
              content: [{ type: "text", text: JSON.stringify({ session: activeSession }) }],
            },
          }),
        );
      });
      return;
    }
    res.writeHead(200);
    res.end();
  });

  await new Promise<void>((resolve) => externalFiji.listen(0, "127.0.0.1", resolve));
  const address = externalFiji.address();
  assert.ok(address && typeof address === "object");
  const port = address.port;

  const config = parseConfig([
    "--data-dir",
    tmpDir,
    "--port",
    String(port),
    "--startup-timeout-ms",
    "15000",
    "--shutdown-timeout-ms",
    "5000",
  ]);
  const manager = new FijiProcessManager(config, {
    logger: silentLogger,
  });
  const clientTransport = new InMemoryTransport();
  const bridge = new FijiMcpBridge(manager, {
    clientTransport,
    logger: silentLogger,
  });

  try {
    await bridge.start();

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 1,
      method: "initialize",
      params: {
        protocolVersion: "2025-03-26",
        capabilities: {},
        clientInfo: { name: "unit-test", version: "1.0.0" },
      },
    });
    await clientTransport.waitForResponse(1);
    clientTransport.inject({ jsonrpc: "2.0", method: "notifications/initialized" });

    currentEpoch = 2;
    activeSession = "sess-epoch-2-uninitialized";

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 2,
      method: "tools/call",
      params: { name: "fiji_system_read", arguments: {} },
    });
    const callResp = (await clientTransport.waitForResponse(2)) as JSONRPCResultResponse;
    assert.equal(callResp.result.isError, undefined);
    const body = JSON.parse((callResp.result.content as Array<{ text: string }>)[0].text);
    assert.equal(body.session, "sess-epoch-2");
  } finally {
    await bridge.shutdown();
    externalFiji.close();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("auto-port launches dedicated Fiji via port file and supports restart onto explicit and auto ports", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-autoport-"));
  const { install } = createFakeFijiInstall(tmpDir);
  const explicitPort = await getFreePort();
  const occupiedServer = http.createServer((_req, res) => {
    res.writeHead(200);
    res.end("busy");
  });
  await new Promise<void>((resolve) => occupiedServer.listen(0, "127.0.0.1", resolve));
  const occupiedAddr = occupiedServer.address();
  assert.ok(occupiedAddr && typeof occupiedAddr === "object");
  const busyPort = occupiedAddr.port;

  const config = parseConfig([
    "--data-dir",
    tmpDir,
    "--auto-port",
    "--startup-timeout-ms",
    "15000",
    "--shutdown-timeout-ms",
    "5000",
  ]);
  const manager = new FijiProcessManager(config, {
    provisionFn: async () => install,
    logger: silentLogger,
  });
  const clientTransport = new InMemoryTransport();
  const bridge = new FijiMcpBridge(manager, {
    clientTransport,
    logger: silentLogger,
  });

  try {
    await bridge.start();
    assert.equal(manager.getOwnership().kind, "stopped");

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 1,
      method: "initialize",
      params: {
        protocolVersion: "2025-03-26",
        capabilities: {},
        clientInfo: { name: "unit-test", version: "1.0.0" },
      },
    });
    await clientTransport.waitForResponse(1);
    clientTransport.inject({ jsonrpc: "2.0", method: "notifications/initialized" });

    clientTransport.inject({ jsonrpc: "2.0", id: 100, method: "tools/list", params: {} });
    await clientTransport.waitForResponse(100);
    const initialOwnership = manager.getOwnership();
    assert.equal(initialOwnership.kind, "managed");
    const firstPort = initialOwnership.port;
    assert.ok(firstPort > 0);

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 2,
      method: "tools/call",
      params: { name: "fiji_app_status", arguments: {} },
    });
    const statusResp = (await clientTransport.waitForResponse(2)) as JSONRPCResultResponse;
    const statusJson = JSON.parse((statusResp.result.content as Array<{ text: string }>)[0].text);
    assert.equal(statusJson.port_mode, "auto");
    assert.equal(statusJson.port, firstPort);
    assert.equal(statusJson.mcp_url, `http://127.0.0.1:${firstPort}/mcp`);

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 3,
      method: "tools/call",
      params: { name: "fiji_app_restart", arguments: { port: explicitPort, auto_port: true } },
    });
    const conflictResp = (await clientTransport.waitForResponse(3)) as JSONRPCResultResponse;
    assert.equal(conflictResp.result.isError, true);

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 4,
      method: "tools/call",
      params: { name: "fiji_app_restart", arguments: { port: busyPort } },
    });
    const busyResp = (await clientTransport.waitForResponse(4)) as JSONRPCResultResponse;
    assert.equal(busyResp.result.isError, true);
    assert.equal(manager.getOwnership().kind, "managed");

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 5,
      method: "tools/call",
      params: { name: "fiji_app_restart", arguments: { port: explicitPort } },
    });
    const restartFixedResp = (await clientTransport.waitForResponse(5)) as JSONRPCResultResponse;
    assert.equal(restartFixedResp.result.isError, undefined);
    const restartFixedJson = JSON.parse(
      (restartFixedResp.result.content as Array<{ text: string }>)[0].text,
    );
    assert.equal(restartFixedJson.status, "restarted");
    assert.equal(restartFixedJson.port, explicitPort);
    assert.equal(restartFixedJson.port_mode, "fixed");

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 6,
      method: "tools/call",
      params: { name: "fiji_echo_image", arguments: {} },
    });
    const echoFixedResp = (await clientTransport.waitForResponse(6)) as JSONRPCResultResponse;
    assert.equal(echoFixedResp.result.isError, undefined);

    clientTransport.inject({
      jsonrpc: "2.0",
      id: 7,
      method: "tools/call",
      params: { name: "fiji_app_restart", arguments: { auto_port: true } },
    });
    const restartAutoResp = (await clientTransport.waitForResponse(7)) as JSONRPCResultResponse;
    assert.equal(restartAutoResp.result.isError, undefined);
    const restartAutoJson = JSON.parse(
      (restartAutoResp.result.content as Array<{ text: string }>)[0].text,
    );
    assert.equal(restartAutoJson.status, "restarted");
    assert.equal(restartAutoJson.port_mode, "auto");
    assert.ok(restartAutoJson.port > 0);
  } finally {
    await bridge.shutdown();
    occupiedServer.close();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("auto-port falls back to parsing DEBUG log line when port file is not written", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-autolog-"));
  const { install } = createFakeFijiInstall(tmpDir);
  const previousSkip = process.env.FAKE_FIJI_SKIP_PORT_FILE;
  process.env.FAKE_FIJI_SKIP_PORT_FILE = "true";

  const config = parseConfig([
    "--data-dir",
    tmpDir,
    "--port",
    "auto",
    "--startup-timeout-ms",
    "15000",
    "--shutdown-timeout-ms",
    "5000",
  ]);
  const manager = new FijiProcessManager(config, {
    provisionFn: async () => install,
    logger: silentLogger,
  });

  try {
    const ownership = await manager.ensureRunning();
    assert.equal(ownership.kind, "managed");
    assert.ok(ownership.port > 0);
    assert.equal(ownership.url, `http://127.0.0.1:${ownership.port}/mcp`);
  } finally {
    if (previousSkip === undefined) {
      delete process.env.FAKE_FIJI_SKIP_PORT_FILE;
    } else {
      process.env.FAKE_FIJI_SKIP_PORT_FILE = previousSkip;
    }
    await manager.gracefulShutdown();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("warm tool cache skips Fiji launch on start, initialize, tools/list, status, and headless run, then launches lazily on Fiji tool call", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-lazy-"));
  const port = await getFreePort();
  const { install, stateFile } = createFakeFijiInstall(tmpDir);

  const makeConfig = () =>
    parseConfig([
      "--data-dir",
      tmpDir,
      "--port",
      String(port),
      "--startup-timeout-ms",
      "15000",
      "--shutdown-timeout-ms",
      "5000",
    ]);

  const countStarts = () =>
    fs.existsSync(stateFile)
      ? fs.readFileSync(stateFile, "utf8").split("\n").filter((l) => l.startsWith("START:")).length
      : 0;

  let activeBridge: FijiMcpBridge | null = null;
  try {
    // Pass 1 (cold cache): tools/list launches Fiji once to populate tools-cache.json.
    const manager1 = new FijiProcessManager(makeConfig(), {
      provisionFn: async () => install,
      logger: silentLogger,
    });
    const client1 = new InMemoryTransport();
    const bridge1 = new FijiMcpBridge(manager1, {
      clientTransport: client1,
      logger: silentLogger,
    });
    activeBridge = bridge1;
    await bridge1.start();
    assert.equal(countStarts(), 0);

    client1.inject({
      jsonrpc: "2.0",
      id: 1,
      method: "initialize",
      params: { protocolVersion: "2025-03-26", capabilities: {}, clientInfo: { name: "test", version: "1" } },
    });
    await client1.waitForResponse(1);
    client1.inject({ jsonrpc: "2.0", method: "notifications/initialized" });
    assert.equal(countStarts(), 0);

    client1.inject({ jsonrpc: "2.0", id: 2, method: "tools/list", params: {} });
    await client1.waitForResponse(2);
    assert.equal(countStarts(), 1);
    assert.ok(fs.existsSync(path.join(tmpDir, "tools-cache.json")));

    await bridge1.shutdown();
    activeBridge = null;

    // Pass 2 (warm cache): start + initialize + tools/list + status + headless + shutdown never launch GUI Fiji.
    const manager2 = new FijiProcessManager(makeConfig(), {
      provisionFn: async () => install,
      logger: silentLogger,
    });
    const client2 = new InMemoryTransport();
    const bridge2 = new FijiMcpBridge(manager2, {
      clientTransport: client2,
      logger: silentLogger,
    });
    activeBridge = bridge2;
    await bridge2.start();

    client2.inject({
      jsonrpc: "2.0",
      id: 1,
      method: "initialize",
      params: { protocolVersion: "2025-06-18", capabilities: {}, clientInfo: { name: "test", version: "1" } },
    });
    const init2 = (await client2.waitForResponse(1)) as JSONRPCResultResponse;
    assert.equal(init2.result.protocolVersion, "2025-06-18");
    assert.equal(init2.result.instructions, "Use Fiji tools carefully.");
    client2.inject({ jsonrpc: "2.0", method: "notifications/initialized" });

    client2.inject({ jsonrpc: "2.0", id: 2, method: "tools/list", params: {} });
    const list2 = (await client2.waitForResponse(2)) as JSONRPCResultResponse;
    const names2 = (list2.result.tools as Array<{ name: string }>).map((t) => t.name);
    assert.ok(names2.includes("fiji_echo_image"));
    assert.ok(names2.includes("fiji_app_status"));

    client2.inject({
      jsonrpc: "2.0",
      id: 3,
      method: "tools/call",
      params: { name: "fiji_app_status", arguments: {} },
    });
    const status2 = (await client2.waitForResponse(3)) as JSONRPCResultResponse;
    const statusBody2 = JSON.parse((status2.result.content as Array<{ text: string }>)[0].text);
    assert.equal(statusBody2.running, false);
    assert.equal(statusBody2.ownership, "stopped");

    client2.inject({
      jsonrpc: "2.0",
      id: 4,
      method: "tools/call",
      params: { name: "fiji_headless_run", arguments: { script_path: "a.py" } },
    });
    const headless2 = (await client2.waitForResponse(4)) as JSONRPCResultResponse;
    assert.equal(headless2.result.isError, undefined);

    await bridge2.shutdown();
    activeBridge = null;
    assert.equal(countStarts(), 1);

    // Pass 3 (warm cache + Fiji tool call): concurrent Fiji tool calls launch Fiji once on demand.
    const manager3 = new FijiProcessManager(makeConfig(), {
      provisionFn: async () => install,
      logger: silentLogger,
    });
    const client3 = new InMemoryTransport();
    const bridge3 = new FijiMcpBridge(manager3, {
      clientTransport: client3,
      logger: silentLogger,
    });
    activeBridge = bridge3;
    await bridge3.start();

    client3.inject({
      jsonrpc: "2.0",
      id: 1,
      method: "initialize",
      params: { protocolVersion: "2025-03-26", capabilities: {}, clientInfo: { name: "test", version: "1" } },
    });
    await client3.waitForResponse(1);
    client3.inject({ jsonrpc: "2.0", method: "notifications/initialized" });
    client3.inject({ jsonrpc: "2.0", id: 2, method: "tools/list", params: {} });
    await client3.waitForResponse(2);
    assert.equal(countStarts(), 1);

    client3.inject({
      jsonrpc: "2.0",
      id: 3,
      method: "tools/call",
      params: { name: "fiji_echo_image", arguments: {} },
    });
    client3.inject({
      jsonrpc: "2.0",
      id: 4,
      method: "tools/call",
      params: { name: "fiji_echo_image", arguments: {} },
    });
    const [callA, callB] = (await Promise.all([
      client3.waitForResponse(3, 15_000),
      client3.waitForResponse(4, 15_000),
    ])) as JSONRPCResultResponse[];
    assert.equal(callA.result.isError, undefined);
    assert.equal(callB.result.isError, undefined);
    assert.equal(countStarts(), 2);

    await bridge3.shutdown();
    activeBridge = null;
  } finally {
    if (activeBridge) await activeBridge.shutdown();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("tool cache invalidates and refreshes when fiji-llm JAR changes", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "fiji-mcp-cache-inval-"));
  const port = await getFreePort();
  const { install, stateFile } = createFakeFijiInstall(tmpDir);

  const makeConfig = () =>
    parseConfig([
      "--data-dir",
      tmpDir,
      "--port",
      String(port),
      "--startup-timeout-ms",
      "15000",
      "--shutdown-timeout-ms",
      "5000",
    ]);

  const countStarts = () =>
    fs.existsSync(stateFile)
      ? fs.readFileSync(stateFile, "utf8").split("\n").filter((l) => l.startsWith("START:")).length
      : 0;

  let activeBridge: FijiMcpBridge | null = null;
  try {
    // Populate cache.
    const manager1 = new FijiProcessManager(makeConfig(), {
      provisionFn: async () => install,
      logger: silentLogger,
    });
    const client1 = new InMemoryTransport();
    const bridge1 = new FijiMcpBridge(manager1, {
      clientTransport: client1,
      logger: silentLogger,
    });
    activeBridge = bridge1;
    await bridge1.start();
    client1.inject({
      jsonrpc: "2.0",
      id: 1,
      method: "initialize",
      params: { protocolVersion: "2025-03-26", capabilities: {}, clientInfo: { name: "test", version: "1" } },
    });
    await client1.waitForResponse(1);
    client1.inject({ jsonrpc: "2.0", id: 2, method: "tools/list", params: {} });
    await client1.waitForResponse(2);
    assert.equal(countStarts(), 1);
    await bridge1.shutdown();
    activeBridge = null;

    // Simulate rebuilding fiji-llm JAR into Fiji/jars/.
    fs.writeFileSync(path.join(install.fijiDir, "jars", "fiji-llm-0.2.0.jar"), "updated-jar-contents");

    const manager2 = new FijiProcessManager(makeConfig(), {
      provisionFn: async () => install,
      logger: silentLogger,
    });
    const client2 = new InMemoryTransport();
    const bridge2 = new FijiMcpBridge(manager2, {
      clientTransport: client2,
      logger: silentLogger,
    });
    activeBridge = bridge2;
    await bridge2.start();
    client2.inject({
      jsonrpc: "2.0",
      id: 1,
      method: "initialize",
      params: { protocolVersion: "2025-03-26", capabilities: {}, clientInfo: { name: "test", version: "1" } },
    });
    await client2.waitForResponse(1);
    client2.inject({ jsonrpc: "2.0", id: 2, method: "tools/list", params: {} });
    await client2.waitForResponse(2);
    assert.equal(countStarts(), 2);

    await bridge2.shutdown();
    activeBridge = null;
  } finally {
    if (activeBridge) await activeBridge.shutdown();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
