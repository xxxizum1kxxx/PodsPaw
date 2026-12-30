# PodsPaw — Design Document

> **"Calm in form, expressive in motion"** — PodsPaw brings the quiet, tactile clarity of **Yoin** and **PiliPaw** to AirPods management on Android (`minSdk 31`), pairing Jetpack Compose and Material 3 Expressive with a built-in **Auto-EQ** (3-class B&K 5128 psychoacoustic EQ & custom PEQ) and a silent, single-channel notification model.

## 1. Design Inheritance vs. PodsPaw Identity

| Dimension | Inherited from Yoin / PiliPaw | Uniquely PodsPaw |
|---|---|---|
| **Color** | Dual-seed `ExpressiveColorSchemeFactory` (`SPEC_2025 SchemeExpressive`), M3 tokens only, zero hard-coded colors except scrims and brand launcher canvas. | Mode-tinted page wash (`modeTintedBackdrop`) and breathing stage palette shift subtly across **Off**, **Transparency**, **Adaptive**, and **ANC** when Mode Aura Tint is enabled, without rebuilding the `ColorScheme`. |
| **Typography** | **Google Sans Flex** (`400/500/600/700` + variable) via `MaterialTheme.typography.*`, zero bare `TextStyle()`, zero manual `letterSpacing`. | Tabular numeric styling for live battery percentages, dB gains, Q-factors, head-tracking angles, and frequency labels. |
| **Shape & Surfaces** | Flat tonal blocks (`surfaceContainer*`), continuous rounded corners (`ContinuousRoundedCornerShape`), zero `HorizontalDivider`, zero strokes/shadows/blur soup. | Connected tonal rows inside groups (`24.dp` outer corners, `6.dp` inner corners, `2.dp` `GroupedRowGap`); generous vertical spacing (`20–24.dp`) between groups. |
| **Motion** | Spring-only `YoinMotion` (`MaterialTheme.motionScheme`), zero raw `tween()` outside platform page transitions. | Morphing `MaterialShapes` breathing stage on Home (`Circle` / `SoftBurst` / `Clover4Leaf` / `Cookie9Sided`) with underdamped spring transitions and slow rotation; deferred animated `State` reads inside `drawWithCache` / `graphicsLayer`. |
| **Icons** | `YoinSymbols` (`third_party/yoin-symbols`) everywhere; zero `material-icons`. | Custom round-pod paw adaptive launcher icon (`V1`, 38% crescent, Quiet Indigo `#1D2445`) and matching animated splash screen. |
| **Top Bar & Chrome** | `SeamTide` top-bar seam dissolve, `PodsFloatingNavBar` (Compact), `PodsSideRail` (Medium landscape / Expanded), predictive back transitions. | Plain 3-tab shell: **Pods** / **Auto-EQ** / **Settings**. |
| **Notifications** | — | Single silent `podspaw_live_status` channel while connected + optional once-per-cycle `podspaw_battery_alert` channel. Zero placeholder spam. |

## 2. Six Restraint Rules (All Pages)

1. **Icons only in chrome & icon buttons**: Navigation bar/rail items and explicit icon buttons (`Back`, `Add`, `Delete`, `Close`, band steppers, edit preset). Zero decorative icons on cards, rows, notices, or headers.
2. **No status dots, arrows, or emoji**: Except the single connection dot in the Home header, express state with quiet text or an M3 `Switch`. Zero trailing chevrons/arrows and zero decorative emoji.
3. **Calm section labels**: One line of small `primary`-colored text (`CalmSectionLabel`), never ALL-CAPS and never with manual `letterSpacing`.
4. **Connected tonal groups**: Rows inside a group use `groupedRowShape(index, count)` (`24.dp` outer, `6.dp` inner) separated by `GroupedRowGap` (`2.dp`). Groups are separated by generous vertical space.
5. **Standard controls only**: Single/multi choices use connected text-only `ToggleButton` groups; toggles use M3 `Switch`; numeric controls use `GroupedSliderRow`. No invented 2D pads, lenses, pillars, matrices, or arc knobs.
6. **One accent block per screen, zero engineering strings**: Keep telemetry (`AACP`, `BLE 1%`, firmware, serial numbers, ROM state) out of Home/Controls/Auto-EQ; place it in **Settings › Hardware info** (`ModalBottomSheet`) and **Advanced & diagnostics**.

## 3. Core Surfaces & Feature Parity

### Tab 1: Pods (`feature/dashboard`)
- **H1 Two-Line Header**: Small status line (single dot + `Connected` / `Connecting` / `Disconnected`) above the device name large title. Zero engineering pills, firmware badges, or battery summaries in the header.
- **S1 Breathing Mode Stage**: One large morphing shape floating directly on the mode-tinted page wash (no card frame), displaying the current listening mode name. Horizontal swipe steps listening modes. Disconnected state renders a quiet neutral circle with **Preview mode** and **Reconnect** actions.
  - **Off**: `Circle` (still)
  - **Transparency**: `SoftBurst` (8-lobe, slow spin)
  - **Adaptive**: `Clover4Leaf` (4-lobe, slow spin)
  - **ANC**: `Cookie9Sided` (9-lobe, slow spin)
- **Mode Control & Adaptive Strength**: One connected text-only `ToggleButton` group beneath the stage; inline **Adaptive strength** slider expands smoothly only when `Adaptive` is active (coalesced with `SliderWriteCoalescer`).
- **Quiet Battery Columns**: Three cardless, iconless columns for Left, Right, and Case (single column for AirPods Max): small label, tabular percentage, and thin progress bar.
- **Lower Sections**: Calm **Auto-EQ** quick row (profile name, mini curve, toggle), **Smart Audio** connected text-only toggle group (`Conversational Awareness`, `Personalized Volume`), and one full-width text-only entry block (**Controls & Gestures**) without icons or arrows.

### Sub-page: Controls & Gestures (`feature/controls`)
Organized as a calm 4-group hub with dedicated Level-2 sub-pages (pushed via the multi-level `SubDestination` navigation stack with parent-revealing predictive back):
- **Press & hold**: Left/Right stem actions (`Noise control` / `Assistant`) and listening-mode cycle mask.
- **Gestures & interaction**:
  - **Head tracking & gestures** (Level-2 `HeadTrackingScreen`): concentric live head-tracking dome reticle with tabular Pitch / Yaw / Roll readouts, calibration status, `Head tracking` switch (auto-stopped on exit), and `Head gestures` switch with nested `Head gesture sound cues` toggle.
  - **Press timing & touch** (Level-2 `StemTimingScreen`): `Press speed`, `Hold duration`, and model-gated `Volume swipe` with nested `Volume swipe speed`.
  - Model-gated `Reverse Digital Crown` switch (AirPods Max).
- **Calls & audio**:
  - **Calls & microphone** (Level-2 `CallsAndMicScreen`): call actions (answer/mute/end) and microphone side (`Automatic` / `Right` / `Left`).
  - The `Tone volume` row uses one continuous 40 dp capsule with a 48 dp touch target. Touch expands the bar to 44 dp inside the same row. The fill follows a drag directly. Reaching the displayed Pro 3 minimum gives one system haptic tick. Moving up a full percentage point rearms it. Device reports and animation frames stay silent. Taps and reported changes settle with a Yoin spring. The percentage stays at the trailing end and changes ink color where the fill crosses it. The [Pro 3 floor](bluetooth.md) appears inside the fill.
  - `One-bud ANC`, `Allow Off mode`, and AirPods Pro 3 `Hearing Protection (PPE)` switches.
- **Device & battery**: `Pause on sleep`, `Optimized battery charging`, `Device name` (opens `ModalBottomSheet` rename editor), and `Disconnect AirPods` (shows a toast directing users to Bluetooth settings to disconnect audio).

### Tab 2: Auto-EQ (`feature/eq`)
- **Model and style** — The six catalog groups cover sealed in-ear, open-fit and over-ear devices. Keep the same four style slots and all user edits. Ambiguous automatic matches hold EQ off. Manual selection is available. Use plain style labels and keep historical target identifiers internal.
- **Simple and Pro** — The segmented header switches between quick adjustments and detailed editing. The hero shows the selected device and style. Pro mode adds the source, revision, edit state, estimated level change, preamp, active band count and projection rate. Identify a preview when no active path is available.
- **Curve editor** — Plot intended EQ on a logarithmic frequency axis. Handle node drags against personal tone and the treble guard. Show the measured reference, design target and estimated sum only on supported models, modes and frequencies. Keep constant preamp and the earbud hardware stage separate from the plotted response.
- **Personal tone** — Bass, presence at 2.6 kHz (Q 0.75), tilt around 1 kHz and a soft high-frequency boost guard apply after preset strength. Strength runs from 0 to 150%. A 0% preset still permits personal tone. Preserve stored presence outside the ordinary ±3 dB range up to ±4.5 dB.
- **Playback** — Offer global and per-player modes. Use strict headroom by default. Show when the optional smart setting cannot run. Ordinary off clears gain and processing on all surfaces. Keep approximate level matching and preamp-only playback temporary and screen-scoped. Leaving the screen restores the saved selection.
- **Editing** — Retain add, edit, delete, undo, restore and Equalizer APO import/export. Mark sampled GraphicEQ imports as approximate PEQ fits. Keep hardware low, mid and high controls independent.
- **Listening** — The Debug build can audition experimental filters on supported, active routes. The blind player runs separately and hides filter identities. See the [Auto-EQ guide](AUTO_EQ.md) for conditions and interpretation.

### Tab 3: Settings (`feature/settings`)
Pure grouped tonal lists with zero hero graphics, organized as a 3-group hub routing to focused Level-2 sub-pages:
- **Preferences**:
  - **Playback & connection** (Level-2 `PlaybackSettingsScreen`): **Connection & wear** (`Auto-connect`, `Ear detection playback`) and **Conversation awareness** (`Pause media while speaking`, nested `Relative volume ducking` and `Duck target volume` slider).
  - **Notifications & system** (Level-2 `SystemSettingsScreen`): **Status notifications** (`Live status`, `Inline controls`, `Silent standby`), **Battery alerts** (`Low battery alert`, nested `Low battery threshold` slider), and **Quick Settings & widgets** (`Quick Settings tile tap`, `Show phone battery in widget`).
  - **Appearance** (Level-2 `AppearanceSettingsScreen`): **Theme & color** (`Theme`, `Dynamic color`, `Color style`, morphing `Seed palette` swatches) and **Effects & layout** (`Mode aura tint`, `Top-bar seam`, tablet `Side rail on right`).
- **Diagnostics**:
  - **Hardware info** (`ModalBottomSheet` backed by isolated `HardwareInfoSlice`): model name, model number, firmware versions, hardware revision, serial numbers (case, left, right), link status (`AACP`, `BLE 1%`), and ROM / Hidden API summary.
  - **Advanced & diagnostics** (`AdvancedDiagnosticsScreen`): **Compatibility** (ROM, Hidden API), **Testing** (single home for `Preview mode`), and **Diagnostics** live log console (copy, share, clear).
- **About**: Version (tap to copy), Open source licenses (`ModalBottomSheet`), Setup guide (`OnboardingScreen`).

## 4. Adaptive Layout Breakpoints

Priority order:
1. **Height < 480dp** (landscape phone): compact spacing, two-column scrolling panes where helpful, keep bottom `PodsFloatingNavBar`.
2. **Compact (< 600dp)**: single-column scrolling layout + `PodsFloatingNavBar`.
3. **Medium (600–840dp)**: `PodsSideRail` in landscape; centered reading width in portrait.
4. **Expanded (>= 840dp)**: persistent `PodsSideRail` + balanced two-pane layouts on Pods, Controls, Auto-EQ, Settings, and Advanced Diagnostics.

## 5. Notification Architecture

PodsPaw uses **2 clean channels**:
1. `podspaw_live_status` (`IMPORTANCE_LOW`, silent, no badge, no vibration): active only while AirPods are connected (or when silent standby monitoring is enabled), with up to 2 concise actions (cycle ANC mode, toggle Auto-EQ).
2. `podspaw_battery_alert` (`IMPORTANCE_DEFAULT`, user-toggleable): fires at most once per discharge cycle when either bud drops below 15% (resets after rising above 20% or charging).

Connection retries happen silently with exponential backoff and log directly to **Settings › Advanced & diagnostics**.

## 6. Brand Icon (`V1` Round-Pod Paw)

The adaptive launcher icon (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`) and animated splash screen (`ic_splash_animated.xml`) implement the locked **V1 (38% crescent)** round-pod paw mark:
- **Concept**: Stemless round abstract standard AirPod body with three circular sound-wave toes arranged as a paw.
- **Orientation**: Sound axis pointing 45° up-right (body lower-left, toes upper-right), fitted with halo inside `r = 31` of the `108dp` layer (safely inside the `r = 33` adaptive mask safe zone).
- **Proportions**: Side toes `0.39R`, middle toe `0.42R`; toe-to-body gap `0.39R` (side) / `0.54R` (middle); side toes `37°` off-axis.
- **Body detail**: White disc (`#FFFFFF`), front crescent in light periwinkle (`#B9C6FF`, 38% of diameter, inner radius `0.95R`), dark speaker slot centered perpendicular to the axis (`0.20R` wide), accent vent dot (`#7C93FF`) on the back.
- **Halo**: Flat offset silhouette copy (`#5D74E6`) translated `0.30R` lower-left (zero gradients, zero blur).
- **Palette (Quiet Indigo)**: Background & splash `#1D2445`.
- **Monochrome & status bar**: Single-color even-odd cutout of body, speaker slot, and vent dot without halo or crescent (`ic_launcher_monochrome.xml`, `ic_stat_podspaw.xml`).

## 7. Copywriting Rules

- Labels, not narration: concise UI labels, no instructional filler.
- Never join metadata with `·`, `•`, or `|`: use separate `Text` elements with spacing, weight, and tonal color hierarchy.
- Full bilingual parity between `res/values/strings.xml` (English) and `res/values-zh-rCN/strings.xml` (Simplified Chinese).
