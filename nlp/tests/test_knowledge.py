"""Knowledge persistence, scope, staging and privacy tests; no models or network."""
from concurrent.futures import ThreadPoolExecutor
import hashlib
from pathlib import Path
import sys
from types import SimpleNamespace
import unittest
from unittest.mock import patch

from tests.helpers import project_temp_directory
from portal_nlp.knowledge import KnowledgeStore, KnowledgeError, RevisionConflict, extract_pdf
from portal_nlp.business_context import BusinessContextConflict, InvalidBusinessContext

SEED = Path(__file__).resolve().parents[1] / "seed"


class KnowledgeTests(unittest.TestCase):
    def setUp(self):
        self.temporary = project_temp_directory()
        self.root = Path(self.temporary.__enter__())
        self.root.chmod(0o777)
        self.store = KnowledgeStore(self.root / "data", SEED)

    def tearDown(self):
        self.temporary.__exit__(None, None, None)

    def save(self, kind, payload):
        previous = self.store.snapshot()["revision"]
        candidate = self.store.prepare_change(kind, payload)
        return self.store.commit_change(candidate, previous, "admin", "save_" + kind)

    def qa(self, **extra):
        return dict(question="새로운 등록 질문", answer="등록한 근거 답변", business="",
                    source_doc_id="doc-1", source_page=1, **extra)

    def test_actual_seed_bootstrap_and_independent_snapshot(self):
        data = self.store.snapshot()
        self.assertEqual(data["revision"], 1)
        self.assertEqual(len(data["documents"]), 4)
        self.assertEqual(len(data["intents"]), 16)
        self.assertEqual(len(data["qa"]), 14)
        self.assertEqual(data["settings"]["answer_threshold"], .92)
        self.assertTrue(all(q["source_doc_id"].startswith("doc-") for q in data["qa"]))
        routes = data["settings"]["qa_by_intent"]
        for key, values in routes.items():
            intent = next(i for i in data["intents"] if i["intent_key"] == key)
            self.assertTrue(set(values) <= set(intent["qa_keys"]))
        for i in data["intents"]:
            if i["target_type"] == "DOC":
                self.assertTrue(i["target"].startswith("doc-"))
        data["qa"][0]["answer"] = "changed copy"
        self.assertNotEqual(self.store.snapshot()["qa"][0]["answer"], "changed copy")
        self.assertEqual(len(list(self.store.uploads.iterdir())), 4)

    def test_bootstrap_once_no_seed_needed_on_reopen(self):
        self.save("settings", {"minimum_margin": .05})
        reopened = KnowledgeStore(self.root / "data", self.root / "missing-seed")
        self.assertEqual(reopened.snapshot()["revision"], 2)
        self.assertEqual(reopened.snapshot()["settings"]["minimum_margin"], .05)
        self.assertEqual(len(reopened.audit()), 2)

    def test_operating_seed_starts_empty_and_reopen_keeps_registered_document(self):
        seed = Path(__file__).resolve().parents[2] / "infra" / "production-nlp-seed"
        store = KnowledgeStore(self.root / "production", seed)
        initial = store.snapshot()
        for collection in ("documents", "qa", "intents", "examples"):
            self.assertEqual(initial[collection], [])
        self.assertEqual(initial["settings"]["businesses"], [])
        self.assertEqual(list(store.uploads.iterdir()), [])
        # Later administrator content must survive startup with the same empty
        # bootstrap inputs. Reopening must never replace the saved snapshot.
        doc = dict(self.store.snapshot()["documents"][0], business="사업 1")
        (store.uploads / doc["file"]).write_bytes(self.store.document_path(doc["id"]).read_bytes())
        candidate = store.prepare_change("document", doc)
        store.commit_change(candidate, initial["revision"], "admin", "document")
        reopened = KnowledgeStore(self.root / "production", self.root / "missing-seed")
        self.assertEqual(reopened.snapshot(), candidate)
        self.assertTrue(reopened.document_path(doc["id"]).is_file())

    def test_business_id_binding_survives_rename_and_reopen_without_rewriting_data(self):
        snapshot = self.store.snapshot()
        question = self.store.log_question("user", "사업 1", "question", {"kind": "no_answer"})
        self.assertEqual(self.store.resolve_businesses([{"id": 7, "name": "사업 1"}]), {"사업 1": "사업 1"})
        self.assertEqual(self.store.resolve_businesses([{"id": 7, "name": "변경된 사업"}]), {"사업 1": "변경된 사업"})
        reopened = KnowledgeStore(self.root / "data", self.root / "missing-seed")
        self.assertEqual(reopened.resolve_businesses([{"id": 7, "name": "변경된 사업"}]), {"사업 1": "변경된 사업"})
        self.assertEqual(reopened.resolve_businesses(["변경된 사업"]), {"사업 1": "변경된 사업"})
        self.assertEqual(reopened.snapshot(), snapshot)
        self.assertEqual(reopened.inbox(["사업 1"])[0]["id"], question)
        with self.assertRaises(BusinessContextConflict):
            reopened.resolve_businesses([{"id": 8, "name": "사업 1"}])
        with self.assertRaises(BusinessContextConflict):
            reopened.resolve_businesses(["사업 1"])
        with self.assertRaises(BusinessContextConflict):
            reopened.resolve_businesses([{"id": 8, "name": "변경된 사업"}])

    def test_business_context_failure_rolls_back_all_new_bindings(self):
        self.store.resolve_businesses([{"id": 1, "name": "A"}])
        with self.assertRaises(BusinessContextConflict):
            self.store.resolve_businesses([{"id": 2, "name": "B"}, {"id": 3, "name": "A"}])
        # The first item must not remain bound to ID 2 after the conflict.
        self.assertEqual(self.store.resolve_businesses([{"id": 3, "name": "B"}]), {"B": "B"})
        with self.assertRaises(InvalidBusinessContext):
            self.store.resolve_businesses([{"id": 4, "name": "C"}, {"id": False, "name": "D"}])
        self.assertEqual(self.store.resolve_businesses([{"id": 5, "name": "C"}]), {"C": "C"})

    def test_existing_database_adds_business_registry_without_resetting_knowledge(self):
        snapshot = self.store.snapshot()
        question = self.store.log_question("user", "사업 1", "question", {"kind": "no_answer"})
        # A database created before the ID contract has no registry table.
        with self.store._connection() as connection:
            connection.execute("DROP TABLE portal_businesses")
        reopened = KnowledgeStore(self.root / "data", self.root / "missing-seed")
        self.assertEqual(reopened.resolve_businesses([{"id": 1, "name": "사업 1"}]), {"사업 1": "사업 1"})
        self.assertEqual(reopened.snapshot(), snapshot)
        self.assertEqual(reopened.get_question(question)["business"], "사업 1")

    def test_concurrent_business_binding_has_one_owner(self):
        def bind(ident):
            try:
                self.store.resolve_businesses([{"id": ident, "name": "A"}])
                return "bound"
            except BusinessContextConflict:
                return "conflict"
        with ThreadPoolExecutor(max_workers=2) as executor:
            self.assertCountEqual(list(executor.map(bind, (1, 2))), ["bound", "conflict"])

    def test_seed_files_unchanged(self):
        files = [p for p in SEED.rglob("*") if p.is_file()]
        before = {p: hashlib.sha256(p.read_bytes()).digest() for p in files}
        KnowledgeStore(self.root / "second", SEED)
        self.assertEqual(before, {p: hashlib.sha256(p.read_bytes()).digest() for p in files})

    def test_prepare_is_nonpersistent_and_commit_is_revision_checked(self):
        old = self.store.snapshot()
        first = self.store.prepare_change("settings", {"minimum_margin": .07})
        second = self.store.prepare_change("settings", {"minimum_margin": .08})
        self.assertEqual(self.store.snapshot(), old)
        self.store.commit_change(first, 1, "admin", "settings")
        with self.assertRaises(RevisionConflict):
            self.store.commit_change(second, 1, "admin", "settings")
        self.assertEqual(self.store.snapshot(), first)
        self.assertEqual(len(self.store.audit()), 2)
        first["settings"]["minimum_margin"] = .99
        self.assertEqual(self.store.snapshot()["settings"]["minimum_margin"], .07)

    def test_invalid_audit_actor_rolls_back_snapshot(self):
        old = self.store.snapshot()
        candidate = self.store.prepare_change("settings", {"minimum_margin": .06})
        with self.assertRaises(KnowledgeError):
            self.store.commit_change(candidate, 1, "", "settings")
        self.assertEqual(self.store.snapshot(), old)
        self.assertEqual(len(self.store.audit()), 1)

    def test_arbitrary_new_intent_qa_attachment_updates_routing_and_example(self):
        self.save("intent", {"intent_key": "novel_route", "name": "새 분류", "target_type": "QA", "target": "QA-02"})
        result = self.save("qa", self.qa(intent_keys=["novel_route"]))
        added = next(q for q in result["qa"] if q["question"] == "새로운 등록 질문")
        route = next(i for i in result["intents"] if i["intent_key"] == "novel_route")
        self.assertIn(added["qa_key"], route["qa_keys"])
        example = next(e for e in result["examples"] if e["intent_key"] == "novel_route")
        self.assertEqual(example["example"], added["question"])
        self.assertNotIn("intent_keys", added)
        self.assertNotIn("add_example", added)
        again = self.save("qa", dict(added, intent_keys=["novel_route"]))
        self.assertEqual(len(again["examples"]), len(result["examples"]))

    def test_new_intent_name_creates_scoped_route_and_example_atomically(self):
        old = self.store.snapshot()
        payload = self.qa(new_intent_name="완전히 새로운 분류")
        payload.update(business="사업 1", source_doc_id="doc-4")
        candidate = self.store.prepare_change("qa", payload)
        self.assertEqual(self.store.snapshot(), old)
        self.assertEqual(candidate["revision"], old["revision"] + 1)
        intent = candidate["intents"][-1]
        qa = candidate["qa"][-1]
        example = candidate["examples"][-1]
        self.assertEqual(intent["name"], "완전히 새로운 분류")
        self.assertEqual(intent["business"], qa["business"])
        self.assertEqual(intent["qa_keys"], [qa["qa_key"]])
        self.assertEqual(intent["target"], qa["qa_key"])
        self.assertEqual(intent["target_type"], "QA")
        self.assertEqual(example["intent_key"], intent["intent_key"])
        self.assertEqual(example["example"], qa["question"])
        self.assertNotIn("new_intent_name", qa)
        self.store.commit_change(candidate, old["revision"], "admin", "qa")
        self.assertEqual(self.store.snapshot(), candidate)

    def test_new_intent_name_can_skip_example_and_attach_existing_routes(self):
        old = self.store.snapshot()
        candidate = self.store.prepare_change("qa", self.qa(new_intent_name="새 분류",
            intent_keys=["sick_leave"], add_example=False))
        self.assertEqual(len(candidate["examples"]), len(old["examples"]))
        added = candidate["qa"][-1]["qa_key"]
        for key in ["sick_leave", candidate["intents"][-1]["intent_key"]]:
            intent = next(i for i in candidate["intents"] if i["intent_key"] == key)
            self.assertIn(added, intent["qa_keys"])

    def test_invalid_new_intent_name_or_source_never_persists(self):
        old = self.store.snapshot()
        for name in [None, "", "  ", 12, "x" * 301]:
            with self.subTest(name=name), self.assertRaises(KnowledgeError):
                self.store.prepare_change("qa", self.qa(new_intent_name=name))
        payload = self.qa(new_intent_name="분류")
        payload["source_doc_id"] = "doc-4"
        with self.assertRaises(KnowledgeError):
            self.store.prepare_change("qa", payload)
        self.assertEqual(self.store.snapshot(), old)

    def test_add_example_false_still_routes_qa(self):
        old = self.store.snapshot()
        candidate = self.store.prepare_change("qa", self.qa(intent_keys=["sick_leave"], add_example=False))
        self.assertEqual(len(candidate["examples"]), len(old["examples"]))
        self.assertEqual(len(next(i for i in candidate["intents"] if i["intent_key"] == "sick_leave")["qa_keys"]), 2)

    def test_non_qa_and_unknown_intents_cannot_receive_qa(self):
        for intent in ["privacy", "my_tasks", "unknown"]:
            with self.subTest(intent=intent), self.assertRaises(KnowledgeError):
                self.store.prepare_change("qa", self.qa(intent_keys=[intent]))
        self.assertEqual(self.store.snapshot()["revision"], 1)

    def test_example_updates_and_duplicate_pairs(self):
        example = self.store.snapshot()["examples"][0]
        self.save("example", {"id": example["id"], "example": "새로운 표현"})
        with self.assertRaises(KnowledgeError):
            self.store.prepare_change("example", {"intent_key": example["intent_key"], "example": " 새로운  표현 "})
        with self.assertRaises(KnowledgeError):
            self.store.prepare_change("example", {"intent_key": "unknown", "example": "질문"})

    def test_references_scopes_and_page_ranges(self):
        for change in [{"source_page": 100}, {"source_doc_id": "missing"},
                       {"source_doc_id": "doc-4", "business": ""},
                       {"source_doc_id": "doc-4", "business": "다른 사업"}]:
            payload = self.qa()
            payload.update(change)
            with self.subTest(change=change), self.assertRaises(KnowledgeError):
                self.store.prepare_change("qa", payload)
        valid = self.qa()
        valid.update(source_doc_id="doc-4", business="사업 1")
        self.store.prepare_change("qa", valid)
        valid["intent_keys"] = ["sick_leave"]
        with self.assertRaises(KnowledgeError):
            self.store.prepare_change("qa", valid)

    def test_threshold_and_screen_validation(self):
        for change in [{"answer_threshold": .1}, {"qa_min_score": float("nan")},
                       {"minimum_margin": True}, {"chunk_overlap": 384},
                       {"screen_routes": {"/my-tasks": "//evil.test"}}]:
            with self.subTest(change=change), self.assertRaises(KnowledgeError):
                self.store.prepare_change("settings", change)
        self.save("settings", {"screen_routes": {"/my-tasks": "/tasks"}})
        for route in ["//evil.test", "/%2fexample.com", "/a/../b", "/a\\b"]:
            with self.subTest(route=route), self.assertRaises(KnowledgeError):
                self.store.prepare_change("intent", {"name": "route", "target_type": "SCREEN", "target": route})

    def test_paths_are_registry_only_and_traversal_rejected(self):
        self.assertTrue(self.store.document_path("doc-1").is_file())
        for key in ["../doc-1", "%2e%2e", "doc-1.pdf", "/doc-1", "unknown"]:
            self.assertIsNone(self.store.document_path(key))
        document = self.store.snapshot()["documents"][0]
        for name in ["../bad.pdf", "C:\\bad.pdf", "%2e%2e.pdf", "nested/file.pdf"]:
            with self.subTest(name=name), self.assertRaises(KnowledgeError):
                self.store.prepare_change("document", dict(document, file=name))
        self.save("document", {"id": document["id"], "active": False})
        self.assertIsNone(self.store.document_path(document["id"]))

    def test_scan_pdf_is_valid_qa_source_without_searchable_text(self):
        (self.store.uploads / "scan.pdf").write_bytes(b"%PDF-1.4\nfixture")
        self.save("document", dict(id="scan", title="스캔", file="scan.pdf", page_count=1,
                                  status="no_text", pages=[{"page": 1, "text": ""}]))
        qa = self.qa()
        qa["source_doc_id"] = "scan"
        self.save("qa", qa)
        self.assertEqual(self.store.snapshot()["documents"][-1]["status"], "no_text")

    def test_question_ownership_inbox_feedback_and_resolution(self):
        one = self.store.log_question("alice", "사업 1", "질문", {"kind": "no_answer"})
        two = self.store.log_question("alice", "사업 2", "다른 질문", {"kind": "no_answer"})
        three = self.store.log_question("bob", "사업 1", "답 있는 질문", {"kind": "answer"})
        self.assertIsNone(self.store.get_question(one, "bob"))
        self.assertIsNone(self.store.get_question(99999))
        with self.assertRaises(PermissionError):
            self.store.update_question(one, "bob", {"kind": "answer"})
        with self.assertRaises(PermissionError):
            self.store.report_no_answer(one, "bob")
        self.assertEqual([q["id"] for q in self.store.inbox(["사업 1"])], [one])
        self.assertEqual(self.store.inbox([]), [])
        self.store.report_no_answer(three, "bob")
        self.assertEqual({q["id"] for q in self.store.inbox(["사업 1"])}, {one, three})
        self.store.update_question(one, "alice", {"kind": "answer"})
        self.assertEqual([q["id"] for q in self.store.inbox(["사업 1"])], [three])
        self.store.resolve_question(three, "admin")
        self.assertTrue(self.store.get_question(three)["resolved"])
        self.assertEqual(self.store.inbox(["사업 1"]), [])
        self.assertTrue(self.store.get_question(two)["created_at"].endswith("Z"))
        self.assertEqual(self.store.audit()[0]["question_id"], three)
        reopened = KnowledgeStore(self.root / "data", SEED)
        self.assertTrue(reopened.get_question(three)["resolved"])

    def test_pii_rejected_in_question_and_nested_results(self):
        for raw in ["전화 010-1234-5678", "주민번호 900101-1234567", "계좌 123-456-789012"]:
            with self.subTest(raw=raw), self.assertRaises(KnowledgeError):
                self.store.log_question("alice", "사업 1", raw, {"kind": "no_answer"})
        with self.assertRaises(KnowledgeError):
            self.store.log_question("alice", "사업 1", "안전한 질문", {"trace": [{"detail": "010-1234-5678"}]})
        one = self.store.log_question("alice", "사업 1", "안전한 질문", {"kind": "no_answer"})
        with self.assertRaises(KnowledgeError):
            self.store.update_question(one, "alice", {"question": "010-1234-5678"})
        self.assertEqual(len(self.store.inbox(["사업 1"])), 1)
        self.assertNotIn("010-1234-5678", self.store.db_path.read_bytes().decode("utf-8", errors="ignore"))

    def test_concurrent_commit_has_exactly_one_winner(self):
        other = KnowledgeStore(self.root / "data", SEED)
        first = self.store.prepare_change("settings", {"minimum_margin": .06})
        second = other.prepare_change("settings", {"minimum_margin": .07})

        def commit(pair):
            store, candidate = pair
            try:
                store.commit_change(candidate, 1, "admin", "settings")
                return "committed"
            except RevisionConflict:
                return "conflict"

        with ThreadPoolExecutor(max_workers=2) as pool:
            outcomes = list(pool.map(commit, [(self.store, first), (other, second)]))
        self.assertCountEqual(outcomes, ["committed", "conflict"])
        self.assertEqual(self.store.snapshot()["revision"], 2)
        self.assertEqual(len(self.store.audit()), 2)

    def test_malformed_references_fail_validation(self):
        for source in [[], {}, None, "../bad"]:
            payload = self.qa()
            payload["source_doc_id"] = source
            with self.subTest(source=source), self.assertRaises(KnowledgeError):
                self.store.prepare_change("qa", payload)

    def test_invalid_direct_commit_cannot_bypass_validation(self):
        candidate = self.store.snapshot()
        candidate["revision"] += 1
        candidate["qa"][0]["source_page"] = 0
        with self.assertRaises(KnowledgeError):
            self.store.commit_change(candidate, 1, "admin", "qa")
        self.assertEqual(self.store.snapshot()["revision"], 1)


class PdfTests(unittest.TestCase):
    def test_extract_lazy_dependency_and_validation(self):
        source = SEED / "documents" / "정보보안수칙_예시.pdf"
        with patch.dict(sys.modules, {"pypdf": None}):
            with self.assertRaisesRegex(RuntimeError, "6.21.4"):
                extract_pdf(source)
        for encrypted, count in [(True, 1), (False, 301), (False, 0)]:
            fake = SimpleNamespace(PdfReader=lambda *a, **k: SimpleNamespace(
                is_encrypted=encrypted, pages=[None] * count))
            with patch.dict(sys.modules, {"pypdf": fake}), self.assertRaises(KnowledgeError):
                extract_pdf(source)
        for text, status in [("원문", "ready"), ("", "no_text")]:
            fake = SimpleNamespace(PdfReader=lambda *a, **k: SimpleNamespace(
                is_encrypted=False, pages=[SimpleNamespace(extract_text=lambda: text)]))
            with patch.dict(sys.modules, {"pypdf": fake}):
                result = extract_pdf(source)
            self.assertEqual(result, {"page_count": 1, "status": status, "pages": [{"page": 1, "text": text}]})
        with self.assertRaises(KnowledgeError):
            extract_pdf(source, max_pages=0)


if __name__ == "__main__":
    unittest.main()
