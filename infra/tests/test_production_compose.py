"""Check operating boundaries in Compose's resolved model; no containers started."""
import json
import os
from pathlib import Path
import subprocess
import unittest


ROOT = Path(__file__).resolve().parents[2]


class ProductionComposeTests(unittest.TestCase):
    def config(self, https=False, **overrides):
        env = os.environ.copy()
        for line in (ROOT / "infra/production.env.example").read_text(encoding="utf-8").splitlines():
            if line and not line.startswith("#") and "=" in line:
                env.pop(line.split("=", 1)[0], None)
        env.update(DB_PASSWORD="ci-config-only-not-for-running", NLP_SERVICE_TOKEN="ci-config-only-not-for-running")
        env.update(overrides)
        command = ["docker", "compose", "--env-file", "infra/production.env.example", "-f", "infra/compose.production.yaml"]
        if https:
            command.extend(["-f", "infra/compose.production.https.yaml"])
        return subprocess.run([*command, "config", "--format", "json"],
                              cwd=ROOT, env=env, text=True, encoding="utf-8", capture_output=True)

    def resolved(self, **overrides):
        result = self.config(**overrides)
        self.assertEqual(result.returncode, 0, result.stderr)
        return json.loads(result.stdout)

    def test_only_frontend_is_published_on_loopback_and_database_network_is_internal(self):
        config = self.resolved()
        self.assertEqual(set(config["services"]), {"db", "spring", "nlp", "frontend"})
        self.assertTrue(config["networks"]["data"]["internal"])
        for name, service in config["services"].items():
            ports = service.get("ports", [])
            if name == "frontend":
                self.assertEqual(len(ports), 1)
                self.assertEqual(ports[0]["host_ip"], "127.0.0.1")
            else:
                self.assertEqual(ports, [], name)

    def test_every_service_recovers_and_persistent_data_uses_existing_host_folders(self):
        services = self.resolved()["services"]
        for name, service in services.items():
            self.assertEqual(service["restart"], "unless-stopped", name)
            self.assertGreater(int(service["mem_limit"]), 0, name)
            self.assertTrue(service["healthcheck"]["test"], name)
        for name, destination in (("db", "/var/lib/postgresql/data"), ("nlp", "/data")):
            mount = next(row for row in services[name]["volumes"] if row["target"] == destination)
            self.assertEqual(mount["type"], "bind")
            # Compose v2 can omit false fields from its normalized JSON.
            self.assertFalse(mount.get("bind", {}).get("create_host_path", False))
        self.assertEqual(services["spring"]["environment"]["NLP_SERVICE_TOKEN"], services["nlp"]["environment"]["NLP_SERVICE_TOKEN"])

    def test_missing_secrets_or_data_path_fail_before_startup(self):
        for key in ("DB_PASSWORD", "NLP_SERVICE_TOKEN", "PORTAL_DATA_DIR"):
            with self.subTest(key=key):
                result = self.config(**{key: ""})
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(key, result.stderr)

    def test_https_override_requires_an_explicit_external_hostname(self):
        result = self.config(https=True, PORTAL_PUBLIC_HOST="")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("PORTAL_PUBLIC_HOST", result.stderr)

    def test_https_override_secures_cookies_without_publishing_backend_ports(self):
        services = self.resolved(https=True, PORTAL_PUBLIC_HOST="portal.example.test", PORTAL_HTTPS_PORT="8443")["services"]
        self.assertEqual(set(services), {"db", "spring", "nlp", "frontend"})
        environment = services["spring"]["environment"]
        self.assertEqual(environment["SESSION_COOKIE_SECURE"], "true")
        self.assertEqual(environment["SERVER_FORWARD_HEADERS_STRATEGY"], "framework")
        frontend = services["frontend"]
        self.assertEqual(frontend["environment"]["PORTAL_PUBLIC_HOST"], "portal.example.test")
        self.assertEqual(frontend["environment"]["PORTAL_HTTPS_PORT"], "8443")
        self.assertEqual(frontend["ports"][0]["host_ip"], "127.0.0.1")
        mount = next(row for row in frontend["volumes"] if row["target"] == "/etc/nginx/templates/default.conf.template")
        self.assertTrue(mount["read_only"])
        for name in ("db", "spring", "nlp"):
            self.assertEqual(services[name].get("ports", []), [])

    def test_path_port_and_resource_overrides_reach_the_resolved_services(self):
        data = str(ROOT / "local-data" / "운영 경로 검사")
        services = self.resolved(PORTAL_DATA_DIR=data, BASE_PATH="/test/portal", PORTAL_HTTP_PORT="3099",
                                 DB_MEMORY_LIMIT="768m", SPRING_MEMORY_LIMIT="1536m", NLP_MEMORY_LIMIT="2g",
                                 FRONTEND_MEMORY_LIMIT="128m")["services"]
        self.assertEqual(services["spring"]["environment"]["BASE_PATH"], "/test/portal")
        self.assertEqual(services["frontend"]["build"]["args"]["BASE_PATH"], "/test/portal")
        self.assertEqual(str(services["frontend"]["ports"][0]["published"]), "3099")
        self.assertEqual(int(services["db"]["mem_limit"]), 768 * 1024**2)
        self.assertEqual(int(services["spring"]["mem_limit"]), 1536 * 1024**2)
        self.assertEqual(int(services["nlp"]["mem_limit"]), 2 * 1024**3)
        self.assertEqual(int(services["frontend"]["mem_limit"]), 128 * 1024**2)
        db_mount = next(row for row in services["db"]["volumes"] if row["target"] == "/var/lib/postgresql/data")
        self.assertEqual(Path(db_mount["source"]).resolve(), (Path(data) / "postgres").resolve())


if __name__ == "__main__":
    unittest.main()
