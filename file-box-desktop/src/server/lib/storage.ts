import type { Database } from "bun:sqlite";
let database: Database | undefined;
export function useDatabase(db?: Database) { database = db; }
import { randomUUID } from "node:crypto";
import { mkdir, open, readFile, readdir, rename, rm, writeFile } from "node:fs/promises";
import path from "node:path";
import { Readable, Transform } from "node:stream";
import { pipeline } from "node:stream/promises";

export const MAX_UPLOAD_BYTES = 100_000_000;
export type SharedFile = {
  id: string;
  name: string;
  size: number;
  mime: string;
  uploadedAt: string;
};

export class FileError extends Error {
  status: number;

  constructor(message: string, status: number) {
    super(message);
    this.status = status;
  }
}

const directory = () => path.resolve(process.env.FILE_BOX_STORAGE_DIR || ".data/files");
const validId = (id: string) => /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(id);
const missing = (error: unknown) => (error as NodeJS.ErrnoException).code === "ENOENT";

export async function listFiles(): Promise<SharedFile[]> {
  await mkdir(directory(), { recursive: true });
  if (database) return database.query("SELECT metadata FROM files ORDER BY json_extract(metadata, '$.uploadedAt') DESC").all().map((row: any) => JSON.parse(row.metadata));
  const entries = await readdir(directory());
  const files = await Promise.all(entries.filter((name) => name.endsWith(".json") && validId(name.slice(0, -5))).map(async (name) => {
    try {
      return JSON.parse(await readFile(path.join(directory(), name), "utf8")) as SharedFile;
    } catch (error) {
      if (missing(error)) return null; // Another device may have just deleted it.
      throw error;
    }
  }));
  return files.filter((file) => file !== null).sort((a, b) => b.uploadedAt.localeCompare(a.uploadedAt));
}

export async function saveFile(request: Request): Promise<SharedFile> {
  const name = new URL(request.url).searchParams.get("name") ?? "";
  if (!name.trim() || name.length > 512 || /[\x00-\x1f\x7f/\\]/.test(name)) {
    throw new FileError("文件名为空、过长或包含不支持的字符", 400);
  }
  const declared = request.headers.get("x-file-size") ?? request.headers.get("content-length");
  if (!declared || !/^\d+$/.test(declared)) throw new FileError("缺少有效的文件大小", 411);
  const expected = Number(declared);
  if (!Number.isSafeInteger(expected) || expected > MAX_UPLOAD_BYTES) throw new FileError("单个文件不能超过 100 MB", 413);
  const mime = request.headers.get("content-type") || "application/octet-stream";
  if (mime.length > 255) throw new FileError("文件类型过长", 400);
  const id = randomUUID();
  const base = path.join(directory(), id);
  await mkdir(directory(), { recursive: true });
  let size = 0;
  try {
    const handle = await open(base + ".part", "wx");
    const limit = new Transform({
      transform(chunk: Buffer, _encoding, callback) {
        size += chunk.length;
        if (size > MAX_UPLOAD_BYTES || size > expected) {
          callback(new FileError("文件内容超过声明的大小或 100 MB 上限", 413));
        } else {
          callback(null, chunk);
        }
      },
    });
    await pipeline(request.body ? Readable.fromWeb(request.body as unknown as import("node:stream/web").ReadableStream) : Readable.from([]), limit, handle.createWriteStream());
    if (size !== expected) throw new FileError("文件未完整传输，请重试", 400);
    const file: SharedFile = { id, name, size, mime, uploadedAt: new Date().toISOString() };
    await rename(base + ".part", base + ".bin");
    await writeFile(base + ".json.part", JSON.stringify(file), { flag: "wx" });
    await rename(base + ".json.part", base + ".json");
    database?.query("INSERT INTO files VALUES (?, ?)").run(file.id, JSON.stringify(file));
    return file;
  } catch (error) {
    await Promise.all([".part", ".bin", ".json.part", ".json"].map((suffix) => rm(base + suffix, { force: true })));
    throw error;
  }
}

async function getFile(id: string): Promise<SharedFile> {
  if (!validId(id)) throw new FileError("文件不存在", 404);
  try {
    if (database) { const row = database.query("SELECT metadata FROM files WHERE id = ?").get(id) as { metadata: string } | null; if (!row) throw new FileError("文件不存在", 404); return JSON.parse(row.metadata); }
    return JSON.parse(await readFile(path.join(directory(), id + ".json"), "utf8"));
  } catch (error) {
    if (missing(error)) throw new FileError("文件不存在", 404);
    throw error;
  }
}

export async function downloadFile(id: string) {
  const file = await getFile(id);
  try {
    const handle = await open(path.join(directory(), id + ".bin"), "r");
    const name = encodeURIComponent(file.name).replace(/[!'()*]/g, (char) => `%${char.charCodeAt(0).toString(16).toUpperCase()}`);
    return new Response(Readable.toWeb(handle.createReadStream()) as unknown as ReadableStream<Uint8Array>, {
      headers: {
        "Content-Type": "application/octet-stream",
        "Content-Length": String(file.size),
        "Content-Disposition": `attachment; filename="download"; filename*=UTF-8''${name}`,
        "Cache-Control": "no-store",
        "X-Content-Type-Options": "nosniff",
      },
    });
  } catch (error) {
    if (missing(error)) throw new FileError("文件不存在", 404);
    throw error;
  }
}

export async function deleteFile(id: string) {
  if (!validId(id)) throw new FileError("文件不存在", 404);
  database?.query("DELETE FROM files WHERE id = ?").run(id);
  await rm(path.join(directory(), id + ".json"), { force: true });
  await rm(path.join(directory(), id + ".bin"), { force: true });
}
