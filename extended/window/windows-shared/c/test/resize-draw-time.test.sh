#!/usr/bin/env bash
# resize-draw-time.sh prints the CPU resize frames' draw time from probe logs. Its awk failed
# on the runners (ci/fork-414, run 48629973403: a conditional inside an array subscript is a
# syntax error to their awk), so the summary is a script of its own, tested here.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
for ms in 0.80 0.90 1.00 2.00 16.30; do
  echo "compose-rust: resize-mode: drew 496x720 before the window took it (waiting for WM_SIZE, draw $ms ms, DwmFlush 4.00 ms, 0.00 of it past a composition, at 1.0 ms)"
done > "$work/probe-dcomp-states-1.log"
out="$(bash "$here/resize-draw-time.sh" "$work/probe-dcomp-states-1.log")"
want="resize frame draw on the CPU: 5 frames, median 1.00 ms, 95th percentile 2.00 ms, longest 16.30 ms"
[[ "$out" == "$want" ]] || { echo "got:  $out"; echo "want: $want"; echo "resize-draw-time: FAIL"; exit 1; }
out="$(bash "$here/resize-draw-time.sh" /dev/null)"
[[ "$out" == "resize frame draw: none drawn ahead" ]] || { echo "got: $out"; echo "resize-draw-time: FAIL (empty)"; exit 1; }
echo "resize-draw-time: ok"
