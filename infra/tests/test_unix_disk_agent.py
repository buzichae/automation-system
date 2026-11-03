import importlib.util
from pathlib import Path
import plistlib
import tempfile
import unittest
from unittest.mock import patch
import subprocess


def load(name, file):
    path = Path(__file__).resolve().parents[1] / "scripts" / file
    spec = importlib.util.spec_from_file_location(name, path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


builder = load("disk_agent_builder", "build-macos-disk-agent.py")
runner = load("disk_agent_runner", "run-unix-disk-alert.py")


class AgentTests(unittest.TestCase):
    def test_plist_round_trip_with_spaces_and_preview_default(self):
        payload = builder.build_plist(Path('/Users/example/팀 프로젝트'), '/opt/homebrew/bin/python3')
        loaded = plistlib.loads(plistlib.dumps(payload))
        self.assertEqual(loaded['StartInterval'], 3600)
        self.assertNotIn('--send-slack', loaded['ProgramArguments'])
        self.assertEqual(loaded['ProgramArguments'][2], '/Users/example/팀 프로젝트/infra/scripts/run-unix-disk-alert.py')
        self.assertNotIn('DISK_ALERT_SLACK_WEBHOOK_URL', loaded['EnvironmentVariables'])

    def test_send_requires_explicit_option(self):
        payload = builder.build_plist(Path('/tmp/project'), '/usr/bin/python3', True)
        self.assertIn('--send-slack', payload['ProgramArguments'])

    def test_private_secret_and_broad_permissions_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            secret = Path(directory) / 'secret.txt'
            secret.write_text('test-only-not-a-real-secret')
            secret.chmod(0o600)
            self.assertEqual(runner.load_webhook(secret), 'test-only-not-a-real-secret')
            secret.chmod(0o644)
            with self.assertRaises(RuntimeError):
                runner.load_webhook(secret)

    def test_warning_is_success_for_scheduler_and_default_does_not_load_secret(self):
        with patch.object(runner, 'load_webhook') as secret, patch.object(runner.subprocess, 'run', return_value=subprocess.CompletedProcess([], 2)) as child:
            self.assertEqual(runner.main([]), 0)
            secret.assert_not_called()
            self.assertNotIn('--send-slack', child.call_args.args[0])


if __name__ == '__main__':
    unittest.main()
