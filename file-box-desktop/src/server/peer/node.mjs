import { EventEmitter } from "node:events";
import { randomUUID } from "node:crypto";
import { hostname } from "node:os";
import { createConnection, createServer } from "node:net";
import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";
import { Bonjour } from "@julusian/bonjour-service";
import { deleteFile, downloadFile, FileError, listFiles, saveFile } from "../lib/storage.ts";
import { catalog, long, MAX_FILES, request, utf, validId, WireReader } from "./wire.mjs";

export class PeerNode extends EventEmitter {
  constructor({ discovery = true, port = 0, host = "0.0.0.0", name, deviceId = String(randomUUID()) } = {}) {
    super();
    this.deviceId = deviceId;
    this.name = name ?? `Filebox-Web-${hostname().replace(/[^a-zA-Z0-9_.-]/g, "").slice(0, 14)}-${deviceId}`;
    this.discovery = discovery;
    this.port = port;
    this.host = host;
    this.local = [];
    this.peers = new Map();
    this.connections = new Set();
    this.watchers = new Set();
    this.stopped = false;
    this.mutation = Promise.resolve();
    this.warning = null;
    this.revision = 0;
  }

  snapshot() {
    return {
      name: this.name,
      revision: this.revision,
      port: this.port,
      warning: this.warning,
      peers: [...this.peers.values()].map(({ name, host, port, online }) => ({ name, host, port, online })),
      files: [
        ...this.local.map((file) => ({ ...file, peer: null, source: "本机电脑" })),
        ...[...this.peers.values()].filter((peer) => peer.online).flatMap((peer) => peer.files.map((file) => ({ ...file, peer: peer.name, source: peer.name }))),
      ],
    };
  }

  changed() { this.revision++; this.emit("change", this.snapshot()); }

  async start() {
    this.local = await listFiles();
    if (this.local.length > MAX_FILES) throw new Error("本机共享文件超过协议上限 10000");
    this.server = createServer((socket) => {
      if (this.connections.size >= 32) return socket.destroy();
      this.track(socket);
      void this.serve(socket).catch(() => socket.destroy());
    });
    await new Promise((resolve, reject) => {
      this.server.once("error", reject);
      this.server.listen(this.port, this.host, resolve);
    });
    this.server.on("error", (error) => { this.warning = `本机节点异常：${error.message}`; this.changed(); });
    this.port = this.server.address().port;
    // Android sends a catalog every five seconds even without changes.
    this.heartbeat = setInterval(() => this.broadcast(), 5000);
    if (this.discovery) {
      this.bonjour = new Bonjour({}, (error) => {
        this.warning = `自动发现不可用：${error.message}。可尝试手动连接设备。`;
        this.changed();
      });
      // The TCP listener above uses an IPv4 host. Advertising AAAA records lets
      // Android's NSD resolve an IPv6 address on which we cannot accept WATCH/GET.
      this.service = this.bonjour.publish({ name: this.name, type: "filebox", protocol: "tcp", port: this.port, disableIPv6: true, txt: { "device-id": this.deviceId } });
      this.service.on("error", (error) => { this.warning = `节点广播失败：${error.message}`; this.changed(); });
      this.browser = this.bonjour.find({ type: "filebox", protocol: "tcp" });
      this.browser.on("up", (service) => this.discover(service));
      this.browser.on("srv-update", (service) => this.discover(service));
      this.discoveryTimer = setInterval(() => { this.browser.update(); this.browser.expire(); }, 15_000);
      this.browser.on("down", (service) => this.removePeer(service.name));
    }
    return this;
  }

  discover(service) {
    if (service.name === this.name || service.name === this.service?.name) return;
    const addresses = service.addresses ?? [];
    const source = service.referer?.address;
    const host = (addresses.includes(source) ? source : null)
      ?? addresses.find((address) => /^\d+\.\d+\.\d+\.\d+$/.test(address))
      ?? addresses[0] ?? service.host;
    const previous = this.peers.get(service.name);
    if (previous?.host === host && previous.port === service.port) return;
    if (previous) this.removePeer(service.name);
    if (this.peers.size < 64) this.addPeer({ name: service.name, host, port: service.port });
  }

  track(socket) {
    this.connections.add(socket);
    socket.on("error", () => {});
    socket.once("close", () => this.connections.delete(socket));
    socket.setTimeout(20_000, () => socket.destroy(new Error("连接超时")));
    socket.setNoDelay(true);
    return socket;
  }

  connect(peer) {
    const socket = this.track(createConnection({ host: peer.host, port: peer.port }));
    socket.setTimeout(5000);
    return new Promise((resolve, reject) => {
      socket.once("error", reject);
      socket.once("connect", () => { socket.removeListener("error", reject); socket.setTimeout(20_000); resolve(socket); });
    });
  }

  addPeer({ name, host, port, manual = false }) {
    if (this.stopped || this.peers.has(name)) return;
    if (this.peers.size >= 64) throw new FileError("连接设备数量已达上限", 400);
    const peer = { name, host, port, manual, online: false, files: [], socket: null, retry: null };
    this.peers.set(name, peer);
    this.changed();
    void this.subscribe(peer);
  }

  removePeer(name) {
    const peer = this.peers.get(name);
    if (!peer) return;
    this.peers.delete(name);
    clearTimeout(peer.retry);
    peer.socket?.destroy();
    this.changed();
  }

  async subscribe(peer) {
    let socket;
    try {
      socket = await this.connect(peer);
      peer.socket = socket;
      if (this.stopped || this.peers.get(peer.name) !== peer) return;
      socket.write(request("WATCH"));
      const reader = new WireReader(socket);
      while (!this.stopped && this.peers.get(peer.name) === peer) {
        const files = await reader.catalog();
        const changed = !peer.online || JSON.stringify(peer.files) !== JSON.stringify(files);
        peer.files = files;
        peer.online = true;
        if (changed) this.changed();
      }
    } catch {
      peer.online = false;
      peer.files = [];
      if (this.peers.get(peer.name) === peer) this.changed();
    } finally {
      socket?.destroy();
      peer.socket = null;
      if (!this.stopped && this.peers.get(peer.name) === peer) peer.retry = setTimeout(() => void this.subscribe(peer), 2000);
    }
  }

  async serve(socket) {
    const reader = new WireReader(socket);
    if (await reader.utf() !== "FILEBOX/1") throw new Error("不兼容的协议");
    const command = await reader.utf();
    if (command === "WATCH") {
      // No more incoming data is expected on a directory subscription.
      socket.setTimeout(0);
      socket.resume();
      this.watchers.add(socket);
      socket.once("close", () => this.watchers.delete(socket));
      this.sendCatalog(socket);
    } else if (command === "GET") {
      const id = await reader.utf();
      let response;
      try { response = await downloadFile(id); }
      catch { socket.end(long(-1)); return; }
      socket.write(long(Number(response.headers.get("content-length"))));
      await pipeline(Readable.fromWeb(response.body), socket);
    } else socket.destroy();
  }

  sendCatalog(socket) {
    // A slow/offline subscriber must not accumulate unlimited heartbeat buffers.
    if (socket.destroyed || socket.writableLength > 2_000_000) return socket.destroy();
    socket.write(catalog(this.local));
  }

  broadcast() {
    for (const socket of this.watchers) this.sendCatalog(socket);
  }

  mutate(action) {
    const operation = this.mutation.then(action);
    this.mutation = operation.catch(() => {});
    return operation;
  }

  upload(request) {
    return this.mutate(async () => {
      if (this.local.length >= MAX_FILES) throw new FileError("共享文件数量已达上限", 400);
      const file = await saveFile(request);
      this.local = await listFiles();
      this.broadcast();
      this.changed();
      return file;
    });
  }

  delete(id) {
    return this.mutate(async () => {
      await deleteFile(id);
      this.local = await listFiles();
      this.broadcast();
      this.changed();
    });
  }

  async download(peerName, id, signal) {
    if (!peerName) return downloadFile(id);
    if (!validId(id)) throw new FileError("文件不存在", 404);
    const peer = this.peers.get(peerName);
    const file = peer?.online && peer.files.find((file) => file.id === id);
    if (!file) throw new FileError("设备已离线或文件已不存在", 404);
    const socket = await this.connect(peer);
    const abort = () => socket.destroy(new Error("下载已取消"));
    signal?.addEventListener("abort", abort, { once: true });
    socket.once("close", () => signal?.removeEventListener("abort", abort));
    try {
      if (signal?.aborted) throw new Error("下载已取消");
      socket.write(Buffer.concat([request("GET"), utf(id)]));
      const reader = new WireReader(socket);
      const size = await reader.long();
      if (size !== file.size) throw new FileError("文件已不可用，请刷新列表", 409);
      const stream = Readable.from(reader.chunks(size));
      stream.once("close", () => socket.destroy());
      const name = encodeURIComponent(file.name).replace(/[!'()*]/g, (char) => `%${char.charCodeAt(0).toString(16).toUpperCase()}`);
      return new Response(Readable.toWeb(stream), {
        headers: { "Content-Type": "application/octet-stream", "Content-Length": String(size), "Content-Disposition": `attachment; filename="download"; filename*=UTF-8''${name}`, "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" },
      });
    } catch (error) {
      socket.destroy();
      throw error;
    }
  }

  async stop() {
    this.stopped = true;
    clearInterval(this.heartbeat);
    clearInterval(this.discoveryTimer);
    for (const name of this.peers.keys()) this.removePeer(name);
    this.browser?.stop();
    if (this.bonjour) {
      await new Promise((resolve) => this.bonjour.unpublishAll(resolve));
      this.bonjour.destroy();
    }
    for (const socket of this.connections) socket.destroy();
    if (this.server) await new Promise((resolve) => this.server.close(resolve));
  }
}
