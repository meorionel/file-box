import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import { FileError } from "../lib/storage.ts";

function json(response, data, status = 200) {
  response.writeHead(status, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" });
  response.end(JSON.stringify(data));
}

export async function remoteHandler(remote, request, response, url) {
  if (url.pathname === "/api/remote/state" && request.method === "GET") return json(response, remote.snapshot());
  if (url.pathname === "/api/remote/events" && request.method === "GET") {
    response.writeHead(200, { "Content-Type": "text/event-stream", "Cache-Control": "no-cache, no-transform", Connection: "keep-alive", "X-Accel-Buffering": "no" });
    const send = () => {
      if (response.writableLength > 1_000_000) return response.destroy();
      response.write(`data: ${JSON.stringify(remote.snapshot())}\n\n`);
    };
    const unsubscribe = remote.subscribe(send);
    const timer = setInterval(() => response.write(": heartbeat\n\n"), 15_000);
    response.once("close", () => { clearInterval(timer); unsubscribe(); });
    send();
    return;
  }
  if (url.pathname === "/api/remote/connect" && request.method === "POST") {
    const chunks = []; let length = 0;
    for await (const chunk of request) {
      length += chunk.length;
      if (length > 16_384) throw new FileError("连接参数过长", 400);
      chunks.push(chunk);
    }
    let config;
    try { config = JSON.parse(Buffer.concat(chunks).toString("utf8")); } catch { throw new FileError("无效的连接参数", 400); }
    if (!config || typeof config !== "object") throw new FileError("无效的连接参数", 400);
    return json(response, await remote.connect(config.url, config.token ?? ""));
  }
  if (url.pathname === "/api/remote/refresh" && request.method === "POST") return json(response, await remote.refresh());
  if (url.pathname === "/api/remote/files" && request.method === "POST") {
    const controller = new AbortController();
    request.once("aborted", () => controller.abort());
    response.once("close", () => controller.abort());
    const upload = new Request(url, { method: "POST", headers: request.headers, body: Readable.toWeb(request), duplex: "half", signal: controller.signal });
    return json(response, await remote.upload(upload), 201);
  }
  const match = /^\/api\/remote\/files\/([a-zA-Z0-9-]{1,80})$/.exec(url.pathname);
  if (match && request.method === "GET") {
    const controller = new AbortController();
    response.once("close", () => controller.abort());
    const download = await remote.download(match[1], controller.signal);
    response.writeHead(download.status, Object.fromEntries(download.headers));
    await pipeline(Readable.fromWeb(download.body), response);
    return;
  }
  if (match && request.method === "DELETE") {
    await remote.delete(match[1]);
    response.writeHead(204); response.end();
    return;
  }
  return json(response, { error: "接口不存在或方法不支持" }, 404);
}
