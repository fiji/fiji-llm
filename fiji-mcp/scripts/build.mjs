import esbuild from "esbuild";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const rootDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const outFile = path.join(rootDir, "dist", "fiji-mcp.mjs");

fs.mkdirSync(path.dirname(outFile), { recursive: true });

await esbuild.build({
  entryPoints: [path.join(rootDir, "src", "cli.ts")],
  bundle: true,
  platform: "node",
  target: "node20",
  format: "esm",
  outfile: outFile,
  banner: {
    js: [
      "#!/usr/bin/env node",
      "import { createRequire as __fijiMcpCreateRequire } from 'node:module';",
      "const require = __fijiMcpCreateRequire(import.meta.url);",
    ].join("\n"),
  },
  sourcemap: false,
  minify: false,
});

fs.chmodSync(outFile, 0o755);
console.log(`Built ${outFile}`);
