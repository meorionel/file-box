import { cp, mkdir, readFile, writeFile } from "node:fs/promises";
import path from "node:path";
import pngToIco from "png-to-ico";
import { PNG } from "pngjs";
import { Data, NtExecutable, NtExecutableResource, Resource } from "resedit";

const root = path.resolve(import.meta.dir, "..");
export async function prepareIcons() {
 await mkdir(path.join(root, "public"), { recursive: true });
 const source = path.join(root, "assets/toolbox-robot.png");
 await cp(source, path.join(root, "public/icon.png"));
 const ico = Data.IconFile.from(await pngToIco(source));
 // PNG-compress the 256px frame, keeping the smaller Windows tray frames as DIBs.
 // Keeping resource sizes small also avoids moving the compiled Bun sections.
 for (const item of ico.icons) {
  if (!item.data.isIcon() || (item.data.width || item.data.bitmapInfo.width) !== 256 || (item.data.height || item.data.bitmapInfo.height / 2) !== 256) continue;
  const png = new PNG({ width: 256, height: 256 });
  const pixels = new Uint8Array(item.data.pixels);
  for (let y = 0; y < 256; y++) for (let x = 0; x < 256; x++) {
   const src = ((255 - y) * 256 + x) * 4, dest = (y * 256 + x) * 4;
   png.data[dest] = pixels[src + 2]!;
   png.data[dest + 1] = pixels[src + 1]!;
   png.data[dest + 2] = pixels[src]!;
   png.data[dest + 3] = pixels[src + 3]!;
  }
  item.data = Data.RawIconItem.from(PNG.sync.write(png), 256, 256, 32);
 }
 const frame = ico.icons.find(item => item.data.isIcon() && item.data.width === 32)!.data;
 if (!frame.isIcon()) throw new Error("Missing 32px icon");
 const bgra = new Uint8Array(frame.pixels), argb = Buffer.alloc(32 * 32 * 4);
 for (let y = 0; y < 32; y++) for (let x = 0; x < 32; x++) {
  const src = ((31 - y) * 32 + x) * 4, dest = (y * 32 + x) * 4;
  argb[dest] = bgra[src + 3]!; argb[dest + 1] = bgra[src + 2]!;
  argb[dest + 2] = bgra[src + 1]!; argb[dest + 3] = bgra[src]!;
 }
 await writeFile(path.join(root, "assets/tray-32.argb"), argb);
 const icon = path.join(root, "assets/filebox.ico");
 await writeFile(icon, new Uint8Array(ico.generate()));
 return icon;
}

// Bun appends .bun after .rsrc, while the resource parser expects .rsrc last.
// A header-only parser view leaves the actual executable completely untouched.
export function windowsResources(input: Buffer) {
 const exe = NtExecutable.from(input);
 const sections = exe.getAllSections();
 const index = sections.findIndex(section => section.info.name === ".rsrc");
 if (index < 0) throw new Error("Windows executable has no resource section");
 const view = Buffer.from(input);
 const peOffset = view.readUInt32LE(0x3c);
 view.writeUInt16LE(index + 1, peOffset + 6);
 return { exe, section: sections[index]!, resources: NtExecutableResource.from(NtExecutable.from(view)) };
}

export async function applyWindowsIcon(executable: string, icon: string) {
 const input = await readFile(executable);
 const { exe, section, resources } = windowsResources(input);
 const ico = Data.IconFile.from(await readFile(icon));
 const groups = Resource.IconGroupEntry.fromEntries(resources.entries);
 for (const group of groups.length ? groups : [{ id: 1, lang: 1033 }]) {
  Resource.IconGroupEntry.replaceIconsForResource(resources.entries, group.id, group.lang, ico.icons.map(item => item.data));
 }
 // Fail rather than relocate executable sections or change the embedded app.
 const generated = resources.generateResourceData(section.info.virtualAddress, exe.getFileAlignment(), true, false);
 if (generated.bin.byteLength > section.info.sizeOfRawData) throw new Error("图标超过 Windows 资源空间，请在 Windows 上原生打包");
 const output = Buffer.from(input);
 const start = section.info.pointerToRawData;
 output.fill(0, start, start + section.info.sizeOfRawData);
 Buffer.from(generated.bin).copy(output, start);
 const verified = windowsResources(output);
 const actual = Resource.IconGroupEntry.fromEntries(verified.resources.entries);
 if (!actual.length || actual[0]!.icons.length !== ico.icons.length) throw new Error("Windows 图标资源验证失败");
 if (!output.subarray(0, start).equals(input.subarray(0, start)) ||
     !output.subarray(start + section.info.sizeOfRawData).equals(input.subarray(start + section.info.sizeOfRawData))) throw new Error("Windows 程序资源外的数据被修改");
 await writeFile(executable, output);
}
