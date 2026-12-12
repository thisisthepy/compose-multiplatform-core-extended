#!/usr/bin/env bash
# Self-test of the plain-commit split gate's arithmetic (split-gate.sh), run by the
# extended-window-windows-shared workflow before the probe steps that use it.
#
# split_gate <splits> <origin_steps> <ceiling_per_mille>: 0 when splits / origin_steps is at
# or under the ceiling, 1 over it, 2 when nothing was measured (no origin-moving step), so a
# run that judged nothing cannot pass.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
. "$here/split-gate.sh"

failures=0
expect() { # <want status> <splits> <steps> <ceiling>
  local want=$1 got=0
  split_gate "$2" "$3" "$4" > /dev/null || got=$?
  if [ "$got" != "$want" ]; then
    echo "split_gate $2 $3 $4: wanted $want, got $got" >&2
    failures=$((failures + 1))
  fi
}

# The measured rate, 1 split in 79 origin-moving steps (run 44985517612), passes at 2 %.
expect 0 1 79 20
# None at all passes; 2 % exactly passes (1 in 50); one more split over it fails.
expect 0 0 79 20
expect 0 1 50 20
expect 1 2 79 20
expect 1 3 100 20
# A ceiling of zero: any split fails.
expect 0 0 120 0
expect 1 1 120 0
# Nothing measured is not a pass.
expect 2 0 0 20
expect 2 1 0 20
# Not numbers is a failure of the gate, not a pass.
expect 2 x 79 20

# Origin-moving steps in the window's drag step lines: the edge name ends the line (#319), with a
# carriage return as Windows writes it, or is followed by a comma (before #319); right is not one.
lines=$(mktemp)
printf '%s\n' \
  'compose-rust: resize-mode: drag step 600x472 drawn before the window took it (waiting for WM_SIZE, draw 1.20 ms, DwmFlush 9.10 ms, at 10.0 ms) left=256 top=180 to client left=264 top=180 edge=left' \
  'compose-rust: resize-mode: drag step 624x450 drawn before the window took it (waiting for WM_SIZE, draw 1.20 ms, DwmFlush 9.10 ms, at 20.0 ms) left=256 top=180 to client left=264 top=202 edge=top-left'$'\r' \
  'compose-rust: resize-mode: drag step 624x440 drawn before the window took it (waiting for WM_SIZE, draw 1.20 ms, DwmFlush 9.10 ms, at 30.0 ms) left=256 top=180 to client left=264 top=212 edge=top, waited' \
  'compose-rust: resize-mode: drag step 640x472 drawn before the window took it (waiting for WM_SIZE, draw 1.20 ms, DwmFlush 9.10 ms, at 40.0 ms) left=256 top=180 to client left=264 top=180 edge=right' \
  'compose-rust: resize step 600x472 done edge=left' > "$lines"
got=$(origin_steps "$lines")
rm -f "$lines"
if [ "$got" != 3 ]; then
  echo "origin_steps: wanted 3, got $got" >&2
  failures=$((failures + 1))
fi

if [ "$failures" -ne 0 ]; then
  echo "split gate self-test: $failures failed" >&2
  exit 1
fi
echo "split gate self-test: ok"
