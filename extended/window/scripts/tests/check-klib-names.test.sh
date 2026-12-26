#!/usr/bin/env bash
# check-klib-names.sh --built reads a packed klib's manifest without unzip, which the
# windows runners do not have (probe-8, run 48623975010: exit 127).
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
mkdir -p "$work/root/build/tasks/_m_compile/default"
printf 'short_name=window-m\nunique_name=org.thisisthepy.compose.window\\:m\n' > "$work/root/build/tasks/_m_compile/default/manifest"
(cd "$work/root/build/tasks/_m_compile" && python3 -I -c 'import zipfile; z = zipfile.ZipFile("m.klib", "w"); z.write("default/manifest"); z.close()')
rm -rf "$work/root/build/tasks/_m_compile/default"
# A PATH with bash's own tools but no unzip.
mkdir "$work/bin"
for tool in bash head sed find sort dirname basename cat grep python3 python env mktemp rm; do
  p="$(command -v "$tool" || true)"; [[ -n "$p" ]] && ln -s "$p" "$work/bin/$tool"
done
out="$(cd "$work/root" && PATH="$work/bin" bash "$here/check-klib-names.sh" --built . 2>&1)" || { echo "$out"; echo "check-klib-names: FAIL (exit)"; exit 1; }
grep -q 'ok: org.thisisthepy.compose.window:m' <<<"$out" || { echo "$out"; echo "check-klib-names: FAIL (packed klib not read)"; exit 1; }
# Without a short name the unique one, with its colon, ends up in Objective-C headers.
(cd "$work/root/build/tasks/_m_compile" && python3 -I -c 'import zipfile; z = zipfile.ZipFile("m.klib", "w"); z.writestr("default/manifest", "unique_name=org.thisisthepy.compose.window\\:m\n"); z.close()')
if out="$(cd "$work/root" && bash "$here/check-klib-names.sh" --built . 2>&1)"; then echo "check-klib-names: FAIL (a klib with no short name passed)"; exit 1; fi
grep -q 'has no short_name' <<<"$out" || { echo "$out"; echo "check-klib-names: FAIL (the missing short name is not named)"; exit 1; }
echo "check-klib-names: ok"
