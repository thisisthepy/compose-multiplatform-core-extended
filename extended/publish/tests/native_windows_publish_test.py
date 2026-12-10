#!/usr/bin/env python3
"""native-windows is published, at the fork's one version, by a Windows job of Extended publish (#343).

Checks:
- native/windows/module.yaml: one target (mingwX64), artifactId native-windows, the version
  native-linux and native-macos carry, its Maven coordinates as the klib's unique_name, and the
  window (windows-shared) and the scene as dependencies.
- scene/module.yaml lists mingwX64, and the macOS cell of the build keeps it when it narrows the
  scene to its runner, so the scene's root names the Windows variant.
- extended-publish.yml: native-windows and windows-shared are REQUIRED; a job `windows` on a
  Windows runner, after the build, writes the Windows project, tests native/windows, publishes,
  restores the files and uploads repo-windows; the bundle waits for it and stages repo-windows
  after repo-macos in both stages; the consumer resolves native-windows for mingwX64.
- scripts/windows_publish_project.py: names common and the scene by their published coordinates,
  keeps windows-shared a module of the project, refuses a module file it cannot rewrite, and
  `restore` puts every file back byte for byte.

Needs PyYAML.
"""

import importlib.util
import os
import re
import shutil
import tempfile
import unittest

import yaml

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", "..", ".."))
WINDOW = os.path.join(ROOT, "extended", "window")
WORKFLOW = os.path.join(ROOT, ".github", "workflows", "extended-publish.yml")
CONSUMER = os.path.join(ROOT, "extended", "publish", "consumer", "build.gradle.kts")
SCRIPT = os.path.join(WINDOW, "scripts", "windows_publish_project.py")


def read(path):
    with open(path, encoding="utf-8") as f:
        return f.read()


def module(path):
    return yaml.safe_load(read(os.path.join(WINDOW, path, "module.yaml")))


def load_script():
    spec = importlib.util.spec_from_file_location("windows_publish_project", SCRIPT)
    script = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(script)
    return script


def run_text(job):
    return "\n".join(str(step.get("run", "")) for step in job.get("steps", []))


class NativeWindowsModuleTest(unittest.TestCase):
    def test_one_target_its_coordinate_and_the_fork_version(self):
        windows = module("native/windows")
        self.assertEqual(windows["product"]["platforms"], ["mingwX64"])
        publishing = windows["settings"]["publishing"]
        self.assertEqual(publishing["group"], "org.thisisthepy.compose.window")
        self.assertEqual(publishing["artifactId"], "native-windows")
        for other in ("native/linux", "native/macos", "windows-shared", "scene"):
            self.assertEqual(publishing["version"], module(other)["settings"]["publishing"]["version"], other)
        args = windows["settings"]["kotlin"]["freeCompilerArgs"]
        self.assertEqual(args[args.index("-module-name") + 1], "org.thisisthepy.compose.window:native-windows")
        test_args = windows["test-settings"]["kotlin"]["freeCompilerArgs"]
        self.assertEqual(test_args[test_args.index("-module-name") + 1], "org.thisisthepy.compose.window:native-windows-test")

    def test_depends_on_the_window_and_the_scene(self):
        deps = module("native/windows")["dependencies"]
        for dep in ("../../common", "../../windows-shared", "../../scene"):
            self.assertIn(dep, deps)

    def test_scene_has_the_windows_target(self):
        self.assertIn("mingwX64", module("scene")["product"]["platforms"])

    def test_windows_shared_names_no_compose(self):
        for name in os.listdir(os.path.join(WINDOW, "windows-shared", "src", "org", "thisisthepy", "compose", "window", "windows")):
            text = read(os.path.join(WINDOW, "windows-shared", "src", "org", "thisisthepy", "compose", "window", "windows", name))
            self.assertNotRegex(text, r"androidx\.compose|org\.jetbrains\.skia", name)


class PublishWorkflowTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.text = read(WORKFLOW)
        cls.flow = yaml.safe_load(cls.text)
        cls.jobs = cls.flow["jobs"]

    def test_required(self):
        required = self.flow["env"]["REQUIRED"].split()
        self.assertIn("org.thisisthepy.compose.window:native-windows", required)
        self.assertIn("org.thisisthepy.compose.window:windows-shared", required)

    def test_macos_cell_builds_the_scene_for_windows(self):
        self.assertIn("platforms: [ jvm, macosArm64, mingwX64 ]", run_text(self.jobs["build"]))

    def test_windows_job(self):
        job = self.jobs["windows"]
        self.assertTrue(str(job["runs-on"]).startswith("windows-"), job["runs-on"])
        self.assertIn("build", job["needs"])
        runs = run_text(job)
        order = [
            "windows_publish_project.py write",
            "kotlin.bat test -m native/windows",
            "kotlin.bat publish mavenLocal",
            "windows_publish_project.py restore",
        ]
        positions = [runs.find(piece) for piece in order]
        self.assertNotIn(-1, positions, runs)
        self.assertEqual(positions, sorted(positions), "write, test, publish, restore, in that order")
        uploads = [s for s in job["steps"] if str(s.get("uses", "")).startswith("actions/upload-artifact")]
        self.assertEqual([s["with"]["name"] for s in uploads], ["repo-windows"])
        downloads = [s for s in job["steps"] if str(s.get("uses", "")).startswith("actions/download-artifact")]
        self.assertEqual([s["with"]["name"] for s in downloads], ["repo-macos"])

    def test_bundle_stages_windows_after_macos(self):
        bundle = self.jobs["bundle"]
        self.assertIn("windows", bundle["needs"])
        runs = run_text(bundle)
        stages = [m.start() for m in re.finditer(r"central_bundle\.py stage", runs)]
        self.assertEqual(len(stages), 2)
        for start in stages:
            stage = runs[start:runs.index("--out", start)]
            self.assertIn("repo-windows", stage)
            self.assertLess(stage.index("repo-macos"), stage.index("repo-windows"))

    def test_consumer_resolves_native_windows(self):
        self.assertIn('"-PmingwX64=$(coordinate native-windows)"', run_text(self.jobs["bundle"]))
        consumer = read(CONSUMER)
        self.assertIn("mingwX64()", consumer)
        self.assertIn('gradleProperty("mingwX64")', consumer)
        self.assertIn('"mingwX64CompileKlibraries"', consumer)

    def test_plan_runs_this_test(self):
        self.assertIn("native_windows_publish_test.py", run_text(self.jobs["plan"]))


class ProjectScriptTest(unittest.TestCase):
    VERSION = "9.9.9-ext.1"

    def setUp(self):
        self.script = load_script()
        self.dir = tempfile.mkdtemp()
        for path in ("windows-shared/module.yaml", "native/windows/module.yaml", "project.yaml"):
            os.makedirs(os.path.dirname(os.path.join(self.dir, path)) or self.dir, exist_ok=True)
            shutil.copy(os.path.join(WINDOW, path), os.path.join(self.dir, path))

    def tearDown(self):
        shutil.rmtree(self.dir)

    def test_rewrite_names_common_and_scene_by_coordinate(self):
        text = "dependencies:\n  - ../../common\n  - ../../windows-shared\n  - ../../scene\n\n"
        out = self.script.rewrite(text, self.VERSION)
        self.assertIn("  - org.thisisthepy.compose.window:common:%s\n" % self.VERSION, out)
        self.assertIn("  - org.thisisthepy.compose.window:scene:%s\n" % self.VERSION, out)
        self.assertIn("  - ../../windows-shared\n", out)
        self.assertNotIn("../../common", out)
        self.assertNotIn("../../scene", out)

    def test_rewrite_of_windows_shared(self):
        out = self.script.rewrite("dependencies:\n  - ../common\n", self.VERSION)
        self.assertEqual(out, "dependencies:\n  - org.thisisthepy.compose.window:common:%s\n" % self.VERSION)

    def test_rewrite_refuses_a_file_without_common(self):
        with self.assertRaises(SystemExit):
            self.script.rewrite("dependencies:\n  - ../../scene\n", self.VERSION)

    def test_write_then_restore(self):
        before = {p: read(os.path.join(self.dir, p)) for p in ("windows-shared/module.yaml", "native/windows/module.yaml", "project.yaml")}
        self.script.write(self.dir)
        project = yaml.safe_load(read(os.path.join(self.dir, "project.yaml")))
        self.assertEqual(project["modules"], ["windows-shared", "native/windows"])
        windows = yaml.safe_load(read(os.path.join(self.dir, "native/windows/module.yaml")))
        version = windows["settings"]["publishing"]["version"]
        self.assertIn("org.thisisthepy.compose.window:scene:%s" % version, windows["dependencies"])
        self.assertIn("org.thisisthepy.compose.window:common:%s" % version, windows["dependencies"])
        self.assertIn("../../windows-shared", windows["dependencies"])
        shared = yaml.safe_load(read(os.path.join(self.dir, "windows-shared/module.yaml")))
        self.assertIn("org.thisisthepy.compose.window:common:%s" % version, shared["dependencies"])
        self.script.restore(self.dir)
        for path, text in before.items():
            self.assertEqual(read(os.path.join(self.dir, path)), text, path)
            self.assertFalse(os.path.exists(os.path.join(self.dir, path + ".orig")), path)


if __name__ == "__main__":
    unittest.main()
