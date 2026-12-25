# PodsPaw — Agent Brief

Technical architecture reference for working on **PodsPaw** (`com.podspaw`).
For Git atomic commit standards, branch hygiene, and AI swarm coordination rules, see [`AGENTS.md`](../AGENTS.md) and [`CONTRIBUTING.md`](../CONTRIBUTING.md).

## Build & Verify (Serialized)
Always use `./scripts/verify.sh` (acquires a host mutex lock and caps Gradle to `--max-workers=4`, `org.gradle.jvmargs=-Xmx4g` for 8-core / 24 GB Macs):
- Fast unit tests (Tier 1, before every commit): `./scripts/verify.sh --fast`
- Unit tests + Android Lint 0-error check (Tier 2, before merge): `./scripts/verify.sh`
- Full Debug + R8 Release APKs (Tier 4, milestones/releases): `./scripts/verify.sh --full`
- Enable repo git hooks: `./scripts/install-hooks.sh`

## Hard Constraints
- **GitHub (`origin/main`) is authoritative:** Always sync with `origin/main` before starting work, and push verified `main` commits to `origin` upon completing a task/milestone (after `./scripts/verify.sh` passes; never force-push `main`).
- **`minSdk = 31` (Android 12)**, `compileSdk = 36`, `targetSdk = 36`. Guard every API 33+/34+ call (`POST_NOTIFICATIONS`, `RECEIVER_NOT_EXPORTED`, typed `getParcelableExtra`, `startForeground` service type overload, `BluetoothGatt.writeCharacteristic`).
- **Do not disturb upstream** (`librepods-org/librepods`, `p2o51/Yoin`, `p2o51/PiliPaw`, `p2o51/yoin-symbols`, `jaakkopasanen/AutoEq`). Never push, comment, or open issues.
- **Keep `.ref/` read-only** and `.gitignore`d. Keep `*.skill` and `release/*.apk` gitignored.
- **Documentation language:** Only `README.md` / `README.zh-CN.md` are bilingual; all other docs are English-only.

## Package Map
- `com.podspaw.ui.theme` — Yoin/PiliPaw dual-seed expressive theme (`SPEC_2025`), springs (`YoinMotion`), continuous shapes, typography, haptics, `ApplySystemBars`.
- `com.podspaw.ui.components` — `Seam*` (`Tide`/`Dots`/`Cookie`), `Adaptive`, `TopBars`, `Sheets`, `States`, `Toast`, `AirPodsArtwork`.
- `com.podspaw.ui.shell` — `MainShell` (3-tab adaptive shell + `PredictiveBackHandler` edge-swipe overlay), shape-morphing `PodsFloatingNavBar`, `PodsSideRail`.
- `com.podspaw.protocol` — Classic BR/EDR L2CAP (`ClassicL2capSocketFactory`), `AacpStreamFramer`, `Packets`, `AttStructs`/`AttEngine`, `BluetoothCryptography`/`BleProximityScanner`, `HeadGestureEngine`, `RootlessCompatibility`, `AirPodsModels`, `BluetoothAacpClient`, `NativeBridge`.
- `com.podspaw.xposed` — Inert `PodsXposedModule` + `META-INF/xposed/*` descriptors.
- `com.podspaw.notification` — Pure-Kotlin `NotificationStateMachine` + clean 2-channel `PodsNotificationManager`.
- `com.podspaw.audio.eq` — RBJ `BiquadFilter`, **127-band geometric upper-cutoff** `GraphicEqProjector`, `AutoEqParser`, `PersonalTiltConfig`, `EqProfileStore`, real B&K 5128 CSV-fitted `BuiltInEqCatalog`.
- `com.podspaw.audio.engine` — 127-band `DynamicsEqEngine` (with click-free gain ramp + `-0.5 dB` limiter + `Equalizer` fallback), `ActiveMediaSessionTracker` (in-call yield), `AutoEqController`.
- `com.podspaw.service` — `PodsService`, `PodsQuickSettingsService`, `EarDetectionMediaController`, `BootReceiver`.
- `com.podspaw.data` — `PodsSettings` (DataStore), `PodsRepository` (`StateFlow<PodsUiState>`), `DiagnosticsLog`.
- `com.podspaw.feature.*` — `dashboard`, `eq` (`FrCurveCanvas` 4-layer interactive plot), `controls` (live head-orientation reticle), `hearing` (8-band L/R Audiogram), `settings`, `onboarding`, `widgets` (`BatteryWidget`, `NoiseControlWidget`).

## Design & Test Guardrails (Enforced by `PawGuardrailTest` + `.githooks/pre-commit`)
- Use `YoinMotion` springs; zero raw `tween()` in `feature/**`.
- Zero `HorizontalDivider` — separate with tonal color blocks and spacing.
- Zero `material-icons` — use `YoinSymbols` only.
- Zero `AlertDialog` in `feature/**` — use animated `ModalBottomSheet`s (`SheetInsets`, `rememberSheetProperties()`).
- Zero bare `TextStyle()` or manual `letterSpacing` in `feature/**`.
- Full EN (`values/strings.xml`) / `zh-rCN` (`values-zh-rCN/strings.xml`) parity; zero `·`, `•`, or `|` metadata separators.
- Zero `Thread.sleep` or `@Ignore` in tests.
