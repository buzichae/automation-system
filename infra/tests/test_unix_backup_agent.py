"""Offline scheduler/runner boundaries; no real Docker, keys, network or launchctl."""
import contextlib
import importlib.util
import io
import json
from pathlib import Path
import plistlib
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1] / "scripts"
sys.path.insert(0, str(SCRIPTS))
import run_portal_backup as runner

spec = importlib.util.spec_from_file_location("macos_backup_agent", SCRIPTS / "build-macos-backup-agent.py")
builder = importlib.util.module_from_spec(spec)
spec.loader.exec_module(builder)
sys.path.pop(0)


class BackupAgentTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="backup agent ")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.bin = self.root / "tools"
        self.bin.mkdir()
        for tool in ("docker", "gpg"):
            executable = self.bin / tool
            executable.write_text("#!/bin/sh\nexit 0\n")
            executable.chmod(0o700)
        self.destination = self.root / "로컬 백업 폴더"
        self.destination.mkdir()
        self.script = self.root / "infra/scripts/backup-spring-portal.sh"
        self.script.parent.mkdir(parents=True)
        self.script.write_text('''#!/bin/bash
printf '%s\\0' "$@" > "$BACKUP_DIR/arguments.bin"
printf '%s\\n' "$BACKUP_DIR" "$BACKUP_GPG_RECIPIENT" "$BACKUP_RETENTION_DAYS" "$DOCKER_CONTEXT" "${DOCKER_HOST-unset}" "${GNUPGHOME-unset}" > "$BACKUP_DIR/environment.txt"
command -v docker > "$BACKUP_DIR/docker.txt"
command -v gpg > "$BACKUP_DIR/gpg.txt"
echo 'sensitive child output must not be forwarded'
echo 'sensitive child error must not be forwarded' >&2
exit 0
''')
        self.argv = ["--backup-dir", str(self.destination), "--recipient", "A" * 40,
                     "--docker-context", "colima-approved", "--docker", str(self.bin / "docker"),
                     "--gpg", str(self.bin / "gpg"), "--bash", shutil.which("bash") or "/bin/bash"]

    def args(self, *extra):
        return runner.parser_for("test").parse_args([*self.argv, *extra])

    def status(self):
        return json.loads((self.root / "local-data/backup-runs/status.json").read_text())

    def test_plist_daily_default_and_explicit_production_selection(self):
        with patch.object(builder, "ROOT", self.root), contextlib.redirect_stdout(io.StringIO()):
            builder.main(self.argv)
        path = self.root / "local-data/launchd" / (builder.LABEL + ".plist")
        payload = plistlib.loads(path.read_bytes())
        self.assertEqual(payload["StartCalendarInterval"], {"Hour": 9, "Minute": 30})
        self.assertNotIn("KeepAlive", payload)
        self.assertNotIn("RunAtLoad", payload)
        self.assertEqual(payload["WorkingDirectory"], str(self.root))
        arguments = payload["ProgramArguments"][3:]
        args = runner.parser_for("test").parse_args(arguments)
        self.assertEqual(args.backup_dir, self.destination)
        self.assertEqual(runner.compose_options(args, self.root), ["--env-file", str(self.root / ".env.production"),
                                                               "-f", str(self.root / "infra/compose.production.yaml")])
        self.assertNotIn("BACKUP_GPG_RECIPIENT", payload["EnvironmentVariables"])

    def test_custom_time_and_compose_arguments_round_trip(self):
        options = ["--env-file", "local-config/운영 환경.env", "-p", "approved-production",
                   "-f", "infra/compose.production.yaml", "-f", "infra/compose.production.https.yaml"]
        with patch.object(builder, "ROOT", self.root), contextlib.redirect_stdout(io.StringIO()):
            builder.main([*self.argv, "--hour", "10", "--minute", "5", "--", *options])
        payload = plistlib.loads((self.root / "local-data/launchd" / (builder.LABEL + ".plist")).read_bytes())
        self.assertEqual(payload["StartCalendarInterval"], {"Hour": 10, "Minute": 5})
        args = runner.parser_for("test").parse_args(payload["ProgramArguments"][3:])
        self.assertEqual(runner.compose_options(args, self.root), options)

    def test_existing_generated_plist_is_not_overwritten_or_installed(self):
        with patch.object(builder, "ROOT", self.root), contextlib.redirect_stdout(io.StringIO()), \
             contextlib.redirect_stderr(io.StringIO()), patch.object(subprocess, "run") as child:
            builder.main(self.argv)
            path = self.root / "local-data/launchd" / (builder.LABEL + ".plist")
            previous = path.read_bytes()
            with self.assertRaises(SystemExit):
                builder.main([*self.argv, "--hour", "8"])
            self.assertEqual(path.read_bytes(), previous)
            child.assert_not_called()

    def test_invalid_settings_fail_before_generation(self):
        cases = [["--hour", "24"], ["--minute", "60"], ["--retention-days", "0"],
                 ["--recipient", "not-a-fingerprint"], ["--backup-dir", "relative/path"],
                 ["--", "--env-file", "test.env"], ["--", "down"]]
        with patch.object(builder, "ROOT", self.root), contextlib.redirect_stderr(io.StringIO()):
            for extra in cases:
                with self.subTest(extra=extra), self.assertRaises(SystemExit):
                    builder.main([*self.argv, *extra])
        self.assertFalse((self.root / "local-data").exists())

    def test_actual_child_receives_host_values_context_tools_and_custom_project(self):
        options = ["--env-file", "local-config/시험 환경.env", "-p", "test-only", "-f", "infra/compose.production.yaml"]
        output = io.StringIO()
        with patch.object(runner, "ROOT", self.root), patch.dict(runner.os.environ, {"DOCKER_HOST": "wrong", "GNUPGHOME": "wrong"}), \
             contextlib.redirect_stdout(output):
            self.assertEqual(runner.main([*self.argv, "--retention-days", "21", "--", *options]), 0)
        actual = (self.destination / "arguments.bin").read_bytes().decode().rstrip("\0").split("\0")
        self.assertEqual(actual, options)
        self.assertEqual((self.destination / "environment.txt").read_text().splitlines(),
                         [str(self.destination), "A" * 40, "21", "colima-approved", "unset", "unset"])
        self.assertEqual((self.destination / "docker.txt").read_text().strip(), str(self.bin / "docker"))
        self.assertEqual((self.destination / "gpg.txt").read_text().strip(), str(self.bin / "gpg"))
        self.assertNotIn("sensitive", output.getvalue())
        self.assertEqual(self.status()["result"], "success")
        self.assertEqual(self.status()["last_success_at_utc"], self.status()["finished_at_utc"])

    def test_failure_preserves_last_success_and_records_exit_code(self):
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(runner.run_backup(self.args(), self.root), 0)
            success = self.status()["last_success_at_utc"]
            self.script.write_text("exit 7\n")
            self.assertEqual(runner.run_backup(self.args(), self.root), 1)
        status = self.status()
        self.assertEqual(status["result"], "failed")
        self.assertEqual(status["exit_code"], 7)
        self.assertEqual(status["last_success_at_utc"], success)
        self.assertNotIn(str(self.destination), json.dumps(status))

    def test_unavailable_bash_records_failure(self):
        args = self.args("--bash", str(self.root / "missing/bash"))
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(runner.run_backup(args, self.root), 1)
        self.assertEqual(self.status()["result"], "failed")

    def test_simultaneous_run_does_not_launch_or_replace_status(self):
        import fcntl

        directory = self.root / "local-data/backup-runs"
        directory.mkdir(parents=True)
        status = directory / "status.json"
        status.write_text('{"result":"running"}')
        with (directory / ".lock").open("a") as lock, \
             patch.object(subprocess, "run") as child, contextlib.redirect_stderr(io.StringIO()):
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            self.assertEqual(runner.run_backup(self.args(), self.root), 75)
            self.assertEqual(status.read_text(), '{"result":"running"}')
            child.assert_not_called()


if __name__ == "__main__":
    unittest.main()
