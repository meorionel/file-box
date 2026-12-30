import path from "node:path";
import { mkdir, writeFile, access, rm } from "node:fs/promises";
import { buildFrontend } from "./scripts/build";
import { packageTarget } from "./scripts/package";
import { archiveDirectory } from "./scripts/archive";
import metadata from "./package.json";

const root = import.meta.dir;
process.chdir(root);
const targets = ["bun-darwin-arm64", "bun-darwin-x64", "bun-linux-x64", "bun-linux-arm64", "bun-windows-x64"];
if (process.argv.includes("--help")) {
 console.log("用法：bun run build-all.ts\n一次构建 macOS/Linux ZIP 和 Windows x64 NSIS 安装包，输出到 release/。\n需要 Bun、NSIS 3，以及非 Windows 系统上的 zip 命令。可用 MAKENSIS 指定 NSIS 路径。");
 process.exit(0);
}
if (process.argv.slice(2).length) throw new Error("不支持的参数，请使用 --help");
if (process.platform !== "win32" && !Bun.which("zip")) throw new Error("未找到 zip：请安装 zip 后重新构建");
let makensis = process.env.MAKENSIS || Bun.which("makensis");
if (!makensis && process.platform === "win32") {
 for (const base of [process.env["ProgramFiles(x86)"], process.env.ProgramFiles]) {
  if (!base) continue;
  const candidate = path.join(base, "NSIS/makensis.exe");
  try { await access(candidate); makensis = candidate; break; } catch {}
 }
}
if (!makensis) throw new Error("未找到 NSIS：请安装 NSIS 3 并将 makensis 加入 PATH，或设置 MAKENSIS=/path/to/makensis");
const prefix = process.platform === "win32" ? "/" : "-";
const probe = Bun.spawn([makensis, prefix + "VERSION"], { stdout: "pipe", stderr: "pipe" });
const version = (await new Response(probe.stdout).text()).trim();
if (await probe.exited !== 0 || !/^v?3\./.test(version)) throw new Error("需要 NSIS 3，可用 MAKENSIS 指定编译器");
console.log("NSIS: " + version);
await rm(path.join(root, "release/build-manifest.json"), { force: true });
const staging = path.join(root, "release/.build");
await rm(staging, { recursive: true, force: true });
const icon = await buildFrontend();
const outputs = [];
for (const target of targets) {
 console.log("正在编译: " + target);
 const result = await packageTarget(target, icon, staging);
 if (!target.startsWith("bun-windows-")) {
  const archive = path.join(root, "release", `FileBox-${metadata.version}-${target.slice(4)}.zip`);
  console.log("正在打包: " + path.basename(archive));
  await archiveDirectory(result.directory, archive);
  outputs.push({ target, archive: path.relative(root, archive) });
 }
}
const installers = path.join(root, "release");
await mkdir(installers, { recursive: true });
const installer = path.join(installers, `FileBox-${metadata.version}-windows-x64-setup.exe`);
console.log("正在生成 NSIS 安装包");
const compiler = Bun.spawn([
 makensis, prefix + "V2",
 prefix + "DPAYLOAD_DIR=" + path.join(staging, "bun-windows-x64"),
 prefix + "DINSTALLER_OUT=" + installer,
 prefix + "DAPP_VERSION=" + metadata.version,
 path.join(root, "installer/windows.nsi"),
], { cwd: root, stdout: "inherit", stderr: "inherit" });
if (await compiler.exited !== 0) throw new Error("NSIS 安装包构建失败");
await rm(staging, { recursive: true, force: true });
const manifest = { version: metadata.version, builtAt: new Date().toISOString(), outputs, installer: path.relative(root, installer) };
await writeFile(path.join(root, "release/build-manifest.json"), JSON.stringify(manifest, null, 2) + "\n");
console.log("全部构建完成：\n" + outputs.map(item => item.archive).join("\n") + "\n" + manifest.installer);
