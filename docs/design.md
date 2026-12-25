# PodsPaw — Design Document

> **"Familiar in spirit, distinct in form"** — PodsPaw brings the expressive, airy spirit of **Yoin** and **PiliPaw** to AirPods management on Android (`minSdk 31`), reimagining **LibrePods** from the ground up with Jetpack Compose, Material 3 Expressive, a built-in **Auto-EQ Studio** (JM-1 / Harman / custom PEQ), and a quiet, single-channel notification model.

## 1. Design Inheritance vs. PodsPaw Identity

| Dimension | Inherited from Yoin / PiliPaw | Uniquely PodsPaw |
|---|---|---|
| **Color** | Dual-seed `ExpressiveColorSchemeFactory` (`SPEC_2025 SchemeExpressive`), spring-animated scheme washes, M3 tokens only, zero hard-coded colors except scrims. | Living aura palette shifts subtly with Noise Control mode (calm slate-blue for **ANC**, sunlit clear tint for **Transparency**, responsive organic blend for **Adaptive**, quiet neutral for **Off**). |
| **Typography** | **Google Sans Flex** (`400/500/600/700` + variable) via `MaterialTheme.typography.*`, zero bare `TextStyle()`, zero manual `letterSpacing`. | Tabular numeric styling for live battery percentages, dB gains, Q-factors, and frequency labels. |
| **Shape & Surfaces** | Flat tonal color blocks (`surfaceContainer*`), continuous rounded corners (`ContinuousRoundedCornerShape`), zero `HorizontalDivider`, zero strokes/shadows/blur soup. | Asymmetric bento cards with generous spacing (8dp / 2dp inside groups, 24dp between groups with crisp section titles). |
| **Motion** | Spring-only `YoinMotion` (`MaterialTheme.motionScheme`), zero raw `tween()` outside platform page transitions, every position/size/state change animates. | Morphing `MaterialShapes` aura behind the AirPods Hero Stage; spring-interpolated 31-band logarithmic Frequency Response curve on the Auto-EQ canvas. |
| **Icons** | `YoinSymbols` (`third_party/yoin-symbols`) everywhere; zero `material-icons`. | Custom flat geometric **PodsPaw** adaptive launcher icon (twin buds + paw-pad acoustics) and theme-harmonized Canvas hardware illustrations for every AirPods generation. |
| **Top Bar & Chrome** | `SeamTide` top-bar seam dissolve, `FloatingNavBar` (Compact), `SideRail` (Medium landscape / Expanded), predictive back transitions. | Compact 3-tab shell: **Pods** / **Auto-EQ** / **Settings**. |
| **Notifications** | — | Single silent `podspaw_live_status` channel while connected + optional once-per-cycle `podspaw_battery_alert` channel. Zero `"Useless notification"` placeholders, zero socket-error spam. |

## 2. Core Surfaces & LibrePods Feature Parity

Every LibrePods feature has an intentional home inside PodsPaw:

### Tab 1: Pods (`feature/dashboard`)
- **Living AirPods Hero Stage**: Morphing `MaterialShapes` backdrop (`Cookie` / `Clover` / `SoftBurst` / `Pill`) + dynamic vector/Canvas hardware illustration for the detected model (AirPods Pro 2 USB-C/Lightning, AirPods Pro 3, AirPods Pro 1, AirPods 1–4, AirPods Max) + device name + live connection & wearing-state chips.
- **Noise Control Connected Group**: `Off` / `Transparency` / `Adaptive` / `ANC` with rich haptics and animated selection. Inline **Adaptive Strength** slider smoothly expands when `Adaptive` is active.
- **Staggered Battery Bento**: Left bud, Right bud, and Charging Case as distinct rounded tonal blocks with animated level bars, charging pulse, and in-ear indicator.
- **Auto-EQ Quick Card**: Live miniature FR correction curve, active target badge (e.g. `Pro 2 → JM-1`), one-tap A/B bypass toggle, and jump to Auto-EQ Studio.
- **Smart Audio Multi-Select Group**: `Conversational Awareness`, `Personalized Volume`, `Loud Sound Reduction`.
- **Feature Entry Blocks**:
  - **Controls & Gestures** (`feature/controls`): Press & Hold (Left/Right), Call Controls, Camera Control, Head Tracking & Head Gestures (with live 3D orientation indicator), Microphone Side, Accessibility (press speed, press-and-hold duration, single-bud ANC, swipe volume & speed), Rename AirPods.
  - **Hearing & Transparency** (`feature/hearing`): Transparency Customization (amplification, balance, tone, ambient noise reduction, conversation boost), Hearing Aid & Adjustments, Hearing Test / Audiogram update, Hearing Protection.
  - **Hardware Info & Connection**: Firmware, serial/model numbers, vendor/Xposed capability state, battery/ANC widgets & QS tile entry.

### Tab 2: Auto-EQ Studio (`feature/eq`)
- **Interactive Logarithmic FR Canvas**: 20 Hz–20 kHz, -15 dB to +15 dB, plotting the composite RBJ biquad compensation curve, preamp headroom line, and selectable/draggable PEQ nodes.
- **Smart Model Matching**: Auto-detects connected AirPods model (`AirPods Pro 2`, `AirPods Pro 3`, `AirPods Pro 1`, `AirPods 4 ANC`, `AirPods Max`) and applies the selected target curve automatically when audio routes to AirPods (auto-bypasses on disconnect or phone speaker route).
- **Target Curves**: Built-in B&K 5128 / AutoEQ-grounded presets including **JM-1 (5128 Tilt)**, **JM-1 Neutral**, **Harman IE 2019v2**, **Reference Flat**, **Warm Vocal**, **Smooth Treble**.
- **Intensity Morph Slider (0%–150%)**: Scale how strongly the compensation pulls your AirPods toward the target curve while maintaining safe automatic preamp headroom.
- **Parametric Band Editor**: Add, edit, delete, toggle `Peaking` / `LowShelf` / `HighShelf` filters; import/export standard Equalizer APO / Squiglink / AutoEQ `.txt` presets.
- **Engine Modes**: Global Mix (`sessionId = 0`) and Per-Session (`ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION`), Poweramp Equalizer style, with Android `DynamicsProcessing` 31-band PostEQ + `-0.5 dB` safety limiter (and graceful `Equalizer` fallback).
- **Hardware 3-Band EQ (`CustomEq`)**: Direct access to AirPods' built-in Low / Mid / High hardware EQ packet.

### Tab 3: Settings (`feature/settings`)
- **Appearance**: Theme mode (System / Light / Dark), Color style (Expressive dual-seed / System dynamic / Custom seed + accent), Side Rail side on tablets.
- **Notifications**: Live status card toggle, compact inline actions toggle (ANC cycle / Auto-EQ toggle), Low-battery alert toggle (< 15%, once per discharge cycle), Optional silent standby monitor toggle.
- **Connection & Root/Xposed**: Bluetooth L2CAP/AACP status, Rootless/ColorOS/Pixel compatibility badge, Xposed/Vector status, Troubleshooting guide.
- **Diagnostics & Logs**: Viewable/copyable diagnostic snapshot and crash log (Pawify rule A4).
- **About & Version**: Version name, build code, Git commit hash (Pawify rule A3), Open Source Licenses & Attributions (LibrePods GPL-3.0, Yoin, PiliPaw, yoin-symbols).
- **Onboarding (`feature/onboarding`)**: Smooth first-run flow for Bluetooth/Notification permissions on Android 12+, device compatibility check, and privacy note.

## 3. Adaptive Layout Breakpoints

Priority order:
1. **Height < 480dp** (landscape phone): keep bottom `FloatingNavBar`, compact spacing.
2. **Compact (< 600dp)**: single-column scrolling bento + `FloatingNavBar`.
3. **Medium (600–840dp)**: `SideRail` in landscape; generous centered reading width (`max = 840dp`) in portrait.
4. **Expanded (≥ 840dp)**: persistent `SideRail` + two-pane layouts on Dashboard (Hero/ANC/Battery left, Auto-EQ/Smart Audio/Entries right), Auto-EQ (FR Canvas/Targets left, Band Editor/Import right), and Settings (Category list left, Detail pane right).

## 4. Notification Architecture (Elegance Over Noise)

LibrePods creates 3 channels including a persistent `"Useless notification, disable it by clicking on it."` foreground notice and previously risked heads-up socket-error spam.

PodsPaw uses **2 clean channels**:
1. `podspaw_live_status` (`IMPORTANCE_LOW`, silent, no badge, no vibration):
   - Active **only** while AirPods are connected (or if the user explicitly opts into silent standby monitoring).
   - Title: `<Device Name>` · `<Noise Control Mode>` (displayed as separate clean fields in notification text/subtext, never cluttered).
   - Body: `L 92%  R 89%  Case 64%` + active Auto-EQ tag (e.g. `JM-1`).
   - Max 2 concise inline action buttons: cycle ANC mode, toggle Auto-EQ.
2. `podspaw_battery_alert` (`IMPORTANCE_DEFAULT`, user-toggleable):
   - Fires **at most once per discharge cycle** when either bud drops below 15% (resets only after rising above 20% or charging).

Connection retries happen silently with exponential backoff and log directly to **Settings → Diagnostics**.

## 5. Brand Icon Concept

**PodsPaw**'s adaptive icon fuses a soft, friendly paw-pad silhouette with the minimalist silhouette of twin AirPods:
- Three gentle rounded acoustic-wave toe pads arranged above a soft organic palm pad whose inner negative space echoes the curve of an AirPods stem/charging case silhouette.
- Flat, expressive dual-tone geometry on a calm periwinkle-indigo/sky canvas (`ic_launcher_background`), crisp white/pearl foreground (`ic_launcher_foreground`), and a clean single-layer monochrome silhouette (`ic_launcher_monochrome`) for Android 13+ Material You themed icons.
- Zero drop shadows, zero glossy skeuomorphism, legible from 48dp launcher grids to 108dp splash screens.

## 6. Copywriting Rules

- Labels, not narration: concise UI labels, no instructional filler ("Tap here to..."), no persistent hints.
- Never join metadata with `·`, `•`, `—`, or `|`: use separate `Text` elements with spacing, weight, and tonal color hierarchy.
- Full bilingual parity between `res/values/strings.xml` (English) and `res/values-zh-rCN/strings.xml` (Simplified Chinese).
