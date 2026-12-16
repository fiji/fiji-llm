#!/usr/bin/env node

import { spawn } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { setTimeout as delay } from "node:timers/promises";
import { fileURLToPath } from "node:url";

export const SERVER_INFO = {
  name: "fiji-presenter",
  version: "1.0.0",
};

export const SUPPORTED_PROTOCOL_VERSIONS = [
  "2025-06-18",
  "2025-03-26",
  "2024-11-05",
];

export const MIN_WAIT_MS = 100;
export const MAX_WAIT_MS = 30_000;
export const MIN_GLIDE_MS = 150;
export const MAX_GLIDE_MS = 2000;
export const DEFAULT_GLIDE_MS = 350;
export const GLIDE_SETTLE_MS = 120;
export const RING_FLASH_WAIT_MS = 380;
export const MAX_CAPTION_LENGTH = 220;
export const MAX_STEP_LENGTH = 32;
export const DEFAULT_FIJI_MCP_URL = "http://127.0.0.1:9090/mcp";
const FIJI_MCP_TIMEOUT_MS = 15_000;
const INTERACT_ACTIONS = new Set(["click", "set_text", "set_checked", "select"]);

export const TOOLS = [
  {
    name: "present_stage_fiji",
    description:
      "Use only during live demos or guided tours. Raise Fiji to the foreground, tile Fiji windows inside the left stage area without resizing the chat client by default, and return a fast z-order and geometry space assessment (stage bounds, client overlap, per-window fit, and occluded_by windows). Automatically adapts stage_width to a right-parked chat client or defaults to 65% when the client stays wide in the background. Currently implemented on macOS via Hammerspoon.",
    inputSchema: {
      type: "object",
      properties: {
        pid: {
          type: "integer",
          description: "Optional Fiji process ID from fiji_app_status.",
        },
        stage_width: {
          type: "integer",
          description:
            "Optional left stage width in logical pixels (minimum 400). When omitted, adapts to a right-parked chat client or defaults to 65% of the primary screen.",
        },
        raise_window: {
          type: "string",
          description:
            "Optional Fiji window title substring to raise and focus (for example blobs.gif, Results, or Fiji Chat).",
        },
        arrange_client: {
          type: "boolean",
          description:
            "Opt-in only (default false). When true, also resize the frontmost non-Fiji chat client window into the right column.",
        },
      },
      additionalProperties: false,
    },
  },
  {
    name: "present_point_to",
    description:
      "Use only during live demos or guided tours. Smoothly glide the OS cursor to screen coordinates (for example the center of a control bounds from fiji_ui_controls_read) with a visual ring highlight and optional click flash. Keep actual clicks on fiji-mcp tools. Currently implemented on macOS via Hammerspoon.",
    inputSchema: {
      type: "object",
      properties: {
        x: {
          type: "number",
          description: "Target screen X coordinate in logical pixels.",
        },
        y: {
          type: "number",
          description: "Target screen Y coordinate in logical pixels.",
        },
        duration_ms: {
          type: "integer",
          description: `Smooth cursor glide duration in milliseconds (${MIN_GLIDE_MS}-${MAX_GLIDE_MS}, default ${DEFAULT_GLIDE_MS}).`,
        },
        flash: {
          type: "boolean",
          description:
            "When true (default), pulse an expanding highlight ring on arrival.",
        },
      },
      required: ["x", "y"],
      additionalProperties: false,
    },
  },
  {
    name: "present_point_and_interact",
    description:
      "Use only during live demos or guided tours. Smoothly glide the OS cursor to screen coordinates, wait for the arrival ring pulse to finish, and then execute fiji_ui_control_interact on Fiji's localhost MCP server in one turn. On non-macOS platforms, skips the OS cursor overlay and executes the Fiji interaction directly.",
    inputSchema: {
      type: "object",
      properties: {
        x: {
          type: "number",
          description: "Target screen X coordinate in logical pixels.",
        },
        y: {
          type: "number",
          description: "Target screen Y coordinate in logical pixels.",
        },
        duration_ms: {
          type: "integer",
          description: `Smooth cursor glide duration in milliseconds (${MIN_GLIDE_MS}-${MAX_GLIDE_MS}, default ${DEFAULT_GLIDE_MS}).`,
        },
        flash: {
          type: "boolean",
          description:
            "When true (default), wait for the expanding arrival ring pulse before invoking Fiji.",
        },
        mcp_url: {
          type: "string",
          description: `Optional loopback Fiji MCP URL from fiji_app_status (default ${DEFAULT_FIJI_MCP_URL}).`,
        },
        window_title: {
          type: "string",
          description:
            "Exact window title from fiji_ui_windows_read; pass an empty string for a blank-titled window.",
        },
        window_class_name: {
          type: "string",
          description:
            "Exact window class name to filter matching windows, especially when the title is blank or duplicated.",
        },
        component_path: {
          type: "string",
          description:
            "Exact component path from fiji_ui_controls_read for the target control.",
        },
        action: {
          type: "string",
          enum: ["click", "set_text", "set_checked", "select"],
          description: "Interaction to perform: click, set_text, set_checked, or select.",
        },
        text: {
          type: "string",
          description: "Text to set; required only for set_text.",
        },
        checked: {
          type: "boolean",
          description: "Desired true/false state; required only for set_checked.",
        },
        index: {
          type: "integer",
          description: "Zero-based item or row index; required only for select.",
        },
      },
      required: ["x", "y", "window_title", "component_path", "action"],
      additionalProperties: false,
    },
  },
  {
    name: "present_caption",
    description:
      "Use only during live demos or guided tours. Show or clear a large-font one-line status banner pinned to the bottom of the left Fiji stage. Pass an empty string for text to hide the banner.",
    inputSchema: {
      type: "object",
      properties: {
        text: {
          type: "string",
          description: `Plain-language one-line caption (up to ${MAX_CAPTION_LENGTH} characters). Pass "" to clear.`,
        },
        step: {
          type: "string",
          description: `Optional short step badge (for example "Stop 4b", up to ${MAX_STEP_LENGTH} characters).`,
        },
        stage_width: {
          type: "integer",
          description:
            "Optional left stage width in logical pixels (default 65% of the primary screen).",
        },
      },
      required: ["text"],
      additionalProperties: false,
    },
  },
  {
    name: "present_wait",
    description: `Use only during live demos or guided tours. Pause cleanly for a bounded presenter beat (${MIN_WAIT_MS}-${MAX_WAIT_MS} ms) between visible UI clicks without using shell sleep.`,
    inputSchema: {
      type: "object",
      properties: {
        ms: {
          type: "integer",
          description: `Pause duration in milliseconds (${MIN_WAIT_MS}-${MAX_WAIT_MS}).`,
        },
      },
      required: ["ms"],
      additionalProperties: false,
    },
  },
];

const DEFAULT_HS_PATHS = [
  "/Applications/Hammerspoon.app/Contents/Frameworks/hs/hs",
  "/opt/homebrew/bin/hs",
  "/usr/local/bin/hs",
];

export function resolveHsBinary(options = {}) {
  const envPath = options.envPath ?? process.env.HAMMERSPOON_CLI;
  const existsSync = options.existsSync ?? fs.existsSync;
  const candidates = envPath ? [envPath, ...DEFAULT_HS_PATHS] : DEFAULT_HS_PATHS;
  for (const candidate of candidates) {
    if (candidate && existsSync(candidate)) {
      return candidate;
    }
  }
  return null;
}

export function encodeDispatchLua(method, params = {}) {
  const payload = Buffer.from(JSON.stringify({ method, params }), "utf8").toString(
    "base64",
  );
  return `if _G.fijiPresenter then return _G.fijiPresenter.dispatch("${payload}") else return '{"ok":false,"error":"presenter/macos/fiji-presenter.lua is not loaded in Hammerspoon. Load it from ~/.hammerspoon/init.lua and reload Hammerspoon."}' end`;
}

function assertObject(args) {
  if (args === undefined || args === null) return {};
  if (typeof args !== "object" || Array.isArray(args)) {
    throw new Error("Tool arguments must be a JSON object.");
  }
  return args;
}

function assertOptionalInt(value, name, min, max) {
  if (value === undefined) return undefined;
  if (typeof value !== "number" || !Number.isInteger(value)) {
    throw new Error(`${name} must be an integer.`);
  }
  if (value < min || value > max) {
    throw new Error(`${name} must be between ${min} and ${max}.`);
  }
  return value;
}

function assertFiniteCoordinate(value, name) {
  if (typeof value !== "number" || !Number.isFinite(value)) {
    throw new Error(`${name} must be a finite number.`);
  }
  if (value < 0 || value > 10000) {
    throw new Error(`${name} must be between 0 and 10000.`);
  }
  return value;
}

export function validateLoopbackMcpUrl(rawUrl) {
  if (rawUrl === undefined) {
    return DEFAULT_FIJI_MCP_URL;
  }
  if (typeof rawUrl !== "string" || rawUrl.trim().length === 0) {
    throw new Error("mcp_url must be a non-empty loopback http URL.");
  }
  let parsed;
  try {
    parsed = new URL(rawUrl);
  } catch {
    throw new Error("mcp_url must be a valid loopback http URL.");
  }
  const host = parsed.hostname.toLowerCase();
  const isLoopback = host === "127.0.0.1" || host === "localhost";
  const isMcpPath = parsed.pathname === "/mcp" || parsed.pathname.startsWith("/mcp/");
  if (
    parsed.protocol !== "http:" ||
    !isLoopback ||
    !isMcpPath ||
    parsed.username !== "" ||
    parsed.password !== "" ||
    parsed.search !== "" ||
    parsed.hash !== ""
  ) {
    throw new Error(
      "mcp_url must target loopback http://127.0.0.1:<port>/mcp or http://localhost:<port>/mcp.",
    );
  }
  return parsed.toString();
}

function validatePointArgs(args) {
  const x = assertFiniteCoordinate(args.x, "x");
  const y = assertFiniteCoordinate(args.y, "y");
  const durationMs =
    assertOptionalInt(args.duration_ms, "duration_ms", MIN_GLIDE_MS, MAX_GLIDE_MS) ??
    DEFAULT_GLIDE_MS;
  let flash = true;
  if (args.flash !== undefined) {
    if (typeof args.flash !== "boolean") {
      throw new Error("flash must be a boolean.");
    }
    flash = args.flash;
  }
  return { x, y, durationMs, flash };
}

function validateInteractArgs(args) {
  if (typeof args.window_title !== "string") {
    throw new Error("window_title must be a string.");
  }
  if (args.window_class_name !== undefined && typeof args.window_class_name !== "string") {
    throw new Error("window_class_name must be a string.");
  }
  if (typeof args.component_path !== "string" || args.component_path.length === 0) {
    throw new Error("component_path must be a non-empty string.");
  }
  if (typeof args.action !== "string" || !INTERACT_ACTIONS.has(args.action)) {
    throw new Error("action must be one of click, set_text, set_checked, or select.");
  }

  const interactArgs = {
    window_title: args.window_title,
    component_path: args.component_path,
    action: args.action,
  };
  if (args.window_class_name !== undefined) {
    interactArgs.window_class_name = args.window_class_name;
  }

  if (args.action === "set_text") {
    if (typeof args.text !== "string") {
      throw new Error("text is required and must be a string for set_text.");
    }
    interactArgs.text = args.text;
  } else if (args.text !== undefined) {
    throw new Error("text is only valid for set_text.");
  }

  if (args.action === "set_checked") {
    if (typeof args.checked !== "boolean") {
      throw new Error("checked is required and must be a boolean for set_checked.");
    }
    interactArgs.checked = args.checked;
  } else if (args.checked !== undefined) {
    throw new Error("checked is only valid for set_checked.");
  }

  if (args.action === "select") {
    const index = assertOptionalInt(args.index, "index", 0, 2_147_483_647);
    if (index === undefined) {
      throw new Error("index is required and must be a non-negative integer for select.");
    }
    interactArgs.index = index;
  } else if (args.index !== undefined) {
    throw new Error("index is only valid for select.");
  }

  return interactArgs;
}

export function validateToolArgs(name, rawArgs) {
  const args = assertObject(rawArgs);
  switch (name) {
    case "present_wait": {
      const ms = assertOptionalInt(args.ms, "ms", MIN_WAIT_MS, MAX_WAIT_MS);
      if (ms === undefined) {
        throw new Error(`ms is required (${MIN_WAIT_MS}-${MAX_WAIT_MS}).`);
      }
      return { ms };
    }
    case "present_stage_fiji": {
      const pid = assertOptionalInt(args.pid, "pid", 1, 2_147_483_647);
      const stageWidth = assertOptionalInt(args.stage_width, "stage_width", 400, 10000);
      let raiseWindow;
      if (args.raise_window !== undefined) {
        if (typeof args.raise_window !== "string") {
          throw new Error("raise_window must be a string.");
        }
        raiseWindow = args.raise_window;
      }
      let arrangeClient;
      if (args.arrange_client !== undefined) {
        if (typeof args.arrange_client !== "boolean") {
          throw new Error("arrange_client must be a boolean.");
        }
        arrangeClient = args.arrange_client;
      }
      return { pid, stageWidth, raiseWindow, arrangeClient };
    }
    case "present_point_to":
      return validatePointArgs(args);
    case "present_point_and_interact":
      return {
        ...validatePointArgs(args),
        mcpUrl: validateLoopbackMcpUrl(args.mcp_url),
        interactArgs: validateInteractArgs(args),
      };
    case "present_caption": {
      if (typeof args.text !== "string") {
        throw new Error("text is required and must be a string.");
      }
      if (args.text.length > MAX_CAPTION_LENGTH) {
        throw new Error(`text must be ${MAX_CAPTION_LENGTH} characters or fewer.`);
      }
      let step;
      if (args.step !== undefined) {
        if (typeof args.step !== "string") {
          throw new Error("step must be a string.");
        }
        if (args.step.length > MAX_STEP_LENGTH) {
          throw new Error(`step must be ${MAX_STEP_LENGTH} characters or fewer.`);
        }
        step = args.step;
      }
      const stageWidth = assertOptionalInt(args.stage_width, "stage_width", 400, 10000);
      return { text: args.text, step, stageWidth };
    }
    default:
      throw new Error(`Unknown presenter tool: ${name}`);
  }
}

export function defaultRunHammerspoon(luaExpr, options = {}) {
  const hsBin = resolveHsBinary(options);
  if (!hsBin) {
    return Promise.resolve({
      ok: false,
      error: "Hammerspoon CLI (hs) not found.",
      action:
        "On macOS, install Hammerspoon (brew install --cask hammerspoon), launch Hammerspoon.app, enable Accessibility, and load presenter/macos/fiji-presenter.lua in ~/.hammerspoon/init.lua.",
    });
  }

  return new Promise((resolve) => {
    const child = spawn(hsBin, ["-c", luaExpr], {
      // Ignore stdin so Hammerspoon's hs CLI does not block waiting for piped input.
      stdio: ["ignore", "pipe", "pipe"],
    });
    let stdout = "";
    let stderr = "";
    let settled = false;

    const finish = (result) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      resolve(result);
    };

    const timer = setTimeout(() => {
      child.kill("SIGTERM");
      finish({
        ok: false,
        error: "Hammerspoon IPC call timed out after 10000 ms.",
        action:
          "Ensure Hammerspoon.app is running and ~/.hammerspoon/init.lua loads presenter/macos/fiji-presenter.lua (which calls require('hs.ipc')).",
      });
    }, 10_000);

    child.stdout.setEncoding("utf8");
    child.stderr.setEncoding("utf8");
    child.stdout.on("data", (chunk) => {
      stdout += chunk;
    });
    child.stderr.on("data", (chunk) => {
      stderr += chunk;
    });
    child.on("error", (err) => {
      finish({
        ok: false,
        error: `Failed to launch Hammerspoon CLI (${hsBin}): ${err.message}`,
      });
    });
    child.on("close", (code) => {
      if (code !== 0) {
        const detail = (stderr || `exit code ${code}`).trim();
        finish({
          ok: false,
          error: `Hammerspoon IPC call failed: ${detail}`,
          action:
            "Ensure Hammerspoon.app is running and ~/.hammerspoon/init.lua loads presenter/macos/fiji-presenter.lua (which calls require('hs.ipc')).",
        });
        return;
      }

      const lines = stdout
        .split(/\r?\n/)
        .map((line) => line.trim())
        .filter((line) => line.length > 0);
      const lastLine = lines[lines.length - 1];
      if (!lastLine) {
        finish({
          ok: false,
          error: "Hammerspoon returned an empty response.",
        });
        return;
      }
      try {
        finish(JSON.parse(lastLine));
      } catch {
        finish({
          ok: false,
          error: `Unexpected non-JSON response from Hammerspoon: ${lastLine}`,
        });
      }
    });
  });
}

export function parseMcpHttpBody(contentType, bodyText, expectedId) {
  const isSse = typeof contentType === "string" && contentType.toLowerCase().includes("text/event-stream");
  if (!isSse) {
    return JSON.parse(bodyText);
  }

  let matched = null;
  let lastParsed = null;
  let dataLines = [];
  const flushEvent = () => {
    if (dataLines.length === 0) return;
    const raw = dataLines.join("\n").trim();
    dataLines = [];
    if (!raw) return;
    const parsed = JSON.parse(raw);
    lastParsed = parsed;
    if (expectedId !== undefined && parsed && parsed.id === expectedId) {
      matched = parsed;
    }
  };

  for (const line of bodyText.split(/\r?\n/)) {
    if (line.startsWith("data:")) {
      dataLines.push(line.slice(5).trimStart());
    } else if (line.trim() === "") {
      flushEvent();
    }
  }
  flushEvent();

  const message = matched ?? lastParsed;
  if (!message) {
    throw new Error("Fiji MCP server returned an empty event stream.");
  }
  return message;
}

export function createFijiMcpClient(options = {}) {
  const fetchFn = options.fetchFn ?? globalThis.fetch;
  const sessions = new Map();
  let nextId = 1;

  const postJsonRpc = async (mcpUrl, payload, sessionId) => {
    const headers = {
      "Content-Type": "application/json",
      Accept: "application/json, text/event-stream",
    };
    if (sessionId) {
      headers["Mcp-Session-Id"] = sessionId;
    }
    return fetchFn(mcpUrl, {
      method: "POST",
      headers,
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(FIJI_MCP_TIMEOUT_MS),
    });
  };

  const initializeSession = async (mcpUrl) => {
    const initId = nextId++;
    const initResp = await postJsonRpc(mcpUrl, {
      jsonrpc: "2.0",
      id: initId,
      method: "initialize",
      params: {
        protocolVersion: "2025-03-26",
        capabilities: {},
        clientInfo: SERVER_INFO,
      },
    });
    const initBody = await initResp.text();
    if (!initResp.ok) {
      throw new Error(`Fiji MCP initialize failed (HTTP ${initResp.status}): ${initBody.trim()}`);
    }
    const initRpc = parseMcpHttpBody(initResp.headers.get("content-type"), initBody, initId);
    if (initRpc.error) {
      throw new Error(`Fiji MCP initialize error: ${initRpc.error.message ?? JSON.stringify(initRpc.error)}`);
    }

    const sessionId = initResp.headers.get("mcp-session-id") ?? null;
    const notifResp = await postJsonRpc(
      mcpUrl,
      { jsonrpc: "2.0", method: "notifications/initialized" },
      sessionId,
    );
    await notifResp.text();
    sessions.set(mcpUrl, sessionId);
    return sessionId;
  };

  const callTool = async (mcpUrl, toolName, toolArgs) => {
    const hadCached = sessions.has(mcpUrl);
    let sessionId = hadCached ? sessions.get(mcpUrl) : await initializeSession(mcpUrl);

    const invoke = async (sid) => {
      const id = nextId++;
      const resp = await postJsonRpc(
        mcpUrl,
        {
          jsonrpc: "2.0",
          id,
          method: "tools/call",
          params: { name: toolName, arguments: toolArgs },
        },
        sid,
      );
      return { id, resp, body: await resp.text() };
    };

    let attempt = await invoke(sessionId);
    if (hadCached && (attempt.resp.status === 400 || attempt.resp.status === 404)) {
      sessions.delete(mcpUrl);
      sessionId = await initializeSession(mcpUrl);
      attempt = await invoke(sessionId);
    }

    if (!attempt.resp.ok) {
      throw new Error(
        `Fiji MCP ${toolName} failed (HTTP ${attempt.resp.status}): ${attempt.body.trim()}`,
      );
    }
    const rpc = parseMcpHttpBody(
      attempt.resp.headers.get("content-type"),
      attempt.body,
      attempt.id,
    );
    if (rpc.error) {
      throw new Error(`Fiji MCP ${toolName} error: ${rpc.error.message ?? JSON.stringify(rpc.error)}`);
    }
    const result = rpc.result ?? {};
    const firstText = result.content?.[0]?.text;
    let payload = result;
    if (typeof firstText === "string") {
      try {
        payload = JSON.parse(firstText);
      } catch {
        payload = { text: firstText };
      }
    }
    return { payload, isError: result.isError === true };
  };

  return { callTool };
}

const defaultFijiMcpClient = createFijiMcpClient();

function toToolResult(payload, isError) {
  return {
    content: [{ type: "text", text: JSON.stringify(payload) }],
    ...(isError ? { isError: true } : {}),
  };
}

export async function executeTool(name, rawArgs, deps = {}) {
  const waitFn = deps.waitFn ?? ((ms) => delay(ms));
  const platform = deps.platform ?? process.platform;
  const runHs = deps.runHammerspoon ?? defaultRunHammerspoon;
  const callFijiTool = deps.callFijiTool ?? defaultFijiMcpClient.callTool;

  let validated;
  try {
    validated = validateToolArgs(name, rawArgs);
  } catch (err) {
    return toToolResult({ ok: false, error: err.message }, true);
  }

  if (name === "present_wait") {
    await waitFn(validated.ms);
    return toToolResult({ ok: true, waited_ms: validated.ms }, false);
  }

  if (name === "present_point_and_interact") {
    let pointerResult;
    if (platform === "darwin") {
      const luaExpr = encodeDispatchLua("point_to", {
        x: validated.x,
        y: validated.y,
        durationMs: validated.durationMs,
        flash: validated.flash,
      });
      pointerResult = await runHs(luaExpr);
      if (!pointerResult || pointerResult.ok !== true) {
        return toToolResult(
          pointerResult ?? { ok: false, error: "No response from presenter." },
          true,
        );
      }
      await waitForPointCompletion(validated.durationMs, validated.flash, waitFn);
    } else {
      pointerResult = { ok: false, skipped: true, platform };
    }

    try {
      const interaction = await callFijiTool(
        validated.mcpUrl,
        "fiji_ui_control_interact",
        validated.interactArgs,
      );
      return toToolResult(
        {
          ok: !interaction.isError,
          pointer: pointerResult,
          interaction: interaction.payload,
        },
        interaction.isError,
      );
    } catch (err) {
      return toToolResult(
        {
          ok: false,
          pointer: pointerResult,
          error: err instanceof Error ? err.message : String(err),
          action:
            "Confirm Fiji is running and pass mcp_url from fiji_app_status if Fiji uses a non-default port.",
        },
        true,
      );
    }
  }

  if (platform !== "darwin") {
    return toToolResult(
      {
        ok: false,
        platform,
        error: `${name} does not have an OS backend for ${platform} yet (currently macOS via presenter/macos/fiji-presenter.lua).`,
        action:
          "Skip OS-overlay presenter calls on this platform; present_wait, present_point_and_interact (without overlay), and all fiji-mcp demo steps work cross-platform.",
      },
      true,
    );
  }

  const methodMap = {
    present_stage_fiji: "stage_fiji",
    present_point_to: "point_to",
    present_caption: "caption",
  };
  const luaExpr = encodeDispatchLua(methodMap[name], validated);
  const response = await runHs(luaExpr);

  if (name === "present_point_to" && response && response.ok === true) {
    await waitForCursorGlide(validated.durationMs, waitFn);
  }

  const isError = !response || response.ok !== true;
  return toToolResult(response ?? { ok: false, error: "No response from presenter." }, isError);
}

function waitForCursorGlide(durationMs, waitFn) {
  return waitFn(durationMs + GLIDE_SETTLE_MS);
}

function waitForPointCompletion(durationMs, flash, waitFn) {
  return waitFn(durationMs + (flash ? RING_FLASH_WAIT_MS : GLIDE_SETTLE_MS));
}

export async function handleJsonRpcMessage(message, deps = {}) {
  if (!message || typeof message !== "object" || message.jsonrpc !== "2.0") {
    return {
      jsonrpc: "2.0",
      id: message?.id ?? null,
      error: { code: -32600, message: "Invalid JSON-RPC request." },
    };
  }

  const isNotification = !Object.prototype.hasOwnProperty.call(message, "id");
  const { id, method, params } = message;
  if (isNotification) {
    return null;
  }

  if (method === "initialize") {
    const requested = params?.protocolVersion;
    const protocolVersion = SUPPORTED_PROTOCOL_VERSIONS.includes(requested)
      ? requested
      : SUPPORTED_PROTOCOL_VERSIONS[0];
    return {
      jsonrpc: "2.0",
      id,
      result: {
        protocolVersion,
        capabilities: { tools: {} },
        serverInfo: SERVER_INFO,
      },
    };
  }

  if (method === "ping") {
    return { jsonrpc: "2.0", id, result: {} };
  }

  if (method === "tools/list") {
    return {
      jsonrpc: "2.0",
      id,
      result: { tools: TOOLS },
    };
  }

  if (method === "tools/call") {
    const toolName = params?.name;
    if (typeof toolName !== "string") {
      return {
        jsonrpc: "2.0",
        id,
        error: { code: -32602, message: "tools/call requires a string params.name." },
      };
    }
    const result = await executeTool(toolName, params?.arguments, deps);
    return { jsonrpc: "2.0", id, result };
  }

  return {
    jsonrpc: "2.0",
    id,
    error: { code: -32601, message: `Method not found: ${String(method)}` },
  };
}

export function startStdioServer(input = process.stdin, output = process.stdout, deps = {}) {
  let buffer = "";
  let pending = Promise.resolve();

  const handleLine = (rawLine) => {
    const line = rawLine.replace(/\r$/, "").trim();
    if (!line) return;

    pending = pending.then(async () => {
      let parsed;
      try {
        parsed = JSON.parse(line);
      } catch {
        output.write(
          JSON.stringify({
            jsonrpc: "2.0",
            id: null,
            error: { code: -32700, message: "Parse error." },
          }) + "\n",
        );
        return;
      }

      try {
        const reply = await handleJsonRpcMessage(parsed, deps);
        if (reply !== null) {
          output.write(JSON.stringify(reply) + "\n");
        }
      } catch (err) {
        if (parsed && typeof parsed === "object" && Object.prototype.hasOwnProperty.call(parsed, "id")) {
          output.write(
            JSON.stringify({
              jsonrpc: "2.0",
              id: parsed.id,
              error: {
                code: -32603,
                message: err instanceof Error ? err.message : String(err),
              },
            }) + "\n",
          );
        }
      }
    });
  };

  input.setEncoding("utf8");
  input.on("data", (chunk) => {
    buffer += chunk;
    let newlineIndex = buffer.indexOf("\n");
    while (newlineIndex !== -1) {
      const line = buffer.slice(0, newlineIndex);
      buffer = buffer.slice(newlineIndex + 1);
      handleLine(line);
      newlineIndex = buffer.indexOf("\n");
    }
  });

  input.on("end", () => {
    if (buffer.trim().length > 0) {
      handleLine(buffer);
      buffer = "";
    }
  });

  return {
    whenIdle: () => pending,
  };
}

const isMain =
  process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);

if (isMain) {
  startStdioServer();
}
