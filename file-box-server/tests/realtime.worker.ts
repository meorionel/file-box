// Selected only by scripts/test-api.mjs; never part of the production entrypoint.
import { Hono } from 'hono'
import app from '../src/app.ts'
export { FileEvents } from '../src/file-events.ts'

const testApp = new Hono<{ Bindings: Env }>()
function check(value: unknown, description: string): asserts value {
  if (!value) throw new Error(description)
}
function message(socket: WebSocket): Promise<string> {
  return new Promise((resolve, reject) => {
    const timeout = setTimeout(() => { cleanup(); reject(new Error('WebSocket message timed out')) }, 5_000)
    const receive = (event: MessageEvent) => { cleanup(); resolve(String(event.data)) }
    const cleanup = () => { clearTimeout(timeout); socket.removeEventListener('message', receive) }
    socket.addEventListener('message', receive)
  })
}

testApp.post('/__test/realtime', async (c) => {
  if (!c.env.API_TOKEN || c.req.header('Authorization') !== `Bearer ${c.env.API_TOKEN}`) return c.text('Unauthorized', 401)
  const headers = { Authorization: `Bearer ${c.env.API_TOKEN}` }
  const call = (path: string, init: RequestInit = {}) => app.fetch(new Request(`https://test.local${path}`, init), c.env, c.executionCtx)
  const sockets: WebSocket[] = []
  async function connect() {
    const response = await call('/api/events', { headers: { ...headers, Upgrade: 'websocket' } })
    check(response.status === 101 && response.webSocket, 'WebSocket handshake failed')
    const socket = response.webSocket
    sockets.push(socket)
    const initial = message(socket)
    socket.accept()
    check(JSON.parse(await initial).type === 'sync', 'A new connection must resync')
    return socket
  }
  try {
    check((await call('/api/events', { headers: { Upgrade: 'websocket' } })).status === 401, 'Unauthenticated socket accepted')
    check((await call('/api/events', { headers: { Authorization: 'Bearer incorrect-token', Upgrade: 'websocket' } })).status === 401, 'Invalid token accepted')
    check((await call('/api/events', { headers })).status === 426, 'Non-WebSocket request accepted')
    const a = await connect()
    const b = await connect()
    const notifications = Promise.all([message(a), message(b)])
    void notifications.catch(() => {})
    const uploaded = await call('/api/files?name=realtime-test.txt', {
      method: 'POST', headers: { ...headers, 'Content-Length': '1', 'Content-Type': 'text/plain' }, body: 'x',
    })
    check(uploaded.status === 201, 'HTTP upload failed')
    const file = await uploaded.json() as { id: string }
    for (const notification of await notifications) check(JSON.parse(notification).type === 'files.changed', 'File change was not broadcast')
    a.close(1000, 'Reconnect test')
    const reconnected = await connect()
    const downloaded = await call(`/api/files/${file.id}`, { headers })
    check(await downloaded.text() === 'x', 'HTTP download changed content')
    const deletions = Promise.all([message(b), message(reconnected)])
    void deletions.catch(() => {})
    check((await call(`/api/files/${file.id}`, { method: 'DELETE', headers })).status === 204, 'HTTP delete failed')
    for (const notification of await deletions) check(JSON.parse(notification).type === 'files.changed', 'Deletion was not broadcast')
    check((await call(`/api/files/${file.id}`, { headers })).status === 404, 'Deleted file can still be downloaded')
    check(await c.env.FILES.head(`files/${file.id}`) === null, 'Deleted file still exists in R2')
    const listed = await c.env.FILES.list({ prefix: `files/${file.id}` })
    check(listed.objects.length === 0, 'Deleted file still appears in the R2 catalog')
    return c.json({ authenticated: true, broadcastToBoth: true, reconnectResync: true, httpTransfer: true, deletionBroadcast: true, deletionPersisted: true })
  } finally {
    for (const socket of sockets) { try { socket.close(1000, 'Test completed') } catch { /* Already closed. */ } }
  }
})
testApp.all('*', (c) => app.fetch(c.req.raw, c.env, c.executionCtx))
export default testApp
