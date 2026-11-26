"""Run the existing DB/file backup with explicit host settings. Python 3.10+, Unix."""
import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[2]


def absolute_path(value):
    path = Path(value)
    if not path.is_absolute():
        raise argparse.ArgumentTypeError("Use an absolute host path")
    return path


def fingerprint(value):
    if not re.fullmatch(r"(?:[0-9a-fA-F]{40}|[0-9a-fA-F]{64})", value):
        raise argparse.ArgumentTypeError("Use a full public-key fingerprint (40 or 64 hex characters)")
    return value


def parser_for(description):
    parser = argparse.ArgumentParser(description=description)
    parser.add_argument("--backup-dir", type=absolute_path, required=True)
    parser.add_argument("--recipient", type=fingerprint, required=True, help="Public GPG key fingerprint, never a private key")
    parser.add_argument("--retention-days", type=int, choices=range(1, 10000), default=14, metavar="1..9999")
    parser.add_argument("--docker-context", required=True)
    for tool in ("docker", "gpg", "bash"):
        parser.add_argument("--" + tool, type=absolute_path,
                            default=shutil.which(tool), required=shutil.which(tool) is None)
    parser.add_argument("compose_args", nargs=argparse.REMAINDER, help="Compose global options after --")
    return parser


def compose_options(args, root):
    options = args.compose_args[1:] if args.compose_args[:1] == ["--"] else args.compose_args
    if not options:
        return ["--env-file", str(root / ".env.production"), "-f", str(root / "infra/compose.production.yaml")]
    allowed = {"--env-file", "-f", "--file", "-p", "--project-name", "--project-directory"}
    if len(options) % 2 or any(options[i] not in allowed or not options[i + 1]
                              or options[i + 1].startswith("-") for i in range(0, len(options), 2)):
        raise ValueError("Use paired Compose global options")
    if not {"-f", "--file"}.intersection(options[::2]) or "--env-file" not in options[::2]:
        raise ValueError("Choose an explicit Compose file and environment file")
    return options


def runner_arguments(args, root):
    return ["--backup-dir", str(args.backup_dir), "--recipient", args.recipient,
            "--retention-days", str(args.retention_days), "--docker-context", args.docker_context,
            "--docker", str(args.docker), "--gpg", str(args.gpg), "--bash", str(args.bash),
            "--", *compose_options(args, root)]


def write_status(path, payload):
    # Atomic, bounded latest status; no command output, paths, credentials or profile data.
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent,
                                         prefix=".status-", delete=False) as stream:
            temporary = Path(stream.name)
            json.dump(payload, stream, ensure_ascii=False, indent=2)
            stream.write("\n")
        temporary.replace(path)
    finally:
        if temporary is not None:
            temporary.unlink(missing_ok=True)


def now():
    return datetime.now(timezone.utc).isoformat()


def run_backup(args, root):
    import fcntl

    options = compose_options(args, root)
    state_dir = root / "local-data/backup-runs"
    state_dir.mkdir(parents=True, exist_ok=True, mode=0o700)
    with (state_dir / ".lock").open("a") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            print("Backup already running; no second backup started.", file=sys.stderr)
            return 75
        status_path = state_dir / "status.json"
        previous = json.loads(status_path.read_text(encoding="utf-8")) if status_path.exists() else {}
        if not isinstance(previous, dict):
            raise ValueError("Invalid previous status")
        status = {"started_at_utc": now(), "finished_at_utc": None, "result": "running",
                  "exit_code": None, "last_success_at_utc": previous.get("last_success_at_utc")}
        write_status(status_path, status)
        environment = os.environ.copy()
        # Pin the verified context even if a terminal exported a different endpoint.
        for key in ("DOCKER_HOST", "DOCKER_TLS_VERIFY", "DOCKER_CERT_PATH", "DOCKER_CONFIG", "GNUPGHOME"):
            environment.pop(key, None)
        environment.update(
            DOCKER_CONTEXT=args.docker_context,
            BACKUP_DIR=str(args.backup_dir), BACKUP_GPG_RECIPIENT=args.recipient,
            BACKUP_RETENTION_DAYS=str(args.retention_days),
            PATH=os.pathsep.join(dict.fromkeys([str(args.docker.parent), str(args.gpg.parent),
                                               str(args.bash.parent), "/usr/bin", "/bin", "/usr/sbin", "/sbin"])),
        )
        try:
            for name in ("docker", "gpg", "bash"):
                path = getattr(args, name)
                if path.name != name or not path.is_file() or not os.access(path, os.X_OK):
                    raise OSError("Configured host tool is unavailable")
            result = subprocess.run([str(args.bash), str(root / "infra/scripts/backup-spring-portal.sh"), *options],
                                    cwd=root, env=environment, stdin=subprocess.DEVNULL,
                                    stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False,
                                    pass_fds=(lock.fileno(),))
            code = result.returncode
        except OSError:
            code = 1
        status.update(finished_at_utc=now(), result="success" if code == 0 else "failed", exit_code=code)
        if code == 0:
            status["last_success_at_utc"] = status["finished_at_utc"]
        write_status(status_path, status)
        print("Backup succeeded." if code == 0 else "Backup failed; check host tools, key, destination and selected Compose project.")
        return 0 if code == 0 else 1


def main(argv=None):
    parser = parser_for(__doc__)
    args = parser.parse_args(argv)
    try:
        compose_options(args, ROOT)
    except ValueError:
        parser.error("Choose paired Compose global options including --env-file and -f/--file")
    try:
        return run_backup(args, ROOT)
    except (OSError, ValueError, ImportError):
        print("ERROR: backup runner state or Unix host configuration is unavailable; no secret details logged.", file=sys.stderr)
        return 1


if __name__ == "__main__":
    os.umask(0o077)
    sys.exit(main())
