"""Bounded native portal supervisor. Google is default; development is opt-in.

Normal setup: install backend and NLP requirements in separate virtualenvs,
install Node/npm, and provide a local model. This tool never installs Python
packages, downloads credentials/models, starts PostgreSQL, or uses NLP demo mode.
"""
from __future__ import annotations

import argparse
import atexit
import ctypes
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import signal
import socket
import subprocess
import sys
import threading
import time
from urllib.parse import urlsplit
from urllib.request import ProxyHandler, build_opener

# Embedded distributions can omit the script directory from sys.path.
sys.path.insert(0, str(Path(__file__).resolve().parent))
from init_portal import ROOT, env_values, placeholder, private_dir, private_write


class Blocked(Exception):
    pass


def load_plan(file):
    if not file:
        return {}
    plan = json.loads(file.read_text(encoding="utf-8-sig"))
    allowed = {"python", "python_home", "backend_site_packages", "nlp_python", "nlp_python_home",
               "nlp_site_packages", "npm", "node", "npm_cache", "model", "runtime_dir", "state_file"}
    if not isinstance(plan, dict) or set(plan) - allowed or any(not isinstance(v, str) for v in plan.values()):
        raise Blocked("Native plan must contain only documented path keys, never credentials")
    for value in plan.values():
        if not Path(value).is_absolute():
            raise Blocked("Prepared native plan paths must be absolute")
    return plan


def child_environment(base, home=None, site=None, node=None):
    env = dict(base)
    for key in list(env):
        if key.upper().startswith(("PYTHON", "NLP_")) or key.upper() in {"VIRTUAL_ENV", "CONDA_PREFIX"}:
            env.pop(key, None)
    env.update(PYTHONNOUSERSITE="1", PYTHONDONTWRITEBYTECODE="1", PYTHONUNBUFFERED="1", PYTHONUTF8="1",
               HF_HUB_OFFLINE="1", TRANSFORMERS_OFFLINE="1", HF_HUB_DISABLE_TELEMETRY="1", NLP_AUTH_MODE="portal", NLP_DEMO="0")
    if home:
        env["PYTHONHOME"] = str(home)
    if site:
        env["PYTHONPATH"] = str(site)
    if node:
        env["PATH"] = str(Path(node).parent) + os.pathsep + env.get("PATH", "")
    return env


def python_command(executable, site, source, module=None, script=None, arguments=()):
    # Embedded Python may ignore PYTHONPATH. Explicit injection also keeps the
    # prepared backend and model dependency trees out of each other's children.
    if site:
        code = ("import sys,runpy;sys.dont_write_bytecode=True;"
                "sys.path[:0]=sys.argv[1:3];target=sys.argv[3];"
                "sys.argv=[target]+sys.argv[4:];" +
                ("runpy.run_module(target,run_name='__main__',alter_sys=True)" if module else
                 "runpy.run_path(target,run_name='__main__')"))
        return [str(executable), "-s", "-u", "-c", code, str(site), str(source), str(module or script), *map(str, arguments)]
    return [str(executable), "-s", "-u", *( ["-m", module] if module else [str(script)] ), *map(str, arguments)]


def google_preflight(env, root):
    database = env.get("PORTAL_DATABASE_URL", "")
    if database:
        if not database.startswith(("postgresql://", "postgresql+psycopg://")) or placeholder(database):
            raise Blocked("Google mode requires configured PostgreSQL: PORTAL_DATABASE_URL or DB_HOST/PORT/NAME/USER/PASSWORD")
    elif not all(env.get(key) and not placeholder(env[key]) for key in ("DB_HOST", "DB_NAME", "DB_USER", "DB_PASSWORD")):
        raise Blocked("Google mode requires configured PostgreSQL: PORTAL_DATABASE_URL or DB_HOST/PORT/NAME/USER/PASSWORD")
    client_id, secret = env.get("PORTAL_GOOGLE_CLIENT_ID", ""), env.get("PORTAL_GOOGLE_CLIENT_SECRET", "")
    if env.get("PORTAL_GOOGLE_CLIENT_CONFIG_FILE"):
        file = Path(env["PORTAL_GOOGLE_CLIENT_CONFIG_FILE"]).expanduser().resolve()
        if file.is_relative_to(root) and not file.is_relative_to(root / "local-config"):
            raise Blocked("Put operator-provided Google JSON in ignored local-config or outside the repository")
        try:
            web = json.loads(file.read_text(encoding="utf-8-sig"))["web"]
            client_id, secret = client_id or web["client_id"], secret or web["client_secret"]
        except (OSError, ValueError, KeyError, TypeError):
            raise Blocked("Operator-provided Google web client JSON is missing or invalid") from None
        env["PORTAL_GOOGLE_CLIENT_CONFIG_FILE"] = str(file)
    if any(not value or placeholder(value) for value in (client_id, secret, env.get("PORTAL_GOOGLE_ALLOWED_DOMAINS", ""))):
        raise Blocked("Google configuration missing: PORTAL_GOOGLE_CLIENT_ID, PORTAL_GOOGLE_CLIENT_SECRET (or local web-client JSON), PORTAL_GOOGLE_ALLOWED_DOMAINS. No development fallback")


def http_json(url):
    # Local readiness never follows a proxy or accepts a non-loopback URL.
    parsed = urlsplit(url)
    if parsed.scheme != "http" or parsed.hostname not in {"127.0.0.1", "localhost"} or parsed.username or parsed.password:
        raise Blocked("Readiness must use a loopback HTTP URL")
    with build_opener(ProxyHandler({})).open(url, timeout=2) as response:
        if response.status != 200:
            raise ValueError("Not ready")
        return json.loads(response.read(65536))


class WindowsJob:
    """Kill only attached descendants if the console or supervisor is closed."""
    def __init__(self):
        self.handle = None
        if os.name != "nt":
            return
        from ctypes import wintypes as wt
        class Basic(ctypes.Structure):
            _fields_ = [("process_time", ctypes.c_int64), ("job_time", ctypes.c_int64), ("flags", wt.DWORD),
                        ("min_working", ctypes.c_size_t), ("max_working", ctypes.c_size_t),
                        ("active", wt.DWORD), ("affinity", ctypes.c_size_t), ("priority", wt.DWORD), ("scheduling", wt.DWORD)]
        class Io(ctypes.Structure):
            _fields_ = [(name, ctypes.c_uint64) for name in ("reads", "writes", "other", "read_bytes", "write_bytes", "other_bytes")]
        class Extended(ctypes.Structure):
            _fields_ = [("basic", Basic), ("io", Io), ("process_memory", ctypes.c_size_t),
                        ("job_memory", ctypes.c_size_t), ("peak_process", ctypes.c_size_t), ("peak_job", ctypes.c_size_t)]
        self.kernel = ctypes.WinDLL("kernel32", use_last_error=True)
        self.kernel.CreateJobObjectW.restype = wt.HANDLE
        self.kernel.CreateJobObjectW.argtypes = [ctypes.c_void_p, wt.LPCWSTR]
        self.kernel.SetInformationJobObject.argtypes = [wt.HANDLE, ctypes.c_int, ctypes.c_void_p, wt.DWORD]
        self.kernel.AssignProcessToJobObject.argtypes = [wt.HANDLE, wt.HANDLE]
        self.kernel.CloseHandle.argtypes = [wt.HANDLE]
        self.handle = self.kernel.CreateJobObjectW(None, None)
        info = Extended()
        info.basic.flags = 0x2000  # JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
        if not self.handle or not self.kernel.SetInformationJobObject(self.handle, 9, ctypes.byref(info), ctypes.sizeof(info)):
            self.close()
            raise Blocked("Cannot create owned-process cleanup job; no services started")

    def attach(self, process):
        if self.handle and not self.kernel.AssignProcessToJobObject(self.handle, int(process._handle)):
            process.kill()
            process.wait()
            raise Blocked("Cannot attach child cleanup job; no unowned child will be left running")

    def close(self):
        if self.handle:
            self.kernel.CloseHandle(self.handle)
            self.handle = None


class Supervisor:
    def __init__(self, reports, redactions=()):
        self.reports, self.redactions = reports, [x for x in redactions if x]
        self.children, self.readers = [], []
        self.job = WindowsJob()
        atexit.register(self.stop)

    def log_reader(self, process, target, bounded):
        total = 0
        with target.open("w", encoding="utf-8") as out:
            os.chmod(target, 0o600)
            for raw in iter(lambda: process.stdout.readline(16384), b""):
                line = raw.decode("utf-8", errors="replace")
                for secret in self.redactions:
                    line = line.replace(secret, "[redacted]")
                line = re.sub(r"https?://[^\s<>\"']+", lambda m: m[0].split("?", 1)[0] + ("?[query redacted]" if "?" in m[0] else ""), line)
                line = re.sub(r"(?i)(authorization|cookie|client_secret|access_token|id_token|refresh_token|code|state)\s*[:=]\s*[^\s,;]+", r"\1=[redacted]", line)
                if not bounded or total < 2 * 1024 * 1024:
                    out.write(line)
                    total += len(line.encode("utf-8"))
                elif total < 2 * 1024 * 1024 + 100:
                    out.write("\n[service log limit reached; further output discarded]\n")
                    total += 100
            process.stdout.close()

    def start(self, name, command, cwd, env, service=False):
        if os.name == "nt" and str(command[0]).lower().endswith((".cmd", ".bat")):
            if any(re.search(r'[&|<>^%\r\n\"]', str(arg)) for arg in command):
                raise Blocked("Native npm paths may not contain shell metacharacters")
            command = '"' + os.environ.get("COMSPEC", "cmd.exe") + '" /d /s /c "' + " ".join('"' + str(x) + '"' for x in command) + '"'
        process = subprocess.Popen(command, cwd=cwd, env=env, stdin=subprocess.DEVNULL,
                                   stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                   start_new_session=os.name != "nt",
                                   creationflags=subprocess.CREATE_NEW_PROCESS_GROUP if os.name == "nt" else 0)
        self.children.append(process)
        self.job.attach(process)
        reader = threading.Thread(target=self.log_reader, args=(process, self.reports / (name + ".log"), service), daemon=True)
        reader.start()
        self.readers.append(reader)
        return process

    def check(self, name, command, cwd, env, timeout):
        print("Checking " + name + "...", flush=True)
        process = self.start(name, command, cwd, env)
        try:
            code = process.wait(timeout=timeout)
        except subprocess.TimeoutExpired:
            raise Blocked(name + " timed out; see private runtime reports") from None
        if code != 0:
            raise Blocked(name + " failed; see private runtime reports")
        return {"exit_code": code, "status": "passed"}

    def stop(self):
        live = [p for p in self.children if p.poll() is None]
        for process in reversed(live):
            try:
                if os.name == "nt":
                    process.send_signal(signal.CTRL_BREAK_EVENT)
                else:
                    os.killpg(process.pid, signal.SIGTERM)
            except (OSError, ProcessLookupError):
                pass
        deadline = time.monotonic() + 5
        for process in live:
            try:
                process.wait(timeout=max(0.01, deadline - time.monotonic()))
            except subprocess.TimeoutExpired:
                if os.name != "nt":
                    try:
                        os.killpg(process.pid, signal.SIGKILL)
                    except ProcessLookupError:
                        pass
        self.job.close()
        for process in live:
            try:
                process.wait(timeout=2)
            except subprocess.TimeoutExpired:
                process.kill()
        for reader in self.readers:
            reader.join(timeout=2)
        atexit.unregister(self.stop)


def wait_ready(supervisor, process, file, timeout, nlp=False):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if process.poll() is not None:
            raise Blocked("Service exited before readiness; see private runtime reports")
        try:
            state = json.loads(file.read_text(encoding="utf-8"))
            if state.get("ready") is True:
                if nlp and (state.get("auth_mode") != "portal" or state.get("pid") != process.pid):
                    raise Blocked("Unexpected NLP state; refusing demonstration or unrelated service")
                health = http_json(state["url"].rstrip("/") + "/api/health")
                if health.get("ready") is True:
                    return state
        except (OSError, ValueError, KeyError):
            pass
        time.sleep(0.2)
    raise Blocked("Service readiness timed out; see private runtime reports")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--development", action="store_true", help="Explicit synthetic auth + durable SQLite, not Google SSO")
    parser.add_argument("--env-file", type=Path, default=ROOT / ".env")
    parser.add_argument("--native-plan", type=Path, help="Optional local paths-only prepared runtime JSON")
    parser.add_argument("--backend-python", type=Path)
    parser.add_argument("--nlp-python", type=Path)
    parser.add_argument("--model", type=Path, help="Existing local embedding model directory; never downloaded")
    parser.add_argument("--runtime-dir", type=Path)
    parser.add_argument("--state-file", type=Path)
    parser.add_argument("--data-dir", type=Path, default=ROOT / "local-data")
    parser.add_argument("--port", type=int, default=8080)
    parser.add_argument("--readiness-timeout", type=int, default=120, choices=range(10, 601), metavar="10..600")
    parser.add_argument("--check-only", action="store_true", help="Run ci/lint/build/backend tests, but do not start services")
    args = parser.parse_args(argv)
    supervisor = lock = state_file = None
    stage, result, state = "configuration", {}, None
    exit_code = 1
    try:
        plan = load_plan(args.native_plan)
        env = env_values(args.env_file.read_text(encoding="utf-8-sig")) if args.env_file.exists() else {}
        env = {**env, **os.environ}
        env["PORTAL_AUTH_MODE"] = "development" if args.development else "google"
        if not 1 <= args.port <= 65535:
            raise Blocked("Port must be 1..65535")
        origin = "http://localhost:" + str(args.port)
        if env.get("PORTAL_PUBLIC_ORIGIN", origin).rstrip("/") != origin:
            raise Blocked("Native PORTAL_PUBLIC_ORIGIN must exactly match http://localhost:<port>")
        env["PORTAL_PUBLIC_ORIGIN"] = origin
        data = args.data_dir.expanduser().resolve()
        if any(part.lower() in {"tmp", "temp"} for part in data.parts):
            raise Blocked("User databases/uploads must use durable local-data, never a tmp directory")
        if data.is_relative_to(ROOT) and not data.is_relative_to(ROOT / "local-data"):
            raise Blocked("Repository user data must be under ignored local-data")
        if args.development:
            env["PORTAL_DATABASE_URL"] = "sqlite:///" + (data / "portal-development.sqlite3").as_posix()
            env["PORTAL_DEV_USERS_FILE"] = env.get("PORTAL_DEV_USERS_FILE") or str(ROOT / "backend" / "seed" / "dev_users.json")
            print("DEVELOPMENT ONLY: synthetic test accounts and SQLite. This is not Google SSO.")
        else:
            google_preflight(env, ROOT)
        backend_python = args.backend_python or Path(plan.get("python", sys.executable))
        nlp_python = args.nlp_python or Path(plan.get("nlp_python", str(backend_python)))
        model = args.model or (Path(plan["model"]) if "model" in plan else None)
        if not model or not model.is_dir():
            raise Blocked("Existing local model required: --model DIR (or prepared model path)")
        for name in ("backend_site_packages", "nlp_site_packages"):
            if name in plan and not Path(plan[name]).is_dir():
                raise Blocked("Prepared dependency directory missing: " + name)
        for executable in (backend_python, nlp_python):
            if not executable.is_file():
                raise Blocked("Configured Python executable is missing")
        npm = plan.get("npm") or shutil.which("npm")
        if not npm:
            raise Blocked("Node/npm required on PATH or in prepared native plan")
        runtime = private_dir((args.runtime_dir or Path(plan.get("runtime_dir", str(ROOT / ".portal-runtime")))).resolve())
        state_file = (args.state_file or Path(plan.get("state_file", str(runtime / "live-state.json")))).resolve()
        lock = runtime / "launcher.lock"
        try:
            lock.mkdir(mode=0o700)
        except FileExistsError:
            lock = None
            raise Blocked("Another launcher owns this runtime, or its lock is stale. Do not stop unrelated processes; inspect launcher.lock before removing it") from None
        private_write(lock / "owner.json", json.dumps({"pid": os.getpid()}))
        reports = private_dir(runtime / "tmp" / (time.strftime("%Y%m%d-%H%M%S") + "-" + secrets.token_hex(4)))
        for directory in (data, data / "nlp", data / "model-cache"):
            private_dir(directory)
        token = secrets.token_urlsafe(48)
        secret_values = [token, env.get("NLP_SERVICE_TOKEN", ""), env.get("DB_PASSWORD", ""), env.get("PORTAL_DATABASE_URL", ""), env.get("PORTAL_GOOGLE_CLIENT_SECRET", "")]
        supervisor = Supervisor(reports, secret_values)
        state = {"url": origin, "ready": False, "auth_mode": env["PORTAL_AUTH_MODE"], "pid": os.getpid(), "child_pids": [], "report_dir": str(reports), "status": "checking"}
        private_write(state_file, json.dumps(state, indent=2))
        backend_env = child_environment(env, plan.get("python_home"), plan.get("backend_site_packages"), plan.get("node"))
        nlp_env = child_environment(env, plan.get("nlp_python_home", plan.get("python_home")), plan.get("nlp_site_packages"))
        # Frontend builds and test doubles never receive operator secrets.
        clean = {k: v for k, v in backend_env.items() if not k.startswith(("PORTAL_", "DB_", "NLP_")) and not any(x in k.upper() for x in ("TOKEN", "SECRET", "PASSWORD", "COOKIE", "CREDENTIAL"))}
        test_env = dict(clean)
        test_env.update(PORTAL_AUTH_MODE="development", PORTAL_DATABASE_URL="sqlite://", TMP=str(reports), TEMP=str(reports), TMPDIR=str(reports))
        ci = [npm, "ci", "--no-audit", "--no-fund"]
        if plan.get("npm_cache"):
            ci += ["--offline", "--cache", plan["npm_cache"]]
        for name, command, cwd, child_env, timeout in (
            ("npm-ci", ci, ROOT / "frontend", clean, 300),
            ("frontend-lint", [npm, "run", "lint"], ROOT / "frontend", clean, 120),
            ("frontend-build", [npm, "run", "build"], ROOT / "frontend", clean, 180),
            ("backend-unittests", python_command(backend_python, plan.get("backend_site_packages"), ROOT / "backend", module="unittest", arguments=["discover", "-s", "tests", "-v"]), ROOT / "backend", test_env, 180),
        ):
            stage = name
            result[name] = supervisor.check(name, command, cwd, child_env, timeout)
            private_write(reports / "checks.json", json.dumps(result, indent=2))
        if not (ROOT / "frontend" / "dist" / "index.html").is_file():
            raise Blocked("Frontend build did not produce dist/index.html")
        if args.check_only:
            state["status"] = "checks-complete"
            print("Checks complete. No services were started. Reports: " + str(reports))
            exit_code = 0
            return exit_code
        with socket.socket() as probe:
            try:
                probe.bind(("127.0.0.1", args.port))
            except OSError:
                raise Blocked("Portal port is occupied; no existing process will be stopped") from None
        backend_env["NLP_SERVICE_TOKEN"] = token
        nlp_env["NLP_SERVICE_TOKEN"] = token
        # NLP needs no database credentials or Google client settings.
        nlp_env = {k: v for k, v in nlp_env.items() if not k.startswith(("PORTAL_", "DB_"))}
        stage = "nlp-startup"
        nlp_state_file = reports / "nlp-state.json"
        nlp = supervisor.start("nlp", python_command(nlp_python, plan.get("nlp_site_packages"), ROOT / "nlp", script=ROOT / "nlp" / "run_portal.py", arguments=["--model", model.resolve(), "--host", "127.0.0.1", "--port", "0", "--state-file", nlp_state_file, "--data-dir", data / "nlp", "--cache-dir", data / "model-cache"]), ROOT / "nlp", nlp_env, True)
        state["child_pids"] = [nlp.pid]
        private_write(state_file, json.dumps(state, indent=2))
        nlp_state = wait_ready(supervisor, nlp, nlp_state_file, args.readiness_timeout, nlp=True)
        parsed = urlsplit(nlp_state["url"])
        if parsed.scheme != "http" or parsed.hostname != "127.0.0.1" or not parsed.port or parsed.path or parsed.query or parsed.fragment or parsed.username or parsed.password:
            raise Blocked("Unexpected NLP loopback endpoint")
        backend_env["PORTAL_NLP_URL"] = nlp_state["url"]
        stage = "backend-startup"
        backend_state_file = reports / "backend-state.json"
        backend = supervisor.start("backend", python_command(backend_python, plan.get("backend_site_packages"), ROOT / "backend", module="portal_backend", arguments=["--host", "127.0.0.1", "--port", args.port, "--state-file", backend_state_file]), ROOT / "backend", backend_env, True)
        state["child_pids"].append(backend.pid)
        private_write(state_file, json.dumps(state, indent=2))
        wait_ready(supervisor, backend, backend_state_file, args.readiness_timeout)
        state.update(ready=True, status="ready", nlp_url=nlp_state["url"], child_state_files={"nlp": str(nlp_state_file), "backend": str(backend_state_file)})
        private_write(state_file, json.dumps(state, indent=2))
        print("READY " + origin + " (" + env["PORTAL_AUTH_MODE"] + "). Ctrl+C or close this console to stop only these children.")
        print("Safe state: " + str(state_file))
        stage = "running"
        while all(p.poll() is None for p in (nlp, backend)):
            time.sleep(0.5)
        raise Blocked("A service exited; stopping owned children")
    except KeyboardInterrupt:
        exit_code = 0
        print("Stopping owned portal children...")
    except Blocked as error:
        print("[blocked] " + str(error), file=sys.stderr)
    except (OSError, ValueError, TypeError):
        print("[blocked] Local launcher configuration or filesystem access failed at " + stage + "; no credentials are printed", file=sys.stderr)
    finally:
        if supervisor:
            supervisor.stop()
        if state is not None and state_file:
            state.update(ready=False, child_pids=[], status="stopped" if exit_code == 0 else "failed", last_stage=stage)
            private_write(state_file, json.dumps(state, indent=2))
        if lock:
            (lock / "owner.json").unlink(missing_ok=True)
            lock.rmdir()
    return exit_code


if __name__ == "__main__":
    raise SystemExit(main())
