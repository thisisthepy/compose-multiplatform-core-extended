#!/usr/bin/env python3
"""Points this fork's modules at this fork's skiko instead of JetBrains'.

Usage: repoint-skiko.py <repository> [--require]

<repository> is a Maven repository layout (~/.m2/repository, or a staged bundle). Every module
under org/thisisthepy/compose whose version has a skiko root there
(org.thisisthepy.compose.skiko:skiko:<version>, publish-skiko-root.py) is changed:

- its .module, in every variant that depends on org.jetbrains.skiko:skiko, on JetBrains'
  skiko-awt (a -desktop module), or on this fork's skiko-awt (a -desktop module) or
  skiko-mingwx64 (a -mingwx64 module), to depend on that root;
- the project structure in a root's metadata jar, which names the module each shared source
  set depends on: Kotlin follows only a dependency named there;
- its .pom: a -desktop module to this fork's skiko-awt, since Maven reads no variants, and any
  other from JetBrains' root to this fork's. A -mingwx64 module's names this fork's
  skiko-mingwx64, which JetBrains does not publish; other per-target names stay.

A version with no root in the repository is left alone: an older release's modules in a local
repository name what that release has.

Why. Compose declares skiko once, in a source set shared by every target. On the desktop that
is JetBrains' skiko-awt, and next to this fork's that puts two copies of skiko's classes on a
class path. The fork's skiko-awt does not claim JetBrains' coordinate as a capability (Amper
rejects a variant with one), so nothing else makes them one library. And a source set shared by
the desktop and a native target sees org.jetbrains.skia only when both name one module (#436).

Every module (desktop-jvm-<target> names the natives directly) also has each dependency on
JetBrains' natives exclude org.jetbrains.skiko:skiko-awt, which the natives depend on (#317).

--require fails when no module was changed, for a caller that has published them.
"""

import hashlib
import json
import os
import re
import sys
import zipfile

UPSTREAM_GROUP = "org.jetbrains.skiko"
GROUP = "org.thisisthepy.compose.skiko"
ROOT = "skiko"
AWT = "skiko-awt"
MINGW = "skiko-mingwx64"
STRUCTURE = "META-INF/kotlin-project-structure-metadata.json"


# JetBrains' natives (org.jetbrains.skiko:skiko-awt-runtime-<target>) each depend on
# org.jetbrains.skiko:skiko-awt. Next to this fork's skiko-awt that is skiko's classes twice on a
# class path: ProGuard and uber jars stop on the duplicates, and a JVM loads whichever comes first
# (#317). Every dependency on the natives excludes it; Gradle drops a module only when every path
# to it does.
NATIVES_PREFIX = "skiko-awt-runtime"
NATIVES_EXCLUSION = {"group": "org.jetbrains.skiko", "module": "skiko-awt"}


def exclude_jetbrains_skiko_awt_from_natives(metadata):
    """Adds the exclusion to a .module's dependencies on the natives; True if it changed any."""
    touched = False
    for variant in metadata.get("variants", []):
        for dependency in variant.get("dependencies", []):
            if dependency.get("group") == "org.jetbrains.skiko" and dependency.get("module", "").startswith(NATIVES_PREFIX):
                excludes = dependency.setdefault("excludes", [])
                if NATIVES_EXCLUSION not in excludes:
                    excludes.append(dict(NATIVES_EXCLUSION))
                    touched = True
    return touched


def exclude_jetbrains_skiko_awt_from_natives_pom(text):
    """The same for a .pom's <dependency> blocks on the natives that have no <exclusions> yet."""
    def edit(match):
        block = match.group(0)
        if "<exclusions>" in block:
            return block
        return re.sub(r"(<version>[^<]*</version>)",
                      r"\1<exclusions><exclusion><groupId>org.jetbrains.skiko</groupId>"
                      r"<artifactId>skiko-awt</artifactId></exclusion></exclusions>", block, count=1)
    return re.sub(r"<dependency>(?:(?!</dependency>).)*?<groupId>org\.jetbrains\.skiko</groupId>\s*"
                  r"<artifactId>" + NATIVES_PREFIX + r"[^<]*</artifactId>(?:(?!</dependency>).)*?</dependency>",
                  edit, text, flags=re.S)


def names_skiko(dependency, artifact):
    """Whether a dependency of <artifact> is one the root answers for."""
    group, module = dependency.get("group"), dependency.get("module")
    if group == UPSTREAM_GROUP:
        return module == ROOT or (module == AWT and artifact.endswith("-desktop"))
    # This fork's own name for one target: a release before the root (#436) was published with it.
    return group == GROUP and ((module == MINGW and artifact.endswith("-mingwx64"))
                               or (module == AWT and artifact.endswith("-desktop")))


def repoint_structure(path):
    """Renames skiko in a metadata jar's project structure; True if it was there."""
    try:
        with zipfile.ZipFile(path) as jar:
            if STRUCTURE not in jar.namelist():
                return False
            entries = [(entry, jar.read(entry)) for entry in jar.infolist()]
    except zipfile.BadZipFile:
        return False
    changed = False
    for index, (entry, data) in enumerate(entries):
        if entry.filename != STRUCTURE:
            continue
        structure = json.loads(data)
        for source_set in structure["projectStructure"].get("sourceSets", []):
            names = source_set.get("moduleDependency", [])
            renamed = [f"{GROUP}:{ROOT}" if n == f"{UPSTREAM_GROUP}:{ROOT}" else n for n in names]
            if renamed != names:
                source_set["moduleDependency"] = renamed
                changed = True
        if changed:
            entries[index] = (entry, json.dumps(structure, indent=2).encode())
    if changed:
        with zipfile.ZipFile(path + ".new", "w", zipfile.ZIP_DEFLATED) as jar:
            for entry, data in entries:
                jar.writestr(entry, data)
        os.replace(path + ".new", path)
    return changed


def describe_file(entry, path):
    with open(path, "rb") as handle:
        data = handle.read()
    entry["size"] = len(data)
    for name in ("sha512", "sha256", "sha1", "md5"):
        if name in entry:
            entry[name] = hashlib.new(name, data).hexdigest()


def repoint_module(path, artifact, version):
    with open(path, encoding="utf-8") as handle:
        metadata = json.load(handle)
    touched = exclude_jetbrains_skiko_awt_from_natives(metadata)
    changed = []
    for variant in metadata.get("variants", []):
        for dependency in variant.get("dependencies", []):
            if names_skiko(dependency, artifact):
                dependency.update({"group": GROUP, "module": ROOT, "version": {"requires": version}})
                touched = True
        if variant.get("attributes", {}).get("org.gradle.usage") == "kotlin-metadata":
            for entry in variant.get("files", []):
                jar = os.path.join(os.path.dirname(path), entry.get("url", ""))
                if jar.endswith(".jar") and os.path.isfile(jar) and repoint_structure(jar):
                    describe_file(entry, jar)
                    changed.append(jar)
                    touched = True
    if touched:
        with open(path, "w", encoding="utf-8") as handle:
            json.dump(metadata, handle, indent=2)
        changed.append(path)
    return changed


def repoint_pom(path, artifact, version):
    with open(path, encoding="utf-8") as handle:
        text = handle.read()
    target = AWT if artifact.endswith("-desktop") else ROOT
    names = "skiko(?:-awt)?" if target == AWT else "skiko"
    new = re.sub(r"<groupId>" + re.escape(UPSTREAM_GROUP) + r"</groupId>(\s*)<artifactId>" + names
                 + r"</artifactId>(\s*)<version>[^<]*</version>",
                 lambda m: f"<groupId>{GROUP}</groupId>{m.group(1)}<artifactId>{target}</artifactId>"
                           f"{m.group(2)}<version>{version}</version>", text)
    if artifact.endswith("-mingwx64"):
        # Gradle names the target's own module here, which JetBrains does not publish.
        new = re.sub(r"<groupId>" + re.escape(UPSTREAM_GROUP) + r"</groupId>(\s*)<artifactId>" + MINGW
                     + r"</artifactId>(\s*)<version>[^<]*</version>",
                     lambda m: f"<groupId>{GROUP}</groupId>{m.group(1)}<artifactId>{MINGW}</artifactId>"
                               f"{m.group(2)}<version>{version}</version>", new)
    new = exclude_jetbrains_skiko_awt_from_natives_pom(new)
    if new == text:
        return []
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(new)
    return [path]


def repoint(repository):
    base = os.path.join(repository, "org", "thisisthepy", "compose")
    skiko = os.path.join(repository, *GROUP.split("."))
    changed = []
    for directory, _, files in os.walk(base):
        version = os.path.basename(directory)
        artifact = os.path.basename(os.path.dirname(directory))
        if directory.startswith(skiko + os.sep) or not os.path.isfile(
                os.path.join(skiko, ROOT, version, f"{ROOT}-{version}.module")):
            continue
        for name in sorted(files):
            path = os.path.join(directory, name)
            if name.endswith(".module"):
                changed += repoint_module(path, artifact, version)
            elif name.endswith(".pom"):
                changed += repoint_pom(path, artifact, version)
    # Checksum sidecars, where the publisher left them, are of the files before the change.
    for path in changed:
        for suffix in (".md5", ".sha1", ".sha256", ".sha512"):
            if os.path.isfile(path + suffix):
                os.remove(path + suffix)
    return changed


def main(argv):
    require = "--require" in argv
    args = [a for a in argv if a != "--require"]
    if len(args) != 1:
        print(__doc__.strip().splitlines()[2], file=sys.stderr)
        return 2
    changed = repoint(args[0])
    if not changed and require:
        sys.exit(f"error: no module under {args[0]}/org/thisisthepy/compose was pointed at {GROUP}:{ROOT}: none depends on "
                 f"{UPSTREAM_GROUP}:skiko, or none has {GROUP}:{ROOT} at its version (publish-skiko-root.py)")
    print(f"{len(changed)} files now name {GROUP}:{ROOT}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
