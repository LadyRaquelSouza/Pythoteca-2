"""Contract unit tests; real APK integration follows variant qualification."""
import hashlib
import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("external_suite", Path(__file__).with_name("prepare-external-suite.py"))
suite = importlib.util.module_from_spec(spec)
spec.loader.exec_module(suite)

class ExternalSuiteTests(unittest.TestCase):
    def test_preparation(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            reader, executor, output = (root / n for n in ("reader", "executor", "assets"))
            reader.write_bytes(b"reader fixture")
            executor.write_bytes(b"executor fixture")
            hashes = [hashlib.sha256(p.read_bytes()).hexdigest() for p in (reader, executor)]
            args = (reader, hashes[0], executor, hashes[1], "a"*64, root, output)
            with patch.object(suite, "verify_component", return_value=["arm64-v8a", "x86_64"]) as verify:
                with self.assertRaises(ValueError):
                    suite.prepare(reader, hashes[0], executor, "0"*64, "a"*64, root, output)
                self.assertFalse(output.exists())
                suite.prepare(*args)
                self.assertEqual((output/"reader.apk").read_bytes(), reader.read_bytes())
                self.assertEqual((output/"executor.apk").read_bytes(), executor.read_bytes())
                self.assertIn("reader.cert="+"a"*64, (output/"suite.properties").read_text())
                self.assertEqual(len(list(output.iterdir())), 3)
                verify.reset_mock()
                with self.assertRaises(FileExistsError):
                    suite.prepare(*args)
                verify.assert_not_called()

    def test_verification_failure(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            apk = root/"input"
            apk.write_bytes(b"fixture")
            digest = hashlib.sha256(apk.read_bytes()).hexdigest()
            with patch.object(suite, "verify_component", side_effect=ValueError("rejected")):
                with self.assertRaises(ValueError):
                    suite.prepare(apk, digest, apk, digest, "a"*64, root, root/"output")
                self.assertFalse((root/"output").exists())

if __name__ == "__main__":
    unittest.main()
