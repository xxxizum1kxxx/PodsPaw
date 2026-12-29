English | [简体中文](README.zh-CN.md)

# PodsPaw: AirPods Manager for Android (Yoin Expressive + Auto-EQ)

> [!IMPORTANT]
> **AI-generated content.** Almost all of the code, DSP math, icon geometry, tests, and documentation in this repository were produced by AI coding agents under the direction of the repository owner.
> - The [verification table](#verification-status) covers JVM tests, Android Lint, Compose previews and both APK builds.
> - The [Bluetooth audit](docs/bluetooth.md) separates recorded Pixel 10 Pro and AirPods Pro 3 observations from tests of the updated app with a virtual accessory. This version still needs a live check with real AirPods.

> [!NOTE]
> **License & attribution.** PodsPaw is licensed under **GPL-3.0** ([LICENSE](LICENSE)) matching its upstream protocol reference [LibrePods](https://github.com/librepods-org/librepods). Design language and UI kit components are adapted from [Yoin](https://github.com/p2o51/Yoin), [PiliPaw](https://github.com/p2o51/PiliPaw), and [yoin-symbols](https://github.com/p2o51/yoin-symbols) (MIT). See [NOTICE](NOTICE) for full attributions.
> - Independent open-source project, not affiliated with or endorsed by Apple Inc. AirPods is a trademark of Apple Inc.

---

## Visual Preview

### Adaptive Launcher Icon (Circle, Rounded Square, Monochrome)

![PodsPaw adaptive launcher icon preview sheet](docs/media/icon-sheet.png)

### Compose Preview Renders

| Phone — Light | Phone — Dark | Controls — Dark | Hearing — Light | Settings (ZH) |
| --- | --- | --- | --- | --- |
| ![PodsPaw dashboard light](docs/media/dashboard-light.png) | ![PodsPaw dashboard dark](docs/media/dashboard-dark.png) | ![PodsPaw controls dark](docs/media/controls-dark.png) | ![PodsPaw hearing light](docs/media/hearing-light.png) | ![PodsPaw settings zh](docs/media/settings-zh.png) |

| Tablet (1280×800) — Dashboard (ZH) | Tablet (1280×800) — Auto-EQ Studio |
| --- | --- |
| ![PodsPaw dashboard tablet zh](docs/media/dashboard-tablet-zh.png) | ![PodsPaw Auto-EQ studio tablet](docs/media/autoeq-tablet-dark.png) |

---

## Highlights & Architecture

PodsPaw reimagines **LibrePods** from the ground up in Jetpack Compose (`minSdk = 31` / Android 12, `compileSdk / targetSdk = 36`) using the **Yoin / PiliPaw Material 3 Expressive** design language, adding an integrated **Auto-EQ Studio** and replacing noisy background notifications with a quiet two-channel model.

1. **Yoin / PiliPaw Expressive UI (`ui/`, `feature/`)**
   - Dual-seed `ExpressiveColorSchemeFactory` (`SPEC_2025`), spring-only `YoinMotion`, `ContinuousRoundedCornerShape`, `SeamTide` (`Tide` / `Dots` / `Cookie` selectable), `PredictiveBackHandler` edge-swipe reveal, animated `ModalBottomSheet`s, `RichHaptics`, **Google Sans Flex** typography, and `YoinSymbols`.
   - Flat tonal color blocks with zero `HorizontalDivider`, zero `material-icons`, zero `AlertDialog` in feature screens, and full **English / Simplified Chinese** string parity (`values/strings.xml` + `values-zh-rCN/strings.xml`).
   - Adaptive 3-tab shell (`Pods` / `Auto-EQ` / `Settings`): shape-morphing floating pill bar on Compact phones and persistent `SideRail` on Medium-landscape / Expanded tablets, with two-pane layouts at ≥ 840dp.
   - Custom **AirPods Hero Stage** with a morphing `MaterialShapes` aura tied to listening mode (`Off`, `Transparency`, `Adaptive`, `ANC`), calm cardless battery columns, and clean navigation.
   - Material You Home Screen Widgets (`BatteryWidget`, `NoiseControlWidget`) and translucent `QuickSettingsSheetActivity`.

2. **Built-in Auto-EQ Studio (`audio/eq/`, `audio/engine/`)**
   - **Three-Class Uncertainty-Aware Psychoacoustic Regularized EQ** (`AcousticCouplingClass` + `PsychoacousticEqSolver`): replaces naive sealed-IEM curve inversion with coupling-specific targets, Glasberg & Moore ERB smoothing (widened above `4 kHz`), ITU-R BS.1770-5 K-weighted loudness centering, and asymmetric bounded-boost regularization across **6 model keys (24 built-in presets)** grounded in public B&K 5128 raw measurements from [jaakkopasanen/AutoEq](https://github.com/jaakkopasanen/AutoEq) (MIT):
     - **In-Ear Occluded** (`AirPods Pro 1 / 2 / 3`): B&K 5128 JM-1 (`-0.8 dB/oct`), 5128 DF, and Olive 5128 IE targets with ERB canal-variance taper (`AirPods Pro 3` remains clearly marked as a literature-grounded 5128 estimate pending published CSVs).
     - **Semi-Open Concha** (`AirPods 4 ANC` and passive open-fit `AirPods 1–4`): Dedicated Open-Concha target (`~+4.8 dB` natural open ear-gain), `< 65 Hz` excursion guard (`0 dB` positive sub-bass cap), and wide-Q upper-bass mud unmasking (`170–320 Hz`).
     - **Over-Ear Circumaural** (`AirPods Max`): Olive & Clark (AES 2025) B&K 5128 Over-Ear targets with `5.6 kHz` pinna-notch immunity (suppressing non-minimum-phase dip boosts) and broad midrange presence restoration.
   - Pure-Kotlin **RBJ Audio EQ Cookbook** biquad evaluator (`Peaking`, `LowShelf`, `HighShelf`) projected onto **127 log-spaced bands** (20 Hz – 24 kHz) with exact geometric upper-edge cutoffs (`sqrt(c[i]*c[i+1])`, matching AOSP `DynamicsProcessing.EqBand` semantics), click-free gain ramping, **IEC 60268-1 Smart Headroom** (100% headroom below `300 Hz`, backed by `DynamicsProcessing`'s `-0.5 dBFS` lookahead limiter; strict peak headroom on legacy `Equalizer` fallback and Equalizer APO `.txt` export), and **ITU-R BS.1770-5 Equal-Loudness (0.0 LU) A/B Bypass** so toggling A/B stays level-matched without disturbing Bluetooth Absolute Volume or Apple H2 LDEQ.
   - 4-layer interactive `FrCurveCanvas` (**Raw 5128**, **Target**, **Delta**, **Result**) with direct drag-to-tune PEQ nodes, **3 orthogonal macro controls** (**Bass** ±6 dB, **Ear-Gain Presence** 2.8 kHz ±3 dB, **Spectral Tilt / Warmth** ±1.2 dB/oct) plus soft-knee **Resonance guard** (> 6.5 kHz), `0%–150%` intensity morph (`100%` = regularized optimum), persistent `EqProfileStore`, `ActiveMediaSessionTracker` with in-call yield, **Equalizer APO `.txt`** import/export, and direct access to AirPods' built-in **Hardware 3-band EQ** (`Low` / `Mid` / `High`).

3. **Clean 2-Channel Notifications (`notification/`)**
   - `podspaw_live_status` (`IMPORTANCE_LOW`, silent, no badge): shown **only while connected** (or optional silent standby monitor). Displays device name, listening mode, `L / R / Case` battery summary, active Auto-EQ tag, and up to 2 concise inline actions (`Mode`, `EQ`).
   - `podspaw_battery_alert` (`IMPORTANCE_DEFAULT`, toggleable): fires **at most once per discharge cycle** with hysteresis reset.

4. **Bluetooth and controls without root (`protocol/`, `service/`, `feature/`)**
   - Open the case with both buds inside to read available data. Android may connect audio first. PodsPaw waits for removal or reliable wear before requesting music automatically. When use is unclear, only a Connect button can request audio.
   - **Data connected** means recent readings or a direct reply are available. Android decides where music plays. A silent data read has a timeout and limited retries. See **Settings → Diagnostics** for the event history.
   - A faded case percentage is the last known value. It expires five minutes after the original sample. The ≈ symbol marks an estimate.
   - With single-ear noise cancellation off, a single worn bud normally shows Transparency. A fresh Off report from that earbud is also displayed. ANC and Adaptive remain unavailable. Put on the second bud or use the shortcut to the single-ear setting. When neither is worn, the previous mode is display-only.
   - In **Playback & connection**, link your AirPods again after re-pairing if needed. Resume with one earbud and additional phone-volume reduction during conversations are opt-in.
   - **Classic BR/EDR L2CAP** (`ClassicL2capSocketFactory`, PSM `0x1001` AACP), streaming `AacpStreamFramer`, AES-128 **`BleProximityScanner` / `BluetoothCryptography`**, **`HeadGestureEngine`** (3D pitch/yaw/roll + nod/shake detection), **`EarDetectionMediaController`**, and **`RootlessCompatibility`**.
   - Zero Xposed / root dependencies — features that require Apple VendorID spoofing or system-app privileges (ATT Custom Transparency, Hearing Aid/Audiogram, ATT Loud Sound Reduction, TiPi multi-device switching, `BLUETOOTH_PRIVILEGED`) are intentionally excluded.
   - Native C++ `libbluetooth_socket.so` (`arm64-v8a` / `armeabi-v7a`, in-process hidden-API exemption only), Quick Settings ANC tile, Controls & Gestures (live head-orientation reticle, listening-cycle mask, press & hold, mic side, AirPods Pro 3 PPE toggle, rename), and Diagnostics/Share viewer.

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

For contributors and AI coding agents, see [`AGENTS.md`](AGENTS.md) and [`CONTRIBUTING.md`](CONTRIBUTING.md) for the atomic Git commit standard, swarm workspace isolation rules, and serialized `./scripts/verify.sh` checks (run `./scripts/install-hooks.sh` once after cloning).

---

## Repository Layout

| Path | Track | Contents |
| --- | --- | --- |
| [`app/src/main/java/com/podspaw/ui/`](app/src/main/java/com/podspaw/ui/) | UI Kit | Yoin/PiliPaw theme, `YoinMotion`, `SeamTide`, `MainShell`, `AirPodsArtwork` |
| [`app/src/main/java/com/podspaw/feature/`](app/src/main/java/com/podspaw/feature/) | Features | `dashboard`, `eq` (+ `FrCurveCanvas`), `controls`, `settings`, `onboarding`, `widgets` |
| [`app/src/main/java/com/podspaw/audio/`](app/src/main/java/com/podspaw/audio/) | Auto-EQ | `AcousticCouplingClass`, `PsychoacousticEqSolver`, RBJ `BiquadFilter`, `GraphicEqProjector`, `BuiltInEqCatalog`, `AutoEqParser`, `DynamicsEqEngine`, `AutoEqController` |
| [`app/src/main/java/com/podspaw/notification/`](app/src/main/java/com/podspaw/notification/) | Notifications | Pure-Kotlin `NotificationStateMachine` & 2-channel `PodsNotificationManager` |
| [`app/src/main/java/com/podspaw/protocol/`](app/src/main/java/com/podspaw/protocol/) | Protocol | `AirPodsModels`, `Packets`, `AacpStreamFramer`, `BleProximityScanner`, `HeadGestureEngine`, `BluetoothAacpClient` |
| [`app/src/main/java/com/podspaw/service/`](app/src/main/java/com/podspaw/service/) | Services | `PodsService`, `PodsQuickSettingsService`, `BootReceiver` |
| [`app/src/main/cpp/`](app/src/main/cpp/) | Native JNI | `bluetooth_socket.cpp` (in-process hidden-API exemption) |
| [`app/src/test/java/com/podspaw/`](app/src/test/java/com/podspaw/) | Tests | Unit tests, Bluetooth replays, design and dependency guardrails |
| [`third_party/yoin-symbols/`](third_party/yoin-symbols/) | Icons | Composite-build source checkout of Yoin Symbols (MIT) |
| [`docs/`](docs/design.md) | Docs | English-only design specification (`design.md`), `AGENT_BRIEF.md`, and preview media (`docs/media/`) |

Only `README.md` / `README.zh-CN.md` are bilingual; all other documentation under `docs/` is English-only.

---

## Verification Status

| Check | Result |
| --- | --- |
| JVM unit & guardrail tests | **695 passed, 0 failed, 0 skipped** including [Pixel replays](app/src/test/java/com/podspaw/PixelReplayTest.kt), [case timing](app/src/test/java/com/podspaw/CaseLatencyTest.kt) and [design checks](app/src/test/java/com/podspaw/PawGuardrailTest.kt) |
| Android Lint (`minSdk = 31`) | **0 errors** (including `NewApi`), 83 warnings |
| Debug / R8 release builds | Both passed with `arm64-v8a` and `armeabi-v7a` versions of `libbluetooth_socket.so`. Both variants use the local debug signing key. |
| Visual UI inspection | Inspected the affected Compose preview images and selected emulator screens. |
| Android 12, 16 and 17 emulators | [Selected Bluetooth scenarios with a synthetic peer](docs/bluetooth.md#virtual-bluetooth-checks) |

### Pending hardware verification

- [Test the updated build with real AirPods](docs/bluetooth.md#next-device-run), starting with the Pixel 10 Pro and AirPods Pro 3. Verify data, battery accuracy, wearing, audio output and actual listening modes separately.
- Live `DynamicsProcessing` audio routing & OEM HAL compatibility (global vs. per-session mode, speaker auto-bypass).
- Notification rendering and inline `Mode` / `EQ` actions, the Quick Settings tile and runtime permission changes on physical devices.

## Related Work & Credits

- [librepods-org/librepods](https://github.com/librepods-org/librepods) (GPL-3.0) — AirPods Bluetooth AACP/BLE protocol & hidden-API helper
- [p2o51/Yoin](https://github.com/p2o51/Yoin) — Design language & motion/color/typography philosophy
- [p2o51/PiliPaw](https://github.com/p2o51/PiliPaw) — Material 3 Expressive Paw UI kit & Google Sans Flex
- [p2o51/yoin-symbols](https://github.com/p2o51/yoin-symbols) (MIT) — Unified Compose icon set
- [jaakkopasanen/AutoEq](https://github.com/jaakkopasanen/AutoEq) (MIT) — Public B&K 5128 raw frequency-response measurement CSVs
- JM-1 (ISO 11904-1 DF), Olive & Clark (AES 2025 5128 preference), Glasberg & Moore ERB, ITU-R BS.1770-5, and IEC 60268-1 — Psychoacoustic regularization & loudness frameworks (see [NOTICE](NOTICE))
