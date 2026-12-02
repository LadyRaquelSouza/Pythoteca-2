"""Prepare external Suite assets from independently approved signed components.

No private keys or build execution. The signing host must reverify the assembled
Installer independently. The output directory must not already exist.
"""
import argparse
import hashlib
import hmac
import os
from pathlib import Path
import re
import shutil
import stat
import subprocess
import tempfile
from zipfile import ZipFile

MAX_APK = 256 * 1024 * 1024
ROLES = ("reader", "executor")

def hex_digest(value):
    if not isinstance(value, str) or not re.fullmatch(r"[0-9a-f]{64}", value):
        raise ValueError("expected lowercase SHA-256")
    return value

def snapshot(path):
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    with os.fdopen(fd, "rb") as stream:
        before = os.fstat(stream.fileno())
        if not stat.S_ISREG(before.st_mode) or not 0 < before.st_size <= MAX_APK:
            raise ValueError("invalid APK input")
        data = stream.read(MAX_APK + 1)
        after = os.fstat(stream.fileno())
        if len(data) != before.st_size or (before.st_size, before.st_mtime_ns, before.st_ctime_ns) != (after.st_size, after.st_mtime_ns, after.st_ctime_ns):
            raise ValueError("APK changed during read")
        return data

def report(tool, *args):
    env = os.environ.copy()
    for name in ("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS", "CLASSPATH", "LD_PRELOAD", "LD_LIBRARY_PATH"):
        env.pop(name, None)
    env["LC_ALL"] = "C"
    result = subprocess.run([str(tool), *map(str, args)], capture_output=True, timeout=120, env=env)
    if result.returncode or len(result.stdout) > 1024 * 1024:
        raise ValueError("Android tool verification failed")
    return result.stdout.decode("utf-8").splitlines()

def require_line(lines, prefix, value):
    if [line for line in lines if line.startswith(prefix)] != [prefix + value]:
        raise ValueError("unexpected Android report")

def verify_component(path, role, fingerprint, tools):
    signer = tools / "apksigner"
    for scheme, extra in (("v3 scheme (APK Signature Scheme v3)", ()),
                          ("v2 scheme (APK Signature Scheme v2)", ("--min-sdk-version", "24", "--max-sdk-version", "27"))):
        lines = report(signer, "verify", "--verbose", "--print-certs", *extra, path)
        require_line(lines, "Verified using " + scheme + ": ", "true")
        require_line(lines, "Verified using v1 scheme (JAR signing): ", "false")
        require_line(lines, "Number of signers: ", "1")
        require_line(lines, "Signer #1 certificate SHA-256 digest: ", fingerprint)
    lines = report(tools / "aapt", "dump", "badging", path)
    packages = [line for line in lines if line.startswith("package:")]
    if len(packages) != 1 or not re.match(r"package: name='br[.]com[.]pythoteca[.]experimental[.]"+role+r"' versionCode='1'(?: |$)", packages[0]) or " split=" in packages[0]:
        raise ValueError("unexpected package identity")
    require_line(lines, "sdkVersion:", "'29'")
    require_line(lines, "targetSdkVersion:", "'35'")
    report(tools / "zipalign", "-c", "-P", "16", "4", path)
    with ZipFile(path) as archive:
        names = archive.namelist()
        if len(names) != len(set(names)) or len(names) > 20000:
            raise ValueError("ambiguous APK members")
        abis = sorted({parts[1] for name in names if len(parts := name.split("/")) == 3 and parts[0] == "lib" and parts[2].endswith(".so")})
    if not {"arm64-v8a", "x86_64"}.issubset(abis) or any(not re.fullmatch(r"[a-zA-Z0-9_-]+", abi) for abi in abis):
        raise ValueError("unexpected ABI inventory")
    return abis

def prepare(reader, reader_digest, executor, executor_digest, fingerprint, sdk, output):
    fingerprint = hex_digest(fingerprint)
    expected = (hex_digest(reader_digest), hex_digest(executor_digest))
    tools = Path(sdk) / "build-tools/35.0.0"
    if not Path(sdk).is_absolute():
        raise ValueError("absolute SDK required")
    output = Path(output)
    if os.path.lexists(output):
        raise FileExistsError("external assets already exist")
    # Validate both snapshots in a private temporary directory before writing assets.
    with tempfile.TemporaryDirectory(prefix="suite-components-") as tmp:
        stage = Path(tmp)
        lines = []
        for role, source, approved in zip(ROLES, (reader, executor), expected):
            data = snapshot(source)
            if not hmac.compare_digest(hashlib.sha256(data).hexdigest(), approved):
                raise ValueError("unapproved component digest")
            target = stage / (role + ".apk")
            target.write_bytes(data)
            abis = verify_component(target, role, fingerprint, tools)
            if snapshot(target) != data:
                raise ValueError("verified component changed")
            lines.extend((f"{role}.sha256={approved}", f"{role}.cert={fingerprint}", f"{role}.version=1", f"{role}.abis={','.join(abis)}"))
        (stage / "suite.properties").write_text("\n".join(lines)+"\n", encoding="ascii")
        output.mkdir(mode=0o700)
        try:
            for name in ("reader.apk", "executor.apk", "suite.properties"):
                with (output/name).open("xb") as dest, (stage/name).open("rb") as src:
                    shutil.copyfileobj(src, dest)
        except BaseException:
            # Leave an incomplete directory for inspection rather than overwrite.
            raise
    print("EXTERNAL_SUITE_ASSETS_OK")

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("reader", "reader_digest", "executor", "executor_digest", "fingerprint", "sdk", "output"):
        parser.add_argument(name)
    args = parser.parse_args()
    prepare(**vars(args))
