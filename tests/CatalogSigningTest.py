#!/usr/bin/env python3
"""Disposable test keys only; never use this password or key generation in production."""
import os
import pathlib
import subprocess
import tempfile

def run(*args, ok=True, password=None):
    p = subprocess.run(args, input=None if password is None else password.encode(),
                       stdin=subprocess.DEVNULL if password is None else None,
                       stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=90)
    if (p.returncode == 0) != ok:
        raise RuntimeError(f"Unexpected exit {p.returncode}: {args[0]}\n{p.stderr.decode(errors='replace')}")
    if ok:
        print(p.stdout.decode(errors="replace"), end="")

def main():
    import sys
    source = pathlib.Path(sys.argv[1]).resolve()
    repo = pathlib.Path(__file__).resolve().parent.parent
    publisher = str(repo / "tools/catalog/publisher.sh")
    signer = str(repo / "tools/catalog/sign.sh")
    with tempfile.TemporaryDirectory(prefix="catalog-sign-") as directory:
        root = pathlib.Path(directory)
        key, pub, wrong_key, wrong_pub = (root / name for name in
                                            ("test.pem", "public.der", "wrong.pem", "wrong.der"))
        password = "disposable-CI-password"
        for k, p in ((key, pub), (wrong_key, wrong_pub)):
            run("openssl", "genpkey", "-algorithm", "RSA", "-pkeyopt", "rsa_keygen_bits:3072",
                "-aes-256-cbc", "-pass", "pass:" + password, "-out", str(k))
            k.chmod(0o600)
            run("openssl", "pkey", "-in", str(k), "-passin", "pass:" + password,
                "-pubout", "-outform", "DER", "-out", str(p))
        stage = root / "stage"
        run("bash", publisher, "prepare", str(source), str(stage), "12")
        sig = stage / "manifest.sig"
        run("bash", signer, str(stage), str(key), str(pub), "13", ok=False)
        assert not sig.exists()
        run("bash", signer, str(stage), str(key), str(wrong_pub), "12", ok=False,
            password=password + "\n")
        assert not sig.exists()
        key.chmod(0o644)
        run("bash", signer, str(stage), str(key), str(pub), "12", ok=False)
        key.chmod(0o600)
        run("bash", signer, str(stage), str(key), str(pub), "12", ok=False,
            password="wrong-password\n")
        assert not sig.exists()
        run("bash", signer, str(stage), str(key), str(pub), "12", password=password + "\n")
        original = sig.read_bytes()
        assert len(original) == 384
        run("bash", publisher, "verify", str(stage), str(pub), "12")
        run("bash", signer, str(stage), str(key), str(pub), "12", ok=False)
        assert sig.read_bytes() == original
        sig.unlink()
        lesson = next(p for p in (stage / "modules").glob("*.json") if p.name != "index.json")
        lesson.write_bytes(lesson.read_bytes() + b" ")
        run("bash", signer, str(stage), str(key), str(pub), "12", ok=False)
        assert not sig.exists()
        print("CATALOG_OPENSSL_INTEROP_OK")

if __name__ == "__main__":
    main()
