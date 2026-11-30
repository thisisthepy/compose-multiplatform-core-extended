#!/usr/bin/env bash
# Tests that buildSrc/repos.gradle puts COMPOSE_MAVEN_MIRROR before Maven Central, with a made-up
# project that applies it and prints the repositories it added. Nothing is resolved or built.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
work="$(mktemp -d "${RUNNER_TEMP:-$here}/maven-mirror.XXXXXX")"
trap 'rm -rf "$work"' EXIT
failures=0
fail() { echo "  FAIL: $1" >&2; failures=$((failures + 1)); }

# repos.gradle wants ext.supportRootFolder, the checkout's root, as the build's settings set it.
echo "rootProject.name = 'maven-mirror-test'" > "$work/settings.gradle"
cat > "$work/build.gradle" <<GRADLE
ext.supportRootFolder = new File("$root")
apply from: "$root/buildSrc/repos.gradle"
repos.addMavenRepositories(repositories)
tasks.register("printRepositories") {
    def lines = repositories.collect { it instanceof MavenArtifactRepository ? it.url.toString() : it.name }
    doLast { lines.each { println("repo: " + it) } }
}
GRADLE

repositories_with() { # <mirror value, or - for unset>: the repositories, one per line, in order
    local -a env_args=(env -u COMPOSE_MAVEN_MIRROR)
    [[ "$1" == - ]] || env_args=(env "COMPOSE_MAVEN_MIRROR=$1")
    "${env_args[@]}" "$root/gradlew" -p "$work" -q --no-daemon --offline printRepositories |
        sed -n 's/^repo: //p'
}

index_of() { # <line> <text>: the 1-based line of the first line that starts with <line>, or 0
    awk -v want="$1" 'index($0, want) == 1 { print NR; found = 1; exit } END { if (!found) print 0 }' <<< "$2"
}

echo "maven mirror"

central="https://repo.maven.apache.org/maven2"

unset_list="$(repositories_with -)"
[[ "$(index_of "$central" "$unset_list")" -gt 0 ]] || fail "Maven Central is not in the list:
$unset_list"
grep -q 'mirror.example' <<< "$unset_list" && fail "a mirror is added with the variable unset"

empty_list="$(repositories_with "")"
[[ "$empty_list" == "$unset_list" ]] || fail "an empty variable changes the list:
$empty_list"

one="https://mirror.example/maven2"
one_list="$(repositories_with "$one")"
mirror_at="$(index_of "$one" "$one_list")"
central_at="$(index_of "$central" "$one_list")"
[[ $mirror_at -gt 0 ]] || fail "the mirror is not in the list:
$one_list"
[[ $mirror_at -gt 0 && $mirror_at -lt $central_at ]] || fail "the mirror is not before Maven Central:
$one_list"
# org.spdx's Gradle plugin comes from the Plugin Portal, with or without a mirror, and the
# Portal is no mirror: it is added once for that module, not for the whole list.
portal="https://plugins.gradle.org/m2"
for list in "$unset_list" "$one_list"; do
    [[ "$(grep -c "^$portal" <<< "$list")" -ge 1 ]] || fail "the Plugin Portal is not asked for org.spdx:
$list"
done
# skiko from the local repository stays first: a mirror's skiko root names no mingwX64.
[[ "$(head -1 <<< "$one_list")" == "$(head -1 <<< "$unset_list")" ]] || fail "the mirror is put before the local skiko:
$one_list"

# Several, space or comma separated, in the order given. A URL has a colon, so not ':'.
two="https://mirror.example/a, https://mirror.example/b"
two_list="$(repositories_with "$two")"
a_at="$(index_of "https://mirror.example/a" "$two_list")"
b_at="$(index_of "https://mirror.example/b" "$two_list")"
central_at="$(index_of "$central" "$two_list")"
[[ $a_at -gt 0 && $a_at -lt $b_at && $b_at -lt $central_at ]] || fail "two mirrors are not both before Maven Central, in order:
$two_list"

# What only Google's Maven has is never asked of Central or a mirror: either can answer 429 and
# end the lookup before Google is asked (fork-train-23: core-proto).
grep -qF 'excludeGroup("com.google.testing.platform")' "$root/buildSrc/repos.gradle" ||
    fail "com.google.testing.platform is asked of Central"
# Kotlin's Node.js for the Wasm and JS tests comes from its nodejs.org download repository; asked
# of Central first, a 429 ended the lookup (fork-train-24, Compose Web Chrome Tests).
grep -qF 'excludeGroup("org.nodejs")' "$root/buildSrc/repos.gradle" ||
    fail "org.nodejs is asked of Central"
# The plugin lookup takes the same repositories, the mirror among them, and has no list of its
# own: one that names Central goes there directly (fork-train-23b: kotlin-serialization, 429).
plugin_management() { # settings.gradle's pluginManagement block
    awk '/^pluginManagement \{/ { on = 1 } on { print } on && /^}/ { exit }' "$root/settings.gradle"
}
if [[ ! -f "$root/settings.gradle" ]]; then
    fail "no settings.gradle at $root: the checkout leaves it out"
else
    block="$(plugin_management)"
    grep -qF 'repos.addMavenRepositories(repositories)' <<< "$block" ||
        fail "pluginManagement does not take repos.addMavenRepositories:
$block"
    grep -qE 'mavenCentral|google\(\)|gradlePluginPortal|maven \{|url *=' <<< "$block" &&
        fail "pluginManagement names repositories of its own:
$block"
fi

if [[ $failures -gt 0 ]]; then
    echo "$failures failed" >&2
    exit 1
fi
echo "ok"
