# File Box Web

使用默认 HTML 元素的电脑文件传输客户端，提供「局域网」与「远程」两个入口。Android 代码保持不变：局域网复用 mDNS / `FILEBOX/1` TCP 协议；远程复用现有 `file-box-server` 的 Bearer 鉴权、HTTP 文件接口和 WebSocket 实时通知。

```text
本机浏览器 ← localhost HTTP / SSE → 本机适配器 ← FILEBOX/1 TCP → Android
                                          ↕
                                _filebox._tcp. 自动发现
```

局域网模式下，手机文件保存在手机，电脑共享文件保存在本机；下载直接连接文件所属设备，无需 Cloudflare。每台加入局域网的电脑运行自己的适配器。远程模式将文件保存到配置的 Worker / R2，与填写相同服务地址和访问令牌的 Android 共享文件。

## 启动

需要 Node.js 24 和项目指定版本的 Bun（适配器直接运行 TypeScript 存储模块）。

```sh
bun install
bun run dev
```

如果之前还运行着旧的 `next dev`，先停止旧进程再运行上述命令；新的入口会同时启动本机适配器。

在这台电脑打开 `http://localhost:3000`。电脑与 Android 连接同一 Wi-Fi，并保持 Android 应用在前台、允许局域网访问。双方应自动出现对方共享文件。

- 电脑选文件并点击「添加到共享」后，Android 会通过目录订阅看到文件，点击即可从电脑下载。
- Android 上传文件后，网页显示来源设备，点击「下载」直接从该手机读取。
- 只有本机文件能「移除共享」，不会删除用户选择的原文件。不能远程删除手机文件。
- 设备离线后移除其目录；订阅断开会重连并读取全量目录。网页通过 SSE 接收更新，SSE 重连后补发完整状态。
- 同名文件使用不同 ID；文件键包含设备身份，避免不同设备的相同 ID 相互覆盖。

网页和本机 HTTP 接口只监听 `127.0.0.1`。其他设备通过 Android 原有 TCP 协议互通，不需要打开电脑网页。程序保持运行时电脑继续共享；退出程序后停止广播并关闭连接。

生产运行：

```sh
bun run build
bun run start
```

更换网页端口：`bun run dev --port 3001` 或 `bun run start --port 3001`。

## 网络与存储配置

可在 `.env.local` 中配置后重启：

```dotenv
# 默认使用固定 TCP 38457，便于配置防火墙。设为 0 才会随机分配。
FILE_BOX_TCP_PORT=38457
# 默认 .data/files，可改为绝对路径。
FILE_BOX_STORAGE_DIR=/absolute/path/to/shared-files
```

本机适配器通过 `@julusian/bonjour-service` 发现及广播 `_filebox._tcp.`，每次启动使用唯一节点名称。需要防火墙允许 UDP 5353（mDNS），以及上述 TCP 端口的局域网入站连接。访客 Wi-Fi、AP 隔离、部分 VPN 或不支持 mDNS 的网络会阻止自动发现。

当前 TCP 服务监听 IPv4，因此广播只提供 IPv4 地址，避免 Android NSD 选择未监听的 IPv6 地址。若网页能看到手机、手机却看不到电脑，需同时检查广播地址与电脑 TCP 入站端口：只开放 UDP 5353 仍不足以完成手机到电脑的订阅和下载。

### NixOS 防火墙

只开放网页端口 3000 不够：网页走本机回环，而手机互通需要 UDP 5353 和 TCP 38457。可将 [示例模块](docs/nixos-firewall.example.nix) 中的规则合并到 NixOS 配置，按实际 Wi-Fi 接口名调整。示例只为该接口开放所需端口，不修改 VPN、代理或路由。

防火墙是系统配置，项目不会自动修改或应用它。修改程序端口后要同步调整 TCP 放行端口并重启适配器。诊断时先分别检查设备发现和 TCP 连接，不应只根据默认路由判断 VPN 是原因。

「设备连接」可在已知协议地址时手动填写设备的局域网 IPv4 和 TCP 端口。当前 Android 使用动态 TCP 端口且未在界面显示，所以通常应使用自动发现；mDNS 工具查询到的端口也可用于手动连接。

电脑共享副本与元数据默认保存在 `.data/files/`，已加入 Git 忽略，重启后恢复。电脑添加文件采用流式写入，成功完成后才公布目录；失败时清理临时文件。单次从网页添加的文件上限为 100 MB，接收手机文件按其声明长度流式下载。进程被强制终止可能留下 `.part` 文件，可在停止程序后清理。

与现有 Android 模式一致，局域网协议没有配对、身份认证或传输加密，适用于可信局域网。持有文件的设备需在线才能下载。

## 远程模式

在网页点击「远程」，填写 Android 中相同的服务端根地址和 `API_TOKEN`，点击「连接并保存」。使用已有 `file-box-server`，无需修改或重新部署服务端。

- 首次连接通过完整分页列表验证地址和令牌，验证成功后才保存；错误令牌或失败的连接不会覆盖原来的配置。
- 地址与令牌保存在本机 `.data/server.json`，文件权限为 `0600`，已被 Git 忽略。状态接口不返回令牌，令牌不进入下载 URL、浏览器 localStorage 或 sessionStorage。保持服务地址不变时，令牌输入框留空可复用已保存值。
- 再次进入远程页或重启后进入远程页，会自动连接保存的服务端并读取完整列表。
- 上传直接进入远程共享空间，不会加入局域网共享目录。同名文件分别保存，单个文件上限以服务端响应为准，最多 100 MB。上传先暂存以获得准确长度，通过 `Content-Length` 发送，完成或失败后清理暂存文件。
- 支持下载、删除确认，以及常见图片、音视频、PDF 和文本预览。文本预览最多 2 MB，HTML 作为纯文本显示；不支持的格式下载后使用本机应用打开。
- 远程页在前台时维持经过 Bearer 鉴权的 WebSocket；收到 `sync` / `files.changed` 后读取目录，断线自动重连并补同步。切回局域网页或浏览器进入后台后关闭远程订阅；其他仍在前台的远程页面会继续保持连接。
- 更新通知会合并，并与上传、删除及手动刷新串行执行。文件已上传但随后列表刷新失败时，仍返回上传成功，避免误导用户重复上传。
- 文件列表与配置由本机适配器统一管理，多个浏览器页面共享同一份远程连接设置。鉴权 HTTP / WebSocket 请求由适配器发送，不依赖 Worker 的浏览器 CORS 配置。

生产启动 `bun run start` 要求 HTTPS；开发启动 `bun run dev` 与 Android Debug 一样允许 HTTP 地址进行本地联调。HTTP 与 WebSocket 均不跟随重定向；请填写最终服务地址。远程共享空间的删除会影响所有客户端，已下载的独立副本会保留。

进程被强制终止后可能留下 `.data/remote-uploads/` 临时目录，可在停止程序后清理。不要将包含令牌的 `.data/server.json` 分享或提交。

## 协议兼容

- `DataOutputStream.writeUTF` / `DataInputStream.readUTF`：使用 Java modified UTF-8，包含 NUL 和 UTF-16 代理项处理。
- 连接先发送 `FILEBOX/1`，再发送 `WATCH` 或 `GET`。
- `WATCH`：32 位大端文件数，随后每项是 ID、名称、64 位大端长度、MIME。更新立即推送，空闲时每 5 秒心跳。
- `GET`：发送文件 ID，接收 64 位大端长度和准确字节数。长度不符或中断视为失败；找不到文件返回 `-1`。
- 最多 10,000 个目录项，名称最多 512 个 UTF-16 单元，MIME 最多 255 个单元，与 Android 保持一致。

## 验证

```sh
bun run lint
bun run test
bun run build
```

常规测试覆盖协议分包、modified UTF-8、64 位长度、非法目录、传输截断、本机文件读写、HTTP 流式下载、SSE 推送和仅允许本机删除等行为。

JVM 互通测试使用与 Android 相同的 Java DataInputStream / DataOutputStream，验证双向 `WATCH` / `GET`、中文与 emoji 文件名、空文件、删除推送和断线移除。需要 JDK 17+，自动使用 `java` 或 `$JAVA_HOME/bin/java`，也可指定：

```sh
FILE_BOX_JAVA=/path/to/jdk/bin/java bun run test
```

真实 mDNS 测试额外验证节点广播、自动发现和文件下载，需要系统允许 UDP 多播：

```sh
FILE_BOX_TEST_MDNS=1 FILE_BOX_JAVA=/path/to/jdk/bin/java bun run test
```

没有 JDK 时 JVM 测试标记为跳过；默认跳过依赖局域网多播条件的 mDNS 测试。测试使用临时目录，不影响实际共享文件。

远程测试使用本地 HTTP / WebSocket 模拟端，覆盖分页、鉴权、重定向拒绝、令牌私有保存、中文与空文件上传、下载长度校验、双客户端实时同步、断线重连、前后台切换及上传成功后刷新失败的处理，不读写线上 R2。
