#!/usr/bin/env python3
"""Only disposable keys and public test passwords. Never upload private artifacts."""
import os
import pathlib
import pty
import select
import subprocess
import tempfile
import time
import hashlib
import errno

REPO = pathlib.Path(__file__).resolve().parent.parent
SCRIPT = REPO / "tools/catalog/keygen.sh"
PASSWORD = b"disposable-keygen-test-password"
def interactive(destination):
    # OpenSSL reads passwords from the terminal. Drive actual terminal prompts.
    master, slave = pty.openpty()
    import fcntl
    import termios
    def child_setup():
        os.setsid()
        fcntl.ioctl(slave, termios.TIOCSCTTY, 0)
    proc = subprocess.Popen(["bash", str(SCRIPT), str(destination)],
                            stdin=slave, stdout=slave, stderr=slave,
                            preexec_fn=child_setup, pass_fds=(slave,))
    os.close(slave)
    transcript = b""
    pending = b""
    count = 0
    deadline = time.monotonic() + 90
    try:
        while time.monotonic() < deadline:
            ready, _, _ = select.select([master], [], [], 0.5)
            if ready:
                try:
                    chunk = os.read(master, 8192)
                except OSError as exc:
                    if exc.errno != errno.EIO:
                        raise
                    break
                if not chunk:
                    break
                transcript += chunk
                pending += chunk
                # OpenSSL's encryption, confirmation and decryption prompts.
                while b"pass phrase" in pending.lower():
                    pos = pending.lower().index(b"pass phrase")
                    end = pending.find(b":", pos)
                    if end < 0:
                        break
                    pending = pending[end+1:]
                    count += 1
                    if count > 5:
                        raise RuntimeError("Unexpected repeated password prompts")
                    os.write(master, PASSWORD + b"\n")
            if proc.poll() is not None and not ready:
                break
        if proc.wait(timeout=5) != 0 or b"CATALOG_KEY_CREATED" not in transcript:
            raise RuntimeError("Key provisioning failed (terminal transcript withheld)")
        assert count == 4, count
    finally:
        if proc.poll() is None:
            proc.kill()
            proc.wait()
        os.close(master)

def reject(dest):
    result = subprocess.run(["bash", str(SCRIPT), str(dest)], stdin=subprocess.DEVNULL,
                            capture_output=True, timeout=15)
    assert result.returncode != 0

def main():
    with tempfile.TemporaryDirectory(prefix="catalog-keygen-") as directory:
        root = pathlib.Path(directory)
        dest = root / "identity"
        interactive(dest)
        key = dest / "private.pem"
        pub = dest / "public.der"
        assert dest.stat().st_mode & 0o777 == 0o700
        assert key.stat().st_mode & 0o777 == 0o600
        assert key.read_bytes().startswith(b"-----BEGIN ENCRYPTED PRIVATE KEY-----")
        assert {p.name for p in dest.iterdir()} == {"private.pem", "public.der", "fingerprint.sha256"}
        fingerprint = hashlib.sha256(pub.read_bytes()).hexdigest()
        assert (dest / "fingerprint.sha256").read_text().split()[0] == fingerprint
        original = key.read_bytes()
        reject(dest)
        assert key.read_bytes() == original
        git_root = root / "repo"
        subprocess.run(["git", "init", "-q", str(git_root)], check=True)
        reject(git_root / "identity")
        assert not (git_root / "identity").exists()
        # Restore a separate encrypted backup; compare public identity.
        backup = root / "backup.pem"
        backup.write_bytes(original)
        backup.chmod(0o600)
        restored = subprocess.check_output(["openssl", "pkey", "-in", str(backup),
            "-passin", "stdin", "-pubout", "-outform", "DER"], input=PASSWORD+b"\n")
        assert restored == pub.read_bytes()
        assert hashlib.sha256(restored).hexdigest() == fingerprint
        print("CATALOG_KEYGEN_OK")
        print("CATALOG_KEY_RESTORE_OK")

if __name__ == "__main__":
    main()
