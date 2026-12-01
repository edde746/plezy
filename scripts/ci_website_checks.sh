#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR/website"

bun install --frozen-lockfile
bun run test
bun run check
(cd "$ROOT_DIR" && python3 -m scripts.fdroid.tests.check_pages_artifact)
python3 "$ROOT_DIR/scripts/checks/test_check_bun_audit.py"
bun run audit
