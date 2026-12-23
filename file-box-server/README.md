# Filebox Worker + R2

Hono 服务端，运行在 Cloudflare Workers。文件内容和文件名、类型等元数据存入 R2。通过 PartyServer + SQLite Durable Object 推送变更，仍只需部署一个 Worker；Android 使用 Scarlet 管理 WebSocket 生命周期和自动重连。

## 本地准备

使用项目现有的 Bun、`cf` CLI 和 `cloudflare.config.ts`，没有 Wrangler 配置。

```sh
bun install
cp .dev.vars.example .dev.vars
# 编辑 .dev.vars，设置自己的 API_TOKEN
bun run typecheck
bun run build
bun run test
```

`typecheck` 根据配置生成 `.cloudflare/types` 和全局 `Env` 类型。`.dev.vars` 已忽略提交；示例令牌仅用于本地开发。

`bun run test` 运行 7 项上传参数校验，以及通过 Hono CLI / Vite / 本地真实 R2 模拟绑定执行的 131 项接口断言，覆盖鉴权、中文文件名、同名文件、空文件、下载、404、分页、双客户端上传/删除广播及重连补同步。测试会在本地 R2 留下测试对象，不访问线上 bucket。测试脚本会检查响应断言的失败数，失败时退出非零。

手动开发可以运行 `bun run dev`。本地默认数据放在 `.cloudflare/state`；停止进程后仍会保留。没有 Cloudflare 账号也可以验证本地读写。

## NixOS

本地开发服务和 Hono 的 R2 接口测试都需要启动 npm 依赖中的 `workerd` Linux 二进制。在未配置兼容运行环境的原生 NixOS 上，它可能无法启动，而 Hono CLI 只显示 `write EPIPE`。这发生在 Worker 启动阶段，不能通过重试或跳过测试解决。

`bun run dev`、`bun run test` 和 `bun run test:api` 共用运行环境检测，会先检测 `workerd` 是否能运行；若在 NixOS 原生环境中启动失败，会自动使用本项目的 `nix-runtime.nix` 构建并进入 FHS 运行环境。第一次运行需要 `nix-build`、可用的 `<nixpkgs>` 及所需 Nix 包，之后复用构建缓存。无需修改系统配置，也不会修改 `node_modules` 中的二进制。普通 Linux、macOS 及已经兼容的环境仍直接运行。

直接运行 `bun run dev` 即可自动使用兼容环境，命令行参数会继续传给 `cf dev`。需要显式进入相同环境时，也可以运行：

```sh
nix-build nix-runtime.nix -o .cloudflare/nix-runtime
./.cloudflare/nix-runtime/bin/filebox-runtime -c 'bun run dev'
```

如已设置 `MINIFLARE_WORKERD_PATH`，测试入口会尊重该设置；指定的程序无法启动时会明确报错，便于排查。

## 部署

本次实现没有执行线上部署，也没有创建线上 bucket。

1. 登录 Cloudflare（`bunx cf auth login`），并确保账号已开通 R2。
2. 执行 `bun run deploy`。按照 CLI 的资源配置流程为 `FILES` 绑定 R2；配置中的 `bindings.r2()` 不写死账号或资源 ID。新增的 `FileEvents` 是 SQLite Durable Object，由 `cloudflare.config.ts` 的 `exports.durableObject` 声明，CLI 管理迁移，无需额外 Node/Bun 通知服务。
3. 配置生产 Worker 的 `API_TOKEN` secret。可使用控制台的 Worker 设置，或以下命令；令牌文件应只包含令牌本身，**不要带末尾换行**：

```sh
bunx cf workers secrets update API_TOKEN --worker file-box-server --text:file /absolute/path/to/token.txt
```

4. 在 Android 的「服务端」页填写部署得到的 `https://…workers.dev` 根地址及同一个令牌，点击「连接并保存」。上传后文件进入该 Worker 绑定的 R2。

`API_TOKEN` 没有设置时，文件接口返回 503；没有正确令牌时禁止列出、上传和下载。不要公开 R2 bucket，否则直接访问 bucket 的地址会绕过 Worker 的访问控制。手机只需要应用访问令牌，不需要 Cloudflare API Token 或 R2 S3 密钥。

所有持有同一访问令牌的客户端共享同一个文件空间，本版没有用户账户或配额；持有访问令牌的客户端可删除该空间内的文件。

## API

除 `/` 外，所有接口均要求 `Authorization: Bearer <API_TOKEN>`。

| 方法 | 路径 | 行为 |
| --- | --- | --- |
| GET | `/` | 服务标识，不访问存储 |
| GET (WebSocket) | `/api/events` | 经过同一 Bearer 鉴权后订阅变更通知 |
| GET | `/api/files?cursor=…` | 每页最多 100 个文件；返回 `files`、`cursor`、`maxUploadBytes` |
| POST | `/api/files?name=…` | 原始二进制请求体上传，要求准确的 `Content-Length` 和文件 `Content-Type` |
| DELETE | `/api/files/:id` | 删除对应 R2 对象并广播列表变更，成功返回 204，重复删除同样返回 204 |
| GET | `/api/files/:id` | 流式下载；返回类型、大小、ETag 及 UTF-8 文件名 |

文件记录示例：

```json
{
  "id": "00000000-0000-4000-8000-000000000001",
  "name": "测试.txt",
  "size": 123,
  "mime": "text/plain",
  "uploadedAt": "2026-12-22T00:00:00.000Z"
}
```

单次上传上限为 100,000,000 字节。使用 UUID 对象键，同名上传会得到不同记录。原始请求体直接流入 R2，避免将整个文件读入 Worker 内存。下载只通过经过鉴权的 Worker 进行，不提供公开 R2 URL。

Android 自动读取所有分页。页面在前台时保持 WebSocket 连接；每次建立或重建连接，服务端发送 `{"type":"sync"}`，客户端补拉完整列表。R2 上传或删除成功后，通过同一个 Durable Object 向所有订阅者广播 `{"type":"files.changed"}`，触发列表更新，不再每 5 秒查询。也可手动刷新。上传文件先暂存到应用缓存以获取准确长度，上传完成或失败后清理暂存文件。超大文件分片上传尚未实现。

## Android 本地调试

Debug APK 支持 HTTP，包括局域网 IP 地址。让本地服务监听 `0.0.0.0` 后，手机连接同一 Wi-Fi，填写 `http://电脑局域网IP:端口` 即可（电脑防火墙需允许访问）。正式版仍要求 HTTPS。

也可通过 ADB 将手机回环地址转发到电脑：

```sh
adb -s <serial> reverse tcp:8787 tcp:8787
```

然后填写 `http://127.0.0.1:8787` 与 `.dev.vars` 中的令牌。无需在公网暴露本地服务。

参考：[R2 Workers API](https://developers.cloudflare.com/r2/api/workers/workers-api-reference/)、[Cloudflare CLI](https://developers.cloudflare.com/cf/)。

## 实时连接

- PartyServer 负责服务端连接、广播和 Durable Object 休眠；`FileEvents` 在所有 Worker 实例之间提供单一广播位置。
- Scarlet 负责 Android WebSocket 生命周期、失败重试与指数退避；OkHttp 负责网络和 WebSocket ping/pong。
- 文件上传、下载、删除和事件触发后的列表读取仍走 HTTP。R2 操作完成后才广播；通知失败不把已经完成的上传或删除误报为失败。
- 更新事件采用合并队列并与上传等操作串行执行，避免忙碌时丢失列表更新。断线期间的变化在重连后补拉。
- 切出服务端页面或应用进入后台时关闭连接，再次进入时重新连接并同步。
- 本方案按“只部署 Worker”选择使用标准 WebSocket，并非 Socket.IO，不提供 HTTP 长轮询降级。网络不支持 WebSocket 时会自动重试，可使用手动刷新。
- `tests/realtime.worker.ts` 仅由测试脚本的 `FILEBOX_REALTIME_TEST=1` 选择，使用本地真实 R2 与 Durable Object 验证两个连接的广播和重连。正常生产构建不包含测试路由。

Android 文件列表提供「删除」按钮和文件名确认弹窗。服务端删除会永久移除 R2 对象，其他在线设备自动更新列表；已下载到手机的独立副本不会被远程移除。
