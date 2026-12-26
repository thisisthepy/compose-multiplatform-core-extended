#!/usr/bin/env bash
# Every window module that compiles a klib must give it a globally unique name.
#
# A klib's unique_name defaults to the Amper module name, the directory name, and the
# Kotlin/Native linker rejects two libraries with the same unique_name. A consumer with a
# module called `linux`, `macos` or `common` then cannot link ours. This checks that each
# module with a Kotlin/Native platform passes `-module-name` with its Maven coordinates,
# for both main and test code.
#
# That name has a `:` in it, which no Objective-C name can. A framework or an iOS application
# whose public Kotlin mentions one of our types gets the type in its generated header under the
# klib's short name, or under the unique name when there is none, and then the header does not
# compile. So each module gives a short name as well (`-Xshort-module-name`), and the design
# systems, which take their names the same way, are checked for it too.
#
# With `--built <dir>` it also reads the manifests Amper wrote under <dir>/build and fails
# if any window klib still carries a bare directory name.
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
status=0

while IFS= read -r yaml; do
  if ! grep -Eq 'macos|linux|ios|mingw|native' <(sed -n '/^product:/,/^[a-z]/p' "$yaml"); then
    continue # JVM only: no klib
  fi
  artifact="$(sed -n 's/^ *artifactId: *//p' "$yaml" | head -1)"
  if [[ -z "$artifact" ]]; then
    continue # not published (an app such as apple-webview-ios-host): no consumer links its klib
  fi
  for want in "org.thisisthepy.compose.window:$artifact" "org.thisisthepy.compose.window:$artifact-test"; do
    if ! grep -Eq -- "^ *- *$want *\$" "$yaml"; then
      echo "${yaml#$root/}: missing '-module-name $want' in kotlin.freeCompilerArgs" >&2
      status=1
    fi
  done
  if ! grep -Eq -- "^ *- *-Xshort-module-name=window-$artifact *\$" "$yaml"; then
    echo "${yaml#$root/}: missing '-Xshort-module-name=window-$artifact' in kotlin.freeCompilerArgs" >&2
    status=1
  fi
done < <(find "$root" -name module.yaml -not -path '*/build/*' | sort)

for yaml in "$root"/../design-systems/designsystem*/module.yaml; do
  [[ -f "$yaml" ]] || continue
  module="$(basename "$(dirname "$yaml")")"
  if ! grep -Eq -- "^ *- *-Xshort-module-name=$module *\$" "$yaml"; then
    echo "design-systems/$module/module.yaml: missing '-Xshort-module-name=$module' in kotlin.freeCompilerArgs" >&2
    status=1
  fi
done

if [[ "${1:-}" == "--built" ]]; then
  found=0
  python="$(command -v python3 || command -v python)"
  # Amper writes packed klibs (a zip with default/manifest) or, with -nopack, a directory.
  while IFS= read -r klib; do
    found=1
    if [[ -d "$klib" ]]; then
      manifest="$(cat "$klib/default/manifest")"
    else
      # Python, not unzip: the windows runners have no unzip.
      manifest="$("$python" -I -c 'import sys, zipfile; sys.stdout.write(zipfile.ZipFile(sys.argv[1]).read("default/manifest").decode())' "$klib")"
    fi
    name="$(sed -n 's/^unique_name=//p' <<<"$manifest")"
    short="$(sed -n 's/^short_name=//p' <<<"$manifest")"
    name="${name//\\/}" # the manifest is a properties file, so ':' is written as '\:'
    case "$name" in
      org.thisisthepy.compose.window:*-test) echo "ok: $name (${klib#$root/})" ;;
      org.thisisthepy.compose.window:*)
        if [[ -n "$short" && "$short" != *:* ]]; then
          echo "ok: $name, short name $short (${klib#$root/})"
        else
          echo "${klib#$root/}: $name has no short_name an Objective-C header can use" >&2
          status=1
        fi ;;
      *) case "$klib" in
           */_common_compile*|*/_macos_compile*|*/_linux_compile*)
             echo "${klib#$root/}: unique_name=$name is not globally unique" >&2
             status=1 ;;
         esac ;;
    esac
  done < <(find "$2/build/tasks" -path '*_compile*' -name '*.klib' 2>/dev/null)
  if [[ $found == 0 ]]; then
    echo "no klib under $2/build/tasks; build first" >&2
    status=1
  fi
fi
exit $status
