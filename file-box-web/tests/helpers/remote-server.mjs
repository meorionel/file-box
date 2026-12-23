import { randomUUID } from "node:crypto";
import { createServer } from "node:http";
import { WebSocketServer } from "ws";

// The existing Worker API contract, exercised through real HTTP and WebSocket stacks.
export async function remoteServer({ basePath = "/box", token = "remote-test-token" } = {}) {
  const files = new Map(), requests = [], clients = new Set();
  const settings = { listMode: "normal", listDelay: 0, failList: false, corruptDownload: false };
  let activeLists = 0, maxActiveLists = 0;
  const json = (response, data, status = 200) => { response.writeHead(status, { "Content-Type": "application/json" }); response.end(JSON.stringify(data)); };
  const broadcast = (type = "files.changed") => { for (const socket of clients) if (socket.readyState === 1) socket.send(JSON.stringify({ type })); };
  const add = (name, content = Buffer.from("file")) => {
    const file = { id: randomUUID(), name, size: content.length, mime: "application/octet-stream", uploadedAt: new Date().toISOString() };
    files.set(file.id, { file, content }); return file;
  };
  const server = createServer(async (request, response) => {
    const url = new URL(request.url, "http://localhost");
    requests.push({ method: request.method, path: url.pathname, search: url.search, authorization: request.headers.authorization, length: request.headers["content-length"] });
    if (request.headers.authorization !== `Bearer ${token}`) return json(response, { error: "Unauthorized" }, 401);
    if (!url.pathname.startsWith(basePath + "/api/")) return json(response, { error: "wrong base path" }, 404);
    const route = url.pathname.slice(basePath.length);
    if (route === "/api/files" && request.method === "GET") {
      activeLists++; maxActiveLists = Math.max(maxActiveLists, activeLists);
      const values = [...files.values()].map(({ file }) => file);
      const page = url.searchParams.get("cursor") ? values.slice(1) : values.slice(0, 1);
      const data = { files: page, cursor: !url.searchParams.get("cursor") && values.length > 1 ? "next page 中文" : null, maxUploadBytes: 100_000_000 };
      if (settings.listDelay) await new Promise((resolve) => setTimeout(resolve, settings.listDelay));
      activeLists--;
      if (settings.failList) return json(response, { error: "list unavailable" }, 503);
      if (settings.listMode === "redirect") { response.writeHead(302, { Location: settings.redirectTo }); response.end(); return; }
      if (settings.listMode === "loop") data.cursor = "same-cursor";
      if (settings.listMode === "oversize") { response.end("x".repeat(2 * 1024 * 1024 + 1)); return; }
      if (settings.listMode === "invalid") data.files = [{ id: "../bad" }];
      return json(response, data);
    }
    if (route === "/api/files" && request.method === "POST") {
      const chunks = []; for await (const chunk of request) chunks.push(chunk);
      const content = Buffer.concat(chunks);
      if (request.headers["content-length"] !== String(content.length)) return json(response, { error: "wrong content length" }, 411);
      const file = add(url.searchParams.get("name"), content);
      file.mime = request.headers["content-type"];
      json(response, file, 201); broadcast(); return;
    }
    const match = /^\/api\/files\/([a-zA-Z0-9-]+)$/.exec(route);
    if (match && request.method === "DELETE") {
      files.delete(match[1]); response.writeHead(204); response.end(); broadcast(); return;
    }
    if (match && request.method === "GET") {
      const entry = files.get(match[1]);
      if (!entry) return json(response, { error: "文件不存在" }, 404);
      response.writeHead(200, { "Content-Type": entry.file.mime, "Content-Length": String(settings.corruptDownload ? entry.file.size + 1 : entry.file.size) });
      response.end(entry.content); return;
    }
    json(response, { error: "not found" }, 404);
  });
  const ws = new WebSocketServer({ noServer: true });
  server.on("upgrade", (request, socket, head) => {
    requests.push({ method: "WS", path: request.url, authorization: request.headers.authorization });
    if (request.url !== basePath + "/api/events" || request.headers.authorization !== `Bearer ${token}`) { socket.end("HTTP/1.1 401 Unauthorized\r\nConnection: close\r\nContent-Length: 0\r\n\r\n"); return; }
    ws.handleUpgrade(request, socket, head, (client) => {
      clients.add(client); client.once("close", () => clients.delete(client));
      client.send(JSON.stringify({ type: "sync" }));
    });
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  return {
    url: `http://127.0.0.1:${server.address().port}${basePath}`, token, files, requests, clients, settings, add, broadcast,
    maxActiveLists: () => maxActiveLists,
    close: async () => { for (const client of clients) client.terminate(); await new Promise((resolve) => ws.close(resolve)); server.closeAllConnections(); await new Promise((resolve) => server.close(resolve)); },
  };
}
