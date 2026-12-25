import dbus from "dbus-next";
import path from "node:path";
import { readFile } from "node:fs/promises";
import { createLinuxAutostart } from "./linux-autostart";
const { Interface, ACCESS_READ } = dbus.interface;
const { Variant, DBusError } = dbus;
const ITEM = "org.kde.StatusNotifierItem", WATCHER = "org.kde.StatusNotifierWatcher";
const MENU = "com.canonical.dbusmenu", MENU_PATH = "/StatusNotifierItem/Menu";
type Options = { assets: string; data: string; executable: string; onOpen: () => void; onExit: () => void; warn?: (message: string) => void };
const v = (signature: string, value: unknown) => new Variant(signature, value);

class TrayMenu extends Interface {
 Version = 3; TextDirection = "ltr"; Status = "normal"; IconThemePath: string[] = [];
 revision = 1; checked = false;
 private mutation: Promise<void> = Promise.resolve();
 constructor(private actions: Options, private startup: ReturnType<typeof createLinuxAutostart>) { super(MENU); }
 private properties(id: number): Record<string, dbus.Variant> {
  const common = { enabled: v("b", true), visible: v("b", true) };
  if (id === 0) return { "children-display": v("s", "submenu") };
  if (id === 1) return { ...common, label: v("s", "打开 File Box") };
  if (id === 2) return { ...common, enabled: v("b", !this.startup.managed), label: v("s", this.startup.managed ? "开机自启（由 Nix 管理）" : "开机自启"), "toggle-type": v("s", "checkmark"), "toggle-state": v("i", this.checked ? 1 : 0) };
  if (id === 3) return { type: v("s", "separator") };
  if (id === 4) return { ...common, label: v("s", "退出 File Box") };
  throw new DBusError("com.canonical.dbusmenu.Error.InvalidMenu", "Unknown item");
 }
 private props(id: number, names: string[]) {
  return Object.fromEntries(Object.entries(this.properties(id)).filter(([key]) => !names.length || names.includes(key)));
 }
 GetLayout(id: number, depth: number, names: string[]) {
  const layout = [id, this.props(id, names), id === 0 && depth !== 0 ? [1, 2, 3, 4].map(child => v("(ia{sv}av)", [child, this.props(child, names), []])) : []];
  return [this.revision, layout];
 }
 GetGroupProperties(ids: number[], names: string[]) { return (ids.length ? ids : [0, 1, 2, 3, 4]).map(id => [id, this.props(id, names)]); }
 GetProperty(id: number, name: string) {
  const property = this.properties(id)[name];
  if (!property) throw new DBusError("com.canonical.dbusmenu.Error.InvalidProperty", "Unknown property");
  return property;
 }
 async refresh() {
  const checked = await this.startup.enabled();
  if (checked !== this.checked) { this.checked = checked; this.revision++; this.LayoutUpdated(this.revision, 0); }
 }
 async AboutToShow(_id: number) { await this.refresh(); return false; }
 async AboutToShowGroup(ids: number[]) { await this.refresh(); return [[], ids.filter(id => id < 0 || id > 4)]; }
 async Event(id: number, event: string, _data: dbus.Variant, _time: number) {
  this.properties(id);
  if (event !== "clicked") return;
  if (id === 1) this.actions.onOpen();
  if (id === 2) {
   if (this.startup.managed) return;
   const operation = this.mutation.then(async () => {
    try { await this.startup.setEnabled(!await this.startup.enabled()); await this.refresh(); }
    catch { this.actions.warn?.("无法修改开机自启，请检查用户配置目录权限或自启配置"); throw new DBusError("com.canonical.dbusmenu.Error.Failed", "无法修改开机自启"); }
   });
   this.mutation = operation.catch(() => {});
   await operation;
  }
  if (id === 4) setTimeout(this.actions.onExit, 0);
 }
 async EventGroup(events: [number, string, dbus.Variant, number][]) {
  const errors: number[] = [];
  for (const event of events) { try { await this.Event(...event); } catch { errors.push(event[0]); } }
  return errors;
 }
 LayoutUpdated(revision: number, parent: number) { return [revision, parent]; }
 ItemsPropertiesUpdated(updated: unknown[], removed: unknown[]) { return [updated, removed]; }
}
TrayMenu.configureMembers({
 properties: Object.fromEntries(Object.entries({ Version: "u", TextDirection: "s", Status: "s", IconThemePath: "as" }).map(([name, signature]) => [name, { signature, access: ACCESS_READ }])),
 methods: {
  GetLayout: { inSignature: "iias", outSignature: "u(ia{sv}av)" },
  GetGroupProperties: { inSignature: "aias", outSignature: "a(ia{sv})" },
  GetProperty: { inSignature: "is", outSignature: "v" },
  Event: { inSignature: "isvu", outSignature: "" }, EventGroup: { inSignature: "a(isvu)", outSignature: "ai" },
  AboutToShow: { inSignature: "i", outSignature: "b" }, AboutToShowGroup: { inSignature: "ai", outSignature: "aiai" },
 },
 signals: { LayoutUpdated: { signature: "ui" }, ItemsPropertiesUpdated: { signature: "a(ia{sv})a(ias)" } },
});

class TrayItem extends Interface {
 Category = "ApplicationStatus"; Id = "file-box"; Title = "File Box"; Status = "Active"; WindowId = 0;
 IconName: string; IconThemePath: string; IconPixmap: unknown[]; ToolTip: unknown[];
 OverlayIconName = ""; OverlayIconPixmap: unknown[] = []; AttentionIconName = ""; AttentionIconPixmap: unknown[] = []; AttentionMovieName = "";
 ItemIsMenu = false; Menu = MENU_PATH;
 constructor(private actions: Options, pixels: Buffer) {
  super(ITEM);
  // Quickshell prioritizes a non-empty IconName over IconPixmap. A PNG path
  // treated as a theme name can show a placeholder instead of our robot.
  // Publish the actual image pixels and leave theme lookup disabled.
  this.IconName = "";
  this.IconThemePath = actions.assets;
  if (pixels.length !== 4096) throw new Error("机器人托盘像素资源缺失或损坏");
  this.IconPixmap = [[32, 32, pixels]];
  this.ToolTip = [this.IconName, this.IconPixmap, "File Box", "局域网与远程文件共享"];
 }
 Activate(_x: number, _y: number) { this.actions.onOpen(); }
 SecondaryActivate(_x: number, _y: number) { this.actions.onOpen(); }
 ContextMenu(_x: number, _y: number) { /* The host renders the exported DBusMenu. */ }
 Scroll(_delta: number, _orientation: string) {}
 NewIcon() {} NewTitle() {} NewToolTip() {} NewStatus(status: string) { return status; }
}
TrayItem.configureMembers({
 properties: Object.fromEntries(Object.entries({
  Category: "s", Id: "s", Title: "s", Status: "s", WindowId: "u", IconName: "s", IconThemePath: "s", IconPixmap: "a(iiay)",
  OverlayIconName: "s", OverlayIconPixmap: "a(iiay)", AttentionIconName: "s", AttentionIconPixmap: "a(iiay)", AttentionMovieName: "s",
  ToolTip: "(sa(iiay)ss)", ItemIsMenu: "b", Menu: "o",
 }).map(([name, signature]) => [name, { signature, access: ACCESS_READ }])),
 methods: { Activate: { inSignature: "ii" }, SecondaryActivate: { inSignature: "ii" }, ContextMenu: { inSignature: "ii" }, Scroll: { inSignature: "is" } },
 signals: { NewIcon: { signature: "" }, NewTitle: { signature: "" }, NewToolTip: { signature: "" }, NewStatus: { signature: "s" } },
});

export async function startLinuxTray(options: Options) {
 const address = process.env.DBUS_SESSION_BUS_ADDRESS;
 if (!address) throw new Error("没有桌面 D-Bus 会话，无法显示托盘");
 // Use Bun's Unix sockets rather than dbus-next's optional native usocket addon.
 const busAddress = address.split(";").map(part => part.startsWith("unix:path=") ? "unix:socket=" + decodeURIComponent(part.slice(10).split(",")[0]!) : part).join(";");
 const bus = dbus.sessionBus({ busAddress });
 const warn = options.warn ?? console.warn;
 const actions = { ...options, warn };
 let stopped = false;
 bus.on("error", () => { if (!stopped) warn("Linux 托盘 D-Bus 连接断开"); });
 const name = `org.kde.StatusNotifierItem-${process.pid}-1`;
 let daemon: dbus.ClientInterface | undefined;
 const register = async () => {
  if (stopped) return;
  try {
   const watcher = await bus.getProxyObject(WATCHER, "/StatusNotifierWatcher");
   if (!stopped) await watcher.getInterface(WATCHER).RegisterStatusNotifierItem(name);
  } catch { /* A bar may start later; NameOwnerChanged retries registration. */ }
 };
 const changed = (service: string, _old: string, owner: string) => {
  if (service === WATCHER && owner) void register();
 };
 try {
  const connected = await Promise.race([
   bus.requestName(name, 4),
   new Promise<never>((_, reject) => { const timer = setTimeout(() => reject(new Error("Linux D-Bus 连接超时")), 5000); timer.unref(); }),
  ]);
  if (connected !== 1) throw new Error("Linux 托盘名称注册失败");
  const pixels = await readFile(path.join(options.assets, "tray-32.argb")).catch(() => Buffer.alloc(0));
  const menu = new TrayMenu(actions, createLinuxAutostart({ executable: options.executable, data: options.data }));
  await menu.refresh();
  const item = new TrayItem(actions, pixels);
  bus.export("/StatusNotifierItem", item); bus.export(MENU_PATH, menu);
  daemon = (await bus.getProxyObject("org.freedesktop.DBus", "/org/freedesktop/DBus")).getInterface("org.freedesktop.DBus");
  daemon.on("NameOwnerChanged", changed);
  await register();
  return { name, async stop() {
   if (stopped) return;
   stopped = true; daemon?.off("NameOwnerChanged", changed);
   bus.unexport("/StatusNotifierItem", item); bus.unexport(MENU_PATH, menu); bus.disconnect();
  } };
 } catch (error) { stopped = true; bus.disconnect(); throw error; }
}
