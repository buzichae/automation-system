"""Deterministic semantic tests: no downloads, model execution or installs."""
from concurrent.futures import ThreadPoolExecutor
from copy import deepcopy
import json
import math
from pathlib import Path
import re
import sys
import types
import unittest
from unittest.mock import patch

from portal_nlp.engine import PortalEngine, SemanticRuntime, QUERY, PASSAGE
from tests.helpers import project_temp_directory


class FakeTokenizer:
    model_max_length = 32
    def __call__(self, text, add_special_tokens=True, return_offsets_mapping=False):
        offsets = [m.span() for m in re.finditer(r"\S+", text)]
        result = {"input_ids": list(range(len(offsets) + (2 if add_special_tokens else 0)))}
        if return_offsets_mapping:
            result["offset_mapping"] = offsets
        return result


class FakeRuntime:
    tokenizer = FakeTokenizer()
    max_seq_length = 12
    def __init__(self):
        self.corpus_calls = []
        self.query_calls = []
    def vector(self, text):
        if text in ("topic", "ambiguous"):
            return [1., 1., 0.]
        if text == "unknown":
            return [0., 0., 1.]
        return [0., 1., 0.] if "beta" in text else [1., 0., 0.]
    def encode_corpus(self, texts, prefix=QUERY):
        self.corpus_calls.append((list(texts), prefix))
        return [self.vector(text) for text in texts]
    def encode_query(self, text):
        self.query_calls.append(text)
        return self.vector(text)


def snapshot():
    return {"revision": 7,
        "intents": [{"intent_key": "topic", "name": "분류", "business": "", "target_type": "QA",
                     "target": "q1", "qa_keys": ["q1", "q2"], "active": True}],
        "examples": [{"id": "e1", "intent_key": "topic", "example": "topic", "active": True}],
        "qa": [{"qa_key": "q1", "business": "", "question": "alpha question", "answer": "등록 내용 하나",
                "source_doc_id": "d1", "source_page": 1, "active": True},
               {"qa_key": "q2", "business": "", "question": "beta question", "answer": "등록 내용 둘",
                "source_doc_id": "d1", "source_page": 2, "active": True}],
        "documents": [{"id": "d1", "title": "handbook", "business": "", "file": "private.pdf",
                       "page_count": 2, "status": "ready", "active": True,
                       "pages": [{"page": 1, "text": "alpha  exact\r\ntext one two three four five six seven eight nine"},
                                 {"page": 2, "text": "beta original page two"}]}],
        "settings": {"answer_threshold": .6, "no_answer_threshold": .2, "minimum_margin": .04,
                     "qa_min_score": .6, "qa_min_margin": .05, "document_min_score": .7,
                     "chunk_tokens": 6, "chunk_overlap": 2, "screen_routes": {}}}


class EngineTests(unittest.TestCase):
    def setUp(self):
        self.data = snapshot()
        self.runtime = FakeRuntime()
        self.engine = PortalEngine(self.runtime, self.data)

    def test_real_registered_lookup_and_one_query_encode(self):
        result = self.engine.ask("beta", "A")
        self.assertEqual("q2", result["answer"]["qa_key"])
        self.assertEqual("등록 내용 둘", result["answer"]["text"])
        self.assertEqual("registered_qa", result["answer"]["mode"])
        self.assertFalse(result["answer_generated"])
        self.assertEqual(["beta"], self.runtime.query_calls)
        self.assertEqual(7, result["revision"])
        self.assertEqual("/api/documents/d1/file#page=2", result["answer"]["sources"][0]["url"])

    def test_actual_query_and_passage_prefixes(self):
        self.assertEqual([QUERY, QUERY, PASSAGE], [p for _, p in self.runtime.corpus_calls])
        self.assertIn("alpha question", self.runtime.corpus_calls[1][0])
        self.assertTrue(all(t.startswith("handbook\n") for t in self.runtime.corpus_calls[2][0]))

    def test_qa_level_ambiguity_then_selection(self):
        result = self.engine.ask("ambiguous", "A")
        self.assertEqual("candidates", result["kind"])
        self.assertEqual({"q1", "q2"}, {c["qa_key"] for c in result["candidates"]})
        chosen = self.engine.select("ambiguous", "topic", "A", qa_key="q2")
        self.assertEqual("q2", chosen["answer"]["qa_key"])
        self.assertEqual(2, len(self.runtime.query_calls))
        self.assertEqual("no_answer", self.engine.select("alpha", "topic", "A", qa_key="missing")["kind"])

    def test_abstains_instead_of_unrelated_qa(self):
        self.assertEqual("no_answer", self.engine.ask("unknown", "A")["kind"])
        self.assertEqual("no_answer", self.engine.select("unknown", "topic", "A")["kind"])

    def test_privacy_precedes_encoding_and_never_echoes_raw(self):
        raw = "연락처 010-1234-5678 확인"
        for action in (lambda: self.engine.ask(raw, "A"), lambda: self.engine.select(raw, "topic", "A")):
            result = action()
            self.assertEqual("privacy_warning", result["kind"])
            self.assertNotIn("010-1234-5678", json.dumps(result, ensure_ascii=False))
            self.assertIn("미저장", result["question"])
        self.assertEqual([], self.runtime.query_calls)

    def test_empty_allowlists_deny_and_selection_does_not_authorize(self):
        for kwargs in ({"allowed_intent_keys": set()}, {"allowed_doc_ids": set()}):
            self.assertEqual("no_answer", self.engine.ask("alpha", "A", **kwargs)["kind"])
            self.assertEqual("no_answer", self.engine.select("alpha", "topic", "A", qa_key="q1", **kwargs)["kind"])
        self.assertEqual([], self.engine.allowed_documents("A", set()))
        self.assertEqual("no_answer", self.engine.ask("alpha", "A", mode="documents", allowed_doc_ids=set())["kind"])
        self.assertEqual([], self.runtime.query_calls)

    def test_all_three_business_scopes_are_independent(self):
        for collection in ("intents", "qa", "documents"):
            data = snapshot()
            for row in data[collection]:
                row["business"] = "B;C"
            engine = PortalEngine(FakeRuntime(), data)
            self.assertEqual("no_answer", engine.ask("alpha", "A")["kind"], collection)
            self.assertEqual("no_answer", engine.select("alpha", "topic", "A", qa_key="q1")["kind"], collection)
            self.assertEqual("answer", engine.ask("alpha", "C")["kind"], collection)

    def test_hidden_qa_never_becomes_candidate_or_answer(self):
        self.data["qa"][1]["business"] = "B"
        engine = PortalEngine(FakeRuntime(), self.data)
        result = engine.ask("ambiguous", "A")
        self.assertEqual("q1", result["answer"]["qa_key"])
        self.assertNotIn("beta question", json.dumps(result))
        self.assertEqual("no_answer", engine.select("beta", "topic", "A", qa_key="q2")["kind"])

    def test_inactive_rows_are_excluded(self):
        for collection in ("intents", "examples", "qa", "documents"):
            data = snapshot()
            for row in data[collection]:
                row["active"] = False
            engine = PortalEngine(FakeRuntime(), data)
            self.assertEqual("no_answer", engine.ask("alpha", "A")["kind"], collection)

    def test_document_mode_exact_offsets_page_and_budget(self):
        result = self.engine.ask("beta", "A", mode="documents")
        answer = result["answer"]
        self.assertEqual("document_quote", answer["mode"])
        self.assertEqual("beta original page two", answer["text"])
        self.assertEqual(2, answer["sources"][0]["page"])
        for chunk in self.engine._chunks:
            original = self.data["documents"][0]["pages"][chunk["page"] - 1]["text"]
            self.assertIn(chunk["quote"], original)
            count = len(self.runtime.tokenizer(PASSAGE + chunk["embedding_text"])["input_ids"])
            self.assertLessEqual(count, self.runtime.max_seq_length)
        self.assertTrue(any("  " in chunk["quote"] and "\r\n" in chunk["quote"] for chunk in self.engine._chunks))
        self.assertEqual(1, len(self.runtime.query_calls))

    def test_doc_route_is_by_id_not_title(self):
        self.data["intents"][0].update(target_type="DOC", target="d1")
        engine = PortalEngine(FakeRuntime(), self.data)
        self.assertEqual("document_quote", engine.ask("beta", "A")["answer"]["mode"])
        self.data["intents"][0]["target"] = "handbook"
        self.assertEqual("no_answer", PortalEngine(FakeRuntime(), self.data).ask("beta", "A")["kind"])

    def test_no_text_document_not_searched_but_registered_qa_allowed(self):
        self.data["documents"][0]["status"] = "no_text"
        engine = PortalEngine(FakeRuntime(), self.data)
        self.assertEqual("no_answer", engine.ask("alpha", "A", mode="documents")["kind"])
        self.assertEqual("answer", engine.ask("alpha", "A")["kind"])

    def test_screen_requires_configured_internal_route(self):
        self.data["intents"][0].update(target_type="SCREEN", target="task")
        for route in (None, "https://example.com", "//example.com", "/\\example.com"):
            self.data["settings"]["screen_routes"] = {"task": route}
            result = PortalEngine(FakeRuntime(), self.data).ask("alpha", "A")
            self.assertEqual("screen", result["kind"])
            self.assertFalse(result["screen"]["available"])
            self.assertIsNone(result["screen"]["path"])
        self.data["settings"]["screen_routes"] = {"task": "/tasks"}
        self.assertTrue(PortalEngine(FakeRuntime(), self.data).ask("alpha", "A")["screen"]["available"])

    def test_snapshot_is_independent_and_metadata_has_no_paths(self):
        self.data["qa"][0]["answer"] = "changed externally"
        exported = self.engine.data
        exported["qa"][0]["answer"] = "changed exported copy"
        self.assertEqual("등록 내용 하나", self.engine.ask("alpha", "A")["answer"]["text"])
        self.assertNotIn("file", self.engine.allowed_documents("A")[0])
        self.assertNotIn("pages", self.engine.allowed_documents("A")[0])

    def test_nonfinite_and_mismatched_vectors_rejected(self):
        for bad in ([float("nan"), 0, 1], [1, 0], [0, 0, 0]):
            self.runtime.encode_query = lambda text, v=bad: v
            with self.assertRaises(ValueError):
                self.engine.ask("alpha", "A")
        runtime = FakeRuntime()
        runtime.encode_corpus = lambda texts, prefix: [[float("inf"), 1, 0] for _ in texts]
        with self.assertRaises(ValueError):
            PortalEngine(runtime, snapshot())

    def test_intent_ambiguity_unique_candidates_max_three(self):
        for i in range(5):
            self.data["intents"].append(dict(self.data["intents"][0], intent_key="x" + str(i)))
            self.data["examples"].append({"id": str(i), "intent_key": "x" + str(i), "example": "topic"})
        engine = PortalEngine(FakeRuntime(), self.data)
        result = engine.ask("alpha", "A")
        self.assertEqual("candidates", result["kind"])
        self.assertEqual(3, len(result["candidates"]))
        self.assertEqual(3, len({c["intent_key"] for c in result["candidates"]}))

    def test_authorized_document_filter_applies_in_direct_mode(self):
        self.data["documents"][0]["business"] = "B"
        self.assertEqual("no_answer", PortalEngine(FakeRuntime(), self.data).ask("beta", "A", mode="documents")["kind"])

    def test_trace_is_plain_korean_actual_work(self):
        result = self.engine.ask("alpha", "A")
        self.assertTrue(result["trace"])
        for step in result["trace"]:
            self.assertEqual({"title", "detail", "status"}, set(step))
            self.assertRegex(step["title"], "[가-힣]")
        self.assertNotIn("생성했습니다", json.dumps(result, ensure_ascii=False))


class FakeEncoder:
    loads = []
    encodes = []
    max_seq_length = 32
    tokenizer = FakeTokenizer()
    def __init__(self, model, **kwargs):
        type(self).loads.append((model, kwargs))
    def get_sentence_embedding_dimension(self):
        return 3
    def encode(self, texts, **kwargs):
        type(self).encodes.append((list(texts), kwargs))
        return [[1., 2., 3.] for _ in texts]


class RuntimeTests(unittest.TestCase):
    def setUp(self):
        FakeEncoder.loads = []
        FakeEncoder.encodes = []
        self.module_patch = patch.dict(sys.modules, {"sentence_transformers": types.SimpleNamespace(SentenceTransformer=FakeEncoder)})
        self.module_patch.start()
        self.addCleanup(self.module_patch.stop)

    def test_lazy_local_once_threadsafe_and_rebuild_cache(self):
        with project_temp_directory() as directory:
            runtime = SemanticRuntime("local-model", "revision1", Path(directory))
            self.assertEqual([], FakeEncoder.loads)
            with ThreadPoolExecutor(max_workers=6) as pool:
                rows = list(pool.map(lambda _: runtime.encode_corpus(["same"]), range(12)))
            self.assertTrue(all(row == rows[0] for row in rows))
            self.assertEqual(1, len(FakeEncoder.loads))
            self.assertTrue(FakeEncoder.loads[0][1]["local_files_only"])
            self.assertEqual(1, len(FakeEncoder.encodes))
            second = SemanticRuntime("local-model", "revision1", Path(directory))
            self.assertEqual(rows[0], second.encode_corpus(["same"]))
            self.assertEqual(1, len(FakeEncoder.encodes))
            runtime.encode_query("same")
            self.assertEqual(["query: same"], FakeEncoder.encodes[-1][0])
            self.assertEqual(1, len(list(Path(directory).glob("*.json"))))

    def test_cache_key_includes_prefix_revision_content_model(self):
        with project_temp_directory() as directory:
            root = Path(directory)
            runtime = SemanticRuntime("local-model", "r1", root)
            runtime.encode_corpus(["one", "one"])
            self.assertEqual(1, len(FakeEncoder.encodes[0][0]))
            runtime.encode_corpus(["one"], prefix=PASSAGE)
            self.assertEqual(["passage: one"], FakeEncoder.encodes[-1][0])
            runtime.encode_corpus(["two"])
            SemanticRuntime("local-model", "r2", root).encode_corpus(["one"])
            SemanticRuntime("other-model", "r1", root).encode_corpus(["one"])
            self.assertEqual(5, len(list(root.glob("*.json"))))

    def test_corrupt_cache_never_silently_used_or_falls_back(self):
        with project_temp_directory() as directory:
            root = Path(directory)
            SemanticRuntime("m", "r", root).encode_corpus(["text"])
            file = next(root.glob("*.json"))
            for value in ([1, 0], [float("nan"), 1, 0], [0, 0, 0]):
                file.write_text(json.dumps(value), encoding="utf-8")
                with self.assertRaises(ValueError):
                    SemanticRuntime("m", "r", root).encode_corpus(["text"])
            self.assertEqual(1, len(FakeEncoder.encodes))

    def test_explicit_download_opt_in(self):
        with project_temp_directory() as directory:
            SemanticRuntime("m", None, Path(directory), allow_download=True).encode_query("hello")
            self.assertFalse(FakeEncoder.loads[0][1]["local_files_only"])


if __name__ == "__main__":
    unittest.main()
