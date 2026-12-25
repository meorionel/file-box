import { test, expect } from "bun:test";
import { mkdtemp, readFile, writeFile, mkdir, rm, symlink, lstat } from "node:fs/promises";
import path from "node:path";
import os from "node:os";
import { createLinuxAutostart } from "../src/platform/linux-autostart";

test("XDG autostart is opt-in and launcher preserves special path arguments", async () => {
 const root = await mkdtemp(path.join(os.tmpdir(), "filebox-xdg-"));
 try {
  const config = path.join(root, "config with spaces");
  const executable = path.join(root, "filebox '$% robot");
  const data = path.join(root, "数据 '$%#");
  await writeFile(executable, '#!/bin/sh\nprintf "%s\\n" "$@" > "$ARGS_CAPTURE"\n', { mode: 0o700 });
  const autostart = createLinuxAutostart({ executable, data, env: { XDG_CONFIG_HOME: config, XDG_CURRENT_DESKTOP: "KDE" } });
  expect(await autostart.enabled()).toBe(false);
  expect(await Bun.file(path.join(config, "autostart/file-box.desktop")).exists()).toBe(false);
  await autostart.setEnabled(true);
  expect(await autostart.enabled()).toBe(true);
  const desktop = await readFile(path.join(config, "autostart/file-box.desktop"), "utf8");
  expect(desktop).toContain("Terminal=false");
  const output = path.join(root, "args");
  const child = Bun.spawn(["/bin/sh", path.join(config, "filebox/autostart.sh")], { env: { ...process.env, ARGS_CAPTURE: output } });
  expect(await child.exited).toBe(0);
  expect((await readFile(output, "utf8")).split("\n")).toEqual(["--autostart", "--data-dir", data, ""]);
  await autostart.setEnabled(false);
  expect(await autostart.enabled()).toBe(false);
 } finally { await rm(root, { recursive: true, force: true }); }
});
test("Hyprland toggle preserves symlinked config and removes only its managed block", async () => {
 const root = await mkdtemp(path.join(os.tmpdir(), "filebox-hypr-"));
 try {
  const file = path.join(root, "dotfiles.conf"), config = path.join(root, "hypr/hyprland.conf");
  await mkdir(path.dirname(config));
  const original = "# 我的配置\nexec-once = caelestia shell\n";
  await writeFile(file, original); await symlink(file, config);
  const autostart = createLinuxAutostart({ executable: "/opt/File Box/filebox", data: "/tmp/filebox", env: { XDG_CONFIG_HOME: root, XDG_CURRENT_DESKTOP: "Hyprland" } });
  await autostart.setEnabled(true);
  expect((await lstat(config)).isSymbolicLink()).toBe(true);
  const content = await readFile(config, "utf8");
  expect(content).toStartWith(original);
  expect(content).toContain("exec-once = /bin/sh ");
  expect(await Bun.file(path.join(root, "autostart/file-box.desktop")).exists()).toBe(false);
  expect(await autostart.enabled()).toBe(true);
  await autostart.setEnabled(true);
  expect((await readFile(config, "utf8")).split("# BEGIN File Box autostart").length).toBe(2);
  await autostart.setEnabled(false);
  expect(await readFile(config, "utf8")).toBe(original);
  expect(await autostart.enabled()).toBe(false);
 } finally { await rm(root, { recursive: true, force: true }); }
});
test("unowned desktop entries are not overwritten", async () => {
 const root = await mkdtemp(path.join(os.tmpdir(), "filebox-owned-"));
 try {
  await mkdir(path.join(root, "autostart")); const file = path.join(root, "autostart/file-box.desktop");
  await writeFile(file, "user entry");
  const autostart = createLinuxAutostart({ executable: "/opt/filebox", data: "/tmp/filebox", env: { XDG_CONFIG_HOME: root } });
  await expect(autostart.setEnabled(true)).rejects.toThrow("未覆盖");
  expect(await readFile(file, "utf8")).toBe("user entry");
 } finally { await rm(root, { recursive: true, force: true }); }
});

test("declarative autostart reports its state without changing either desktop or Hyprland configuration", async () => {
 const root = await mkdtemp(path.join(os.tmpdir(), "filebox-managed-"));
 try {
  await mkdir(path.join(root, "hypr"));
  const conf = path.join(root, "hypr/hyprland.conf");
  await writeFile(conf, "# Home Manager configuration\n");
  for (const state of ["0", "1"]) {
   const startup = createLinuxAutostart({ executable: "/nix/store/filebox", data: "/tmp/data", env: {
    XDG_CONFIG_HOME: root, XDG_CURRENT_DESKTOP: "Hyprland", FILE_BOX_MANAGED_AUTOSTART: state,
   } });
   expect(startup.managed).toBe(true);
   expect(await startup.enabled()).toBe(state === "1");
   await expect(startup.setEnabled(state !== "1")).rejects.toThrow("Home Manager");
   expect(await readFile(conf, "utf8")).toBe("# Home Manager configuration\n");
   expect(await Bun.file(path.join(root, "autostart/file-box.desktop")).exists()).toBe(false);
   expect(await Bun.file(path.join(root, "filebox/autostart.sh")).exists()).toBe(false);
  }
 } finally { await rm(root, { recursive: true, force: true }); }
});
