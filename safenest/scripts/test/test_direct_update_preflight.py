import pathlib
import runpy
import subprocess
import unittest
from unittest.mock import patch


SCRIPT = pathlib.Path(__file__).resolve().parents[1] / "verify-direct-signing.py"
V = runpy.run_path(str(SCRIPT))


class DirectUpdateTest(unittest.TestCase):
    def check_pair(self, old=49, new=50, old_cert=None, new_package="com.safenest.app"):
        pin = V["DIRECT_CERT_SHA256"]

        def run(args, **kwargs):
            previous = args[-1] == "old.apk"
            if args[0] == "apksigner":
                cert = old_cert if previous and old_cert is not None else pin
                out = f"Signer #1 certificate SHA-256 digest: {cert}\n"
            elif args[2] == "application-id":
                out = "com.safenest.app" if previous else new_package
            elif args[2] == "version-code":
                out = str(old if previous else new)
            else:
                raise AssertionError(args)
            return subprocess.CompletedProcess(args, 0, stdout=out, stderr="")

        with patch("subprocess.run", side_effect=run):
            return V["verify_update"]("old.apk", "new.apk", "apksigner", "apkanalyzer")

    def test_pinned_package_and_newer_code_pass(self):
        self.assertEqual(self.check_pair()[:2], (49, 50))

    def test_equal_or_lower_code_is_rejected(self):
        for code in (49, 48):
            with self.subTest(code=code), self.assertRaisesRegex(ValueError, "must exceed"):
                self.check_pair(new=code)

    def test_mismatched_previous_signer_is_rejected(self):
        with self.assertRaisesRegex(ValueError, "previous APK: APK signer"):
            self.check_pair(old_cert="0" * 64)

    def test_wrong_package_is_rejected(self):
        with self.assertRaisesRegex(ValueError, "candidate APK: expected package"):
            self.check_pair(new_package="com.safenest.app.lab")

    def test_malformed_version_is_rejected(self):
        with self.assertRaisesRegex(ValueError, "invalid version code"):
            self.check_pair(new="not-a-code")


if __name__ == "__main__":
    unittest.main()
