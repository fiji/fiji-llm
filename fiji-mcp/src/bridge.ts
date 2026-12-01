import { StreamableHTTPClientTransport } from "@modelcontextprotocol/sdk/client/streamableHttp.js";
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import type { Transport } from "@modelcontextprotocol/sdk/shared/transport.js";
import type {
  JSONRPCMessage,
  JSONRPCRequest,
  JSONRPCResultResponse,
  RequestId,
  Tool,
} from "@modelcontextprotocol/sdk/types.js";
import type { FijiProcessManager, HealthProbeResult } from "./fiji-process.js";
import { META_TOOLS, executeMetaTool, isMetaTool } from "./meta-tools.js";
import { stderrLogger } from "./provisioner.js";
import type { Logger } from "./types.js";

export interface BridgeOptions {
  clientTransport?: Transport;
  createUpstreamTransport?: (mcpUrl: string) => Transport;
  logger?: Logger;
}

/**
 * Transparent transport-level MCP proxy between a local MCP client transport
 * (stdio) and Fiji's localhost Streamable HTTP MCP server.
 *
 * All Fiji tools pass directly between transports without duplicating schemas
 * or transforming tool payloads. Only fiji-mcp supervisor meta-tools and
 * post-restart upstream session re-initialization are handled locally.
 */
export class FijiMcpBridge {
  private readonly processManager: FijiProcessManager;
  private readonly clientTransport: Transport;
  private readonly createUpstreamTransport: (mcpUrl: string) => Transport;
  private readonly logger: Logger;

  private upstream: Transport | null = null;
  private savedInitializeParams: Record<string, unknown> | null = null;
  private readonly pendingInitIds = new Set<RequestId>();
  private readonly pendingToolsListIds = new Set<RequestId>();
  private internalHandshake: {
    id: string;
    resolve: (protocolVersion?: string) => void;
    reject: (err: Error) => void;
  } | null = null;
  private reconnectPromise: Promise<void> | null = null;
  private handshakeCounter = 0;
  private closed = false;

  constructor(processManager: FijiProcessManager, options: BridgeOptions = {}) {
    this.processManager = processManager;
    this.clientTransport = options.clientTransport ?? new StdioServerTransport();
    this.createUpstreamTransport =
      options.createUpstreamTransport ??
      ((url) => new StreamableHTTPClientTransport(new URL(url)));
    this.logger = options.logger ?? stderrLogger;
  }

  /**
   * Ensures Fiji is running, connects upstream Streamable HTTP, and begins
   * forwarding MCP messages.
   */
  async start(): Promise<void> {
    const ownership = await this.processManager.ensureRunning();
    if (ownership.kind === "stopped") {
      throw new Error("Fiji failed to start before MCP bridge initialization.");
    }

    await this.attachUpstream(ownership.url);

    this.clientTransport.onmessage = (message) => {
      void this.handleClientMessage(message);
    };
    this.clientTransport.onerror = (error) => {
      this.logger.error(`Client transport error: ${error.message}`);
    };
    this.clientTransport.onclose = () => {
      void this.shutdown();
    };

    await this.clientTransport.start();
  }

  /**
   * Closes transports and requests graceful shutdown (File > Quit) if fiji-mcp
   * started the Fiji process itself. Leaves externally started Fiji instances running.
   */
  async shutdown(): Promise<void> {
    if (this.closed) return;
    this.closed = true;

    await this.closeUpstream();

    if (this.processManager.getOwnership().kind === "managed") {
      const result = await this.processManager.gracefulShutdown();
      if (result.status !== "stopped" && result.status !== "already_stopped") {
        this.logger.warn(result.message);
      }
    }

    try {
      await this.clientTransport.close();
    } catch {
    }
  }

  private async attachUpstream(mcpUrl: string): Promise<void> {
    const transport = this.createUpstreamTransport(mcpUrl);
    transport.onmessage = (message) => {
      void this.handleUpstreamMessage(message, transport);
    };
    transport.onerror = (error) => {
      this.logger.warn(`Upstream Fiji HTTP transport error: ${error.message}`);
    };
    transport.onclose = () => {
      if (this.upstream === transport) {
        this.upstream = null;
      }
    };
    await transport.start();
    this.upstream = transport;
  }

  private async closeUpstream(): Promise<void> {
    const current = this.upstream;
    this.upstream = null;
    if (!current) return;
    current.onerror = undefined;
    current.onclose = undefined;
    try {
      await current.close();
    } catch {
    }
  }

  private async reconnectUpstreamWithHandshake(mcpUrl: string): Promise<void> {
    await this.closeUpstream();
    await this.attachUpstream(mcpUrl);

    if (!this.savedInitializeParams || !this.upstream) {
      return;
    }

    const handshakeId = `__fiji_mcp_reinit_${++this.handshakeCounter}`;
    const protocolVersion = await new Promise<string | undefined>((resolve, reject) => {
      const timer = setTimeout(() => {
        if (this.internalHandshake?.id === handshakeId) {
          this.internalHandshake = null;
        }
        reject(new Error("Timed out re-initializing MCP session after Fiji restart."));
      }, 15_000);

      this.internalHandshake = {
        id: handshakeId,
        resolve: (version) => {
          clearTimeout(timer);
          resolve(version);
        },
        reject: (err) => {
          clearTimeout(timer);
          reject(err);
        },
      };

      const initRequest: JSONRPCRequest = {
        jsonrpc: "2.0",
        id: handshakeId,
        method: "initialize",
        params: this.savedInitializeParams ?? {},
      };
      this.upstream!.send(initRequest).catch((err) => {
        clearTimeout(timer);
        if (this.internalHandshake?.id === handshakeId) {
          this.internalHandshake = null;
        }
        reject(err instanceof Error ? err : new Error(String(err)));
      });
    });

    if (protocolVersion) {
      this.upstream.setProtocolVersion?.(protocolVersion);
    }
    await this.upstream.send({
      jsonrpc: "2.0",
      method: "notifications/initialized",
    });
  }

  private async reconnectUpstream(mcpUrl: string, skipHandshake: boolean): Promise<void> {
    if (skipHandshake) {
      await this.closeUpstream();
      await this.attachUpstream(mcpUrl);
      return;
    }
    if (!this.reconnectPromise) {
      this.reconnectPromise = this.reconnectUpstreamWithHandshake(mcpUrl).finally(() => {
        this.reconnectPromise = null;
      });
    }
    await this.reconnectPromise;
  }

  private async handleClientMessage(message: JSONRPCMessage): Promise<void> {
    if (isJsonRpcRequest(message)) {
      if (message.method === "initialize") {
        this.savedInitializeParams =
          (message.params as Record<string, unknown> | undefined) ?? {};
        this.pendingInitIds.add(message.id);
        await this.forwardToUpstream(message);
        return;
      }

      if (message.method === "tools/list") {
        if (!this.upstream) {
          const probe = await this.processManager.syncOwnership();
          const mcpUrl = this.processManager.getMcpUrl();
          if (isProbeReady(probe) && mcpUrl !== null) {
            try {
              await this.reconnectUpstream(mcpUrl, false);
            } catch (error) {
              this.logger.warn(
                `Failed to reconnect to Fiji MCP server before listing tools: ${(error as Error).message}`,
              );
            }
          }
        }
        if (!this.upstream) {
          await this.clientTransport.send({
            jsonrpc: "2.0",
            id: message.id,
            result: { tools: [...META_TOOLS] },
          });
          return;
        }
        this.pendingToolsListIds.add(message.id);
        await this.forwardToUpstream(message);
        return;
      }

      if (message.method === "tools/call") {
        const params = (message.params ?? {}) as {
          name?: unknown;
          arguments?: unknown;
        };
        if (typeof params.name === "string" && isMetaTool(params.name)) {
          const toolArgs =
            params.arguments && typeof params.arguments === "object"
              ? (params.arguments as Record<string, unknown>)
              : {};
          const result = await executeMetaTool(
            params.name,
            toolArgs,
            this.processManager,
            {
              onBeforeRestart: () => this.closeUpstream(),
              onAfterRestart: (url) => this.reconnectUpstreamWithHandshake(url),
              onAfterShutdown: () => this.closeUpstream(),
            },
          );
          await this.clientTransport.send({
            jsonrpc: "2.0",
            id: message.id,
            result,
          });
          return;
        }
      }
    }

    await this.forwardToUpstream(message);
  }

  private async forwardToUpstream(message: JSONRPCMessage): Promise<void> {
    const isInit = isJsonRpcRequest(message) && message.method === "initialize";

    if (!this.upstream) {
      const probe = await this.processManager.syncOwnership();
      const mcpUrl = this.processManager.getMcpUrl();
      if (isProbeReady(probe) && mcpUrl !== null) {
        try {
          await this.reconnectUpstream(mcpUrl, isInit);
        } catch (error) {
          await this.sendForwardError(
            message,
            `Failed to reconnect to Fiji MCP server: ${(error as Error).message}`,
          );
          return;
        }
      } else {
        await this.sendForwardError(
          message,
          "Fiji MCP server is not running. Call fiji_app_restart to launch Fiji.",
        );
        return;
      }
    }

    const currentUpstream = this.upstream;
    if (!currentUpstream) {
      await this.sendForwardError(
        message,
        "Fiji MCP server is not running. Call fiji_app_restart to launch Fiji.",
      );
      return;
    }

    try {
      await currentUpstream.send(message);
    } catch (error) {
      const probe = await this.processManager.syncOwnership();
      const mcpUrl = this.processManager.getMcpUrl();
      if (isProbeReady(probe) && mcpUrl !== null) {
        try {
          await this.reconnectUpstream(mcpUrl, isInit);
          const reconnectedUpstream = this.upstream;
          if (!reconnectedUpstream) {
            throw new Error("Upstream transport closed before retry.");
          }
          await reconnectedUpstream.send(message);
          return;
        } catch (retryError) {
          await this.sendForwardError(
            message,
            `Failed to forward request to Fiji MCP server after reconnecting: ${(retryError as Error).message}`,
          );
          return;
        }
      }

      if (probe.kind === "not_running") {
        await this.closeUpstream();
        await this.sendForwardError(
          message,
          "Fiji MCP server is not running. Call fiji_app_restart to launch Fiji.",
        );
        return;
      }

      await this.sendForwardError(
        message,
        `Failed to forward request to Fiji MCP server: ${(error as Error).message}`,
      );
    }
  }

  private async sendForwardError(
    message: JSONRPCMessage,
    errorMessage: string,
  ): Promise<void> {
    if (isJsonRpcRequest(message)) {
      this.pendingInitIds.delete(message.id);
      this.pendingToolsListIds.delete(message.id);
      await this.clientTransport.send({
        jsonrpc: "2.0",
        id: message.id,
        error: {
          code: -32000,
          message: errorMessage,
        },
      });
    } else {
      this.logger.warn(errorMessage);
    }
  }

  private async handleUpstreamMessage(
    message: JSONRPCMessage,
    sourceTransport: Transport,
  ): Promise<void> {
    if (
      isJsonRpcResultResponse(message) &&
      this.internalHandshake &&
      this.internalHandshake.id === message.id
    ) {
      const handshake = this.internalHandshake;
      this.internalHandshake = null;
      const version =
        typeof message.result?.protocolVersion === "string"
          ? message.result.protocolVersion
          : undefined;
      handshake.resolve(version);
      return;
    }

    if (
      isJsonRpcError(message) &&
      this.internalHandshake &&
      this.internalHandshake.id === message.id
    ) {
      const handshake = this.internalHandshake;
      this.internalHandshake = null;
      handshake.reject(
        new Error(message.error.message || "Upstream initialize failed after restart"),
      );
      return;
    }

    if (isJsonRpcResultResponse(message)) {
      if (this.pendingInitIds.delete(message.id)) {
        if (typeof message.result?.protocolVersion === "string") {
          sourceTransport.setProtocolVersion?.(message.result.protocolVersion);
        }
        await this.clientTransport.send(message);
        return;
      }

      if (this.pendingToolsListIds.delete(message.id)) {
        const upstreamTools = Array.isArray(message.result?.tools)
          ? (message.result.tools as Tool[])
          : [];
        const existingNames = new Set(upstreamTools.map((tool) => tool.name));
        const mergedTools = [
          ...upstreamTools,
          ...META_TOOLS.filter((tool) => !existingNames.has(tool.name)),
        ];
        await this.clientTransport.send({
          ...message,
          result: {
            ...message.result,
            tools: mergedTools,
          },
        });
        return;
      }
    }

    await this.clientTransport.send(message);
  }
}

function isProbeReady(probe: HealthProbeResult): boolean {
  return (probe.kind === "fiji" && probe.health.ready) || probe.kind === "legacy_fiji";
}

function isJsonRpcRequest(message: JSONRPCMessage): message is JSONRPCRequest {
  return (
    "method" in message &&
    typeof message.method === "string" &&
    "id" in message &&
    message.id !== undefined
  );
}

function isJsonRpcResultResponse(
  message: JSONRPCMessage,
): message is JSONRPCResultResponse {
  return "id" in message && message.id !== undefined && "result" in message;
}

function isJsonRpcError(
  message: JSONRPCMessage,
): message is { jsonrpc: "2.0"; id: RequestId; error: { code: number; message: string } } {
  return "id" in message && message.id !== undefined && "error" in message;
}
