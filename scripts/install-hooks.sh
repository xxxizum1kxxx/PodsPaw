#!/usr/bin/env bash
# Point this clone (or worktree) at the versioned .githooks directory.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

git config core.hooksPath .githooks
chmod +x .githooks/commit-msg .githooks/pre-commit scripts/verify.sh scripts/install-hooks.sh
echo "PodsPaw git hooks enabled via core.hooksPath=.githooks"
