#!/usr/bin/env bash
# The window has one drawing path (compose-rust #1175 follow-up, fix/dcomp-one-path): no
# environment variable chooses how it draws, commits or waits. The switches that once did are
# deleted, and none of their names may appear in the window's C sources or in the workflows
# that test it. Environment variables that remain only log, measure or drive the probe. The
# synchronized commit is deleted with them (#319, route (ii)): no symbol of it may remain.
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
  DXC_DCOMP_GROW DXC_DCOMP_TRANSITIONS DXC_TEST_ONLY_PLAIN_COMMIT
  dxc_dcomp_commit_synchronized dxc_dcomp_synchronized ComposeRustSyncChild 'dxc_comp_sync_[a-z_]+'
  # The variables the deleted switches were read into: a use left behind no longer compiles.
  dxc_predraw_off dxc_drag_predraw_off dxc_drag_flush
  # Resize frames are always on the CPU (probe-8: the GPU way showed the old picture).
  DXC_RASTER_RESIZE PROBE_RASTER dxc_native_set_raster_resize setRasterResize dxc_raster_enabled
)
pattern=$(IFS='|'; echo "${deleted[*]}")

status=0
found=$(grep -rnwE "($pattern)" "$shared/c" "$shared/src" "$shared/cinterop" \
  "$shared/../graalvm/graalvm-windows/src" "$repo/.github/workflows" 2>/dev/null | grep -v "/c/test/one-path-check.sh:" || true)
if [ -n "$found" ]; then
  echo "deleted switches still named (the window has one path):" >&2
  echo "$found" >&2
  status=1
fi

# Every getenv in the window's sources must be one of the known instruments: logging,
# measuring, and the probe's own hooks. A new name fails here until it is reviewed.
allowed='DXC_FILE_DIALOG_TRACE|DXC_RESIZE_TRACE|DXC_CAPTURE_CHECK|DXC_CAPTURE_PACE|DXC_REAL_DRAG|DXC_METRICS|DXC_REPORT_LATENCY'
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
