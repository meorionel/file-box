// Run from the repository root: bun nix/update-bun-deps.mjs
// The manifest is compact bun2nix input; it deliberately rejects git, URL,
// workspace and custom-registry dependencies instead of inventing hashes.
import { readFileSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
const [lockPath = fileURLToPath(new URL("../file-box-desktop/bun.lock", import.meta.url)),
 manifestPath = fileURLToPath(new URL("./bun-deps.json", import.meta.url)), mode] = process.argv.slice(2);
// Bun's text lock is JSON with trailing commas. Match quoted strings first.
const lock = JSON.parse(readFileSync(lockPath, "utf8").replace(/"(?:\\.|[^"\\])*"|,\s*(?=[}\]])/g, m => m.startsWith(",") ? "" : m));
if (lock.lockfileVersion !== 2) throw new Error("Unsupported Bun lock format");
const deps = new Map();
for (const entry of Object.values(lock.packages)) {
 const [identity, registry, , integrity] = entry;
 if (entry.length !== 4 || registry !== "" || !/^(?:@[\w.-]+\/)?[\w.-]+@\d[\w.+-]*$/.test(identity) ||
     !/^sha512-[A-Za-z0-9+/]+={0,2}$/.test(integrity)) {
  throw new Error("Unsupported dependency: " + JSON.stringify(entry));
 }
 if (deps.has(identity) && deps.get(identity) !== integrity) throw new Error("Conflicting integrity: " + identity);
 deps.set(identity, integrity);
}
const output = JSON.stringify(Object.fromEntries([...deps].sort(([a], [b]) => a < b ? -1 : a > b ? 1 : 0)), null, 2) + "\n";
if (mode === "--check") {
 if (readFileSync(manifestPath, "utf8") !== output) throw new Error("bun-deps.json is stale; regenerate it");
} else if (mode === undefined) writeFileSync(manifestPath, output);
else throw new Error("Unknown mode: " + mode);
