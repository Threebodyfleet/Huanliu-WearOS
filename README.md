# 环流 · Huanliu for Wear OS

[![Build and test](https://github.com/Threebodyfleet/Huanliu-WearOS/actions/workflows/verify.yml/badge.svg)](https://github.com/Threebodyfleet/Huanliu-WearOS/actions/workflows/verify.yml)
[![Release](https://img.shields.io/github/v/release/Threebodyfleet/Huanliu-WearOS)](https://github.com/Threebodyfleet/Huanliu-WearOS/releases/latest)
[![License](https://img.shields.io/badge/license-GPLv3-117568)](LICENSE)

把可信的 Clash 配置存到手表，在圆屏上选节点、切换配置、查看用量。内核在手表上运行，手表通过自己的 Wi-Fi 或可用的蜂窝网络联网后，手机和电脑都可以离线。

A standalone Wear OS client for Clash YAML. Runs Mihomo on the watch with on-device profiles, node favourites and a sleep timer.

<p align="center">
  <img src="docs/images/home.png" width="23%" alt="运行中的本机代理">
  <img src="docs/images/nodes.png" width="23%" alt="节点搜索和收藏">
  <img src="docs/images/profiles.png" width="23%" alt="配置库">
  <img src="docs/images/timer.png" width="23%" alt="设置定时停止">
</p>

**[下载 1.1.0](https://github.com/Threebodyfleet/Huanliu-WearOS/releases/tag/v1.1.0)** · [图文安装指南](docs/guide.md) · [构建与测试](docs/BUILD.md) · [更新记录](CHANGELOG.md) · [安全说明](SECURITY.md)

## 下载哪个文件

| 使用场景 | 文件 |
| --- | --- |
| Windows 电脑首次安装或从 1.0 升级 | [Windows 安装包](https://github.com/Threebodyfleet/Huanliu-WearOS/releases/download/v1.1.0/Huanliu-1.1.0-Windows.zip)，含 APK、电脑助手、离线图文说明 |
| 已有 ADB 或其他手表安装工具 | [单独下载 ARMv7 APK](https://github.com/Threebodyfleet/Huanliu-WearOS/releases/download/v1.1.0/Huanliu-1.1.0-armeabi-v7a.apk) |
| 审阅代码或离线构建 | [含依赖及上游源码的压缩包](https://github.com/Threebodyfleet/Huanliu-WearOS/releases/download/v1.1.0/Huanliu-1.1.0-source.zip) |

适配目标为支持 `armeabi-v7a` 的 Android 13 / API 33 及以上 Wear OS 手表，重点面向 Galaxy Watch8 Classic 的圆屏与旋转表圈。电脑助手会核对设备类型及架构。**已在 438 × 438 的 Wear OS API 36 x86_64 模拟器上验证，尚未在国行 Watch8 Classic 真机上验证**。纯 64 位系统无法安装此 APK，固件也可能限制无线调试或系统代理。

## 开始使用

1. 将 Windows 压缩包完整解压，打开 `Huanliu-Setup.exe`。按[图文指南](docs/guide.md)配对并安装。1.0 用户请先停止代理，再用新版助手覆盖安装，无须卸载。
2. 在手表点「导入配置 → 电脑传入」。将六位接收码填进助手，传入自己的 YAML 或 HTTPS 订阅。也可直接在表上输入 HTTPS 地址。环流不提供节点或账号。
3. 点节点名选择线路，点圆形按钮启动。支持自定义代理的表内应用可填 HTTP 或 SOCKS5 地址 `127.0.0.1`、端口 `17890`。
4. 如需让遵循系统 HTTP 代理的应用使用环流，可在了解[权限和恢复方式](SECURITY.md)后单独授权，再在表上选择「系统代理 → 本次启用」。完成后关闭无线调试。

> **流量范围**　默认只开放手表本机代理端口。系统代理也只对遵循该设置的应用有效。环流不提供全局 VPN 或 TUN 接管。使用系统代理时，升级、撤权或卸载前请先点「停止代理」。异常断网请重开环流，必要时用电脑助手恢复网络设置。

## 日常操作

- **多配置**　停止代理后点首页顶部的配置名，最多保存 6 份。支持切换、重命名与删除。配置内容和地址由 Android Keystore 保护。
- **节点**　手动模式支持中英文名称搜索和星标置顶。按配置保存选择与收藏，订阅更新时按节点名匹配。切换节点会中断旧连接。
- **分流**　可选择支持的内联规则和策略组。默认使用手动节点。外部规则集、脚本、原配置的 DNS 和监听设置不会照搬。
- **运行管理**　上滑可检测连接、按需读取本次流量与网络，或设置 1、15、30、60、120 分钟后停止。深度休眠可能延后停止时间。

支持 UTF-8 Clash YAML，单份不超过 2 MiB，最多 1000 个节点。优先解析 `proxies`，无可用静态节点时可读取最多 6 个内联或 HTTPS 节点提供方。订阅应返回 YAML。单条节点链接、原始 Base64 列表和整机备份无法直接导入。

## 开源与致谢

环流是独立开发的 Wear OS 客户端和 Windows 助手，可与 [FlClash](https://github.com/concord-net/FlClash) 共用受支持的 Clash 配置。内核采用 [Mihomo v1.19.35](https://github.com/MetaCubeX/mihomo/releases/tag/v1.19.35)，解析使用 SnakeYAML Engine 2.9，地理数据来自 [meta-rules-dat](https://github.com/MetaCubeX/meta-rules-dat)。本项目以 [GNU GPL v3](LICENSE) 发布，第三方材料见[授权说明](licenses/NOTICE.txt)。

欢迎通过 Issues 提交机型、系统版本和已脱敏的复现步骤。请勿公开真实配置、订阅地址、配对码或完整日志。
