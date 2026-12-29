[English](README.md) | 简体中文

# PodsPaw：遵循 Yoin 设计语言的 Android AirPods 管理器（内置 Auto-EQ）

> [!IMPORTANT]
> **AI 生成内容说明。** 本仓库绝大部分代码、DSP 数学实现、图标矢量路径、测试与文档由 AI 编码代理在仓库所有者指导下完成。
> - [验证结果](#验证状态)涵盖单元测试、Android 静态检查、界面预览以及两种安装包构建。
> - [蓝牙审查报告](docs/bluetooth.md)区分了早期 Pixel 10 Pro 与 AirPods Pro 3 的实测记录，以及新版应用与虚拟耳机的测试。新版仍需连接真实 AirPods 复测。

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
   - **呼吸感模式主舞台**：随聆听模式变形的 `MaterialShapes` 光晕、极简无边框电量列与清晰的导航层级。
   - Material You 桌面小组件（`BatteryWidget`、`NoiseControlWidget`）与半透明快捷面板 `QuickSettingsSheetActivity`。

2. **内置 Auto-EQ 工坊（`audio/eq/`、`audio/engine/`）**
   - **三类不确定性感知心理声学正则化 EQ**（`AcousticCouplingClass` + `PsychoacousticEqSolver`）：摒弃将全系列 AirPods 统一拟合到封闭入耳目标的静态反演，改用按物理声学耦合分三类建模，结合 [jaakkopasanen/AutoEq](https://github.com/jaakkopasanen/AutoEq)（MIT）公开 B&K 5128 原始实测数据、Glasberg & Moore ERB 听觉平滑（`4 kHz` 以上随耦合不确定性展宽）、ITU-R BS.1770-5 K 加权响度锚定与非对称正增益正则化，覆盖 **6 个型号键（24 组内置预设）**：
     - **封闭入耳类（`AirPods Pro 1 / 2 / 3`）**：采用 B&K 5128 JM-1（`-0.8 dB/oct`）、5128 扩散场与 Olive 5128 入耳偏好目标，并叠加 ERB 耳道方差收敛（`AirPods Pro 3` 已明确标注为基于文献的 5128 估算基线，待公开 CSV 补齐）。
     - **半开放耳甲腔类（`AirPods 4 ANC` 与无降噪开放式 `AirPods 1–4`）**：独立开放耳甲腔参考目标（约 `+4.8 dB` 自然开放耳道增益）、`< 65 Hz` 冲程保护（超低频正增益上限 `0 dB`）与宽 Q 上低频浑浊清理（`170–320 Hz`）。
     - **包耳头戴类（`AirPods Max`）**：采用 Olive & Clark（AES 2025）B&K 5128 头戴偏好目标，具备 `5.6 kHz` 耳廓相位抵消凹陷免疫（抑制非最小相位窄谷提升）与宽带中频人声恢复。
   - 纯 Kotlin **RBJ 双二阶滤波器**评估（`Peaking`、`LowShelf`、`HighShelf`），自动投影到 **127 段对数频段**（20 Hz – 24 kHz，精确几何上沿截止频率 `sqrt(c[i]*c[i+1])`，对齐 AOSP `DynamicsProcessing.EqBand` 契约），支持无爆音增益斜坡过渡、**IEC 60268-1 智能前级余量**（`300 Hz` 以下保留 100% 满额余量，高频由 `DynamicsProcessing` `-0.5 dBFS` 前瞻限幅器兜底；旧版 5 段 `Equalizer` 回退与 Equalizer APO `.txt` 导出仍严格使用峰值余量），以及 **ITU-R BS.1770-5 等响（0.0 LU）A/B 旁通**，实现零音量跳变且不扰动蓝牙绝对音量与 Apple H2 等响 EQ（LDEQ）的直通对比。
   - 4 层交互式 `FrCurveCanvas`（**原始 5128**、**目标**、**补偿**、**结果**），支持拖拽 PEQ 节点、**三轴正交宏观调音**（**低音** ±6 dB、**人声耳道增益** 2.8 kHz ±3 dB、**频谱倾斜 / 暖度** ±1.2 dB/oct）与柔膝**高频驻波保护**（6.5 kHz 以上）、`0%–150%` 补偿强度（`100%` 即正则化科学最优解）、持久化 `EqProfileStore`、`ActiveMediaSessionTracker`（通话自动让出）、**Equalizer APO `.txt`** 导入导出及耳机内置**硬件三段 EQ**（低 / 中 / 高）。

3. **极简双通道通知（`notification/`）**
   - `podspaw_live_status`（`IMPORTANCE_LOW`，静默、无角标）：**仅在连接时显示**（或用户主动开启静默待机），展示设备名、聆听模式、`L / R / Case` 电量汇总、当前 Auto-EQ 标签与最多 2 个快捷按钮（`模式`、`EQ`）。
   - `podspaw_battery_alert`（`IMPORTANCE_DEFAULT`，可开关）：单次放电周期内低电量**最多提醒一次**（带回差重置）。

4. **免 Root 蓝牙连接与控制（`protocol/`、`service/`、`feature/`）**
   - 双耳留盒开盖时，应用先读数据。Android 可能先连音频。应用主动请求音频要等到有可靠的出盒或佩戴依据。位置不明确时，只有主动点击连接按钮才会请求音频。
   - **数据已连接**表示应用收到了最近的电量读数或耳机的直接回复。实际声音从哪里播放由 Android 决定。读取超时后，应用会限制重试次数。可在**设置 → 诊断**查看记录。
   - 充电盒电量变淡表示上一次读数，从采样起满 5 分钟显示短横线。带 ≈ 的电量是估算值。
   - 单耳降噪关闭时，单耳佩戴默认显示通透。耳机明确回报关闭模式时会同步显示，降噪与自适应仍受限。戴上另一只耳机即可切换模式，也可以点提示里的「前往设置」定位到单耳降噪。两只都没有佩戴时，首页仅保留模式显示。
   - 重新配对后，如后台唤醒关联丢失，请在**播放与连接**中重新关联。单耳合盖续播和对话时额外降低手机音量均默认关闭。
   - **Classic BR/EDR L2CAP**（`ClassicL2capSocketFactory`，PSM `0x1001` AACP）、流式分帧 `AacpStreamFramer`、AES-128 **`BleProximityScanner` / `BluetoothCryptography`**、**`HeadGestureEngine`**（3D 俯仰/偏航/滚转 + 点头/摇头手势）、**`EarDetectionMediaController`** 与 **`RootlessCompatibility`**。
   - **零 Xposed / 零 Root 依赖**：主动剔除了依赖 Apple VendorID 伪装或系统应用特权的功能（ATT 自定义通透、助听器与听力图、ATT 高音量降低、TiPi 多设备无缝切换及 `BLUETOOTH_PRIVILEGED`）。
   - 原生 C++ `libbluetooth_socket.so`（`arm64-v8a` / `armeabi-v7a`，仅用于进程内隐藏 API 豁免）、快捷设置降噪磁贴、控制与手势（实时头部姿态准星、按压循环模式、麦克风、AirPods Pro 3 听力保护 PPE、重命名）及诊断日志分享页。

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
| [`app/src/main/java/com/podspaw/feature/`](app/src/main/java/com/podspaw/feature/) | 功能页面 | `dashboard`、`eq`（含 `FrCurveCanvas`）、`controls`、`settings`、`onboarding`、`widgets` |
| [`app/src/main/java/com/podspaw/audio/`](app/src/main/java/com/podspaw/audio/) | Auto-EQ | `AcousticCouplingClass`、`PsychoacousticEqSolver`、RBJ `BiquadFilter`、`GraphicEqProjector`、`BuiltInEqCatalog`、`AutoEqParser`、`DynamicsEqEngine`、`AutoEqController` |
| [`app/src/main/java/com/podspaw/notification/`](app/src/main/java/com/podspaw/notification/) | 通知系统 | 纯 Kotlin `NotificationStateMachine` 与双通道 `PodsNotificationManager` |
| [`app/src/main/java/com/podspaw/protocol/`](app/src/main/java/com/podspaw/protocol/) | 协议层 | `AirPodsModels`、`Packets`、`AacpStreamFramer`、`BleProximityScanner`、`HeadGestureEngine`、`BluetoothAacpClient` |
| [`app/src/main/java/com/podspaw/service/`](app/src/main/java/com/podspaw/service/) | 系统服务 | `PodsService`、`PodsQuickSettingsService`、`BootReceiver` |
| [`app/src/main/cpp/`](app/src/main/cpp/) | 原生 JNI | `bluetooth_socket.cpp`（进程内隐藏 API 豁免） |
| [`app/src/test/java/com/podspaw/`](app/src/test/java/com/podspaw/) | 测试 | 单元测试、蓝牙日志回放、设计与依赖检查 |
| [`third_party/yoin-symbols/`](third_party/yoin-symbols/) | 图标 | Yoin Symbols 源码构建引入（MIT） |
| [`docs/`](docs/design.md) | 文档 | 仅英文设计文档（`design.md`）、`AGENT_BRIEF.md` 与预览图（`docs/media/`） |

仅 `README.md` / `README.zh-CN.md` 提供中英双语；`docs/` 下其余文档均仅提供英文版本。

---

## 验证状态

| 检查项 | 结果 |
| --- | --- |
| JVM 单元测试与设计检查 | **695 项通过，0 项失败，0 项跳过**，包括 [Pixel 日志回放](app/src/test/java/com/podspaw/PixelReplayTest.kt)、[充电盒时序](app/src/test/java/com/podspaw/CaseLatencyTest.kt)和[设计检查](app/src/test/java/com/podspaw/PawGuardrailTest.kt) |
| Android Lint（`minSdk = 31`） | **0 个错误**，其中 `NewApi` 错误为 0，另有 83 个警告 |
| 调试版与 R8 压缩版构建 | 均构建成功，包含 `arm64-v8a` 和 `armeabi-v7a` 版本的 `libbluetooth_socket.so`。两种构建均使用本地调试签名。 |
| 界面检查 | 已检查受影响的 Compose 预览图及部分模拟器界面。 |
| Android 12、16、17 模拟器 | [虚拟耳机蓝牙场景及测试结果](docs/bluetooth.md#virtual-bluetooth-checks) |

### 待真机验证项

- 按[真机复测清单](docs/bluetooth.md#next-device-run)优先验证 Pixel 10 Pro 与 AirPods Pro 3，逐项核实数据连接、电量精度、佩戴状态、音频输出与实际听感。
- `DynamicsProcessing` 实际音频路由与 OEM HAL 兼容性（全局 / 按会话模式、扬声器自动旁通）。
- 真机上的通知栏显示与快捷按钮（`模式` / `EQ`）、快捷设置磁贴及权限变化。

## 相关项目与致谢

- [librepods-org/librepods](https://github.com/librepods-org/librepods)（GPL-3.0）— AirPods 蓝牙 AACP/BLE 协议与隐藏 API 豁免辅助库
- [p2o51/Yoin](https://github.com/p2o51/Yoin) — 设计语言、动效与配色哲学
- [p2o51/PiliPaw](https://github.com/p2o51/PiliPaw) — Material 3 Expressive Paw UI 组件库与 Google Sans Flex
- [p2o51/yoin-symbols](https://github.com/p2o51/yoin-symbols)（MIT）— 统一 Compose 图标集
- [jaakkopasanen/AutoEq](https://github.com/jaakkopasanen/AutoEq)（MIT）— 公开 B&K 5128 原始频响实测 CSV 数据
- JM-1（ISO 11904-1 扩散场）、Olive & Clark（AES 2025 5128 偏好目标）、Glasberg & Moore ERB、ITU-R BS.1770-5 与 IEC 60268-1 — 心理声学正则化与响度框架（详见 [NOTICE](NOTICE)）
