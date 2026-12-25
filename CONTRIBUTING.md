# Contributing & Engineering Governance

This handbook defines the Git workflow, atomic commit standard, multi-agent / AI swarm coordination rules, and verification gates for **PodsPaw**. Both human contributors and AI agents must follow it (see [`AGENTS.md`](AGENTS.md) for the condensed always-on contract).

---

## 1. Local Setup

Enable the repository-managed Git hooks immediately after cloning or creating a worktree:

```bash
./scripts/install-hooks.sh
```

This sets `core.hooksPath = .githooks`, activating:
- **`.githooks/commit-msg`**: enforces Conventional Commit syntax, scope allowlist, and subject length.
- **`.githooks/pre-commit`**: blocks forbidden files (`.ref/`, `*.skill`, `release/*.apk`, keystores, `.DS_Store`), enforces the atomic file-count ceiling (`<= 20` non-media files), and runs fast static Yoin/Paw guardrails on staged Kotlin/XML files.

---

## 2. Atomic Git Commits & Branching

### What Makes a Commit Atomic
1. **Single responsibility:** A commit implements **one** bug fix, **one** cohesive feature slice, **one** isolated refactor, or **one** documentation/test update.
2. **Self-contained & bisectable:** Checking out any commit on `main` must compile and pass `./scripts/verify.sh --fast`. Never land a commit that relies on a later commit to fix compilation or broken tests.
3. **Clean separation of concerns:**
   - Do **not** mix refactoring/formatting with behavioral fixes.
   - Do **not** bundle new protocol codecs, DSP math, UI screens, and README screenshots into one commit.
   - Keep generated data tables (e.g., fitted EQ CSV arrays) or preview PNG refreshes in their own dedicated commits.
4. **Right-sized diffs:** Target **1–15 files** and **<= ~500 net lines** per commit. The pre-commit hook blocks `> 20` non-media files by default; only bypass with `ALLOW_LARGE_COMMIT=1` for genuinely indivisible bulk/vendored updates and explain why in the commit body.

### Conventional Commit Format

```text
<type>(<scope>): <imperative lowercase summary, <= 100 chars, no trailing period>

[optional body: explain WHY, trade-offs, wire-protocol/DSP invariants, and verification]
```

| Type | When to use |
| --- | --- |
| `feat` | User-visible feature or new protocol/DSP capability |
| `fix` | Bug fix or behavioral regression fix |
| `refactor` | Structural code change with zero behavior change |
| `perf` | Measurable runtime, memory, battery, or startup optimization |
| `test` | Adding or tightening unit/guardrail tests |
| `docs` | Documentation, comments, README, preview media |
| `style` | Formatting/lint cleanup without logic changes |
| `build` | Gradle, NDK/CMake, R8/ProGuard, packaging |
| `ci` | GitHub Actions, PR templates, verification automation |
| `chore` | Tooling, git hooks, repo hygiene |
| `revert` | Reverting a prior commit (reference its SHA) |

**Approved scopes:** `protocol`, `audio`, `eq`, `ui`, `shell`, `theme`, `dashboard`, `controls`, `hearing`, `settings`, `onboarding`, `notification`, `widgets`, `service`, `xposed`, `native`, `data`, `docs`, `governance`, `git`, `build`, `test`, `ci`, `deps`, `release`, `github`.

#### Example of Splitting a Large Task Into an Atomic Stack
Instead of one 50-file `feat: overhaul audio and UI` commit, split into:
1. `fix(audio): compute geometric upper-edge cutoffs for 127-band DynamicsProcessing`
2. `feat(eq): add PersonalTiltConfig and JSON-backed EqProfileStore`
3. `test(eq): cover EqProfileStore recovery and 127-band cutoff monotonicity`
4. `feat(eq): add 4-layer FrCurveCanvas overlay and direct PEQ node drag`
5. `docs(media): update Auto-EQ Compose Preview screenshots`

### Authoritative Repository, Branch & Push Policy
- **GitHub (`origin/main`) is the authoritative source of truth.** Completed work is not considered delivered until its verified commits are pushed to `origin`.
- **Sync first:** Before starting any task or launching a swarm, run `git fetch origin` and fast-forward or rebase onto `origin/main`.
- **Branch naming:** `feat/<topic>`, `fix/<topic>`, `refactor/<topic>`, `perf/<topic>`, `swarm/<worker>-<slice>`.
- **Integration & push cadence:**
  - Rebase short-lived branches onto `origin/main` before merging so history stays linear and bisectable; use `--no-ff` merge commits only when integrating a multi-commit milestone epic.
  - Once `./scripts/verify.sh` passes (all unit tests pass, **0 Lint errors**), push `main` (or open/update the PR branch on `origin`) promptly so GitHub stays in sync and CI runs on every milestone.
  - Never push unverified or failing commits, never force-push `main`, and never rewrite commits already published to `origin/main`.
- Keep repository author email configured to a privacy-safe noreply address.

---

## 3. Multi-Agent & AI Swarm Orchestration Protocol

Large-scale optimization using parallel AI agents must obey strict concurrency boundaries to prevent merge collisions, silent overwrites, and host OOM/thrashing.

### 3.1 Package Ownership Matrix
Assign each writing worker a **disjoint** vertical slice:

| Slice | Typical Owned Paths |
| --- | --- |
| Protocol / Native | `app/src/main/java/com/podspaw/protocol/`, `app/src/main/cpp/`, `app/src/test/.../*Protocol*` |
| Auto-EQ / DSP | `app/src/main/java/com/podspaw/audio/`, `app/src/test/.../*Eq*` |
| Notifications / Services | `app/src/main/java/com/podspaw/notification/`, `app/src/main/java/com/podspaw/service/` |
| Feature UI (per screen) | `app/src/main/java/com/podspaw/feature/<single_feature>/` |
| UI Kit / Theme | `app/src/main/java/com/podspaw/ui/theme/`, `app/src/main/java/com/podspaw/ui/components/` |
| Widgets / QS | `app/src/main/java/com/podspaw/feature/widgets/`, `QuickSettingsSheetActivity.kt`, `res/layout/widget_*`, `res/xml/*widget*` |

### 3.2 Coordinator-Only Hotspot Files
To avoid recurring merge conflicts, parallel workers must **never** edit these files directly:
- `app/build.gradle.kts`, `gradle/libs.versions.toml`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/res/values/strings.xml`, `app/src/main/res/values-zh-rCN/strings.xml`
- `app/src/main/java/com/podspaw/data/PodsState.kt`, `PodsRepository.kt`
- `app/src/main/java/com/podspaw/ui/shell/MainShell.kt`, `MainActivity.kt`
- `NOTICE`, `README.md`, `README.zh-CN.md`

Instead, workers include required additions (e.g., new EN + `zh-rCN` string pairs or manifest entries) in their handoff payload, and the coordinator integrates them in a clean integration commit.

### 3.3 Serialized Build & Resource Budget
- **Host budget:** 8-core macOS / 24 GB RAM (`org.gradle.jvmargs=-Xmx4g`, `--max-workers=4`).
- **One Gradle build at a time:** Always invoke `./scripts/verify.sh` instead of raw `./gradlew`. The script acquires `${TMPDIR:-/tmp}/podspaw-gradle.lock` (with automatic stale-PID recovery) so concurrent workers queue cleanly instead of spawning duplicate Gradle daemons.
- **Recommended concurrency:** At most 2–3 active writing workers + 1 verifier/researcher simultaneously.

### 3.4 Required Worker Handoff Template

```markdown
### Handoff: <worker-name> — <slice>
- **Branch / Workspace:** `<branch>`
- **Commits:**
  - `<sha>` `feat(scope): ...`
  - `<sha>` `test(scope): ...`
- **Files Changed:** `path/a.kt`, `path/b.kt`
- **Hotspot Patch Requests:** (e.g., strings.xml EN/zh-rCN entries, or `None`)
- **Verification:** `./scripts/verify.sh --fast` -> `43 total, 0 fail, 0 err, 0 skip`
- **Unverified / Hardware Pending:** (explicit list, or `None`)
```

---

## 4. Verification Tiers

| Tier | Command / Tool | Required When | Pass Criteria |
| --- | --- | --- | --- |
| **Tier 0** | `.githooks/pre-commit` + `commit-msg` | Automatic on `git commit` | Valid Conventional Commit, <= 20 non-media files, zero forbidden files/APIs |
| **Tier 1** | `./scripts/verify.sh --fast` | Before every code commit | All JVM unit & `PawGuardrailTest` tests pass (0 failed, 0 skipped) |
| **Tier 2** | `./scripts/verify.sh` | Before merging any branch to `main` | Tier 1 + Android Lint **0 errors** (0 `NewApi` on `minSdk = 31`) |
| **Tier 3** | Compose Preview sidecar + `read_file` | Any UI / theme / layout / string change | Every affected `@Preview` rendered and visually inspected |
| **Tier 4** | `./scripts/verify.sh --full` | Release / milestone / native / R8 change | Tier 2 + Debug APK & R8 Release APK build cleanly |
| **Tier 5** | Physical ADB device + AirPods | When hardware is attached | Live L2CAP/ATT/BLE, `DynamicsProcessing` HAL, notifications, widgets, Xposed |

Never claim Tier 5 (real hardware) passes based on Tier 0–4 checks.

---

## 5. Documentation, Attribution & Release Rules

- **Bilingual policy:** Only `README.md` and `README.zh-CN.md` are maintained in English + Simplified Chinese. All other documentation (`AGENTS.md`, `CONTRIBUTING.md`, `docs/*`, `.github/*`) is **English-only**.
- **Third-party attribution:** Any new upstream reference, dataset, or library must be GPL-3.0 compatible and documented in [`NOTICE`](NOTICE) in the same PR/stack.
- **Release APKs:** Keep built APKs out of Git (`release/*.apk` is gitignored). Package local release artifacts as:
  `release/PodsPaw-v<major>.<minor>.<patch>-<YYYYMMDD>-<short7hash>-{debug,release}.apk`
- **Do not disturb upstream:** Never open issues, PRs, comments, or pushes against upstream repositories (`librepods-org/librepods`, `p2o51/Yoin`, `p2o51/PiliPaw`, `p2o51/yoin-symbols`, `jaakkopasanen/AutoEq`).
