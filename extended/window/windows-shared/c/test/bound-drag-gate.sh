# The gate on drag steps committed with their size (compose-rust#364), sourced by the workflow
# and by bound-drag-gate-test.sh.
#
# judged_faults <log>...
#   Prints "<judged frames> <faulty frames>" over the logs. A frame can be counted by the anchor
#   judge and by the see-through judge, so a log's faulty frames are the larger of the two.
judged_faults() {
  local log judged=0 faulty=0 anchor see line
  for log in "$@"; do
    line=$(grep -h 'probe: anchor .* judged' "$log" | head -1 || true)
    judged=$((judged + $(sed -nE 's/.* judged ([0-9]+) faulty.*/\1/p' <<<"$line" | grep . || echo 0)))
    anchor=$(sed -nE 's/.* judged [0-9]+ faulty ([0-9]+).*/\1/p' <<<"$line" | grep . || echo 0)
    line=$(grep -h 'probe: see-through .* judged' "$log" | head -1 || true)
    see=$(sed -nE 's/.* faulty ([0-9]+) .*/\1/p' <<<"$line" | grep . || echo 0)
    faulty=$((faulty + (anchor > see ? anchor : see)))
  done
  echo "$judged $faulty"
}

# bound_steps <log>...
#   Prints how many drag steps the window says it committed with their size.
bound_steps() {
  cat "$@" 2>/dev/null | sed -nE 's/.*drag steps bound to their size=([0-9]+) .*/\1/p' | awk '{s += $1} END {print s + 0}'
}

# bound_drag_gate <bound judged> <bound faulty> <unbound judged> <unbound faulty>
#   Both ways were held between a step's size and its frame. Returns 0 when at most 2 % of the
#   bound frames are faulty and more than 2 % of the others are: a stall that the other way does
#   not show has tested nothing. 1 for a faulty bound way, 2 when nothing was tested.
bound_drag_gate() {
  local judged=$1 faulty=$2 control=$3 control_faulty=$4
  echo "stalled drag steps: bound to their size $faulty faulty of $judged, painted into the redirection surface $control_faulty of $control"
  if [ "$judged" -eq 0 ] || [ "$control" -eq 0 ]; then
    echo "bound drag gate: a way judged no frame"
    return 2
  fi
  if [ $((control_faulty * 50)) -le "$control" ]; then
    echo "bound drag gate: the stall shows no fault on the redirection surface, so it tests nothing"
    return 2
  fi
  if [ $((faulty * 50)) -gt "$judged" ]; then
    echo "bound drag gate: above 2 %"
    return 1
  fi
  echo "bound drag gate: within 2 %"
}

# bound_drag_ladder (<stall ms> <bound judged> <bound faulty> <unbound judged> <unbound faulty>)...
#   The gate over several stalls. How long a stall has to be before the redirection surface shows
#   the fault is the machine's, so it has to show it at one of them, and the bound way has to stay
#   within 2 % at every one. 0, 1 or 2 as above.
bound_drag_ladder() {
  local shown=0 faulty=0 result
  while [ $# -ge 5 ]; do
    echo "held $1 ms:"
    result=0
    bound_drag_gate "$2" "$3" "$4" "$5" || result=$?
    if [ "$result" = 0 ]; then shown=1; fi
    if [ "$2" -gt 0 ] && [ $(($3 * 50)) -gt "$2" ]; then faulty=1; fi
    shift 5
  done
  if [ "$faulty" = 1 ]; then
    echo "bound drag ladder: the bound way is above 2 % at a stall"
    return 1
  fi
  if [ "$shown" = 0 ]; then
    echo "bound drag ladder: no stall shows the fault on the redirection surface, so nothing was compared"
    return 2
  fi
  echo "bound drag ladder: the bound way is within 2 % at every stall, and the redirection surface is not at one"
}
