#!/usr/bin/env bash
# Tests of bound-drag-gate.sh.
set -uo pipefail
here=$(cd "$(dirname "$0")" && pwd)
. "$here/bound-drag-gate.sh"
failures=0
expect() { # <what> <wanted> <got>
  [ "$2" = "$3" ] || { echo "FAIL $1: wanted '$2', got '$3'"; failures=$((failures + 1)); }
}
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
printf '%s\n' 'probe: anchor drag-left judged 40 faulty 3 max shift 12 px (x)' \
  'probe: see-through drag-left judged 40 faulty 5 max 9 px at the left' \
  'compose-rust: dcomp: drag steps bound to their size=21 in 20 commits' > "$dir/a.log"
printf '%s\r\n' 'probe: anchor drag-left judged 10 faulty 2 max shift 1 px (x)' \
  'probe: see-through drag-left judged 10 faulty 0 max 0 px at the left' \
  'compose-rust: dcomp: drag steps bound to their size=4 in 4 commits' > "$dir/b.log"
: > "$dir/empty.log"
expect 'the larger judge of each log' '50 7' "$(judged_faults "$dir/a.log" "$dir/b.log")"
expect 'an empty log' '0 0' "$(judged_faults "$dir/empty.log")"
expect 'bound steps' 25 "$(bound_steps "$dir/a.log" "$dir/b.log")"
expect 'no bound steps' 0 "$(bound_steps "$dir/empty.log")"
bound_drag_gate 100 2 100 40 > /dev/null; expect 'at 2 %' 0 $?
bound_drag_gate 100 3 100 40 > /dev/null; expect 'above 2 %' 1 $?
bound_drag_gate 100 0 100 2 > /dev/null; expect 'a stall that shows nothing' 2 $?
bound_drag_gate 0 0 100 40 > /dev/null; expect 'nothing judged' 2 $?
bound_drag_ladder 30 100 0 100 0 60 100 1 100 9 > /dev/null; expect 'the fault shows at the longer stall' 0 $?
bound_drag_ladder 30 100 0 100 0 60 100 0 100 1 > /dev/null; expect 'the fault shows at no stall' 2 $?
bound_drag_ladder 30 100 9 100 0 60 100 0 100 9 > /dev/null; expect 'a bound fault where the other way shows none' 1 $?
bound_drag_ladder 30 100 0 100 9 60 100 9 100 9 > /dev/null; expect 'a bound fault at the longer stall' 1 $?
bound_drag_ladder 30 0 0 100 9 > /dev/null; expect 'nothing judged on the ladder' 2 $?
[ "$failures" = 0 ] && echo "bound-drag-gate: all passed"
exit "$failures"
