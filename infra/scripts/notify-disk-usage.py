"""macOS/Linux disk alerts. Python 3.10+, standard library only."""
import argparse
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
import urllib.request

ROOT = Path(__file__).resolve().parents[2]


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def post_slack(webhook, message):
    if not re.fullmatch(r"https://hooks\.slack\.com/services/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+/[A-Za-z0-9_-]+", webhook):
        raise RuntimeError("Set a valid DISK_ALERT_SLACK_WEBHOOK_URL environment variable.")
    request = urllib.request.Request(
        webhook, data=json.dumps({"text": message}).encode("utf-8"),
        headers={"Content-Type": "application/json; charset=utf-8"}, method="POST",
    )
    try:
        with urllib.request.build_opener(NoRedirect()).open(request, timeout=15) as response:
            if response.status != 200 or response.read(1024).strip() != b"ok":
                raise RuntimeError("Unexpected response")
    except Exception:
        # Never expose the URL, HTTP response or original exception.
        raise RuntimeError("Slack delivery failed; notification state was not updated.") from None


def deliver_once(path, state_dir, webhook, message, cooldown_hours=6):
    state_dir.mkdir(parents=True, exist_ok=True, mode=0o700)
    key = hashlib.sha256(str(path.resolve()).encode()).hexdigest()
    state_file = state_dir / (key + ".json")
    with (state_dir / (key + ".lock")).open("a") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise RuntimeError("Another alert check is already running.") from None
        now = time.time()
        if state_file.exists():
            try:
                previous = float(json.loads(state_file.read_text())["last_sent_utc"])
            except (ValueError, KeyError, TypeError):
                raise RuntimeError("Invalid notification state; inspect it before retrying.") from None
            if now - previous < cooldown_hours * 3600:
                return "SUPPRESSED"
        post_slack(webhook, message)
        temporary = None
        try:
            with tempfile.NamedTemporaryFile(mode="w", dir=state_dir, delete=False) as output:
                temporary = Path(output.name)
                json.dump({"last_sent_utc": time.time()}, output)
            os.replace(temporary, state_file)
        finally:
            if temporary is not None and temporary.exists():
                temporary.unlink()
        return "SENT"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--path", type=Path, default=ROOT / "local-data")
    parser.add_argument("--threshold", type=int, default=80, choices=range(1, 101), metavar="1..100")
    parser.add_argument("--cooldown-hours", type=int, default=6, choices=range(1, 169), metavar="1..168")
    parser.add_argument("--send-slack", action="store_true")
    args = parser.parse_args(argv)
    try:
        result = subprocess.run(
            ["sh", str(ROOT / "infra/scripts/check-disk-usage.sh"), str(args.path), str(args.threshold)],
            capture_output=True, text=True, check=False,
        )
        if result.returncode not in (0, 2):
            raise RuntimeError("Disk check failed; check the target directory and df availability.")
        if result.returncode == 0:
            print("OK: disk usage is below the threshold. No message sent.")
            return 0
        fields = dict(line.split("=", 1) for line in result.stdout.splitlines())
        # Do not transmit usernames, hostname, filesystem path or credentials.
        message = (f"[AX Portal] Disk warning (Mac/Linux): used {fields['UsedPercent']}% "
                   f"(threshold {args.threshold}%), available {fields['AvailableGiB']} GiB.")
        if not args.send_slack:
            print("DRY RUN: " + message)
            return 2
        status = deliver_once(args.path, ROOT / "local-data/unix-disk-alerts",
                              os.environ.get("DISK_ALERT_SLACK_WEBHOOK_URL", ""),
                              message, args.cooldown_hours)
        print(status + ": disk warning.")
        return 2
    except (OSError, RuntimeError, ValueError, KeyError):
        print("ERROR: disk check or notification failed. Inspect local configuration; no secret details logged.", file=sys.stderr)
        return 1


if __name__ == "__main__":
    os.umask(0o077)
    sys.exit(main())
