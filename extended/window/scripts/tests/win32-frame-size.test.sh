#!/usr/bin/env bash
# The Windows window has one route, DirectComposition, and a frame is written into the
# composition surface at its own size: dxc_native_frame_begin refits no swapchain. What a new
# size still needs is a texture to draw it into, and a size whose texture could not be made
# has to be written down again (dxc_resize_refused), or it is lost until the window is given
# another: the size was taken, so nothing else would ask for it.
#
# Read out of the source, because nothing but a Windows machine compiles it.
set -euo pipefail
window="$(cd "$(dirname "$0")/../.." && pwd)"
source_file="$window/windows-shared/c/win32_window.c"
frame_begin="$(awk '
    /^int32_t dxc_native_frame_begin/ { inside = 1 }
    inside { print }
    inside && /^}/ { exit }
' "$source_file")"
failed=0
fail() { echo "win32-frame-size: FAIL ($1)" >&2; failed=1; }
[[ -n "$frame_begin" ]] || fail "dxc_native_frame_begin is gone from win32_window.c"
if grep -qE 'ResizeBuffers|FAILED\(resized\)' <<< "$frame_begin"; then
    fail "the frame names a swapchain refit, which the one route does not have"
fi
# From the texture that could not be made to the return that skips the frame.
skipped="$(awk '
    /dxc_acquire_buffers\(wanted_width, wanted_height\) != 0/ { inside = 1 }
    inside { print }
    inside && /return 2;/ { exit }
' <<< "$frame_begin")"
[[ -n "$skipped" ]] || fail "the frame no longer makes its texture at the size it took"
grep -q 'dxc_resize_refused(&dxc_sizing, wanted_width, wanted_height)' <<< "$skipped" ||
    fail "a size whose texture could not be made is not written down again"
grep -q 'InvalidateRect' <<< "$skipped" || fail "the frame that asks for the size again is not asked for"
if grep -q 'dxc_log_dxgi_failure' "$source_file"; then
    fail "the log for a refused swapchain refit is back, with nothing to call it"
fi
(( failed == 0 )) || exit 1
echo "win32-frame-size: ok"
