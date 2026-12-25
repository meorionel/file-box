import path from 'node:path';
import os from 'node:os';
import { mkdir, readFile } from 'node:fs/promises';
export async function configuration() {
 const defaults = process.platform === 'win32' ? path.join(process.env.LOCALAPPDATA || path.join(os.homedir(), 'AppData/Local'), 'FileBox') : process.platform === 'darwin' ? path.join(os.homedir(), 'Library/Application Support/FileBox') : path.join(process.env.XDG_DATA_HOME || path.join(os.homedir(), '.local/share'), 'filebox');
 const data = path.resolve(process.env.FILE_BOX_DATA_DIR || defaults);
 await mkdir(data, { recursive: true, mode: 0o700 });
 let config: { storageDir?: string; tcpPort?: number; httpPort?: number } = {};
 try { config = JSON.parse(await readFile(path.join(data, 'config.json'), 'utf8')); } catch (e) { if ((e as NodeJS.ErrnoException).code !== 'ENOENT') throw e; }
 const port = (value: unknown, fallback: number) => { const n = Number(value ?? fallback); if (!Number.isInteger(n) || n < 0 || n > 65535) throw new Error('无效端口'); return n; };
 return { data, storage: path.resolve(process.env.FILE_BOX_STORAGE_DIR || config.storageDir || path.join(data, 'files')), httpPort: port(process.env.FILE_BOX_HTTP_PORT ?? config.httpPort, 38456), tcpPort: port(process.env.FILE_BOX_TCP_PORT ?? config.tcpPort, 38457) };
}
