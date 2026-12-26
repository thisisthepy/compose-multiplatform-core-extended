#!/usr/bin/env bash
# Tests republish-skiko-awt.py, publish-skiko-root.py and repoint-skiko.py against a made-up repository, with no build.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
skiko="$(cd "$here/.." && pwd)"
work="$(mktemp -d "${RUNNER_TEMP:-$here}/republish-skiko-awt.XXXXXX")"
trap 'rm -rf "$work"' EXIT
failures=0
fail() { echo "  FAIL: $1" >&2; failures=$((failures + 1)); }
V=1.11.1-ext.2

up="$work/up"
mkdir -p "$up"
echo jar > "$up/skiko-awt-0.144.6.jar"
echo sha > "$up/skiko-awt-0.144.6.jar.sha1"
cat > "$up/skiko-awt-0.144.6.pom" <<'XML'
<project><groupId>org.jetbrains.skiko</groupId><artifactId>skiko-awt</artifactId><version>0.144.6</version><dependencies><dependency>
  <groupId>org.jetbrains.skiko</groupId>
  <artifactId>skiko-awt-runtime-macos-arm64</artifactId>
  <version>0.144.6</version>
</dependency></dependencies></project>
XML
cat > "$up/skiko-awt-0.144.6.module" <<'JSON'
{"component":{"url":"../../skiko/0.144.6/skiko-0.144.6.module","group":"org.jetbrains.skiko","module":"skiko-awt","version":"0.144.6"},
 "variants":[
  {"name":"awtApiElements-published","files":[{"name":"skiko-awt-0.144.6.jar","url":"skiko-awt-0.144.6.jar"}],
   "capabilities":[{"group":"org.jetbrains.skiko","name":"skiko-awt","version":"0.144.6"}]},
  {"name":"awtRuntimeElements-published","files":[{"name":"skiko-awt-0.144.6.jar","url":"skiko-awt-0.144.6.jar"}],
   "dependencies":[{"group":"org.jetbrains.skiko","module":"skiko-awt-runtime-macos-arm64","version":{"requires":"0.144.6"}}]}]}
JSON

echo "republish-skiko-awt.py"
out="$work/out"
python3 -I "$skiko/republish-skiko-awt.py" "$up" "$out" 0.144.6 org.thisisthepy.compose.skiko $V || fail "a complete input is refused"
python3 -I - "$out/skiko-awt-$V.module" <<'PY' || fail "every variant must declare exactly its own capability"
import json, sys
m = json.load(open(sys.argv[1]))
assert m["component"] == {"group": "org.thisisthepy.compose.skiko", "module": "skiko-awt", "version": "1.11.1-ext.2"}, m["component"]
assert len(m["variants"]) == 2
own = [{"group": "org.thisisthepy.compose.skiko", "name": "skiko-awt", "version": "1.11.1-ext.2"}]
for v in m["variants"]:
    assert v["capabilities"] == own, v
runtime = m["variants"][1]["dependencies"][0]
assert runtime["group"] == "org.jetbrains.skiko" and runtime["version"]["requires"] == "0.144.6", runtime
PY
python3 -I - "$out/skiko-awt-$V.module" <<'PY' || fail "the natives must not bring JetBrains' skiko-awt back"
import json, sys
runtime = json.load(open(sys.argv[1]))["variants"][1]["dependencies"][0]
assert {"group": "org.jetbrains.skiko", "module": "skiko-awt"} in runtime.get("excludes", []), runtime
PY
python3 -I - "$out/skiko-awt-$V.pom" <<'PY' || fail "the pom's natives must exclude JetBrains' skiko-awt"
import re, sys
t = open(sys.argv[1]).read()
assert re.search(r"<artifactId>skiko-awt-runtime-macos-arm64</artifactId>\s*<version>0.144.6</version>\s*<exclusions>\s*<exclusion>\s*<groupId>org.jetbrains.skiko</groupId>\s*<artifactId>skiko-awt</artifactId>", t), t
PY
python3 -I "$skiko/republish-skiko-awt.py" "$up" "$work/x" 0.144.6 g $V extra > /dev/null 2>&1 && fail "the retired capability-version argument is accepted"

echo "publish-skiko-root.py"
repo="$work/m2"
cat > "$up/skiko-0.144.6.module" <<'JSON'
{"component":{"group":"org.jetbrains.skiko","module":"skiko","version":"0.144.6"},"variants":[
 {"name":"metadataApiElements","attributes":{"org.gradle.usage":"kotlin-metadata"},"files":[{"name":"skiko-metadata-0.144.6.jar","url":"skiko-0.144.6.jar","size":1,"sha1":"0"}]},
 {"name":"awtApiElements-published","attributes":{},"available-at":{"url":"../../skiko-awt/0.144.6/skiko-awt-0.144.6.module","group":"org.jetbrains.skiko","module":"skiko-awt","version":"0.144.6"}},
 {"name":"awtRuntimeElements-published","attributes":{},"available-at":{"url":"../../skiko-awt/0.144.6/skiko-awt-0.144.6.module","group":"org.jetbrains.skiko","module":"skiko-awt","version":"0.144.6"}},
 {"name":"linuxX64ApiElements-published","attributes":{"org.jetbrains.kotlin.native.target":"linux_x64"},"available-at":{"url":"../../skiko-linuxx64/0.144.6/skiko-linuxx64-0.144.6.module","group":"org.jetbrains.skiko","module":"skiko-linuxx64","version":"0.144.6"}}]}
JSON
echo '<project><groupId>org.jetbrains.skiko</groupId><artifactId>skiko</artifactId><version>0.144.6</version></project>' > "$up/skiko-0.144.6.pom"
echo sources > "$up/skiko-0.144.6-sources.jar"
# metadata_jar <path> <variants json> <source sets json>
metadata_jar() {
    python3 -I - "$@" <<'PY'
import json, sys, zipfile
with zipfile.ZipFile(sys.argv[1], "w") as jar:
    jar.writestr("META-INF/kotlin-project-structure-metadata.json", json.dumps(
        {"projectStructure": {"variants": json.loads(sys.argv[2]), "sourceSets": json.loads(sys.argv[3])}}))
    jar.writestr("commonMain/default/manifest", "kept")
PY
}
metadata_jar "$up/skiko-0.144.6.jar" '[{"name":"linuxX64ApiElements","sourceSet":["linuxMain","nativeMain","commonMain"]}]' '[]'
python3 -I "$skiko/publish-skiko-root.py" "$up" "$repo" 0.144.6 $V > /dev/null || fail "a complete root is refused"
root="$repo/org/thisisthepy/compose/skiko/skiko/$V"
python3 -I - "$root/skiko-$V" <<'PY' || fail "the root must send each target to the module that has it"
import hashlib, json, os, sys, zipfile
stem = sys.argv[1]
m = json.load(open(stem + ".module"))
fork = "org.thisisthepy.compose.skiko"
assert m["component"] == {"group": fork, "module": "skiko", "version": "1.11.1-ext.2"}, m["component"]
at = {v["name"]: v.get("available-at") for v in m["variants"]}
for name in ("awtApiElements-published", "awtRuntimeElements-published"):
    assert (at[name]["group"], at[name]["module"], at[name]["version"]) == (fork, "skiko-awt", "1.11.1-ext.2"), at[name]
mingw = at["mingwX64ApiElements-published"]
assert (mingw["group"], mingw["module"]) == (fork, "skiko-mingwx64"), mingw
linux = at["linuxX64ApiElements-published"]
assert (linux["group"], linux["module"], linux["version"]) == ("org.jetbrains.skiko", "skiko-linuxx64", "0.144.6"), linux
repo = stem.split("/org/thisisthepy/")[0]
assert os.path.normpath(os.path.join(os.path.dirname(stem), linux["url"])) == os.path.normpath(
    repo + "/org/jetbrains/skiko/skiko-linuxx64/0.144.6/skiko-linuxx64-0.144.6.module"), linux
targets = {v["name"]: v["attributes"].get("org.jetbrains.kotlin.native.target") for v in m["variants"]}
assert targets["mingwX64ApiElements-published"] == "mingw_x64" and targets["linuxX64ApiElements-published"] == "linux_x64", targets
data = open(stem + ".jar", "rb").read()
entry = m["variants"][0]["files"][0]
assert entry["url"] == os.path.basename(stem) + ".jar" and entry["size"] == len(data) and entry["sha1"] == hashlib.sha1(data).hexdigest(), entry
with zipfile.ZipFile(stem + ".jar") as jar:
    s = json.loads(jar.read("META-INF/kotlin-project-structure-metadata.json"))["projectStructure"]
    assert jar.read("commonMain/default/manifest") == b"kept"
assert {v["name"]: v["sourceSet"] for v in s["variants"]}["mingwX64ApiElements"] == ["nativeMain", "commonMain"], s
assert "<groupId>org.thisisthepy.compose.skiko</groupId>" in open(stem + ".pom").read()
PY

echo "repoint-skiko.py"
ui="$repo/org/thisisthepy/compose/ui/ui-desktop/$V"
native="$repo/org/thisisthepy/compose/ui/ui-linuxx64/$V"
mkdir -p "$ui" "$native"
cat > "$ui/ui-desktop-$V.module" <<JSON
{"variants":[{"name":"desktopApiElements-published","dependencies":[
  {"group":"org.jetbrains.skiko","module":"skiko","version":{"requires":"0.144.6"}},
  {"group":"org.thisisthepy.compose.ui","module":"ui-util","version":{"requires":"$V"}}]}]}
JSON
# As Gradle writes it: the module names skiko's root, the POM skiko-awt itself, beside the
# natives, which stay JetBrains'.
cat > "$ui/ui-desktop-$V.pom" <<XML
<project><dependencies><dependency>
  <groupId>org.jetbrains.skiko</groupId>
  <artifactId>skiko-awt</artifactId>
  <version>0.144.6</version>
</dependency><dependency>
  <groupId>org.jetbrains.skiko</groupId>
  <artifactId>skiko-awt-runtime-macos-arm64</artifactId>
  <version>0.144.6</version>
</dependency></dependencies></project>
XML
cp "$ui/ui-desktop-$V.module" "$native/ui-linuxx64-$V.module"
# Gradle names a target's own module in its POM.
sed 's/>skiko-awt</>skiko-linuxx64</' "$ui/ui-desktop-$V.pom" > "$native/ui-linuxx64-$V.pom"
# republish-skiko-mingw.py has pointed the .module at skiko-mingwx64 before this.
mingw="$repo/org/thisisthepy/compose/ui/ui-mingwx64/$V"
mkdir -p "$mingw"
cat > "$mingw/ui-mingwx64-$V.module" <<JSON
{"variants":[{"name":"mingwX64ApiElements-published","dependencies":[
  {"group":"org.thisisthepy.compose.skiko","module":"skiko-mingwx64","version":{"requires":"$V"}}]}]}
JSON
sed 's/>skiko-awt</>skiko-mingwx64</' "$ui/ui-desktop-$V.pom" > "$mingw/ui-mingwx64-$V.pom"
# A root: its shared variant and the project structure in its jar both name skiko.
shared="$repo/org/thisisthepy/compose/ui/ui/$V"
mkdir -p "$shared"
cat > "$shared/ui-$V.module" <<JSON
{"variants":[{"name":"metadataApiElements","attributes":{"org.gradle.usage":"kotlin-metadata"},
  "dependencies":[{"group":"org.jetbrains.skiko","module":"skiko","version":{"requires":"0.144.6"}}],
  "files":[{"name":"ui-metadata-$V.jar","url":"ui-$V.jar","size":1,"sha1":"0"}]}]}
JSON
metadata_jar "$shared/ui-$V.jar" '[]' '[{"name":"skikoMain","moduleDependency":["org.jetbrains.skiko:skiko","a:b"]}]'
echo stale > "$shared/ui-$V.jar.sha1"
# An older release beside it, whose version has no skiko root.
older="$repo/org/thisisthepy/compose/ui/ui-desktop/1.11.1-ext.1"
mkdir -p "$older"
cp "$ui/ui-desktop-$V.module" "$older/ui-desktop-1.11.1-ext.1.module"
# A desktop module published before the root names the fork's skiko-awt already.
earlier="$repo/org/thisisthepy/compose/ui/ui-text-desktop/$V"
mkdir -p "$earlier"
sed 's/"org.jetbrains.skiko","module":"skiko"/"org.thisisthepy.compose.skiko","module":"skiko-awt"/' \
    "$ui/ui-desktop-$V.module" > "$earlier/ui-text-desktop-$V.module"
grep -q '"skiko-awt"' "$earlier/ui-text-desktop-$V.module" || fail "the earlier desktop module was not made"
# The desktop module of a target (desktop-jvm-macos-arm64) names the natives directly.
jvm="$repo/org/thisisthepy/compose/desktop/desktop-jvm-macos-arm64/$V"
mkdir -p "$jvm"
cat > "$jvm/desktop-jvm-macos-arm64-$V.module" <<JSON
{"variants":[{"name":"jvmmacos-arm64RuntimeElements-published","dependencies":[
  {"group":"org.jetbrains.skiko","module":"skiko-awt-runtime-macos-arm64","version":{"requires":"0.144.6"}},
  {"group":"org.thisisthepy.compose.desktop","module":"desktop","version":{"requires":"$V"}}]}]}
JSON
cat > "$jvm/desktop-jvm-macos-arm64-$V.pom" <<XML
<project><dependencies><dependency>
  <groupId>org.jetbrains.skiko</groupId>
  <artifactId>skiko-awt-runtime-macos-arm64</artifactId>
  <version>0.144.6</version>
</dependency></dependencies></project>
XML
python3 -I "$skiko/repoint-skiko.py" "$repo" --require > /dev/null || fail "a repository with a desktop module is refused"
python3 -I - "$ui/ui-desktop-$V.module" <<'PY' || fail "the desktop module must depend on the fork's skiko root"
import json, sys
deps = json.load(open(sys.argv[1]))["variants"][0]["dependencies"]
assert deps[0] == {"group": "org.thisisthepy.compose.skiko", "module": "skiko", "version": {"requires": "1.11.1-ext.2"}}, deps[0]
assert deps[1]["module"] == "ui-util"
PY
python3 -I - "$ui/ui-desktop-$V.pom" <<'PY' || fail "the desktop pom must depend on the fork's skiko-awt"
import re, sys
t = open(sys.argv[1]).read()
assert "<artifactId>skiko-awt</artifactId>\n  <version>0.144.6" not in t, t
assert re.search(r"<groupId>org.jetbrains.skiko</groupId>\s*<artifactId>skiko-awt-runtime-macos-arm64</artifactId>\s*<version>0.144.6</version>", t), t
assert re.search(r"<groupId>org.thisisthepy.compose.skiko</groupId>\s*<artifactId>skiko-awt</artifactId>\s*<version>1.11.1-ext.2</version>", t), t
PY
python3 -I - "$jvm/desktop-jvm-macos-arm64-$V.module" "$ui/ui-desktop-$V.pom" "$jvm/desktop-jvm-macos-arm64-$V.pom" <<'PY' || fail "a dependency on the natives must exclude JetBrains' skiko-awt"
import json, re, sys
deps = json.load(open(sys.argv[1]))["variants"][0]["dependencies"]
assert deps[0]["module"] == "skiko-awt-runtime-macos-arm64" and deps[0]["group"] == "org.jetbrains.skiko", deps[0]
assert {"group": "org.jetbrains.skiko", "module": "skiko-awt"} in deps[0].get("excludes", []), deps[0]
assert "excludes" not in deps[1], deps[1]
for pom in sys.argv[2:]:
    t = open(pom).read()
    assert re.search(r"<artifactId>skiko-awt-runtime-macos-arm64</artifactId>\s*<version>0.144.6</version>\s*<exclusions>\s*<exclusion>\s*<groupId>org.jetbrains.skiko</groupId>\s*<artifactId>skiko-awt</artifactId>", t), (pom, t)
PY
python3 -I - "$native/ui-linuxx64-$V" "$mingw/ui-mingwx64-$V" "$shared/ui-$V" "$earlier/ui-text-desktop-$V" <<'PY' || fail "every module must name the one skiko root"
import hashlib, json, os, re, sys, zipfile
fork = {"group": "org.thisisthepy.compose.skiko", "module": "skiko", "version": {"requires": "1.11.1-ext.2"}}
native, mingw, shared, _ = sys.argv[1:]
for stem in sys.argv[1:]:
    assert json.load(open(stem + ".module"))["variants"][0]["dependencies"][0] == fork, stem
pom = open(native + ".pom").read()
assert re.search(r"<groupId>org.jetbrains.skiko</groupId>\s*<artifactId>skiko-linuxx64</artifactId>\s*<version>0.144.6<", pom), pom
pom = open(mingw + ".pom").read()
assert re.search(r"<groupId>org.thisisthepy.compose.skiko</groupId>\s*<artifactId>skiko-mingwx64</artifactId>\s*<version>1.11.1-ext.2<", pom), pom
data = open(shared + ".jar", "rb").read()
entry = json.load(open(shared + ".module"))["variants"][0]["files"][0]
assert entry["size"] == len(data) and entry["sha1"] == hashlib.sha1(data).hexdigest(), entry
with zipfile.ZipFile(shared + ".jar") as jar:
    s = json.loads(jar.read("META-INF/kotlin-project-structure-metadata.json"))["projectStructure"]["sourceSets"][0]
assert s["moduleDependency"] == ["org.thisisthepy.compose.skiko:skiko", "a:b"], s
assert not os.path.exists(shared + ".jar.sha1")
PY
grep -q '"org.jetbrains.skiko"' "$older/ui-desktop-1.11.1-ext.1.module" || fail "a release with no skiko root was changed"
python3 -I "$skiko/repoint-skiko.py" "$repo" --require > /dev/null 2>&1 && fail "a second run finds something to change"
python3 -I "$skiko/repoint-skiko.py" "$work/empty" --require > /dev/null 2>&1 && fail "--require accepts a repository with no desktop module"

if [[ $failures -gt 0 ]]; then echo "$failures failure(s)"; exit 1; fi
echo "ok"
