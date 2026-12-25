import assert from "node:assert/strict";
import { createServer } from "node:http";
import { mkdtemp, readFile, readdir, rm, stat } from "node:fs/promises";
import { tmpdir } from "node:os";
import path from "node:path";
import { setTimeout as delay } from "node:timers/promises";
import { test } from "node:test";
import { parseEndpoint } from "../src/server/remote/client.mjs";
import { RemoteService } from "../src/server/remote/service.mjs";
import { apiHandler } from "../src/server/peer/http.mjs";
import { remoteServer } from "./helpers/remote-server.mjs";

async function until(condition, message = "remote state synchronizes") {
  for (let i = 0; i < 200; i++) { if (await condition()) return; await delay(25); }
  throw new Error(`Timeout: ${message}`);
}

async function setup(t) {
  const directory = await mkdtemp(path.join(tmpdir(), "filebox-remote-test-"));
  const fixture = await remoteServer();
  const service = await new RemoteService({ allowHttp: true, configPath: path.join(directory, "server.json"), reconnectDelay: 20 }).initialize();
  t.after(async () => { service.close(); await fixture.close(); await rm(directory, { recursive: true, force: true }); });
  return { directory, fixture, service };
}

const uploadRequest = (name, body = Buffer.alloc(0), expected = body.length) => new Request("http://localhost/api/remote/files?name=" + encodeURIComponent(name), {
  method: "POST", headers: { "X-File-Size": String(expected), "Content-Type": "application/octet-stream" }, body,
});

test("remote endpoint validation preserves base paths and rejects credential-bearing or insecure production URLs", () => {
  assert.deepEqual(parseEndpoint(" https://example.com/base/ ", " token "), { url: "https://example.com/base", token: "token" });
  for (const address of ["http://example.com", "https://u:p@example.com", "https://@example.com", "https://example.com?", "https://example.com/#", "https://example.com:0", "not a URL"]) assert.throws(() => parseEndpoint(address, "token"), { status: 400 });
  for (const token of ["", "two words", "中", "x".repeat(4097)]) assert.throws(() => parseEndpoint("https://example.com", token), { status: 400 });
});

test("connect loads all pages, saves settings privately, and never exposes or replaces the token on failed reconnect", async (t) => {
  const { directory, fixture, service } = await setup(t);
  fixture.add("中文😀.bin"); fixture.add("第二页.bin");
  await service.connect(fixture.url + "/", fixture.token);
  assert.equal(service.files.length, 2);
  assert.ok(fixture.requests.some((request) => request.search.includes("cursor=next%20page")));
  assert.equal(JSON.stringify(service.snapshot()).includes(fixture.token), false);
  assert.equal(JSON.parse(await readFile(path.join(directory, "server.json"))).token, fixture.token);
  assert.equal((await stat(path.join(directory, "server.json"))).mode & 0o777, 0o600);
  await assert.rejects(service.connect(fixture.url, "wrong"), { status: 401 });
  assert.equal(service.connected, true);
  assert.equal(service.endpoint.token, fixture.token);
  assert.equal(JSON.parse(await readFile(path.join(directory, "server.json"))).token, fixture.token);
  await service.connect(fixture.url, "");
  await assert.rejects(service.connect(fixture.url + "/other", ""), { status: 400 });
});

test("uploads preserve bytes and Content-Length, clean staging files and keep committed success when refresh fails", async (t) => {
  const { directory, fixture, service } = await setup(t);
  await service.connect(fixture.url, fixture.token);
  const body = Buffer.from([0, 1, 128, 255]);
  const first = await service.upload(uploadRequest("同名😀.bin", body));
  const second = await service.upload(uploadRequest("同名😀.bin", body));
  assert.notEqual(first.id, second.id);
  assert.deepEqual(fixture.files.get(first.id).content, body);
  assert.ok(fixture.requests.filter((request) => request.method === "POST").every((request) => request.length === "4"));
  const empty = await service.upload(uploadRequest("empty.txt"));
  assert.equal(fixture.files.get(empty.id).content.length, 0);
  assert.deepEqual(Buffer.from(await (await service.download(first.id)).arrayBuffer()), body);
  assert.equal((await (await service.download(empty.id)).arrayBuffer()).byteLength, 0);
  await assert.rejects(service.upload(uploadRequest("short", body, 8)), { status: 400 });
  await assert.rejects(service.upload(uploadRequest("long", body, 1)), { status: 413 });
  await assert.rejects(service.upload(uploadRequest("large", body, 100_000_001)), { status: 413 });
  assert.deepEqual(await readdir(path.join(directory, "remote-uploads")), []);
  fixture.settings.failList = true;
  const committed = await service.upload(uploadRequest("committed", body));
  assert.ok(fixture.files.has(committed.id));
  assert.match(service.message, /文件已上传/);
  await service.delete(first.id); assert.equal(fixture.files.has(first.id), false);
});

test("pagination loops, invalid metadata, oversized responses, redirect leakage and download length mismatch fail safely", async (t) => {
  const { fixture, service } = await setup(t);
  const file = fixture.add("file.bin");
  await service.connect(fixture.url, fixture.token);
  for (const mode of ["loop", "invalid", "oversize"]) {
    fixture.settings.listMode = mode;
    await assert.rejects(service.refresh(), { status: 502 });
  }
  let redirected = 0;
  const target = createServer((_req, res) => { redirected++; res.end("unexpected"); });
  await new Promise((resolve) => target.listen(0, "127.0.0.1", resolve));
  t.after(async () => { target.closeAllConnections(); await new Promise((resolve) => target.close(resolve)); });
  fixture.settings.listMode = "redirect";
  fixture.settings.redirectTo = `http://127.0.0.1:${target.address().port}/steal`;
  await assert.rejects(service.refresh(), /重定向/);
  assert.equal(redirected, 0);
  fixture.settings.listMode = "normal"; fixture.settings.corruptDownload = true;
  await assert.rejects(service.download(file.id), { status: 409 });
});

test("two realtime clients synchronize, reconnect after drops, coalesce busy updates and close on leaving the page", { timeout: 15000 }, async (t) => {
  const { directory, fixture, service } = await setup(t);
  const other = await new RemoteService({ allowHttp: true, configPath: path.join(directory, "other.json"), reconnectDelay: 20 }).initialize();
  t.after(() => other.close());
  await service.connect(fixture.url, fixture.token); await other.connect(fixture.url, fixture.token);
  const off = service.subscribe(() => {}); const offOther = other.subscribe(() => {});
  await until(() => fixture.clients.size === 2 && service.realtimeConnected && other.realtimeConnected);
  const file = await service.upload(uploadRequest("from web", Buffer.from("body")));
  await until(() => other.files.some((entry) => entry.id === file.id));
  await other.delete(file.id);
  await until(() => service.files.length === 0);
  for (const client of fixture.clients) client.terminate();
  const missed = fixture.add("while reconnecting");
  await until(() => service.realtimeConnected && other.realtimeConnected && service.files.some((entry) => entry.id === missed.id));
  fixture.settings.listDelay = 80;
  const refresh = service.refresh(); await delay(10);
  const busyUpdate = fixture.add("while busy"); fixture.broadcast(); fixture.broadcast();
  await refresh; await until(() => service.files.some((entry) => entry.id === busyUpdate.id));
  off(); offOther(); await until(() => fixture.clients.size === 0);
  const offline = fixture.add("while inactive");
  const resume = service.subscribe(() => {});
  await until(() => service.files.some((entry) => entry.id === offline.id)); resume();
  assert.ok(fixture.requests.filter((request) => request.method === "WS").every((request) => request.authorization === `Bearer ${fixture.token}`));
});

test("saved settings auto-connect on activation and browser HTTP/SSE never return credentials", async (t) => {
  const { directory, fixture, service } = await setup(t);
  fixture.add("restored.bin"); await service.connect(fixture.url, fixture.token);
  const restored = await new RemoteService({ allowHttp: true, configPath: path.join(directory, "server.json"), reconnectDelay: 20 }).initialize();
  t.after(() => restored.close());
  const server = createServer(apiHandler({}, restored));
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  t.after(async () => { server.closeAllConnections(); await new Promise((resolve) => server.close(resolve)); });
  const status = await (await fetch(base + "/api/remote/state")).text();
  assert.ok(status.includes('"hasToken":true')); assert.equal(status.includes(fixture.token), false);
  assert.equal(restored.connected, false);
  const stream = await fetch(base + "/api/remote/events"); const reader = stream.body.getReader();
  assert.equal(new TextDecoder().decode((await reader.read()).value).includes(fixture.token), false);
  await until(() => restored.connected && restored.files.length === 1);
  const upload = await fetch(base + "/api/remote/files?name=browser.bin", { method: "POST", headers: { "X-File-Size": "3" }, body: Buffer.from([0, 128, 255]) });
  assert.equal(upload.status, 201); const uploaded = await upload.json();
  assert.deepEqual(Buffer.from(await (await fetch(base + "/api/remote/files/" + uploaded.id)).arrayBuffer()), Buffer.from([0, 128, 255]));
  assert.equal((await fetch(base + "/api/remote/files/" + uploaded.id, { method: "DELETE" })).status, 204);
  assert.equal((await fetch(base + "/api/remote/connect", { method: "POST", headers: { Origin: "http://untrusted.example", "Content-Type": "application/json" }, body: JSON.stringify({ url: fixture.url, token: fixture.token }) })).status, 403);
  await reader.cancel();
});
