# The handoff gate on one states run of the resize probe (README, "What remains below build
# 22000", #319). Sourced by the workflow and by handoff-gate-test.sh.
#
# handoff_build <log>
#   Prints the Windows build the window logged for itself as it opened ("compose-rust:
#   resize-mode: ... (windows build N)", from RtlGetVersion on the machine that ran it), or
#   nothing.
handoff_build() {
  { tr -d '\r' < "$1"; } 2>/dev/null |
    sed -nE 's/.*compose-rust: resize-mode: .* \(windows build ([0-9]+)\).*/\1/p' | sed -n 1p || true
}

# handoff_gate_run <kind> <log>
#   <kind> is "states" (a states run) or "30ms" (a states run with 30 ms frames). Prints one
#   line. Below build 22000 a states run, a 30 ms one included, may show at most 1 wrong frame at
#   its handoffs and at most 1 wrong handoff (the measured residual of Server 2022 and Windows
#   10); from build 22000 none. Returns 0 within the limit, 1 over it, 2 when the log
#   names no build (or build 0) or has no handoff judge line, so a run that cannot be placed or
#   judged does not pass.
handoff_gate_run() {
  local kind=$1 log=$2 build wrong handoffs limit=0
  build=$(handoff_build "$log")
  case "$build" in
    ''|*[!0-9]*|0) echo "handoff gate: $log names no Windows build"; return 2 ;;
  esac
  wrong=$(tr -d '\r' < "$log" | sed -nE 's/.*probe: handoff judge: .*, ([0-9]+) wrong \(.*/\1/p' | sed -n 1p || true)
  if [ -z "$wrong" ]; then
    echo "handoff gate: $log has no handoff judge line"
    return 2
  fi
  # A wrong handoff is one handoff (its interval) with at least one wrong frame at it.
  handoffs=$(tr -d '\r' < "$log" | sed -nE 's/.*probe: HANDOFF frame .*, (handoff to the .* ms):.*/\1/p' | sort -u | grep -c . || true)
  if [ "$build" -lt 22000 ]; then
    limit=1
  fi
  local line="handoff gate: $log (build $build, $kind): $wrong wrong frames at $handoffs wrong handoffs (limit $limit and $limit)"
  if [ "$wrong" -le "$limit" ] && [ "$handoffs" -le "$limit" ]; then
    echo "$line"
    return 0
  fi
  echo "$line, over it"
  return 1
}

# The frames the handoff gate judged (probe: HANDOFF frame N ...), which the strip gate and the
# bounds gate leave out below build 22000 so a frame is judged once; from build 22000, and in a
# log that names no build, none are left out (README, "What remains below build 22000").
handoff_judged_below_22000() { # <log>: 0 when the log names a build below 22000
  local build
  build=$(handoff_build "$1")
  case "$build" in ''|*[!0-9]*|0) return 1 ;; esac
  [ "$build" -lt 22000 ]
}

# handoff_judged_faults <log>
#   Prints how many strip faults (probe: FAULT frame N) are frames the handoff gate judged.
handoff_judged_faults() {
  handoff_judged_below_22000 "$1" || { echo 0; return 0; }
  local text
  text=$(tr -d '\r' < "$1")
  comm -12 \
    <(sed -nE 's/^probe: FAULT frame ([0-9]+) .*/\1/p' <<<"$text" | sort -u) \
    <(sed -nE 's/^probe: HANDOFF frame ([0-9]+) .*/\1/p' <<<"$text" | sort -u) | grep -c . || true
}

# handoff_judged_in <log> <phases>
#   Prints how many frames the handoff gate judged in the phases (an extended regex such as
#   'maximise|restore'); each is one of the bounds judge's wrong frames.
handoff_judged_in() {
  handoff_judged_below_22000 "$1" || { echo 0; return 0; }
  tr -d '\r' < "$1" | sed -nE "s/^probe: HANDOFF frame ([0-9]+) phase ($2) .*/\\1/p" | sort -u | grep -c . || true
}

# handoff_total <log>...
#   Prints "<handoffs> <frames at them> <wrong frames>" over the runs.
handoff_total() {
  cat "$@" | tr -d '\r' |
    sed -nE 's/.*probe: handoff judge: ([0-9]+) handoffs .*, ([0-9]+) frames at them, ([0-9]+) wrong.*/\1 \2 \3/p' |
    awk '{h += $1; f += $2; w += $3} END {print h + 0, f + 0, w + 0}'
}

# handoff_count <runs> <log>...
#   For counting how often a handoff goes wrong, not for the gate's limits: prints the total and
#   returns 0 only when all <runs> runs were judged and no frame at a handoff was wrong, on every
#   Windows build alike.
handoff_count() {
  local runs=$1 judged handoffs frames wrong
  shift
  judged=$(cat "$@" | grep -c 'probe: handoff judge:' || true)
  read -r handoffs frames wrong <<<"$(handoff_total "$@")"
  echo "handoff count: $judged of $runs runs judged, $handoffs handoffs, $frames frames at them, $wrong wrong"
  [ "$judged" -eq "$runs" ] && [ "$frames" -gt 0 ] && [ "$wrong" -eq 0 ]
}
