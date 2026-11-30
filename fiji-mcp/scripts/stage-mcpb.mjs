import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const rootDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const stageDir = path.join(rootDir, ".mcpb-stage");
const bundleFile = path.join(rootDir, "dist", "fiji-mcp.mjs");

if (!fs.existsSync(bundleFile)) {
  throw new Error(`Missing built bundle at ${bundleFile}. Run 'npm run build' first.`);
}

fs.rmSync(stageDir, { recursive: true, force: true });
fs.mkdirSync(path.join(stageDir, "server"), { recursive: true });

fs.copyFileSync(path.join(rootDir, "manifest.json"), path.join(stageDir, "manifest.json"));
fs.copyFileSync(path.join(rootDir, "LICENSE"), path.join(stageDir, "LICENSE"));
fs.copyFileSync(bundleFile, path.join(stageDir, "server", "fiji-mcp.mjs"));

const iconPath = path.join(rootDir, "icon.png");
if (fs.existsSync(iconPath)) {
  fs.copyFileSync(iconPath, path.join(stageDir, "icon.png"));
}

const readmePath = path.join(rootDir, "README.md");
if (fs.existsSync(readmePath)) {
  fs.copyFileSync(readmePath, path.join(stageDir, "README.md"));
}

console.log(`Staged MCPB directory at ${stageDir}`);
