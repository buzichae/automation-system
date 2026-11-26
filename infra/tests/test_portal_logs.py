"""Offline archive/retention/failure tests: no Docker daemon, network or host agents."""
from contextlib import contextmanager
import importlib.util
import io
import json
from pathlib import Path
import plistlib
import sqlite3
import subprocess
import tempfile
import unittest
from unittest.mock import patch

SCRIPTS = Path(__file__).resolve().parents[1] / "scripts"


def load(name):
    spec = importlib.util.spec_from_file_location(name, SCRIPTS / (name + ".py"))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


logs = load("collect-portal-logs")
agent = load("build-macos-log-agent")
NOW = logs.parse_ns("2026-11-23T00:30:00.123456789Z")


class FakeDocker:
    project, context = "portal-test", "test-context"
    services = {"db", "spring", "nlp", "frontend"}

    def __init__(self):
        self.sources = [(str(index) * 64, service) for index, service in enumerate(sorted(self.services), 1)]
        self.fail = set()
        self.requests = []

    def now(self):
        return NOW

    def containers(self):
        return self.sources

    @contextmanager
    def logs(self, container, since, until):
        self.requests.append((container, since, until))
        if container in self.fail:
            raise logs.LogError("docker_logs_failed")
        yield [("stdout", io.BytesIO(b"2026-11-23T00:29:59.123456789Z same\n" * 2)),
               ("stderr", io.BytesIO(b"2026-11-23T00:29:59.999999999Z error\x00\xff\n"))]


class ArchiveTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="portal logs ")
        self.folder = Path(self.temporary.name).resolve()
        self.docker = FakeDocker()
        self.store = logs.Store(self.folder, self.docker.project, self.docker.context)

    def tearDown(self):
        self.temporary.cleanup()

    def ingest(self, day, text=b"message\n", container="a" * 64, service="spring"):
        line = (day + "T00:00:00.123456789Z ").encode() + text
        return self.store.ingest(container, service, [("stdout", io.BytesIO(line))], NOW, 0)

    def rows(self):
        result = []
        for path in sorted(self.folder.glob("*.sqlite3")):
            connection = sqlite3.connect(path)
            try:
                result.extend(connection.execute("SELECT service,stream,message FROM logs"))
            finally:
                connection.close()
        return result

    def test_all_services_streams_and_replay_preserve_real_duplicate_lines(self):
        first = logs.collect_once(self.docker, self.store, 14, NOW)
        self.assertTrue(first["ok"])
        self.assertEqual(first["inserted"], 12)
        reloaded = logs.Store(self.folder, self.docker.project, self.docker.context)
        self.assertEqual(logs.collect_once(self.docker, reloaded, 14, NOW)["inserted"], 0)
        self.assertEqual(len(self.rows()), 12)
        self.assertEqual({item[0] for item in self.rows()}, self.docker.services)
        self.assertEqual({item[1] for item in self.rows()}, {"stdout", "stderr"})
        self.assertIn(b"error\x00\xff\n", [item[2] for item in self.rows()])
        self.assertEqual(self.docker.requests[-1][1], NOW - 5 * logs.NS)

    def test_crash_after_commit_before_checkpoint_does_not_duplicate(self):
        with patch.object(self.store, "checkpoint", side_effect=OSError("disk full")):
            self.assertFalse(logs.collect_once(self.docker, self.store, 14, NOW)["ok"])
        self.assertFalse((self.folder / ".portal-log-state.json").exists())
        fresh = logs.Store(self.folder, self.docker.project, self.docker.context)
        self.assertEqual(logs.collect_once(self.docker, fresh, 14, NOW)["inserted"], 0)
        self.assertEqual(len(self.rows()), 12)

    def test_recreated_container_keeps_predecessor_records(self):
        logs.collect_once(self.docker, self.store, 14, NOW)
        self.docker.sources[0] = ("f" * 64, self.docker.sources[0][1])
        result = logs.collect_once(self.docker, self.store, 14, NOW)
        self.assertEqual(result["inserted"], 3)
        self.assertEqual(len(self.rows()), 15)

    def test_failed_source_does_not_advance_cursor_or_delete_archives(self):
        self.ingest("2026-11-01")
        self.docker.fail.add(self.docker.sources[0][0])
        result = logs.collect_once(self.docker, self.store, 14, NOW)
        self.assertFalse(result["ok"])
        self.assertNotIn(self.docker.sources[0][0], self.store.state["containers"])
        self.assertTrue((self.folder / "2026-11-01.sqlite3").exists())

    def test_missing_service_and_clock_skew_defer_deletion(self):
        self.ingest("2026-11-01")
        self.docker.sources.pop()
        self.assertFalse(logs.collect_once(self.docker, self.store, 14, NOW)["ok"])
        self.assertTrue((self.folder / "2026-11-01.sqlite3").exists())
        self.docker = FakeDocker()
        result = logs.collect_once(self.docker, self.store, 14, NOW + 301 * logs.NS)
        self.assertTrue(result["clock_skew"])
        self.assertEqual(result["expired"], [])

    def test_retention_preserves_cutoff_current_future_and_unowned_files(self):
        for day in ("2026-11-08", "2026-11-09", "2026-11-23", "2026-12-01"):
            self.ingest(day)
        (self.folder / "operator-notes.txt").write_text("keep", encoding="utf-8")
        unrelated = self.folder / "2026-11-01.sqlite3"
        connection = sqlite3.connect(unrelated)
        connection.execute("CREATE TABLE unrelated(value)")
        connection.close()
        result = self.store.expire(NOW, 14)
        self.assertEqual(result, ["2026-11-08.sqlite3"])
        for name in ("2026-11-09.sqlite3", "2026-11-23.sqlite3", "2026-12-01.sqlite3",
                     "2026-11-01.sqlite3", "operator-notes.txt"):
            self.assertTrue((self.folder / name).exists(), name)

    def test_korea_midnight_and_nanoseconds_are_preserved(self):
        source = io.BytesIO(b"2026-11-22T14:59:59.999999999Z before\n2026-11-22T15:00:00.000000001Z after\n")
        self.store.ingest("a" * 64, "nlp", [("stdout", source)], NOW, 0)
        self.assertTrue((self.folder / "2026-11-22.sqlite3").exists())
        self.assertTrue((self.folder / "2026-11-23.sqlite3").exists())
        self.assertEqual(logs.stamp_ns(logs.parse_ns("2026-11-23T09:30:00.123456789+09:00")),
                         "2026-11-23T00:30:00.123456789Z")

    def test_docker_cli_diagnostics_are_not_saved_as_application_logs(self):
        inserted, ignored = self.store.ingest("a" * 64, "db", [("stderr", io.BytesIO(b"client warning\n"))], NOW, 0)
        self.assertEqual((inserted, ignored), (0, 1))
        self.assertEqual(self.rows(), [])

    def test_other_context_project_and_nonempty_directory_are_refused(self):
        for project, context in (("different", self.docker.context), (self.docker.project, "other")):
            with self.assertRaises(logs.LogError):
                logs.Store(self.folder, project, context)
        subfolder = self.folder / "unrelated"
        subfolder.mkdir()
        (subfolder / "keep.txt").write_text("keep", encoding="utf-8")
        with self.assertRaises(logs.LogError):
            logs.Store(subfolder, self.docker.project, self.docker.context)

    def test_unowned_archive_is_not_overwritten(self):
        path = self.folder / "2026-11-23.sqlite3"
        connection = sqlite3.connect(path)
        connection.execute("CREATE TABLE other(value)")
        connection.close()
        with self.assertRaises(logs.LogError):
            self.ingest("2026-11-23")

    def test_process_lock_released_and_contention_refused(self):
        with logs.exclusive_lock(self.folder):
            with self.assertRaises(logs.LogError):
                with logs.exclusive_lock(self.folder):
                    self.fail("concurrent collector allowed")
        with logs.exclusive_lock(self.folder):
            pass

    def test_reader_filter_without_docker(self):
        logs.collect_once(self.docker, self.store, 14, NOW)
        records = list(logs.read_logs(self.folder, "spring", "2026-11-23", 2))
        self.assertEqual(len(records), 2)
        self.assertEqual({record["service"] for record in records}, {"spring"})
        self.assertEqual(records[0]["stream"], "stderr")
        self.assertIn("\\u0000", json.dumps(records[0]))

    def test_malformed_state_is_refused(self):
        (self.folder / ".portal-log-state.json").write_text(json.dumps({**self.store.identity, "containers": {"bad": {}}}))
        with self.assertRaises(logs.LogError):
            logs.Store(self.folder, self.docker.project, self.docker.context)

    def test_symlink_archive_is_never_expired(self):
        target = self.folder / "protected.db"
        target.write_bytes(b"preserve")
        path = self.folder / "2026-11-01.sqlite3"
        try:
            path.symlink_to(target)
        except OSError:
            self.skipTest("symlink privilege unavailable on Windows")
        self.assertEqual(self.store.expire(NOW, 14), [])
        self.assertEqual(target.read_bytes(), b"preserve")


class AgentTests(unittest.TestCase):
    def test_plist_paths_and_arguments_are_not_shell_commands(self):
        with tempfile.TemporaryDirectory(prefix="운영 logs ") as directory:
            root = Path(directory)
            compose = ["--env-file", str(root / "private env"), "-f", str(root / "compose.yaml")]
            config = agent.build_plist(root, root / "python", root / "docker", "colima", root / "archives", compose)
            decoded = plistlib.loads(plistlib.dumps(config))
            self.assertEqual(decoded, config)
            self.assertTrue(config["KeepAlive"])
            self.assertTrue(config["RunAtLoad"])
            self.assertEqual(config["ProgramArguments"][-len(compose):], compose)
            self.assertIn("colima", config["ProgramArguments"])
            self.assertNotIn("StartInterval", config)
            self.assertEqual(config["StandardErrorPath"], "/dev/null")


class DockerBoundaryTests(unittest.TestCase):
    def make_docker(self):
        docker = logs.Docker.__new__(logs.Docker)
        docker.executable, docker.context = "docker", "pinned-engine"
        docker.project, docker.services, docker.compose_args = "portal-test", {"spring"}, ["-p", "portal-test"]
        return docker

    def test_inspect_only_identity_and_labels_and_skip_seed_container(self):
        docker = self.make_docker()
        labels = {"com.docker.compose.project": docker.project, "com.docker.compose.service": "spring"}
        values = ["a" * 64 + "\n" + "b" * 64, "\n".join([
            json.dumps({"id": "a" * 64, "labels": labels}),
            json.dumps({"id": "b" * 64, "labels": {**labels, "com.docker.compose.oneoff": "True"}}),
        ])]
        with patch.object(docker, "query", side_effect=values) as query:
            self.assertEqual(docker.containers(), [("a" * 64, "spring")])
        template = query.call_args_list[1].args[0][2]
        self.assertIn(".Config.Labels", template)
        self.assertNotIn(".Config.Env", template)
        with patch.object(docker, "query", side_effect=["a" * 64, json.dumps({
            "id": "a" * 64, "labels": {**labels, "com.docker.compose.project": "unrelated"}
        })]):
            with self.assertRaises(logs.LogError):
                docker.containers()

    def test_log_snapshot_uses_pinned_engine_and_nonzero_never_yields_partial_output(self):
        docker = self.make_docker()
        with patch.object(logs.subprocess, "run", return_value=subprocess.CompletedProcess([], 1)) as run:
            with self.assertRaises(logs.LogError):
                with docker.logs("a" * 64, NOW - logs.NS, NOW):
                    self.fail("failed command exposed partial log output")
        command = run.call_args.args[0]
        self.assertEqual(command[:4], ["docker", "--context", "pinned-engine", "logs"])
        self.assertIn("--timestamps", command)
        self.assertEqual(command[command.index("--until") + 1], logs.stamp_ns(NOW))

    def test_query_failure_hides_docker_stderr_and_config_values(self):
        docker = self.make_docker()
        with patch.object(logs.subprocess, "run", return_value=subprocess.CompletedProcess([], 1, b"private-value")):
            with self.assertRaises(logs.LogError) as caught:
                docker.query(["compose", "config"])
        self.assertEqual(str(caught.exception), "docker_query_failed")


if __name__ == "__main__":
    unittest.main()
