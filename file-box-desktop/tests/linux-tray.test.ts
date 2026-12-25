import { test, expect } from "bun:test";
import dbus from "dbus-next";
import { mkdtemp, mkdir, writeFile, rm } from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import { startLinuxTray } from "../src/platform/linux-tray";
const { Interface } = dbus.interface;
const WATCHER = "org.kde.StatusNotifierWatcher";
class Watcher extends Interface {
 registered: string[] = [];
 constructor() { super(WATCHER); }
 RegisterStatusNotifierItem(name: string) { this.registered.push(name); }
}
Watcher.configureMembers({ methods: { RegisterStatusNotifierItem: { inSignature: "s", outSignature: "" } } });
async function until(check: () => boolean) {
 for (let i = 0; i < 150; i++) { if (check()) return; await Bun.sleep(20); }
 throw new Error("Tray event timed out");
}
test("SNI, DBusMenu, late watcher/restart, Chinese menus, autostart and clean stop", async () => {
 if (!process.env.FILE_BOX_TEST_PRIVATE_DBUS) throw new Error("Run with bun run test:linux (isolated D-Bus session required)");
 const root = await mkdtemp(path.join(os.tmpdir(), "filebox-dbus-"));
 const previous = process.env.XDG_CONFIG_HOME, desktop = process.env.XDG_CURRENT_DESKTOP, hypr = process.env.HYPRLAND_INSTANCE_SIGNATURE;
 process.env.XDG_CONFIG_HOME = path.join(root, "config");
 process.env.XDG_CURRENT_DESKTOP = "test"; delete process.env.HYPRLAND_INSTANCE_SIGNATURE;
 const host = dbus.sessionBus({ busAddress: process.env.DBUS_SESSION_BUS_ADDRESS!.replace("unix:path=", "unix:socket=") });
 host.on("error", () => {});
 const watcher = new Watcher();
 let tray: Awaited<ReturnType<typeof startLinuxTray>> | undefined;
 try {
  const assets = path.join(root, "assets"); await mkdir(assets);
  await writeFile(path.join(assets, "tray-32.argb"), Buffer.alloc(4096, 128));
  let opens = 0, exits = 0;
  tray = await startLinuxTray({ assets, executable: "/opt/File Box/filebox", data: path.join(root, "data"), onOpen: () => { opens++; }, onExit: () => { exits++; } });
  // The app starts first. A panel appearing later must still discover it.
  host.export("/StatusNotifierWatcher", watcher);
  await host.requestName(WATCHER, 4);
  await until(() => watcher.registered.includes(tray!.name));
  const itemObject = await host.getProxyObject(tray.name, "/StatusNotifierItem");
  const properties = itemObject.getInterface("org.freedesktop.DBus.Properties");
  const props = await properties.GetAll("org.kde.StatusNotifierItem");
  expect(props.Id.value).toBe("file-box");
  expect(props.IconName.value).toBe("");
  expect(props.ToolTip.value[0]).toBe("");
  expect(props.IconPixmap.value[0][2].length).toBe(4096);
  expect(Buffer.from(props.IconPixmap.value[0][2])).toEqual(Buffer.alloc(4096, 128));
  expect(props.Status.value).toBe("Active");
  const item = itemObject.getInterface("org.kde.StatusNotifierItem");
  await item.Activate(0, 0); expect(opens).toBe(1);
  const menuObject = await host.getProxyObject(tray.name, props.Menu.value);
  const menu = menuObject.getInterface("com.canonical.dbusmenu");
  const layout = await menu.GetLayout(0, -1, []);
  const children = layout[1][2].map((child: dbus.Variant) => child.value);
  expect(children.map((child: any) => child[1].label?.value).filter(Boolean)).toEqual(["打开 File Box", "开机自启", "退出 File Box"]);
  expect(children[1][1]["toggle-state"].value).toBe(0);
  await menu.Event(1, "clicked", new dbus.Variant("i", 0), 0); expect(opens).toBe(2);
  let updates = 0; menu.on("LayoutUpdated", () => { updates++; });
  await menu.Event(2, "clicked", new dbus.Variant("i", 0), 0);
  expect((await menu.GetProperty(2, "toggle-state")).value).toBe(1);
  expect(await Bun.file(path.join(process.env.XDG_CONFIG_HOME!, "autostart/file-box.desktop")).exists()).toBe(true);
  await until(() => updates > 0);
  await menu.Event(2, "clicked", new dbus.Variant("i", 0), 0);
  expect((await menu.GetProperty(2, "toggle-state")).value).toBe(0);
  await Promise.all([menu.Event(2, "clicked", new dbus.Variant("i", 0), 0), menu.Event(2, "clicked", new dbus.Variant("i", 0), 0)]);
  expect((await menu.GetProperty(2, "toggle-state")).value).toBe(0);
  const group = await menu.GetGroupProperties([1, 2], ["label"]);
  expect(Object.keys(group[0][1])).toEqual(["label"]);
  // Restart the panel and ensure registration is renewed.
  watcher.registered = []; await host.releaseName(WATCHER); await host.requestName(WATCHER, 4);
  await until(() => watcher.registered.includes(tray!.name));
  await menu.Event(4, "clicked", new dbus.Variant("i", 0), 0);
  await until(() => exits === 1);
  await tray.stop();
  const daemon = (await host.getProxyObject("org.freedesktop.DBus", "/org/freedesktop/DBus")).getInterface("org.freedesktop.DBus");
  await expect(daemon.GetNameOwner(tray.name)).rejects.toThrow();
 } finally {
  await tray?.stop(); host.disconnect();
  if (previous === undefined) delete process.env.XDG_CONFIG_HOME; else process.env.XDG_CONFIG_HOME = previous;
  if (desktop === undefined) delete process.env.XDG_CURRENT_DESKTOP; else process.env.XDG_CURRENT_DESKTOP = desktop;
  if (hypr === undefined) delete process.env.HYPRLAND_INSTANCE_SIGNATURE; else process.env.HYPRLAND_INSTANCE_SIGNATURE = hypr;
  await rm(root, { recursive: true, force: true });
 }
}, 15000);
