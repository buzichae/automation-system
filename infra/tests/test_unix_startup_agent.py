"""Recovery boundaries with a fake Docker executable; no daemon, network or launchctl."""
import contextlib
import importlib.util
import io
import json
import os
from pathlib import Path
import plistlib
import sys
import tempfile
import unittest
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1] / "scripts"
sys.path.insert(0, str(SCRIPTS))
import run_portal_startup as runner

spec = importlib.util.spec_from_file_location("macos_startup_agent", SCRIPTS / "build-macos-startup-agent.py")
builder = importlib.util.module_from_spec(spec)
spec.loader.exec_module(builder)
sys.path.pop(0)

DRIVER = r'''
import json, os
from pathlib import Path
import sys, time
root = Path(os.environ['STARTUP_TEST_ROOT'])
args = sys.argv[1:]
with (root / 'calls.jsonl').open('a') as stream:
    stream.write(json.dumps({'args': args, 'context': os.environ.get('DOCKER_CONTEXT'),
                             'host': os.environ.get('DOCKER_HOST'), 'config': os.environ.get('DOCKER_CONFIG'),
                             'project': os.environ.get('COMPOSE_PROJECT_NAME')}) + '\n')
mode = (root / 'mode.txt').read_text()
if 'info' in args:
    if mode == 'slow': time.sleep(5)
    sys.exit(1 if mode == 'offline' else 0)
if 'config' in args:
    print('private configuration must not be forwarded', file=sys.stderr)
    sys.exit(2 if mode == 'bad-config' else 0)
if 'start' in args:
    (root / 'started').touch()
    sys.exit(3 if mode == 'start-fails' else 0)
if 'ps' in args:
    if mode == 'bad-json': print('private-invalid-output'); sys.exit(0)
    names = ['db', 'nlp', 'spring', 'frontend']
    if mode == 'missing': names.pop()
    records = [{'ID': 'test-' + name, 'Service': name,
                'State': 'running' if (root / 'started').exists() else 'exited',
                'Health': 'unhealthy' if mode == 'unhealthy' else 'healthy'} for name in names]
    if mode == 'lines':
        for row in records: print(json.dumps(row))
    else: print(json.dumps(records))
    sys.exit(0)
sys.exit(99)
'''


class StartupAgentTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(prefix="portal startup ")
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.docker = self.root / "도구 폴더/docker"
        self.docker.parent.mkdir()
        self.docker.write_text("#!" + sys.executable + "\n" + DRIVER)
        self.docker.chmod(0o700)
        self.mode("normal")
        self.options = ["--env-file", "local-config/운영 환경.env", "-p", "approved-portal",
                        "-f", "infra/compose.production.yaml", "-f", "infra/compose.production.https.yaml"]
        self.argv = ["--docker", str(self.docker), "--docker-context", "approved-context", "--", *self.options]
        environment = patch.dict(os.environ, {"STARTUP_TEST_ROOT": str(self.root),
                                              "DOCKER_HOST": "wrong-endpoint", "DOCKER_CONFIG": "wrong-config",
                                              "COMPOSE_PROJECT_NAME": "wrong-project"})
        environment.start()
        self.addCleanup(environment.stop)

    def mode(self, value):
        (self.root / "mode.txt").write_text(value)

    def run_recovery(self):
        with patch.object(runner, "ROOT", self.root), contextlib.redirect_stdout(io.StringIO()):
            return runner.main(self.argv)

    def status(self):
        return json.loads((self.root / "local-data/startup-runs/status.json").read_text())

    def calls(self):
        return [json.loads(line) for line in (self.root / "calls.jsonl").read_text().splitlines()]

    def test_login_agent_retries_only_failure_and_keeps_explicit_selection(self):
        with patch.object(builder, "ROOT", self.root), contextlib.redirect_stdout(io.StringIO()):
            builder.main(self.argv)
        path = self.root / "local-data/launchd" / (builder.LABEL + ".plist")
        original = path.read_bytes()
        payload = plistlib.loads(original)
        self.assertTrue(payload["RunAtLoad"])
        self.assertEqual(payload["KeepAlive"], {"SuccessfulExit": False})
        self.assertEqual(payload["ThrottleInterval"], 60)
        args = runner.parser_for("test").parse_args(payload["ProgramArguments"][3:])
        self.assertEqual(args.docker, self.docker)
        self.assertEqual(args.docker_context, "approved-context")
        self.assertEqual(runner.compose_options(args, self.root), self.options)
        self.assertFalse((self.root / "calls.jsonl").exists())
        with patch.object(builder, "ROOT", self.root), contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            builder.main(self.argv)
        self.assertEqual(path.read_bytes(), original)

    def test_only_existing_services_start_and_context_is_pinned(self):
        self.assertEqual(self.run_recovery(), 0)
        calls = self.calls()
        for row in calls:
            self.assertEqual(row['args'][:2], ['--context', 'approved-context'])
            self.assertEqual(row['context'], 'approved-context')
            self.assertIsNone(row['host'])
            self.assertIsNone(row['config'])
            self.assertIsNone(row['project'])
        commands = [row['args'][2:] for row in calls]
        self.assertEqual(commands[0], ['info', '--format', '{{.ServerVersion}}'])
        self.assertEqual(commands[1], ['compose', *self.options, 'config', '--quiet'])
        self.assertEqual(commands[3], ['compose', *self.options, 'start', *runner.SERVICES])
        self.assertEqual(len(commands), 5)
        self.assertEqual(self.status()['result'], 'success')
        self.assertEqual(self.status()['stage'], 'complete')
        self.assertNotIn('private', json.dumps(self.status()))

    def test_json_lines_are_supported_and_default_is_production(self):
        self.mode('lines')
        self.assertEqual(self.run_recovery(), 0)
        args = runner.parser_for('test').parse_args(self.argv[:4])
        self.assertEqual(runner.compose_options(args, self.root), ['--env-file', str(self.root / '.env.production'),
                                                               '-f', str(self.root / 'infra/compose.production.yaml')])

    def test_offline_engine_invalid_configuration_or_missing_container_cannot_start(self):
        for mode, stage in [('offline', 'docker'), ('bad-config', 'config'), ('missing', 'preflight'), ('bad-json', 'preflight')]:
            with self.subTest(mode=mode):
                self.mode(mode)
                self.assertEqual(self.run_recovery(), 1)
                self.assertEqual(self.status()['stage'], stage)
                self.assertFalse((self.root / 'started').exists())
        self.assertFalse(any('start' in row['args'] for row in self.calls()))

    def test_start_failure_and_unhealthy_services_are_not_success(self):
        self.mode('start-fails')
        self.assertEqual(self.run_recovery(), 1)
        self.assertEqual(self.status()['stage'], 'start')
        self.mode('unhealthy')
        with patch.object(runner.time, 'monotonic', side_effect=[0, 1000]):
            self.assertEqual(self.run_recovery(), 1)
        self.assertEqual(self.status()['reason'], 'services_not_healthy')

    def test_later_failure_preserves_last_success(self):
        self.assertEqual(self.run_recovery(), 0)
        success = self.status()['last_success_at_utc']
        self.mode('offline')
        self.assertEqual(self.run_recovery(), 1)
        self.assertEqual(self.status()['last_success_at_utc'], success)

    def test_probe_timeout_stops_child_and_records_failure(self):
        self.mode('slow')
        with patch.object(runner, 'PROBE_TIMEOUT', 0.05):
            self.assertEqual(self.run_recovery(), 1)
        self.assertEqual(self.status()['reason'], 'command_timeout')
        self.assertFalse((self.root / 'started').exists())

    def test_duplicate_services_are_rejected(self):
        rows = [{'ID': 'test-id', 'Service': 'db'}, {'ID': 'another', 'Service': 'db'}]
        with self.assertRaises(runner.StartupFailure):
            runner.service_states(json.dumps(rows))

    def test_concurrent_run_does_not_launch_commands(self):
        import fcntl

        directory = self.root / 'local-data/startup-runs'
        directory.mkdir(parents=True)
        with (directory / '.lock').open('a') as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            self.assertEqual(self.run_recovery(), 75)
        self.assertFalse((self.root / 'calls.jsonl').exists())

    def test_invalid_wait_limit_is_rejected_before_generation(self):
        with patch.object(builder, 'ROOT', self.root), contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            builder.main([*self.argv[:4], '--wait-timeout', '0'])
        self.assertFalse((self.root / 'local-data').exists())

    def test_empty_context_is_rejected_before_generation(self):
        with patch.object(builder, 'ROOT', self.root), contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            builder.main(['--docker', str(self.docker), '--docker-context', ''])
        self.assertFalse((self.root / 'local-data').exists())


if __name__ == '__main__':
    unittest.main()
