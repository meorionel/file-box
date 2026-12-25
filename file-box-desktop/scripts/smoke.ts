import { mkdtemp, rm } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
const data = await mkdtemp(path.join(os.tmpdir(), "filebox-executable-"));
const executable = path.resolve("release/bun-linux-x64/filebox");
const child = Bun.spawn([executable], { cwd: "/tmp", env: { ...process.env, FILE_BOX_NO_OPEN: "1", FILE_BOX_DATA_DIR: data, FILE_BOX_HTTP_PORT: "0", FILE_BOX_TCP_PORT: "0" }, stdout: "pipe", stderr: "pipe" });
try {
 const reader = child.stdout.getReader();
 const line = await Promise.race([reader.read(), new Promise<never>((_, reject) => setTimeout(() => reject(new Error("startup timeout")), 10000))]);
 const url = new TextDecoder().decode(line.value).match(/http:\/\/127\.0\.0\.1:\d+/)?.[0];
 if (!url) throw new Error("No listening address");
 for (const route of ["/api/health", "/", "/remote", "/monaco/vs/loader.js"]) {
  const response = await fetch(url + route);
  if (!response.ok) throw new Error(route + ": " + response.status);
  await response.body?.cancel();
 }
 child.kill("SIGTERM");
 if (await child.exited !== 0) throw new Error("unclean shutdown");
 console.log("Compiled executable: HTTP, SPA, Monaco assets, SIGTERM passed from /tmp");
} finally { child.kill(); await child.exited; await rm(data, { recursive: true, force: true }); }
