"""Check genuinely unsigned experimental build artifacts without a signing key."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
from zipfile import ZipFile

TOOLS = Path(os.environ["ANDROID_HOME"]) / "build-tools/35.0.0"
ROLES = ("reader", "executor", "installer")

def check(role):
    folder = Path(role) / "build/outputs/apk/externalSigning"
    candidates = list(folder.glob("*.apk"))
    if len(candidates) != 1:
        raise ValueError("expected exactly one APK: "+role)
    apk = candidates[0]
    data = apk.read_bytes()
    if len(data) < 22 or data[-22:-18] != b"PK"+bytes([5,6]):
        raise ValueError("unexpected ZIP envelope")
    offset = struct.unpack_from("<I", data, len(data)-6)[0]
    if offset < 16 or offset >= len(data)-22 or data[offset-16:offset] == b"APK Sig Block 42":
        raise ValueError("unexpected APK signing block")
    with ZipFile(apk) as z:
        for name in z.namelist():
            n = name.upper()
            if n.startswith("META-INF/") and (n.endswith((".SF", ".RSA", ".DSA", ".EC")) or n == "META-INF/MANIFEST.MF" or n.startswith("META-INF/SIG-")):
                raise ValueError("JAR signing material present")
    report = subprocess.check_output([str(TOOLS/"aapt"), "dump", "badging", str(apk)], text=True)
    if not re.search(r"^package: name='br[.]com[.]pythoteca[.]experimental[.]"+role+r"' versionCode='1' ", report, re.M):
        raise ValueError("unexpected package/version")
    for line in ("sdkVersion:'29'", "targetSdkVersion:'35'", "application-debuggable"):
        if line not in report.splitlines():
            raise ValueError("unexpected SDK or debug semantics")
    result = subprocess.run([str(TOOLS/"apksigner"), "verify", str(apk)], capture_output=True)
    if result.returncode != 1:
        raise ValueError("APK not rejected as unsigned")
    print(json.dumps({"role":role,"sha256":hashlib.sha256(data).hexdigest(),"path":str(apk)}, sort_keys=True))

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("roles", nargs="*", default=list(ROLES))
    args = parser.parse_args()
    for role in args.roles:
        if role not in ROLES:
            parser.error("unknown role")
        check(role)
    print("EXTERNAL_SIGNING_UNSIGNED_OK")
