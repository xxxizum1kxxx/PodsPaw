# Auto-EQ preview sources

These four README images are unedited Compose sidecar renders. The screens use preview state for AirPods Pro 2. They demonstrate the interface and carry no hardware measurements.

| Image | Preview in [MainActivity.kt](../../app/src/main/java/com/podspaw/MainActivity.kt) | Inspect |
| --- | --- | --- |
| [Editor](autoeq-tablet-dark.png) | `AutoEqTabletDarkPreview` | Pro mode, estimated level, trace provenance, comparison controls and band list |
| [Light dashboard](dashboard-light.png) | `DashboardPhoneLightPreview` | Balanced label, curve and on/off switch |
| [Dark dashboard](dashboard-dark.png) | `DashboardPhoneDarkPreview` | Label and curve contrast on dark surfaces |
| [Localized dashboard](dashboard-tablet-zh.png) | `DashboardTabletZhPreview` | Translated preset and controls in the right pane |

Run the render separately from Gradle verification. Check each output before replacing the corresponding PNG.

```sh
android preview render :app \
  --fqn=com.podspaw.MainActivityKt.AutoEqTabletDarkPreview \
  --fqn=com.podspaw.MainActivityKt.DashboardPhoneLightPreview \
  --fqn=com.podspaw.MainActivityKt.DashboardPhoneDarkPreview \
  --fqn=com.podspaw.MainActivityKt.DashboardTabletZhPreview \
  --output="$PWD/app/build/eq-previews" --component-tree -- --max-workers=4
```
