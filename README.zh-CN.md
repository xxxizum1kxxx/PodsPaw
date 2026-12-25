[English](README.md) | 简体中文

# PodsPaw：遵循 Yoin 设计语言的 Android AirPods 管理器（内置 Auto-EQ）

> [!IMPORTANT]
> **AI 生成内容说明。** 本仓库绝大部分代码、DSP 数学实现、图标矢量路径、测试与文档由 AI 编码代理在仓库所有者指导下完成。
> - 核心逻辑、RBJ 双二阶滤波数学、通知状态机、AACP 数据包编解码及 Yoin 设计守卫已通过 **22/22 JVM 单元测试**、**0 个 Android Lint 错误**（`minSdk = 31`）、完整的 **Debug 与 R8 Release APK 构建**（含原生 `arm64-v8a` / `armeabi-v7a` C++ 库），以及 **无头 Compose Preview 渲染**验证。
> - **尚未在真机或 AirPods 硬件上实测。** 蓝牙 L2CAP/AACP 实机握手、`DynamicsProcessing` 音频路由及 OEM HAL 兼容性、运行时权限与可选 Root/Xposed 钩子路径需在有 ADB 调试机后进一步验证。

> [!NOTE]
> **许可证与致谢。** PodsPaw 基于 **GPL-3.0**（[LICENSE](LICENSE)）开源，与上游协议参考项目 [LibrePods](https://github.com/librepods-org/librepods) 保持一致。设计语言与 UI 组件适配自 [Yoin](https://github.com/p2o51/Yoin)、[PiliPaw](https://github.com/p2o51/PiliPaw) 及 [yoin-symbols](https://github.com/p2o51/yoin-symbols)（MIT），完整声明见 [NOTICE](NOTICE)。
> - 本项目为独立开源项目，与 Apple Inc. 无任何关联或背书。AirPods 为 Apple Inc. 的商标。

---

## 视觉预览

### 自适应桌面图标（圆形、圆角矩形、单色主题）

![PodsPaw adaptive launcher icon preview sheet](docs/media/icon-sheet.png)

### Compose Preview 渲染图

| 手机 — 浅色 | 手机 — 深色 | 平板（1280×800）— Auto-EQ Studio |
| --- | --- | --- |
| ![PodsPaw dashboard light](docs/media/dashboard-light.png) | ![PodsPaw dashboard dark](docs/media/dashboard-dark.png) | ![PodsPaw Auto-EQ studio tablet](docs/media/autoeq-tablet-dark.png) |

---

## 核心亮点与架构

PodsPaw 使用 Jetpack Compose（`minSdk = 31` / Android 12，`compileSdk / targetSdk = 36`）以 **Yoin / PiliPaw Material 3 Expressive** 设计语言从零重构 **LibrePods**，新增内置 **Auto-EQ Studio**，并将原本繁杂的通知重构为克制、优雅的双通道模型。

1. **Yoin / PiliPaw Expressive 界面（`ui/`、`feature/`）**
   - 双种子 `ExpressiveColorSchemeFactory`（`SPEC_2025`）、纯弹簧 `YoinMotion`、`ContinuousRoundedCornerShape`、`SeamTide`、`RichHaptics`、**Google Sans Flex** 字体与 `YoinSymbols`。
   - 扁平色调色块，零 `HorizontalDivider`、零 `material-icons`，完整**中英双语**字符串对齐（`values/strings.xml` + `values-zh-rCN/strings.xml`）。
   - 自适应 3 标签外壳（`耳机` / `自动 EQ` / `设置`）：手机使用悬浮胶囊底栏，横屏中等窗口与展开平板使用常驻侧栏（≥ 840dp 双栏布局）。
   - **AirPods 主舞台**（`AirPodsArtwork.kt`）：随主题协调的矢量耳机插画与会随聆听模式（`关闭`、`通透`、`自适应`、`降噪`）变形的 `MaterialShapes` 光晕。

2. **内置 Auto-EQ 工坊（`audio/eq/`、`audio/engine/`）**
   - 纯 Kotlin **RBJ 双二阶滤波器**评估（`Peaking`、`LowShelf`、`HighShelf`），自动投影到 **31 段 ISO 1/3 倍频程**（20 Hz – 20 kHz）并计算安全前级衰减（峰值 `<= -0.5 dB`）。
   - 内置基于 **B&K 5128 / AutoEQ** 参考数据的补偿预设：
     - **AirPods Pro 2（USB-C / Lightning）**：`JM-1 (5128 Tilt)`、`JM-1 Neutral`、`Harman IE 2019v2`、`Warm Vocal`。
     - **AirPods Pro 3**：`JM-1 (5128 Tilt)`（收敛 V 型低频轰头与 8 kHz 刺耳峰）、`JM-1 Neutral`、`Harman IE 2019v2`、`Smooth Treble`。
     - **AirPods Pro 1**、**AirPods 4 (ANC)** 与 **AirPods Max**。
   - 基于 Android `DynamicsProcessing` 的 31 段 PostEQ + `-0.5 dB` 安全限幅器（带 `Equalizer` 回退），支持**全局混音**（`sessionId = 0`）与**按会话**模式、连接自动匹配型号、断开/扬声器路由自动旁通、**A/B 对比**、**0%–150% 补偿强度滑块**及 **Equalizer APO `.txt`** 导入导出。
   - 支持耳机内置 **硬件三段 EQ**（低 / 中 / 高）。

3. **极简双通道通知（`notification/`）**
   - `podspaw_live_status`（`IMPORTANCE_LOW`，静默、无角标）：**仅在连接时显示**（或用户主动开启静默待机），展示设备名、聆听模式、`L / R / Case` 电量汇总、当前 Auto-EQ 标签与最多 2 个快捷按钮（`模式`、`EQ`）。
   - `podspaw_battery_alert`（`IMPORTANCE_DEFAULT`，可开关）：单次放电周期内低电量**最多提醒一次**（带回差重置）。
   - 零 socket 失败弹窗轰炸：连接失败采用静默指数退避重试，并写入 **设置 → 诊断**（支持一键复制）。

4. **LibrePods 功能对齐（`protocol/`、`service/`、`feature/`）**
   - 兼容 Android 12+ 的 L2CAP/AACP 客户端、原生 C++ `libbluetooth_socket.so` 与 `libl2c_fcr_hook.so`（`arm64-v8a` / `armeabi-v7a`，JNI 已迁移至 `com.podspaw.protocol.NativeBridge`）、快捷设置降噪磁贴、控制与手势、听力与通透调节及诊断日志页。

---

## 快速开始与源码构建

需要 JDK 17–25（已在 OpenJDK 25 上验证）、Android SDK 36、Build-Tools `36.0.0`、NDK `29.0.14206865` 与 CMake `3.22.1`。

```bash
git clone https://github.com/xxxizum1kxxx/PodsPaw.git
cd PodsPaw

# 单元测试与 Yoin/Paw 设计守卫
./gradlew :app:testDebugUnitTest --max-workers=4

# Android Lint（验证 API 31 NewApi 兼容性）
./gradlew :app:lintDebug --max-workers=4

# 构建 Debug 与 R8 压缩 Release APK
./gradlew :app:assembleDebug :app:assembleRelease --max-workers=4
```

构建产物位于 `app/build/outputs/apk/debug/` 与 `app/build/outputs/apk/release/`。

---

## 仓库结构

| 路径 | 类别 | 内容 |
| --- | --- | --- |
| [`app/src/main/java/com/podspaw/ui/`](app/src/main/java/com/podspaw/ui/) | UI 组件库 | Yoin/PiliPaw 主题、`YoinMotion`、`SeamTide`、`MainShell`、`AirPodsArtwork` |
| [`app/src/main/java/com/podspaw/feature/`](app/src/main/java/com/podspaw/feature/) | 功能页面 | `dashboard`、`eq`（含 `FrCurveCanvas`）、`controls`、`hearing`、`settings`、`onboarding` |
| [`app/src/main/java/com/podspaw/audio/`](app/src/main/java/com/podspaw/audio/) | Auto-EQ | RBJ `BiquadFilter`、`GraphicEqProjector`、`AutoEqParser`、`BuiltInEqCatalog`、`DynamicsEqEngine`、`AutoEqController` |
| [`app/src/main/java/com/podspaw/notification/`](app/src/main/java/com/podspaw/notification/) | 通知系统 | 纯 Kotlin `NotificationStateMachine` 与双通道 `PodsNotificationManager` |
| [`app/src/main/java/com/podspaw/protocol/`](app/src/main/java/com/podspaw/protocol/) | 协议层 | `AirPodsModels`、`Packets`、`BluetoothAacpClient`、`NativeBridge` |
| [`app/src/main/java/com/podspaw/service/`](app/src/main/java/com/podspaw/service/) | 系统服务 | `PodsService`、`PodsQuickSettingsService`、`BootReceiver` |
| [`app/src/main/cpp/`](app/src/main/cpp/) | 原生 JNI | `bluetooth_socket.cpp`、`l2c_fcr_hook.cpp`、`xz/` 解码器 |
| [`app/src/test/java/com/podspaw/`](app/src/test/java/com/podspaw/) | 测试 | 22 项单元测试与设计守卫 |
| [`third_party/yoin-symbols/`](third_party/yoin-symbols/) | 图标 | Yoin Symbols 源码构建引入（MIT） |
| [`docs/`](docs/design.md) | 文档 | 仅英文设计文档（`design.md`）、`AGENT_BRIEF.md` 与预览图（`docs/media/`） |

仅 `README.md` / `README.zh-CN.md` 提供中英双语；`docs/` 下其余文档均仅提供英文版本。

---

## 验证状态

| 检查项 | 结果 |
| --- | --- |
| JVM 单元测试与设计守卫 | **22 通过，0 失败**（`BiquadAndAutoEqTest`、`AutoEqControllerTest`、`NotificationStateMachineTest`、`AirPodsProtocolTest`、`PawGuardrailTest`） |
| Android Lint（`minSdk = 31`） | **0 错误**，99 警告（无 `NewApi` 错误） |
| Debug / Release 构建 | 均成功生成，含原生 `arm64-v8a` / `armeabi-v7a` 动态库（Release APK 约 6.0 MB，已开启 R8 与资源收缩） |
| 视觉界面检查 | 自适应图标预览表 + 3 张 Compose Preview 渲染图已人工复核并完成多轮打磨 |

### 待真机 ADB 验证项
- 真实 AirPods Pro 2 / Pro 3 上的蓝牙 L2CAP/AACP 握手、电量/入耳检测上报与降噪切换。
- `DynamicsProcessing` 实际音频路由与 OEM HAL 兼容性（全局 / 按会话模式、扬声器自动旁通）。
- 通知栏渲染与快捷按钮（`模式` / `EQ`）、快捷设置磁贴及 Android 12–16 运行时权限。
- 非 ColorOS/Pixel ROM 上的可选 Xposed/Root L2CAP 钩子路径。

## 相关项目与致谢

- [librepods-org/librepods](https://github.com/librepods-org/librepods)（GPL-3.0）— AirPods 蓝牙协议与原生 L2CAP 钩子
- [p2o51/Yoin](https://github.com/p2o51/Yoin) — 设计语言、动效与配色哲学
- [p2o51/PiliPaw](https://github.com/p2o51/PiliPaw) — Material 3 Expressive Paw UI 组件库与 Google Sans Flex
- [p2o51/yoin-symbols](https://github.com/p2o51/yoin-symbols)（MIT）— 统一 Compose 图标集
