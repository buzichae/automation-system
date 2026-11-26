"""Generate, never install or start, a daily backup LaunchAgent. Python 3.10+."""
import os
from pathlib import Path
import plistlib
import sys

from run_portal_backup import parser_for, runner_arguments

ROOT = Path(__file__).resolve().parents[2]
LABEL = "local.ax-portal-team2.backup"


def build_plist(root, python, args):
    root = root.resolve()
    return {
        "Label": LABEL,
        "ProgramArguments": [str(Path(python).absolute()), "-B", str(root / "infra/scripts/run_portal_backup.py"),
                             *runner_arguments(args, root)],
        "WorkingDirectory": str(root),
        "StartCalendarInterval": {"Hour": args.hour, "Minute": args.minute},
        "StandardOutPath": "/dev/null",
        "StandardErrorPath": "/dev/null",
        "EnvironmentVariables": {"HOME": str(Path.home()), "PYTHONUNBUFFERED": "1"},
    }


def main(argv=None):
    parser = parser_for(__doc__)
    parser.add_argument("--hour", type=int, choices=range(24), default=9, metavar="0..23")
    parser.add_argument("--minute", type=int, choices=range(60), default=30, metavar="0..59")
    args = parser.parse_args(argv)
    try:
        payload = build_plist(ROOT, sys.executable, args)
    except ValueError:
        parser.error("Choose paired Compose global options including --env-file and -f/--file")
    output = ROOT / "local-data/launchd" / (LABEL + ".plist")
    output.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
    try:
        with output.open("xb") as stream:
            plistlib.dump(payload, stream)
    except FileExistsError:
        parser.error("Generated plist exists; inspect and preserve it before replacing it")
    print("Generated:", output)
    print(f"Daily {args.hour:02d}:{args.minute:02d} in the Mac's system timezone. Not installed or started.")


if __name__ == "__main__":
    os.umask(0o077)
    main()
