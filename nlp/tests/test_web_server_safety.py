"""Offline safety regressions: no listener, network, model or sleeps."""
from pathlib import Path
import threading
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch

from portal_nlp import web_server as web
from tests import test_web_server as legacy
from tests.helpers import project_temp_directory


class SafetyTests(unittest.TestCase):
    setUp = legacy.WebTests.setUp
    call = legacy.WebTests.call

    def admin(self, **extra):
        return dict(self.user, role="admin", **extra)

    def test_history_allowlist_presence_fails_closed_for_read_and_resolve(self):
        key = self.store.log_question(self.user["id"], "A", "fixture", {"kind": "no_answer"})
        for scope in ({"allowed_doc_ids": []}, {"allowed_doc_ids": ["da", "db"]},
                      {"allowed_intent_keys": []}, {"allowed_intent_keys": ["a", "b"]}):
            with self.subTest(scope=scope), patch.object(self.store, "inbox") as inbox, patch.object(self.store, "get_question") as get:
                self.assertEqual(403, self.call("GET", "/api/admin/questions", user=self.admin(**scope))[0])
                self.assertEqual(403, self.call("POST", f"/api/admin/questions/{key}/resolve", user=self.admin(**scope))[0])
                inbox.assert_not_called()
                get.assert_not_called()
                self.assertFalse(self.store.logs[key]["resolved"])

    def test_business_only_admin_history_and_resolution_unchanged(self):
        a = self.store.log_question("other", "A", "fixture-a", {"kind": "no_answer"})
        b = self.store.log_question("other", "B", "fixture-b", {"kind": "no_answer"})
        status, value, _ = self.call("GET", "/api/admin/questions", user=self.admin())
        self.assertEqual(200, status)
        self.assertEqual([a], [row["id"] for row in value["questions"]])
        self.assertEqual(404, self.call("POST", f"/api/admin/questions/{b}/resolve", user=self.admin())[0])
        self.assertEqual(200, self.call("POST", f"/api/admin/questions/{a}/resolve", user=self.admin())[0])
        self.assertTrue(self.store.logs[a]["resolved"])

    def upload_call(self):
        raw = (b'--b\r\nContent-Disposition: form-data; name="title"\r\n\r\nFixture\r\n'
               b'--b\r\nContent-Disposition: form-data; name="business"\r\n\r\nA\r\n'
               b'--b\r\nContent-Disposition: form-data; name="file"; filename="a.pdf"\r\n'
               b'Content-Type: application/pdf\r\n\r\n%PDF-1.7 fixture\r\n--b--\r\n')
        return self.call("POST", "/api/admin/documents", user=self.admin(), raw=raw,
                         headers={"Content-Type": "multipart/form-data; boundary=b"})

    def test_partial_upload_write_failure_removes_owned_file(self):
        with project_temp_directory() as folder:
            self.app.data_dir = Path(folder)
            original = Path.open
            def broken_open(target, mode="r", *args, **kwargs):
                stream = original(target, mode, *args, **kwargs)
                if mode != "xb":
                    return stream
                class Broken:
                    def __enter__(self):
                        return self
                    def write(self, data):
                        stream.write(data[:4])
                        stream.flush()
                        raise OSError("fixture write failure")
                    def __exit__(self, *args):
                        stream.close()
                return Broken()
            with patch.object(Path, "open", broken_open):
                self.assertEqual(500, self.upload_call()[0])
            self.assertEqual([], list((Path(folder) / "uploads").iterdir()))
            self.assertEqual({}, self.app.jobs)

    def test_failed_exclusive_open_never_removes_existing_file(self):
        with project_temp_directory() as folder:
            self.app.data_dir = Path(folder)
            uploads = Path(folder) / "uploads"
            uploads.mkdir()
            target = uploads / ("f" * 32 + ".pdf")
            target.write_bytes(b"existing")
            with patch.object(web.uuid, "uuid4", return_value=SimpleNamespace(hex="f" * 32)):
                self.assertEqual(500, self.upload_call()[0])
            self.assertEqual(b"existing", target.read_bytes())
            self.assertEqual({}, self.app.jobs)

    def test_rejected_executor_submit_removes_provisional_job_and_upload(self):
        with project_temp_directory() as folder:
            target = Path(folder) / "upload.pdf"
            target.write_bytes(b"fixture")
            with patch.object(self.app.executor, "submit", side_effect=RuntimeError("rejected")):
                with self.assertRaises(web.APIError) as error:
                    self.app.submit(self.admin(), "qa", {"business": "A"}, target)
            self.assertEqual(503, error.exception.status)
            self.assertFalse(target.exists())
            self.assertEqual({}, self.app.jobs)

    def test_closed_application_rejects_and_cleans_upload(self):
        self.app.close()
        with project_temp_directory() as folder:
            target = Path(folder) / "upload.pdf"
            target.write_bytes(b"fixture")
            with self.assertRaises(web.APIError) as error:
                self.app.submit(self.admin(), "qa", {"business": "A"}, target)
            self.assertEqual(503, error.exception.status)
            self.assertFalse(target.exists())
            self.assertEqual({}, self.app.jobs)

    def test_close_waits_outside_state_lock_for_running_job(self):
        started, release, shutdown, finished = [threading.Event() for _ in range(4)]
        def work(*args):
            started.set()
            if not release.wait(5):
                return
            with self.app.lock:
                finished.set()
        self.app._run_job = work
        self.app.submit(self.admin(), "qa", {"business": "A"})
        self.assertTrue(started.wait(5))
        original = self.app.executor.shutdown
        def closing(**kwargs):
            shutdown.set()
            return original(**kwargs)
        with patch.object(self.app.executor, "shutdown", side_effect=closing):
            closer = threading.Thread(target=self.app.close, daemon=True)
            closer.start()
            try:
                self.assertTrue(shutdown.wait(5))
                self.assertTrue(self.app.closed)
                self.assertFalse(finished.is_set())
            finally:
                release.set()
                closer.join(5)
            self.assertFalse(closer.is_alive())
            self.assertTrue(finished.is_set())

    def test_submit_acceptance_is_serialized_with_close(self):
        accepting, release, closing = [threading.Event() for _ in range(3)]
        order, errors = [], []
        original_submit = self.app.executor.submit
        original_shutdown = self.app.executor.shutdown
        def accept(*args, **kwargs):
            accepting.set()
            if not release.wait(5):
                raise RuntimeError("fixture timeout")
            future = original_submit(*args, **kwargs)
            order.append("accepted")
            return future
        def shutdown(**kwargs):
            order.append("shutdown")
            return original_shutdown(**kwargs)
        def submit():
            try:
                self.app.submit(self.admin(), "qa", {"business": "A"})
            except Exception as error:
                errors.append(type(error).__name__)
        def close():
            closing.set()
            self.app.close()
        with patch.object(self.app.executor, "submit", side_effect=accept), patch.object(self.app.executor, "shutdown", side_effect=shutdown):
            submitter = threading.Thread(target=submit, daemon=True)
            submitter.start()
            self.assertTrue(accepting.wait(5))
            closer = threading.Thread(target=close, daemon=True)
            closer.start()
            try:
                self.assertTrue(closing.wait(5))
            finally:
                release.set()
                submitter.join(5)
                closer.join(5)
            self.assertFalse(submitter.is_alive())
            self.assertFalse(closer.is_alive())
        self.assertEqual([], errors)
        self.assertEqual(["accepted", "shutdown"], order)
        self.assertTrue(all(job["status"] == "done" for job in self.app.jobs.values()))

    def test_server_close_drains_inflight_handler_before_application_shutdown(self):
        entered, release, socket_closed, submitted = [threading.Event() for _ in range(4)]
        errors = []
        server = web.PortalHTTPServer.__new__(web.PortalHTTPServer)
        server.application = self.app
        server.socket = Mock()
        server.socket.close.side_effect = socket_closed.set
        server.shutdown_request = Mock()
        def handler(*args):
            entered.set()
            if not release.wait(5):
                return
            try:
                self.app.submit(self.admin(), "qa", {"business": "A"})
                submitted.set()
            except Exception as error:
                errors.append(type(error).__name__)
        server.finish_request = handler
        server.process_request(object(), ("fixture", 0))
        self.assertTrue(entered.wait(5))
        closer = threading.Thread(target=server.server_close, daemon=True)
        closer.start()
        try:
            self.assertTrue(socket_closed.wait(5))
            self.assertFalse(self.app.closed)
        finally:
            release.set()
            closer.join(5)
        self.assertFalse(closer.is_alive())
        self.assertTrue(submitted.is_set())
        self.assertEqual([], errors)
        self.assertTrue(self.app.closed)
        self.assertTrue(all(job["status"] == "done" for job in self.app.jobs.values()))

    def check_raw_settings_update(self, extra_settings):
        from portal_nlp.engine import PortalEngine
        from tests import test_engine as engine_tests
        data = engine_tests.snapshot()
        for collection in ("intents", "qa", "documents"):
            for row in data[collection]:
                row["business"] = "A"
        data["settings"].update(extra_settings)
        raw_settings = dict(data["settings"])
        self.store.data = data
        self.app.runtime = engine_tests.FakeRuntime()
        self.app.engine_factory = PortalEngine
        self.app.engine = PortalEngine(self.app.runtime, self.store.snapshot())
        self.assertNotEqual(raw_settings, self.app.engine.settings)
        self.app.jobs["legacy-settings"] = {"status": "queued"}
        self.app._run_job("legacy-settings", self.admin(allowed_doc_ids=["d1"], allowed_intent_keys=["topic"]),
            "example", {"id": "new-example", "intent_key": "topic", "example": "alpha paraphrase", "active": True}, None)
        self.assertEqual("done", self.app.jobs["legacy-settings"]["status"])
        self.assertEqual(raw_settings, self.store.snapshot()["settings"])
        self.assertEqual(8, self.app.engine.revision)
        self.assertTrue(any(row["id"] == "new-example" for row in self.app.engine.data["examples"]))

    def test_legacy_optional_defaults_do_not_look_like_unauthorized_setting_edits(self):
        self.check_raw_settings_update({})

    def test_effective_threshold_clamps_do_not_block_scoped_content_edits(self):
        self.check_raw_settings_update({"qa_candidate_min_score": .99, "qa_direct_min_score": .1,
            "candidate_intent_floor": .99, "candidate_document_min_score": .1,
            "document_direct_min_score": .1})

    def test_commit_failure_keeps_old_engine_revision_and_removes_upload(self):
        old = self.app.engine
        with project_temp_directory() as folder:
            target = Path(folder) / "upload.pdf"
            target.write_bytes(b"fixture")
            extract = Mock(return_value={"page_count": 1, "status": "no_text", "pages": []})
            self.app.jobs["fixture"] = {"status": "queued"}
            with patch.dict("sys.modules", {"portal_nlp.knowledge": SimpleNamespace(extract_pdf=extract)}), patch.object(self.store, "commit_change", side_effect=OSError("fixture commit failure")):
                self.app._run_job("fixture", self.admin(), "document", {"id": "new", "business": "A"}, target)
            self.assertIs(old, self.app.engine)
            self.assertEqual(1, self.app.engine.revision)
            self.assertEqual(1, self.store.data["revision"])
            self.assertEqual("error", self.app.jobs["fixture"]["status"])
            self.assertFalse(target.exists())

    def test_pdf_get_ranges_and_416_metadata(self):
        with project_temp_directory() as folder:
            target = Path(folder) / "fixture.pdf"
            target.write_bytes(b"0123456789")
            self.store.document_path = Mock(return_value=target)
            route = "/api/documents/da/file?business=A"
            for value, expected, content_range in (("bytes=2-4", b"234", "bytes 2-4/10"),
                    ("bytes=7-", b"789", "bytes 7-9/10"), ("bytes=-3", b"789", "bytes 7-9/10"),
                    ("bytes=-99", b"0123456789", "bytes 0-9/10"), ("bytes=8-99", b"89", "bytes 8-9/10")):
                with self.subTest(value=value):
                    status, body, headers = self.call("GET", route, headers={"Range": value})
                    self.assertEqual(206, status)
                    self.assertEqual(expected, body)
                    self.assertEqual(content_range, headers["Content-Range"])
            for value in ("bytes=", "bytes=-", "bytes=-0", "bytes=10-", "bytes=5-2", "bytes=0-1,3-4",
                          "items=0-1", "bytes=1-2\nRange: bytes=3-4", "bytes=" + "9" * 5000 + "-"):
                with self.subTest(case=value[:24]):
                    status, _, headers = self.call("GET", route, headers={"Range": value})
                    self.assertEqual(416, status)
                    self.assertEqual("bytes */10", headers["Content-Range"])
            target.write_bytes(b"")
            status, _, headers = self.call("GET", route, headers={"Range": "bytes=0-"})
            self.assertEqual(416, status)
            self.assertEqual("bytes */0", headers["Content-Range"])

    def test_head_ignores_range_and_unauthorized_pdf_never_discloses_metadata(self):
        with project_temp_directory() as folder:
            target = Path(folder) / "fixture.pdf"
            target.write_bytes(b"0123456789")
            self.store.document_path = Mock(return_value=target)
            route = "/api/documents/da/file?business=A"
            for value in ("bytes=1-2", "invalid", "bytes=999-"):
                status, body, headers = self.call("HEAD", route, headers={"Range": value})
                self.assertEqual(200, status)
                self.assertEqual(b"", body)
                self.assertEqual("10", headers["Content-Length"])
                self.assertIsNone(headers["Content-Range"])
            self.store.document_path.reset_mock()
            for method in ("GET", "HEAD"):
                for kwargs in ({"auth": False}, {"user": dict(self.user, allowed_doc_ids=[])}, {"user": dict(self.user, businesses=["B"])}):
                    status, _, headers = self.call(method, route, headers={"Range": "bytes=999-"}, **kwargs)
                    self.assertIn(status, (401, 403, 404))
                    self.assertIsNone(headers["Content-Range"])
                    self.assertIsNone(headers["Accept-Ranges"])
                    self.assertNotEqual("10", headers["Content-Length"])
            self.store.document_path.assert_not_called()

    def test_current_scope_revocation_between_offer_and_selection_actual_engine(self):
        from portal_nlp.engine import PortalEngine
        from tests import test_engine as engine_tests
        self.app.engine = PortalEngine(engine_tests.FakeRuntime(), engine_tests.snapshot())
        for changes in ({"allowed_doc_ids": []}, {"allowed_intent_keys": []}):
            offered = self.call("POST", "/api/ask", {"business": "A", "question": "ambiguous"})[1]
            self.assertEqual("candidates", offered["kind"])
            choice = offered["candidates"][0]
            status, result, _ = self.call("POST", f'/api/ask/{offered["log_id"]}/select',
                {"intent_key": choice["intent_key"], "qa_key": choice.get("qa_key")}, user=dict(self.user, **changes))
            self.assertEqual(200, status)
            self.assertNotIn("answer", result)
            self.assertEqual("no_answer", result["kind"])


if __name__ == "__main__":
    unittest.main()
