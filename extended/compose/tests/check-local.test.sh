#!/usr/bin/env bash
# Tests check-local.py and publish-local.sh --list against made-up repositories, with no build.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
compose="$(cd "$here/.." && pwd)"
work="$(mktemp -d "${RUNNER_TEMP:-$here}/check-local.XXXXXX")"
trap 'rm -rf "$work"' EXIT
failures=0
fail() { echo "  FAIL: $1" >&2; failures=$((failures + 1)); }

module() { # <repo> <group path> <artifact> <version> <json dependencies>
    mkdir -p "$1/$2/$3/$4"
    printf '{"variants":[{"name":"a","dependencies":[%s]}]}\n' "$5" > "$1/$2/$3/$4/$3-$4.module"
}
dep() { printf '{"group":"%s","module":"%s","version":{"requires":"%s"}}' "$1" "$2" "$3"; }

echo "check-local.py"

# The made-up repositories hold 1.11.1-ext.1, which gradle.properties does not name.
check() { python3 -I "$compose/check-local.py" --version 1.11.1-ext.1 "$@"; }

good="$work/good"
module "$good" org/thisisthepy/compose/ui ui 1.11.1-ext.1 \
    "$(dep org.thisisthepy.compose.ui ui-util 1.11.1-ext.1),$(dep org.jetbrains.compose.runtime runtime 1.11.1)"
module "$good" org/thisisthepy/compose/ui ui-util 1.11.1-ext.1 ""
check "$good" >/dev/null || fail "a complete repository is reported as broken"

missing="$work/missing"
module "$missing" org/thisisthepy/compose/ui ui 1.11.1-ext.1 "$(dep org.thisisthepy.compose.ui ui-text 1.11.1-ext.1)"
out="$(check "$missing" || true)"
grep -q "ui-text:1.11.1-ext.1 is not published" <<< "$out" || fail "a sibling nobody published is not reported"

jetbrains="$work/jetbrains"
module "$jetbrains" org/thisisthepy/compose/ui ui 1.11.1-ext.1 "$(dep org.jetbrains.compose.ui ui-graphics 1.11.1)"
out="$(check "$jetbrains" || true)"
grep -q "JetBrains' copy of a module this fork publishes" <<< "$out" || fail "a dependency on JetBrains' Compose UI is not reported"

shadow="$work/shadow"
module "$shadow" org/thisisthepy/compose/ui ui 1.11.1-ext.1 ""
mkdir -p "$shadow/org/jetbrains/compose/ui/ui/1.11.1-ext.1"
out="$(check "$shadow" || true)"
grep -q "fork version at JetBrains' coordinates" <<< "$out" || fail "a fork version under org.jetbrains.compose is not reported"

check "$work/empty" >/dev/null 2>&1 && fail "an empty repository passes"

# A root lists a variant for every target the build configured; a dependency of a target that
# was not built here (ui-uikit, iOS only) is not one a consumer of the built targets reaches.
roots="$work/roots"
mkdir -p "$roots/org/thisisthepy/compose/ui/ui/1.11.1-ext.1" "$roots/org/thisisthepy/compose/ui/ui-linuxx64/1.11.1-ext.1"
printf '{"variants":[{"name":"linuxX64ApiElements-published","dependencies":[]},{"name":"iosArm64ApiElements-published","dependencies":[%s]}]}\n' \
    "$(dep org.thisisthepy.compose.ui ui-uikit 1.11.1-ext.1)" > "$roots/org/thisisthepy/compose/ui/ui/1.11.1-ext.1/ui-1.11.1-ext.1.module"
printf '{"variants":[{"name":"linuxX64ApiElements-published","dependencies":[]}]}\n' > "$roots/org/thisisthepy/compose/ui/ui-linuxx64/1.11.1-ext.1/ui-linuxx64-1.11.1-ext.1.module"
printf '<project><dependencyManagement><dependencies><dependency><groupId>org.thisisthepy.compose.ui</groupId><artifactId>ui-tooling</artifactId><version>1.11.1-ext.1</version></dependency></dependencies></dependencyManagement></project>\n' \
    > "$roots/org/thisisthepy/compose/ui/ui/1.11.1-ext.1/ui-1.11.1-ext.1.pom"
check "$roots" >/dev/null || fail "an unbuilt target's dependency or a managed version is reported as missing"
printf '{"variants":[{"name":"linuxX64ApiElements-published","dependencies":[%s]}]}\n' "$(dep org.thisisthepy.compose.ui ui-text 1.11.1-ext.1)" \
    > "$roots/org/thisisthepy/compose/ui/ui-linuxx64/1.11.1-ext.1/ui-linuxx64-1.11.1-ext.1.module"
out="$(check "$roots" || true)"
grep -q "ui-text:1.11.1-ext.1 is not published" <<< "$out" || fail "a built target's missing dependency is not reported"

# A jar of this fork that keeps its license where Google's jar of the same library keeps its own
# (META-INF/androidx/...): the two land on one classpath (a fork module that redirects to
# androidx depends on Google's), and ProGuard and an uber jar meet the same entry twice.
jar_with() { # <repo> <group path> <artifact> <version> <entry>
    local dir="$1/$2/$3/$4"
    mkdir -p "$dir"
    python3 -I -c 'import sys, zipfile; z = zipfile.ZipFile(sys.argv[1], "w"); z.writestr(sys.argv[2], "license"); z.close()' \
        "$dir/$3-$4.jar" "$5"
}
licenses="$work/licenses"
module "$licenses" org/thisisthepy/compose/runtime runtime-desktop 1.11.1-ext.1 ""
jar_with "$licenses" org/thisisthepy/compose/runtime runtime-desktop 1.11.1-ext.1 META-INF/org/thisisthepy/compose/runtime/runtime/LICENSE.txt
check "$licenses" >/dev/null || fail "a license under the fork's own path is reported"
jar_with "$licenses" org/thisisthepy/compose/runtime runtime-desktop 1.11.1-ext.1 META-INF/androidx/compose/runtime/runtime/LICENSE.txt
out="$(check "$licenses" || true)"
grep -q "META-INF/androidx/compose/runtime/runtime/LICENSE.txt, where androidx's own jar" <<< "$out" || fail "a license at androidx's path is not reported"

# Only the version being checked counts: an older version left in the repository is not what
# publish-local.sh just published (compose-rust #1161: 1824 lines for old 1.11.x-ext versions).
older="$work/older"
module "$older" org/thisisthepy/compose/runtime runtime-desktop 1.11.1-ext.1 ""
jar_with "$older" org/thisisthepy/compose/runtime runtime-desktop 1.11.1-ext.1 META-INF/androidx/compose/runtime/runtime/LICENSE.txt
module "$older" org/thisisthepy/compose/ui ui 1.11.1-ext.1 "$(dep org.thisisthepy.compose.ui ui-text 1.11.1-ext.1)"
mkdir -p "$older/org/jetbrains/compose/ui/ui/1.11.1-ext.1"
module "$older" org/thisisthepy/compose/ui ui 1.13.0-rc01-ext.1 ""
python3 -I "$compose/check-local.py" --version 1.13.0-rc01-ext.1 "$older" >/dev/null || fail "an older version's leftovers fail the version checked"
out="$(python3 -I "$compose/check-local.py" --version 1.11.1-ext.1 "$older" || true)"
grep -q "META-INF/androidx/" <<< "$out" || fail "the version checked is not checked"
# Without --version, the versions gradle.properties publishes are the ones checked.
current="$(sed -n 's/^jetbrains\.publication\.version\.COMPOSE=//p' "$compose/../../gradle.properties")"
[[ -n "$current" ]] || fail "gradle.properties names no Compose version"
module "$older" org/thisisthepy/compose/ui ui-util "$current" ""
python3 -I "$compose/check-local.py" "$older" >/dev/null || fail "without --version, an older version's leftovers fail the check"
python3 -I "$compose/check-local.py" "$work/older-only" >/dev/null 2>&1 && fail "a repository without the current version passes"
mkdir -p "$work/older-only"
module "$work/older-only" org/thisisthepy/compose/ui ui 1.11.1-ext.1 ""
python3 -I "$compose/check-local.py" "$work/older-only" >/dev/null 2>&1 && fail "a repository holding only an older version passes"

# A --dev run publishes at <version>-dev and nothing at the version gradle.properties names, so
# the check passes only when it is told the version (fork run 49153834374: "nothing is published
# under ... at 1.13.0-rc01-ext.3" after a complete -dev publish). publish-local-all.sh tells it.
dev_only="$work/dev-only"
module "$dev_only" org/thisisthepy/compose/ui ui "$current-dev" ""
python3 -I "$compose/check-local.py" --version "$current-dev" "$dev_only" >/dev/null || fail "a repository holding only the -dev version fails when that version is the one checked"
python3 -I "$compose/check-local.py" "$dev_only" >/dev/null 2>&1 && fail "a repository holding only the -dev version passes for the version gradle.properties names"
grep -qxF 'python3 "$here/compose/check-local.py" --version "$version" --targets "android $targets"' "$compose/../publish-local-all.sh" ||
    fail "publish-local-all.sh does not tell check-local.py the version and the targets it published"

# Every Compose run on the roots host republishes the roots, so each one configures every platform
# group: the mingwX64 run once asked for no JavaScript or Wasm and rewrote the roots without them
# (b-re-w run 49177647643). And the roots are checked before the design systems consume them.
all="$compose/../publish-local-all.sh"
[[ "$(grep -c 'publish-local.sh" ${roots_args\[@\]+"${roots_args\[@\]}"}' "$all")" -eq 2 ]] ||
    fail "publish-local-all.sh does not pass the roots arguments to both Compose runs"
grep -qxF 'if [[ $full_host -eq 1 ]]; then roots_args=(--all-roots); fi' "$all" ||
    fail "publish-local-all.sh does not configure every root on the roots host"
[[ "$(grep -c 'check-local.py" --version "$version" --targets "android $targets"' "$all")" -eq 2 ]] ||
    fail "publish-local-all.sh does not check the roots right after the Compose runs"

# With --targets, every root of the libraries published for every target lists each target
# named, and a target a root lists has its own module beside it. The Mac's roots once listed
# no js, wasmJs or iOS variant, because its build had not configured them, and nothing said so
# until a consumer's shared source set could not see the library.
root_of() { # <repo> <group path> <artifact> <target>...
    local repo="$1" path="$2" artifact="$3" variants="" target
    shift 3
    for target in "$@"; do
        local suffix
        suffix="$(tr '[:upper:]' '[:lower:]' <<< "$target")"
        [[ "$target" == wasmJs ]] && suffix="wasm-js"
        variants="${variants:+$variants,}$(printf '{"name":"%sApiElements-published","available-at":{"module":"%s-%s"}}' "$target" "$artifact" "$suffix")"
        mkdir -p "$repo/$path/$artifact-$suffix/1.11.1-ext.1"
        printf '{"variants":[]}\n' > "$repo/$path/$artifact-$suffix/1.11.1-ext.1/$artifact-$suffix-1.11.1-ext.1.module"
    done
    mkdir -p "$repo/$path/$artifact/1.11.1-ext.1"
    printf '{"variants":[{"name":"metadataApiElements"},%s]}\n' "$variants" > "$repo/$path/$artifact/1.11.1-ext.1/$artifact-1.11.1-ext.1.module"
}
every_root() { # <repo> <target>...
    local repo="$1" pair
    shift
    for pair in runtime/runtime ui/ui foundation/foundation animation/animation material3/material3; do
        root_of "$repo" "org/thisisthepy/compose/${pair%/*}" "${pair#*/}" "$@"
    done
}
wanted="desktop android js wasmJs iosArm64 iosSimulatorArm64 macosArm64"
full="$work/full"
# shellcheck disable=SC2086
every_root "$full" $wanted
check --targets "$wanted" "$full" >/dev/null || fail "roots that list every target named are reported as broken"
narrow="$work/narrow"
every_root "$narrow" desktop android macosArm64
check "$narrow" >/dev/null || fail "without --targets, a root with fewer targets is reported"
out="$(check --targets "$wanted" "$narrow" || true)"
for target in js wasmjs iosarm64 iossimulatorarm64; do
    grep -q "runtime-1.11.1-ext.1.module lists no $target variant" <<< "$out" || fail "a root with no $target variant is not reported"
done
grep -q "lists no desktop variant" <<< "$out" && fail "a target the root lists is reported as missing"
unbuilt="$work/unbuilt"
# shellcheck disable=SC2086
every_root "$unbuilt" $wanted
rm -r "$unbuilt/org/thisisthepy/compose/ui/ui-wasm-js"
out="$(check --targets "$wanted" "$unbuilt" || true)"
grep -q "org.thisisthepy.compose.ui:ui-wasm-js:1.11.1-ext.1 is not published, the wasmjs variant" <<< "$out" ||
    fail "a target a root lists and nobody published is not reported"
rootless="$work/rootless"
# shellcheck disable=SC2086
every_root "$rootless" $wanted
rm -r "$rootless/org/thisisthepy/compose/material3/material3"
out="$(check --targets "$wanted" "$rootless" || true)"
grep -q "org.thisisthepy.compose.material3:material3:1.11.1-ext.1 has no root" <<< "$out" || fail "a library with no root is not reported"

echo "publish-local.sh --list"

tasks="$("$compose/publish-local.sh" --list macosArm64)"
grep -qx ':compose:ui:ui:publishMacosArm64PublicationToMavenLocal' <<< "$tasks" || fail "macosArm64 does not publish ui for its target"
grep -qx '?:compose:ui:ui:publishKotlinMultiplatformDecoratedPublicationToMavenLocal' <<< "$tasks" || fail "the root of ui is not asked for"
grep -qx '?:compose:runtime:runtime:publishAndroidPublicationToMavenLocal' <<< "$tasks" || fail "the Android redirect the runtime's root names is not asked for"
grep -qx ':compose:runtime:runtime:publishMacosArm64PublicationToMavenLocal' <<< "$tasks" || fail "the runtime stub the modules name is not published"
desktop="$("$compose/publish-local.sh" --list desktop)"
grep -qx ':compose:desktop:desktop:publishJvmmacos-arm64PublicationToMavenLocal' <<< "$desktop" || fail "the desktop module's macOS jar is not published"
grep -qx ':compose:ui:ui-test-junit4:publishDesktopPublicationToMavenLocal' <<< "$desktop" || fail "ui-test-junit4 is not published for the desktop"
grep -qx ':compose:ui:ui-skiko:publishDesktopPublicationToMavenLocal' <<< "$desktop" || fail "ui-skiko, which ui names, is not published for the desktop"
grep -qx ':compose:material3:material3-ripple:publishDesktopPublicationToMavenLocal' <<< "$desktop" || fail "material3-ripple, which material3 names, is not published for the desktop"
for module in ui-tooling ui-tooling-data; do
    grep -qx ":compose:ui:$module:publishDesktopPublicationToMavenLocal" <<< "$desktop" || fail "$module, which the desktop preview runs on, is not published for the desktop"
    grep -qx "?:compose:ui:$module:publishKotlinMultiplatformPublicationToMavenLocal" <<< "$desktop" || fail "the root of $module is not asked for"
    grep -qx "?:compose:ui:$module:publishAndroidPublicationToMavenLocal" <<< "$desktop" || fail "the Android redirect of $module is not asked for"
done
desktop_all="$("$compose/publish-local.sh" --list --all-modules desktop)"
! grep -qE '^\??:(annotation|collection|lifecycle|savedstate|navigationevent|window):' <<< "$desktop_all" || fail "a module upstream dropped for Google's androidx artifacts is published"

# A root names every target its run configured (--all-roots), so the run that publishes it also
# publishes the module for each of them: material and ui-test once had a root for every target
# and a module for the desktop alone (b-re-w run 49192019201).
plain="$("$compose/publish-local.sh" --list macosArm64 js)"
! grep -qE ':compose:(material:material|ui:ui-test):publish(MacosArm64|Js)Publication' <<< "$plain" ||
    fail "without --all-roots, material or ui-test is published for a target other than the desktop"
rooted="$("$compose/publish-local.sh" --list --all-roots macosArm64 iosArm64 js wasmJs linuxX64 mingwX64)"
for target in MacosArm64 IosArm64 Js WasmJs LinuxX64 MingwX64; do
    for module in compose:material:material compose:ui:ui-test; do
        grep -qx "?:$module:publish${target}PublicationToMavenLocal" <<< "$rooted" ||
            fail "--all-roots does not publish $module for $target, whose variant its root lists"
    done
done
tvos_rooted="$("$compose/publish-local.sh" --list --all-roots tvosArm64)"
! grep -q 'material:material:publishTvos' <<< "$tvos_rooted" || fail "material is published for tvOS, which upstream does not"

# --ui-test is for an application that runs its UI tests natively. Its task is not optional, so a
# target that lost the library fails the publication and not the application's build.
ui_test="$("$compose/publish-local.sh" --list --ui-test macosArm64 linuxX64 linuxArm64 mingwX64 tvosArm64)"
for target in MacosArm64 LinuxX64 LinuxArm64 MingwX64; do
    grep -qx ":compose:ui:ui-test:publish${target}PublicationToMavenLocal" <<< "$ui_test" ||
        fail "--ui-test does not publish ui-test for $target"
done
grep -qx '?:compose:ui:ui-test:publishKotlinMultiplatformDecoratedPublicationToMavenLocal' <<< "$ui_test" || fail "--ui-test does not ask for the root of ui-test"
! grep -q 'ui-test:publishTvos' <<< "$ui_test" || fail "--ui-test publishes ui-test for tvOS, which it is not built for"
without="$("$compose/publish-local.sh" --list macosArm64 linuxX64 linuxArm64 mingwX64)"
! grep -q 'ui:ui-test:' <<< "$without" || fail "ui-test is published for a native target that did not ask for it"

ios="$("$compose/publish-local.sh" --list --all-modules iosArm64 js wasmJs)"
grep -qx '?:compose:ui:ui:publishIosArm64PublicationToMavenLocal' <<< "$ios" || fail "iosArm64 does not publish ui for its target"
grep -qx '?:compose:ui:ui-uikit:publishIosArm64PublicationToMavenLocal' <<< "$ios" || fail "iosArm64 does not publish ui-uikit"
grep -qx '?:compose:ui:ui:publishJsPublicationToMavenLocal' <<< "$ios" || fail "js does not publish ui"
grep -qx '?:compose:ui:ui:publishWasmJsPublicationToMavenLocal' <<< "$ios" || fail "wasmJs does not publish ui"
grep -qx '?:compose:ui:ui-skiko:publishIosArm64PublicationToMavenLocal' <<< "$ios" || fail "ui-skiko is not published for iOS"
grep -qx '?:navigation:navigation-compose:publishWasmJsPublicationToMavenLocal' <<< "$ios" || fail "navigation-compose is not published for the web"
grep -qx '?:compose:material3:adaptive:adaptive:publishJsPublicationToMavenLocal' <<< "$ios" || fail "adaptive is not published for the web"
tvos="$("$compose/publish-local.sh" --list --all-modules tvosArm64 watchosArm32)"
grep -qx '?:compose:runtime:runtime:publishTvosArm64PublicationToMavenLocal' <<< "$tvos" || fail "the runtime is not published for tvOS"
! grep -q 'ui:ui:publishTvos' <<< "$tvos" || fail "ui is published for tvOS, which upstream does not"
linux="$("$compose/publish-local.sh" --list --all-modules linuxX64 mingwX64)"
grep -qx ':compose:ui:ui-skiko:publishLinuxX64PublicationToMavenLocal' <<< "$linux" || fail "ui-skiko is not published for Linux"
grep -qx ':compose:material3:material3-ripple:publishMingwX64PublicationToMavenLocal' <<< "$linux" || fail "material3-ripple is not published for mingwX64"
! grep -q 'adaptive' <<< "$linux" || fail "the adaptive family is published for Linux, which upstream does not"

if [[ "$failures" -eq 0 ]]; then echo "  ok"; else exit 1; fi
