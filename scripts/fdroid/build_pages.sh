#!/usr/bin/env bash
set -euo pipefail

project_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
feed="$(realpath -m "$1")"
cd "$project_dir/website"

unset VITE_FDROID_FINGERPRINT
if [[ -f "$feed/status.json" ]]; then
  mkdir static/fdroid
  trap 'rm -rf -- static/fdroid' EXIT
  cp -R "$feed/." static/fdroid/
  VITE_FDROID_FINGERPRINT="$(jq -r .repository.fingerprint "$feed/status.json")"
  export VITE_FDROID_FINGERPRINT
fi

PLEZY_PAGES=true bun run build
