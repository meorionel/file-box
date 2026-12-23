import { EventEmitter } from "node:events";
import { randomUUID } from "node:crypto";
import { createWriteStream } from "node:fs";
import { mkdir, mkdtemp, readFile, rename, rm, writeFile } from "node:fs/promises";
import path from "node:path";
import { Readable, Transform } from "node:stream";
import { pipeline } from "node:stream/promises";
import WebSocket from "ws";
import { FileError, MAX_UPLOAD_BYTES } from "../lib/storage.ts";
import { parseEndpoint, RemoteClient } from "./client.mjs";

export class RemoteService extends EventEmitter {
  constructor({ allowHttp = false, configPath = path.resolve(".data/server.json"), reconnectDelay = 1000 } = {}) {
    super();
    this.allowHttp = allowHttp;
    this.configPath = configPath;
    this.reconnectDelay = reconnectDelay;
    this.endpoint = null;
    this.client = null;
    this.files = [];
    this.connected = false;
    this.realtimeConnected = false;
    this.busy = false;
    this.message = null;
    this.maxUploadBytes = MAX_UPLOAD_BYTES;
    this.revision = 0;
    this.session = randomUUID();
    this.operations = Promise.resolve();
    this.active = 0;
    this.closed = false;
    this.pending = false;
    this.syncing = false;
  }

  async initialize() {
    try {
      const saved = JSON.parse(await readFile(this.configPath, "utf8"));
      this.endpoint = parseEndpoint(saved.url, saved.token, this.allowHttp);
    } catch (error) {
      if (error.code !== "ENOENT") this.message = "读取已保存的连接设置失败，请重新连接";
    }
    return this;
  }

  snapshot() {
    return {
      session: this.session, revision: this.revision, url: this.endpoint?.url ?? "", hasToken: !!this.endpoint?.token,
      connected: this.connected, realtimeConnected: this.realtimeConnected, busy: this.busy,
      files: this.files, message: this.message, maxUploadBytes: this.maxUploadBytes,
    };
  }

  changed() { this.revision++; this.emit("change", this.snapshot()); }

  queue(action) {
    const operation = this.operations.then(async () => {
      if (this.closed) throw new FileError("远程连接已关闭", 503);
      this.busy = true; this.message = null; this.changed();
      try { return await action(); }
      catch (error) {
        this.message = error instanceof FileError ? error.message : "远程操作失败，请检查网络后重试";
        this.changed();
        if (error instanceof FileError) throw error;
        throw new FileError(this.message, 502);
      } finally { this.busy = false; this.changed(); }
    });
    this.operations = operation.catch(() => {});
    return operation;
  }

  requireClient() {
    if (!this.connected || !this.client) throw new FileError("请先连接服务端", 409);
    return this.client;
  }

  async persist(endpoint) {
    const temporary = this.configPath + "." + randomUUID() + ".tmp";
    await mkdir(path.dirname(this.configPath), { recursive: true, mode: 0o700 });
    try {
      await writeFile(temporary, JSON.stringify(endpoint), { mode: 0o600, flag: "wx" });
      await rename(temporary, this.configPath);
    } finally { await rm(temporary, { force: true }); }
  }

  connect(address, token = "") {
    return this.queue(async () => {
      if (typeof address !== "string" || typeof token !== "string") throw new FileError("请输入服务端地址和访问令牌", 400);
      const parsed = parseEndpoint(address, token.trim() || "placeholder", this.allowHttp);
      if (!token.trim() && parsed.url !== this.endpoint?.url) throw new FileError("连接新的服务端时需要填写访问令牌", 400);
      const endpoint = parseEndpoint(address, token.trim() || this.endpoint?.token || "", this.allowHttp);
      const next = new RemoteClient(endpoint);
      try {
        const catalog = await next.list();
        await this.persist(endpoint);
        this.stopRealtime(); this.client?.close();
        this.endpoint = endpoint; this.client = next;
        this.files = catalog.files; this.maxUploadBytes = catalog.maxUploadBytes;
        this.connected = true; this.message = "已连接服务端"; this.changed();
        if (this.active > 0) this.startRealtime();
      } catch (error) { next.close(); throw error; }
      return this.snapshot();
    });
  }

  async syncCatalog() {
    const catalog = await this.requireClient().list();
    this.files = catalog.files; this.maxUploadBytes = catalog.maxUploadBytes; this.changed();
  }

  refresh() { return this.queue(async () => { await this.syncCatalog(); return this.snapshot(); }); }

  invalidate() {
    this.pending = true;
    if (this.syncing) return;
    this.syncing = true;
    void this.queue(async () => {
      while (this.pending) { this.pending = false; if (this.connected) await this.syncCatalog(); }
    }).catch(() => {}).finally(() => { this.syncing = false; if (this.pending && !this.closed) this.invalidate(); });
  }

  subscribe(listener) {
    this.on("change", listener);
    this.active++;
    if (!this.connected && this.endpoint && !this.connectingSaved) {
      this.connectingSaved = this.connect(this.endpoint.url).catch(() => {}).finally(() => { this.connectingSaved = null; });
    } else if (this.connected) {
      this.startRealtime();
      if (this.active === 1) this.invalidate();
    }
    let removed = false;
    return () => {
      if (removed) return;
      removed = true; this.off("change", listener); this.active--;
      if (this.active === 0) this.stopRealtime();
    };
  }

  startRealtime() {
    if (this.closed || !this.connected || this.active === 0 || this.socket || this.retry) return;
    const endpoint = this.endpoint;
    const eventsURL = endpoint.url.replace(/^http/, "ws") + "/api/events";
    const socket = new WebSocket(eventsURL, {
      headers: { Authorization: `Bearer ${endpoint.token}` }, followRedirects: false,
      handshakeTimeout: 15_000, maxPayload: 16_384, perMessageDeflate: false,
    });
    this.socket = socket;
    let alive = true;
    socket.on("pong", () => { alive = true; });
    socket.on("open", () => {
      if (this.socket !== socket) return;
      this.realtimeConnected = true; this.attempt = 0; this.changed(); this.invalidate();
      this.ping = setInterval(() => {
        if (!alive) return socket.terminate();
        alive = false; socket.ping();
      }, 20_000);
    });
    socket.on("message", (data, binary) => {
      if (binary || this.socket !== socket) return;
      try {
        const { type } = JSON.parse(data.toString());
        if (type === "sync" || type === "files.changed") this.invalidate();
      } catch { /* Ignore unrelated/malformed event messages. */ }
    });
    socket.on("error", () => {});
    socket.on("close", () => {
      if (this.socket !== socket) return;
      clearInterval(this.ping); this.socket = null; this.realtimeConnected = false; this.changed();
      if (this.closed || this.active === 0) return;
      const delay = Math.min(15_000, this.reconnectDelay * 2 ** Math.min(this.attempt ?? 0, 4));
      this.attempt = (this.attempt ?? 0) + 1;
      this.retry = setTimeout(() => { this.retry = null; this.startRealtime(); }, delay + Math.random() * Math.min(delay / 4, 500));
    });
  }

  stopRealtime() {
    clearTimeout(this.retry); this.retry = null; clearInterval(this.ping);
    const socket = this.socket; this.socket = null; socket?.terminate();
    if (this.realtimeConnected) { this.realtimeConnected = false; this.changed(); }
  }

  upload(request) {
    return this.queue(async () => {
      const client = this.requireClient();
      const name = new URL(request.url).searchParams.get("name") ?? "";
      const declared = request.headers.get("x-file-size") ?? request.headers.get("content-length");
      const mime = request.headers.get("content-type") || "application/octet-stream";
      if (!name.trim() || Buffer.byteLength(name) > 1024 || /[\x00-\x1f\x7f/\\]/.test(name)) throw new FileError("文件名为空、过长或包含不支持的字符", 400);
      if (!declared || !/^\d+$/.test(declared)) throw new FileError("缺少有效的文件大小", 411);
      const expected = Number(declared);
      if (!Number.isSafeInteger(expected) || expected > this.maxUploadBytes) throw new FileError("文件超过服务端大小限制", 413);
      if (mime.length > 255 || !/^[\w!#$&^.+-]+\/[\w!#$&^.+-]+(?:;[^\r\n]*)?$/.test(mime)) throw new FileError("无效的文件类型", 400);
      const staging = path.join(path.dirname(this.configPath), "remote-uploads");
      await mkdir(staging, { recursive: true, mode: 0o700 });
      const folder = await mkdtemp(path.join(staging, "upload-"));
      let received = 0;
      try {
        const filePath = path.join(folder, "body");
        const limit = new Transform({ transform(chunk, _encoding, callback) {
          received += chunk.length;
          if (received > expected) callback(new FileError("文件内容超过声明的大小", 413));
          else callback(null, chunk);
        } });
        await pipeline(request.body ? Readable.fromWeb(request.body) : Readable.from([]), limit, createWriteStream(filePath, { flags: "wx", mode: 0o600 }), { signal: request.signal });
        if (received !== expected) throw new FileError("文件未完整传输，请重试", 400);
        const file = await client.upload({ path: filePath, name, mime, size: received }, request.signal);
        this.files = [file, ...this.files.filter((entry) => entry.id !== file.id)];
        this.message = "已上传到远程服务"; this.changed();
        try { await this.syncCatalog(); } catch { this.message = "文件已上传，目录刷新失败，可手动刷新"; this.changed(); }
        return file;
      } finally { await rm(folder, { recursive: true, force: true }); }
    });
  }

  delete(id) {
    return this.queue(async () => {
      if (!/^[a-zA-Z0-9-]{1,80}$/.test(id)) throw new FileError("文件不存在", 404);
      await this.requireClient().delete(id);
      this.files = this.files.filter((file) => file.id !== id);
      this.message = "已从远程删除"; this.changed();
    });
  }

  download(id, signal) {
    const file = this.files.find((file) => file.id === id);
    if (!file) throw new FileError("文件已不存在，请刷新列表", 404);
    return this.requireClient().download(file, signal);
  }

  close() { this.closed = true; this.stopRealtime(); this.client?.close(); }
}
