<div align="center">
  <img src="docs/screenshots/app-icon.png" width="112" alt="N2NDesk icon" />

  <h1>N2NDesk</h1>

  <p><b>私有 N2N 局域网远程控制 · Private N2N Remote Control for Android</b></p>

  <p>
    <a href="https://github.com/maomaodashetou/N2NDesk/releases/latest"><img src="https://img.shields.io/badge/version-1.5.12-0071FF?style=flat-square" alt="version"></a>
    <img src="https://img.shields.io/badge/Android-7.0%2B-34C759?style=flat-square" alt="Android 7.0+">
    <img src="https://img.shields.io/badge/ABI-arm64--v8a-8E8E93?style=flat-square" alt="arm64-v8a">
    <img src="https://img.shields.io/badge/license-AGPL--3.0-1D1D1F?style=flat-square" alt="AGPL-3.0">
  </p>

  <p>
    <a href="#中文说明"><b>简体中文</b></a> ·
    <a href="#english"><b>English</b></a> ·
    <a href="docs/N2NDesk_使用手册_v1.5.12.pdf"><b>使用手册 PDF</b></a>
  </p>
</div>

---

## 中文说明

N2NDesk 是一款面向 Android 的私有远程控制应用，把 **RustDesk LAN-only 分支**与 **hin2n（N2N P2P VPN）** 整合进同一个 APK：设备加入自建的 N2N 虚拟局域网后即可按虚拟 IP 直接互连，不依赖第三方云中转、不需要公网端口映射。界面按 Apple 风格重新设计，浅色 / 深色主题跟随系统。

> 项目基于 [tyaro/rustdesk-lan](https://github.com/tyaro/rustdesk-lan)（RustDesk 1.5.x LAN-only 分支）深度定制，并集成 [hin2n](https://github.com/switch-iot/hin2n) 原生库与 VPN 服务。

### 功能特性

- **一站式私有远控**：一个应用内完成「加入 N2N 网络 → 设置固定密码 → 启动共享屏幕 → 远控另一台设备」，无需再安装多个工具。
- **N2N 虚拟局域网**：只暴露 6 个基础参数（超级节点、社区名称、加密密钥、本机虚拟 IP、子网掩码、MTU），高级选项按常规值预置隐藏；带格式校验、密钥掩码显示与随机 MAC 生成。
- **固定密码安全模型**：取代一次性密码，长度不限，支持字母、数字与符号；加盐哈希后仅保存在本机，界面不回显原文。**未设置固定密码时禁止启动共享服务。**
- **Apple 风格界面**：底栏四 Tab（连接 / 共享屏幕 / N2N / 设置）采用悬浮毛玻璃胶囊；远控会话配备深色毛玻璃工具条；全局跟随系统浅色 / 深色主题。
- **远程控制体验**：单指点击 / 长按 / 拖拽，三指滚轮，双指缩放平移；平板与手机自适应；硬件解码开关；远程键盘、快捷导航按键。
- **稳定在线**：屏幕保持三模式（常亮 / 暗屏不熄 / 关闭）、后台保活前台服务、统一悬浮球（可关闭）。
- **干净精简**：移除 RustDesk 云端服务、公网中转 / 打洞、聊天、版本更新、服务器设置等模块；关闭云备份（`allowBackup=false`）；无遥测、无统计上报。

### 界面预览

| 连接 | 共享屏幕 | N2N | 远程控制 |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/connection.png" width="200" alt="连接页"> | <img src="docs/screenshots/server.png" width="200" alt="共享屏幕页"> | <img src="docs/screenshots/n2n.png" width="200" alt="N2N 页"> | <img src="docs/screenshots/remote.png" width="200" alt="远程控制"> |

| 设置 | 屏幕保持 | 固定密码 |
| :---: | :---: | :---: |
| <img src="docs/screenshots/settings.png" width="200" alt="设置页"> | <img src="docs/screenshots/screen-mode.png" width="200" alt="屏幕保持"> | <img src="docs/screenshots/password.png" width="200" alt="固定密码"> |

> 配图中的 IP、端口、社区名称、设备 ID 均为示例值（如 `203.0.113.10:7777`、`DEMO_NET`、`10.10.0.10`、`123 456 789`）。

### 工作原理

```mermaid
flowchart LR
    subgraph LAN["N2N 虚拟局域网（自建超级节点）"]
        direction LR
        A["主控设备<br/>N2NDesk"] <-->|"直连：10.10.0.10:7000<br/>固定密码验证"| B["被控设备<br/>N2NDesk"]
    end
    A -.-> S["超级节点<br/>仅负责协调，不转发画面"]
    B -.-> S
```

- **hin2n** 负责创建 `tun` 虚拟网卡，把设备接入 N2N 社区；
- **RustDesk LAN-only 核心** 负责屏幕采集、视频编码、输入注入与 P2P 会话；
- **N2NDesk** 在同一个 APK 内提供 N2N 桥接、固定密码策略与统一界面，让上述能力开箱即用。

### 下载与安装

| 文件 | 说明 |
| --- | --- |
| [N2NDesk_v1.5.12.apk](https://github.com/maomaodashetou/N2NDesk/releases/download/v1.5.12/N2NDesk_v1.5.12.apk) | Android 7.0+（API 24+），arm64-v8a |
| [N2NDesk_使用手册_v1.5.12.pdf](docs/N2NDesk_使用手册_v1.5.12.pdf) | 14 页图文使用手册（中文） |

**首次使用四步：**

1. **N2N**：填写超级节点、社区名称、密钥与本机虚拟 IP，打开顶部开关并在系统弹窗中允许 VPN。
2. **共享屏幕 → 固定密码**：点击「修改 / 设置」设定固定密码（长度不限）。
3. **共享屏幕 → 启动服务**：确认提示并允许屏幕捕获；如需远程点击与输入，再开启「输入控制」并启用 `N2NDesk Input` 无障碍服务。
4. **连接**：在主控端「连接」页输入被控端的 N2N 直连地址（如 `10.10.0.10:7000`）或设备 ID，按提示输入固定密码即可远控。

### 权限说明

| 权限 / 能力 | 用途 |
| --- | --- |
| 屏幕捕获（MediaProjection） | 采集本机画面并发送给已通过固定密码验证的主控端 |
| 无障碍服务（N2NDesk Input） | 仅在开启「输入控制」时注入点击、滑动与按键 |
| VPN 服务 | 由 hin2n 建立 N2N 虚拟局域网网卡 |
| 悬浮窗 | 显示唯一可拖动的 N2NDesk 悬浮球（可在设置中关闭） |
| 通知 | 常驻显示服务与 N2N 运行状态 |
| 忽略电池优化 | 可选：降低长时间在线时的休眠断连概率 |

### 构建指南

仓库**不包含任何签名材料与密钥**（`key.properties`、`*.keystore`、`*.jks` 均已忽略），并已附带 hin2n 的 arm64-v8a 原生库，可按以下步骤自行构建：

**环境要求**：Linux（已在 Ubuntu 20.04 验证）、Flutter 3.35.x（Dart 3.x）、Android SDK 36、Android NDK `28.2.13676358`、Rust 1.75.0（含 `aarch64-linux-android` 目标）、`cargo-ndk`、vcpkg（`libvpx` / `libyuv` / `opus` / `aom`，见 `vcpkg.json`）。

```bash
# 1) 构建 Rust 核心库（参考 flutter/ndk_arm64.sh）
cargo ndk --platform 21 --target aarch64-linux-android build --release --features flutter,hwcodec
# 将产物 librustdesk.so（以及 NDK 的 libc++_shared.so）复制到：
#   flutter/android/app/src/main/jniLibs/arm64-v8a/

# 2) 构建 Flutter Android 应用
cd flutter
flutter pub get
flutter build apk --release --target-platform android-arm64
```

**关于签名**：复制 `flutter/android/key.properties.example` 为 `flutter/android/key.properties`，填入自己的 keystore 信息即可产出正式签名包；未配置时仍可正常构建未签名 release 包。

**桌面端**：本仓库继承的 `src/` 与 `libs/` 仍保留 RustDesk LAN-only 的桌面端代码，但本项目的界面改造、N2N 集成与发布均以 Android（`flutter/`）为准。

### 目录结构

```text
.
├── flutter/                     # Flutter 界面与 Android 工程
│   ├── lib/mobile/pages/        # 连接 / 共享屏幕 / N2N / 设置 / 远程控制页面
│   ├── lib/models/              # 服务、N2N 等状态模型
│   └── android/                 # Kotlin / Java 原生层
│       └── app/src/main/
│           ├── kotlin/com/carriez/rustdesk_lan/   # MainService、InputService、N2nBridge 等
│           ├── java/cn/yunzhou/n2nrd/             # N2N 配置、悬浮球、VPN 入口
│           ├── java/wang/switchy/hin2n/           # hin2n 服务适配
│           └── jniLibs/arm64-v8a/                 # hin2n 原生库
├── src/                         # Rust 核心（LAN-only 改造：直连、N2N 直连地址等）
├── libs/                        # Rust 子库（hbb_common、scrap、enigo 等）
├── res/                         # 图标与资源
├── docs/                        # 使用手册与脱敏配图
├── Cargo.toml / Cargo.lock      # Rust 版本 1.5.12
└── flutter/pubspec.yaml         # Flutter 版本 1.5.12+78
```

### 相对上游的主要改动

- 品牌与包名独立为 **N2NDesk**（`com.yunzhou.n2ndesk`），重绘应用图标与全套界面图标；
- 移除公网中转 / 打洞、云端 API、聊天、更新检查、服务器设置等模块，仅保留直连与 N2N 虚拟网络路径；
- 集成 hin2n 原生库、`N2NService` / `N2nBridge` / `N2nConfig`，在 Flutter 侧新增 N2N 页面与校验逻辑；
- 新增固定密码策略：未设置固定密码时禁止启动共享服务，校验失败回滚开关状态；
- 重写移动端界面：四 Tab 保活叠层、悬浮玻璃底栏、远程控制毛玻璃工具条、屏幕保持三模式、整行开关、跟随系统主题等；
- 修复远控实时画面回传、画面方向、无障碍输入、后台保活与权限流程等稳定性问题；
- 精简清单权限并关闭云备份（`allowBackup=false`）。

### 致谢与许可

本项目以 **AGPL-3.0** 许可发布（见 [LICENSE](LICENSE)）。它基于以下优秀开源项目构建，特此致谢：

- [RustDesk](https://github.com/rustdesk/rustdesk) — 远程桌面核心（AGPL-3.0）
- [tyaro/rustdesk-lan](https://github.com/tyaro/rustdesk-lan) 与 [tyaro/hbb_common](https://github.com/tyaro/hbb_common) — LAN-only 分支与基础库
- [switch-iot/hin2n](https://github.com/switch-iot/hin2n) — N2N 虚拟局域网实现（原生库与服务适配）
- [Flutter](https://flutter.dev) — 跨平台界面框架

依 AGPL-3.0 要求，任何修改并分发本项目的衍生作品同样需要以 AGPL-3.0 开源，并保留原作者署名与许可声明。

### 免责声明

本项目仅供学习研究与合法用途，例如远程管理自己拥有或已获明确授权的设备。请勿用于未经授权的访问、控制或侵犯他人隐私；使用本软件所产生的一切后果由使用者自行承担。

---

## English

N2NDesk is a private remote-control app for Android that packs the **RustDesk LAN-only fork** and **hin2n (N2N P2P VPN)** into a single APK. Once devices join your self-hosted N2N virtual LAN, they connect directly by virtual IP — no third-party relay, no cloud account, and no public port forwarding. The UI follows an Apple-style design with automatic light / dark theme.

> Built on top of [tyaro/rustdesk-lan](https://github.com/tyaro/rustdesk-lan) (RustDesk 1.5.x LAN-only fork) and integrated with [hin2n](https://github.com/switch-iot/hin2n) native libraries and VPN service.

### Features

- **All-in-one private remote control** — join an N2N network, set a fixed password, start screen sharing and control another device from one app.
- **N2N virtual LAN** — only six basic fields (supernode, community, encryption key, virtual IP, netmask, MTU); advanced options are preset and hidden. Includes validation, masked key input and random MAC generation.
- **Fixed-password security model** — replaces one-time passwords; any length, letters/digits/symbols allowed; salted-hashed and stored locally only, never shown in plaintext. **The sharing service refuses to start until a fixed password is set.**
- **Apple-style UI** — four tabs (Connect / Share Screen / N2N / Settings) with a floating glass capsule tab bar, a dark glass toolbar in remote sessions, and system-following light / dark themes.
- **Remote control experience** — tap, long-press, drag, three-finger scrolling, pinch-to-zoom, hardware decoding toggle, remote keyboard and quick navigation keys.
- **Stay online** — three screen-keep modes (Always on / Dim & keep awake / Off), foreground keep-alive service, single floating ball (can be disabled).
- **Clean and minimal** — removed RustDesk cloud services, public relay / NAT punching, chat, update checker and server settings; cloud backup disabled (`allowBackup=false`); no telemetry.

### Screenshots

See the [screenshots](#界面预览) above — Connect, Share Screen, N2N, Remote Control, Settings, Screen Keep and Fixed Password. All IPs, ports, community names and device IDs in the screenshots are placeholders.

### How it works

- **hin2n** creates the `tun` interface and joins the device to an N2N community.
- **RustDesk LAN-only core** handles screen capture, video encoding, input injection and the P2P session.
- **N2NDesk** glues them together with the N2N bridge, fixed-password policy and a unified UI.

### Download & Quick Start

| File | Notes |
| --- | --- |
| [N2NDesk_v1.5.12.apk](https://github.com/maomaodashetou/N2NDesk/releases/download/v1.5.12/N2NDesk_v1.5.12.apk) | Android 7.0+ (API 24+), arm64-v8a |
| [User Manual (PDF, Chinese)](docs/N2NDesk_使用手册_v1.5.12.pdf) | 14-page illustrated manual |

1. **N2N** — fill in supernode, community, key and your virtual IP; turn on the switch and allow the VPN prompt.
2. **Share Screen → Fixed Password** — set a password of any length.
3. **Share Screen → Start Service** — confirm the prompt and allow screen capture; enable **Input Control** (Accessibility service `N2NDesk Input`) if remote input is needed.
4. **Connect** — on the controller, enter the target's N2N direct address (e.g. `10.10.0.10:7000`) or device ID, then enter the fixed password.

### Permissions

| Permission / capability | Purpose |
| --- | --- |
| Screen capture (MediaProjection) | Streams this device's screen to an authenticated controller |
| Accessibility service (`N2NDesk Input`) | Injects taps, swipes and keys only when Input Control is enabled |
| VPN service | Creates the N2N virtual LAN interface via hin2n |
| Overlay | Shows the single draggable N2NDesk floating ball (optional) |
| Notifications | Persistent status of the sharing service and N2N |
| Ignore battery optimization | Optional, reduces disconnects during long sessions |

### Build

No signing material or secrets are included (`key.properties`, `*.keystore` and `*.jks` are git-ignored). The ARM64 hin2n native libraries are bundled so the project can be built directly.

**Requirements** — Linux (verified on Ubuntu 20.04), Flutter 3.35.x (Dart 3.x), Android SDK 36, Android NDK `28.2.13676358`, Rust 1.75.0 with the `aarch64-linux-android` target, `cargo-ndk`, and vcpkg (`libvpx`, `libyuv`, `opus`, `aom` — see `vcpkg.json`).

```bash
# 1) Build the Rust core (see flutter/ndk_arm64.sh)
cargo ndk --platform 21 --target aarch64-linux-android build --release --features flutter,hwcodec
# Copy the resulting librustdesk.so (and NDK's libc++_shared.so) to:
#   flutter/android/app/src/main/jniLibs/arm64-v8a/

# 2) Build the Flutter Android app
cd flutter
flutter pub get
flutter build apk --release --target-platform android-arm64
```

**Signing** — copy `flutter/android/key.properties.example` to `flutter/android/key.properties`, fill in your own keystore details, and a signed release APK will be produced. Without it, the build still succeeds as an unsigned release APK.

### Differences from upstream

- Rebranded as **N2NDesk** (`com.yunzhou.n2ndesk`) with a redesigned icon set.
- Removed public relay / NAT punching, cloud APIs, chat, update checker and server settings; direct and N2N connections only.
- Integrated hin2n native libraries, `N2NService`, `N2nBridge` and `N2nConfig`, plus a dedicated N2N page with validation.
- Added the fixed-password policy (sharing cannot start until it is set, failed validation rolls back the switch).
- Redesigned the mobile UI: preserved tab layers, floating glass tab bar, glass remote toolbar, three screen-keep modes, full-row switches, system-following theme.
- Fixed real-time remote video, orientation, accessibility input, background keep-alive and permission flows; trimmed manifest permissions and disabled cloud backup.

### Credits & License

Released under the **AGPL-3.0** license (see [LICENSE](LICENSE)). With thanks to:

- [RustDesk](https://github.com/rustdesk/rustdesk) — remote desktop core (AGPL-3.0)
- [tyaro/rustdesk-lan](https://github.com/tyaro/rustdesk-lan) & [tyaro/hbb_common](https://github.com/tyaro/hbb_common) — LAN-only fork and core libraries
- [switch-iot/hin2n](https://github.com/switch-iot/hin2n) — N2N virtual LAN implementation (native libraries and service adapter)
- [Flutter](https://flutter.dev) — cross-platform UI toolkit

Under AGPL-3.0, any modified and distributed derivative work must also be open-sourced under AGPL-3.0 with original attribution and license notices preserved.

### Disclaimer

This project is provided for learning, research and lawful use only — for example, remotely managing devices you own or are explicitly authorized to access. Do not use it for unauthorized access, control or privacy invasion. The authors are not responsible for any misuse or consequences.
