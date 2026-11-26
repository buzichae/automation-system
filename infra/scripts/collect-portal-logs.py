"""Archive a Compose project's stdout/stderr on the host. Python 3.10+, stdlib only."""
import argparse
from collections import Counter
from contextlib import ExitStack, closing, contextmanager
from datetime import datetime, timedelta, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import sqlite3
import subprocess
import sys
import tempfile
import time

ROOT = Path(__file__).resolve().parents[2]
KST = timezone(timedelta(hours=9))
NS = 1_000_000_000
STAMP = re.compile(r"^(\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d)(?:\.(\d{1,9}))?(Z|[+-]\d\d:\d\d)$")
DAY = re.compile(r"^\d{4}-\d\d-\d\d\.sqlite3$")
SERVICE = re.compile(r"^[A-Za-z0-9][A-Za-z0-9_.-]{0,127}$")
MARKER = ".portal-log-store.json"


class LogError(Exception):
    """An operator-safe error category; never include source logs or CLI stderr."""


def parse_ns(value):
    match = STAMP.fullmatch(value)
    if not match:
        raise ValueError("invalid timestamp")
    base, fraction, offset = match.groups()
    instant = datetime.fromisoformat(base + ("+00:00" if offset == "Z" else offset))
    return int(instant.timestamp()) * NS + int((fraction or "").ljust(9, "0"))


def stamp_ns(value):
    seconds, fraction = divmod(value, NS)
    return datetime.fromtimestamp(seconds, timezone.utc).strftime("%Y-%m-%dT%H:%M:%S") + f".{fraction:09d}Z"


def day_at(value):
    return datetime.fromtimestamp(value // NS, KST).date()


def atomic_json(path, value):
    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent, delete=False) as output:
        temporary = Path(output.name)
        try:
            json.dump(value, output, ensure_ascii=True, sort_keys=True)
            output.flush()
            os.fsync(output.fileno())
        except BaseException:
            temporary.unlink(missing_ok=True)
            raise
    try:
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)


@contextmanager
def exclusive_lock(folder):
    if folder.is_symlink():
        raise LogError("output_symlink")
    folder.mkdir(parents=True, exist_ok=True, mode=0o700)
    path = folder / ".collector.lock"
    if path.is_symlink():
        raise LogError("lock_symlink")
    with path.open("a+b") as lock:
        lock.seek(0, os.SEEK_END)
        if lock.tell() == 0:
            lock.write(b"0")
            lock.flush()
        lock.seek(0)
        try:
            if os.name == "nt":
                import msvcrt
                msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl
                fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError as error:
            raise LogError("collector_already_running") from error
        try:
            yield
        finally:
            lock.seek(0)
            if os.name == "nt":
                msvcrt.locking(lock.fileno(), msvcrt.LK_UNLCK, 1)
            else:
                fcntl.flock(lock, fcntl.LOCK_UN)


class Store:
    def __init__(self, folder, project, context):
        self.folder = folder
        self.identity = {"format": "1", "project": project, "context": context}
        marker = folder / MARKER
        if marker.is_symlink():
            raise LogError("marker_symlink")
        if marker.exists():
            if json.loads(marker.read_text(encoding="utf-8")) != self.identity:
                raise LogError("store_identity_mismatch")
        else:
            if any(item.name != ".collector.lock" for item in folder.iterdir()):
                raise LogError("output_not_empty")
            atomic_json(marker, self.identity)
        state_path = folder / ".portal-log-state.json"
        if state_path.is_symlink():
            raise LogError("state_symlink")
        self.state = json.loads(state_path.read_text(encoding="utf-8")) if state_path.exists() else {
            **self.identity, "containers": {}
        }
        if not isinstance(self.state, dict):
            raise LogError("invalid_state")
        if any(self.state.get(key) != value for key, value in self.identity.items()):
            raise LogError("state_identity_mismatch")
        if not isinstance(self.state.get("containers"), dict):
            raise LogError("invalid_state")
        for item in self.state["containers"].values():
            if not isinstance(item, dict) or not isinstance(item.get("until_ns"), int):
                raise LogError("invalid_state")

    def owned(self, connection):
        try:
            return dict(connection.execute("SELECT key,value FROM archive_info")) == self.identity
        except sqlite3.Error:
            return False

    def connection(self, path):
        if path.is_symlink() or any(Path(str(path) + suffix).is_symlink() for suffix in ("-wal", "-shm", "-journal")):
            raise LogError("archive_symlink")
        exists = path.exists()
        connection = sqlite3.connect(path)
        try:
            if exists and not self.owned(connection):
                raise LogError("archive_identity_mismatch")
            connection.execute("PRAGMA journal_mode=WAL")
            connection.execute("PRAGMA synchronous=FULL")
            connection.execute("CREATE TABLE IF NOT EXISTS archive_info (key TEXT PRIMARY KEY,value TEXT NOT NULL)")
            if not exists:
                connection.executemany("INSERT INTO archive_info VALUES (?,?)", self.identity.items())
            connection.execute("""CREATE TABLE IF NOT EXISTS logs (
                container_id TEXT NOT NULL,service TEXT NOT NULL,stream TEXT NOT NULL,
                time_ns INTEGER NOT NULL,time TEXT NOT NULL,fingerprint TEXT NOT NULL,
                occurrence INTEGER NOT NULL,message BLOB NOT NULL,collected_at TEXT NOT NULL,
                UNIQUE(container_id,stream,fingerprint,occurrence))""")
            connection.execute("CREATE INDEX IF NOT EXISTS logs_service_time ON logs(service,time_ns)")
            connection.commit()
            return connection
        except BaseException:
            connection.close()
            raise

    def ingest(self, container, service, streams, collected_ns, oldest_ns):
        inserted, ignored = 0, 0
        with ExitStack() as stack:
            connections = {}
            for stream, source in streams:
                counts = Counter()
                for raw in source:
                    timestamp, separator, message = raw.partition(b" ")
                    try:
                        event_ns = parse_ns(timestamp.decode("ascii")) if separator else None
                    except (ValueError, UnicodeDecodeError):
                        event_ns = None
                    if event_ns is None:
                        ignored += 1  # Docker diagnostics, not an application log record.
                        continue
                    if event_ns < oldest_ns:
                        continue
                    fingerprint = hashlib.sha256(raw).hexdigest()
                    counts[fingerprint] += 1
                    day = day_at(event_ns).isoformat()
                    if day not in connections:
                        connection = self.connection(self.folder / (day + ".sqlite3"))
                        stack.callback(connection.close)
                        stack.enter_context(connection)
                        connections[day] = connection
                    cursor = connections[day].execute("INSERT OR IGNORE INTO logs VALUES (?,?,?,?,?,?,?,?,?)", (
                        container, service, stream, event_ns, timestamp.decode("ascii"), fingerprint,
                        counts[fingerprint], message, stamp_ns(collected_ns)
                    ))
                    inserted += cursor.rowcount
        return inserted, ignored

    def checkpoint(self, container, service, until_ns):
        self.state["containers"][container] = {"service": service, "until_ns": until_ns}
        atomic_json(self.folder / ".portal-log-state.json", self.state)

    def expire(self, now_ns, retention_days):
        cutoff = day_at(now_ns - retention_days * 86400 * NS)
        removed = []
        for path in sorted(self.folder.iterdir()):
            if not DAY.fullmatch(path.name) or path.is_symlink() or not path.is_file():
                continue
            try:
                day = datetime.strptime(path.stem, "%Y-%m-%d").date()
            except ValueError:
                continue
            if day >= cutoff:
                continue
            sidecars = [Path(str(path) + suffix) for suffix in ("-wal", "-shm", "-journal")]
            if any(item.is_symlink() or (item.exists() and not item.is_file()) for item in sidecars):
                continue
            try:
                with closing(sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)) as connection:
                    owned = self.owned(connection)
                if not owned:
                    continue
                path.unlink()
                for item in sidecars:
                    item.unlink(missing_ok=True)
                removed.append(path.name)
            except (OSError, sqlite3.Error):
                # An open Windows reader or damaged/unrelated archive is preserved.
                continue
        return removed


class Docker:
    def __init__(self, executable, context, compose_args):
        self.executable = executable
        self.context = context or self.query(["context", "show"], pinned=False).strip()
        if not self.context:
            raise LogError("docker_context_missing")
        self.compose_args = compose_args
        config = json.loads(self.query(["compose", *compose_args, "config", "--format", "json"]))
        self.project = config.get("name")
        self.services = set(config.get("services", {}))
        if not self.project or not self.services:
            raise LogError("compose_project_missing")

    def command(self, arguments, pinned=True):
        return [self.executable, *(["--context", self.context] if pinned else []), *arguments]

    def query(self, arguments, pinned=True):
        try:
            result = subprocess.run(self.command(arguments, pinned), stdout=subprocess.PIPE,
                                    stderr=subprocess.DEVNULL, timeout=60, check=False)
        except (OSError, subprocess.TimeoutExpired) as error:
            raise LogError("docker_query_failed") from error
        if result.returncode:
            raise LogError("docker_query_failed")
        return result.stdout.decode("utf-8")

    def now(self):
        return parse_ns(self.query(["info", "--format", "{{.SystemTime}}"]).strip())

    def containers(self):
        ids = self.query(["compose", *self.compose_args, "ps", "--all", "--quiet"]).split()
        if any(not re.fullmatch(r"[0-9a-f]{12,64}", item) for item in ids):
            raise LogError("invalid_container_id")
        if not ids:
            return []
        template = '{"id":{{json .Id}},"labels":{{json .Config.Labels}}}'
        result = []
        for line in self.query(["inspect", "--format", template, *ids]).splitlines():
            item = json.loads(line)
            labels = item["labels"] or {}
            service = labels.get("com.docker.compose.service", "")
            if labels.get("com.docker.compose.project") != self.project:
                raise LogError("container_project_mismatch")
            if labels.get("com.docker.compose.oneoff", "false").lower() == "true":
                continue
            if not SERVICE.fullmatch(service) or not re.fullmatch(r"[0-9a-f]{64}", item["id"]):
                raise LogError("invalid_container_labels")
            result.append((item["id"], service))
        return result

    @contextmanager
    def logs(self, container, since_ns, until_ns):
        with tempfile.TemporaryFile() as stdout, tempfile.TemporaryFile() as stderr:
            try:
                result = subprocess.run(self.command([
                    "logs", "--timestamps", "--since", stamp_ns(since_ns),
                    "--until", stamp_ns(until_ns), container
                ]), stdout=stdout, stderr=stderr, timeout=120, check=False)
            except (OSError, subprocess.TimeoutExpired) as error:
                raise LogError("docker_logs_failed") from error
            if result.returncode:
                raise LogError("docker_logs_failed")
            stdout.seek(0)
            stderr.seek(0)
            yield [("stdout", stdout), ("stderr", stderr)]


def collect_once(docker, store, retention_days, host_ns=None):
    now = docker.now()
    host_ns = time.time_ns() if host_ns is None else host_ns
    sane_clock = abs(host_ns - now) <= 300 * NS
    oldest_day = day_at(now - retention_days * 86400 * NS)
    oldest = int(datetime.combine(oldest_day, datetime.min.time(), KST).timestamp()) * NS
    containers = docker.containers()
    missing = sorted(docker.services - {service for _, service in containers})
    result = {"project": docker.project, "context": docker.context, "until": stamp_ns(now),
              "inserted": 0, "diagnostic_lines": 0, "missing_services": missing,
              "errors": [], "expired": [], "clock_skew": not sane_clock}
    for container, service in containers:
        previous = store.state["containers"].get(container, {}).get("until_ns", oldest)
        since = max(oldest, min(previous, now) - 5 * NS)
        try:
            with docker.logs(container, since, now) as streams:
                count, ignored = store.ingest(container, service, streams, now, oldest)
            # All archive commits complete before a cursor can advance.
            store.checkpoint(container, service, now)
            result["inserted"] += count
            result["diagnostic_lines"] += ignored
        except (LogError, OSError, sqlite3.Error, ValueError) as error:
            result["errors"].append({"service": service, "category": str(error) if isinstance(error, LogError) else type(error).__name__})
    result["ok"] = bool(containers) and not missing and not result["errors"] and sane_clock
    if result["ok"]:
        result["expired"] = store.expire(now, retention_days)
    atomic_json(store.folder / ".portal-log-status.json", result)
    return result


def read_logs(folder, service=None, day=None, limit=100):
    marker = folder / MARKER
    if folder.is_symlink() or marker.is_symlink():
        raise LogError("store_symlink")
    identity = json.loads(marker.read_text(encoding="utf-8"))
    remaining = limit
    for path in sorted(folder.glob("*.sqlite3"), reverse=True):
        if not DAY.fullmatch(path.name) or path.is_symlink() or (day and path.stem != day):
            continue
        # Read committed WAL records as well as the main database.
        connection = sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)
        try:
            if dict(connection.execute("SELECT key,value FROM archive_info")) != identity:
                raise LogError("archive_identity_mismatch")
            where, values = (" WHERE service=?", [service]) if service else ("", [])
            for record in connection.execute(
                "SELECT time,service,stream,container_id,message FROM logs" + where + " ORDER BY time_ns DESC,rowid DESC LIMIT ?",
                [*values, remaining]
            ):
                yield {"time": record[0], "service": record[1], "stream": record[2],
                       "container_id": record[3], "message": record[4].decode("utf-8", errors="replace")}
                remaining -= 1
        finally:
            connection.close()
        if not remaining:
            break


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=ROOT / "local-data/service-logs")
    parser.add_argument("--docker", default="docker")
    parser.add_argument("--docker-context")
    parser.add_argument("--retention-days", type=int, default=14)
    parser.add_argument("--interval", type=int, default=10)
    parser.add_argument("--once", action="store_true")
    parser.add_argument("--quiet", action="store_true")
    parser.add_argument("--read", action="store_true", help="Read archives without Docker; JSON output, newest first")
    parser.add_argument("--service")
    parser.add_argument("--day", help="Korea date, YYYY-MM-DD")
    parser.add_argument("--limit", type=int, default=100)
    parser.add_argument("compose_args", nargs=argparse.REMAINDER, help="Compose global options after --")
    args = parser.parse_args()
    if args.retention_days < 14 or args.interval < 1 or args.limit < 1:
        parser.error("retention must be >=14 days; interval and limit must be positive")
    folder = args.output.absolute()
    try:
        if args.read:
            for record in read_logs(folder, args.service, args.day, args.limit):
                print(json.dumps(record, ensure_ascii=True))
            return 0
        compose_args = args.compose_args
        if compose_args and compose_args[0] == "--":
            compose_args = compose_args[1:]
        if not compose_args:
            compose_args = ["--env-file", str(ROOT / ".env.production"), "-f", str(ROOT / "infra/compose.production.yaml")]
        # Pin one Docker context for the process lifetime, including retries.
        with exclusive_lock(folder):
            context = args.docker_context
            while True:
                try:
                    if not context:
                        probe = subprocess.run([args.docker, "context", "show"], stdout=subprocess.PIPE,
                                               stderr=subprocess.DEVNULL, timeout=30, check=False)
                        if probe.returncode or not probe.stdout.strip():
                            raise LogError("docker_context_missing")
                        context = probe.stdout.decode("utf-8").strip()
                    docker = Docker(args.docker, context, compose_args)
                    store = Store(folder, docker.project, docker.context)
                    result = collect_once(docker, store, args.retention_days)
                except (LogError, OSError, ValueError, sqlite3.Error, subprocess.TimeoutExpired) as error:
                    result = {"ok": False, "category": str(error) if isinstance(error, LogError) else type(error).__name__}
                    # Do not overwrite an unrecognized folder's state on initialization failure.
                    if "store" in locals():
                        atomic_json(folder / ".portal-log-status.json", result)
                    else:
                        marker = folder / MARKER
                        if marker.is_file() and not marker.is_symlink():
                            identity = json.loads(marker.read_text(encoding="utf-8"))
                            if isinstance(identity, dict) and identity.get("format") == "1" and identity.get("context") == context and identity.get("project"):
                                atomic_json(folder / ".portal-log-status.json", result)
                if not args.quiet:
                    print(json.dumps(result, ensure_ascii=True), flush=True)
                if args.once:
                    return 0 if result["ok"] else 1
                time.sleep(args.interval)
    except KeyboardInterrupt:
        return 0
    except (LogError, OSError, ValueError, sqlite3.Error) as error:
        print(json.dumps({"ok": False, "category": str(error) if isinstance(error, LogError) else type(error).__name__}), file=sys.stderr)
        return 1


if __name__ == "__main__":
    os.umask(0o077)
    sys.exit(main())
