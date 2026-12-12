# The split gate on origin-moving drag steps (README, "A size change"; the bound the plain
# commits had before #319). Sourced by the workflow and by split-gate-test.sh.
#
# split_gate <splits> <origin_steps> <ceiling_per_mille>
#   Prints one line. Returns 0 when splits / origin_steps <= ceiling_per_mille / 1000, 1 when
#   over it, 2 when nothing was measured (origin_steps 0) or an argument is not a number.
split_gate() {
  local splits=$1 steps=$2 ceiling=$3
  case "$splits$steps$ceiling" in
    *[!0-9]*|'') echo "split gate: not numbers ($splits, $steps, $ceiling)"; return 2 ;;
  esac
  if [ "$steps" -eq 0 ]; then
    echo "split gate: no origin-moving step was measured"
    return 2
  fi
  local limit_text
  limit_text=$(awk -v c="$ceiling" 'BEGIN { printf "%.1f %%", c / 10 }')
  if [ $((splits * 1000)) -le $((steps * ceiling)) ]; then
    echo "split gate: $splits split of $steps origin-moving steps, within $limit_text"
    return 0
  fi
  echo "split gate: $splits split of $steps origin-moving steps, over $limit_text"
  return 1
}

# origin_steps <log>...
#   Prints how many of the window's drag step lines (DXC_REPORT_LATENCY) in the logs are for an
#   edge that moves the window's origin: left, top, top-left. The edge name ends the line (since
#   #319) or is followed by a comma (before it), with or without a carriage return.
origin_steps() {
  cat "$@" 2>/dev/null | grep -cE 'resize-mode: drag step .* edge=(left|top|top-left)(,|[[:space:]]*$)' || true
}
