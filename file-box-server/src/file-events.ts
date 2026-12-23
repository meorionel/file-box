import { Server, type Connection } from 'partyserver'

/** One shared room coordinates all Worker instances and hibernates when idle. */
export class FileEvents extends Server<Env> {
  static options = { hibernate: true }

  onConnect(connection: Connection) {
    // Sent on every connection, including reconnects: never rely on missed events.
    connection.send(JSON.stringify({ type: 'sync' }))
  }

  notifyChanged() {
    this.broadcast(JSON.stringify({ type: 'files.changed' }))
  }

  onMessage(connection: Connection, message: string | ArrayBuffer) {
    // Notifications originate only from authenticated HTTP uploads, never clients.
    if (message === 'ping') connection.send('pong')
  }

  onRequest() {
    return new Response('WebSocket required', { status: 426 })
  }
}
