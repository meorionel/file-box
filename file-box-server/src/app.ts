import { Hono } from 'hono'
import { bearerAuth } from 'hono/bearer-auth'
import { HTTPException } from 'hono/http-exception'

const app = new Hono<{ Bindings: Env }>()
const PREFIX = 'files/'
const MAX_UPLOAD_BYTES = 100_000_000
const fileId = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/

async function notifyFilesChanged(exports: Cloudflare.Exports) {
  // R2 has already committed. Do not report a successful mutation as failed
  // just because notification delivery failed; reconnect always resyncs.
  try {
    await exports.FileEvents.getByName('shared-files').notifyChanged()
  } catch {
    console.error('Filebox realtime notification failed; clients resync on reconnect')
  }
}

function metadata(object: R2Object) {
  return {
    id: object.key.slice(PREFIX.length),
    name: object.customMetadata?.name ?? object.key.slice(PREFIX.length),
    size: object.size,
    mime: object.httpMetadata?.contentType ?? 'application/octet-stream',
    uploadedAt: object.uploaded.toISOString(),
  }
}

app.use('*', async (c, next) => {
  c.header('Cache-Control', 'no-store')
  c.header('X-Content-Type-Options', 'nosniff')
  await next()
})
app.use('/api/*', async (c, next) => {
  if (!c.env.API_TOKEN) return c.json({ error: '服务端尚未配置 API_TOKEN' }, 503)
  return bearerAuth<{ Bindings: Env }>({ token: c.env.API_TOKEN })(c, next)
})

app.get('/', (c) => c.json({ service: 'file-box-server', version: 1 }))
app.get('/api/events', (c) => {
  if (c.req.header('Upgrade')?.toLowerCase() !== 'websocket') {
    return c.json({ error: '此接口需要 WebSocket 连接' }, 426)
  }
  return c.executionCtx.exports.FileEvents.getByName('shared-files').fetch(c.req.raw)
})
app.get('/api/files', async (c) => {
  const cursor = c.req.query('cursor')
  if (cursor && cursor.length > 4096) return c.json({ error: '无效的分页参数' }, 400)
  const page = await c.env.FILES.list({
    prefix: PREFIX, limit: 100, cursor: cursor || undefined,
    include: ['customMetadata', 'httpMetadata'],
  })
  return c.json({
    files: page.objects.filter((object) => fileId.test(object.key.slice(PREFIX.length))).map(metadata),
    cursor: page.truncated ? page.cursor : null,
    maxUploadBytes: MAX_UPLOAD_BYTES,
  })
})

// A raw body keeps uploads streaming instead of buffering a multipart form.
app.post('/api/files', async (c) => {
  const name = c.req.query('name') ?? ''
  if (!name.trim() || new TextEncoder().encode(name).length > 1024 || /[\x00-\x1f\x7f/\\]/.test(name)) {
    return c.json({ error: '文件名为空、过长或包含不支持的字符' }, 400)
  }
  const lengthHeader = c.req.header('Content-Length')
  if (!lengthHeader || !/^\d+$/.test(lengthHeader)) return c.json({ error: '上传必须提供 Content-Length' }, 411)
  const length = Number(lengthHeader)
  if (!Number.isSafeInteger(length) || length > MAX_UPLOAD_BYTES) return c.json({ error: '文件大小不能超过 100 MB' }, 413)
  if (length > 0 && !c.req.raw.body) return c.json({ error: '缺少文件内容' }, 400)
  const mime = c.req.header('Content-Type') ?? 'application/octet-stream'
  if (mime.length > 255 || !/^[\w!#$&^.+-]+\/[\w!#$&^.+-]+(?:;[^\r\n]*)?$/.test(mime)) {
    return c.json({ error: '无效的 Content-Type' }, 400)
  }
  const object = await c.env.FILES.put(PREFIX + crypto.randomUUID(), c.req.raw.body ?? new Uint8Array(0), {
    httpMetadata: { contentType: mime }, customMetadata: { name },
  })
  if (!object) throw new Error('R2 did not store the upload')
  const file = metadata(object)
  await notifyFilesChanged(c.executionCtx.exports)
  return c.json(file, 201, { Location: `/api/files/${file.id}` })
})

// Deletion is idempotent: two devices may delete the same file concurrently.
app.delete('/api/files/:id', async (c) => {
  const id = c.req.param('id')
  if (!fileId.test(id)) return c.json({ error: '文件不存在' }, 404)
  await c.env.FILES.delete(PREFIX + id)
  await notifyFilesChanged(c.executionCtx.exports)
  return c.body(null, 204)
})

app.get('/api/files/:id', async (c) => {
  const id = c.req.param('id')
  if (!fileId.test(id)) return c.json({ error: '文件不存在' }, 404)
  const object = await c.env.FILES.get(PREFIX + id)
  if (!object) return c.json({ error: '文件不存在' }, 404)
  const headers = new Headers()
  object.writeHttpMetadata(headers)
  headers.set('Content-Type', object.httpMetadata?.contentType ?? 'application/octet-stream')
  headers.set('Content-Length', String(object.size))
  headers.set('ETag', object.httpEtag)
  const encodedName = encodeURIComponent(object.customMetadata?.name ?? id)
    .replace(/[!'()*]/g, (char) => `%${char.charCodeAt(0).toString(16).toUpperCase()}`)
  headers.set('Content-Disposition', `attachment; filename="download"; filename*=UTF-8''${encodedName}`)
  headers.set('Cache-Control', 'no-store')
  headers.set('X-Content-Type-Options', 'nosniff')
  return new Response(object.body, { headers })
})

app.notFound((c) => c.json({ error: '接口不存在' }, 404))
app.onError((error, c) => {
  if (error instanceof HTTPException) return error.getResponse()
  console.error('Filebox storage request failed:', error.name)
  return c.json({ error: '存储服务暂时不可用，请稍后重试' }, 500)
})
export default app
