#!/usr/bin/env bash
# Builds skiko's JVM library (skiko-awt) with the AWT switch, and publishes it to the local
# Maven repository as org.thisisthepy.compose.skiko:skiko-awt at this fork's version.
#
# The switch is awt/0001-awt-switch.patch: `Setup.init` sets a Swing look and feel when the
# run-time property `skiko.rendering.laf.global` is true, and a GraalVM image analysis walks
# that branch whatever the property says, which keeps Swing, `UIManager` and the Java toolkit
# in the image. With the patch the branch is behind `AwtSwitch.available`, a constant when the
# image is built with `-Dcompose.awt=false`. Without the property nothing changes.
#
# Only the Kotlin half is built: the natives come from JetBrains' skiko-awt-runtime-* jars at
# 0.156.1, which this does not touch, and the published metadata names them at that version.
# The package names are skiko's own; only the coordinate is this fork's.
#
# Why this fork's group. Everything this fork ships goes out under org.thisisthepy, the
# namespace it can publish to, on one version line (gradle.properties), with the upstream
# version in the POM's description. Compose's desktop modules ask for org.jetbrains.skiko:skiko, which brings JetBrains'
# skiko-awt, so repoint-skiko.py points them at this fork's root and a consumer gets one
# skiko-awt. The metadata carries no capability of JetBrains' coordinate: Amper accepts a
# variant only when its capabilities are exactly the module's own.
#
# It also writes the root, org.thisisthepy.compose.skiko:skiko, that every module of this fork
# depends on (publish-skiko-root.py), and points the published modules at it.
#
# Usage: build-skiko-awt.sh <work-dir> [--clean]
#
# Needs: git, python3, a JDK 17 or 21 in JAVA_HOME.
set -euo pipefail

UPSTREAM="https://github.com/JetBrains/skiko.git"
REVISION="16bca5bed16bb926b6ae62c0a3fd937a7a159690"
# The skiko version the sources are, the coordinate and version this build publishes as (the
# fork's one version line, gradle.properties).
UPSTREAM_VERSION="0.156.1"
PUBLISHED_GROUP="org.thisisthepy.compose.skiko"
PUBLISHED_AS="1.13.0-rc01-ext.2"

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# skiko's own Gradle build asks Maven Central itself; in CI, COMPOSE_MAVEN_MIRROR puts the
# mirror in Central's place first (maven-mirror.init.gradle).
mirror_init=()
if [[ -n "${COMPOSE_MAVEN_MIRROR:-}" ]]; then mirror_init=(--init-script "$HERE/maven-mirror.init.gradle"); fi

die() {
    echo "error: $1" >&2
    shift
    for line in "$@"; do echo "       $line" >&2; done
    exit 1
}

[[ $# -ge 1 ]] || die "no work directory given" "usage: build-skiko-awt.sh <work-dir> [--clean]"
WORK="$1"
shift
[[ "${1:-}" == "--clean" ]] && { rm -rf "$WORK"; shift; }
[[ -z "${1:-}" ]] || die "unknown argument '$1'" "usage: build-skiko-awt.sh <work-dir> [--clean]"
[[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/java" ]] ||
    die "JAVA_HOME does not name a JDK" "skiko's Gradle build needs a JDK 17 or 21."

mkdir -p "$WORK"
checkout="$WORK/skiko"
[[ -d "$checkout/.git" ]] || git clone --quiet --no-checkout "$UPSTREAM" "$checkout"
git -C "$checkout" cat-file -e "$REVISION^{commit}" 2>/dev/null || git -C "$checkout" fetch --quiet origin "$REVISION"
git -C "$checkout" -c advice.detachedHead=false checkout --quiet --force "$REVISION"
git -C "$checkout" clean --quiet -fdx -e skiko/build -e skiko/dependencies -e .gradle
for patch in "$HERE"/awt/*.patch; do
    git -C "$checkout" apply --whitespace=nowarn "$patch" ||
        die "$(basename "$patch") does not apply to skiko $REVISION"
done

# Built as the upstream version, because skiko writes its own version into the dependencies on
# the runtime jars, and those exist only at the upstream version. Built into a repository of
# its own, so that nothing is ever left at JetBrains' coordinates in the local one.
staging="$WORK/staging"
rm -rf "$staging"
(
    cd "$checkout/skiko"
    ./gradlew --no-daemon --quiet ${mirror_init[@]+"${mirror_init[@]}"} publishAwtPublicationToMavenLocal \
        -Pdeploy.version="$UPSTREAM_VERSION" -Pdeploy.release=true \
        "-Dmaven.repo.local=$staging"
)

from="$staging/org/jetbrains/skiko/skiko-awt/$UPSTREAM_VERSION"
[[ -d "$from" ]] || die "no $from after the build"
base="$HOME/.m2/repository/$(tr . / <<< "$PUBLISHED_GROUP")/skiko-awt"
rm -rf "${base:?}/$PUBLISHED_AS"
mkdir -p "$base/$PUBLISHED_AS"
python3 "$HERE/republish-skiko-awt.py" "$from" "$base/$PUBLISHED_AS" \
    "$UPSTREAM_VERSION" "$PUBLISHED_GROUP" "$PUBLISHED_AS"
# The root a consumer resolves skiko through: this jar on the desktop, JetBrains' klibs on the
# other targets (publish-skiko-root.py). JetBrains' root files come from Maven Central, or the
# mirror the build names.
central="${COMPOSE_MAVEN_MIRROR:-https://repo1.maven.org/maven2}/org/jetbrains/skiko/skiko/$UPSTREAM_VERSION"
root="$WORK/skiko-root"
rm -rf "$root"
mkdir -p "$root"
for suffix in .module .pom .jar -sources.jar; do
    file="skiko-$UPSTREAM_VERSION$suffix"
    curl -fsSL --retry 3 -o "$root/$file" "$central/$file" || die "could not download $central/$file"
done
python3 "$HERE/publish-skiko-root.py" "$root" "$HOME/.m2/repository" "$UPSTREAM_VERSION" "$PUBLISHED_AS"
# Compose's modules were published before this, in step 1 of publish-local-all.sh.
python3 "$HERE/repoint-skiko.py" "$HOME/.m2/repository"
rm -rf "$staging"

jar="$base/$PUBLISHED_AS/skiko-awt-$PUBLISHED_AS.jar"
[[ -f "$jar" ]] || die "no $jar after the build"
echo "published $jar"
