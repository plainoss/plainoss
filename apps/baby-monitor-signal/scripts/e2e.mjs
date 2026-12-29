#!/usr/bin/env node
// Automated local E2E verification for baby-monitor-signal:
// boots `wrangler dev --local` on an ephemeral port with a temp state dir,
// runs `scripts/smoke.mjs` and `scripts/drop-test.mjs`, then cleans up.

import { spawn } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import net from "node:net";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";

const scriptDir = path.dirname(fileURLToPath(import.meta.url));
const pkgDir = path.resolve(scriptDir, "..");

function getFreePort() {
  return new Promise((resolve, reject) => {
    const srv = net.createServer();
    srv.unref();
    srv.on("error", reject);
    srv.listen(0, "127.0.0.1", () => {
      const addr = srv.address();
      srv.close(() => resolve(addr.port));
    });
  });
}

function runNodeScript(scriptPath, args, env) {
  return new Promise((resolve, reject) => {
    const child = spawn(process.execPath, [scriptPath, ...args], {
      cwd: pkgDir,
      stdio: "inherit",
      env: { ...process.env, ...env },
    });
    child.on("error", reject);
    child.on("exit", (code, signal) => {
      if (code === 0) resolve();
      else
        reject(
          new Error(
            `${path.basename(scriptPath)} exited with code=${code} signal=${signal}`,
          ),
        );
    });
  });
}

async function waitForHealth(baseUrl, timeoutMs = 30_000) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const res = await fetch(`${baseUrl}/v1/health`);
      if (res.ok) {
        const json = await res.json();
        if (json?.ok === true) return;
      }
    } catch {
      // Server still booting
    }
    await new Promise((r) => setTimeout(r, 300));
  }
  throw new Error(
    `wrangler dev did not become healthy at ${baseUrl} within ${timeoutMs}ms`,
  );
}

async function main() {
  const port = await getFreePort();
  const baseUrl = `http://127.0.0.1:${port}`;
  const stateDir = mkdtempSync(path.join(os.tmpdir(), "bm-signal-e2e-"));
  const wranglerBin = path.join(pkgDir, "node_modules", ".bin", "wrangler");

  console.log(`Starting wrangler dev at ${baseUrl} (state=${stateDir})`);
  const server = spawn(
    wranglerBin,
    [
      "dev",
      "--local",
      "--port",
      String(port),
      "--ip",
      "127.0.0.1",
      "--persist-to",
      stateDir,
      "--show-interactive-dev-session=false",
    ],
    {
      cwd: pkgDir,
      stdio: ["ignore", "pipe", "pipe"],
      env: { ...process.env, CI: "1" },
    },
  );

  let serverLogs = "";
  server.stdout.on("data", (chunk) => {
    serverLogs += chunk.toString();
  });
  server.stderr.on("data", (chunk) => {
    serverLogs += chunk.toString();
  });

  try {
    await waitForHealth(baseUrl);
    console.log("Running smoke.mjs against local wrangler dev...");
    await runNodeScript(path.join(scriptDir, "smoke.mjs"), [baseUrl], {});
    console.log("Running drop-test.mjs against local wrangler dev...");
    await runNodeScript(path.join(scriptDir, "drop-test.mjs"), [baseUrl], {});
    console.log("baby-monitor-signal local E2E passed.");
  } catch (err) {
    console.error("wrangler dev logs:\n" + serverLogs);
    throw err;
  } finally {
    server.kill("SIGTERM");
    await new Promise((resolve) => {
      const timer = setTimeout(() => {
        server.kill("SIGKILL");
        resolve();
      }, 3000);
      server.once("exit", () => {
        clearTimeout(timer);
        resolve();
      });
    });
    rmSync(stateDir, { recursive: true, force: true });
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
