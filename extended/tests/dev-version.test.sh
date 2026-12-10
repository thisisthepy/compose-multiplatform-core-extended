#!/usr/bin/env bash
# Tests dev-version.sh: publish-local-all.sh --dev rewrites the fork's version to -dev in every
# file outside Gradle that names it (Amper modules, the design systems' catalog, the scripts that
# publish skiko-awt and native/linux), and puts each file back as it was afterwards.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
extended="$(cd "$here/.." && pwd)"
work="$(mktemp -d "${RUNNER_TEMP:-$here}/dev-version.XXXXXX")"
trap 'rm -rf "$work"' EXIT
failures=0
fail() { echo "  FAIL: $1" >&2; failures=$((failures + 1)); }

base=1.13.0-ext.1
root="$work/repo"
mkdir -p "$root/extended/window/scene" "$root/extended/design-systems" "$root/extended/skiko" \
    "$root/extended/window/scripts" "$root/extended/window/docs"
printf 'settings:\n  publishing:\n    version: %s\ndependencies:\n  - org.thisisthepy.compose.ui:ui:%s\n' "$base" "$base" \
    > "$root/extended/window/scene/module.yaml"
printf 'compose-fork = "%s"\n' "$base" > "$root/extended/design-systems/libs.versions.toml"
printf 'PUBLISHED_AS="%s"\n' "$base" > "$root/extended/skiko/build-skiko-awt.sh"
printf 'root="$r/%s/x-%s.module"\n' "$base" "$base" > "$root/extended/window/scripts/publish-native-linux.sh"
printf 'Published as %s.\n' "$base" > "$root/extended/window/docs/notes.md"
printf 'version: %s-dev\n' "$base" > "$root/extended/window/scene/already.yaml"
mkdir -p "$root/extended/compose"
printf '# publishes %s\n' "$base" > "$root/extended/publish-local-all.sh"
printf '# publishes %s\n' "$base" > "$root/extended/compose/publish-local.sh"
git -C "$root" init -q
git -C "$root" add -A
originals="$work/originals"
cp -R "$root" "$originals"

# shellcheck source=../dev-version.sh
source "$extended/dev-version.sh"

echo "dev-version.sh"
saved="$work/saved"
dev_version_apply "$root" "$base" "$saved"

grep -qx "    version: $base-dev" "$root/extended/window/scene/module.yaml" || fail "an Amper module's own version is not -dev"
grep -qx "  - org.thisisthepy.compose.ui:ui:$base-dev" "$root/extended/window/scene/module.yaml" ||
    fail "an Amper module's dependency on the fork's Compose is not -dev"
grep -qx "compose-fork = \"$base-dev\"" "$root/extended/design-systems/libs.versions.toml" || fail "the design systems' catalog is not -dev"
grep -qx "PUBLISHED_AS=\"$base-dev\"" "$root/extended/skiko/build-skiko-awt.sh" || fail "skiko-awt does not publish -dev"
grep -qF "/$base-dev/x-$base-dev.module" "$root/extended/window/scripts/publish-native-linux.sh" || fail "publish-native-linux.sh does not name -dev"
grep -qx "Published as $base." "$root/extended/window/docs/notes.md" || fail "documentation was rewritten"
grep -qx "version: $base-dev" "$root/extended/window/scene/already.yaml" || fail "a -dev version became -dev-dev"
grep -qx "# publishes $base" "$root/extended/publish-local-all.sh" || fail "the running publishing script was rewritten"
grep -qx "# publishes $base" "$root/extended/compose/publish-local.sh" || fail "publish-local.sh was rewritten"

dev_version_restore "$saved" "$root"
diff -r -x .git "$originals" "$root" >/dev/null || fail "the files are not put back as they were"

if [[ $failures -gt 0 ]]; then
    echo "$failures failure(s)" >&2
    exit 1
fi
echo "ok"
