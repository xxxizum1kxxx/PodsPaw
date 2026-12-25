English | [简体中文](README.zh-CN.md)

# PodsPaw: AirPods Manager for Android (Yoin Expressive + Auto-EQ)

> [!IMPORTANT]
> **AI-generated content.** Almost all of the code, DSP math, icon geometry, tests, and documentation in this repository were produced by AI coding agents under the direction of the repository owner.
> - Core logic, RBJ biquad DSP math, notification state machine, AACP packet encoding/decoding, and Yoin design guardrails are verified by **22/22 passing JVM unit tests**, **0 Android Lint errors** (`minSdk = 31`), full **Debug & R8 Release APK builds** (including native `arm64-v8a` / `armeabi-v7a` C++ libraries), and **headless Compose Preview renders**.
> - **Not yet tested on a physical Android device or AirPods.** Treat live Bluetooth L2CAP/AACP handshakes, `DynamicsProcessing` OEM HAL routing, runtime permissions, and optional root/Xposed hooks as pending hardware verification.

> [!NOTE]
> **License & attribution.** PodsPaw is licensed under **GPL-3.0** ([LICENSE](LICENSE)) matching its upstream protocol reference [LibrePods](https://github.com/librepods-org/librepods). Design language and UI kit components are adapted from [Yoin](https://github.com/p2o51/Yoin), [PiliPaw](https://github.com/p2o51/PiliPaw), and [yoin-symbols](https://github.com/p2o51/yoin-symbols) (MIT). See [NOTICE](NOTICE) for full attributions.
> - Independent open-source project, not affiliated with or endorsed by Apple Inc. AirPods is a trademark of Apple Inc.

---

## Visual Preview

### Adaptive Launcher Icon (Circle, Rounded Square, Monochrome)

![PodsPaw adaptive launcher icon preview sheet](docs/media/icon-sheet.png)

### Compose Preview Renders

| Phone — Light | Phone — Dark | Tablet (1280×800) — Auto-EQ Studio |
| --- | --- | --- |
| ![PodsPaw dashboard light](docs/media/dashboard-light.png) | ![PodsPaw dashboard dark](docs/media/dashboard-dark.png) | ![PodsPaw Auto-EQ studio tablet](docs/media/autoeq-tablet-dark.png) |

---

## Highlights & Architecture

PodsPaw reimagines **LibrePods** from the ground up in Jetpack Compose (`minSdk = 31` / Android 12, `compileSdk / targetSdk = 36`) using the **Yoin / PiliPaw Material 3 Expressive** design language, adding an integrated **Auto-EQ Studio** and replacing noisy background notifications with a quiet two-channel model.

1. **Yoin / PiliPaw Expressive UI (`ui/`, `feature/`)**
   - Dual-seed `ExpressiveColorSchemeFactory` (`SPEC_2025`), spring-only `YoinMotion`, `ContinuousRoundedCornerShape`, `SeamTide`, `RichHaptics`, **Google Sans Flex** typography, and `YoinSymbols`.
   - Flat tonal color blocks with zero `HorizontalDivider`, zero `material-icons`, and full **English / Simplified Chinese** string parity (`values/strings.xml` + `values-zh-rCN/strings.xml`).
   - Adaptive 3-tab shell (`Pods` / `Auto-EQ` / `Settings`): floating pill bar on Compact phones and persistent `SideRail` on Medium-landscape / Expanded tablets, with two-pane layouts at ≥ 840dp.
   - Custom **AirPods Hero Stage** (`AirPodsArtwork.kt`) with theme-harmonized vector hardware silhouettes and a morphing `MaterialShapes` aura tied to listening mode (`Off`, `Clear`, `Adaptive`, `ANC`).

2. **Built-in Auto-EQ Studio (`audio/eq/`, `audio/engine/`)**
   - Pure-Kotlin **RBJ Audio EQ Cookbook** biquad evaluator (`Peaking`, `LowShelf`, `HighShelf`) projected onto **31 ISO 1/3-octave bands** (20 Hz – 20 kHz) with automatic safe preamp headroom (`<= -0.5 dB`).
   - Built-in **B&K 5128 / AutoEQ** presets covering:
     - **AirPods Pro 2 (USB-C / Lightning)**: `JM-1 (5128 Tilt)`, `JM-1 Neutral`, `Harman IE 2019v2`, `Warm Vocal`.
     - **AirPods Pro 3**: `JM-1 (5128 Tilt)` (taming the V-shaped bass bloom and 8 kHz peak), `JM-1 Neutral`, `Harman IE 2019v2`, `Smooth Treble`.
     - **AirPods Pro 1**, **AirPods 4 (ANC)**, and **AirPods Max**.
   - Android `DynamicsProcessing` 31-band PostEQ + `-0.5 dB` safety limiter (with `Equalizer` fallback), supporting **Global** (`sessionId = 0`) and **Per-session** modes, auto-matching on connect, auto-bypass on disconnect/speaker route, **A/B bypass**, **0%–150% intensity morph slider**, and **Equalizer APO `.txt`** import/export.
   - Direct access to AirPods' built-in **Hardware 3-band EQ** (`Low` / `Mid` / `High`).

3. **Clean 2-Channel Notifications (`notification/`)**
   - `podspaw_live_status` (`IMPORTANCE_LOW`, silent, no badge): shown **only while connected** (or optional silent standby monitor). Displays device name, listening mode, `L / R / Case` battery summary, active Auto-EQ tag, and up to 2 concise inline actions (`Mode`, `EQ`).
   - `podspaw_battery_alert` (`IMPORTANCE_DEFAULT`, toggleable): fires **at most once per discharge cycle** with hysteresis reset.
   - Zero socket-failure notification spam — retries silently with exponential backoff and logs to **Settings → Diagnostics** (copyable).

4. **LibrePods Feature Parity (`protocol/`, `service/`, `feature/`)**
   - API 31-safe L2CAP/AACP client, native C++ `libbluetooth_socket.so` & `libl2c_fcr_hook.so` (`arm64-v8a` / `armeabi-v7a`, JNI bound to `com.podspaw.protocol.NativeBridge`), Quick Settings ANC tile, Controls & Gestures (press & hold, press speed, mic side, head gestures/tracking, volume swipe, sleep pause, rename), Hearing & Transparency (amplification, balance, tone, ambient reduction, conversation boost, hearing aid, loud sound reduction), and Diagnostics/Crash viewer.

---

## Quick Start & Build from Source

Requires JDK 17–25 (tested with OpenJDK 25), Android SDK 36, Build-Tools `36.0.0`, NDK `29.0.14206865`, and CMake `3.22.1`.

```bash
git clone https://github.com/xxxizum1kxxx/PodsPaw.git
cd PodsPaw

# Unit tests & Yoin/Paw guardrails
./gradlew :app:testDebugUnitTest --max-workers=4

# Android Lint (API 31 NewApi safety)
./gradlew :app:lintDebug --max-workers=4

# Build Debug & R8-minified Release APKs
./gradlew :app:assembleDebug :app:assembleRelease --max-workers=4
```

Outputs are written to `app/build/outputs/apk/debug/` and `app/build/outputs/apk/release/`.

---

## Repository Layout

| Path | Track | Contents |
| --- | --- | --- |
| [`app/src/main/java/com/podspaw/ui/`](app/src/main/java/com/podspaw/ui/) | UI Kit | Yoin/PiliPaw theme, `YoinMotion`, `SeamTide`, `MainShell`, `AirPodsArtwork` |
| [`app/src/main/java/com/podspaw/feature/`](app/src/main/java/com/podspaw/feature/) | Features | `dashboard`, `eq` (+ `FrCurveCanvas`), `controls`, `hearing`, `settings`, `onboarding` |
| [`app/src/main/java/com/podspaw/audio/`](app/src/main/java/com/podspaw/audio/) | Auto-EQ | RBJ `BiquadFilter`, `GraphicEqProjector`, `AutoEqParser`, `BuiltInEqCatalog`, `DynamicsEqEngine`, `AutoEqController` |
| [`app/src/main/java/com/podspaw/notification/`](app/src/main/java/com/podspaw/notification/) | Notifications | Pure-Kotlin `NotificationStateMachine` & 2-channel `PodsNotificationManager` |
| [`app/src/main/java/com/podspaw/protocol/`](app/src/main/java/com/podspaw/protocol/) | Protocol | `AirPodsModels`, `Packets`, `BluetoothAacpClient`, `NativeBridge` |
| [`app/src/main/java/com/podspaw/service/`](app/src/main/java/com/podspaw/service/) | Services | `PodsService`, `PodsQuickSettingsService`, `BootReceiver` |
| [`app/src/main/cpp/`](app/src/main/cpp/) | Native JNI | `bluetooth_socket.cpp`, `l2c_fcr_hook.cpp`, `xz/` decoder |
| [`app/src/test/java/com/podspaw/`](app/src/test/java/com/podspaw/) | Tests | 22 unit & design guardrail tests |
| [`third_party/yoin-symbols/`](third_party/yoin-symbols/) | Icons | Composite-build source checkout of Yoin Symbols (MIT) |
| [`docs/`](docs/design.md) | Docs | English-only design specification (`design.md`), `AGENT_BRIEF.md`, and preview media (`docs/media/`) |

Only `README.md` / `README.zh-CN.md` are bilingual; all other documentation under `docs/` is English-only.

---

## Verification Status

| Check | Result |
| --- | --- |
| JVM unit & guardrail tests | **22 passed, 0 failed** (`BiquadAndAutoEqTest`, `AutoEqControllerTest`, `NotificationStateMachineTest`, `AirPodsProtocolTest`, `PawGuardrailTest`) |
| Android Lint (`minSdk = 31`) | **0 errors**, 99 warnings (zero `NewApi` errors) |
| Debug / Release builds | Both succeed cleanly with native `arm64-v8a` & `armeabi-v7a` libs (Release APK ~6.0 MB with R8 + resource shrinking) |
| Visual UI inspection | Adaptive icon sheet + 3 Compose Preview renders inspected and iterated |

### Pending Hardware Verification (ADB Device Needed)
- Live Bluetooth L2CAP/AACP handshake, battery/ear-detection packets, and ANC switching on real AirPods Pro 2 / Pro 3.
- Live `DynamicsProcessing` audio routing & OEM HAL compatibility (global vs. per-session mode, speaker auto-bypass).
- Notification shade rendering & inline `Mode` / `EQ` actions, Quick Settings tile, and Android 12–16 runtime permissions.
- Optional Xposed/root L2CAP hook path on non-ColorOS/Pixel ROMs.

## Related Work & Credits

- [librepods-org/librepods](https://github.com/librepods-org/librepods) (GPL-3.0) — AirPods Bluetooth protocol & native L2CAP hook
- [p2o51/Yoin](https://github.com/p2o51/Yoin) — Design language & motion/color/typography philosophy
- [p2o51/PiliPaw](https://github.com/p2o51/PiliPaw) — Material 3 Expressive Paw UI kit & Google Sans Flex
- [p2o51/yoin-symbols](https://github.com/p2o51/yoin-symbols) (MIT) — Unified Compose icon set
