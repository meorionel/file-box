import assert from "node:assert/strict";
import { spawn, spawnSync } from "node:child_process";
import { mkdtemp, rm } from "node:fs/promises";
import { createServer } from "node:http";
import { tmpdir } from "node:os";
import path from "node:path";
import { Readable } from "node:stream";
import { createInterface } from "node:readline";
import { setTimeout as delay } from "node:timers/promises";
import { test } from "node:test";
import { Bonjour } from "@julusian/bonjour-service";
import { PeerNode } from "../src/server/peer/node.mjs";
import { apiHandler } from "../src/server/peer/http.mjs";
import { utf, WireReader } from "../src/server/peer/wire.mjs";

const java = process.env.FILE_BOX_JAVA ?? (process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, "bin/java") : "java");
const available = spawnSync(java, ["-version"], { encoding: "utf8" }).status === 0;

function fixture(mode, ...args) {
  const child = spawn(java, ["tests/fixtures/AndroidPeer.java", mode, ...args.map(String)], { stdio: ["pipe", "pipe", "pipe"] });
  const lines = [];
  let errors = "";
  child.stderr.on("data", (data) => { errors += data.toString(); });
  createInterface({ input: child.stdout }).on("line", (line) => lines.push(line));
  return { child, lines, errors: () => errors };
}

async function until(condition, explanation) {
  for (let i = 0; i < 250; i++) {
    const value = await condition();
    if (value) return value;
    await delay(40);
  }
  throw new Error(`Timed out: ${explanation}`);
}

async function parseLine(line) {
  const reader = new WireReader(Readable.from([Buffer.from(line.split("\t")[1], "base64")]));
  return reader.catalog();
}

test("JVM endpoint and computer peer interoperate in both directions over WATCH/GET", { skip: !available, timeout: 30000 }, async (t) => {
  const directory = await mkdtemp(path.join(tmpdir(), "filebox-jvm-interop-"));
  process.env.FILE_BOX_STORAGE_DIR = directory;
  const peer = new PeerNode({ discovery: false, host: "127.0.0.1" });
  const android = fixture("server");
  let watch;
  t.after(async () => {
    android.child.kill(); watch?.child.kill();
    await peer.stop();
    await rm(directory, { recursive: true, force: true });
    delete process.env.FILE_BOX_STORAGE_DIR;
  });
  await peer.start();
  const line = await until(() => android.lines.find((line) => line.startsWith("PORT\t")), android.errors());
  peer.discover({ name: "Android JVM", host: "android.local", addresses: ["127.0.0.1"], port: Number(line.split("\t")[1]) });
  await until(() => peer.snapshot().files.length === 2, "receive Android catalog");
  assert.equal(peer.snapshot().files[0].name, "手机 文件😀.bin");
  const remote = await peer.download("Android JVM", "android-file");
  assert.deepEqual(Buffer.from(await remote.arrayBuffer()), Buffer.from([0, 1, 127, 128, 255]));
  assert.equal((await (await peer.download("Android JVM", "android-empty")).arrayBuffer()).byteLength, 0);
  watch = fixture("watch", peer.port);
  await until(() => watch.lines.some((line) => line === "CATALOG\tAAAAAA=="), "Java reads initial empty computer catalog");
  const payload = Buffer.from([0, 5, 128, 255]);
  const file = await peer.upload(new Request("http://localhost/api/files?name=" + encodeURIComponent("电脑😀.bin"), { method: "POST", headers: { "X-File-Size": String(payload.length) }, body: payload }));
  await until(() => watch.lines.some((line) => line.startsWith("FILE\t")), "Java downloads computer file");
  assert.equal(watch.lines.find((line) => line.startsWith("FILE\t")).split("\t")[1], payload.toString("base64"));
  const nonEmpty = watch.lines.find((line) => line.startsWith("CATALOG\t") && line !== "CATALOG\tAAAAAA==");
  assert.equal((await parseLine(nonEmpty))[0].name, "电脑😀.bin");
  await peer.delete(file.id);
  await until(() => watch.lines.filter((line) => line === "CATALOG\tAAAAAA==").length >= 2, "Java receives computer deletion");
  android.child.stdin.write("hide\n");
  await until(() => peer.snapshot().files.length === 0, "Android clears its catalog");
  android.child.stdin.write("show\n");
  await until(() => peer.snapshot().files.length === 2, "Android republishes files");
  android.child.kill();
  await until(() => peer.snapshot().files.length === 0, "offline peer disappears");
});

test("JVM modified UTF encoding agrees byte-for-byte", { skip: !available }, () => {
  const reference = spawnSync(java, ["tests/fixtures/AndroidPeer.java", "utf"], { encoding: "utf8" });
  assert.equal(reference.status, 0, reference.stderr);
  assert.equal(reference.stdout.trim(), utf("中文\0😀").toString("base64"));
});

test("local browser API streams files and refuses cross-origin access or remote deletion", { timeout: 10000 }, async (t) => {
  const directory = await mkdtemp(path.join(tmpdir(), "filebox-browser-api-"));
  process.env.FILE_BOX_STORAGE_DIR = directory;
  const peer = await new PeerNode({ discovery: false, host: "127.0.0.1" }).start();
  const server = createServer(apiHandler(peer));
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  const base = `http://127.0.0.1:${server.address().port}`;
  t.after(async () => {
    server.closeAllConnections(); await new Promise((resolve) => server.close(resolve));
    await peer.stop(); await rm(directory, { recursive: true, force: true });
    delete process.env.FILE_BOX_STORAGE_DIR;
  });
  const events = await fetch(base + "/api/events");
  const reader = events.body.getReader();
  assert.match(new TextDecoder().decode((await reader.read()).value), /data:/);
  const content = Buffer.from([0, 128, 255]);
  const upload = await fetch(base + "/api/files?name=test.bin", { method: "POST", headers: { "X-File-Size": "3", Origin: base }, body: content });
  assert.equal(upload.status, 201);
  const file = await upload.json();
  const pushed = new TextDecoder().decode((await reader.read()).value);
  assert.match(pushed, /test.bin/);
  assert.deepEqual(Buffer.from(await (await fetch(base + "/api/files/" + file.id)).arrayBuffer()), content);
  assert.equal((await fetch(base + "/api/files/" + file.id + "?peer=phone", { method: "DELETE" })).status, 403);
  assert.equal((await fetch(base + "/api/files", { headers: { Origin: "http://untrusted.example" } })).status, 403);
  assert.equal((await fetch(base + "/api/peers", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ host: "8.8.8.8", port: 80 }) })).status, 400);
  assert.equal((await fetch(base + "/api/files/" + file.id, { method: "DELETE" })).status, 204);
  await reader.cancel();
});


test("real mDNS advertises the computer and discovers a JVM FILEBOX/1 peer", { skip: !available || process.env.FILE_BOX_TEST_MDNS !== "1", timeout: 20000 }, async (t) => {
  const directory = await mkdtemp(path.join(tmpdir(), "filebox-mdns-"));
  process.env.FILE_BOX_STORAGE_DIR = directory;
  const android = fixture("server");
  const peer = new PeerNode({ name: `Filebox-Web-Test-${process.pid}` });
  const bonjour = new Bonjour();
  let browser;
  t.after(async () => {
    android.child.kill();
    browser?.stop();
    await new Promise((resolve) => bonjour.unpublishAll(resolve));
    bonjour.destroy();
    await peer.stop();
    await rm(directory, { recursive: true, force: true });
    delete process.env.FILE_BOX_STORAGE_DIR;
  });
  const line = await until(() => android.lines.find((line) => line.startsWith("PORT\t")), "JVM fixture starts");
  await peer.start();
  const found = [];
  browser = bonjour.find({ type: "filebox", protocol: "tcp" }, (service) => found.push(service));
  bonjour.publish({ name: `Filebox-JVM-Test-${process.pid}`, type: "filebox", protocol: "tcp", port: Number(line.split("\t")[1]) });
  await until(() => found.some((service) => service.name === peer.name && service.port === peer.port), "computer node advertised over real multicast DNS");
  const computer = found.find((service) => service.name === peer.name);
  assert.ok(computer.addresses.length > 0, "computer advertises a reachable IPv4 address");
  assert.ok(computer.addresses.every((address) => !address.includes(":")), "IPv4-only listener must not advertise IPv6 addresses to Android NSD");
  await until(() => peer.snapshot().files.some((file) => file.name === "手机 文件😀.bin"), "discover JVM peer and subscribe via TCP without manual configuration");
  const file = peer.snapshot().files.find((file) => file.name === "手机 文件😀.bin");
  assert.deepEqual(Buffer.from(await (await peer.download(file.peer, file.id)).arrayBuffer()), Buffer.from([0, 1, 127, 128, 255]));
});
