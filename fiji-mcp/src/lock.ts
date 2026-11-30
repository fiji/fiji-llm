import fs from "node:fs";
import path from "node:path";

interface LockPayload {
  pid: number;
  createdAt: string;
}

const DEFAULT_POLL_MS = 250;
const DEFAULT_WAIT_TIMEOUT_MS = 10 * 60_000;

/**
 * Acquires an exclusive filesystem lockfile to serialize concurrent Fiji
 * provisioning across multiple MCP clients, recovering automatically from
 * dead-process stale locks.
 */
export async function withFileLock<T>(
  lockPath: string,
  fn: () => Promise<T>,
  options: { timeoutMs?: number; pollMs?: number } = {},
): Promise<T> {
  const timeoutMs = options.timeoutMs ?? DEFAULT_WAIT_TIMEOUT_MS;
  const pollMs = options.pollMs ?? DEFAULT_POLL_MS;
  fs.mkdirSync(path.dirname(lockPath), { recursive: true });

  const deadline = Date.now() + timeoutMs;
  let fd: number | null = null;

  while (fd === null) {
    try {
      fd = fs.openSync(lockPath, "wx");
      const payload: LockPayload = {
        pid: process.pid,
        createdAt: new Date().toISOString(),
      };
      fs.writeFileSync(fd, JSON.stringify(payload), "utf8");
    } catch (error) {
      const code = (error as NodeJS.ErrnoException).code;
      if (code !== "EEXIST") throw error;

      if (isStaleLock(lockPath)) {
        try {
          fs.unlinkSync(lockPath);
        } catch (unlinkErr) {
          if ((unlinkErr as NodeJS.ErrnoException).code !== "ENOENT") {
            throw unlinkErr;
          }
        }
        continue;
      }

      if (Date.now() >= deadline) {
        throw new Error(
          `Timed out after ${timeoutMs}ms waiting for Fiji provisioning lock at ${lockPath}`,
        );
      }
      await sleep(pollMs);
    }
  }

  try {
    return await fn();
  } finally {
    try {
      fs.closeSync(fd);
    } catch {
    }
    try {
      fs.unlinkSync(lockPath);
    } catch {
    }
  }
}

function isStaleLock(lockPath: string): boolean {
  try {
    const raw = fs.readFileSync(lockPath, "utf8").trim();
    if (!raw) return false;
    const parsed = JSON.parse(raw) as Partial<LockPayload>;
    if (typeof parsed.pid !== "number" || !Number.isInteger(parsed.pid)) {
      return true;
    }
    return !isProcessAlive(parsed.pid);
  } catch {
    return false;
  }
}

function isProcessAlive(pid: number): boolean {
  if (pid <= 0) return false;
  try {
    process.kill(pid, 0);
    return true;
  } catch (error) {
    const code = (error as NodeJS.ErrnoException).code;
    return code === "EPERM";
  }
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}
