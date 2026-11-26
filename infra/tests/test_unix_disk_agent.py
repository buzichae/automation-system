import importlib.util
import io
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

    def test_configured_values_reach_monitor_from_generated_plist(self):
        target = Path('/tmp/portal data/업무 자료').resolve()
        payload = builder.build_plist(Path('/tmp/project'), '/usr/bin/python3',
                                      path=target, threshold=75, cooldown_hours=12)
        loaded = plistlib.loads(plistlib.dumps(payload))
        with patch.object(runner.subprocess, 'run', return_value=subprocess.CompletedProcess([], 0)) as child:
            self.assertEqual(runner.main(loaded['ProgramArguments'][3:]), 0)
            command = child.call_args.args[0]
            self.assertEqual(command[command.index('--path') + 1], str(target))
            self.assertEqual(command[command.index('--threshold') + 1], '75')
            self.assertEqual(command[command.index('--cooldown-hours') + 1], '12')

    def test_invalid_settings_fail_before_files_or_child_process(self):
        for entry in (builder, runner):
            for argv in (['--threshold', '0'], ['--threshold', '101'],
                         ['--cooldown-hours', '0'], ['--cooldown-hours', '169']):
                with self.subTest(entry=entry.__name__, argv=argv), \
                     patch('sys.stderr', new_callable=io.StringIO), \
                     patch.object(Path, 'mkdir') as mkdir, \
                     patch.object(runner.subprocess, 'run') as child:
                    with self.assertRaises(SystemExit) as result:
                        entry.main(argv)
                    self.assertEqual(result.exception.code, 2)
                    mkdir.assert_not_called()
                    child.assert_not_called()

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
            command = child.call_args.args[0]
            self.assertEqual(command[command.index('--threshold') + 1], '80')
            self.assertEqual(command[command.index('--cooldown-hours') + 1], '6')


if __name__ == '__main__':
    unittest.main()
