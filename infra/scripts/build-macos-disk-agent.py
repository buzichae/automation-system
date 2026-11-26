"""Generate a launchd plist; never installs or starts it. Python 3.10+."""
import argparse
import os
from pathlib import Path
import plistlib
import sys

ROOT = Path(__file__).resolve().parents[2]
LABEL = "local.ax-portal-team2.disk-alert"


def build_plist(root, python, send_slack=False, *, path=None, threshold=80, cooldown_hours=6):
    root = root.resolve()
    arguments = [str(Path(python).absolute()), "-B", str(root / "infra/scripts/run-unix-disk-alert.py")]
    target = (Path(path) if path is not None else root / "local-data").resolve()
    arguments.extend(["--path", str(target), "--threshold", str(threshold),
                      "--cooldown-hours", str(cooldown_hours)])
    if send_slack:
        arguments.append("--send-slack")
    return {
        "Label": LABEL,
        "ProgramArguments": arguments,
        "WorkingDirectory": str(root),
        "StartInterval": 3600,
        "RunAtLoad": True,
        "StandardOutPath": str(root / "local-data/unix-disk-alert-runs/agent.stdout.log"),
        "StandardErrorPath": str(root / "local-data/unix-disk-alert-runs/agent.stderr.log"),
        "EnvironmentVariables": {"PATH": "/usr/bin:/bin:/usr/sbin:/sbin", "PYTHONUNBUFFERED": "1"},
    }


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--send-slack", action="store_true", help="Generate a delivery-enabled agent; default is preview only")
    parser.add_argument("--path", type=Path, default=ROOT / "local-data", help="Host directory on the filesystem to monitor")
    parser.add_argument("--threshold", type=int, default=80, choices=range(1, 101), metavar="1..100")
    parser.add_argument("--cooldown-hours", type=int, default=6, choices=range(1, 169), metavar="1..168")
    args = parser.parse_args(argv)
    output_dir = ROOT / "local-data/launchd"
    output_dir.mkdir(parents=True, exist_ok=True, mode=0o700)
    (ROOT / "local-data/unix-disk-alert-runs").mkdir(parents=True, exist_ok=True, mode=0o700)
    output = output_dir / (LABEL + ".plist")
    try:
        # Refuse silent replacement of an existing host configuration.
        with output.open("xb") as destination:
            plistlib.dump(build_plist(ROOT, sys.executable, args.send_slack,
                                     path=args.path, threshold=args.threshold,
                                     cooldown_hours=args.cooldown_hours), destination)
    except FileExistsError:
        parser.error("Generated plist already exists. Inspect it before replacing it.")
    print("Generated:", output)
    print("Mode:", "Slack delivery enabled" if args.send_slack else "preview only")
    print("Not installed. Run generation on the target Mac so absolute paths are correct.")


if __name__ == "__main__":
    os.umask(0o077)
    main()
