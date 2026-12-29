import { test, expect } from "bun:test";
import { mkdtemp, mkdir, rm, writeFile, readFile } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { createApp } from "../src/server/app";
import { initializeDatabase, importLegacy, persistentDeviceId } from "../src/server/database";
import { useDatabase } from "../src/server/lib/storage";
import { PeerNode } from "../src/server/peer/node.mjs";
import { RemoteService } from "../src/server/remote/service.mjs";

test("device identity persists across restarts for Android catalog reconciliation", async () => {
 const dir = await mkdtemp(path.join(os.tmpdir(), "filebox-identity-"));
 try {
  const db = await initializeDatabase(dir, path.join(dir, "files"));
  const id = persistentDeviceId(db);
  expect(persistentDeviceId(db)).toBe(id);
  const first = new PeerNode({ discovery: false, deviceId: id });
  db.close();
  const reopened = await initializeDatabase(dir, path.join(dir, "files"));
  try {
   const second = new PeerNode({ discovery: false, deviceId: persistentDeviceId(reopened) });
   expect(second.name).toBe(first.name);
   expect(second.name.endsWith(id)).toBe(true);
   expect(Buffer.byteLength(second.name)).toBeLessThanOrEqual(63);
  } finally { reopened.close(); }
 } finally { await rm(dir, { recursive: true, force: true }); }
});

test("desktop HTTP streams, SSE, SQLite persistence, SPA and guards", async () => {
 const dir = await mkdtemp(path.join(os.tmpdir(), "filebox-desktop-"));
 const storage = path.join(dir, "files");
 process.env.FILE_BOX_STORAGE_DIR = storage;
 const db = await initializeDatabase(dir, storage);
 useDatabase(db);
 const peer = await new PeerNode({ discovery: false, host: "127.0.0.1" }).start();
 const remote = await new RemoteService({ configPath: path.join(dir, "server.json") }).initialize();
 await mkdir(path.join(dir, "ui"));
 await writeFile(path.join(dir, "ui/index.html"), "<html>File Box</html>");
 const { app, closeStreams } = createApp(peer, remote, path.join(dir, "ui"));
 const server = Bun.serve({ hostname: "127.0.0.1", port: 0, idleTimeout: 0, fetch: app.fetch });
 const url = `http://127.0.0.1:${server.port}`;
 try {
  expect((await fetch(url + "/api/health")).status).toBe(200);
  expect((await fetch(url + "/remote")).status).toBe(200);
  expect((await fetch(url + "/missing.js")).status).toBe(404);
  expect((await fetch(url + "/api/files", { headers: { Origin: "https://evil.test" } })).status).toBe(403);
  expect((await app.request("http://evil.test/api/files")).status).toBe(403);
  const events = await fetch(url + "/api/events");
  const reader = events.body!.getReader();
  expect(new TextDecoder().decode((await reader.read()).value)).toContain("data:");
  const response = await fetch(url + "/api/files?name=" + encodeURIComponent("中文😀.txt"), { method: "POST", headers: { "x-file-size": "3" }, body: "abc" });
  expect(response.status).toBe(201);
  const file = await response.json() as any;
  expect(new TextDecoder().decode((await reader.read()).value)).toContain("中文😀");
  expect(await (await fetch(url + "/api/files/" + file.id)).text()).toBe("abc");
  expect(db.query("SELECT * FROM files").all().length).toBe(1);
  closeStreams(); await reader.cancel();
  expect((await fetch(url + "/api/files/" + file.id + "?peer=phone", { method: "DELETE" })).status).toBe(403);
  // Feed a large file incrementally rather than creating a whole payload in memory.
  let remaining = 12 * 1024 * 1024;
  const large = new ReadableStream({ pull(c) { if (!remaining) { c.close(); return; } const chunk = new Uint8Array(Math.min(65536, remaining)); remaining -= chunk.length; c.enqueue(chunk); } });
  expect((await fetch(url + "/api/files?name=large.bin", { method: "POST", headers: { "x-file-size": String(12 * 1024 * 1024) }, body: large })).status).toBe(201);
  useDatabase(); db.close();
  const reopened = await initializeDatabase(dir, storage); useDatabase(reopened);
  expect(reopened.query("SELECT * FROM files").all().length).toBe(2);
  expect((await fetch(url + "/api/files/" + file.id, { method: "DELETE" })).status).toBe(204);
  useDatabase(); reopened.close();
 } finally {
  closeStreams(); await server.stop(true); remote.close(); await peer.stop(); useDatabase();
  delete process.env.FILE_BOX_STORAGE_DIR; await rm(dir, { recursive: true, force: true });
 }
});
test("legacy import preserves originals and existing destinations", async () => {
 const dir = await mkdtemp(path.join(os.tmpdir(), "filebox-import-"));
 try {
  const from = path.join(dir, "legacy"), to = path.join(dir, "files"); await mkdir(from); await mkdir(to);
  const id = "00000000-0000-4000-8000-000000000001";
  await writeFile(path.join(from, id + ".json"), JSON.stringify({ id }));
  await writeFile(path.join(from, id + ".bin"), "original");
  await importLegacy(to, from); await importLegacy(to, from);
  expect(await readFile(path.join(to, id + ".bin"), "utf8")).toBe("original");
  expect(await readFile(path.join(from, id + ".bin"), "utf8")).toBe("original");
 } finally { await rm(dir, { recursive: true, force: true }); }
});
