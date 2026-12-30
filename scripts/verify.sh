#!/usr/bin/env bash
# Serialized verification runner for PodsPaw (safe for parallel AI swarm workers on 8-core / 24 GB hosts).
# Usage:
#   ./scripts/verify.sh          # Tier 2: unit tests + Android Lint (0 errors enforced)
#   ./scripts/verify.sh --fast   # Tier 1: unit tests only
#   ./scripts/verify.sh --full   # Tier 2 + Debug & R8 Release APK builds
#   ./scripts/verify.sh --eq-lab # Tier 1, rerun tests to regenerate offline EQ reports
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

MODE="default"
case "${1:-}" in
  "" ) MODE="default" ;;
  --fast ) MODE="fast" ;;
  --full ) MODE="full" ;;
  --eq-lab ) MODE="eq-lab" ;;
  -h|--help )
    sed -n '2,7p' "$0"
    exit 0
    ;;
  * )
    echo "Unknown argument: $1 (expected --fast, --full, --eq-lab, or none)" >&2
    exit 2
    ;;
esac

# Portable mutex lock so concurrent agents never run overlapping Gradle daemons
LOCK_DIR="${TMPDIR:-/tmp}/podspaw-gradle.lock"
LOCK_PID_FILE="$LOCK_DIR/pid"
WAIT_SEC=0
MAX_WAIT_SEC="${PODSPAW_LOCK_TIMEOUT_SEC:-600}"

acquire_lock() {
  while ! mkdir "$LOCK_DIR" 2>/dev/null; do
    if [[ -f "$LOCK_PID_FILE" ]]; then
      OWNER_PID="$(cat "$LOCK_PID_FILE" 2>/dev/null || true)"
      if [[ -n "$OWNER_PID" ]] && ! kill -0 "$OWNER_PID" 2>/dev/null; then
        rm -rf "$LOCK_DIR"
        continue
      fi
    fi
    if (( WAIT_SEC >= MAX_WAIT_SEC )); then
      echo "ERROR: Timed out waiting for Gradle lock ($LOCK_DIR) after ${MAX_WAIT_SEC}s." >&2
      exit 1
    fi
    if (( WAIT_SEC % 15 == 0 )); then
      echo "[verify] Waiting for active Gradle build lock ($LOCK_DIR)..."
    fi
    sleep 3
    WAIT_SEC=$((WAIT_SEC + 3))
  done
  echo "$$" > "$LOCK_PID_FILE"
}

cleanup() {
  rm -rf "$LOCK_DIR"
}

acquire_lock
trap cleanup EXIT INT TERM

GRADLE_ARGS=(--max-workers=4 --console=plain)

case "$MODE" in
  fast)
    echo "[verify] Running Tier 1: JVM unit & guardrail tests..."
    ./gradlew :app:testDebugUnitTest "${GRADLE_ARGS[@]}"
    ;;
  eq-lab)
    echo "[verify] Regenerating offline EQ reports with the complete Tier 1 suite..."
    ./gradlew :app:testDebugUnitTest --rerun "${GRADLE_ARGS[@]}"
    ;;
  default)
    echo "[verify] Running Tier 2: JVM unit tests + Android Lint..."
    ./gradlew :app:testDebugUnitTest :app:lintDebug "${GRADLE_ARGS[@]}"
    ;;
  full)
    echo "[verify] Running Full: JVM unit tests + Android Lint + Debug/Release APKs..."
    ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease "${GRADLE_ARGS[@]}"
    ;;
esac

# Summarize test counts and enforce 0 Lint errors when Lint ran
python3 - "$MODE" <<'PY'
import glob, os, sys, xml.etree.ElementTree as ET

mode = sys.argv[1]
total = fail = err = skip = 0
for p in sorted(glob.glob("app/build/test-results/testDebugUnitTest/TEST-*.xml")):
    r = ET.parse(p).getroot()
    total += int(r.attrib["tests"])
    fail += int(r.attrib["failures"])
    err += int(r.attrib["errors"])
    skip += int(r.attrib["skipped"])
print(f"[verify] Tests: {total} total, {fail} failures, {err} errors, {skip} skipped")
if total == 0 or fail > 0 or err > 0 or skip > 0:
    sys.exit(1)

if mode == "eq-lab":
    report = "app/build/reports/eq-pilot/index.html"
    if not os.path.isfile(report):
        sys.exit(f"Missing EQ report at {report}")
    print(f"[verify] EQ report: {os.path.abspath(report)}")

if mode in ("default", "full"):
    lint_xml = "app/build/reports/lint-results-debug.xml"
    if not os.path.exists(lint_xml):
        print(f"ERROR: Missing Lint report at {lint_xml}", file=sys.stderr)
        sys.exit(1)
    r = ET.parse(lint_xml).getroot()
    issues = r.findall("issue")
    errs = [i for i in issues if i.attrib.get("severity") in ("Error", "Fatal")]
    warns = [i for i in issues if i.attrib.get("severity") == "Warning"]
    newapi = [i for i in errs if i.attrib.get("id") == "NewApi"]
    print(f"[verify] Lint: {len(errs)} errors ({len(newapi)} NewApi), {len(warns)} warnings")
    for i in errs:
        loc = i.find("location")
        f = loc.attrib.get("file", "") if loc is not None else ""
        l = loc.attrib.get("line", "") if loc is not None else ""
        print(f"  ERROR [{i.attrib.get('id')}] {f}:{l} — {i.attrib.get('message')}", file=sys.stderr)
    if errs:
        sys.exit(1)
PY
