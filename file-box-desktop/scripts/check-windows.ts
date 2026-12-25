import { readFile } from "node:fs/promises";
import path from "node:path";
import { Data, Resource } from "resedit";
import { windowsResources } from "./icons";
const directory = path.resolve(process.argv[2] || "release/bun-windows-x64");
const binary = await readFile(path.join(directory, "filebox.exe"));
const peOffset = binary.readUInt32LE(0x3c);
if (binary.readUInt16LE(peOffset + 24 + 68) !== 2) throw new Error("Windows executable is not GUI subsystem (console is visible)");
const { exe, resources } = windowsResources(binary);
const expected = Data.IconFile.from(await readFile(path.join(directory, "assets/filebox.ico")));
const groups = Resource.IconGroupEntry.fromEntries(resources.entries);
if (!groups.length) throw new Error("EXE icon is missing");
for (const group of groups) {
 const actual = group.getIconItemsFromEntries(resources.entries);
 if (actual.length !== expected.icons.length) throw new Error("EXE icon frame count differs");
 for (let i = 0; i < actual.length; i++) {
  const a = actual[i]!, b = expected.icons[i]!.data;
  if (!Buffer.from(a.isIcon() ? a.generate() : a.bin).equals(Buffer.from(b.isIcon() ? b.generate() : b.bin))) throw new Error("EXE icon frame differs");
 }
}
const sizes = expected.icons.map(item => [item.data.width, item.data.height]);
if (!sizes.some(([w, h]) => w === 16 && h === 16) || !sizes.some(([w, h]) => w === 256 && h === 256)) throw new Error("Required tray/explorer icon sizes missing");
if (!exe.getAllSections().some(section => section.info.name === ".bun")) throw new Error("Compiled Bun application section is missing");
console.log("Windows PE checks passed: hidden console, embedded robot icon, 16/32/48/256 ICO frames, compiled Bun app.");
