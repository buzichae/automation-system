"""Generate, never install/start, portal recovery after user login. Python 3.10+."""
import os
from pathlib import Path
import plistlib
import sys

from run_portal_startup import parser_for, runner_arguments

ROOT = Path(__file__).resolve().parents[2]
LABEL = "local.ax-portal-team2.startup"


def build_plist(root, python, args):
    root = root.resolve()
    return {
        "Label": LABEL,
        "ProgramArguments": [str(Path(python).absolute()), "-B", str(root / "infra/scripts/run_portal_startup.py"),
                             *runner_arguments(args, root)],
        "WorkingDirectory": str(root),
        "RunAtLoad": True,
        "KeepAlive": {"SuccessfulExit": False},
        "ThrottleInterval": 60,
        "StandardOutPath": "/dev/null",
        "StandardErrorPath": "/dev/null",
        "EnvironmentVariables": {"HOME": str(Path.home()), "PYTHONUNBUFFERED": "1"},
    }


def main(argv=None):
    parser = parser_for(__doc__)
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
    print("Not installed. Does not configure or start Colima. Generate on the target Mac.")


if __name__ == "__main__":
    os.umask(0o077)
    main()
