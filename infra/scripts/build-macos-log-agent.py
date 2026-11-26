"""Generate, but never install, the host log collector's launchd agent. Python 3.10+."""
import argparse
import os
from pathlib import Path
import plistlib
import shutil
import sys

ROOT = Path(__file__).resolve().parents[2]
LABEL = "local.ax-portal-team2.logs"


def build_plist(root, python, docker, context, output, compose_args):
    return {
        "Label": LABEL,
        "ProgramArguments": [str(Path(python).absolute()), "-B",
                             str(root.resolve() / "infra/scripts/collect-portal-logs.py"),
                             "--docker", str(Path(docker).absolute()), "--docker-context", context,
                             "--output", str(output.absolute()), "--quiet", "--", *compose_args],
        "WorkingDirectory": str(root.resolve()),
        "RunAtLoad": True,
        "KeepAlive": True,
        "ThrottleInterval": 30,
        "StandardOutPath": "/dev/null",
        "StandardErrorPath": "/dev/null",
        "EnvironmentVariables": {
            "HOME": str(Path.home()),
            "PATH": os.pathsep.join([str(Path(docker).absolute().parent), str(Path(python).absolute().parent),
                                     "/usr/bin", "/bin", "/usr/sbin", "/sbin"]),
            "PYTHONUNBUFFERED": "1",
        },
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=ROOT / "local-data/service-logs")
    parser.add_argument("--docker", default=shutil.which("docker"))
    parser.add_argument("--docker-context", required=True, help="Use the same context as the verified --once run")
    parser.add_argument("compose_args", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    if not args.docker:
        parser.error("Docker CLI not found; provide its absolute path with --docker")
    compose_args = args.compose_args[1:] if args.compose_args[:1] == ["--"] else args.compose_args
    if not compose_args:
        compose_args = ["--env-file", str(ROOT / ".env.production"), "-f", str(ROOT / "infra/compose.production.yaml")]
    destination = ROOT / "local-data/launchd" / (LABEL + ".plist")
    destination.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
    try:
        with destination.open("xb") as output:
            plistlib.dump(build_plist(ROOT, sys.executable, args.docker, args.docker_context,
                                     args.output, compose_args), output)
    except FileExistsError:
        parser.error("Generated plist exists; inspect it before replacing it")
    print("Generated:", destination)
    print("Not installed. Generate on the target Mac after a successful collector --once run.")


if __name__ == "__main__":
    os.umask(0o077)
    main()
