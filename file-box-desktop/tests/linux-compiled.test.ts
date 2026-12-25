import { test, expect } from "bun:test";
import dbus from "dbus-next";
import { mkdtemp, mkdir, writeFile, rm } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
const { Interface } = dbus.interface;
class Watcher extends Interface {
 names: string[] = [];
 constructor() { super("org.kde.StatusNotifierWatcher"); }
 RegisterStatusNotifierItem(name: string) { this.names.push(name); }
}
Watcher.configureMembers({ methods: { RegisterStatusNotifierItem: { inSignature: "s" } } });
async function until(check: () => boolean | Promise<boolean>) {
 for (let i = 0; i < 250; i++) { if (await check()) return; await Bun.sleep(20); }
 throw new Error("compiled tray event timed out");
}
test("compiled Linux app shows tray, autostart stays silent, menu opens browser and exits service", async () => {
 if (!process.env.FILE_BOX_TEST_PRIVATE_DBUS) throw new Error("Run bun run test:linux:compiled");
 const root = await mkdtemp(path.join(os.tmpdir(), "filebox-compiled-tray-"));
 const host = dbus.sessionBus({ busAddress: process.env.DBUS_SESSION_BUS_ADDRESS!.replace("unix:path=", "unix:socket=") });
 host.on("error", () => {});
 const watcher = new Watcher();
 let child: ReturnType<typeof Bun.spawn> | undefined;
 try {
  await host.requestName("org.kde.StatusNotifierWatcher", 4);
  host.export("/StatusNotifierWatcher", watcher);
  const bin = path.join(root, "bin"); await mkdir(bin);
  const marker = path.join(root, "browser-opened");
  await writeFile(path.join(bin, "xdg-open"), '#!/bin/sh\nprintf "%s" "$1" > "$FILE_BOX_BROWSER_MARKER"\n', { mode: 0o700 });
  const env: NodeJS.ProcessEnv = { ...process.env, PATH: bin + ":" + process.env.PATH, FILE_BOX_BROWSER_MARKER: marker, FILE_BOX_HTTP_PORT: "0", FILE_BOX_TCP_PORT: "0", XDG_CONFIG_HOME: path.join(root, "config") };
  delete env.FILE_BOX_NO_OPEN; delete env.FILE_BOX_NO_TRAY;
  child = Bun.spawn([path.resolve("release/bun-linux-x64/filebox"), "--autostart", "--data-dir", path.join(root, "data")], { cwd: root, env, stdout: "pipe", stderr: "pipe" });
  const name = `org.kde.StatusNotifierItem-${child.pid}-1`;
  await until(() => watcher.names.includes(name));
  expect(await Bun.file(marker).exists()).toBe(false);
  const item = await host.getProxyObject(name, "/StatusNotifierItem");
  const props = await item.getInterface("org.freedesktop.DBus.Properties").GetAll("org.kde.StatusNotifierItem");
  expect(props.IconPixmap.value[0][2].length).toBe(4096);
  expect(props.IconName.value).toBe("");
  expect(props.ToolTip.value[0]).toBe("");
  expect(Buffer.from(props.IconPixmap.value[0][2])).toEqual(Buffer.from(await Bun.file("release/bun-linux-x64/assets/tray-32.argb").arrayBuffer()));
  // The distributed source image must be exactly the robot supplied in the repository.
  expect(Buffer.from(await Bun.file("release/bun-linux-x64/assets/toolbox-robot.png").arrayBuffer()))
   .toEqual(Buffer.from(await Bun.file("../toolbox-robot.png").arrayBuffer()));
  const menu = (await host.getProxyObject(name, props.Menu.value)).getInterface("com.canonical.dbusmenu");
  await menu.Event(1, "clicked", new dbus.Variant("i", 0), 0);
  await until(() => Bun.file(marker).exists());
  const url = (await Bun.file(marker).text()).trim();
  expect(url).toMatch(/^http:\/\/127\.0\.0\.1:\d+$/);
  expect((await fetch(url + "/api/health")).ok).toBe(true);
  expect((await fetch(url + "/icon.png")).ok).toBe(true);
  await menu.Event(4, "clicked", new dbus.Variant("i", 0), 0);
  expect(await child.exited).toBe(0);
  await expect(fetch(url + "/api/health")).rejects.toThrow();
 } catch (error) {
  child?.kill(); if (child) { await child.exited; console.error(await new Response(child.stderr as ReadableStream).text()); console.log(await new Response(child.stdout as ReadableStream).text()); }
  throw error;
 } finally {
  child?.kill(); if (child) await child.exited;
  host.disconnect(); await rm(root, { recursive: true, force: true });
 }
}, 15000);
