import { mkdir, readFile, writeFile, rename, rm, realpath, stat } from "node:fs/promises";
import path from "node:path";
import os from "node:os";
const marker = "# File Box managed autostart";
const begin = "# BEGIN File Box autostart";
const end = "# END File Box autostart";
const missing = (e: unknown) => (e as NodeJS.ErrnoException).code === "ENOENT";
async function read(file: string) { try { return await readFile(file, "utf8"); } catch (e) { if (missing(e)) return ""; throw e; } }
async function atomic(file: string, content: string, mode = 0o600) {
 await mkdir(path.dirname(file), { recursive: true });
 const temp = file + ".filebox-" + process.pid + ".tmp";
 try { await writeFile(temp, content, { mode, flag: "wx" }); await rename(temp, file); }
 finally { await rm(temp, { force: true }); }
}
export function shellQuote(value: string) {
 if (!value || /[\0\r\n]/.test(value)) throw new Error("自启路径无效");
 return "'" + value.replaceAll("'", "'\\''") + "'";
}
export function createLinuxAutostart(options: { executable: string; data: string; env?: NodeJS.ProcessEnv }) {
 const env = options.env ?? process.env;
 // A declarative package owns autostart; never inspect or write desktop/Hyprland files.
 const managed = env.FILE_BOX_MANAGED_AUTOSTART === "0" || env.FILE_BOX_MANAGED_AUTOSTART === "1";
 if (managed) return {
  managed: true,
  async enabled() { return env.FILE_BOX_MANAGED_AUTOSTART === "1"; },
  async setEnabled(_value: boolean) { throw new Error("开机自启由 Nix / Home Manager 管理"); },
 };
 const config = path.resolve(env.XDG_CONFIG_HOME || path.join(os.homedir(), ".config"));
 const desktop = path.join(config, "autostart/file-box.desktop");
 const launcher = path.join(config, "filebox/autostart.sh");
 const hypr = path.resolve(env.FILE_BOX_HYPRLAND_CONFIG || path.join(config, "hypr/hyprland.conf"));
 const strip = (text: string) => {
  const a = text.indexOf(begin), b = text.indexOf(end);
  if (a < 0 && b < 0) return text;
  if (a < 0 || b < a || text.indexOf(begin, a + begin.length) >= 0) throw new Error("Hyprland 自启标记不完整，请检查配置");
  return text.slice(0, a) + text.slice(b + end.length).replace(/^\r?\n/, "");
 };
 const enabled = async () => {
  const entry = await read(desktop);
  const conf = await read(hypr);
  return (entry.includes(marker) && !/^Hidden=true$/m.test(entry)) || conf.includes(begin);
 };
 return {
  managed: false,
  enabled,
  async setEnabled(value: boolean) {
   const entry = await read(desktop);
   if (entry && !entry.includes(marker)) throw new Error("已有同名自启配置，未覆盖");
   const conf = await read(hypr);
   const clean = strip(conf);
   const hyprSession = /hyprland/i.test(env.XDG_CURRENT_DESKTOP || "") || !!env.HYPRLAND_INSTANCE_SIGNATURE;
   if (value) {
    const script = "#!/bin/sh\n" + marker + "\nexec " + [options.executable, "--autostart", "--data-dir", options.data].map(shellQuote).join(" ") + "\n";
    await atomic(launcher, script, 0o700);
   }
   // Preserve a symlinked main Hyprland config and its file permissions.
   if (conf && (conf !== clean || (value && hyprSession))) {
    if (value && hyprSession && /[$#\r\n]/.test(launcher)) throw new Error("Hyprland 自启脚本路径包含不支持的字符");
    const target = await realpath(hypr);
    const next = value && hyprSession ? clean + (clean.endsWith("\n") ? "" : "\n") + begin + "\nexec-once = /bin/sh " + shellQuote(launcher) + "\n" + end + "\n" : clean;
    await atomic(target, next, (await stat(target)).mode & 0o777);
   }
   if (value && !(hyprSession && conf)) {
    // Desktop Entry Exec quoting differs from shell quoting.
    const arg = '"' + launcher.replace(/[%]/g, "%%").replace(/[\\`"$]/g, "\\$&") + '"';
    await atomic(desktop, "[Desktop Entry]\n" + marker + "\nType=Application\nName=File Box\nExec=/bin/sh " + arg + "\nTerminal=false\nStartupNotify=false\nX-GNOME-Autostart-enabled=true\n");
   } else if (entry) await rm(desktop, { force: true });
  },
 };
}
