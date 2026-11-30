#!/usr/bin/env bash
# Tests extended/skiko/maven-mirror.init.gradle, the init script skiko's own build runs with, on a
# made-up build that declares Maven Central more than once, as skiko's builds do. Each Central
# becomes the mirror with Central after it, once. Nothing is resolved or built.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
work="$(mktemp -d "${RUNNER_TEMP:-$here}/skiko-mirror-init.XXXXXX")"
trap 'rm -rf "$work"' EXIT
failures=0
fail() { echo "  FAIL: $1" >&2; failures=$((failures + 1)); }

echo "rootProject.name = 'skiko-mirror-init-test'" > "$work/settings.gradle"
cat > "$work/build.gradle" <<'GRADLE'
repositories {
    mavenCentral()
    maven { url = "https://repo1.maven.org/maven2" }
    mavenCentral { name = "CentralAgain" }
}
tasks.register("printRepositories") {
    def lines = repositories.collect { it.url.toString() }
    doLast { lines.each { println("repo: " + it) } }
}
GRADLE

echo "skiko mirror init"
mirror="https://mirror.example/m2"
if ! list="$(COMPOSE_MAVEN_MIRROR="$mirror" "$root/gradlew" -p "$work" -q --no-daemon --offline \
        --init-script "$root/extended/skiko/maven-mirror.init.gradle" printRepositories 2>&1)"; then
    fail "the build fails with the init script:
$(grep -m3 -E 'wrong|Error|Exception' <<< "$list")"
else
    repos="$(sed -n 's/^repo: //p' <<< "$list")"
    [[ "$(grep -c "^$mirror" <<< "$repos")" -eq 3 ]] || fail "each Central is not the mirror once:
$repos"
    [[ "$(grep -cE '^https://repo(1)?\.maven\.(apache\.)?org' <<< "$repos")" -eq 3 ]] ||
        fail "Central is not added back once for each:
$repos"
    [[ "$(head -1 <<< "$repos")" == "$mirror"* ]] || fail "the mirror is not first:
$repos"
fi

if [[ $failures -gt 0 ]]; then
    echo "$failures failed" >&2
    exit 1
fi
echo "ok"
