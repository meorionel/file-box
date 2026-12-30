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

## NixOS / Home Manager

桌面版本提供 Nix Flake，支持 `x86_64-linux` 和 `aarch64-linux`。安装不需要 NSIS、Node.js 或手动运行 `bun install`。以下命令适用于启用 `nix-command` 和 `flakes` 的 Nix。

```sh
nix run github:meorionel/file-box#file-box
nix profile install github:meorionel/file-box#file-box
# 安装后从应用菜单启动 File Box，或执行 filebox。
```

### 声明式安装

在自己的系统 Flake 的 `inputs` 中添加：

```nix
inputs.file-box.url = "github:meorionel/file-box";
```

如果用 NixOS 集成 Home Manager，在现有用户模块列表中导入模块（此处假设 `inputs` 已在 outputs 中绑定，用户名仅为示例）：

```nix
home-manager.users.meorion = {
  imports = [ inputs.file-box.homeManagerModules.default ];
  programs.file-box = {
    enable = true;
    autostart = true; # 默认 false
    autostartMethod = "systemd"; # "xdg" 或 "manual"
  };
};
```

独立 Home Manager 同样可把 `inputs.file-box.homeManagerModules.default` 加进其 `modules` 列表，再设置 `programs.file-box.enable`。也可只安装包，不导入模块：

```nix
home.packages = [
  inputs.file-box.packages.${pkgs.stdenv.hostPlatform.system}.default
];
```

系统级仅安装程序时，可将相同包放入 `environment.systemPackages`，但仍应以桌面用户运行。不要启动系统级守护进程或使用 sudo。

- `systemd`：创建用户级服务，跟随 `graphical-session.target`；用 `systemctl --user status file-box` 查看。需要桌面会话启动该 target 并将桌面环境导入 user manager。
- `xdg`：Home Manager 声明式生成 XDG Autostart 项，适用于支持该协议的桌面。
- `manual`：在没有 graphical-session.target 或 XDG 管理器的纯 Hyprland 中，设置 `autostart = true; autostartMethod = "manual";`，再由自己的声明式 Hyprland 启动配置运行 `filebox --autostart`（传统配置为 `exec-once = filebox --autostart`）。无需运行第二份服务。

自启默认为关闭，登录自启不会打开浏览器。Nix 包的托盘自启选项只显示声明式状态，不允许修改 Hyprland 配置、自启脚本或 XDG 自启文件。若旧安装已创建自启项，请先通过旧程序取消或手动移除旧的 File Box 项，避免重复启动（不要删除其他应用的启动项）。运行中的程序可从 Caelestia/Waybar 托盘打开网页或退出；必要时重启程序使配置状态生效。

数据仍存放在 `$XDG_DATA_HOME/filebox`（默认 `~/.local/share/filebox`），不写入 Nix store，更新/卸载不删除数据。程序维持现有回环 HTTP 和用户会话 D-Bus。LAN 防火墙由 NixOS 管理，默认不开放；仅对可信的实际局域网接口放行：

```nix
networking.firewall.interfaces."wlp9s0" = {
  allowedUDPPorts = [ 5353 ];
  allowedTCPPorts = [ 38457 ];
};
```

替换接口名，并保持 TCP 端口与应用设置一致。不要开放 HTTP 管理端口 38456；LAN 尚未实现认证或加密。

### 从源码构建和验证

在仓库根目录执行：

```sh
nix flake check --no-update-lock-file
nix build .#file-box --no-update-lock-file
bash nix/smoke.sh result
dbus-run-session -- env FILE_BOX_SMOKE_TRAY=1 bash nix/smoke.sh result
```

Flake 锁定 Nixpkgs 和 bun2nix；依赖 tarball 使用 `bun.lock` 中的 SHA-512，Nix 在固定输出 fetcher 中下载，普通构建沙箱不联网。依赖变更后从仓库根目录运行 `bun nix/update-bun-deps.mjs`，提交更新后的 manifest 与 Bun lock。构建只编译当前 Linux 系统的产物，复用现有打包脚本、不联网下载交叉编译运行时；Nixpkgs 中的 Bun 版本由 flake.lock 固定（与开发指定的 Bun 1.4.4 同一系列）。

交付文件在 `result/lib/file-box`，可执行入口在 `result/bin/filebox`。Nix 构建检查类型、启动逻辑以及资源文件；独立 smoke 在临时 XDG 目录验证 HTTP、SPA、Monaco、数据持久化、退出，并可在隔离 D-Bus 会话中验证 SNI/DBusMenu。真实的 Caelestia 托盘和登录行为仍需桌面实机验收。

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

本机验证：类型检查、Vite 构建、22 项默认测试通过；指定本机 JDK 后 JVM 双向 WATCH/GET、modified UTF-8 与真实 mDNS 自动发现全部通过，总计 25 项常规测试；另有 2 项隔离 Linux 托盘与独立产物测试。大文件测试以分块流上传 12 MiB；协议另覆盖超过 32 位的长度，不代表已实际传输多 GB 文件。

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

## Linux 状态栏：Hyprland / Caelestia 与其他桌面

Linux 独立程序通过会话 D-Bus 导出 StatusNotifierItem（SNI）与 DBusMenu，使用相同的机器人图标。无需 GTK、Electron 或原生 Node 插件。左键打开网页；右键提供 **打开 File Box / 开机自启 / 退出 File Box**。自启启动不打开网页，手动启动保持原行为。

```sh
bun run package bun-linux-x64
./release/bun-linux-x64/filebox
```

请完整保留同目录的 client/ 和 assets/，并以桌面登录用户运行，不要用 sudo。托盘只在打包后的 Linux 程序中启用；源码开发服务保持原行为。无桌面 D-Bus 的 SSH/服务器环境下，文件服务继续运行；可设 `FILE_BOX_NO_TRAY=1` 主动禁用托盘。状态栏晚于程序启动或重启时，程序会重新注册。

桌面支持条件：

| 桌面/状态栏 | 要求 |
| --- | --- |
| Hyprland + Caelestia / Quickshell | 启用系统托盘，折叠时展开；不要将应用 ID `file-box` 放入 hiddenIcons。[Caelestia 托盘实现](https://github.com/caelestia-dots/shell/blob/main/modules/bar/components/Tray.qml) |
| Waybar | 配置中包含 `tray` 模块。[Waybar 托盘文档](https://github.com/Alexays/Waybar/wiki/Module:-Tray) |
| KDE Plasma / 其他 SNI 面板 | 开启状态通知器/系统托盘组件；按 SNI / DBusMenu 协议适配，尚未逐个桌面实测 |
| GNOME Shell | 需要启用 [AppIndicator / KStatusNotifierItem 扩展](https://extensions.gnome.org/extension/615/appindicator-support/) |
| 仅支持旧 XEmbed 的面板 | 本次未实现 XEmbed，需启用支持 SNI 的面板插件 |

开机自启默认关闭，仅在菜单点击时修改当前用户配置，不在普通启动时自动安装：

- 普通桌面：按 [XDG Autostart](https://specifications.freedesktop.org/autostart/latest/) 创建 `$XDG_CONFIG_HOME/autostart/file-box.desktop`（默认 ~/.config）。
- Hyprland：若检测到 Hyprland 会话并存在 `~/.config/hypr/hyprland.conf`，在其中增删带 `BEGIN/END File Box autostart` 标记的 `exec-once` 块，保留其他配置、文件权限及符号链接。该分支不再创建 XDG 启动项，避免重复启动。
- 两种方式都调用 `~/.config/filebox/autostart.sh`，记录可执行文件与数据目录并传入 `--autostart`。支持路径空格与中文。迁移程序位置后，取消并重新勾选自启。
- 自定义 Hyprland 主配置可用 `FILE_BOX_HYPRLAND_CONFIG=/absolute/path/hyprland.conf` 指定。若不存在可编辑的主配置，则回退 XDG；纯 Hyprland 会话还需有 XDG 自启管理器。
- Home Manager / Nix 管理的只读 Hyprland 配置无法由菜单改写，需在声明式配置中添加相同 `exec-once` 调用。菜单修改失败会返回错误并保留真实勾选状态；不会覆盖只读文件或接管用户自建的同名 .desktop。

验证命令：

```sh
bun run test:linux           # 隔离 D-Bus 会话内的协议与菜单测试
bun run test:linux:compiled  # 先打包 Linux，验证独立程序的托盘、静默自启、打开网页与退出
```

需要系统提供 dbus-run-session 执行上述测试。测试只修改临时目录，不接触真实桌面自启配置。目前通过了隔离 D-Bus 与 Linux x64 独立产物测试；Caelestia、KDE、Waybar、GNOME 的实际面板显示与登录自启仍需对应桌面验收。

## 一次构建三个平台与 Windows 安装包

在本目录安装依赖，并准备 NSIS 3（`makensis` 可在 PATH 找到）。Linux/macOS 还需要 `zip` 命令；Windows 使用系统 PowerShell 压缩：

```sh
bun install
bun run build:all
# 也可直接运行：bun run build-all.ts
```

脚本 `build-all.ts` 放在 Desktop 根目录。先检查打包工具，再构建一次前端，依次编译各平台，将 macOS/Linux 打成 ZIP，最后调用 `installer/windows.nsi` 生成 Windows 安装包：

```text
release/
├── FileBox-0.1.1-darwin-arm64.zip
├── FileBox-0.1.1-darwin-x64.zip
├── FileBox-0.1.1-linux-x64.zip
├── FileBox-0.1.1-linux-arm64.zip
├── FileBox-0.1.1-windows-x64-setup.exe
└── build-manifest.json
```

ZIP 内包含平台目录及完整的程序、client/ 和 assets/，解压后需保留完整目录。Windows 直接分发 setup.exe，不再额外生成 ZIP。中间文件放在 `release/.build/`，全部构建成功后自动清理；失败时保留以便排查。构建清单记录 ZIP 和 EXE 路径。旧版本构建产物不会自动删除。Windows 默认安装位置为 `%LOCALAPPDATA%/Programs/FileBox`，提供开始菜单快捷方式、可选桌面快捷方式和卸载入口；开机自启仍由托盘菜单控制。升级和卸载前先退出托盘程序，卸载保留 `%LOCALAPPDATA%/FileBox` 数据。

NSIS 不在 PATH 时可通过环境变量 `MAKENSIS` 指定其可执行文件。Windows 上也会尝试查找 Program Files 中的标准 NSIS 安装位置：

```sh
MAKENSIS=/absolute/path/to/makensis bun run build:all
```

首次交叉编译需要联网下载相应 Bun 运行时。构建失败会以非零状态退出，全部成功后才写入本次 build-manifest.json。macOS 产物是未签名的命令行程序目录，尚未生成 .app/.dmg 或执行 Apple 签名、公证；Windows 安装包未签名。跨平台编译成功不代表已完成每个平台的实际运行与安装/卸载验收。
