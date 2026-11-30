#!/usr/bin/env bash
# Tests that no workflow pipes nm into grep -q. grep -q stops at the first match, nm writing into
# the closed pipe dies of SIGPIPE, and under pipefail (set -o pipefail, or a step's shell: bash)
# the pipeline fails: a symbol that is defined reads as missing (fork-train-24, macosArm64's
# webview symbol check). Without pipefail it happens to pass, until a step adds it. Read nm once
# into a variable and grep that.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "$here/../../.." && pwd)"

echo "workflow pipes"
found="$(grep -nE '\bnm\b[^|#]*\|[[:space:]]*grep[[:space:]]+(-[a-zA-Z]*q|--quiet)' "$root"/.github/workflows/*.yml || true)"
if [[ -n "$found" ]]; then
    echo "  FAIL: nm piped into grep -q:" >&2
    echo "$found" >&2
    exit 1
fi
echo "ok"
