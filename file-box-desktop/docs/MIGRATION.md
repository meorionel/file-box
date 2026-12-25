# 迁移计划与边界

旧 Web 保留作为回归基线。客户端复用全部 React 组件、CSS 和本地 Monaco AMD worker；Next 路由改 React Router。PeerNode / wire 与 RemoteService / client 复制复用，FILEBOX/1 字节与消息顺序不变。

实施顺序：独立 Vite 前端 → Hono Web 标准流接口及 SSE → SQLite 索引与旧文件导入 → 单入口生命周期 → 原测试、桌面接口与编译产物验证。

原接口：GET/POST /api/files，GET/DELETE /api/files/:id，POST/DELETE /api/peers，GET /api/events；远程 state/events/connect/refresh/files 接口保留。WATCH 为 32 位大端目录项数、modified UTF-8 字符串、64 位大端长度；GET 返回长度与原始流。心跳 5 秒、断线 2 秒重连，均保留。

安全设计：HTTP 只监听回环并校验 Host/Origin；UUID 文件路径、100 MB 限额沿用。远程凭据沿用私有目录与 0600 文件，Windows 仍依赖用户目录 ACL，尚未集成系统钥匙串。配对后续需在新协议版本中协商设备公钥与用户确认码，再启用经过认证的加密连接；旧 Android 无此能力，本次不更改协议，也不宣称 LAN 已安全。SQLite 预留配对表，未启用配对。
