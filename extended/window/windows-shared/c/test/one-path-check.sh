#!/usr/bin/env bash
# The window has one drawing path (compose-rust #1175 follow-up, fix/dcomp-one-path): no
# environment variable chooses how it draws, commits or waits. The switches that once did are
# deleted, and none of their names may appear in the window's C sources or in the workflows
# that test it. Environment variables that remain only log, measure or drive the probe; the
# one that changes the commit, for the Windows 10 split gate, is named DXC_TEST_ONLY_* and is
# documented as test-only.
#
# Run from extended/window/windows-shared (the workflow's working directory) or anywhere: the
# paths are found from this file. Exit 0 when no deleted name is found, 1 otherwise.
set -uo pipefail
here=$(cd "$(dirname "$0")" && pwd)
shared=$(cd "$here/../.." && pwd)
repo=$(cd "$shared/../../.." && pwd)

deleted=(
  DXC_DCOMP_COMMIT DXC_DCOMP_SHRINK_WAIT DXC_DCOMP_DRAG DXC_DCOMP_SURFACES DXC_DCOMP_UPLOAD
  DXC_DCOMP_BACKING DXC_DCOMP_DRAG_RULE DXC_DCOMP_DRAG_NO_TAKEN_WAIT DXC_DCOMP_SYNC
  DXC_DRAG_FLUSH DXC_DRAG_PREDRAW DXC_RESIZE_PREDRAW DXC_RESIZE_PRIORITY DXC_D3D12_WARP
)
pattern=$(IFS='|'; echo "${deleted[*]}")

status=0
found=$(grep -rnwE "($pattern)" "$shared/c" "$repo/.github/workflows" 2>/dev/null | grep -v "/c/test/one-path-check.sh:" || true)
if [ -n "$found" ]; then
  echo "deleted switches still named (the window has one path):" >&2
  echo "$found" >&2
  status=1
fi

# Every getenv in the window's sources must be one of the known instruments: logging,
# measuring, the probe's own hooks, and the
# test-only plain commit. A new name fails here until it is reviewed.
allowed='DXC_FILE_DIALOG_TRACE|DXC_RESIZE_TRACE|DXC_CAPTURE_CHECK|DXC_CAPTURE_PACE|DXC_REAL_DRAG|DXC_METRICS|DXC_REPORT_LATENCY|DXC_TEST_ONLY_PLAIN_COMMIT'
read_names=$(grep -rhoE '(getenv|GetEnvironmentVariable[AW]?)\("[A-Z0-9_]+"' "$shared/c" --include='*.c' --include='*.cpp' --include='*.h' 2>/dev/null |
  grep -v '^$' | sed -E 's/.*\("([A-Z0-9_]+)"/\1/' | sort -u)
for name in $read_names; do
  if ! [[ "$name" =~ ^($allowed)$ ]]; then
    # c/test is the probe and the tests, which may read their own PROBE_* and DXC_* knobs.
    if grep -rlE "(getenv|GetEnvironmentVariable[AW]?)\(\"$name\"" "$shared/c" --include='*.c' --include='*.cpp' --include='*.h' |
      grep -qv '/c/test/'; then
      echo "the window reads $name, which is not a known instrument" >&2
      status=1
    fi
  fi
done

exit $status
