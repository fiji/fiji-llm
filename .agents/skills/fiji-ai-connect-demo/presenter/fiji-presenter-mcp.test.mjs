import assert from "node:assert/strict";
import { PassThrough } from "node:stream";
import test from "node:test";

import {
  DEFAULT_FIJI_MCP_URL,
  DEFAULT_GLIDE_MS,
  GLIDE_SETTLE_MS,
  MAX_CAPTION_LENGTH,
  MAX_WAIT_MS,
  MIN_WAIT_MS,
  RING_FLASH_WAIT_MS,
  TOOLS,
  createFijiMcpClient,
  encodeDispatchLua,
  executeTool,
  handleJsonRpcMessage,
  parseMcpHttpBody,
  resolveHsBinary,
  startStdioServer,
  validateLoopbackMcpUrl,
  validateToolArgs,
} from "./fiji-presenter-mcp.mjs";

test("initialize and tools/list expose the five presenter tools", async () => {
  const initReply = await handleJsonRpcMessage({
    jsonrpc: "2.0",
    id: 1,
    method: "initialize",
    params: { protocolVersion: "2025-03-26" },
  });
  assert.equal(initReply.result.protocolVersion, "2025-03-26");
  assert.equal(initReply.result.serverInfo.name, "fiji-presenter");

  const listReply = await handleJsonRpcMessage({
    jsonrpc: "2.0",
    id: 2,
    method: "tools/list",
  });
  assert.deepEqual(
    listReply.result.tools.map((tool) => tool.name),
    [
      "present_stage_fiji",
      "present_point_to",
      "present_point_and_interact",
      "present_caption",
      "present_wait",
    ],
  );
  assert.equal(listReply.result.tools.length, TOOLS.length);
  for (const tool of listReply.result.tools) {
    assert.match(tool.description, /^Use only during live demos or guided tours\./);
  }
});

test("notifications return null and unknown methods return -32601", async () => {
  const notif = await handleJsonRpcMessage({
    jsonrpc: "2.0",
    method: "notifications/initialized",
  });
  assert.equal(notif, null);

  const unknown = await handleJsonRpcMessage({
    jsonrpc: "2.0",
    id: 9,
    method: "resources/list",
  });
  assert.equal(unknown.error.code, -32601);
});

test("present_wait enforces bounds up to 30 seconds and uses injected timer", async () => {
  const waited = [];
  const ok = await executeTool(
    "present_wait",
    { ms: 20_000 },
    { waitFn: async (ms) => waited.push(ms) },
  );
  assert.equal(ok.isError, undefined);
  assert.deepEqual(waited, [20_000]);
  assert.deepEqual(JSON.parse(ok.content[0].text), { ok: true, waited_ms: 20_000 });
  assert.equal(MAX_WAIT_MS, 30_000);

  const tooShort = await executeTool("present_wait", { ms: MIN_WAIT_MS - 1 });
  assert.equal(tooShort.isError, true);

  const tooLong = await executeTool("present_wait", { ms: MAX_WAIT_MS + 1 });
  assert.equal(tooLong.isError, true);
});

test("validateToolArgs rejects invalid coordinates and oversized captions", () => {
  assert.throws(() => validateToolArgs("present_point_to", { x: -5, y: 100 }));
  assert.throws(() => validateToolArgs("present_point_to", { x: 100, y: Number.NaN }));
  assert.throws(() =>
    validateToolArgs("present_caption", { text: "a".repeat(MAX_CAPTION_LENGTH + 1) }),
  );
  assert.throws(() => validateToolArgs("present_stage_fiji", { stage_width: 200 }));

  const point = validateToolArgs("present_point_to", { x: 420.5, y: 310 });
  assert.equal(point.durationMs, DEFAULT_GLIDE_MS);
  assert.equal(point.flash, true);
});

test("encodeDispatchLua safely base64-encodes special characters in captions", () => {
  const caption = 'Step "4b": local Gemma4\'s 64 rows\nnext line';
  const lua = encodeDispatchLua("caption", { text: caption, step: "Stop 4b" });
  const match = lua.match(/dispatch\("([A-Za-z0-9+/=]+)"\)/);
  assert.ok(match, "expected base64 payload inside dispatch call");
  const decoded = JSON.parse(Buffer.from(match[1], "base64").toString("utf8"));
  assert.deepEqual(decoded, {
    method: "caption",
    params: { text: caption, step: "Stop 4b" },
  });
});

test("present_stage_fiji leaves arrangeClient unset by default and returns space assessment", async () => {
  let dispatched = null;
  const result = await executeTool(
    "present_stage_fiji",
    { pid: 1234, raise_window: "Fiji Chat" },
    {
      platform: "darwin",
      runHammerspoon: async (lua) => {
        const match = lua.match(/dispatch\("([A-Za-z0-9+/=]+)"\)/);
        dispatched = JSON.parse(Buffer.from(match[1], "base64").toString("utf8"));
        return {
          ok: true,
          fiji_pid: 1234,
          stage: { x: 0, y: 33, w: 1123, h: 1009, source: "default_65_percent" },
          client: { app: "ChatClient", overlaps_stage: true },
          windows: [{ title: "Fiji Chat", inside_stage: true }],
          occluded_by: [],
        };
      },
    },
  );
  assert.equal(result.isError, undefined);
  assert.equal(dispatched.method, "stage_fiji");
  assert.equal(dispatched.params.arrangeClient, undefined);
  assert.equal(dispatched.params.raiseWindow, "Fiji Chat");
  const body = JSON.parse(result.content[0].text);
  assert.deepEqual(body.occluded_by, []);
  assert.equal(body.client.overlaps_stage, true);
});

test("present_point_to waits for cursor glide arrival before returning", async () => {
  const waited = [];
  const calls = [];
  const result = await executeTool(
    "present_point_to",
    { x: 500, y: 400, duration_ms: 600, flash: true },
    {
      platform: "darwin",
      waitFn: async (ms) => waited.push(ms),
      runHammerspoon: async (lua) => {
        calls.push(lua);
        return { ok: true, x: 500, y: 400, duration_ms: 600, flash: true };
      },
    },
  );
  assert.equal(result.isError, undefined);
  assert.equal(calls.length, 1);
  assert.deepEqual(waited, [720]);
});

test("failed Hammerspoon calls propagate isError without waiting", async () => {
  const waited = [];
  const result = await executeTool(
    "present_point_to",
    { x: 500, y: 400 },
    {
      platform: "darwin",
      waitFn: async (ms) => waited.push(ms),
      runHammerspoon: async () => ({
        ok: false,
        accessibility: false,
        error: "Hammerspoon lacks macOS Accessibility permission.",
      }),
    },
  );
  assert.equal(result.isError, true);
  assert.deepEqual(waited, []);
});

test("non-macOS platforms run present_wait and return actionable errors for OS overlay tools", async () => {
  const waited = [];
  const waitRes = await executeTool(
    "present_wait",
    { ms: 300 },
    { platform: "win32", waitFn: async (ms) => waited.push(ms) },
  );
  assert.equal(waitRes.isError, undefined);
  assert.deepEqual(waited, [300]);

  const stageRes = await executeTool(
    "present_stage_fiji",
    {},
    { platform: "linux" },
  );
  assert.equal(stageRes.isError, true);
  const body = JSON.parse(stageRes.content[0].text);
  assert.equal(body.platform, "linux");
  assert.match(body.error, /presenter\/macos\/fiji-presenter\.lua/);
});

test("resolveHsBinary prefers explicit envPath and returns null when missing", () => {
  const custom = resolveHsBinary({
    envPath: "/custom/hs",
    existsSync: (p) => p === "/custom/hs",
  });
  assert.equal(custom, "/custom/hs");

  const missing = resolveHsBinary({
    envPath: "",
    existsSync: () => false,
  });
  assert.equal(missing, null);
});

test("stdio server processes newline-delimited JSON-RPC messages in order", async () => {
  const input = new PassThrough();
  const output = new PassThrough();
  let captured = "";
  output.setEncoding("utf8");
  output.on("data", (chunk) => {
    captured += chunk;
  });

  const server = startStdioServer(input, output, {
    waitFn: async () => {},
  });

  input.write(JSON.stringify({ jsonrpc: "2.0", id: 1, method: "ping" }) + "\n");
  input.write(JSON.stringify({ jsonrpc: "2.0", method: "notifications/initialized" }) + "\n");
  input.write(
    JSON.stringify({
      jsonrpc: "2.0",
      id: 2,
      method: "tools/call",
      params: { name: "present_wait", arguments: { ms: 250 } },
    }) + "\n",
  );
  input.end();

  await server.whenIdle();
  const lines = captured.trim().split("\n").map((line) => JSON.parse(line));
  assert.equal(lines.length, 2);
  assert.equal(lines[0].id, 1);
  assert.deepEqual(lines[0].result, {});
  assert.equal(lines[1].id, 2);
  assert.deepEqual(JSON.parse(lines[1].result.content[0].text), {
    ok: true,
    waited_ms: 250,
  });
});

test("stdio server recovers if a tool handler throws unexpectedly", async () => {
  const input = new PassThrough();
  const output = new PassThrough();
  let captured = "";
  output.setEncoding("utf8");
  output.on("data", (chunk) => {
    captured += chunk;
  });

  const server = startStdioServer(input, output, {
    platform: "darwin",
    runHammerspoon: async () => {
      throw new Error("unexpected boom");
    },
  });

  input.write(
    JSON.stringify({
      jsonrpc: "2.0",
      id: 1,
      method: "tools/call",
      params: { name: "present_stage_fiji", arguments: {} },
    }) + "\n",
  );
  input.write(JSON.stringify({ jsonrpc: "2.0", id: 2, method: "ping" }) + "\n");
  input.end();

  await server.whenIdle();
  const lines = captured.trim().split("\n").map((line) => JSON.parse(line));
  assert.equal(lines.length, 2);
  assert.equal(lines[0].id, 1);
  assert.equal(lines[0].error.code, -32603);
  assert.match(lines[0].error.message, /unexpected boom/);
  assert.equal(lines[1].id, 2);
  assert.deepEqual(lines[1].result, {});
});

test("validateLoopbackMcpUrl allows loopback /mcp URLs and rejects unsafe targets", () => {
  assert.equal(validateLoopbackMcpUrl(undefined), DEFAULT_FIJI_MCP_URL);
  assert.equal(
    validateLoopbackMcpUrl("http://127.0.0.1:41234/mcp"),
    "http://127.0.0.1:41234/mcp",
  );
  assert.equal(
    validateLoopbackMcpUrl("http://localhost:9090/mcp"),
    "http://localhost:9090/mcp",
  );

  assert.throws(() => validateLoopbackMcpUrl("https://127.0.0.1:9090/mcp"));
  assert.throws(() => validateLoopbackMcpUrl("http://192.168.1.5:9090/mcp"));
  assert.throws(() => validateLoopbackMcpUrl("http://example.com/mcp"));
  assert.throws(() => validateLoopbackMcpUrl("http://127.0.0.1:9090/shutdown"));
  assert.throws(() => validateLoopbackMcpUrl("http://user:pass@127.0.0.1:9090/mcp"));
  assert.throws(() => validateLoopbackMcpUrl("http://127.0.0.1:9090/mcp?foo=bar"));
  assert.throws(() => validateLoopbackMcpUrl("http://127.0.0.1:9090/mcp#frag"));
});

test("validateToolArgs checks present_point_and_interact action requirements and blank titles", () => {
  const blankDialogClick = validateToolArgs("present_point_and_interact", {
    x: 694,
    y: 303.5,
    window_title: "",
    window_class_name: "javax.swing.JDialog",
    component_path: "root/child[0]",
    action: "click",
  });
  assert.equal(blankDialogClick.mcpUrl, DEFAULT_FIJI_MCP_URL);
  assert.equal(blankDialogClick.durationMs, DEFAULT_GLIDE_MS);
  assert.deepEqual(blankDialogClick.interactArgs, {
    window_title: "",
    window_class_name: "javax.swing.JDialog",
    component_path: "root/child[0]",
    action: "click",
  });

  const selectArg = validateToolArgs("present_point_and_interact", {
    x: 606,
    y: 477,
    window_title: "Fiji Chat...",
    component_path: "root/combo",
    action: "select",
    index: 1,
    mcp_url: "http://127.0.0.1:9091/mcp",
  });
  assert.equal(selectArg.mcpUrl, "http://127.0.0.1:9091/mcp");
  assert.equal(selectArg.interactArgs.index, 1);

  assert.throws(() =>
    validateToolArgs("present_point_and_interact", {
      x: 10,
      y: 10,
      window_title: "Fiji Chat",
      component_path: "root/input",
      action: "set_text",
    }),
  );
  assert.throws(() =>
    validateToolArgs("present_point_and_interact", {
      x: 10,
      y: 10,
      window_title: "Fiji Chat",
      component_path: "root/btn",
      action: "click",
      index: 0,
    }),
  );
  assert.throws(() =>
    validateToolArgs("present_point_and_interact", {
      x: 10,
      y: 10,
      window_title: "Fiji Chat",
      component_path: "root/toggle",
      action: "set_checked",
      checked: "yes",
    }),
  );
});

test("present_point_and_interact runs glide, waits for ring pulse, then calls Fiji", async () => {
  const events = [];
  const result = await executeTool(
    "present_point_and_interact",
    {
      x: 566,
      y: 185,
      duration_ms: 350,
      flash: true,
      window_title: "Fiji Chat",
      component_path: "root/child[2]",
      action: "click",
    },
    {
      platform: "darwin",
      runHammerspoon: async () => {
        events.push("point_to");
        return { ok: true, x: 566, y: 185, duration_ms: 350, flash: true };
      },
      waitFn: async (ms) => {
        events.push(`wait:${ms}`);
      },
      callFijiTool: async (mcpUrl, toolName, toolArgs) => {
        events.push(`fiji:${mcpUrl}:${toolName}:${toolArgs.action}`);
        return {
          isError: false,
          payload: { run_id: "abc", status: "completed" },
        };
      },
    },
  );

  assert.equal(result.isError, undefined);
  assert.deepEqual(events, [
    "point_to",
    `wait:${350 + RING_FLASH_WAIT_MS}`,
    `fiji:${DEFAULT_FIJI_MCP_URL}:fiji_ui_control_interact:click`,
  ]);
  const body = JSON.parse(result.content[0].text);
  assert.equal(body.ok, true);
  assert.equal(body.interaction.status, "completed");
  assert.equal(body.pointer.x, 566);
});

test("present_point_and_interact uses shorter settle wait when flash is false", async () => {
  const waited = [];
  const result = await executeTool(
    "present_point_and_interact",
    {
      x: 100,
      y: 200,
      duration_ms: 300,
      flash: false,
      window_title: "Fiji Chat",
      component_path: "root/input",
      action: "set_text",
      text: "hello",
    },
    {
      platform: "darwin",
      runHammerspoon: async () => ({ ok: true, x: 100, y: 200, duration_ms: 300, flash: false }),
      waitFn: async (ms) => waited.push(ms),
      callFijiTool: async () => ({ isError: false, payload: { status: "completed" } }),
    },
  );
  assert.equal(result.isError, undefined);
  assert.deepEqual(waited, [300 + GLIDE_SETTLE_MS]);
});

test("present_point_and_interact stops before calling Fiji when Hammerspoon fails", async () => {
  let fijiCalled = false;
  const result = await executeTool(
    "present_point_and_interact",
    {
      x: 566,
      y: 185,
      window_title: "Fiji Chat",
      component_path: "root/child[2]",
      action: "click",
    },
    {
      platform: "darwin",
      runHammerspoon: async () => ({
        ok: false,
        error: "Hammerspoon lacks macOS Accessibility permission.",
      }),
      callFijiTool: async () => {
        fijiCalled = true;
        return { isError: false, payload: {} };
      },
    },
  );
  assert.equal(result.isError, true);
  assert.equal(fijiCalled, false);
});

test("present_point_and_interact skips cursor overlay on non-macOS and still calls Fiji", async () => {
  const result = await executeTool(
    "present_point_and_interact",
    {
      x: 566,
      y: 185,
      window_title: "Fiji Chat",
      component_path: "root/child[2]",
      action: "click",
    },
    {
      platform: "linux",
      callFijiTool: async () => ({
        isError: false,
        payload: { status: "completed" },
      }),
    },
  );
  assert.equal(result.isError, undefined);
  const body = JSON.parse(result.content[0].text);
  assert.equal(body.ok, true);
  assert.equal(body.pointer.skipped, true);
  assert.equal(body.pointer.platform, "linux");
  assert.equal(body.interaction.status, "completed");
});

test("createFijiMcpClient parses SSE, caches session, and re-initializes once on 404", async () => {
  const requests = [];
  let sessionCounter = 0;
  let forceStaleOnce = true;

  const client = createFijiMcpClient({
    fetchFn: async (_url, init) => {
      const parsed = JSON.parse(init.body);
      const sid = init.headers["Mcp-Session-Id"] ?? null;
      requests.push({ method: parsed.method, sid });

      if (parsed.method === "initialize") {
        sessionCounter += 1;
        const newSid = `sess-${sessionCounter}`;
        return new Response(
          `event: message\ndata: ${JSON.stringify({
            jsonrpc: "2.0",
            id: parsed.id,
            result: { protocolVersion: "2025-03-26", capabilities: {} },
          })}\n\n`,
          {
            status: 200,
            headers: {
              "content-type": "text/event-stream",
              "mcp-session-id": newSid,
            },
          },
        );
      }
      if (parsed.method === "notifications/initialized") {
        return new Response("", { status: 202 });
      }
      if (parsed.method === "tools/call") {
        if (sid === "sess-1" && forceStaleOnce && requests.length > 3) {
          forceStaleOnce = false;
          return new Response("Session not found", { status: 404 });
        }
        return new Response(
          JSON.stringify({
            jsonrpc: "2.0",
            id: parsed.id,
            result: {
              content: [{ type: "text", text: JSON.stringify({ status: "completed", sid }) }],
            },
          }),
          { status: 200, headers: { "content-type": "application/json" } },
        );
      }
      throw new Error(`Unexpected method ${parsed.method}`);
    },
  });

  const first = await client.callTool(DEFAULT_FIJI_MCP_URL, "fiji_ui_control_interact", {
    window_title: "Fiji Chat",
    component_path: "root/a",
    action: "click",
  });
  assert.equal(first.isError, false);
  assert.equal(first.payload.sid, "sess-1");

  const second = await client.callTool(DEFAULT_FIJI_MCP_URL, "fiji_ui_control_interact", {
    window_title: "Fiji Chat",
    component_path: "root/b",
    action: "click",
  });
  assert.equal(second.isError, false);
  assert.equal(second.payload.sid, "sess-2");
  assert.deepEqual(
    requests.map((r) => `${r.method}:${r.sid}`),
    [
      "initialize:null",
      "notifications/initialized:sess-1",
      "tools/call:sess-1",
      "tools/call:sess-1",
      "initialize:null",
      "notifications/initialized:sess-2",
      "tools/call:sess-2",
    ],
  );
});

test("parseMcpHttpBody extracts matching JSON-RPC id from multi-event SSE", () => {
  const sse = [
    ": keepalive",
    "",
    'data: {"jsonrpc":"2.0","method":"notifications/progress"}',
    "",
    'data: {"jsonrpc":"2.0","id":7,"result":{"ok":true}}',
    "",
  ].join("\n");
  const parsed = parseMcpHttpBody("text/event-stream; charset=utf-8", sse, 7);
  assert.deepEqual(parsed, { jsonrpc: "2.0", id: 7, result: { ok: true } });

  assert.throws(() =>
    parseMcpHttpBody("text/event-stream", "data: {not-json}\n\n", 7),
  );
});
