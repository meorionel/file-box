import { createReadStream } from "node:fs";
import { Readable } from "node:stream";
import { FileError, MAX_UPLOAD_BYTES } from "../lib/storage.ts";

export function parseEndpoint(address, token, allowHttp = false) {
  let url;
  try { url = new URL(address.trim()); } catch { throw new FileError("请输入有效的服务端地址", 400); }
  if (url.protocol !== "https:" && !(allowHttp && url.protocol === "http:")) throw new FileError(allowHttp ? "请输入 HTTP 或 HTTPS 服务端地址" : "请输入 HTTPS 服务端地址", 400);
  if (!url.hostname || url.port === "0" || url.username || url.password || /[?#]/.test(address) || /^https?:\/\/[^/]*@/.test(address.trim())) throw new FileError("服务端地址不能包含账号、查询参数或片段", 400);
  token = token.trim();
  if (!/^[\x21-\x7e]{1,4096}$/.test(token)) throw new FileError("请输入有效的访问令牌", 400);
  return { url: url.href.replace(/\/+$/, ""), token };
}

export function fileEntry(file) {
  if (!file || typeof file.id !== "string" || !/^[a-zA-Z0-9-]{1,80}$/.test(file.id) || typeof file.name !== "string" || file.name.length > 1024 || !Number.isSafeInteger(file.size) || file.size < 0 || typeof file.mime !== "string" || file.mime.length > 255 || typeof file.uploadedAt !== "string" || !Number.isFinite(Date.parse(file.uploadedAt))) throw new FileError("无效的服务端文件信息", 502);
  return { id: file.id, name: file.name, size: file.size, mime: file.mime, uploadedAt: file.uploadedAt };
}

async function readJSON(response) {
  const chunks = [];
  let size = 0;
  try {
    for await (const chunk of response.body) {
      size += chunk.byteLength;
      if (size > 2 * 1024 * 1024) throw new FileError("服务端响应过大", 502);
      chunks.push(Buffer.from(chunk));
    }
    return JSON.parse(Buffer.concat(chunks).toString("utf8"));
  } catch (error) {
    if (error instanceof FileError) throw error;
    throw new FileError("服务端返回了无效的响应", 502);
  }
}

export class RemoteClient {
  constructor(endpoint) {
    this.endpoint = endpoint;
    this.controller = new AbortController();
  }

  async request(path, { signal, timeout = 60_000, ...options } = {}) {
    let response;
    try {
      response = await fetch(this.endpoint.url + path, {
        ...options,
        redirect: "manual",
        headers: { Accept: "application/json", Authorization: `Bearer ${this.endpoint.token}`, ...options.headers },
        signal: AbortSignal.any([this.controller.signal, AbortSignal.timeout(timeout), ...(signal ? [signal] : [])]),
      });
    } catch {
      throw new FileError("无法连接服务端或请求超时，请检查地址与网络", 502);
    }
    if (response.ok) return response;
    let detail = "";
    try { detail = (await readJSON(response)).error; } catch { /* Prefer a useful HTTP status if the error body is not JSON. */ }
    if (response.status === 401 || response.status === 403) throw new FileError("访问令牌错误或没有权限", response.status);
    if (response.status >= 300 && response.status < 400) throw new FileError("服务端返回重定向，请填写最终的服务端地址", 502);
    if (response.status === 413) throw new FileError("文件超过服务端大小限制", 413);
    throw new FileError(typeof detail === "string" && detail ? detail.slice(0, 512) : `服务端请求失败（HTTP ${response.status}）`, response.status >= 400 && response.status < 600 ? response.status : 502);
  }

  async list() {
    const files = new Map(), cursors = new Set();
    let cursor = null, maxUploadBytes = MAX_UPLOAD_BYTES;
    do {
      const page = await readJSON(await this.request("/api/files" + (cursor ? `?cursor=${encodeURIComponent(cursor)}` : "")));
      if (!Array.isArray(page.files) || !Number.isSafeInteger(page.maxUploadBytes) || page.maxUploadBytes < 1 || page.maxUploadBytes > MAX_UPLOAD_BYTES) throw new FileError("服务端目录或上传限制无效", 502);
      maxUploadBytes = page.maxUploadBytes;
      for (const entry of page.files) { const file = fileEntry(entry); files.set(file.id, file); }
      if (files.size > 10_000) throw new FileError("服务端文件过多，暂时无法完整显示", 502);
      cursor = page.cursor ?? null;
      if (cursor !== null && (typeof cursor !== "string" || !cursor || cursor.length > 4096 || cursors.has(cursor))) throw new FileError("服务端分页异常", 502);
      if (cursor !== null) cursors.add(cursor);
    } while (cursor !== null);
    return { files: [...files.values()].sort((a, b) => b.uploadedAt.localeCompare(a.uploadedAt)), maxUploadBytes };
  }

  async upload({ path, name, mime, size }, signal) {
    const response = await this.request(`/api/files?name=${encodeURIComponent(name)}`, {
      method: "POST", headers: { "Content-Length": String(size), "Content-Type": mime },
      body: size === 0 ? new Uint8Array() : createReadStream(path), duplex: "half", timeout: 10 * 60_000, signal,
    });
    return fileEntry(await readJSON(response));
  }

  async delete(id) {
    const response = await this.request(`/api/files/${encodeURIComponent(id)}`, { method: "DELETE" });
    await response.body?.cancel();
  }

  async download(file, signal) {
    const response = await this.request(`/api/files/${encodeURIComponent(file.id)}`, { headers: { "Accept-Encoding": "identity" }, timeout: 10 * 60_000, signal });
    const declared = response.headers.get("content-length");
    if (declared !== null && (!/^\d+$/.test(declared) || Number(declared) !== file.size)) {
      await response.body?.cancel();
      throw new FileError("服务端文件大小不一致，请刷新列表", 409);
    }
    const source = response.body;
    const stream = Readable.from((async function* () {
      let received = 0;
      for await (const chunk of source) {
        received += chunk.byteLength;
        if (received > file.size) throw new Error("服务端文件大小超过目录声明");
        yield chunk;
      }
      if (received !== file.size) throw new Error("文件传输中断");
    })());
    const name = encodeURIComponent(file.name).replace(/[!'()*]/g, (char) => `%${char.charCodeAt(0).toString(16).toUpperCase()}`);
    return new Response(Readable.toWeb(stream), { headers: {
      "Content-Type": "application/octet-stream", "Content-Length": String(file.size),
      "Content-Disposition": `attachment; filename="download"; filename*=UTF-8''${name}`,
      "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff",
    } });
  }

  close() { this.controller.abort(); }
}
