# File Box Desktop

Bun + Hono 本地服务，Vite + React + React Router 界面。复用原 Web UI、CSS、Monaco、PeerNode 与远程服务；旧 Web 保留。HTTP 默认只监听 http://127.0.0.1:38456，TCP 默认 38457，mDNS 为 `_filebox._tcp.`，FILEBOX/1 与 Android 不变。

## 开发与构建

开发者需要 Bun；分发用户无需安装 Bun 或 Node.js。

```sh
bun install
bun run dev        # 单入口 src/main.ts；Vite 界面 127.0.0.1:5173，API 38456
bun run typecheck
bun run test
bun run build
bun run start      # 生产界面 127.0.0.1:38456
bun run package    # release/bun-<platform>-<arch>/
```

分发整个 release 目标目录：可执行文件旁必须有 client/（包括 Monaco worker）与 assets/。可从任意工作目录运行。关闭浏览器不会退出服务；终端 Ctrl+C 或 SIGTERM 关闭服务。默认尝试打开浏览器，`FILE_BOX_NO_OPEN=1` 可禁用。

跨平台打包：`bun run package bun-windows-x64`、`bun-linux-x64`、`bun-linux-arm64`、`bun-darwin-arm64`、`bun-darwin-x64`。只有当前 Linux x64 产物实际启动验证，其他平台须在目标系统测试后发布；未签名或公证。

## 目录与数据

```text
src/main.ts                 启动、信号与退出
src/client/components/      复用 React UI
src/client/main.tsx         React Router
src/shared/types.ts         UI/API 类型
src/server/app.ts           Hono API、SSE、静态资源
src/server/peer/            原 TCP、mDNS、modified UTF-8
src/server/remote/          原 Bearer HTTP / WebSocket
src/server/lib/storage.ts   流式文件操作
src/server/database/       SQLite 与旧文件导入
scripts/                    构建、打包、独立启动验证
tests/                      原回归与新增桌面测试
```

默认数据目录：Windows `%LOCALAPPDATA%/FileBox`；Linux `~/.local/share/filebox`（尊重 XDG_DATA_HOME）；macOS `~/Library/Application Support/FileBox`。可设 `FILE_BOX_DATA_DIR`，目录内 config.json 支持 storageDir、httpPort、tcpPort。环境变量 `FILE_BOX_STORAGE_DIR`、`FILE_BOX_HTTP_PORT`、`FILE_BOX_TCP_PORT` 优先。生产资源可由 FILE_BOX_ASSETS_DIR 指定。

文件在 files/；SQLite 保存文件索引、设备记录并预留配对表；server.json 保存远程配置（0600）。远程 Token 不返回浏览器、不写日志。Windows 依赖用户目录 ACL，未集成系统钥匙串。

首次启动前备份原数据。从 Desktop 项目目录启动会复制 ../file-box-web/.data/files 及远程配置，原文件保留，不覆盖目标文件；其他安装位置请先将旧 files 目录复制到新数据目录的 files/。SQLite 首次初始化导入 sidecar 元数据，之后作为索引来源；不要在初始化后手工修改 sidecar 文件。

## 验证与限制

本机验证：类型检查、Vite 构建、18 项默认测试通过；指定本机 JDK 后 JVM 双向 WATCH/GET、modified UTF-8 与真实 mDNS 自动发现全部通过，总计 21 项测试。大文件测试以分块流上传 12 MiB；协议另覆盖超过 32 位的长度，不代表已实际传输多 GB 文件。

```sh
FILE_BOX_JAVA=/path/to/java FILE_BOX_TEST_MDNS=1 bun run test
bun scripts/smoke.ts # 在 Linux x64 打包后，从 /tmp 独立启动验证
```

未完成验收：Windows/macOS/ARM64 实机、Android 真机、浏览器自动化视觉回归、多 GB 压力测试及系统密钥库。JVM 测试使用相同 Java 流协议，不等同 Android 真机验收。

LAN 没有配对、身份认证或加密，仅适合可信网络；配对表是预留结构，不是已实现配对。安全升级设计见 [迁移说明](docs/MIGRATION.md)。HTTP 仅回环并校验 Host/Origin，上传上限 100 MB，文件路径使用 UUID。远程功能保留原 Worker/R2 协议、分页、鉴权、上传下载删除和 WebSocket 重连，生产仅允许 HTTPS。防火墙只需为可信网络放行 UDP 5353 与 TCP 38457，无需开放 HTTP 管理端口。

## Windows 托盘与开机自启

Windows 打包产物带机器人程序图标，使用 GUI 子系统，双击不会弹出终端。运行后驻留通知区域，右键菜单提供：

- **打开 File Box**：打开本机管理网页；双击托盘图标也可打开。
- **开机自启**：勾选后在当前用户登录 Windows 时启动，不需要管理员权限；再次点击取消。默认关闭。
- **退出 File Box**：停止 HTTP、TCP、mDNS、远程连接并移除托盘。

手动启动默认打开网页。开机自启通过 `--autostart` 启动，只显示托盘，不打开网页。自启项位于当前用户的 `HKCU\Software\Microsoft\Windows\CurrentVersion\Run\FileBox`，保存程序绝对路径及数据目录；程序目录移动后需重新勾选。Windows 任务管理器中禁用的启动项，还需在那里重新启用。

Windows 托盘使用系统自带的 Windows PowerShell 5.1 和 .NET WinForms，在隐藏的辅助进程中运行；不需要安装额外运行时。企业策略禁用 PowerShell/WinForms 时，应用启动会失败，错误记录在数据目录的 `startup-error.log`。没有托盘时不会悄悄留下无法退出的后台服务。

```sh
bun run package bun-windows-x64
bun run check:windows
```

可在 Linux 上交叉构建，打包脚本会在不移动程序节区的前提下写入 ICO 资源，并校验资源外字节保持不变；Windows 本机构建则使用 Bun 原生图标参数。请完整分发 `release/bun-windows-x64/`，包括 `filebox.exe`、`client/`、`assets/`，不要只复制 exe。Linux 包也包含图标文件，浏览器标签和页面品牌使用相同图片。

图标源文件为 `assets/toolbox-robot.png`（来自仓库根目录的同名图片），构建时自动生成 16、32、48、256 像素 ICO 与浏览器图标。更换图标后重新打包即可。

Windows PE 结构检查可验证图标和隐藏控制台标志，不能代替 Windows 实机交互测试。发布前请在 Windows 10/11 上检查：双击无终端、托盘菜单和双击打开网页、勾选后注销/登录只出现托盘、取消后不再自启、退出后端口释放、异常结束主进程后托盘辅助进程退出。
