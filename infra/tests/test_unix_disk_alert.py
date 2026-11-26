"""Offline tests: no real Slack or scheduler operations."""
import importlib.util
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

SCRIPT = Path(__file__).resolve().parents[1] / "scripts/notify-disk-usage.py"
spec = importlib.util.spec_from_file_location("unix_disk_alert", SCRIPT)
alert = importlib.util.module_from_spec(spec)
spec.loader.exec_module(alert)


class DiskAlertTests(unittest.TestCase):
    def test_success_then_duplicate_and_expiry(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with patch.object(alert, "post_slack") as sender:
                self.assertEqual(alert.deliver_once(root, root / "state", "unused", "warning"), "SENT")
                self.assertEqual(alert.deliver_once(root, root / "state", "unused", "warning"), "SUPPRESSED")
                sender.assert_called_once()
                state = next((root / "state").glob("*.json"))
                state.write_text(json.dumps({"last_sent_utc": alert.time.time() - 7 * 3600}))
                self.assertEqual(alert.deliver_once(root, root / "state", "unused", "warning"), "SENT")
                self.assertEqual(sender.call_count, 2)

    def test_failed_send_does_not_record_success_and_can_retry(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with patch.object(alert, "post_slack", side_effect=RuntimeError("offline")):
                with self.assertRaises(RuntimeError):
                    alert.deliver_once(root, root / "state", "unused", "warning")
            self.assertEqual(list((root / "state").glob("*.json")), [])
            with patch.object(alert, "post_slack"):
                self.assertEqual(alert.deliver_once(root, root / "state", "unused", "warning"), "SENT")

    def test_dry_run_does_not_send_or_write_state(self):
        completed = subprocess.CompletedProcess([], 2, "Status=WARNING\nUsedPercent=80\nAvailableGiB=20\n")
        with patch.object(alert.subprocess, "run", return_value=completed), patch.object(alert, "deliver_once") as delivery:
            self.assertEqual(alert.main([]), 2)
            delivery.assert_not_called()

    def test_normal_does_not_send(self):
        with patch.object(alert.subprocess, "run", return_value=subprocess.CompletedProcess([], 0, "")), patch.object(alert, "deliver_once") as delivery:
            self.assertEqual(alert.main(["--send-slack"]), 0)
            delivery.assert_not_called()

    def test_invalid_webhook_does_not_open_network(self):
        with patch.object(alert.urllib.request, "build_opener") as opener:
            with self.assertRaises(RuntimeError):
                alert.post_slack("https://example.com/not-a-webhook", "warning")
            opener.assert_not_called()


if __name__ == "__main__":
    unittest.main()
