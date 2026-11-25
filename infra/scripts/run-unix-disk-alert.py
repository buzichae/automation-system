"""launchd entry point. Default: no Slack delivery. Python 3.10+."""
import argparse
from datetime import datetime, timezone
import os
from pathlib import Path
import stat
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]


def load_webhook(secret_file):
    info = secret_file.lstat()
    if not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid() or info.st_mode & 0o077:
        raise RuntimeError("Webhook file must be a regular file owned by this user with mode 600 or stricter.")
    value = secret_file.read_text().strip()
    if not value:
        raise RuntimeError("Webhook file is empty.")
    return value


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--send-slack", action="store_true")
    parser.add_argument("--path", type=Path, default=ROOT / "local-data")
    parser.add_argument("--threshold", type=int, default=80, choices=range(1, 101), metavar="1..100")
    parser.add_argument("--cooldown-hours", type=int, default=6, choices=range(1, 169), metavar="1..168")
    args = parser.parse_args(argv)
    print(datetime.now(timezone.utc).isoformat(), flush=True)
    try:
        environment = os.environ.copy()
        if args.send_slack and not environment.get("DISK_ALERT_SLACK_WEBHOOK_URL"):
            environment["DISK_ALERT_SLACK_WEBHOOK_URL"] = load_webhook(ROOT / "local-data/disk-alert-webhook.txt")
        command = [sys.executable, "-B", str(ROOT / "infra/scripts/notify-disk-usage.py"),
                   "--path", str(args.path), "--threshold", str(args.threshold),
                   "--cooldown-hours", str(args.cooldown_hours)]
        if args.send_slack:
            command.append("--send-slack")
        result = subprocess.run(command, env=environment, timeout=60, check=False)
        return 0 if result.returncode in (0, 2) else 1
    except (OSError, RuntimeError, subprocess.TimeoutExpired):
        print("ERROR: disk monitor failed; inspect host configuration. No secret details logged.", file=sys.stderr)
        return 1


if __name__ == "__main__":
    os.umask(0o077)
    sys.exit(main())
