# 本机验证记录

环境：Linux x64 / Bun 1.4.4 / 本机 OpenJDK 21。未执行线上部署，不访问线上 R2。

- `bun run typecheck`：通过。
- `bun run build`：通过，4666 模块；生产 JS 448.94 kB、CSS 180.43 kB，另含机器人图标和本地 Monaco 资源。
- `FILE_BOX_JAVA=<本机JDK>/bin/java FILE_BOX_TEST_MDNS=1 bun run test`：21 项通过、无跳过。分进程运行原测试，避免原存储测试的进程环境变量彼此干扰。
- 新增桌面测试：Hono HTTP、SSE 推送、SQLite 关闭重开、12 MiB 分块上传、旧目录无损导入、SPA、跨站请求保护。
- 原测试：modified UTF-8、64 位长度、分包/截断、中文/emoji、空文件、远程 Bearer、分页、WebSocket 重连与凭据不泄露。
- JVM：双向 WATCH/GET、删除推送、离线移除及 Java 编码一致性通过。
- 真实 mDNS：广播电脑 IPv4、自动发现 JVM 节点及 TCP 文件下载通过。
- `bun run package` / `bun build --compile`：Linux x64 编译成功。
- `bun scripts/smoke.ts`：从 /tmp 运行编译产物，无开发目录工作路径依赖，健康检查、首页、/remote、Monaco loader、SIGTERM 退出通过。

未验证：其他系统与 CPU 的产物启动、Android 实机、浏览器视觉/交互自动化、多 GB 长时间传输、SIGKILL 恢复。默认测试在未指定 JDK / mDNS 时会跳过三个环境依赖测试；完整结果以上述显式命令为准。


## Windows 图标与后台启动验证

- 新增 2 项测试：手动/自启浏览器策略、带空格和中文路径、自启命令行尾反斜杠、非法路径与长度校验。
- Linux 上执行 `bun run package bun-windows-x64` 成功，生成带 ICO 的 GUI 子系统 exe。
- `bun run check:windows` 通过：PE 子系统值为 2（隐藏控制台）、所有图标资源帧与分发 ICO 一致、包含 16/32/48/256 尺寸以及 .bun 应用节区。
- 图标跨平台写入过程校验 .rsrc 区域以外的字节完全不变，不改变 PE 节区地址或内嵌应用内容。
- `bun run package bun-linux-x64` 与独立启动验证通过；服务、SPA、Monaco 与退出未受影响。
- Windows 运行逻辑使用系统 Windows PowerShell / WinForms 隐藏辅助进程。当前 Linux 环境无法实测通知区域、注册表开关与登录自启，尚需 Windows 10/11 实机验收。未在当前机器修改任何自启项。

## 托盘中文转义回归

修复 String.raw 将 Bun 的 Unicode 转义原样传给 PowerShell 的问题。新增测试实际打包托盘脚本，再执行 UTF-16LE/Base64 命令编码往返，确认中文菜单与注册表反斜杠保持正确。启动相关 3 项测试、类型检查与 Windows 重打包检查通过；托盘实机显示仍需 Windows 验证。


## Linux SNI / DBusMenu 托盘

- 类型检查、Vite 生产构建与 Linux x64 独立程序打包通过。
- 完整常规回归 25 项通过（显式启用本机 JDK 与真实 mDNS），新增 XDG 自启、特殊路径参数、Hyprland 符号链接与配置保留测试。
- `bun run test:linux`：在私有 D-Bus 会话验证 SNI 注册、中文菜单、图标像素、菜单事件、自启勾选、快速连续开关、状态栏晚启动/重启及资源释放。
- `bun run test:linux:compiled`：从临时目录启动编译产物；确认 `--autostart` 不启动模拟浏览器，菜单可打开本机网页，图标可读，退出后 HTTP 端口释放。
- 总计 27 项通过；Linux 测试仅写临时目录，没有改动实际桌面自启配置。
- Windows 交叉编译与 `bun run check:windows` 通过，原有程序图标、隐藏控制台与内嵌 Bun 应用均保持有效。
- 尚未在真实 Caelestia、Waybar、KDE、GNOME 面板内逐个验证显示效果，亦未执行真实注销/登录验收。协议测试覆盖标准主机接口，不等同每个桌面的视觉验收。

## Linux 机器人图标修复

Linux SNI 的 IconName 设为空，直接使用由 toolbox-robot.png 生成的 ARGB IconPixmap，避免 Quickshell 优先走主题名称查找而显示占位图。Tooltip 使用同一像素图。像素资源不完整时报告错误。

类型检查、隔离 D-Bus 测试、Linux 重打包及独立产物测试通过。新增断言：IconName 为空、D-Bus 图像字节与打包像素资源完全一致、分发 PNG 与仓库根目录 toolbox-robot.png 完全一致。实际 Caelestia 显示仍需用户桌面确认。

## 三平台批量构建与 NSIS

实际执行 `bun run build:all`：前端构建一次，macOS ARM64/x64、Linux ARM64/x64、Windows x64 共五份独立产物均编译成功，NSIS 3.12 生成 Windows setup.exe。已检查 macOS Mach-O 的 CPU 类型及 Linux ELF 的 e_machine 字段均与目标匹配；Windows PE 图标与 GUI 子系统检查通过，Linux 独立托盘运行测试通过。

Windows 安装包使用当前用户安装，包含 client/、assets/、程序图标、快捷方式和卸载程序；脚本提供运行中文件检测，并保留用户数据。当前 Linux 环境尚未实际运行 Windows 安装/升级/卸载向导，也未在 macOS/ARM64 目标机启动程序。安装包与 macOS 程序未签名。
