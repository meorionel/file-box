import { expect, test } from "bun:test";
import { shouldOpenBrowser, startupCommand } from "../src/platform/launch";

test("autostart is silent, manual launch opens browser, explicit override is respected", () => {
 expect(shouldOpenBrowser(["filebox.exe"], {})).toBe(true);
 expect(shouldOpenBrowser(["filebox.exe", "--autostart"], {})).toBe(false);
 expect(shouldOpenBrowser(["filebox.exe", "--autostart"], { FILE_BOX_NO_OPEN: "0" })).toBe(false);
 expect(shouldOpenBrowser(["filebox.exe"], { FILE_BOX_NO_OPEN: "1" })).toBe(false);
});
test("startup command quotes executable/data paths and escapes trailing Windows slashes", () => {
 expect(startupCommand("C:\\Program Files\\File Box\\filebox.exe", "C:\\用户\\File Box"))
  .toBe('"C:\\Program Files\\File Box\\filebox.exe" --autostart --data-dir "C:\\用户\\File Box"');
 expect(startupCommand("C:\\FileBox\\filebox.exe", "D:\\")).toEndWith('"D:\\\\"');
 for (const value of ['x"y', "x\ny", "x\0y", ""]) expect(() => startupCommand(value, "C:\\data")).toThrow();
 expect(() => startupCommand("C:\\" + "x".repeat(261), "C:\\data")).toThrow("自启路径过长");
});

test("bundled PowerShell command preserves Chinese labels and registry backslashes", async () => {
 const { mkdtemp, writeFile, rm } = await import("node:fs/promises");
 const { tmpdir } = await import("node:os");
 const { join, resolve } = await import("node:path");
 const { pathToFileURL } = await import("node:url");
 const directory = await mkdtemp(join(tmpdir(), "filebox-tray-encoding-"));
 try {
  const bundle = await Bun.build({
   entrypoints: [resolve(import.meta.dir, "../src/platform/windows-tray-script.ts")],
   target: "bun",
  });
  expect(bundle.success).toBe(true);
  const output = join(directory, "tray.mjs");
  await writeFile(output, await bundle.outputs[0]!.text());
  const { trayScript } = await import(pathToFileURL(output).href);
  // Match the actual UTF-16LE / Base64 transport used by -EncodedCommand.
  const command = Buffer.from(Buffer.from(trayScript, "utf16le").toString("base64"), "base64").toString("utf16le");
  for (const label of ["打开 File Box", "开机自启", "退出 File Box", "无法修改开机自启"]) expect(command).toContain(label);
  expect(command).not.toMatch(/\\u[0-9a-f]{4}/i);
  expect(command).toContain("$keyPath = 'Software\\Microsoft\\Windows\\CurrentVersion\\Run'");
 } finally { await rm(directory, { recursive: true, force: true }); }
});
