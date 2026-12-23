import { createServer } from "node:http";
import { parseArgs } from "node:util";
import next from "next";
import { PeerNode } from "../peer/node.mjs";
import { RemoteService } from "../remote/service.mjs";
import { apiHandler } from "../peer/http.mjs";

const { values, positionals } = parseArgs({ allowPositionals: true, options: { port: { type: "string", short: "p" } } });
const dev = positionals[0] !== "start";
process.env.NODE_ENV = dev ? "development" : "production";
const port = Number(values.port ?? process.env.PORT ?? 3000);
if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error("网页端口必须为 1–65535");
const app = next({ dev, hostname: "127.0.0.1", port });
await app.prepare();
const tcpPort = Number(process.env.FILE_BOX_TCP_PORT ?? 38457);
if (!Number.isInteger(tcpPort) || tcpPort < 0 || tcpPort > 65535) throw new Error("TCP 端口必须为 0–65535");
const peer = new PeerNode({ port: tcpPort });
const remote = await new RemoteService({ allowHttp: dev }).initialize();
const handleAPI = apiHandler(peer, remote);
const handleNext = app.getRequestHandler();
const server = createServer((request, response) => {
  if (request.url?.startsWith("/api/")) void handleAPI(request, response);
  else void handleNext(request, response);
});
server.on("upgrade", app.getUpgradeHandler());
server.requestTimeout = 10 * 60 * 1000;
let closing = false;
async function stop() {
  if (closing) return;
  closing = true;
  const forceExit = setTimeout(() => process.exit(1), 5000);
  forceExit.unref();
  server.close();
  remote.close();
  await peer.stop();
  server.closeAllConnections();
  await app.close();
}
process.on("SIGINT", () => void stop());
process.on("SIGTERM", () => void stop());
try {
  await peer.start();
  await new Promise((resolve, reject) => {
    server.once("error", reject);
    server.listen(port, "127.0.0.1", resolve);
  });
  console.log(`网页：http://localhost:${port}\n对等节点：${peer.name}\nAndroid TCP 协议端口：${peer.port}\n局域网入站需放行：UDP 5353（设备发现）、TCP ${peer.port}（目录与文件传输）`);
} catch (error) {
  console.error(error);
  await stop();
  process.exitCode = 1;
}
