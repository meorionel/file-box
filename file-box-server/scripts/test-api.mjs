// Runs requests through Hono CLI + Vite + real local R2 bindings, never a cloud bucket.
import { readFileSync, mkdtempSync, writeFileSync, rmSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { spawnSync } from 'node:child_process'
import { createRequire } from 'node:module'
import { workerdRuntime } from './workerd-runtime.mjs'

let token = process.env.FILEBOX_TEST_TOKEN
if (!token) {
  try {
    const line = readFileSync('.dev.vars', 'utf8').split('\n').find((line) => line.startsWith('API_TOKEN='))
    token = line?.slice('API_TOKEN='.length).trim().replace(/^(["'])(.*)\1$/, '$2')
  } catch { /* The message below explains the required setup. */ }
}
if (!token) throw new Error('Copy .dev.vars.example to .dev.vars before running API tests')
const name = '测试 同名.txt'
const content = 'Filebox R2 测试\n'
const upload = (body, save) => ({
  method: 'POST', path: `/api/files?name=${encodeURIComponent(name)}`, body,
  headers: { 'Content-Type': 'text/plain', 'Content-Length': String(Buffer.byteLength(body)) },
  expect: { status: 201, body: { name, size: Buffer.byteLength(body), mime: 'text/plain' } },
  save: { [save]: '.id' },
})
const steps = [
  { path: '/', expect: { status: 200, body: { service: 'file-box-server', version: 1 } } },
  { path: '/api/files', headers: { Authorization: '' }, expect: { status: 401 } },
  { path: '/api/files', headers: { Authorization: 'Bearer incorrect-token' }, expect: { status: 401 } },
  { path: '/api/files', expect: { status: 200, body: { maxUploadBytes: 100_000_000 } } },
  { method: 'POST', path: '/api/files?name=bad%2Fname', body: 'x', expect: { status: 400 } },
  { method: 'POST', path: '/api/files?name=x', body: 'x', headers: { 'Content-Length': '1', 'Content-Type': 'bad-mime' }, expect: { status: 400 } },
  upload(content, 'first'),
  { path: '/api/files/{{first}}', expect: { status: 200, body: content } },
  upload('second file', 'second'),
  { path: '/api/files/{{first}}', expect: { status: 200, body: content } },
  { path: '/api/files/{{second}}', expect: { status: 200, body: 'second file' } },
  upload('', 'empty'),
  { path: '/api/files/{{empty}}', expect: { status: 200, body: '' } },
  { path: '/api/files/{{first}}', headers: { Authorization: '' }, expect: { status: 401 } },
  { path: '/api/files/not-a-file-id', expect: { status: 404 } },
  { path: '/api/files/00000000-0000-4000-8000-000000000000', expect: { status: 404 } },
  { path: '/not-found', expect: { status: 404 } },
  { method: 'DELETE', path: '/api/files/{{first}}', headers: { Authorization: '' }, expect: { status: 401 } },
  { method: 'DELETE', path: '/api/files/{{first}}', headers: { Authorization: 'Bearer incorrect-token' }, expect: { status: 401 } },
  { path: '/api/files/{{first}}', expect: { status: 200, body: content } },
  { method: 'DELETE', path: '/api/files/not-a-file-id', expect: { status: 404 } },
  { method: 'DELETE', path: '/api/files/{{first}}', expect: { status: 204 } },
  { path: '/api/files/{{first}}', expect: { status: 404 } },
  { path: '/api/files/{{second}}', expect: { status: 200, body: 'second file' } },
  { method: 'DELETE', path: '/api/files/{{first}}', expect: { status: 204 } },
  { method: 'DELETE', path: '/api/files/{{second}}', expect: { status: 204 } },
  { method: 'DELETE', path: '/api/files/{{empty}}', expect: { status: 204 } },
  // Seed enough objects to require an R2 cursor even on a fresh local bucket.
  ...Array.from({ length: 101 }, (_, i) => ({
    method: 'POST', path: `/api/files?name=pagination-${i}.txt`, body: 'p',
    headers: { 'Content-Type': 'text/plain', 'Content-Length': '1' }, expect: { status: 201 },
  })),
  { path: '/api/files', expect: { status: 200 }, save: { cursor: '.cursor' } },
  { path: '/api/files?cursor={{cursor}}', expect: { status: 200 } },
  { method: 'POST', path: '/__test/realtime', expect: { status: 200, body: { authenticated: true, broadcastToBoth: true, reconnectResync: true, httpTransfer: true, deletionBroadcast: true, deletionPersisted: true } } },
]
const directory = mkdtempSync(join(tmpdir(), 'filebox-api-'))
try {
  const batch = join(directory, 'batch.jsonl')
  writeFileSync(batch, steps.map((step) => JSON.stringify(step)).join('\n'))
  const runtime = workerdRuntime(createRequire(import.meta.url).resolve('@hono/cli/dist/cli.js'))
  const result = spawnSync(runtime.command, [...runtime.args, 'batch', batch, '-H', `Authorization: Bearer ${token}`, '--compact'], { encoding: 'utf8', maxBuffer: 4 * 1024 * 1024, env: { ...process.env, FILEBOX_REALTIME_TEST: '1' } })
  if (result.error) throw result.error
  if (result.stderr) process.stderr.write(result.stderr)
  if (result.stdout) process.stdout.write(result.stdout)
  let report
  try { report = JSON.parse(result.stdout) } catch {
    throw new Error(`Hono CLI did not return a JSON report (exit ${result.status}, signal ${result.signal ?? 'none'}). See stderr above.`)
  }
  process.exitCode = result.status === 0 && report.ok && report.data?.summary?.failed === 0 ? 0 : 1
} finally { rmSync(directory, { recursive: true, force: true }) }
