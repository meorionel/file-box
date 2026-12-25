import { spawn } from "node:child_process";

// Windows paths cannot contain quotes. Reject control characters before creating a Run value.
export function startupCommand(executable: string, data: string) {
 for (const value of [executable, data]) if (!value || /["\r\n\0]/.test(value)) throw new Error("无效的自启路径");
 const quote = (value: string) => '"' + value.replace(/(\\+)$/, "$1$1") + '"';
 const command = `${quote(executable)} --autostart --data-dir ${quote(data)}`;
 if (command.length > 260) throw new Error("自启路径过长，请将程序和数据目录移到较短的路径");
 return command;
}
export function shouldOpenBrowser(args = process.argv, env = process.env) {
 return !args.includes("--autostart") && env.FILE_BOX_NO_OPEN !== "1";
}
export function openBrowser(address: string) {
 const [command, ...args] = process.platform === "win32"
  ? ["rundll32.exe", "url.dll,FileProtocolHandler", address]
  : process.platform === "darwin" ? ["open", address] : ["xdg-open", address];
 const child = spawn(command!, args, { stdio: "ignore", windowsHide: true });
 child.on("error", () => console.error("请手动打开浏览器访问本机地址"));
 child.unref();
}
