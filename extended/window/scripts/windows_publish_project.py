#!/usr/bin/env python3
"""Writes, and puts back, the project the windows job of extended-publish.yml publishes (#343).

`write [dir]`: the project becomes windows-shared and native/windows only, and in both module
files `common` and the `scene` are named by their published coordinates at the module's own
version instead of as modules of the project. The macOS cell of the build published them, with
their mingwX64 variants, and the job put its repository in the local one; publishing them again
here would write their roots with the Windows target alone. windows-shared stays a module, so
native-windows names it by the coordinate this same publish writes.

`restore [dir]`: puts every file back from the copy `write` kept beside it.

[dir] is extended/window, the directory above this script when not given.
"""

import os
import re
import shutil
import sys

GROUP = "org.thisisthepy.compose.window"
MODULES = ("windows-shared", "native/windows")
FILES = ("project.yaml",) + tuple("%s/module.yaml" % m for m in MODULES)


def rewrite(text, version):
    """[text] with ../common or ../../common, and ../../scene, named by coordinate at [version]."""
    common = re.compile(r"^  - (?:\.\./)+common\n", re.M)
    if not common.search(text):
        sys.exit("a module file without a ../common dependency; nothing to rewrite")
    text = common.sub("  - %s:common:%s\n" % (GROUP, version), text, count=1)
    return re.sub(r"^  - (?:\.\./)+scene\n", "  - %s:scene:%s\n" % (GROUP, version), text, count=1, flags=re.M)


def version_of(text):
    found = re.search(r"^    version: (\S+)$", text, re.M)
    if found is None:
        sys.exit("a module file without a publishing version")
    return found.group(1)


def write(root):
    for name in FILES:
        path = os.path.join(root, name)
        if os.path.exists(path + ".orig"):
            sys.exit("%s.orig is there already; restore first" % path)
        shutil.copyfile(path, path + ".orig")
    for module in MODULES:
        path = os.path.join(root, module, "module.yaml")
        with open(path, encoding="utf-8") as f:
            text = f.read()
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(rewrite(text, version_of(text)))
    with open(os.path.join(root, "project.yaml"), "w", encoding="utf-8", newline="\n") as f:
        f.write("modules:\n" + "".join("  - %s\n" % m for m in MODULES))


def restore(root):
    for name in FILES:
        path = os.path.join(root, name)
        if os.path.exists(path + ".orig"):
            os.replace(path + ".orig", path)


def main(argv):
    if len(argv) not in (2, 3) or argv[1] not in ("write", "restore"):
        sys.exit("usage: windows_publish_project.py write|restore [extended/window]")
    root = argv[2] if len(argv) == 3 else os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
    (write if argv[1] == "write" else restore)(root)


if __name__ == "__main__":
    main(sys.argv)
