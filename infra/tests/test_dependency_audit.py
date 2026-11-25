"""Offline safety tests for the pinned scanner installer and audit result handling."""
from contextlib import redirect_stdout
import hashlib
import importlib.util
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch


def load(name):
    path = Path(__file__).resolve().parents[1] / "scripts" / (name + ".py")
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


installer = load("install-osv-scanner")
summary = load("summarize-dependency-audit")


class InstallerTests(unittest.TestCase):
    def test_linux_arm64_and_x64_and_windows_asset_selection(self):
        self.assertEqual(installer.asset_name("Linux", "aarch64"), ("linux_arm64", "osv-scanner_linux_arm64"))
        self.assertEqual(installer.asset_name("Linux", "x86_64"), ("linux_amd64", "osv-scanner_linux_amd64"))
        self.assertEqual(installer.asset_name("Windows", "AMD64")[1], "osv-scanner_windows_amd64.exe")
        with self.assertRaises(ValueError):
            installer.asset_name("Linux", "s390x")

    def test_bad_download_does_not_replace_existing_binary_or_leave_partial_file(self):
        with tempfile.TemporaryDirectory() as directory:
            destination = Path(directory) / "scanner"
            destination.write_bytes(b"previous file")
            with self.assertRaises(ValueError):
                installer.install(destination, "Linux", "aarch64", opener=lambda *args, **kwargs: io.BytesIO(b"bad download"))
            self.assertEqual(destination.read_bytes(), b"previous file")
            self.assertEqual(list(Path(directory).iterdir()), [destination])

    def test_verified_download_is_reused_only_if_hash_matches(self):
        data = b"verified scanner bytes"
        with tempfile.TemporaryDirectory() as directory, patch.dict(installer.DIGESTS, {
            "linux_arm64": hashlib.sha256(data).hexdigest()
        }):
            destination = Path(directory) / "scanner"
            installer.install(destination, "Linux", "aarch64", opener=lambda *args, **kwargs: io.BytesIO(data))
            self.assertEqual(destination.read_bytes(), data)
            def offline(*args, **kwargs):
                self.fail("verified cached binary should not require another download")
            installer.install(destination, "Linux", "aarch64", opener=offline)

    def test_failed_download_is_not_treated_as_success(self):
        with tempfile.TemporaryDirectory() as directory:
            def unavailable(*args, **kwargs):
                raise OSError("network unavailable")
            destination = Path(directory) / "scanner"
            with self.assertRaises(OSError):
                installer.install(destination, "Linux", "aarch64", opener=unavailable)
            self.assertFalse(destination.exists())


class AuditResultTests(unittest.TestCase):
    def result(self, vulnerabilities=None):
        item = {"package": {"ecosystem": "PyPI", "name": "example", "version": "1.0"}}
        if vulnerabilities:
            item["vulnerabilities"] = vulnerabilities
        return {"results": [{"packages": [item]}]}

    def test_clean_inventory_and_advisory_failure_have_distinct_exit_codes(self):
        with redirect_stdout(io.StringIO()) as output:
            self.assertEqual(summary.summarize(self.result()), 0)
            self.assertEqual(summary.summarize(self.result([{"id": "GHSA-example"}])), 1)
        self.assertIn("Audited packages: 1", output.getvalue())
        self.assertIn("https://osv.dev/vulnerability/GHSA-example", output.getvalue())

    def test_empty_or_missing_package_results_cannot_be_reported_as_clean(self):
        for result in ({}, {"results": []}, {"results": [{"packages": []}]}, {"results": [{}]}):
            with self.subTest(result=result), self.assertRaises(ValueError):
                summary.summarize(result)

    def test_repeated_sources_do_not_inflate_package_or_advisory_count(self):
        report = self.result([{"id": "GHSA-example"}])
        report["results"] *= 2
        with redirect_stdout(io.StringIO()) as output:
            self.assertEqual(summary.summarize(report), 1)
        self.assertIn("Audited packages: 1; package/advisory findings: 1", output.getvalue())


if __name__ == "__main__":
    unittest.main()
