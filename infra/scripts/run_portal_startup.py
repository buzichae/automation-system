"""Recover existing portal containers after the approved Docker context is ready. Unix/Python 3.10+."""
import argparse
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import shutil
import signal
import subprocess
import sys
import time

from run_portal_backup import absolute_path, compose_options, write_status

ROOT = Path(__file__).resolve().parents[2]
SERVICES = ("db", "nlp", "spring", "frontend")
PROBE_TIMEOUT = 15


class StartupFailure(Exception):
    pass


def context_name(value):
    if not value.strip():
        raise argparse.ArgumentTypeError("Choose a nonempty approved Docker context")
    return value


def parser_for(description):
    parser = argparse.ArgumentParser(description=description)
    docker = shutil.which("docker")
    parser.add_argument("--docker", type=absolute_path, default=docker, required=docker is None)
    parser.add_argument("--docker-context", type=context_name, required=True)
    parser.add_argument("--wait-timeout", type=int, choices=range(30, 1801), default=650, metavar="30..1800")
    parser.add_argument("compose_args", nargs=argparse.REMAINDER)
    return parser


def runner_arguments(args, root):
    return ["--docker", str(args.docker), "--docker-context", args.docker_context,
            "--wait-timeout", str(args.wait_timeout), "--", *compose_options(args, root)]


def docker_call(args, root, environment, command, timeout, *, output=False):
    # An explicit CLI context overrides inherited endpoint selection. Never log raw output.
    process = subprocess.Popen([str(args.docker), "--context", args.docker_context, *command],
                               cwd=root, env=environment, stdin=subprocess.DEVNULL,
                               stdout=subprocess.PIPE if output else subprocess.DEVNULL,
                               stderr=subprocess.DEVNULL, start_new_session=True)
    try:
        data, _ = process.communicate(timeout=timeout)
    except subprocess.TimeoutExpired:
        # Also stop the Compose plugin, rather than leaving a retry's child running.
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
        process.communicate()
        raise StartupFailure("command_timeout") from None
    if process.returncode:
        raise StartupFailure("command_failed")
    return data.decode("utf-8") if output else ""


def service_states(raw):
    # Compose versions emit either a JSON array or newline-delimited objects.
    try:
        records = json.loads(raw)
        records = records if isinstance(records, list) else [records]
    except json.JSONDecodeError:
        records = [json.loads(line) for line in raw.splitlines() if line.strip()]
    result = {}
    for row in records:
        if not isinstance(row, dict) or row.get("Service") not in SERVICES:
            raise StartupFailure("unexpected_containers")
        service = row["Service"]
        if service in result or not row.get("ID"):
            raise StartupFailure("unexpected_containers")
        result[service] = {"state": row.get("State"), "health": row.get("Health")}
    if set(result) != set(SERVICES):
        raise StartupFailure("missing_containers")
    return result


def run_startup(args, root):
    import fcntl

    options = compose_options(args, root)
    directory = root / "local-data/startup-runs"
    directory.mkdir(parents=True, exist_ok=True, mode=0o700)
    with (directory / ".lock").open("a") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            return 75
        status_path = directory / "status.json"
        previous = json.loads(status_path.read_text(encoding="utf-8")) if status_path.exists() else {}
        if not isinstance(previous, dict):
            raise ValueError("Invalid previous status")
        status = {"started_at_utc": datetime.now(timezone.utc).isoformat(), "finished_at_utc": None,
                  "result": "running", "stage": "docker", "reason": None,
                  "last_success_at_utc": previous.get("last_success_at_utc")}
        write_status(status_path, status)
        environment = os.environ.copy()
        for key in ("DOCKER_HOST", "DOCKER_TLS_VERIFY", "DOCKER_CERT_PATH", "DOCKER_CONFIG",
                    "COMPOSE_FILE", "COMPOSE_PROJECT_NAME", "COMPOSE_ENV_FILES", "COMPOSE_PROFILES"):
            environment.pop(key, None)
        environment.update(DOCKER_CONTEXT=args.docker_context,
                           PATH=os.pathsep.join([str(args.docker.parent), "/usr/bin", "/bin", "/usr/sbin", "/sbin"]))
        try:
            docker_call(args, root, environment, ["info", "--format", "{{.ServerVersion}}"], PROBE_TIMEOUT)
            status["stage"] = "config"
            write_status(status_path, status)
            docker_call(args, root, environment, ["compose", *options, "config", "--quiet"], PROBE_TIMEOUT)
            status["stage"] = "preflight"
            write_status(status_path, status)
            query = ["compose", *options, "ps", "--all", "--format", "json", *SERVICES]
            service_states(docker_call(args, root, environment, query, PROBE_TIMEOUT, output=True))
            status["stage"] = "start"
            write_status(status_path, status)
            # Existing containers only: no build, pull, creation, removal or reconfiguration.
            docker_call(args, root, environment, ["compose", *options, "start", *SERVICES], 60)
            status["stage"] = "health"
            write_status(status_path, status)
            # Compose 2.24.4 start has no --wait; keep the documented minimum version.
            deadline = time.monotonic() + args.wait_timeout
            while True:
                states = service_states(docker_call(args, root, environment, query, PROBE_TIMEOUT, output=True))
                if all(row["state"] == "running" and row["health"] == "healthy" for row in states.values()):
                    break
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise StartupFailure("services_not_healthy")
                time.sleep(min(5, remaining))
            status.update(result="success", stage="complete")
        except StartupFailure as error:
            status.update(result="failed", reason=str(error))
        except (OSError, ValueError, UnicodeError):
            status.update(result="failed", reason="host_or_response_error")
        status["finished_at_utc"] = datetime.now(timezone.utc).isoformat()
        if status["result"] == "success":
            status["last_success_at_utc"] = status["finished_at_utc"]
        write_status(status_path, status)
        print("Portal recovery succeeded." if status["result"] == "success" else "Portal recovery pending; inspect startup status and host setup.")
        return 0 if status["result"] == "success" else 1


def main(argv=None):
    parser = parser_for(__doc__)
    args = parser.parse_args(argv)
    try:
        compose_options(args, ROOT)
    except ValueError:
        parser.error("Choose paired Compose global options including --env-file and -f/--file")
    try:
        return run_startup(args, ROOT)
    except (OSError, ValueError, ImportError):
        print("ERROR: startup state or Unix host setup is unavailable; no secret details logged.", file=sys.stderr)
        return 1


if __name__ == "__main__":
    os.umask(0o077)
    sys.exit(main())
