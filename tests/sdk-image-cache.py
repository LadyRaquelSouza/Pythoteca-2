#!/usr/bin/env python3
"""Cache only the installed SDK system image, never an AVD or its writable state."""
import hashlib
import json
import os
from pathlib import Path
import sys

TARGETS = {"google_apis": "9", "google_apis_ps16k": "5"}
MANIFEST = ".pythoteca-image-cache.json"

def image(target):
    assert target in TARGETS
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"]).resolve()
    path = sdk / "system-images" / "android-35" / target / "x86_64"
    assert path.resolve() == path, "Unexpected SDK image symlink"
    return path

def revision(path, target):
    props = dict(line.split("=", 1) for line in
                 (path / "source.properties").read_text().splitlines()
                 if "=" in line and not line.startswith("#"))
    assert props.get("AndroidVersion.ApiLevel") == "35"
    assert props.get("SystemImage.Abi") == "x86_64"
    expected_tag = "google_apis" if target == "google_apis" else "google_apis,page_size_16kb"
    assert props.get("SystemImage.TagId") == expected_tag
    return props["Pkg.Revision"]

def digest(path):
    result = {}
    for item in sorted(path.rglob("*")):
        assert not item.is_symlink(), "Unexpected SDK image symlink"
        if item.is_dir() or item == path / MANIFEST:
            continue
        assert item.is_file(), "Unexpected SDK image entry"
        with item.open("rb") as stream:
            result[item.relative_to(path).as_posix()] = hashlib.file_digest(stream, "sha256").hexdigest()
    assert "source.properties" in result and "system.img" in result
    return result

def main():
    mode, target = sys.argv[1:]
    path = image(target)
    if mode == "scope":
        with open(os.environ["GITHUB_OUTPUT"], "a") as out:
            print(f"path={path}", file=out)
            print(f"revision={TARGETS[target]}", file=out)
        return
    if mode == "verify":
        assert revision(path, target) == TARGETS[target], "Unexpected cached image revision"
        expected = json.loads((path / MANIFEST).read_text())
        assert expected == digest(path), "Cached SDK image integrity mismatch"
        print("SDK_IMAGE_CACHE_VERIFIED")
    elif mode == "prepare":
        actual = revision(path, target)
        eligible = actual == TARGETS[target]
        if eligible:
            (path / MANIFEST).write_text(json.dumps(digest(path), sort_keys=True) + "\n")
        else:
            print(f"Image revision changed: {actual}; not saving under old key")
        with open(os.environ["GITHUB_OUTPUT"], "a") as out:
            print(f"eligible={str(eligible).lower()}", file=out)
    else:
        raise ValueError(mode)

def self_test():
    import tempfile
    with tempfile.TemporaryDirectory() as directory:
        path = Path(directory)
        (path / "source.properties").write_text(
            "AndroidVersion.ApiLevel=35\nSystemImage.Abi=x86_64\n"
            "SystemImage.TagId=google_apis\nPkg.Revision=9\n")
        (path / "system.img").write_bytes(b"fixture")
        assert revision(path, "google_apis") == "9"
        expected = digest(path)
        (path / MANIFEST).write_text(json.dumps(expected))
        assert digest(path) == expected
        (path / "system.img").write_bytes(b"changed")
        assert digest(path) != expected
        (path / "unexpected").symlink_to(path / "system.img")
        try:
            digest(path)
        except AssertionError:
            pass
        else:
            raise AssertionError("Symlink was accepted")
    print("SDK_IMAGE_CACHE_SELF_TEST_OK")

if __name__ == "__main__":
    if sys.argv[1:] == ["--test"]:
        self_test()
    else:
        main()

