import { FijiMcpBridge } from "./bridge.js";
import { parseConfig } from "./config.js";
import { FijiProcessManager } from "./fiji-process.js";
import { discoverExistingFijiInstallations, resolvePlatformSpec } from "./platform.js";
import { ensureFijiProvisioned, stderrLogger } from "./provisioner.js";

const HELP_TEXT = `fiji-mcp - Standalone Fiji MCP launcher for Fiji AI Connect

Usage:
  fiji-mcp [serve] [options] [-- <fiji-args...>]
  fiji-mcp setup [options]
  fiji-mcp update [options]
  fiji-mcp status [options]
  fiji-mcp headless [options] -- <fiji-cli-args...>

Options:
  --fiji-dir <path>            Use an existing Fiji folder, macOS Fiji.app, or launcher
  --prefer-existing            Try to wrap a discovered local Fiji before downloading
  --data-dir <path>            Managed directory for Fiji, cache, logs, and lock
  --port <port|auto>           Fiji MCP HTTP port (1-65535 or "auto", default: 9090)
  --auto-port                  Let Fiji pick an unused localhost port automatically
  --download-url <url>         Base URL for Fiji-latest archives
  --update-site-name <name>    Update site name (default: Fiji-chat)
  --update-site-url <url>      Update site URL (default: https://sites.imagej.net/Fiji-chat/)
  --auto-install-plugin        Allow installing Fiji AI Connect into an existing local Fiji
  --update                     Run the Fiji updater before starting
  --startup-timeout-ms <ms>    Max wait for Fiji MCP readiness (default: 120000)
  --shutdown-timeout-ms <ms>   Max wait for graceful File > Quit shutdown (default: 15000)
  --fiji-arg <arg>             Extra argument passed to Fiji (repeatable)
  -h, --help                   Show this help text
`;

async function main(): Promise<void> {
  const rawArgs = process.argv.slice(2);
  if (rawArgs.includes("-h") || rawArgs.includes("--help")) {
    process.stdout.write(HELP_TEXT);
    return;
  }

  const config = parseConfig(rawArgs);

  switch (config.command) {
    case "setup":
    case "update": {
      const install = await ensureFijiProvisioned(config, { logger: stderrLogger });
      process.stdout.write(JSON.stringify(install, null, 2) + "\n");
      return;
    }

    case "status": {
      const manager = new FijiProcessManager(config);
      const probe = await manager.probeHealth();
      const discoveredInstallations = discoverExistingFijiInstallations(
        resolvePlatformSpec(),
        { excludeDirs: [config.dataDir] },
      );
      process.stdout.write(
        JSON.stringify(
          {
            portMode: config.portSpec.mode,
            mcpUrl: manager.getMcpUrl(),
            dataDir: config.dataDir,
            fijiDir: config.fijiDir ?? null,
            preferExisting: config.preferExisting,
            probe,
            discoveredInstallations,
          },
          null,
          2,
        ) + "\n",
      );
      return;
    }

    case "headless": {
      const manager = new FijiProcessManager(config);
      const result = await manager.runHeadless({ args: config.headlessArgs });
      if (result.stdout) process.stdout.write(result.stdout);
      if (result.stderr) process.stderr.write(result.stderr);
      process.exitCode = result.timedOut ? 124 : (result.exitCode ?? 1);
      return;
    }

    case "serve": {
      const manager = new FijiProcessManager(config);
      const bridge = new FijiMcpBridge(manager);

      const handleSignal = () => {
        void bridge.shutdown().finally(() => {
          process.exit(0);
        });
      };
      process.once("SIGINT", handleSignal);
      process.once("SIGTERM", handleSignal);

      await bridge.start();
      return;
    }
  }
}

main().catch((error) => {
  stderrLogger.error(error instanceof Error ? error.message : String(error));
  process.exit(1);
});
