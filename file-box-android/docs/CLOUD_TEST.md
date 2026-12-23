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
