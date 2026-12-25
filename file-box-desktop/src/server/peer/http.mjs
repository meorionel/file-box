import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import { remoteHandler } from "../remote/http.mjs";
import { FileError, MAX_UPLOAD_BYTES } from "../lib/storage.ts";

function guard(request) {
  const host = request.headers.host;
  if (!host || !["localhost", "127.0.0.1", "[::1]"].includes(new URL(`http://${host}`).hostname)) throw new FileError("请通过本机 localhost 地址访问适配器", 403);
  const origin = request.headers.origin;
  if (origin) {
    try {
      if (new URL(origin).host === host) return;
    } catch { /* Invalid/opaque origins are rejected. */ }
    throw new FileError("不允许跨站访问本机适配器", 403);
  }
  if (request.headers["sec-fetch-site"] === "cross-site") throw new FileError("不允许跨站访问本机适配器", 403);
}

function json(response, data, status = 200) {
  response.writeHead(status, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" });
  response.end(JSON.stringify(data));
}

export function apiHandler(peer, remote = null) {
  return async (request, response) => {
    try {
      guard(request);
      const url = new URL(request.url, `http://${request.headers.host}`);
      if (remote && url.pathname.startsWith("/api/remote/")) return await remoteHandler(remote, request, response, url);
      if (url.pathname === "/api/events" && request.method === "GET") {
        response.writeHead(200, { "Content-Type": "text/event-stream", "Cache-Control": "no-cache, no-transform", Connection: "keep-alive", "X-Accel-Buffering": "no" });
        const send = () => {
          if (response.writableLength > 1_000_000) return response.destroy();
          response.write(`data: ${JSON.stringify(peer.snapshot())}\n\n`);
        };
        peer.on("change", send);
        const timer = setInterval(() => response.write(": heartbeat\n\n"), 15_000);
        response.once("close", () => { clearInterval(timer); peer.off("change", send); });
        send();
        return;
      }
      if (url.pathname === "/api/files" && request.method === "GET") return json(response, { ...peer.snapshot(), maxUploadBytes: MAX_UPLOAD_BYTES });
      if (url.pathname === "/api/files" && request.method === "POST") {
        const controller = new AbortController();
        request.once("aborted", () => controller.abort());
        const upload = new Request(url, { method: "POST", headers: request.headers, body: Readable.toWeb(request), duplex: "half", signal: controller.signal });
        return json(response, await peer.upload(upload), 201);
      }
      const match = /^\/api\/files\/([a-zA-Z0-9-]{1,80})$/.exec(url.pathname);
      if (match && request.method === "GET") {
        const controller = new AbortController();
        response.once("close", () => controller.abort());
        const download = await peer.download(url.searchParams.get("peer"), match[1], controller.signal);
        response.writeHead(download.status, Object.fromEntries(download.headers));
        await pipeline(Readable.fromWeb(download.body), response);
        return;
      }
      if (match && request.method === "DELETE") {
        if (url.searchParams.get("peer")) throw new FileError("只能移除本机共享文件", 403);
        await peer.delete(match[1]);
        response.writeHead(204);
        response.end();
        return;
      }
      if (url.pathname === "/api/peers" && request.method === "POST") {
        let body = "";
        for await (const chunk of request) {
          body += chunk.toString();
          if (body.length > 4096) throw new FileError("连接参数过长", 400);
        }
        let data;
        try { data = JSON.parse(body); } catch { throw new FileError("无效的连接参数", 400); }
        // Literal private IPv4 addresses only: never connect to public targets or hostnames.
        const octets = typeof data.host === "string" && /^\d{1,3}(?:\.\d{1,3}){3}$/.test(data.host) && data.host.split(".").map(Number);
        const privateIP = octets && octets.length === 4 && octets.every((part) => Number.isInteger(part) && part >= 0 && part <= 255) && (octets[0] === 10 || (octets[0] === 192 && octets[1] === 168) || (octets[0] === 172 && octets[1] >= 16 && octets[1] <= 31));
        if (!privateIP || !Number.isInteger(data.port) || data.port < 1 || data.port > 65535) throw new FileError("请输入有效的局域网 IPv4 地址和 TCP 端口", 400);
        const name = `手动连接 ${data.host}:${data.port}`;
        peer.addPeer({ name, host: data.host, port: data.port, manual: true });
        return json(response, { name }, 201);
      }
      if (url.pathname === "/api/peers" && request.method === "DELETE") {
        peer.removePeer(url.searchParams.get("name"));
        return json(response, { ok: true });
      }
      return json(response, { error: "接口不存在或方法不支持" }, 404);
    } catch (error) {
      if (response.headersSent || response.destroyed) return response.destroy(error);
      if (!(error instanceof FileError)) console.error("File Box peer operation failed:", error);
      json(response, { error: error instanceof FileError ? error.message : "操作失败，请检查设备连接、磁盘空间和目录权限后重试" }, error instanceof FileError ? error.status : 500);
    }
  };
}
