# Worker / R2 模式验证

日期：2026-12-22。

## 服务端

- `bun run typecheck`：通过，绑定类型由 `cf workers types` 生成。
- `bun run build`：通过，生成 Worker bundle。
- `bun run test`：7 项参数校验测试通过；Hono CLI + Vite + 本地 R2 模拟绑定的 120 个请求断言全部通过。
- 验证范围：无令牌、错误令牌、服务端未配置令牌、文件名校验、长度上限、中文文件名、同名文件互不覆盖、空文件、下载内容及超过 100 条文件的分页。

## Android

- Debug APK 与测试 APK 构建通过。
- JVM 单元测试：16 项通过（包括原有测试）。
- Lint：0 errors；有模板资源、依赖版本与代码风格警告。
- PJE110、PYP110 两台 API 37 真机各自运行 4 项 `ServerClientInstrumentedTest`，均通过。
- 真机测试通过设备内的测试 HTTP 端点验证 Android 实际网络栈：Bearer 请求头、URL 编码的中文文件名、已知 Content-Length 二进制上传、分页 cursor、下载截断失败与拒绝重定向。
- 两台都已安装新版，通过界面点击验证可进入「服务端」连接页。没有填写线上服务端凭据。

本机未缓存 Gradle connected-test 使用的 UTP 执行器，因此构建测试 APK 后，使用 ADB 直接执行 AndroidJUnitRunner 完成双机测试。

## 尚未验证

尚未部署线上 Worker 或创建线上 R2 bucket。因此上述结果不代表完成了手机到线上 Cloudflare R2 的端到端测试。实际部署后需在手机填写 Worker HTTPS 地址与生产 API_TOKEN，再验证跨网络上传与下载。

## 2026-12-23：Worker 实时同步

按“保持只部署 Worker，改选兼容 Worker 的实时库”的选择，新增 PartyServer + SQLite Durable Object 广播，Android 使用 Scarlet 管理 WebSocket 生命周期和自动重连；文件仍通过 HTTP 上传、下载。没有实现 Socket.IO 或 HTTP 长轮询降级。

- 服务端类型检查和生产构建通过。生产 bundle 确认不含 `/__test/realtime` 测试路由。
- 7 项参数测试通过；Hono CLI 本地 R2 / Durable Object 的 121 项接口断言通过。实时断言实际建立两个 WebSocket，检查未授权拒绝、初次连接同步、HTTP 上传后的双连接广播、重连补同步和 HTTP 下载内容。
- Android 构建、20 项 JVM 测试及 Lint 检查通过（0 errors）。
- PJE110、PYP110 两台真机各运行 5 项网络测试，全部通过：4 项原有 HTTP 客户端测试，加 1 项 Scarlet 实际 WebSocket 测试。后者验证 Bearer 请求头、推送消息、服务端关闭连接后的库自动重连，以及重新连接后的同步通知。
- 新版 Debug APK 已安装并启动，两台保留应用原有数据。
- 仍未验证线上 Cloudflare 部署及手机到线上 Worker 的完整链路；本轮是真实本地 Worker / R2 / Durable Object 集成测试，以及 Android 网络栈对测试服务器的独立验证。

## 2026-12-23：删除文件

- 两个列表新增「删除」按钮与文件名确认弹窗。局域网仅能删除本机共享副本；服务端删除 R2 对象后通过现有实时连接更新列表。
- 服务端 `typecheck`、`build`、7 项参数测试和 131 项接口断言全部通过。覆盖无令牌/错误令牌拒绝删除、删除后下载返回 404、同名的另一个文件保留、重复删除成功，以及两个 WebSocket 收到删除通知。测试同时确认对象在本地真实 R2 的 `head` 和 `list` 中都已不存在。
- Android 构建、20 项 JVM 测试和 Lint 通过（0 errors）。
- 当前连接的 PJE110 真机运行 10 项测试全部通过：包含 HTTP DELETE 请求与 204 处理、无权限删除报错、局域网删除仅移除共享副本、目录持久化、拒绝远端删除和索引写入失败时保留文件，以及原有 HTTP/实时连接回归。
- 本机文件删除测试使用独立测试目录和自己创建的文件，未删除用户已有共享文件。已覆盖安装最新 Debug APK 并启动应用，保留原有数据。
