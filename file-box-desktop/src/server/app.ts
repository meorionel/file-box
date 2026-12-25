import { Hono } from "hono";
import path from "node:path";
import { realpath, stat } from "node:fs/promises";
import { FileError, MAX_UPLOAD_BYTES } from "./lib/storage";
export function createApp(peer: any, remote: any, assets: string) {
 const app = new Hono();
 const streams = new Set<() => void>();
 app.use("*", async (c, next) => {
  const url = new URL(c.req.url);
  if (!["localhost", "127.0.0.1", "[::1]"].includes(url.hostname)) return c.json({ error: "仅允许本机访问" }, 403);
  const origin = c.req.header("origin");
  if ((origin && origin !== url.origin) || c.req.header("sec-fetch-site") === "cross-site") return c.json({ error: "不允许跨站访问" }, 403);
  c.header("X-Content-Type-Options", "nosniff"); c.header("Cache-Control", "no-store");
  await next();
 });
 app.onError((e, c) => c.json({ error: e instanceof FileError ? e.message : "操作失败，请检查连接和存储权限" }, (e instanceof FileError ? e.status : 500) as any));
 const jsonBody = async (r: Request, max: number) => {
  const reader = r.body?.getReader(); let size = 0; const chunks = [];
  if (reader) try { while (true) { const part = await reader.read(); if (part.done) break; size += part.value.length; if (size > max) { await reader.cancel(); throw new FileError("参数过长", 400); } chunks.push(part.value); } } finally { reader.releaseLock(); }
  try { return JSON.parse(Buffer.concat(chunks).toString()); } catch { throw new FileError("无效参数", 400); }
 };
 const events = (r: Request, source: any, isRemote = false) => {
  let clean = () => {};
  const body = new ReadableStream({
   start(controller) {
    const encoder = new TextEncoder();
    const send = () => { if ((controller.desiredSize ?? 0) <= 0) { clean(); return; } controller.enqueue(encoder.encode("data: " + JSON.stringify(source.snapshot()) + "\n\n")); };
    const timer = setInterval(() => controller.enqueue(encoder.encode(": heartbeat\n\n")), 15000);
    let off = () => {};
    clean = () => { clearInterval(timer); off(); streams.delete(clean); r.signal.removeEventListener("abort", clean); try { controller.close(); } catch {} };
    streams.add(clean); r.signal.addEventListener("abort", clean, { once: true });
    off = isRemote ? source.subscribe(send) : (source.on("change", send), () => source.off("change", send));
    send();
    if (r.signal.aborted) clean();
   }, cancel() { clean(); }
  });
  return new Response(body, { headers: { "Content-Type": "text/event-stream", "Cache-Control": "no-cache", "X-Accel-Buffering": "no" } });
 };
 app.get("/api/health", c => c.json({ ok: true }));
 app.get("/api/events", c => events(c.req.raw, peer));
 app.get("/api/files", c => c.json({ ...peer.snapshot(), maxUploadBytes: MAX_UPLOAD_BYTES }));
 app.post("/api/files", async c => c.json(await peer.upload(c.req.raw), 201));
 app.get("/api/files/:id", c => peer.download(c.req.query("peer"), c.req.param("id"), c.req.raw.signal));
 app.delete("/api/files/:id", async c => { if (c.req.query("peer")) throw new FileError("只能移除本机共享文件", 403); await peer.delete(c.req.param("id")); return c.body(null, 204); });
 app.post("/api/peers", async c => {
  const data = await jsonBody(c.req.raw, 4096);
  const ip = typeof data.host === "string" && /^\d{1,3}(?:\.\d{1,3}){3}$/.test(data.host) ? data.host.split(".").map(Number) : [];
  if (ip.length !== 4 || ip.some((x: number) => x > 255) || !(ip[0] === 10 || ip[0] === 192 && ip[1] === 168 || ip[0] === 172 && ip[1] >= 16 && ip[1] <= 31) || !Number.isInteger(data.port) || data.port < 1 || data.port > 65535) throw new FileError("请输入有效的局域网 IPv4 地址和 TCP 端口", 400);
  const name = `手动连接 ${data.host}:${data.port}`; peer.addPeer({ ...data, name, manual: true }); return c.json({ name }, 201);
 });
 app.delete("/api/peers", c => { peer.removePeer(c.req.query("name")); return c.json({ ok: true }); });
 app.get("/api/remote/state", c => c.json(remote.snapshot()));
 app.get("/api/remote/events", c => events(c.req.raw, remote, true));
 app.post("/api/remote/connect", async c => { const data = await jsonBody(c.req.raw, 16384); return c.json(await remote.connect(data.url, data.token ?? "")); });
 app.post("/api/remote/refresh", async c => c.json(await remote.refresh()));
 app.post("/api/remote/files", async c => c.json(await remote.upload(c.req.raw), 201));
 app.get("/api/remote/files/:id", c => remote.download(c.req.param("id"), c.req.raw.signal));
 app.delete("/api/remote/files/:id", async c => { await remote.delete(c.req.param("id")); return c.body(null, 204); });
 app.all("/api/*", c => c.json({ error: "接口不存在或方法不支持" }, 404));
 app.get("*", async c => {
  let pathname: string; try { pathname = decodeURIComponent(new URL(c.req.url).pathname); } catch { return c.notFound(); }
  const base = await realpath(assets);
  const target = path.resolve(base, "." + pathname);
  if (!target.startsWith(base + path.sep) && target !== base) return c.notFound();
  try { const resolved = await realpath(target); if (resolved !== base && !resolved.startsWith(base + path.sep)) return c.notFound(); const file = Bun.file(resolved); if ((await stat(resolved)).isFile()) return new Response(file); } catch {}
  if (pathname !== "/" && pathname !== "/remote") return c.notFound();
  return new Response(Bun.file(path.join(base, "index.html")));
 });
 return { app, closeStreams() { for (const close of streams) close(); } };
}
