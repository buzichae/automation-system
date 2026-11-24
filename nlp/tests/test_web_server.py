"""Offline internal-HTTP tests. No listener, network, model, or heavy imports."""
from __future__ import annotations

import base64
from copy import deepcopy
from email.parser import Parser
import io
import json
import threading
from pathlib import Path
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch

from portal_nlp import web_server as web
from portal_nlp.business_context import resolve_business_context


def snapshot():
    return {"revision": 1,
            "intents": [{"intent_key": "a", "name": "A", "business": "A", "target_type": "QA", "target": "qa-a", "qa_keys": ["qa-a"], "active": True},
                        {"intent_key": "b", "name": "B", "business": "B", "target_type": "QA", "target": "qa-b", "active": True}],
            "examples": [{"id": "ea", "intent_key": "a", "example": "A example", "active": True},
                         {"id": "eb", "intent_key": "b", "example": "B example", "active": True}],
            "qa": [{"qa_key": "qa-a", "business": "A", "question": "A", "answer": "A answer", "source_doc_id": "da", "active": True},
                   {"qa_key": "qa-b", "business": "B", "question": "B", "answer": "B answer", "source_doc_id": "db", "active": True}],
            "documents": [{"id": "da", "business": "A", "title": "A PDF", "file": "a.pdf", "page_count": 1, "status": "ready", "active": True, "pages": [{"page": 1, "text": "A page"}]},
                          {"id": "db", "business": "B", "title": "B PDF", "file": "b.pdf", "page_count": 1, "status": "ready", "active": True, "pages": [{"page": 1, "text": "B page"}]}],
            "settings": {"answer_threshold": .92, "businesses": ["A", "B"], "secret-business": "B detail", "screen_routes": {}}}


class FakeStore:
    def __init__(self):
        self.data = snapshot()
        self.logs = {}
        self.events = []
        self.business_registry = {}

    def resolve_businesses(self, values, known_businesses=()):
        labels, registry = resolve_business_context(values, self.business_registry, known_businesses)
        self.business_registry = registry
        return labels

    def snapshot(self):
        return deepcopy(self.data)

    def prepare_change(self, kind, payload):
        candidate = self.snapshot()
        candidate["revision"] += 1
        if kind == "settings":
            candidate["settings"].update(payload)
        else:
            collection, key = {"qa": ("qa", "qa_key"), "document": ("documents", "id"),
                               "intent": ("intents", "intent_key"), "example": ("examples", "id")}[kind]
            candidate[collection].append(dict(payload, **{key: payload.get(key, "generated")}))
        self.events.append("prepare")
        return candidate

    def commit_change(self, candidate, expected_revision, actor, operation):
        assert expected_revision == self.data["revision"]
        self.events.append("commit")
        self.data = deepcopy(candidate)
        return self.snapshot()

    def log_question(self, user_id, business, question, result):
        assert not web.detect_privacy(question)
        key = len(self.logs) + 1
        self.logs[key] = {"id": key, "user_id": user_id, "business": business, "question": question,
                          "result": deepcopy(result), "created_at": "now", "reported_no_answer": False, "resolved": False}
        return key

    def get_question(self, log_id, user_id=None):
        row = self.logs.get(log_id)
        return deepcopy(row) if row and (user_id is None or row["user_id"] == user_id) else None

    def update_question(self, log_id, user_id, result):
        assert self.logs[log_id]["user_id"] == user_id
        self.logs[log_id]["result"] = deepcopy(result)

    def report_no_answer(self, log_id, user_id):
        assert self.logs[log_id]["user_id"] == user_id
        self.logs[log_id]["reported_no_answer"] = True

    def inbox(self, businesses):
        return [deepcopy(row) for row in self.logs.values() if row["business"] in businesses]

    def resolve_question(self, log_id, actor):
        self.logs[log_id]["resolved"] = True

    def document_path(self, doc_id):
        return None


class FakeEngine:
    def __init__(self, runtime, data):
        self.runtime, self.data, self.revision = runtime, deepcopy(data), data["revision"]
        self.calls = []

    def allowed_documents(self, business, allowed_doc_ids=None):
        return [row for row in self.data["documents"] if row["business"] == business
                and (allowed_doc_ids is None or row["id"] in allowed_doc_ids)]

    def ask(self, question, business, **scope):
        self.calls.append((question, business, scope))
        return {"kind": "candidates", "question": question, "message": "choose",
                "candidates": [{"intent_key": "a", "qa_key": "qa-a", "label": "A", "score": .8}],
                "trace": [], "revision": self.revision, "elapsed_ms": 0, "answer_generated": False}

    def select(self, question, intent_key, business, **scope):
        self.calls.append((question, intent_key, business, scope))
        return {"kind": "answer", "question": question, "message": "ok", "trace": [], "answer_generated": False}


class WebTests(unittest.TestCase):
    def setUp(self):
        self.store = FakeStore()
        self.runtime = object()
        self.app = web.Application(self.store, self.runtime, auth_mode="portal", service_token="test-service-token", engine_factory=FakeEngine)
        self.addCleanup(self.app.close)
        self.user = {"id": "opaque-user:id", "name": "User", "role": "member", "businesses": ["A"]}

    def call(self, method, route, body=None, user=None, headers=None, auth=True, raw=None):
        handler = web.Handler.__new__(web.Handler)
        handler.server = SimpleNamespace(application=self.app, allowed_hosts={"127.0.0.1:8765"})
        handler.command, handler.path = method, route
        handler.request_version, handler.requestline = "HTTP/1.1", method + " " + route + " HTTP/1.1"
        handler.close_connection = False
        handler.connection = SimpleNamespace(settimeout=lambda _: None)
        data = raw if raw is not None else json.dumps(body or {}).encode() if method in {"POST", "PATCH"} else b""
        fields = {"Host": "127.0.0.1:8765", "Origin": "http://127.0.0.1:8765"}
        if method in {"POST", "PATCH"}:
            fields.update({"Content-Type": "application/json", "Content-Length": str(len(data))})
        if auth and self.app.auth_mode == "portal":
            context = base64.urlsafe_b64encode(json.dumps(user or self.user).encode()).decode().rstrip("=")
            fields.update({"Authorization": "Bearer test-service-token", "X-Portal-Context": context})
        fields.update(headers or {})
        handler.headers = Parser().parsestr("\n".join(key + ": " + value for key, value in fields.items()))
        handler.rfile, handler.wfile = io.BytesIO(data), io.BytesIO()
        handler._dispatch()
        head, content = handler.wfile.getvalue().split(b"\r\n\r\n", 1)
        lines = head.decode().split("\r\n")
        response_headers = Parser().parsestr("\n".join(lines[1:]))
        result = json.loads(content) if content and response_headers.get_content_type() == "application/json" else content
        return int(lines[0].split()[1]), result, response_headers

    def test_health_is_ready_without_auth_and_has_security_headers(self):
        status, value, headers = self.call("GET", "/api/health", auth=False)
        self.assertEqual(status, 200)
        self.assertTrue(value["ready"])
        self.assertEqual(headers["Cache-Control"], "no-store")
        self.assertNotIn("unsafe-inline", headers["Content-Security-Policy"])
        self.assertNotIn("Access-Control-Allow-Origin", headers)

    def test_portal_requires_service_token_and_validated_context(self):
        self.assertEqual(self.call("GET", "/api/me", auth=False)[0], 401)
        self.assertEqual(self.call("GET", "/api/me", headers={"Authorization": "Bearer wrong"})[0], 401)
        for changes in ({"role": "root"}, {"businesses": "A"}, {"id": "bad\nuser"}, {"allowed_doc_ids": None}):
            self.assertEqual(self.call("GET", "/api/me", user=dict(self.user, **changes))[0], 401)
        self.assertEqual(self.call("GET", "/api/me")[1]["user"]["id"], self.user["id"])
        with self.assertRaises(ValueError):
            web.Application(self.store, self.runtime, engine_factory=FakeEngine)

    def test_portal_business_objects_accept_names_without_widening_scope(self):
        user = dict(self.user, businesses=[{"id": 1, "name": "A"}])
        status, result, _ = self.call("GET", "/api/me", user=user)
        self.assertEqual(status, 200)
        self.assertEqual(result["user"]["businesses"], ["A"])
        self.assertNotIn("_business_labels", result["user"])
        status, result, _ = self.call("GET", "/api/documents?business=A", user=user)
        self.assertEqual(status, 200)
        self.assertEqual([row["id"] for row in result["documents"]], ["da"])
        self.assertEqual(self.call("GET", "/api/documents?business=B", user=user)[0], 403)
        self.assertEqual(self.call("GET", "/api/documents/db/file?business=A", user=user)[0], 404)
        self.assertEqual(self.call("GET", "/api/admin/knowledge", user=user)[0], 403)
        restricted = dict(user, allowed_doc_ids=[], allowed_intent_keys=[])
        self.assertEqual(self.call("GET", "/api/documents?business=A", user=restricted)[1]["documents"], [])

    def test_business_rename_preserves_documents_questions_and_admin_changes(self):
        original = dict(self.user, businesses=[{"id": 1, "name": "A"}])
        status, question, _ = self.call("POST", "/api/ask", {"business": "A", "question": "question"}, user=original)
        self.assertEqual(status, 200)
        renamed = dict(original, businesses=[{"id": 1, "name": "Renamed"}])
        status, result, _ = self.call("GET", "/api/documents?business=Renamed", user=renamed)
        self.assertEqual(status, 200)
        self.assertEqual(result["documents"][0]["id"], "da")
        self.assertEqual(result["documents"][0]["business"], "Renamed")
        self.assertEqual(self.call("GET", "/api/documents?business=A", user=renamed)[0], 403)
        self.assertEqual(self.call("GET", "/api/me", user=dict(self.user, businesses=["A"]))[0], 409)
        self.assertEqual(self.call("GET", "/api/documents?business=Renamed",
                                   user=dict(self.user, businesses=["Renamed"]))[0], 200)
        route = "/api/ask/" + str(question["log_id"]) + "/no-answer"
        self.assertEqual(self.call("POST", route, user=renamed)[0], 200)
        admin = dict(renamed, role="admin")
        status, result, _ = self.call("GET", "/api/admin/questions", user=admin)
        self.assertEqual(status, 200)
        self.assertEqual(result["questions"][0]["business"], "Renamed")
        self.assertTrue(result["questions"][0]["reported_no_answer"])
        self.assertEqual(self.call("GET", "/api/admin/knowledge", user=admin)[1]["documents"][0]["business"], "Renamed")
        # Admin HTTP input uses the current label, while stored knowledge stays
        # on its original stable scope. Do not expose business B via the rename.
        payload = {"qa_key": "qa-a", "business": "Renamed", "question": "changed", "answer": "changed"}
        self.assertEqual(self.call("POST", "/api/admin/qa", payload, user=admin)[0], 202)
        self.app.executor.shutdown(wait=True)
        self.assertEqual(list(self.app.jobs.values())[-1]["status"], "done")
        self.assertEqual(self.store.data["qa"][-1]["business"], "A")
        self.assertEqual(self.store.logs[question["log_id"]]["business"], "A")

    def test_invalid_or_conflicting_business_context_cannot_bind_or_steal_scope(self):
        invalid = ([{"id": True, "name": "A"}], [{"id": 0, "name": "A"}],
                   [{"id": "1", "name": "A"}], [{"id": 2**63, "name": "A"}],
                   [{"id": 1, "name": "A;B"}], [{"id": 1, "name": "A"}, "B"],
                   [{"id": 1, "name": "A"}, {"id": 1, "name": "B"}],
                   [{"id": 1, "name": "A"}, {"id": 2, "name": "A"}])
        for businesses in invalid:
            with self.subTest(businesses=businesses):
                self.assertEqual(self.call("GET", "/api/me", user=dict(self.user, businesses=businesses))[0], 401)
                self.assertEqual(self.store.business_registry, {})
        original = dict(self.user, businesses=[{"id": 1, "name": "A"}])
        self.assertEqual(self.call("GET", "/api/me", user=original)[0], 200)
        for businesses in ([{"id": 2, "name": "A"}], [{"id": 1, "name": "B"}]):
            status, result, _ = self.call("GET", "/api/me", user=dict(self.user, businesses=businesses))
            self.assertEqual(status, 409)
            self.assertEqual(result["error"]["code"], "business_context_conflict")
        self.assertEqual(self.call("GET", "/api/documents?business=A", user=original)[0], 200)

    def test_invalid_token_and_other_invalid_context_fields_do_not_register_businesses(self):
        user = dict(self.user, businesses=[{"id": 1, "name": "A"}])
        self.assertEqual(self.call("GET", "/api/me", user=user, headers={"Authorization": "Bearer wrong"})[0], 401)
        self.assertEqual(self.call("GET", "/api/me", user=dict(user, role="root"))[0], 401)
        self.assertEqual(self.call("GET", "/api/me", user=dict(user, allowed_doc_ids=None))[0], 401)
        self.assertEqual(self.store.business_registry, {})

    def test_empty_operating_catalog_allows_first_common_content_without_phantom_tenant(self):
        for collection in ("documents", "qa", "intents", "examples"):
            self.store.data[collection] = []
        self.store.data["settings"] = {"businesses": []}
        self.app.engine = FakeEngine(self.runtime, self.store.snapshot())
        self.assertEqual(web._known_businesses(self.app.engine.data), [])
        admin = dict(self.user, role="admin", businesses=[{"id": 1, "name": "A"}])
        status, result, _ = self.call("POST", "/api/admin/qa",
                                      {"business": "", "question": "First question", "answer": "First answer"}, user=admin)
        self.assertEqual(status, 202)
        self.app.executor.shutdown(wait=True)
        self.assertEqual(self.app.jobs[result["job_id"]]["status"], "done")
        self.assertEqual(len(self.store.data["qa"]), 1)
        # A known different tenant still prevents shared-content edits.
        self.store.data["settings"]["businesses"] = ["B"]
        self.app.engine = FakeEngine(self.runtime, self.store.snapshot())
        self.assertEqual(self.call("POST", "/api/admin/qa", {"business": "", "question": "Q", "answer": "A"}, user=admin)[0], 403)

    def test_host_origin_and_body_bounds(self):
        for headers in ({"Host": "evil.example"}, {"Origin": "http://evil.example"}, {"Origin": "null"}, {"Transfer-Encoding": "chunked"}):
            status, value, response = self.call("POST", "/api/ask", headers=headers)
            self.assertIn(status, (400, 403))
            self.assertEqual(response["Connection"], "close")
            self.assertNotIn("evil.example", json.dumps(value))
        self.assertEqual(self.call("POST", "/api/ask", headers={"Content-Length": str(web.MAX_JSON + 1)})[0], 413)
        self.assertEqual(self.call("POST", "/api/ask", raw=b'{"question":1,"question":2}')[0], 400)

    def test_business_and_role_are_not_taken_from_body(self):
        body = {"business": "B", "question": "question", "role": "admin", "businesses": ["B"]}
        self.assertEqual(self.call("POST", "/api/ask", body)[0], 403)
        self.assertEqual(self.call("POST", "/api/admin/qa", {"role": "admin"})[0], 403)
        self.assertEqual(self.call("GET", "/api/documents?business=B")[0], 403)

    def test_privacy_never_reaches_engine_or_log(self):
        status, result, _ = self.call("POST", "/api/ask", {"business": "A", "question": "주민번호 900101-1234567"})
        self.assertEqual(status, 200)
        self.assertIsNone(result["log_id"])
        self.assertEqual(self.store.logs, {})
        self.assertEqual(self.app.engine.calls, [])
        self.assertNotIn("900101", json.dumps(result))

    def test_ask_logs_and_selection_uses_stored_question_last_offered_choice(self):
        result = self.call("POST", "/api/ask", {"business": "A", "question": "stored question"})[1]
        log_id = result["log_id"]
        route = f"/api/ask/{log_id}/select"
        self.assertEqual(self.call("POST", route, {"intent_key": "a", "qa_key": "not-offered"})[0], 403)
        self.assertEqual(self.call("POST", route, {"intent_key": "a", "qa_key": "qa-a"}, user=dict(self.user, id="other"))[0], 404)
        status, selected, _ = self.call("POST", route, {"intent_key": "a", "qa_key": "qa-a", "question": "forged"})
        self.assertEqual(status, 200)
        self.assertEqual(selected["log_id"], log_id)
        self.assertEqual(self.app.engine.calls[-1][0], "stored question")
        self.assertEqual(self.call("POST", route, {"intent_key": "a", "qa_key": "qa-a"})[0], 403)
        self.assertEqual(self.call("POST", f"/api/ask/{log_id}/no-answer", user=dict(self.user, id="other"))[0], 404)

    def _registered_faq_engine(self):
        from portal_nlp.engine import PortalEngine
        from tests.test_engine import FakeRuntime

        data = self.store.snapshot()
        for qa in data["qa"]:
            qa["source_page"] = 1
        self.app.engine = PortalEngine(FakeRuntime(), data)
        return self.app.engine

    def test_documents_and_examples_respect_allowlists(self):
        self._registered_faq_engine()
        restricted = dict(self.user, allowed_doc_ids=[], allowed_intent_keys=[])
        self.assertEqual(self.call("GET", "/api/documents?business=A", user=restricted)[1]["documents"], [])
        self.assertEqual(self.call("GET", "/api/documents/da/pages/1?business=A", user=restricted)[0], 404)
        self.assertEqual(self.call("GET", "/api/documents/da/pages/1?business=A")[1]["text"], "A page")
        examples = self.call("GET", "/api/examples?business=A")[1]["examples"]
        self.assertEqual([row["question"] for row in examples], ["A"])
        self.assertRegex(examples[0]["example_id"], r"^[a-f0-9]{32}$")
        self.assertEqual(self.call("GET", "/api/examples?business=A", user=restricted)[1]["examples"], [])
        self.assertEqual(self.call("GET", "/api/examples?business=A", user=dict(self.user, allowed_doc_ids=[]))[1]["examples"], [])

    def test_registered_example_returns_answer_on_first_request_and_rechecks_access(self):
        engine = self._registered_faq_engine()
        example = self.call("GET", "/api/examples?business=A")[1]["examples"][0]
        body = {"business": "A", "question": example["question"], "example_id": example["example_id"]}
        for denied in (dict(self.user, allowed_doc_ids=[]), dict(self.user, allowed_intent_keys=[])):
            self.assertEqual(404, self.call("POST", "/api/ask", body, user=denied)[0])
        self.assertEqual(404, self.call("POST", "/api/ask", dict(body, question="other"))[0])
        self.assertEqual(404, self.call("POST", "/api/ask", dict(body, example_id="f" * 32))[0])
        self.assertEqual(404, self.call("POST", "/api/ask", dict(body, business="B"),
                                        user=dict(self.user, businesses=["A", "B"]))[0])
        self.assertEqual(400, self.call("POST", "/api/ask", dict(body, mode="documents"))[0])
        self.assertEqual({}, self.store.logs)
        status, result, _ = self.call("POST", "/api/ask", dict(body, qa_key="qa-b"))
        self.assertEqual(200, status)
        self.assertEqual("answer", result["kind"])
        self.assertFalse(result["answer_generated"])
        self.assertEqual("qa-a", result["answer"]["qa_key"])
        self.assertEqual("A answer", result["answer"]["text"])
        self.assertEqual("da", result["answer"]["sources"][0]["document_id"])
        self.assertEqual([], engine.runtime.query_calls)
        self.assertEqual(1, result["log_id"])
        self.app.engine = type(engine)(engine.runtime, dict(engine.data, revision=2))
        self.assertEqual(404, self.call("POST", "/api/ask", body)[0])

    def test_admin_snapshot_cannot_expose_unrelated_business_or_registry_path(self):
        admin = dict(self.user, role="admin")
        result = self.call("GET", "/api/admin/knowledge", user=admin)[1]
        encoded = json.dumps(result)
        for secret in ("B answer", "B example", "B page", "a.pdf", "secret-business"):
            self.assertNotIn(secret, encoded)
        self.assertEqual(self.call("POST", "/api/admin/qa", {"qa_key": "qa-b", "business": "A"}, user=admin)[0], 403)
        self.assertEqual(self.call("PATCH", "/api/admin/settings", {"answer_threshold": .95}, user=admin)[0], 403)

    def test_demo_sessions_are_random_revoked_and_not_json_credentials(self):
        self.app.close()
        self.app = web.Application(self.store, self.runtime, auth_mode="demo", engine_factory=FakeEngine)
        self.addCleanup(self.app.close)
        result = self.call("POST", "/api/demo/login", {"user_id": "demo-admin"})
        cookie = result[2]["Set-Cookie"]
        self.assertIn("HttpOnly", cookie)
        self.assertIn("SameSite=Strict", cookie)
        self.assertNotIn(cookie.split("=", 1)[1].split(";", 1)[0], json.dumps(result[1]))
        old = cookie.split(";", 1)[0]
        self.assertEqual(self.call("GET", "/api/me", headers={"Cookie": old})[0], 200)
        new = self.call("POST", "/api/demo/login", {"user_id": "demo-member-1"}, headers={"Cookie": old})[2]["Set-Cookie"].split(";", 1)[0]
        self.assertNotEqual(old, new)
        self.assertEqual(self.call("GET", "/api/me", headers={"Cookie": old})[0], 401)
        self.assertEqual(self.call("POST", "/api/logout", headers={"Cookie": new})[0], 200)
        self.assertEqual(self.call("GET", "/api/me", headers={"Cookie": new})[0], 401)

    def test_rebuild_before_commit_and_swap_before_done_uses_one_runtime(self):
        admin = dict(self.user, role="admin", businesses=["A", "B"])
        old = self.app.engine
        entered, release = threading.Event(), threading.Event()
        def factory(runtime, data):
            self.assertIs(runtime, self.runtime)
            self.store.events.append("build")
            entered.set()
            release.wait(2)
            return FakeEngine(runtime, data)
        self.app.engine_factory = factory
        response = self.call("PATCH", "/api/admin/settings", {"answer_threshold": .95}, user=admin)
        self.assertEqual(response[0], 202)
        self.assertTrue(entered.wait(2))
        self.assertIs(self.app.engine, old)
        self.assertEqual(self.store.data["revision"], 1)
        self.assertTrue(self.call("GET", "/api/health")[1]["updating"])
        release.set()
        self.app.executor.shutdown(wait=True)
        job = self.app.jobs[response[1]["job_id"]]
        self.assertEqual(job["status"], "done")
        self.assertEqual(self.app.engine.revision, 2)
        self.assertEqual(self.store.events, ["prepare", "build", "commit"])

    def test_failed_build_does_not_commit_or_publish_and_errors_are_generic(self):
        admin = dict(self.user, role="admin", businesses=["A", "B"])
        old = self.app.engine
        self.app.engine_factory = Mock(side_effect=ValueError("sensitive/path/question"))
        response = self.call("PATCH", "/api/admin/settings", {"answer_threshold": .95}, user=admin)
        self.app.executor.shutdown(wait=True)
        result = self.call("GET", "/api/admin/jobs/" + response[1]["job_id"], user=admin)[1]
        self.assertEqual(result["status"], "error")
        self.assertNotIn("sensitive", json.dumps(result))
        self.assertIs(self.app.engine, old)
        self.assertEqual(self.store.data["revision"], 1)
        self.assertNotIn("commit", self.store.events)

    def test_authenticated_pdf_range_and_same_origin_frame_policy(self):
        class PDFStream(io.BytesIO):
            def fileno(self):
                return 123
        self.store.document_path = Mock(return_value=Path("registered.pdf"))
        with patch.object(Path, "is_file", return_value=True), patch.object(Path, "open", return_value=PDFStream(b"%PDF-123456")), patch.object(web.os, "fstat", return_value=SimpleNamespace(st_size=11)):
            status, content, headers = self.call("GET", "/api/documents/da/file?business=A", headers={"Range": "bytes=0-4"})
        self.assertEqual(status, 206)
        self.assertEqual(content, b"%PDF-")
        self.assertEqual(headers["Content-Range"], "bytes 0-4/11")
        self.assertEqual(headers["X-Frame-Options"], "SAMEORIGIN")
        self.assertIn("frame-ancestors 'self'", headers["Content-Security-Policy"])
        self.store.document_path.assert_called_once_with("da")

    def test_multipart_uses_email_parser_unique_filename_and_no_client_path(self):
        admin = dict(self.user, role="admin", businesses=["A", "B"])
        raw = (b'--boundary\r\nContent-Disposition: form-data; name="title"\r\n\r\nTest PDF\r\n'
               b'--boundary\r\nContent-Disposition: form-data; name="business"\r\n\r\nA\r\n'
               b'--boundary\r\nContent-Disposition: form-data; name="file"; filename="../../evil.pdf"\r\n'
               b'Content-Type: application/pdf\r\n\r\n%PDF-1.7\nfixture\r\n--boundary--\r\n')
        self.app.data_dir = Path("test-data")
        self.app.submit = Mock(return_value="job")
        stream = io.BytesIO()
        with patch.object(Path, "resolve", autospec=True, side_effect=lambda value: value), patch.object(Path, "mkdir"), patch.object(Path, "open", return_value=stream):
            status, result, _ = self.call("POST", "/api/admin/documents", user=admin, raw=raw,
                                         headers={"Content-Type": "multipart/form-data; boundary=boundary"})
        self.assertEqual(status, 202)
        self.assertEqual(result["job_id"], "job")
        payload = self.app.submit.call_args.args[2]
        self.assertRegex(payload["file"], r"^[a-f0-9]{32}\.pdf$")
        self.assertNotIn("evil", payload["file"])
        self.assertEqual(payload["business"], "A")

    def test_upload_extracts_max_300_pages_accepts_scan_and_cleans_failure(self):
        admin = dict(self.user, role="admin", businesses=["A", "B"])
        self.app.authorize_change = Mock()
        extract = Mock(return_value={"page_count": 1, "status": "no_text", "pages": []})
        self.app.jobs["job"] = {"status": "queued"}
        module = SimpleNamespace(extract_pdf=extract)
        with patch.dict("sys.modules", {"portal_nlp.knowledge": module}), patch.object(Path, "unlink") as unlink:
            self.app._run_job("job", admin, "document", {"business": "A"}, "own-upload.pdf")
            extract.assert_called_once_with(Path("own-upload.pdf"), max_pages=300)
            self.assertEqual(self.app.jobs["job"]["status"], "done")
            unlink.assert_not_called()
            extract.side_effect = ValueError("invalid encrypted file")
            self.app.jobs["failed"] = {"status": "queued"}
            self.app._run_job("failed", admin, "document", {}, "own-failed.pdf")
            self.assertEqual(self.app.jobs["failed"]["status"], "error")
            unlink.assert_called_once_with(missing_ok=True)

    def test_job_is_owner_or_business_scoped_admin_only(self):
        job_id = "a" * 32
        self.app.jobs[job_id] = {"id": job_id, "status": "queued", "message": "waiting",
                                  "_owner": self.user["id"], "_businesses": ["A"]}
        route = "/api/admin/jobs/" + job_id
        self.assertEqual(self.call("GET", route)[0], 200)
        self.assertEqual(self.call("GET", route, user=dict(self.user, id="other"))[0], 404)
        self.assertEqual(self.call("GET", route, user=dict(self.user, id="other", role="admin"))[0], 200)
        self.assertEqual(self.call("GET", route, user=dict(self.user, id="other", role="admin", businesses=["B"]))[0], 404)

    def test_configured_hosts_are_explicit_dns_names_not_wildcards(self):
        accepted = web._allowed_hosts(8765, "ask, Portal.Example,127.0.0.1")
        self.assertIn("ask:8765", accepted)
        self.assertIn("portal.example:8765", accepted)
        self.assertIn("127.0.0.1:8765", accepted)
        for invalid in ("*", "*.example", "http://ask", "ask/path", "ask:8765", "ask,", "user@ask"):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                web._allowed_hosts(8765, invalid)
        with patch.dict(web.os.environ, {"NLP_ALLOWED_HOSTS": "ask"}):
            self.assertIn("ask:8765", web._allowed_hosts(8765))
        status, _, _ = self.call("GET", "/api/health", headers={"Host": "ask:8765", "Origin": "http://ask:8765"})
        self.assertEqual(status, 403)  # not configured on this fake server

    def test_new_qa_intent_is_forwarded_and_generated_rows_rechecked(self):
        admin = dict(self.user, role="admin")
        payload = {"question": "New question", "answer": "New answer", "business": "A", "new_intent_name": "New intent"}
        with patch.object(self.app, "submit", return_value="new-job") as submit:
            self.assertEqual(self.call("POST", "/api/admin/qa", payload, user=admin)[0], 202)
            self.assertEqual(submit.call_args.args[2]["new_intent_name"], "New intent")
        before = snapshot()
        candidate = deepcopy(before)
        candidate["revision"] = 2
        candidate["qa"].append({"qa_key": "new-qa", "business": "A", "question": "New question", "answer": "New answer", "active": True})
        candidate["intents"].append({"intent_key": "new-intent", "business": "A", "name": "New intent", "target_type": "QA", "target": "new-qa", "qa_keys": ["new-qa"], "active": True})
        candidate["examples"].append({"id": "new-example", "intent_key": "new-intent", "example": "New question", "active": True})
        self.app.authorize_candidate(admin, before, candidate)
        with self.assertRaises(web.APIError):
            self.app.authorize_candidate(dict(admin, allowed_intent_keys=["a"]), before, candidate)
        candidate["intents"][-1]["business"] = "B"
        self.store.prepare_change = Mock(return_value=candidate)
        self.app.engine_factory = Mock(side_effect=AssertionError("must reject before building"))
        response = self.call("POST", "/api/admin/qa", payload, user=admin)
        self.assertEqual(response[0], 202)
        self.app.executor.shutdown(wait=True)
        self.assertEqual(self.app.jobs[response[1]["job_id"]]["status"], "error")
        self.app.engine_factory.assert_not_called()
        self.assertEqual(self.store.data["revision"], 1)

    def test_main_argument_contract_loads_on_main_thread_before_announcing_url(self):
        runtime = Mock()
        calls = []
        def load_runtime(*args, **kwargs):
            self.assertIs(threading.current_thread(), threading.main_thread())
            calls.append("model-ready")
            return runtime
        runtime_type = Mock(side_effect=load_runtime)
        server = SimpleNamespace(url="http://127.0.0.1:1234", serve_forever=Mock(), server_close=Mock())
        factory = Mock(side_effect=lambda *args, **kwargs: (calls.append("bound") or server))
        modules = {"portal_nlp.knowledge": SimpleNamespace(KnowledgeStore=Mock(return_value=self.store)),
                   "portal_nlp.engine": SimpleNamespace(SemanticRuntime=runtime_type)}
        with patch.dict("sys.modules", modules), patch.dict(web.os.environ, {}, clear=True), patch.object(web, "create_server", factory), patch.object(web, "_state"), patch("builtins.print", side_effect=lambda *args, **kwargs: calls.append("url")):
            result = web.main(["--demo", "--port", "0", "--host", "0.0.0.0"])
        self.assertEqual(result, 0)
        self.assertEqual(calls, ["model-ready", "bound", "url"])
        self.assertEqual(runtime_type.call_args.args[1], web.E5_REVISION)
        self.assertFalse(runtime_type.call_args.kwargs["allow_download"])
        self.assertEqual(factory.call_args.kwargs["host"], "0.0.0.0")
        self.assertEqual(factory.call_args.kwargs["port"], 0)
        server.server_close.assert_called_once()

    def test_static_traversal_and_pdf_auth_fail_closed(self):
        self.assertEqual(self.call("GET", "/../FINAL_CONTRACT.md")[0], 404)
        self.assertEqual(self.call("GET", "/%2e%2e/FINAL_CONTRACT.md")[0], 404)
        self.assertEqual(self.call("GET", "/api/documents/da/file?business=A", auth=False)[0], 401)
        self.assertEqual(self.call("GET", "/api/documents/db/file?business=A")[0], 404)


if __name__ == "__main__":
    unittest.main()
