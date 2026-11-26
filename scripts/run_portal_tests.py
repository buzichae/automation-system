"""Launcher-only checks. No subprocesses, sockets, models, or services are started."""
from __future__ import annotations

import contextlib
import io
import json
import os
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import Mock, patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import init_portal as init
import run_portal as launch


class LauncherTests(unittest.TestCase):
    def test_merge_preserves_real_password_and_other_real_values(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            file = root / ".env"
            file.write_text('DB_PASSWORD="existing-real-password"\nNLP_SERVICE_TOKEN=replace-with-generated-server-only-token\nDB_HOST=existing-host\n', encoding="utf-8")
            changed = init.initialize(root, file)
            values = init.env_values(file.read_text(encoding="utf-8"))
            self.assertEqual(values["DB_PASSWORD"], "existing-real-password")
            self.assertEqual(values["DB_HOST"], "existing-host")
            self.assertNotIn("DB_PASSWORD", changed)
            self.assertIn("NLP_SERVICE_TOKEN", changed)
            self.assertGreaterEqual(len(values["NLP_SERVICE_TOKEN"]), 48)
            self.assertEqual(init.initialize(root, file), [])
            self.assertEqual(values, init.env_values(file.read_text(encoding="utf-8")))
            if os.name != "nt":
                self.assertEqual(file.stat().st_mode & 0o777, 0o600)

    def test_dotenv_never_executes(self):
        self.assertEqual(init.env_values("VALUE='$(whoami)'\n")["VALUE"], "$(whoami)")
        with self.assertRaises(ValueError):
            init.env_values("VALUE=a\nVALUE=b")

    def test_google_default_never_launches_without_configuration(self):
        with patch.dict(os.environ, {}, clear=True), patch.object(launch.subprocess, "Popen") as process:
            with contextlib.redirect_stderr(io.StringIO()) as output:
                code = launch.main(["--env-file", str(init.ROOT / "local-config" / "portal-nonexistent-test-env")])
            self.assertEqual(code, 1)
            self.assertIn("PostgreSQL", output.getvalue())
            process.assert_not_called()

    def test_google_missing_config_never_falls_back(self):
        with self.assertRaisesRegex(launch.Blocked, "No development fallback"):
            launch.google_preflight({"PORTAL_DATABASE_URL": "postgresql://operator@localhost/portal"}, init.ROOT)

    def test_google_rejects_sqlite(self):
        with self.assertRaisesRegex(launch.Blocked, "PostgreSQL"):
            launch.google_preflight({"PORTAL_DATABASE_URL": "sqlite:///local.db"}, init.ROOT)

    def test_google_uses_operator_json_only(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "operator.json"
            file.write_text(json.dumps({"web": {"client_id": "operator-id", "client_secret": "operator-secret"}}), encoding="utf-8")
            env = {"PORTAL_DATABASE_URL": "postgresql://operator@localhost/portal", "PORTAL_GOOGLE_CLIENT_CONFIG_FILE": str(file), "PORTAL_GOOGLE_ALLOWED_DOMAINS": "example.invalid"}
            launch.google_preflight(env, init.ROOT)
            self.assertEqual(env["PORTAL_GOOGLE_CLIENT_CONFIG_FILE"], str(file))

    def test_plan_rejects_credentials(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "plan.json"
            file.write_text(json.dumps({"NLP_SERVICE_TOKEN": "not-allowed"}), encoding="utf-8")
            with self.assertRaises(launch.Blocked):
                launch.load_plan(file)

    def test_dependency_environments_are_isolated_and_portal_only(self):
        base = {"PYTHONHOME": "other-home", "PYTHONPATH": "other-dependencies", "NLP_DEMO": "1", "NLP_AUTH_MODE": "demo", "VIRTUAL_ENV": "other-venv"}
        backend = launch.child_environment(base, "backend-home", "backend-site")
        nlp = launch.child_environment(base, "nlp-home", "nlp-site")
        self.assertEqual(backend["PYTHONPATH"], "backend-site")
        self.assertEqual(nlp["PYTHONPATH"], "nlp-site")
        self.assertEqual(nlp["PYTHONHOME"], "nlp-home")
        self.assertEqual(nlp["NLP_AUTH_MODE"], "portal")
        self.assertEqual(nlp["NLP_DEMO"], "0")
        self.assertNotIn("VIRTUAL_ENV", backend)

    def test_embedded_bootstrap_uses_only_selected_site(self):
        command = launch.python_command("python", "nlp-site", "nlp-source", script="run_portal.py", arguments=["--port", "0"])
        self.assertIn("sys.path[:0]=sys.argv[1:3]", command[4])
        self.assertNotIn("backend-site", " ".join(command))
        self.assertNotIn("--demo", command)

    def test_check_result_is_based_on_real_exit_status(self):
        supervisor = launch.Supervisor.__new__(launch.Supervisor)
        process = Mock()
        supervisor.start = Mock(return_value=process)
        process.wait.return_value = 0
        self.assertEqual(supervisor.check("test", [], None, {}, 1)["exit_code"], 0)
        process.wait.return_value = 1
        with self.assertRaises(launch.Blocked):
            supervisor.check("test", [], None, {}, 1)

    def test_unrelated_or_demo_nlp_state_rejected_without_network(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "state.json"
            file.write_text(json.dumps({"ready": True, "pid": 99, "auth_mode": "demo", "url": "http://127.0.0.1:56769"}), encoding="utf-8")
            process = Mock(pid=100)
            process.poll.return_value = None
            with patch.object(launch, "http_json") as http:
                with self.assertRaises(launch.Blocked):
                    launch.wait_ready(None, process, file, 1, nlp=True)
                http.assert_not_called()


if __name__ == "__main__":
    unittest.main(verbosity=2)
