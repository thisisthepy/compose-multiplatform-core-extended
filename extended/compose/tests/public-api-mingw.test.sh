#!/usr/bin/env bash
# Tests, with no build, that the full public API check covers the mingwX64 klib dumps (#120):
#  1. check-public-api.yml runs this test, then builds skiko's Kotlin half for mingwX64
#     (build-skiko-mingw.sh --kotlin-only), then jbApiCheck, and turns no target off.
#  2. Every module that declares mingwX64() and has a klib dump lists mingwX64 in it.
#  3. The modules that ask for artifacts with no Windows variant (as f6cc96d found for Linux)
#     declare no mingwX64 target, and their dumps list none.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "$here/../../.." && pwd)"
cd "$root"

python3 -I - <<'PY'
import glob, os, re, sys

failures = []
def fail(message):
    print("  FAIL: " + message, file=sys.stderr)
    failures.append(message)

# 1. The workflow.
workflow = ".github/workflows/check-public-api.yml"
# Each step of its only job, without the comments. The macOS runner's Python has no yaml module.
source = re.sub(r"(?m)^\s*#.*\n", "", open(workflow).read())
runs = re.split(r"(?m)^ {6}- ", source)[1:]
def first(pattern):
    return next((i for i, run in enumerate(runs) if re.search(pattern, run)), None)
test = first(r"extended/compose/tests/public-api-mingw\.test\.sh")
skiko = first(r"extended/skiko/build-skiko-mingw\.sh\b[^\n]*--kotlin-only")
check = first(r"gradlew\s+jbApiCheck\b")
if test is None:
    fail(workflow + " does not run public-api-mingw.test.sh")
if skiko is None:
    fail(workflow + " does not build skiko for mingwX64 with --kotlin-only")
if check is None:
    fail(workflow + " does not run jbApiCheck")
if None not in (test, skiko, check) and not test < skiko < check:
    fail(workflow + ": the order must be this test, the skiko step, then jbApiCheck")
text = open(workflow).read()
if re.search(r"enabled\.kmp\.target\.platforms|-WINDOWS\b|compose\.platforms", text):
    fail(workflow + " turns a target off; the klib check must cover every target")

# 2. and 3. The modules.
def builds(directory):
    return [p for p in (directory + "/build.gradle", directory + "/build-fork.gradle") if os.path.isfile(p)]
def declares_mingw(directory):
    return any(re.search(r"^\s*mingwX64\s*\(", open(p).read(), re.M) for p in builds(directory))
def dump_targets(directory):
    for dump in sorted(glob.glob(directory + "/api/*.klib.api")):
        for line in open(dump):
            if line.startswith("// Targets:"):
                yield dump, line
                break

modules = sorted({os.path.dirname(p) for pattern in ("**/build.gradle", "**/build-fork.gradle")
                  for p in glob.glob(pattern, recursive=True)
                  if not p.startswith((".scratch/", "extended/", "out/"))})
with_mingw = [m for m in modules if declares_mingw(m)]
if not with_mingw:
    fail("no module declares mingwX64(); the search is broken")
for module in with_mingw:
    for dump, targets in dump_targets(module):
        if "mingwX64" not in targets:
            fail(dump + " lists no mingwX64 target, though " + module + " declares one")

no_windows_variant = [
    "compose/animation/animation-graphics",
    "compose/material/material-navigation",
    "compose/material3/adaptive/adaptive",
    "compose/material3/adaptive/adaptive-layout",
    "compose/material3/adaptive/adaptive-navigation",
    "compose/material3/adaptive/adaptive-navigation3",
    "compose/material3/material3-adaptive-navigation-suite",
    "compose/material3/material3-window-size-class",
    "navigation/navigation-compose",
]
for module in no_windows_variant:
    if not builds(module):
        fail(module + " has no build file; update this list")
    if declares_mingw(module):
        fail(module + " declares mingwX64, which it cannot resolve")
    for dump, targets in dump_targets(module):
        if "mingwX64" in targets:
            fail(dump + " lists mingwX64, which " + module + " has no target for")

print("%d modules with mingwX64 checked" % len(with_mingw))
sys.exit(1 if failures else 0)
PY
echo "public-api-mingw: ok"
