#!/usr/bin/env bash
# What a CPU resize frame costs to draw: the frames drawn ahead of a size change in the given
# probe logs (README, "One path, no switches"). Measured, not a gate.
set -euo pipefail
cat "$@" 2>/dev/null |
  sed -nE 's/.*resize-mode: drew .* draw ([0-9.]+) ms.*/\1/p' | sort -n |
  awk '{ a[NR] = $1 }
    END {
      if (NR == 0) { print "resize frame draw: none drawn ahead"; exit }
      p = int(NR * 0.95); if (p < 1) p = 1
      printf "resize frame draw on the CPU: %d frames, median %.2f ms, 95th percentile %.2f ms, longest %.2f ms\n",
        NR, a[int(NR / 2) + 1], a[p], a[NR]
    }'
