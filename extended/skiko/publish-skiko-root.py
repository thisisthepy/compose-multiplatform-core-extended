#!/usr/bin/env python3
"""Writes this fork's skiko root, one module with a variant per target, from JetBrains' root.

Usage: publish-skiko-root.py <upstream-dir> <repository> <upstream-version> <version>

<upstream-dir> holds JetBrains' root as published: skiko-<upstream-version> with .module, .pom,
.jar and -sources.jar. This writes org.thisisthepy.compose.skiko:skiko:<version> into
<repository>:

- the desktop JVM variants point at this fork's skiko-awt (the AWT switch);
- mingw_x64 variants, which JetBrains' root lacks, point at this fork's skiko-mingwx64;
- every other variant points at JetBrains' own module for the target, as JetBrains' root does.
  Nothing of theirs is built or renamed, so a library on org.jetbrains.skiko and a Compose
  module of this fork still meet in one klib;
- the shared (metadata) variant is JetBrains' jar, with mingwX64 added to the list of targets
  its source sets are visible from.

Why. A source set shared by targets sees a dependency's shared code only when every target
resolves the same module. This fork's desktop modules asked for skiko-awt and the native ones
for JetBrains' skiko, so org.jetbrains.skia did not resolve in a source set shared by both
(#436). repoint-skiko.py points every module of this fork here.
"""

import copy
import hashlib
import json
import os
import re
import shutil
import sys
import zipfile

UPSTREAM_GROUP = "org.jetbrains.skiko"
GROUP = "org.thisisthepy.compose.skiko"
ARTIFACT = "skiko"
STRUCTURE = "META-INF/kotlin-project-structure-metadata.json"
# From <repository>/org/thisisthepy/compose/skiko/skiko/<version>/ to org/jetbrains/skiko/.
TO_UPSTREAM = "../../../../../jetbrains/skiko"


def available_at(module, version):
    return {"url": f"../../{module}/{version}/{module}-{version}.module",
            "group": GROUP, "module": module, "version": version}


def rewrite_variants(variants, version):
    names = {v["name"] for v in variants}
    if not {"awtApiElements-published", "awtRuntimeElements-published"} <= names:
        sys.exit("error: the upstream root has no awt variants")
    if not any(name.startswith("linuxX64") for name in names):
        sys.exit("error: the upstream root has no linux_x64 variants to model mingw_x64 on")
    out = []
    for variant in variants:
        at = variant.get("available-at")
        if not at:
            out.append(variant)
            continue
        if at["module"] == "skiko-awt":
            # The sources variant too: the patched jar's sources are the fork's.
            variant["available-at"] = available_at("skiko-awt", version)
        else:
            at["url"] = f"{TO_UPSTREAM}/{at['module']}/{at['version']}/{at['module']}-{at['version']}.module"
        out.append(variant)
        if variant["name"].startswith("linuxX64") and not any(name.startswith("mingwX64") for name in names):
            mingw = copy.deepcopy(variant)
            mingw["name"] = variant["name"].replace("linuxX64", "mingwX64", 1)
            mingw["attributes"]["org.jetbrains.kotlin.native.target"] = "mingw_x64"
            mingw["available-at"] = available_at("skiko-mingwx64", version)
            out.append(mingw)
    return out


def add_mingw(structure):
    """mingwX64 sees what linuxX64 sees, but for Linux's own source set."""
    variants = structure["projectStructure"]["variants"]
    if any(v["name"].startswith("mingwX64") for v in variants):
        return structure
    linux = [v for v in variants if v["name"].startswith("linuxX64")]
    if not linux:
        sys.exit("error: the upstream metadata jar lists no linuxX64 variant")
    for variant in linux:
        variants.append({**variant, "name": variant["name"].replace("linuxX64", "mingwX64", 1),
                         "sourceSet": [s for s in variant["sourceSet"] if s != "linuxMain"]})
    return structure


def rewrite_structure(source, target, edit):
    """Copies a metadata jar with its project structure changed by <edit>."""
    with zipfile.ZipFile(source) as old, zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as new:
        for entry in old.infolist():
            data = old.read(entry)
            if entry.filename == STRUCTURE:
                data = json.dumps(edit(json.loads(data)), indent=2).encode()
            new.writestr(entry, data)


def describe_files(metadata, directory):
    """Sizes and checksums of the files a .module lists, from the files themselves."""
    for variant in metadata["variants"]:
        for entry in variant.get("files", []):
            with open(os.path.join(directory, entry["url"]), "rb") as handle:
                data = handle.read()
            entry["size"] = len(data)
            for name in ("sha512", "sha256", "sha1", "md5"):
                entry[name] = hashlib.new(name, data).hexdigest()


def main(argv):
    source, repository, upstream, version = argv
    old, new = f"{ARTIFACT}-{upstream}", f"{ARTIFACT}-{version}"
    for suffix in (".module", ".pom", ".jar", "-sources.jar"):
        if not os.path.isfile(os.path.join(source, old + suffix)):
            sys.exit(f"error: no {old}{suffix} in {source}")
    target = os.path.join(repository, *GROUP.split("."), ARTIFACT, version)
    shutil.rmtree(target, ignore_errors=True)
    os.makedirs(target)

    rewrite_structure(os.path.join(source, old + ".jar"), os.path.join(target, new + ".jar"), add_mingw)
    shutil.copyfile(os.path.join(source, old + "-sources.jar"), os.path.join(target, new + "-sources.jar"))

    with open(os.path.join(source, old + ".module"), encoding="utf-8") as handle:
        metadata = json.load(handle)
    metadata["component"].update({"group": GROUP, "module": ARTIFACT, "version": version})
    metadata["variants"] = rewrite_variants(metadata["variants"], version)
    for variant in metadata["variants"]:
        for entry in variant.get("files", []):
            entry["url"] = entry["url"].replace(old, new, 1)
            entry["name"] = entry["url"]
    describe_files(metadata, target)
    with open(os.path.join(target, new + ".module"), "w", encoding="utf-8") as handle:
        json.dump(metadata, handle, indent=2)

    with open(os.path.join(source, old + ".pom"), encoding="utf-8") as handle:
        text = handle.read()
    text = text.replace(f"<groupId>{UPSTREAM_GROUP}</groupId>", f"<groupId>{GROUP}</groupId>", 1)
    text = text.replace(f"<version>{upstream}</version>", f"<version>{version}</version>", 1)
    note = (f"The root of skiko {upstream} (JetBrains/skiko) with this fork's desktop JVM and Windows "
            f"variants. Upstream version: {upstream}.")
    if re.search(r"<description>.*?</description>", text, re.S):
        text = re.sub(r"<description>(.*?)</description>",
                      lambda m: f"<description>{m.group(1).strip()} {note}</description>", text, count=1, flags=re.S)
    else:
        text = text.replace("</artifactId>", f"</artifactId>\n  <description>{note}</description>", 1)
    with open(os.path.join(target, new + ".pom"), "w", encoding="utf-8") as handle:
        handle.write(text)
    print(f"{GROUP}:{ARTIFACT}:{version} in {target}")
    return 0


if __name__ == "__main__":
    if len(sys.argv) != 5:
        print(__doc__.strip().splitlines()[2], file=sys.stderr)
        sys.exit(2)
    sys.exit(main(sys.argv[1:]))
