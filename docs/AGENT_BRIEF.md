# PodsPaw — Agent Brief

Engineering guide for working on **PodsPaw** (`com.podspaw`).

## Build & Verify
- Gradle cap (8-core / 24 GB Mac): `--max-workers=4`, `org.gradle.jvmargs=-Xmx4g`.
- Compile check: `./gradlew :app:compileDebugKotlin --max-workers=4`
- Unit tests: `./gradlew :app:testDebugUnitTest --max-workers=4`
- Lint (API 31 `NewApi` safety): `./gradlew :app:lintDebug --max-workers=4`
- Full APKs: `./gradlew :app:assembleDebug :app:assembleRelease --max-workers=4`

## Hard Constraints
- **`minSdk = 31` (Android 12)**, `compileSdk = 36`, `targetSdk = 36`. Guard every API 33+/34+ call (`POST_NOTIFICATIONS`, `RECEIVER_NOT_EXPORTED`, typed `getParcelableExtra`, `startForeground` service type overload, `BluetoothGatt.writeCharacteristic`).
- **Do not disturb upstream** (`librepods-org/librepods`, `p2o51/Yoin`, `p2o51/PiliPaw`, `p2o51/yoin-symbols`). Never push, comment, or open issues.
- **Keep `.ref/` read-only** and `.gitignore`d.
- **Package structure**:
  - `com.podspaw.ui.theme` — Yoin/PiliPaw expressive theme, springs, shapes, typography, haptics.
  - `com.podspaw.ui.components` — `Seam*`, `Adaptive`, `TopBars`, `Sheets`, `States`, `Toast`, `AirPodsArtwork`.
  - `com.podspaw.ui.shell` — `MainShell`, `FloatingNavBar`, `SideRail`.
  - `com.podspaw.navigation` — `Routes`, `Navigator`, `AppNavHost`, predictive-back transitions.
  - `com.podspaw.protocol` — LibrePods AACP/ATT/BLE/crypto/packet engine & models.
  - `com.podspaw.xposed` — Xposed remote prefs / state holders.
  - `com.podspaw.notification` — Clean 2-channel `PodsNotificationManager`.
  - `com.podspaw.audio.eq` — Pure-Kotlin RBJ biquad math, 31-band projector, AutoEQ parser, built-in JM-1 / Harman presets.
  - `com.podspaw.audio.engine` — Android `DynamicsProcessing` / `Equalizer` engine & `AutoEqController`.
  - `com.podspaw.service` — `PodsService`, `PodsQuickSettingsService`, `BootReceiver`.
  - `com.podspaw.data` — `PodsSettings` (DataStore), `PodsRepository` (`StateFlow<PodsUiState>`), `DiagnosticsLog`.
  - `com.podspaw.feature.*` — `dashboard`, `eq`, `controls`, `hearing`, `settings`, `onboarding`, `widgets`.

## Design Guardrails (enforced by `PawGuardrailTest`)
- Use `YoinMotion` springs; avoid raw `tween()` outside platform page transitions.
- Zero `HorizontalDivider` — separate with tonal color blocks and spacing.
- Zero `material-icons` — use `YoinSymbols` only.
- Zero hardcoded user-facing strings — keep `values/strings.xml` and `values-zh-rCN/strings.xml` in parity.
- Zero `Thread.sleep` or `@Ignore` in tests.
