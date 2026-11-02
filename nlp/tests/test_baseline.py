"""Offline, stdlib-only regression tests for the supplied baseline.

Run from the project root:
    python -B -m unittest discover -s tests -p test_baseline.py -v

Only dataset loading is tested for evaluation CSVs; evaluation.py is not required.
"""
from __future__ import annotations

import hashlib
import json
import math
from pathlib import Path
import sys
from tests.helpers import project_temp_directory
import unittest

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

from portal_nlp.classifier import Classifier, Policy
from portal_nlp.dataset import Dataset, DatasetError, Example, Intent, load_dataset, load_evaluation
from portal_nlp.privacy import detect_privacy, safe_question
from portal_nlp.rankers import HybridRanker, KeywordRanker

SEED_ROOT = PROJECT_ROOT / "seed"
SOURCE_NAMES = ("intents.csv", "intent_examples.csv", "qa.csv", "documents.csv")


class FakeRanker:
    """Deterministic, observable ranker; never imports an embedding dependency."""

    name = "fake"

    def __init__(self, scores, *, forbid_calls=False):
        self.scores = list(scores)
        self.calls = []
        self.forbid_calls = forbid_calls

    def score(self, query):
        self.calls.append(query)
        if self.forbid_calls:
            raise AssertionError("A blocked input reached the ranker")
        return list(self.scores)


def small_dataset():
    """Return fresh objects so no test depends on another test's mutations."""
    intents = {
        "a": Intent("a", "공통", frozenset(), "QA", "QA-a"),
        "b": Intent("b", "사업 1 화면", frozenset({"사업 1"}), "SCREEN", "/b"),
        "c": Intent("c", "사업 2 문서", frozenset({"사업 2"}), "DOC", "문서 C"),
        "d": Intent("d", "두 사업 공통", frozenset({"사업 1", "사업 2"}), "QA", "QA-d"),
    }
    examples = [Example("a", "공통 첫 예문"), Example("a", "공통 둘째 예문"),
                Example("b", "화면 예문"), Example("c", "문서 예문"),
                Example("d", "두 사업 예문")]
    return Dataset(intents=intents, examples=examples,
                   qa={"QA-a": {"answer": "공통 답"}, "QA-d": {"answer": "사업 답"}},
                   documents={"문서 C": {"title": "문서 C"}}, warnings=[], hashes={})


class DatasetTests(unittest.TestCase):
    def test_seed_counts_and_evaluation_labels(self):
        data = load_dataset(SEED_ROOT)
        rows = load_evaluation(SEED_ROOT / "eval_questions.csv", set(data.intents))
        self.assertEqual(len(data.intents), 16)
        self.assertEqual(len(data.examples), 128)
        self.assertEqual(len(rows), 73)
        for key in data.intents:
            with self.subTest(intent=key):
                self.assertEqual(sum(item.intent_key == key for item in data.examples), 8)
                self.assertEqual(sum(row["expected_intent"] == key for row in rows), 4)
        self.assertEqual(sum(row["expected_intent"] == "답 없음" for row in rows), 6)
        self.assertEqual(sum(row["expected_intent"] == "개인정보 경고" for row in rows), 3)

    def test_all_csv_inputs_accept_utf8_sig_without_changing_korean(self):
        with project_temp_directory() as directory:
            root = Path(directory)
            for name in SOURCE_NAMES + ("eval_questions.csv",):
                content = (SEED_ROOT / name).read_bytes().removeprefix(b"\xef\xbb\xbf")
                (root / name).write_bytes(b"\xef\xbb\xbf" + content)
            data = load_dataset(root)
            rows = load_evaluation(root / "eval_questions.csv", set(data.intents))
            self.assertEqual(len(data.intents), 16)
            self.assertEqual(len(data.examples), 128)
            self.assertEqual(len(rows), 73)
            self.assertEqual(data.intents["annual_leave"].name, "연차 신청")
            self.assertEqual(rows[-1]["expected_intent"], "개인정보 경고")

    def test_evaluation_requires_expected_intent_and_valid_nonempty_values(self):
        cases = {
            "missing_header": "question,intent\n질문,a\n",
            "unknown_label": "question,expected_intent\n질문,unknown\n",
            "empty_question": "question,expected_intent\n,a\n",
            "blank_question": "question,expected_intent\n   ,a\n",
            "empty_label": "question,expected_intent\n질문,\n",
            "extra_column": "question,expected_intent\n질문,a,unexpected\n",
        }
        with project_temp_directory() as directory:
            file = Path(directory) / "eval.csv"
            for label, content in cases.items():
                with self.subTest(case=label):
                    file.write_text(content, encoding="utf-8-sig")
                    with self.assertRaises(DatasetError):
                        load_evaluation(file, {"a"})
            file.write_text("question,expected_intent\n질문,a\n기타,답 없음\n주의,개인정보 경고\n",
                            encoding="utf-8-sig")
            self.assertEqual(len(load_evaluation(file, {"a"})), 3)

    def test_loading_and_prediction_preserve_original_source_bytes_and_hashes(self):
        names = SOURCE_NAMES + ("eval_questions.csv",)
        before = {name: (SEED_ROOT / name).read_bytes() for name in names}
        data = load_dataset(SEED_ROOT)
        load_evaluation(SEED_ROOT / "eval_questions.csv", set(data.intents))
        ranker = KeywordRanker([item.text for item in data.examples])
        Classifier(data, ranker).predict(data.examples[0].text)
        for name, content in before.items():
            with self.subTest(file=name):
                self.assertEqual((SEED_ROOT / name).read_bytes(), content)
                if name in SOURCE_NAMES:
                    self.assertEqual(data.hashes[name], hashlib.sha256(content).hexdigest())

    def test_qa_10b_is_reported_as_unrouted_not_silently_remapped(self):
        data = load_dataset(SEED_ROOT)
        self.assertIn("QA-10b", data.qa)
        self.assertTrue(any("QA-10b" in warning for warning in data.warnings))
        self.assertNotIn("QA-10b", {item.target for item in data.intents.values()
                                    if item.target_type == "QA"})
        self.assertEqual(data.intents["expense"].target, "QA-10")


class RankerTests(unittest.TestCase):
    def test_keyword_exact_matches_are_finite_nonempty_and_near_one(self):
        data = load_dataset(SEED_ROOT)
        ranker = KeywordRanker([item.text for item in data.examples])
        for index, example in enumerate(data.examples):
            with self.subTest(index=index, intent=example.intent_key):
                scores = ranker.score(example.text)
                self.assertEqual(len(scores), len(data.examples))
                self.assertTrue(all(math.isfinite(score) and score >= 0 for score in scores))
                self.assertAlmostEqual(scores[index], 1.0, places=12)
                self.assertAlmostEqual(scores[index], max(scores), places=12)
        result = Classifier(data, ranker).predict(data.examples[0].text)
        self.assertTrue(result["candidates"])
        self.assertEqual(result["candidates"][0]["intent_key"], data.examples[0].intent_key)
        self.assertEqual(result["decision"], "candidates")

    def test_keyword_empty_unknown_queries_and_empty_index_are_safe(self):
        ranker = KeywordRanker(["연차 신청", "비품 요청"])
        for query in ("", " \t\n", "?!", "zzzzzz"):
            with self.subTest(query=query):
                self.assertEqual(ranker.score(query), [0.0, 0.0])
        self.assertEqual(KeywordRanker([]).score("연차"), [])

    def test_hybrid_rrf_matches_manual_scores_and_classifier_aggregation(self):
        left = FakeRanker([0.9, 0.2, 0.5, 0.0, 0.1])
        right = FakeRanker([0.1, 0.3, 0.9, 0.0, 0.2])
        hybrid = HybridRanker(left, right, rank_constant=2)
        expected = [0.75, 0.675, 0.875, 0.0, 0.55]
        scores = hybrid.score("안전한 질문")
        for actual, wanted in zip(scores, expected):
            self.assertAlmostEqual(actual, wanted, places=12)
        self.assertEqual(len(scores), 5)
        result = Classifier(small_dataset(), hybrid).predict("안전한 질문")
        self.assertEqual(result["engine"], "hybrid")
        self.assertEqual([item["intent_key"] for item in result["candidates"]], ["b", "a", "d"])
        for item, wanted in zip(result["candidates"], (0.875, 0.75, 0.55)):
            self.assertAlmostEqual(item["score"], wanted, places=12)
        self.assertEqual(left.calls, ["안전한 질문", "안전한 질문"])
        self.assertEqual(right.calls, left.calls)
        self.assertFalse(result["score_is_probability"])

    def test_hybrid_rejects_mismatched_indexes_and_nonpositive_rank_constant(self):
        hybrid = HybridRanker(FakeRanker([0.5]), FakeRanker([0.5, 0.2]))
        with self.assertRaises(RuntimeError):
            hybrid.score("질문")
        for constant in (0, -1):
            with self.subTest(rank_constant=constant):
                with self.assertRaises(ValueError):
                    HybridRanker(FakeRanker([]), FakeRanker([]), rank_constant=constant)


class PrivacyTests(unittest.TestCase):
    def test_sensitive_patterns_are_detected_and_safe_question_redacts_them(self):
        cases = (("주민번호 900101-1234567", "900101-1234567", "resident_number"),
                 ("연락처 010-1234-5678", "010-1234-5678", "phone_number"),
                 ("연락처 010.1234.5678", "010.1234.5678", "phone_number"),
                 ("계좌번호 110-123-456789", "110-123-456789", "account_number"),
                 ("입금 계좌 110123456789", "110123456789", "account_number"))
        for question, secret, kind in cases:
            with self.subTest(kind=kind, question=question):
                self.assertIn(kind, detect_privacy(question))
                self.assertNotIn(secret, safe_question(question))
                self.assertNotEqual(safe_question(question), question)
        self.assertEqual(detect_privacy("주민번호 파일 보관 규칙"), [])
        self.assertEqual(safe_question("연차 신청 방법"), "연차 신청 방법")

    def test_dates_with_account_context_do_not_trigger_false_positives(self):
        for question in ("계좌 개설일은 2026-11-02입니다", "입금일 2026 11 02 확인",
                         "송금 예정일 2026-1-2", "통장 발급일 2026/11/02",
                         "2026-11-02 마감일 안내"):
            with self.subTest(question=question):
                self.assertEqual(detect_privacy(question), [])
                self.assertEqual(safe_question(question), question)


class ClassifierTests(unittest.TestCase):
    def test_top3_are_unique_intents_using_maximum_example_score_and_stable_ties(self):
        cases = (([0.31, 0.91, 0.8, 0.7, 0.6], [0.91, 0.8, 0.7]),
                 ([0.8, 0.8, 0.8, 0.8, 0.8], [0.8, 0.8, 0.8]))
        for scores, expected in cases:
            with self.subTest(scores=scores):
                data = small_dataset()
                result = Classifier(data, FakeRanker(scores)).predict("질문")
                candidates = result["candidates"]
                self.assertEqual([item["intent_key"] for item in candidates], ["a", "b", "c"])
                self.assertEqual([item["score"] for item in candidates], expected)
                self.assertEqual(len({item["intent_key"] for item in candidates}), 3)
                for item in candidates:
                    self.assertEqual(item["target"], data.intents[item["intent_key"]].target)
                self.assertFalse(result["answer_generated"])

    def test_direct_match_requires_explicit_opt_in_and_sufficient_margin(self):
        for enabled in (False, True):
            with self.subTest(enabled=enabled):
                policy = Policy(enable_direct_match=True) if enabled else Policy()
                result = Classifier(small_dataset(), FakeRanker([0.2, 0.9, 0.1, 0, 0]),
                                    policy).predict("질문")
                self.assertEqual(result["decision"], "intent_match" if enabled else "candidates")
                self.assertTrue(result["direct_match_eligible"])
                self.assertFalse(result["score_is_probability"])
                self.assertFalse(result["answer_generated"])
        result = Classifier(small_dataset(), FakeRanker([0.2, 0.9, 0.89, 0, 0]),
                            Policy(enable_direct_match=True)).predict("질문")
        self.assertEqual(result["decision"], "candidates")
        self.assertFalse(result["direct_match_eligible"])

    def test_decision_thresholds_include_boundary_values(self):
        cases = ((0.199, "no_answer", False), (0.2, "candidates", False),
                 (0.599, "candidates", False), (0.6, "intent_match", True))
        for score, decision, eligible in cases:
            with self.subTest(score=score):
                result = Classifier(small_dataset(), FakeRanker([score, 0, 0, 0, 0]),
                                    Policy(enable_direct_match=True)).predict("질문")
                self.assertEqual(result["decision"], decision)
                self.assertEqual(result["direct_match_eligible"], eligible)

    def test_empty_nontext_and_overlong_inputs_stop_before_ranking(self):
        for question in ("", " \t\n", None, 42, [], "가" * 2001):
            with self.subTest(input_type=type(question).__name__, length=len(question) if isinstance(question, str) else None):
                ranker = FakeRanker([0] * 5, forbid_calls=True)
                with self.assertRaises(ValueError):
                    Classifier(small_dataset(), ranker).predict(question)
                self.assertEqual(ranker.calls, [])
        ranker = FakeRanker([0] * 5)
        result = Classifier(small_dataset(), ranker).predict("가" * 2000)
        self.assertEqual(result["decision"], "no_answer")
        self.assertEqual(len(ranker.calls), 1)

    def test_privacy_blocks_before_ranker_and_result_contains_no_original_text(self):
        cases = (("제 주민번호 900101-1234567로 신청", "900101-1234567", "resident_number"),
                 ("연락처 010-1234-5678 등록", "010-1234-5678", "phone_number"),
                 ("계좌 110-123-456789로 입금", "110-123-456789", "account_number"))
        for question, secret, kind in cases:
            with self.subTest(kind=kind):
                ranker = FakeRanker([0] * 5, forbid_calls=True)
                result = Classifier(small_dataset(), ranker).predict(question)
                self.assertEqual(ranker.calls, [])
                self.assertEqual(result["decision"], "privacy_warning")
                self.assertEqual(result["candidates"], [])
                self.assertIn(kind, result["privacy_types"])
                serialized = json.dumps(result, ensure_ascii=False)
                self.assertNotIn(question, serialized)
                self.assertNotIn(secret, serialized)
                self.assertNotIn("question", result)

    def test_business_scope_includes_shared_and_only_authorized_businesses(self):
        cases = ((None, {"a", "b", "c", "d"}), ("사업 1", {"a", "b", "d"}),
                 ("사업 2", {"a", "c", "d"}), ("알 수 없는 사업", {"a"}))
        for business, expected in cases:
            with self.subTest(business=business):
                data = small_dataset()
                self.assertEqual(data.allowed_keys(business), expected)
                result = Classifier(data, FakeRanker([0.6, 0.9, 0.95, 0.99, 0.8]),
                                    Policy(top_k=10)).predict("질문", business=business)
                self.assertEqual({item["intent_key"] for item in result["candidates"]}, expected)

    def test_allowed_intent_keys_intersects_business_scope_and_can_deny_all(self):
        for allowed, expected in (({"a", "c", "d", "unknown"}, {"a", "d"}),
                                  (set(), set()), ({"unknown"}, set())):
            with self.subTest(allowed=allowed):
                result = Classifier(small_dataset(), FakeRanker([0.6, 0.9, 0.95, 0.99, 0.8]),
                                    Policy(top_k=10)).predict("질문", business="사업 1",
                                                             allowed_intent_keys=allowed)
                self.assertEqual({item["intent_key"] for item in result["candidates"]}, expected)
                if not expected:
                    self.assertEqual(result["decision"], "no_answer")

    def test_nonfinite_ranker_scores_are_rejected(self):
        for invalid in (float("nan"), float("inf"), float("-inf")):
            with self.subTest(score=repr(invalid)):
                scores = [0.9, invalid, 0.8, 0.7, 0.6]
                with self.assertRaises(RuntimeError):
                    Classifier(small_dataset(), FakeRanker(scores)).predict("질문")

    def test_ranker_output_length_must_match_example_index(self):
        for scores in ([], [0.5] * 4, [0.5] * 6):
            with self.subTest(length=len(scores)):
                with self.assertRaises(RuntimeError):
                    Classifier(small_dataset(), FakeRanker(scores)).predict("질문")

    def test_zero_and_negative_scores_do_not_create_candidates(self):
        result = Classifier(small_dataset(), FakeRanker([0, -0.2, 0, -0.5, 0])).predict("질문")
        self.assertEqual(result["decision"], "no_answer")
        self.assertEqual(result["candidates"], [])
        self.assertEqual(result["score"], 0.0)
        self.assertFalse(result["direct_match_eligible"])


class PolicyTests(unittest.TestCase):
    def test_invalid_threshold_order_range_margin_and_top_k_are_rejected(self):
        invalid = ({"no_answer_threshold": -0.1}, {"answer_threshold": 1.1},
                   {"no_answer_threshold": 0.7, "answer_threshold": 0.6},
                   {"answer_threshold": float("nan")},
                   {"no_answer_threshold": float("nan")},
                   {"minimum_margin": -0.1}, {"minimum_margin": 1.1},
                   {"minimum_margin": float("nan")}, {"top_k": 0}, {"top_k": -1})
        for kwargs in invalid:
            with self.subTest(kwargs=kwargs):
                with self.assertRaises(ValueError):
                    Policy(**kwargs)
        self.assertFalse(Policy().enable_direct_match)
        self.assertEqual(Policy().top_k, 3)
        self.assertEqual(Policy(answer_threshold=1.0, no_answer_threshold=0.0,
                                minimum_margin=0.0, top_k=1).top_k, 1)


if __name__ == "__main__":
    unittest.main()
