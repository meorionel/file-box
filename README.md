<p align="center">
  <img src="./toolbox-robot.png" alt="File Box 图标" width="96" height="96" />
</p>

<h1 align="center">File Box</h1>

<h3 align="center">让文件与文本，在设备间自由流转</h3>

<p align="center">
  一个轻量的跨设备文件共享工具。支持局域网直传与远程共享，在你的设备之间轻松传递文件与文本。
</p>

![screencapture](./screencapture-localhost-3000-2026-12-24-17_51_32.png)

## 项目简介

File Box 是一个面向 Android 和 Web 的文件共享工具，支持上传文件、创建文本文件、下载和删除共享文件。Web 端还提供文本、图片和 PDF 预览，内置 Monaco 编辑器用于新建文本草稿。

- **局域网共享**：设备连接同一网络后自动发现彼此，直接传输文件，无需部署服务端。文件保存在所属设备，Android 应用需保持前台运行。
- **远程共享**：连接同一服务端，通过访问令牌共享文件。文件存储在 Cloudflare R2，列表变更实时同步，上传设备离线后仍可下载。

## 子项目与文档

本仓库包含四个子项目，安装、运行和配置说明请查看各自的 README：

| 子项目 | 用途 | 文档 |
| --- | --- | --- |
| `file-box-android` | Kotlin + Compose 原生 Android 客户端，支持局域网与远程共享。 | [Android 使用说明](./file-box-android/README.md) |
| `file-box-desktop` | Bun 本地桌面服务，提供原有 Web UI、局域网与远程共享。 | [Desktop 使用说明](./file-box-desktop/README.md) |
| `file-box-web` | Next.js 网页客户端与本机适配器，提供文件列表、预览、文本草稿和上传功能。 | [Web 使用说明](./file-box-web/README.md) |
| `file-box-server` | 基于 Hono、Cloudflare Workers 和 R2 的远程文件服务，通过 WebSocket 同步列表变更。 | [服务端部署说明](./file-box-server/README.md) |

## NixOS / Home Manager

Desktop 版本支持 Flake 安装：`nix run github:meorionel/file-box#file-box`。声明式安装、自启和构建验证见 [Desktop 文档](./file-box-desktop/README.md#nixos--home-manager)。

## 免责声明

- 本项目按“现状”提供，不对其适用性、可用性或数据安全作出保证。请在使用前自行评估风险，并备份重要文件。
- 请仅上传、存储和分享你拥有权利或已获授权的内容，遵守适用法律法规及所使用服务的平台规则。使用者应对自己的操作和分享内容负责。
- 局域网共享应在可信网络中使用；当前局域网协议不提供配对、身份认证或传输加密，同一网络中的设备可能访问已共享的文件。远程部署请使用 HTTPS，妥善保管访问令牌，并自行管理存储权限与服务费用。
- 在适用法律允许的范围内，项目作者及贡献者不对因使用本项目造成的文件丢失、信息泄露、服务中断或其他损失承担责任。
