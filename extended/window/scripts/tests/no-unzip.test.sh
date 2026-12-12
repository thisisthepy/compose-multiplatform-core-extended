#!/usr/bin/env bash
# The windows runners have no unzip (ci/fork-414, run 48629973403: fetch-webview2-sdk.sh line
# 28, "unzip: command not found"). No script under extended/window may call it; they read
# zip files with Python's zipfile instead.
set -euo pipefail
window="$(cd "$(dirname "$0")/../.." && pwd)"
found="$(grep -rnE '(^|[;&|(` ])unzip( |$)' "$window" --include='*.sh' | grep -v '/scripts/tests/' || true)"
if [[ -n "$found" ]]; then
  echo "$found" >&2
  echo "no-unzip: FAIL (unzip is not on the windows runners)" >&2
  exit 1
fi
echo "no-unzip: ok"
