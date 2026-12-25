#!/usr/bin/env bash
# The macOS window of a native image has one way to draw a resize, and no environment variable
# chooses another. The variables it still reads only log or measure. A new one fails here
# until it is reviewed and named below.
#
# Usage: scripts/check-macos-one-resize.sh   (reads sources only, runs anywhere)
set -euo pipefail
native="$(cd "$(dirname "${BASH_SOURCE[0]}")/../graalvm/graalvm-macos/native" && pwd)"
allowed='DXC_REPORT_RESIZE|DXC_KEY_LOG|DXC_RESIZE_SOAK|DXC_RESIZE_SOAK_EVENTS|DXC_METRICS_BREAKDOWN|DXC_VRESIZE_PROBE'

found="$(grep -rnoE 'getenv\("[A-Z0-9_]+"' "$native" --include='*.m' --include='*.h')"
unknown="$(grep -vE "getenv\\(\"($allowed)\"" <<< "$found" || true)"
if [[ -n "$unknown" ]]; then
    echo "the window reads a variable that is not a known log or measurement:" >&2
    echo "$unknown" >&2
    exit 1
fi
echo "ok: $(wc -l <<< "$found" | tr -d ' ') reads, all of them logs or measurements"
