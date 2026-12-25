[English](README.md) | 简体中文

# PodsPaw：遵循 Yoin 设计语言的 Android AirPods 管理器（内置 Auto-EQ）

> [!IMPORTANT]
> **AI 生成内容说明。** 本仓库绝大部分代码、DSP 数学实现、图标矢量路径、测试与文档由 AI 编码代理在仓库所有者指导下完成。
> - 核心逻辑、127 段 RBJ 双二阶滤波投影、AACP/ATT/BLE 编解码、头部手势引擎、通知状态机、配置持久化及 Yoin 设计守卫已通过 **43/43 JVM 单元测试**、**Android Lint（`minSdk = 31`，0 个 `NewApi` 错误）**、完整的 **Debug 与 R8 Release APK 构建**（含原生 `arm64-v8a` / `armeabi-v7a` C++ 库），以及 **7 张无头 Compose Preview 渲染图**验证。
> - **尚未在真机或 AirPods 硬件上实测。** 蓝牙 L2CAP/AACP 实机握手、`DynamicsProcessing` 音频路由及 OEM HAL 兼容性、运行时权限与可选 Root/Xposed 钩子路径需在有 ADB 调试机后进一步验证。

> [!NOTE]
> **许可证与致谢。** PodsPaw 基于 **GPL-3.0**（[LICENSE](LICENSE)）开源，与上游协议参考项目 [LibrePods](https://github.com/librepods-org/librepods) 保持一致。设计语言与 UI 组件适配自 [Yoin](https://github.com/p2o51/Yoin)、[PiliPaw](https://github.com/p2o51/PiliPaw) 及 [yoin-symbols](https://github.com/p2o51/yoin-symbols)（MIT），完整声明见 [NOTICE](NOTICE)。
> - 本项目为独立开源项目，与 Apple Inc. 无任何关联或背书。AirPods 为 Apple Inc. 的商标。

---

## 视觉预览

### 自适应桌面图标（圆形、圆角矩形、单色主题）

![PodsPaw adaptive launcher icon preview sheet](docs/media/icon-sheet.png)

### Compose Preview 渲染图

| 手机 — 浅色 | 手机 — 深色 | 控制与手势 — 深色 | 听力与通透 — 浅色 | 设置（中文） |
| --- | --- | --- | --- | --- |
| ![PodsPaw dashboard light](docs/media/dashboard-light.png) | ![PodsPaw dashboard dark](docs/media/dashboard-dark.png) | ![PodsPaw controls dark](docs/media/controls-dark.png) | ![PodsPaw hearing light](docs/media/hearing-light.png) | ![PodsPaw settings zh](docs/media/settings-zh.png) |

| 平板（1280×800）— 耳机主页（中文） | 平板（1280×800）— Auto-EQ Studio |
| --- | --- |
| ![PodsPaw dashboard tablet zh](docs/media/dashboard-tablet-zh.png) | ![PodsPaw Auto-EQ studio tablet](docs/media/autoeq-tablet-dark.png) |

---

## 核心亮点与架构

PodsPaw 使用 Jetpack Compose（`minSdk = 31` / Android 12，`compileSdk / targetSdk = 36`）以 **Yoin / PiliPaw Material 3 Expressive** 设计语言从零重构 **LibrePods**，新增内置 **Auto-EQ Studio**，并将原本繁杂的通知重构为克制、优雅的双通道模型。

1. **Yoin / PiliPaw Expressive 界面（`ui/`、`feature/`）**
   - 双种子 `ExpressiveColorSchemeFactory`（`SPEC_2025`）、纯弹簧 `YoinMotion`、`ContinuousRoundedCornerShape`、`SeamTide`（可选 `潮线` / `网点` / `曲奇`）、`PredictiveBackHandler` 边缘侧滑返回、弹性 `ModalBottomSheet`、`RichHaptics`、**Google Sans Flex** 字体与 `YoinSymbols`。
   - 扁平色调色块，零 `HorizontalDivider`、零 `material-icons`、功能页零 `AlertDialog`，完整**中英双语**字符串对齐（`values/strings.xml` + `values-zh-rCN/strings.xml`）。
   - 自适应 3 标签外壳（`耳机` / `自动 EQ` / `设置`）：手机使用形变悬浮胶囊底栏，横屏中等窗口与展开平板使用常驻侧栏（≥ 840dp 双栏布局）。
   - **AirPods 主舞台**（`AirPodsArtwork.kt`）：随主题协调的矢量耳机插画、连接协议标签（`AACP` / `ATT` / `BLE 1%`）、非对称电量便当卡片及随聆听模式变形的 `MaterialShapes` 光晕。
   - Material You 桌面小组件（`BatteryWidget`、`NoiseControlWidget`）与半透明快捷面板 `QuickSettingsSheetActivity`。

2. **内置 Auto-EQ 工坊（`audio/eq/`、`audio/engine/`）**
   - 纯 Kotlin **RBJ 双二阶滤波器**评估（`Peaking`、`LowShelf`、`HighShelf`），自动投影到 **127 段对数频段**（20 Hz – 24 kHz），采用精确几何上沿截止频率（`sqrt(c[i]*c[i+1])`，对齐 AOSP `DynamicsProcessing.EqBand` 契约），支持无爆音增益斜坡过渡与安全前级衰减（峰值 `<= -0.5 dB`）。
   - 基于 [jaakkopasanen/AutoEq](https://github.com/jaakkopasanen/AutoEq)（MIT）公开 **B&K 5128 CSV 实测数据**（`rtings` / `HypetheSonics`）拟合的 10 段 PEQ 预设（20 Hz–7 kHz RMS 误差）：
     - **AirPods Pro 2（USB-C / Lightning）**：`JM-1 (5128 Tilt)`（**0.53 dB**）、`JM-1 Neutral`（**0.55 dB**）、`Harman IE 2019v2`（**0.40 dB**）、`Warm Vocal`。
     - **AirPods Pro 3**：暂未有公开 5128 CSV，预设已明确标注为文献估算值（`JM-1 (5128 Tilt)`、`JM-1 Neutral`、`Harman IE 2019v2`、`Smooth Treble`）。
     - **AirPods Pro 1**（**0.48 dB**）、**AirPods 4 (ANC)**（**1.20 dB**）与 **AirPods Max**（**0.77 dB**）。
   - 4 层交互式 `FrCurveCanvas`（**原始 5128**、**目标**、**补偿**、**结果**），支持拖拽 PEQ 节点、**个人 JM-1 倾斜卡片**（低音架 ±6 dB、频谱倾斜 ±1.2 dB/oct、8 kHz 以上高频保护）、持久化 `EqProfileStore`、`ActiveMediaSessionTracker`（通话自动让出）、**A/B 对比**、**0%–150% 补偿强度**及 **Equalizer APO `.txt`** 导入导出。
   - 基于 Android `DynamicsProcessing` 的 127 段 PostEQ + `-0.5 dB` 安全限幅器（带 `Equalizer` 回退），并支持耳机内置 **硬件三段 EQ**（低 / 中 / 高）。

3. **极简双通道通知（`notification/`）**
   - `podspaw_live_status`（`IMPORTANCE_LOW`，静默、无角标）：**仅在连接时显示**（或用户主动开启静默待机），展示设备名、聆听模式、`L / R / Case` 电量汇总、当前 Auto-EQ 标签与最多 2 个快捷按钮（`模式`、`EQ`）。
   - `podspaw_battery_alert`（`IMPORTANCE_DEFAULT`，可开关）：单次放电周期内低电量**最多提醒一次**（带回差重置）。
   - 零 socket 失败弹窗轰炸：连接失败采用静默指数退避重试，并写入 **设置 → 诊断**（支持一键复制）。

4. **LibrePods 功能对齐（`protocol/`、`service/`、`xposed/`、`feature/`）**
   - **Classic BR/EDR L2CAP**（`ClassicL2capSocketFactory`，PSM `0x1001` AACP 与 `0x001F` ATT）、流式分帧 `AacpStreamFramer`、精确 100/104 字节小端浮点 **`AttEngine` / `AttStructs`**、AES-128 **`BleProximityScanner` / `BluetoothCryptography`**、**`HeadGestureEngine`**（3D 俯仰/偏航/滚转 + 点头/摇头手势）、**`EarDetectionMediaController`**、**`RootlessCompatibility`** 及可选 Xposed 元数据（`META-INF/xposed/*` + `PodsXposedModule`）。
   - 原生 C++ `libbluetooth_socket.so` 与 `libl2c_fcr_hook.so`（`arm64-v8a` / `armeabi-v7a`，JNI 已迁移至 `com.podspaw.protocol.NativeBridge`）、快捷设置降噪磁贴、控制与手势（实时头部姿态准星、按压循环模式、麦克风、重命名）、听力与通透调节（8 段左右耳听力图曲线）及诊断日志分享页。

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

开发者与 AI 代理集群请遵循 [`AGENTS.md`](AGENTS.md) 与 [`CONTRIBUTING.md`](CONTRIBUTING.md) 中的 Git 原子化提交、并发文件所有权及串行验证规范（克隆后请执行 `./scripts/install-hooks.sh` 启用仓库 Git Hooks，并使用 `./scripts/verify.sh` 进行校验）。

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
| [`app/src/test/java/com/podspaw/`](app/src/test/java/com/podspaw/) | 测试 | 43 项单元测试与设计守卫 |
| [`third_party/yoin-symbols/`](third_party/yoin-symbols/) | 图标 | Yoin Symbols 源码构建引入（MIT） |
| [`docs/`](docs/design.md) | 文档 | 仅英文设计文档（`design.md`）、`AGENT_BRIEF.md` 与预览图（`docs/media/`） |

仅 `README.md` / `README.zh-CN.md` 提供中英双语；`docs/` 下其余文档均仅提供英文版本。

---

## 验证状态

| 检查项 | 结果 |
| --- | --- |
| JVM 单元测试与设计守卫 | **43 通过，0 失败**（`AacpFramerAndPacketsTest`、`AirPodsProtocolTest`、`AttStructsTest`、`AutoEqControllerTest`、`BiquadAndAutoEqTest`、`BleProximityAndHeadTest`、`EqProfileStoreAndTiltTest`、`NotificationStateMachineTest`、`PawGuardrailTest`、`PodsRepositoryWiringTest`） |
| Android Lint（`minSdk = 31`） | **0 错误**（无 `NewApi` 错误） |
| Debug / Release 构建 | 均成功生成，含原生 `arm64-v8a` / `armeabi-v7a` 动态库（Release APK 约 6.2 MB，已开启 R8 与资源收缩） |
| 视觉界面检查 | 自适应图标预览表 + 7 张 Compose Preview 渲染图已人工复核并完成多轮打磨 |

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
- [jaakkopasanen/AutoEq](https://github.com/jaakkopasanen/AutoEq)（MIT）— 公开 B&K 5128 频响实测 CSV 与目标曲线
