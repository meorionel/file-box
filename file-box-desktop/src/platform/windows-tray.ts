import { spawn } from "node:child_process";
import { createInterface } from "node:readline";
import path from "node:path";
import { startupCommand } from "./launch";
import { trayScript } from "./windows-tray-script";

export async function startWindowsTray(options: {
 icon: string; data: string; onOpen: () => void; onExit: () => void;
}) {
 const powershell = path.join(process.env.SystemRoot || "C:\\Windows", "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
 let command = "";
 try { command = startupCommand(process.execPath, options.data); } catch { /* Menu reports an invalid path without disabling the tray. */ }
 const child = spawn(powershell, ["-NoLogo", "-NoProfile", "-NonInteractive", "-STA", "-WindowStyle", "Hidden", "-EncodedCommand", Buffer.from(trayScript, "utf16le").toString("base64")], {
  windowsHide: true,
  stdio: ["pipe", "pipe", "pipe"],
  env: { ...process.env, FILEBOX_TRAY_ICON: options.icon, FILEBOX_TRAY_STARTUP: command },
 });
 let stopping = false;
 let ready = false;
 let rejectReady: (error: Error) => void = () => {};
 const lines = createInterface({ input: child.stdout });
 const initialized = new Promise<void>((resolve, reject) => {
  rejectReady = reject;
  lines.on("line", line => {
   if (line === "ready") { ready = true; resolve(); }
   else if (line === "open" && ready && !stopping) options.onOpen();
   else if (line === "exit" && ready && !stopping) options.onExit();
  });
 });
 // Consume output without logging environment data or allowing a full stderr pipe to block the helper.
 child.stderr.resume();
 const finished = new Promise<void>(resolve => {
  child.once("close", () => {
   lines.close(); resolve();
   if (!ready) rejectReady(new Error("Windows 托盘无法启动，请检查 PowerShell/WinForms 是否可用"));
   else if (!stopping) options.onExit();
  });
 });
 child.once("error", () => rejectReady(new Error("无法启动 Windows PowerShell 托盘")));
 child.stdin.on("error", () => {}); // The helper may have exited before shutdown.
 const stop = async () => {
  if (stopping) return finished;
  stopping = true;
  child.stdin.end("stop\n");
  const timer = setTimeout(() => child.kill(), 3000);
  try { await finished; } finally { clearTimeout(timer); }
 };
 const timeout = setTimeout(() => rejectReady(new Error("Windows 托盘启动超时")), 15000);
 try { await initialized; return { stop }; }
 catch (error) { await stop(); throw error; }
 finally { clearTimeout(timeout); }
}
