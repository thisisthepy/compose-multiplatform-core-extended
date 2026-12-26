#!/usr/bin/env bash
# common compiles as a module for the JVM alone.
#
# A consumer that needs only the JVM (compose-multiplatform-extended's native image) builds
# it with `platforms: [ jvm ]`. Its sources are then not common sources, and Kotlin refuses an
# optional-expectation annotation such as kotlin.native.HiddenFromObjC there (#441).
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
work="$(mktemp -d "$root/build-jvm-only.XXXXXX")"
trap 'rm -rf "$work"' EXIT
cp "$root/kotlin" "$root/libs.versions.toml" "$work/"
mkdir "$work/common"
cp -R "$root/common/module.yaml" "$root/common/src" "$root/common/test" "$work/common/"
printf 'modules:\n  - common\n' > "$work/project.yaml"
perl -0pi -e 's/^  platforms: \[.*\]$/  platforms: [ jvm ]/m' "$work/common/module.yaml"
grep -q '^  platforms: \[ jvm \]$' "$work/common/module.yaml"
cd "$work"
./kotlin test -m common
