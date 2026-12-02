"""Qualify native ELF load segments in the exact exported unsigned APKs."""
import hashlib
import re
import subprocess
import tempfile
from pathlib import Path
from zipfile import ZipFile

ROLES = ("reader", "executor")
REQUIRED = {"arm64-v8a", "x86_64"}
MACHINES = {"arm64-v8a": "AArch64", "x86_64": "Advanced Micro Devices X86-64"}

def qualify(apk, role):
    count = dict.fromkeys(REQUIRED, 0)
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    print("APK_SHA256", role, digest)
    with ZipFile(apk) as archive, tempfile.TemporaryDirectory() as tmp:
        names = archive.namelist()
        if len(names) != len(set(names)):
            raise ValueError("duplicate APK members")
        for name in names:
            if not name.startswith("lib/") or not name.endswith(".so"):
                continue
            parts = name.split("/")
            if len(parts) != 3 or parts[1] not in REQUIRED or not re.fullmatch(r"[A-Za-z0-9_.+-]+", parts[2]):
                raise ValueError(f"unexpected native library path or ABI in {role}: {name!r}")
            abi = parts[1]
            target = Path(tmp)/"library.so"
            target.write_bytes(archive.read(name))
            import os
            env = dict(os.environ, LC_ALL="C")
            header = subprocess.check_output(["readelf", "-Wh", str(target)], text=True, env=env, timeout=30)
            machine = [line.split(":", 1)[1].strip() for line in header.splitlines() if line.strip().startswith("Machine:")]
            if machine != [MACHINES[abi]]:
                raise ValueError("ELF architecture mismatch")
            report = subprocess.check_output(["readelf", "-Wl", str(target)], text=True, env=env, timeout=30)
            loads = [line.split() for line in report.splitlines() if line.strip().startswith("LOAD ")]
            if not loads:
                raise ValueError("ELF missing LOAD segments")
            for fields in loads:
                alignment = int(fields[-1], 16)
                offset, vaddr = int(fields[1], 16), int(fields[2], 16)
                if alignment < 16384 or alignment & (alignment-1) or offset % 16384 != vaddr % 16384:
                    raise ValueError("ELF LOAD segment not 16KiB compatible")
            count[abi] += 1
            print("EXTERNAL_ELF_LOAD_16K_OK", role, abi, parts[2], hashlib.sha256(target.read_bytes()).hexdigest())
    if not all(count.values()) or hashlib.sha256(apk.read_bytes()).hexdigest() != digest:
        raise ValueError("native inventory missing or APK changed")

if __name__ == "__main__":
    for role in ROLES:
        qualify(Path("external-signing-candidates")/(role+".unsigned.apk"), role)
    print("EXTERNAL_NATIVE_QUALIFICATION_OK")
