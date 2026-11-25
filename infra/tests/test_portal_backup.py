"""Exercise backup routing and failed-publication boundaries without services or keys."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tarfile
import tempfile
import time
import unittest


ROOT = Path(__file__).resolve().parents[2]
BASH = os.environ.get("BACKUP_TEST_BASH") or shutil.which("bash")
DRIVER = r'''
import json, os
from pathlib import Path
import sys
tool, args = sys.argv[1], sys.argv[2:]
with Path(os.environ["BACKUP_TEST_CALLS"]).open("a", encoding="utf-8") as stream:
    stream.write(json.dumps([tool, *args]) + "\n")
failure = os.environ.get("BACKUP_TEST_FAIL")
if tool == "gpg":
    if "--list-keys" in args:
        sys.exit(0)
    payload = sys.stdin.buffer.read()
    if failure == "encrypt":
        sys.stdout.buffer.write(b"partial-ciphertext")
        sys.exit(2)
    # Unit test stand-in only: real encryption is checked in the restore rehearsal.
    sys.stdout.buffer.write(payload)
elif "config" in args:
    sys.exit(2 if failure == "config" else 0)
elif "pg_restore" in args:
    assert sys.stdin.buffer.read() == b"test-database-dump"
    if failure == "index":
        sys.exit(2)
elif "nlp" in args:
    assert b"write_archive" in sys.stdin.buffer.read()
    if failure == "nlp":
        sys.exit(2)
    sys.stdout.buffer.write(b"test-nlp-state")
elif any("current_logfiles" in arg for arg in args):
    # Record the selected project only; never execute the cleanup body.
    sys.exit(0)
else:
    assert any("pg_dump" in arg for arg in args)
    if failure == "dump":
        sys.stdout.buffer.write(b"partial-database-dump")
        sys.exit(2)
    sys.stdout.buffer.write(b"test-database-dump")
'''


@unittest.skipUnless(BASH, "Bash is required")
class PortalBackupTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="portal backup ")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.bin = self.root / "bin"
        self.bin.mkdir()
        self.staging = self.root / "staging"
        self.staging.mkdir()
        self.destination = self.root / "encrypted backups"
        self.destination.mkdir()
        self.calls = self.root / "calls.jsonl"
        driver = self.root / "driver.py"
        driver.write_text(DRIVER, encoding="utf-8")
        for tool in ("docker", "gpg"):
            shim = self.bin / tool
            shim.write_text('#!/usr/bin/env bash\nexec "$BACKUP_TEST_PYTHON" "$BACKUP_TEST_DRIVER" '
                            + tool + ' "$@"\n', encoding="utf-8")
            shim.chmod(0o700)
        self.env = dict(os.environ, PATH=str(self.bin) + os.pathsep + os.environ["PATH"],
                        BACKUP_TEST_PYTHON=sys.executable, BACKUP_TEST_DRIVER=str(driver),
                        BACKUP_TEST_BIN=str(self.bin),
                        BACKUP_TEST_CALLS=str(self.calls), BACKUP_DIR=str(self.destination),
                        BACKUP_GPG_RECIPIENT="A" * 40, TMPDIR=str(self.staging),
                        MSYS_NO_PATHCONV="1")
        self.env.pop("BACKUP_TEST_FAIL", None)
        self.env.pop("SPRING_LOCAL_ENV_FILE", None)
        self.env.pop("BACKUP_RETENTION_DAYS", None)

    def run_backup(self, *args, failure=None):
        env = dict(self.env)
        if failure:
            env["BACKUP_TEST_FAIL"] = failure
        command = ('if command -v cygpath >/dev/null; then BACKUP_TEST_BIN=$(cygpath -u "$BACKUP_TEST_BIN"); fi; '
                   'export PATH="$BACKUP_TEST_BIN:$PATH"; '
                   'exec bash infra/scripts/backup-spring-portal.sh "$@"')
        return subprocess.run([BASH, "-c", command, "backup-test", *args],
                              cwd=ROOT, env=env, capture_output=True, text=True, encoding="utf-8")

    def docker_calls(self):
        return [row for row in map(json.loads, self.calls.read_text(encoding="utf-8").splitlines())
                if row[0] == "docker"]

    def run_db_script(self, script, *args):
        command = ('if command -v cygpath >/dev/null; then BACKUP_TEST_BIN=$(cygpath -u "$BACKUP_TEST_BIN"); fi; '
                   'export PATH="$BACKUP_TEST_BIN:$PATH"; exec sh "$@"')
        return subprocess.run([BASH, "-c", command, "db-script-test", script, *args],
                              cwd=ROOT, env=self.env, capture_output=True, text=True, encoding="utf-8")

    def test_old_database_backup_task_cannot_follow_new_root_production_default(self):
        result = self.run_db_script("infra/scripts/backup-db.sh", str(self.destination))
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.docker_calls()
        self.assertEqual(len(calls), 2)
        for call in calls:
            self.assertEqual(call[:6], ["docker", "compose", "--env-file", ".env", "-f", "compose.fastapi.yaml"])

    def test_old_database_log_task_stays_on_legacy_project(self):
        result = self.run_db_script("infra/scripts/cleanup-db-logs.sh")
        self.assertEqual(result.returncode, 0, result.stderr)
        calls = self.docker_calls()
        self.assertEqual(len(calls), 1)
        self.assertEqual(calls[0][:6], ["docker", "compose", "--env-file", ".env", "-f", "compose.fastapi.yaml"])

    def assert_routing(self, expected):
        calls = self.docker_calls()
        self.assertEqual(len(calls), 4)
        for row in calls:
            self.assertEqual(row[:2], ["docker", "compose"])
            self.assertEqual(row[2:2 + len(expected)], expected)
        self.assertEqual(calls[0][-2:], ["config", "--quiet"])
        self.assertTrue(any("pg_dump" in arg for arg in calls[1]))
        self.assertIn("pg_restore", calls[2])
        self.assertIn("nlp", calls[3])

    def assert_bundle(self):
        archives = list(self.destination.glob("*.tar.gz.gpg"))
        self.assertEqual(len(archives), 1)
        with tarfile.open(archives[0], "r:gz") as archive:
            self.assertEqual(set(archive.getnames()), {"postgres.dump", "nlp-state.tar.gz"})
            self.assertEqual(archive.extractfile("postgres.dump").read(), b"test-database-dump")
            self.assertEqual(archive.extractfile("nlp-state.tar.gz").read(), b"test-nlp-state")
        self.assertEqual(list(self.staging.iterdir()), [])

    def test_default_development_selection_is_preserved(self):
        result = self.run_backup()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assert_routing(["--env-file", ".env.spring-local", "-f", "infra/compose.spring-local.yaml",
                             "-f", "infra/compose.spring-proxy.yaml", "-f", "infra/compose.spring-nlp.yaml"])
        self.assert_bundle()

    def test_production_selection_and_paths_with_spaces_reach_all_operations(self):
        selection = ["--env-file", "local-data/operator env/check.env", "-p", "isolated-production",
                     "-f", "infra/compose.production.yaml"]
        result = self.run_backup(*selection)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assert_routing(selection)
        self.assert_bundle()

    def test_failed_config_snapshot_or_encryption_keeps_previous_backup_and_cleans_partial_files(self):
        previous = self.destination / "spring-portal-20000101T000000Z-ABC123.tar.gz.gpg"
        previous.write_bytes(b"keep-previous-backup")
        old = time.time() - 20 * 86400
        os.utime(previous, (old, old))
        for failure in ("config", "dump", "index", "nlp", "encrypt"):
            with self.subTest(failure=failure):
                result = self.run_backup("--env-file", "production.env", "-f", "infra/compose.production.yaml",
                                         failure=failure)
                self.assertNotEqual(result.returncode, 0)
                self.assertEqual(previous.read_bytes(), b"keep-previous-backup")
                self.assertEqual(list(self.destination.iterdir()), [previous])
                self.assertEqual(list(self.staging.iterdir()), [])
                self.assertTrue(self.calls.exists(), "The intended test commands must have run")

    def test_success_expires_only_owned_old_backups_in_selected_destination(self):
        previous = self.destination / "spring-portal-20000101T000000Z-ABC123.tar.gz.gpg"
        unrelated = self.destination / "another-project.tar.gz.gpg"
        sibling = self.root / "another-project"
        sibling.mkdir()
        other_project = sibling / previous.name
        old = time.time() - 20 * 86400
        for path in (previous, unrelated, other_project):
            path.write_bytes(b"old-backup")
            os.utime(path, (old, old))
        result = self.run_backup("--env-file", "production.env", "-f", "infra/compose.production.yaml")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertFalse(previous.exists())
        self.assertEqual(unrelated.read_bytes(), b"old-backup")
        self.assertEqual(other_project.read_bytes(), b"old-backup")
        self.assertEqual(len(list(self.destination.glob("spring-portal-*.tar.gz.gpg"))), 1)


if __name__ == "__main__":
    unittest.main()
