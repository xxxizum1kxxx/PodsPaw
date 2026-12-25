## Summary
<!-- Briefly describe what this PR changes and why. Keep PRs focused on one logical topic. -->

## Atomic Commit Checklist
- [ ] Every commit follows Conventional Commits (`<type>(<scope>): <summary>`) and passes `.githooks/commit-msg`.
- [ ] Every commit is self-contained (compiles and passes `./scripts/verify.sh --fast`).
- [ ] Refactors are separated from behavioral changes; generated data / media updates are in dedicated commits.
- [ ] No forbidden files staged (`.ref/`, `*.skill`, `release/*.apk`, keystores, `.DS_Store`).

## Verification Performed
- [ ] `./scripts/verify.sh --fast` (JVM unit & `PawGuardrailTest` — list counts below)
- [ ] `./scripts/verify.sh` (Android Lint — **0 errors**, **0 `NewApi`** on `minSdk = 31`)
- [ ] `./scripts/verify.sh --full` (Debug + R8 Release APK build, if applicable)
- [ ] Compose Preview screenshots rendered & visually inspected (required for any UI/theme/string change)
- [ ] Physical ADB device + AirPods test (mark N/A if headless only)

**Exact command output / counts:**
```text
Tests:
Lint:
```

## Pending Hardware Verification / Risks
<!-- Explicitly state any Bluetooth L2CAP/ATT/BLE, DynamicsProcessing HAL, permission, or Xposed paths not yet tested on real hardware. -->
