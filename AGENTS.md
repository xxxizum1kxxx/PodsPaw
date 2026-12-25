---
description: Project-wide engineering, atomic Git, and multi-agent swarm governance rules for PodsPaw.
---

# PodsPaw — Agent & Swarm Governance (`AGENTS.md`)

This file is automatically loaded for every agent, subagent, and swarm worker operating in **PodsPaw**. Read [`CONTRIBUTING.md`](CONTRIBUTING.md) and [`docs/AGENT_BRIEF.md`](docs/AGENT_BRIEF.md) for detailed playbooks.

---

## 1. Git & Atomic Commit Contract

1. **One logical concern per commit.** Never bundle unrelated features, refactors, docs, or media in a single mega-commit.
   - Separate mechanical refactors (`refactor(...)`) from behavior changes (`feat(...)` / `fix(...)`).
   - Separate generated data tables, preview screenshots, or third-party updates into dedicated commits.
   - Every commit on a branch **must compile and pass unit tests** (`./scripts/verify.sh --fast`). No broken intermediate commits.
2. **Atomic size limit:** Keep each commit at **<= 20 non-media files** (enforced by `.githooks/pre-commit`; override with `ALLOW_LARGE_COMMIT=1` **only** for intentional bulk/generated commits and justify it in the commit body).
3. **Conventional Commits (enforced by `.githooks/commit-msg`):**
   - Format: `<type>(<scope>): <imperative summary>` (<= 100 chars, no trailing period).
   - Types: `feat`, `fix`, `refactor`, `perf`, `test`, `docs`, `style`, `build`, `ci`, `chore`, `revert`.
   - Scopes: `protocol`, `audio`, `eq`, `ui`, `shell`, `theme`, `dashboard`, `controls`, `hearing`, `settings`, `onboarding`, `notification`, `widgets`, `service`, `xposed`, `native`, `data`, `docs`, `governance`, `git`, `build`, `test`, `ci`, `deps`, `release`, `github`.
   - Include a brief body (`Why:` / `Verification:`) whenever a change touches wire protocols, DSP math, threading, or public APIs.
4. **GitHub (`origin`) as authoritative repository & push hygiene:**
   - **GitHub (`origin`, `xxxizum1kxxx/PodsPaw`) is the single source of truth.** Never leave completed, verified work stranded only in local commits.
   - Always sync before starting work or spawning a swarm: `git fetch origin` and fast-forward/rebase against `origin/main`.
   - Do multi-commit work on short-lived branches (`feat/<topic>`, `fix/<topic>`, `refactor/<topic>`, `swarm/<worker>-<slice>`), integrate onto `main` after passing `./scripts/verify.sh`, and **push verified `main` (or active PR branches) to `origin` immediately upon completing a task/milestone**.
   - Never push unverified/broken commits, never force-push `main`, and never amend or rewrite commits already pushed to `origin`.
   - Keep `user.email` set to the repository noreply address; never stage `.ref/`, `*.skill`, `release/*.apk`, `local.properties`, keystores, or `.DS_Store`.
5. **Hooks must stay enabled:** Run `./scripts/install-hooks.sh` in fresh clones. Never pass `--no-verify` unless the user explicitly authorizes it.

---

## 2. Multi-Agent / AI Swarm Protocol

When multiple agents or a `/swarm` operate concurrently on PodsPaw:

1. **Workspace isolation:** Every writing worker **must** run in its own isolated workspace (`workspace: "share"` or git worktree / branch). Read-only researchers/verifiers may share `inherit`.
2. **Strict file & package ownership:** Each worker's brief must declare an explicit allowlist of owned directories/files. Workers must **never** edit files outside their declared scope.
3. **Shared hotspot files (Coordinator-Only):** The following files are high-conflict hubs and may only be edited by the **coordinator** (or a single explicitly assigned integration worker):
   - `app/build.gradle.kts`, `gradle/libs.versions.toml`, `app/src/main/AndroidManifest.xml`
   - `app/src/main/res/values/strings.xml`, `app/src/main/res/values-zh-rCN/strings.xml`
   - `app/src/main/java/com/podspaw/data/PodsState.kt`, `PodsRepository.kt`
   - `app/src/main/java/com/podspaw/ui/shell/MainShell.kt`, `MainActivity.kt`
   - `NOTICE`, `README.md`, `README.zh-CN.md`
   Workers needing entries in hotspot files must return the exact patch snippet in their handoff instead of editing them concurrently.
4. **Serialized Gradle execution (Host Resource Cap):**
   - Host limit: 8-core Apple Silicon / 24 GB RAM.
   - **Never run `./gradlew` directly in parallel across workers.** Always run `./scripts/verify.sh` (which acquires an OS-level mutex lock and enforces `--max-workers=4`).
5. **Mandatory Worker Handoff Format:** Every worker completion message must report:
   - `Scope`: owned paths and task goal.
   - `Commits`: list of atomic commit SHAs + subjects made on its branch.
   - `Files Changed`: concise file list (plus any requested hotspot snippets).
   - `Verification`: exact command(s) run and pass/fail/counts.
   - `Pending / Risks`: unverified hardware paths or follow-ups.

---

## 3. Verification & Truthfulness Gates

| Change Kind | Required Before Commit / Merge |
| --- | --- |
| Any Kotlin / XML / C++ code | `./scripts/verify.sh --fast` (all unit & guardrail tests pass) |
| Branch merge to `main` | `./scripts/verify.sh` (all unit tests pass, **0 Lint errors**, **0 `NewApi` errors** on `minSdk = 31`) |
| Release / milestone | `./scripts/verify.sh --full` (adds Debug + R8 Release APK builds) |
| Any UI / theme / layout change | Render affected `@Preview`s via Compose Preview sidecar and visually inspect every PNG with `read_file` |

- **Never fabricate verification:** Explicitly distinguish headless/host checks (JVM unit tests, Lint, R8, Compose Preview) from unverified physical-hardware checks (live AirPods BR/EDR L2CAP/ATT/BLE, OEM `DynamicsProcessing` HAL, runtime permissions, Xposed hooks).
- **Never disable tests or checks** (`@Ignore`, `Thread.sleep`, suppressing `NewApi` without API guards) to make a build green.

---

## 4. Non-Negotiable Architecture, Design & Repo Invariants

- **Target APIs:** `minSdk = 31` (Android 12), `compileSdk / targetSdk = 36`. Guard every API 33+/34+ platform call.
- **Yoin / PiliPaw Design System** (enforced by `PawGuardrailTest` and `.githooks/pre-commit`):
  - Zero `HorizontalDivider`, zero `material-icons` (`YoinSymbols` only).
  - Zero `AlertDialog` in `feature/**` (`ModalBottomSheet` only); zero raw `tween()` in `feature/**` (`YoinMotion` springs only); zero bare `TextStyle()` or manual `letterSpacing` in `feature/**`.
  - Full EN (`values/strings.xml`) / `zh-rCN` (`values-zh-rCN/strings.xml`) parity; zero `·`, `•`, or `|` metadata separators in strings.
- **Documentation language policy:** Only `README.md` and `README.zh-CN.md` are bilingual. All other docs (`AGENTS.md`, `CONTRIBUTING.md`, `docs/*`, `.github/*`) are **English-only**.
- **Upstream & licensing hygiene:** Never disturb upstream repos (`librepods-org/librepods`, `p2o51/Yoin`, `p2o51/PiliPaw`, `p2o51/yoin-symbols`, `jaakkopasanen/AutoEq`). Keep `.ref/` read-only and gitignored. Record any newly adopted third-party code/data in [`NOTICE`](NOTICE) under GPL-3.0-compatible licenses.
