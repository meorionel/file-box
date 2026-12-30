import path from "node:path";
import { rm, rename } from "node:fs/promises";

export async function archiveDirectory(directory: string, destination: string) {
 const temporary = destination + ".tmp.zip";
 await rm(temporary, { force: true });
 try {
  const command = process.platform === "win32"
   ? ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
      "Compress-Archive -LiteralPath $env:FILEBOX_ARCHIVE_SOURCE -DestinationPath $env:FILEBOX_ARCHIVE_DESTINATION -CompressionLevel Optimal"]
   : ["zip", "-q", "-r", temporary, path.basename(directory)];
  const child = Bun.spawn(command, {
   cwd: path.dirname(directory), stdout: "inherit", stderr: "inherit",
   env: { ...process.env, FILEBOX_ARCHIVE_SOURCE: directory, FILEBOX_ARCHIVE_DESTINATION: temporary },
  });
  if (await child.exited !== 0) throw new Error("ZIP 打包失败: " + directory);
  await rename(temporary, destination);
 } finally {
  await rm(temporary, { force: true });
 }
}
