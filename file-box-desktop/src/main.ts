import path from "node:path";
import { readdir, readFile, copyFile, appendFile } from "node:fs/promises";
import { configuration } from "./server/config";
import { initializeDatabase, importLegacy, persistentDeviceId } from "./server/database";
import { useDatabase } from "./server/lib/storage";
import { PeerNode } from "./server/peer/node.mjs";
import { RemoteService } from "./server/remote/service.mjs";
import { createApp } from "./server/app";
import { openBrowser, shouldOpenBrowser } from "./platform/launch";
import { startWindowsTray } from "./platform/windows-tray";
import { startLinuxTray } from "./platform/linux-tray";
const dataOption = process.argv.indexOf("--data-dir");
if (dataOption >= 0) {
 if (!process.argv[dataOption + 1]) throw new Error("缺少数据目录");
 process.env.FILE_BOX_DATA_DIR = process.argv[dataOption + 1];
}
const config = await configuration();
process.env.FILE_BOX_STORAGE_DIR = config.storage;
let db: Awaited<ReturnType<typeof initializeDatabase>> | undefined;
let peer: PeerNode | undefined, remote: RemoteService | undefined;
let server: ReturnType<typeof Bun.serve> | undefined;
let ui: ReturnType<typeof createApp> | undefined;
let vite: any;
let tray: { stop(): Promise<void> } | undefined;
let closing: Promise<void> | undefined;
const close = () => closing ??= (async () => {
 await tray?.stop();
 ui?.closeStreams();
 await server?.stop(true);
 await peer?.stop();
 remote?.close();
 await peer?.mutation;
 await remote?.operations;
 await vite?.close();
 useDatabase(); db?.close();
})();
try {
 // Reserve the loopback management port before opening shared data or starting discovery.
 server = Bun.serve({ hostname: "127.0.0.1", port: config.httpPort, idleTimeout: 0, fetch: req => ui ? ui.app.fetch(req) : new Response("Starting", { status: 503 }) });
 db = await initializeDatabase(config.data, config.storage);
 for (const legacy of [path.resolve("../file-box-web/.data/files"), path.resolve(".data/files")]) await importLegacy(config.storage, legacy);
 try { await copyFile(path.resolve("../file-box-web/.data/server.json"), path.join(config.data, "server.json"), 1); } catch (e) { if (!["ENOENT", "EEXIST"].includes((e as NodeJS.ErrnoException).code || "")) throw e; }
 // Import sidecar metadata once; SQLite becomes authoritative for all mutations.
 if (!db.query("SELECT 1 FROM migrations WHERE name = 'sidecars'").get()) {
  for (const name of await readdir(config.storage)) if (/^[0-9a-f-]{36}\.json$/.test(name)) {
   const file = JSON.parse(await readFile(path.join(config.storage, name), "utf8"));
   if (file.id + ".json" !== name) throw new Error("无效文件索引");
   db.query("INSERT OR IGNORE INTO files VALUES (?, ?)").run(file.id, JSON.stringify(file));
  }
  db.query("INSERT INTO migrations VALUES (?)").run("sidecars");
 }
 useDatabase(db);
 peer = new PeerNode({ port: config.tcpPort, deviceId: persistentDeviceId(db) });
 await peer.start();
 const persistDevices = () => { for (const device of peer!.snapshot().peers) db!.query("INSERT OR REPLACE INTO devices VALUES (?, ?)").run(device.name, JSON.stringify(device)); };
 peer.on("change", persistDevices);
 remote = await new RemoteService({ configPath: path.join(config.data, "server.json"), allowHttp: process.argv.includes("--dev") }).initialize();
 const compiled = !process.execPath.endsWith("bun") && !process.execPath.endsWith("bun.exe");
 const assets = process.env.FILE_BOX_ASSETS_DIR || (compiled ? path.join(path.dirname(process.execPath), "client") : path.join(import.meta.dir, "../dist/client"));
 ui = createApp(peer, remote, assets);
 if (process.argv.includes("--dev")) {
  const { prepareIcons } = await import("../scripts/icons");
  await prepareIcons();
  await import("../scripts/prepare-monaco.mjs");
  const { createServer } = await import("vite");
  vite = await createServer({ server: { host: "127.0.0.1", port: 5173, strictPort: true, proxy: { "/api": `http://127.0.0.1:${server.port}` } } });
  await vite.listen();
 }
 const address = `http://127.0.0.1:${vite ? 5173 : server.port}`;
 console.log(`File Box: ${address}`);
 if (process.platform === "win32" && compiled) {
  tray = await startWindowsTray({
   icon: path.join(path.dirname(process.execPath), "assets", "filebox.ico"),
   data: config.data,
   onOpen: () => openBrowser(address),
   onExit: () => { void close().then(() => process.exit(0)); },
  });
 }
 if (process.platform === "linux" && compiled && process.env.FILE_BOX_NO_TRAY !== "1") {
  try {
   tray = await startLinuxTray({
    assets: path.join(path.dirname(process.execPath), "assets"),
    executable: process.execPath, data: config.data,
    onOpen: () => openBrowser(address),
    onExit: () => { void close().then(() => process.exit(0)); },
   });
  } catch { console.warn("Linux 托盘不可用，请检查桌面 D-Bus 与状态栏托盘支持；文件服务继续运行。"); }
 }
 if (shouldOpenBrowser()) openBrowser(address);
 for (const signal of ["SIGINT", "SIGTERM"] as const) process.on(signal, () => { void close().then(() => process.exit(0)); });
} catch {
 await close();
 const message = "File Box 启动失败：请检查端口占用、配置、数据目录权限及 Windows PowerShell 托盘。";
 console.error(message);
 if (process.platform === "win32") await appendFile(path.join(config.data, "startup-error.log"), new Date().toISOString() + " " + message + "\n").catch(() => {});

 process.exitCode = 1;
}
