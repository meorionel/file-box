import { describe, expect, test } from 'bun:test'
import app from '../src/app.ts'

const token = 'local-validation-test-token'
// These requests must fail before storage access. Actual storage flows run via Hono CLI.
const environment = {
  API_TOKEN: token,
  get FILES() { throw new Error('Invalid request must not access storage') },
}
function upload(headers = {}, name = 'test.txt', body = 'x') {
  return app.request(`/api/files?name=${name}`, {
    method: 'POST', body,
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'text/plain', ...headers },
  }, environment)
}
describe('upload validation before R2', () => {
  test('requires a known body length', async () => expect((await upload()).status).toBe(411))
  test('rejects files over 100 MB', async () => expect((await upload({ 'Content-Length': '100000001' })).status).toBe(413))
  test('rejects invalid lengths', async () => expect((await upload({ 'Content-Length': '-1' })).status).toBe(411))
  test('rejects unsafe numeric lengths', async () => expect((await upload({ 'Content-Length': '999999999999999999' })).status).toBe(413))
  test('rejects control characters in names', async () => expect((await upload({ 'Content-Length': '1' }, 'bad%0Aname')).status).toBe(400))
  test('rejects names over R2 metadata budget', async () => expect((await upload({ 'Content-Length': '1' }, encodeURIComponent('中'.repeat(400)))).status).toBe(400))
  test('missing server secret fails closed', async () => {
    const response = await app.request('/api/files', {}, { API_TOKEN: '' })
    expect(response.status).toBe(503)
  })
})
