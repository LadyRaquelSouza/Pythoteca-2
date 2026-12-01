#!/usr/bin/env python3
"""Only known pedagogical UI/storage files qualify for reduced experiments.
Everything else fails closed to the full matrix. No network access."""
import os
import subprocess
import sys
import unittest

PREFIX = "reader/src/main/java/br/com/pythoteca/experimental/reader/"
TEST_PREFIX = "reader/src/androidTest/java/br/com/pythoteca/experimental/reader/"
STUDY = {
    PREFIX + name for name in (
        "StudyProgress.kt", "ProgressBackup.kt", "StudyShell.kt",
        "LessonReader.kt", "LessonExercises.kt",
    )
} | {
    TEST_PREFIX + name for name in (
        "ReaderInteractionCheck.kt", "ProgressProcessCheck.kt", "ProgressBackupCheck.kt",
    )
}

def classify(paths, manual=False):
    def doc(p):
        return p == "README.md" or (p.startswith("docs/") and p.endswith(".md"))
    functional = [p for p in paths if not doc(p)]
    full = manual or not paths or any(p not in STUDY for p in functional)
    return {
        "functional": manual or not paths or bool(functional),
        "documentation": manual or not paths or any(map(doc, paths)),
        "full": full,
    }

class ScopeTests(unittest.TestCase):
    def test_known_study(self):
        self.assertEqual(classify([PREFIX + "StudyProgress.kt", "docs/x.md"]),
                         dict(functional=True, documentation=True, full=False))
    def test_docs(self):
        self.assertEqual(classify(["docs/x.md"]), dict(functional=False, documentation=True, full=False))
    def test_fail_closed(self):
        for path in ["reader/build.gradle.kts", PREFIX + "MainActivity.kt",
                     PREFIX + "catalog/BoundCatalogHttp.java", "executor/x",
                     "tests/ipc-negative.sh", ".github/workflows/arch-002.yml",
                     "gradle.properties", "unknown", PREFIX + "FutureFeature.kt"]:
            self.assertTrue(classify([PREFIX + "StudyProgress.kt", path])["full"], path)
        self.assertTrue(classify([])["full"])
        self.assertTrue(classify(["docs/x.md"], manual=True)["full"])

if __name__ == "__main__":
    if sys.argv[1:] == ["--test"]:
        unittest.main(argv=[sys.argv[0]])
    else:
        manual = os.environ.get("EVENT") != "pull_request"
        paths = []
        if not manual:
            # No rename detection: both old and new paths must be classified.
            raw = subprocess.check_output(["git", "diff", "--no-renames", "--name-only", "-z",
                                           os.environ["BASE"] + "..." + os.environ["HEAD"]])
            paths = [p for p in raw.decode("utf-8").split("\\0") if p]
        scope = classify(paths, manual)
        with open(os.environ["GITHUB_OUTPUT"], "a") as out:
            for key, value in scope.items():
                print(key + "=" + str(value).lower(), file=out)
        print(scope)
