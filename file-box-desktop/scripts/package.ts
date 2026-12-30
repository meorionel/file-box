import { mkdir, cp } from "node:fs/promises";
import path from "node:path";
import { applyWindowsIcon, prepareIcons } from "./icons";
import { buildFrontend } from "./build";
export async function packageTarget(target: string, preparedIcon?: string, outputRoot = "release") {
 if (!/^bun-(linux|darwin|windows)-(x64|arm64)$/.test(target)) throw new Error("不支持的打包目标: " + target);
 const windows = target.startsWith("bun-windows-");
 const directory = path.resolve(outputRoot, target);
 await mkdir(directory, { recursive: true });
 const icon = preparedIcon ?? await prepareIcons();
 const executable = path.join(directory, windows ? "filebox.exe" : "filebox");
 const flags = windows ? ["--windows-hide-console"] : [];
 // Bun's native resource flags require a Windows build host.
 if (windows && process.platform === "win32") flags.push("--windows-icon", icon);
 // Nix builds only for the native host and must not download another runtime.
 const native = process.env.FILE_BOX_NATIVE_COMPILE === "1";
 if (native && target !== `bun-${process.platform}-${process.arch}`) throw new Error("Native compilation requires the host target");
 const targetFlags = native ? [] : [`--target=${target}`];
 const child = Bun.spawn([process.execPath, "build", "--compile", ...targetFlags, "src/main.ts", "--external", "vite", "--external", "usocket", "--external", "x11", ...flags, "--outfile", executable], { stdout: "inherit", stderr: "inherit" });
 if (await child.exited) throw new Error("编译失败: " + target);
 if (windows && process.platform !== "win32") await applyWindowsIcon(executable, icon);
 await mkdir(path.join(directory, "assets"), { recursive: true });
 await cp(icon, path.join(directory, "assets/filebox.ico"));
 await cp("assets/tray-32.argb", path.join(directory, "assets/tray-32.argb"));
 await cp("assets/toolbox-robot.png", path.join(directory, "assets/toolbox-robot.png"));
 await cp("dist/client", path.join(directory, "client"), { recursive: true });

 return { target, directory, executable };
}
if (import.meta.main) {
 const icon = await buildFrontend();
 await packageTarget(process.argv[2] || `bun-${process.platform}-${process.arch}`, icon);
}
