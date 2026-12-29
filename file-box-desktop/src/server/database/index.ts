import { Database } from 'bun:sqlite';
import { randomUUID } from 'node:crypto';
import path from 'node:path';
import { readdir, readFile, copyFile, mkdir } from 'node:fs/promises';
export async function initializeDatabase(data: string, storage: string) {
 await mkdir(storage, { recursive: true, mode: 0o700 });
 const db = new Database(path.join(data, 'filebox.sqlite'), { create: true });
 db.exec('PRAGMA journal_mode=WAL; CREATE TABLE IF NOT EXISTS migrations(name TEXT PRIMARY KEY); CREATE TABLE IF NOT EXISTS files(id TEXT PRIMARY KEY, metadata TEXT NOT NULL); CREATE TABLE IF NOT EXISTS devices(name TEXT PRIMARY KEY, metadata TEXT NOT NULL); CREATE TABLE IF NOT EXISTS pairings(id TEXT PRIMARY KEY, public_key TEXT NOT NULL);');
 db.exec('CREATE TABLE IF NOT EXISTS settings(key TEXT PRIMARY KEY, value TEXT NOT NULL);');
 return db;
}
export function persistentDeviceId(db: Database): string {
 db.query("INSERT OR IGNORE INTO settings(key, value) VALUES ('device-id', ?)").run(randomUUID());
 return (db.query("SELECT value FROM settings WHERE key = 'device-id'").get() as { value: string }).value;
}
// Copy without overwriting, and publish metadata last. Originals are always retained.
export async function importLegacy(storage: string, legacy: string) {
 if (path.resolve(storage) === path.resolve(legacy)) return;
 let names: string[];
 try { names = await readdir(legacy); } catch (e) { if ((e as NodeJS.ErrnoException).code === 'ENOENT') return; throw e; }
 for (const name of names.filter(n => /^[0-9a-f-]{36}\.json$/.test(n))) {
  const metadata = JSON.parse(await readFile(path.join(legacy, name), 'utf8'));
  if (metadata.id + '.json' !== name) throw new Error('旧文件索引不匹配');
  for (const suffix of ['.bin', '.json']) {
   try { await copyFile(path.join(legacy, metadata.id + suffix), path.join(storage, metadata.id + suffix), 1); } catch (e) { if ((e as NodeJS.ErrnoException).code !== 'EEXIST') throw e; }
  }
 }
}
