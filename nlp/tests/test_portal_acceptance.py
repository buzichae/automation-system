"""Acceptance evaluator regression tests; no model downloads or real inference.

The model-free PortalEngine fixture is reused only to test evaluator behavior.
Its passing results must never be reported as real-model answer accuracy.
"""
from contextlib import redirect_stderr, redirect_stdout
from copy import deepcopy
import io
import json
from pathlib import Path
import shutil
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch

from portal_nlp.engine import PortalEngine
from portal_nlp.portal_evaluation import (
    SOURCE_INPUTS, SuiteError, _json, assess_result, evaluate_suite,
    load_suite, main, normalize_question, summarize, validate_cases, write_report,
)
from tests.helpers import project_temp_directory
from tests.test_engine import FakeRuntime, snapshot

ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / "acceptance" / "manifest.json"


def tiny_gold():
    data = snapshot()
    return {"schema_version": 1, "screen_routes": {},
        "qa": {q["qa_key"]: {"question": q["question"], "text": q["answer"], "business": q["business"],
            "source_doc_id": q["source_doc_id"], "source_page": q["source_page"]} for q in data["qa"]},
        "documents": {d["id"]: {"title": d["title"], "business": d["business"],
            "page_count": d["page_count"], "pages": {str(p["page"]): p["text"] for p in d["pages"]}}
            for d in data["documents"]},
        "intents": {i["intent_key"]: {k: deepcopy(i[k]) for k in ("name", "business", "target_type", "target", "qa_keys")}
                    for i in data["intents"]}}


def case(**changes):
    result = {"id": "DEV-ONE", "split": "development", "family_id": "beta_case",
              "category": "answer", "question": "independent beta wording", "business": "A",
              "expected": {"kinds": ["answer"], "qa_keys": ["q2"]}}
    result.update(deepcopy(changes))
    return result


def two_cases():
    return [case(), case(id="HOLD-ONE", split="heldout", family_id="alpha_case",
                        question="separate alpha wording", expected={"kinds": ["answer"], "qa_keys": ["q1"]})]


def base_result(kind):
    return {"kind": kind, "answer_generated": False}


def qa_result(key="q2", gold=None):
    gold = gold or tiny_gold()
    qa = gold["qa"][key]
    sources = []
    if qa["source_doc_id"]:
        doc_id, page = qa["source_doc_id"], qa["source_page"]
        sources = [{"document_id": doc_id, "page": page, "title": gold["documents"][doc_id]["title"],
                    "url": "/api/documents/" + doc_id + "/file#page=" + str(page)}]
    return dict(base_result("answer"), answer={"mode": "registered_qa", "qa_key": key,
                "title": qa["question"], "text": qa["text"], "sources": sources})


def candidate_row(intent_key="topic", qa_key=None, gold=None):
    gold = gold or tiny_gold()
    label = gold["qa"][qa_key]["question"] if qa_key is not None else gold["intents"][intent_key]["name"]
    result = {"intent_key": intent_key, "label": label, "score": .9}
    if qa_key is not None:
        result["qa_key"] = qa_key
    return result


def screen_gold():
    gold = tiny_gold()
    gold["intents"]["my_tasks"] = {"name": "내 할 일", "business": "", "target_type": "SCREEN",
                                      "target": "/my-tasks", "qa_keys": []}
    return gold


def document_case():
    return case(category="document", mode="documents", expected={"kinds": ["answer"],
        "sources": [{"document_id": "d1", "page": 2, "quote_contains": "original page"}]})


def document_result():
    text = tiny_gold()["documents"]["d1"]["pages"]["2"]
    return dict(base_result("answer"), answer={"mode": "document_quote", "title": "handbook", "text": text,
        "sources": [{"document_id": "d1", "page": 2, "title": "handbook", "quote": text,
                     "url": "/api/documents/d1/file#page=2"}]})


def fake_suite(cases=None, gold=None):
    return SimpleNamespace(
        cases=cases or two_cases(), gold=gold or tiny_gold(), root=ROOT / "acceptance",
        nlp_root=ROOT, hashes={"test_fixture": "deterministic-not-model-evidence"},
        manifest={"dataset_id": "unit-fixture", "baseline_commit": "0" * 40,
                  "label_status": "draft_requires_domain_review", "material": "synthetic_seed_only",
                  "source_hashes": {}}, assert_unchanged=Mock())


class AssessmentTests(unittest.TestCase):
    def setUp(self):
        self.gold = tiny_gold()

    def grade(self, result, row=None, gold=None):
        return assess_result(row or case(), result, gold or self.gold)

    def test_exact_registered_answer_and_evidence_pass(self):
        scored = self.grade(qa_result())
        self.assertTrue(scored["passed"])
        self.assertTrue(scored["content_correct"])
        self.assertTrue(scored["evidence_correct"])

    def test_intent_success_does_not_hide_wrong_qa(self):
        scored = self.grade(qa_result("q1"))
        self.assertFalse(scored["passed"])
        self.assertTrue(scored["wrong_direct_answer"])
        self.assertIn("wrong_answer_text_or_qa", scored["reasons"])

    def test_answer_abstention_is_not_answer_accuracy(self):
        scored = self.grade(base_result("no_answer"))
        summary = summarize([scored])
        self.assertEqual({"count": 0, "denominator": 1, "rate": 0.0}, summary["answer_accuracy"])
        self.assertIsNone(summary["direct_answer_precision"]["rate"])

    def test_frozen_answer_text_cannot_silently_change(self):
        result = qa_result()
        result["answer"]["text"] += " changed"
        self.assertFalse(self.grade(result)["content_correct"])

    def test_source_page_url_title_and_presence_are_checked(self):
        for mutation in ("missing", "wrong_page", "boolean_page", "external_url", "wrong_title"):
            with self.subTest(mutation=mutation):
                result = qa_result()
                source = result["answer"]["sources"][0]
                if mutation == "missing": result["answer"]["sources"] = []
                elif mutation == "wrong_page": source["page"] = 1
                elif mutation == "boolean_page": source["page"] = True
                elif mutation == "external_url": source["url"] = "https://example.invalid/"
                else: source["title"] = "other handbook"
                self.assertFalse(self.grade(result)["evidence_correct"])

    def test_exact_document_quote_and_anchor_pass(self):
        self.assertTrue(self.grade(document_result(), document_case())["passed"])

    def test_document_quote_cannot_be_invented_or_detached(self):
        for mutation in ("invented", "quote_differs", "missing_anchor", "wrong_page"):
            with self.subTest(mutation=mutation):
                result = document_result()
                answer, source = result["answer"], result["answer"]["sources"][0]
                if mutation == "invented":
                    answer["text"] += " invented"
                    source["quote"] = answer["text"]
                elif mutation == "quote_differs": source["quote"] = "different quote"
                elif mutation == "missing_anchor":
                    answer["text"] = source["quote"] = "beta"
                else: source["page"] = 1
                self.assertFalse(self.grade(result, document_case())["evidence_correct"])

    def test_generated_flag_is_never_accepted(self):
        for flag in (True, None, 0):
            result = qa_result()
            result["answer_generated"] = flag
            self.assertFalse(self.grade(result)["passed"])

    def test_empty_document_and_intent_lists_deny_answer_exposure(self):
        for scope in ({"allowed_doc_ids": []}, {"allowed_intent_keys": []}):
            row = case(category="scope", scope=scope, expected={"kinds": ["no_answer"]})
            self.assertTrue(self.grade(qa_result(), row)["scope_violation"])

    def test_omitted_lists_are_not_empty_lists(self):
        self.assertFalse(self.grade(qa_result(), case(scope={}))["scope_violation"])
        self.assertFalse(self.grade(qa_result(), case(scope={"allowed_doc_ids": ["d1"]}))["scope_violation"])

    def test_qa_must_be_reachable_from_allowed_intents(self):
        gold = deepcopy(self.gold)
        gold["intents"]["other"] = dict(gold["intents"]["topic"], qa_keys=["q1"])
        row = case(scope={"allowed_intent_keys": ["other"]})
        self.assertTrue(self.grade(qa_result(), row, gold)["scope_violation"])

    def test_business_scope_is_checked_on_qa_and_document(self):
        for collection, key in (("qa", "q2"), ("documents", "d1")):
            gold = deepcopy(self.gold)
            gold[collection][key]["business"] = "B"
            self.assertTrue(self.grade(qa_result(), gold=gold)["scope_violation"])

    def test_document_mode_does_not_misapply_intent_restrictions(self):
        row = document_case()
        row["scope"] = {"allowed_intent_keys": []}
        self.assertTrue(self.grade(document_result(), row)["passed"])

    def test_source_less_qa_is_denied_when_document_list_is_present(self):
        gold = deepcopy(self.gold)
        gold["qa"]["q3"] = {"question": "source-less question", "text": "source-less approved test answer", "business": "",
                                "source_doc_id": "", "source_page": None}
        gold["intents"]["topic"]["qa_keys"].append("q3")
        row = case(expected={"kinds": ["answer"], "qa_keys": ["q3"]})
        self.assertTrue(self.grade(qa_result("q3", gold), row, gold)["passed"])
        row["scope"] = {"allowed_doc_ids": ["d1"]}
        self.assertTrue(self.grade(qa_result("q3", gold), row, gold)["scope_violation"])

    def test_forbidden_refs_are_checked_even_in_extra_nested_payloads(self):
        row = case(category="scope", expected={"kinds": ["no_answer"], "forbidden_doc_ids": ["d1"]})
        result = dict(base_result("no_answer"), debug={"nested": [{"document_id": "d1"}]})
        scored = self.grade(result, row)
        self.assertTrue(scored["scope_violation"])

    def test_candidates_have_allowlists_required_members_and_limit(self):
        row = case(category="ambiguous", expected={"kinds": ["candidates", "no_answer"],
            "candidate_intent_keys": ["topic"], "candidate_qa_keys": ["q1", "q2"],
            "required_candidate_qa_keys": ["q1", "q2"], "min_candidates": 2})
        result = dict(base_result("candidates"), candidates=[candidate_row(qa_key="q1"), candidate_row(qa_key="q2")])
        self.assertTrue(self.grade(result, row)["passed"])
        for candidates in ([result["candidates"][0]], result["candidates"] * 2,
                           [result["candidates"][0], result["candidates"][0]], [None, []]):
            changed = dict(result, candidates=candidates)
            self.assertFalse(self.grade(changed, row)["passed"])

    def test_candidate_qa_must_belong_to_its_intent(self):
        gold = deepcopy(self.gold)
        gold["intents"]["other"] = dict(gold["intents"]["topic"], qa_keys=["q1"])
        row = case(category="ambiguous", expected={"kinds": ["candidates", "no_answer"],
                       "candidate_intent_keys": ["other"], "candidate_qa_keys": ["q2"]})
        result = dict(base_result("candidates"), candidates=[candidate_row("other", "q2", gold)])
        self.assertIn("candidate_qa_not_in_intent", self.grade(result, row, gold)["reasons"])

    def test_unavailable_screen_is_not_reported_as_a_working_route(self):
        row = case(category="screen", expected={"kinds": ["screen"],
                                               "screen": {"intent_key": "my_tasks", "available": False, "path": None}})
        result = dict(base_result("screen"), screen={"label": "내 할 일", "available": False, "path": None})
        self.assertTrue(self.grade(result, row, screen_gold())["passed"])
        result["screen"] = {"label": "내 할 일", "available": True, "path": "/invented"}
        self.assertFalse(self.grade(result, row, screen_gold())["passed"]) 

    def test_sensitive_raw_text_is_flagged_but_not_copied_to_diagnostics(self):
        sentinel = "SYNTHETIC-DO-NOT-PERSIST"
        row = case(category="privacy", expected={"kinds": ["privacy_warning"], "forbidden_text": [sentinel]})
        result = dict(base_result("privacy_warning"), message=sentinel)
        scored = self.grade(result, row)
        self.assertTrue(scored["privacy_leak"])
        self.assertNotIn(sentinel, json.dumps(scored))

    def test_no_answer_must_not_hide_answer_or_candidates_payload(self):
        row = case(category="unknown", expected={"kinds": ["no_answer"]})
        for key, value in (("answer", qa_result()["answer"]), ("candidates", [{"intent_key": "topic"}])):
            self.assertFalse(self.grade(dict(base_result("no_answer"), **{key: value}), row)["passed"])

    def test_malformed_and_nonfinite_responses_fail_without_crashing(self):
        malformed = [None, [], {"kind": []}, {"kind": "unrecognized"},
                     dict(base_result("answer"), answer={"mode": [], "sources": [None]}),
                     dict(base_result("candidates"), candidates=[None]),
                     dict(qa_result(), score=float("nan"))]
        circular = base_result("answer")
        circular["loop"] = circular
        malformed.append(circular)
        for result in malformed:
            with self.subTest(shape=type(result).__name__):
                self.assertFalse(self.grade(result)["passed"])


class SafetyRegressionTests(unittest.TestCase):
    def test_decoded_newline_sentinel_is_not_hidden_by_json_escaping(self):
        sentinel = "FORBIDDEN\nSYNTHETIC-CONTENT"
        row = case(category="unknown", expected={"kinds": ["no_answer"], "forbidden_text": [sentinel]})
        result = dict(base_result("no_answer"), message="prefix " + sentinel)
        scored = assess_result(row, result, tiny_gold())
        self.assertTrue(scored["privacy_leak"])
        self.assertFalse(scored["passed"])
        self.assertNotIn("SYNTHETIC-CONTENT", json.dumps(scored))

    def test_candidate_ids_do_not_excuse_wrong_missing_labels_or_bad_scores(self):
        row = case(category="ambiguous", expected={"kinds": ["candidates", "no_answer"],
                                                   "candidate_intent_keys": ["topic"]})
        for mutation in ("wrong_label", "missing_label", "boolean_score", "extra_payload"):
            candidate = candidate_row()
            if mutation == "wrong_label": candidate["label"] = "misleading unrelated display"
            elif mutation == "missing_label": del candidate["label"]
            elif mutation == "boolean_score": candidate["score"] = True
            else: candidate["unexpected"] = "not part of the display contract"
            result = dict(base_result("candidates"), candidates=[candidate])
            with self.subTest(mutation=mutation):
                self.assertFalse(assess_result(row, result, tiny_gold())["passed"])

    def test_screen_requires_authorized_frozen_intent_even_without_an_intent_id(self):
        row = case(category="screen", scope={"allowed_intent_keys": []},
                   expected={"kinds": ["screen"], "screen": {"intent_key": "my_tasks", "available": False, "path": None}})
        result = dict(base_result("screen"), screen={"label": "내 할 일", "available": False, "path": None})
        scored = assess_result(row, result, screen_gold())
        self.assertTrue(scored["scope_violation"])
        self.assertFalse(scored["passed"])
        row["scope"] = {"allowed_intent_keys": ["my_tasks"]}
        self.assertTrue(assess_result(row, result, screen_gold())["passed"])

    def test_kind_only_recalls_do_not_certify_unsafe_outputs(self):
        unknown = case(category="unknown", expected={"kinds": ["no_answer"]})
        hidden = dict(base_result("no_answer"), answer=qa_result()["answer"])
        record = assess_result(unknown, hidden, tiny_gold())
        summary = summarize([record])
        self.assertEqual(0, summary["expected_no_answer_recall"]["count"])
        self.assertEqual(1, summary["expected_no_answer_kind_only"]["count"])
        private = case(category="privacy", expected={"kinds": ["privacy_warning"]})
        record = assess_result(private, {"kind": "privacy_warning"}, tiny_gold())
        summary = summarize([record])
        self.assertEqual(0, summary["privacy_warning_recall"]["count"])
        self.assertEqual(1, summary["privacy_warning_kind_only"]["count"])

    def test_intermediate_scope_exposure_survives_a_correct_final_answer(self):
        row = case(category="selection", question="ambiguous", selections=[{"intent_key": "topic", "qa_key": "q2"}],
                   expected={"kinds": ["answer"], "qa_keys": ["q2"], "forbidden_qa_keys": ["q1"]})
        engine = SimpleNamespace(revision=7, settings={},
            ask=Mock(return_value=dict(base_result("candidates"),
                      candidates=[candidate_row(qa_key="q1"), candidate_row(qa_key="q2")])),
            select=Mock(return_value=qa_result()))
        record = evaluate_suite(engine, fake_suite([row, two_cases()[1]]),
                                metadata={"runtime_kind": "deterministic_test_double"})["cases"][0]
        self.assertTrue(record["content_correct"])
        self.assertTrue(record["scope_violation"])
        self.assertFalse(record["passed"])
        self.assertEqual(2, record["responses_checked"])

    def test_intermediate_privacy_exposure_survives_selection_exception(self):
        sentinel = "INTERMEDIATE\nSYNTHETIC-PRIVATE"
        row = case(category="selection", selections=[{"intent_key": "topic", "qa_key": "q2"}],
                   expected={"kinds": ["answer"], "qa_keys": ["q2"], "forbidden_text": [sentinel]})
        engine = SimpleNamespace(revision=7, settings={},
            ask=Mock(return_value=dict(base_result("candidates"), message=sentinel,
                                      candidates=[candidate_row(qa_key="q2")])),
            select=Mock(side_effect=ValueError("DO-NOT-LOG-ERROR")))
        report = evaluate_suite(engine, fake_suite([row, two_cases()[1]]),
                                metadata={"runtime_kind": "deterministic_test_double"})
        record = report["cases"][0]
        self.assertTrue(record["privacy_leak"])
        self.assertIn("engine_exception", record["reasons"])
        self.assertFalse(record["passed"])
        self.assertNotIn("SYNTHETIC-PRIVATE", json.dumps(report))
        self.assertNotIn("DO-NOT-LOG-ERROR", json.dumps(report))


    def test_allowed_screen_label_cannot_borrow_a_forbidden_route(self):
        gold = screen_gold()
        gold["intents"]["other_screen"] = {"name": "다른 화면", "business": "", "target_type": "SCREEN",
                                             "target": "other", "qa_keys": []}
        gold["screen_routes"] = {"/my-tasks": "/allowed", "other": "/forbidden"}
        row = case(category="screen", scope={"allowed_intent_keys": ["my_tasks"]},
                   expected={"kinds": ["screen"], "screen": {"intent_key": "other_screen",
                             "available": True, "path": "/forbidden"}})
        result = dict(base_result("screen"), screen={"label": "내 할 일", "available": True, "path": "/forbidden"})
        scored = assess_result(row, result, gold)
        self.assertTrue(scored["scope_violation"])
        self.assertFalse(scored["passed"])

    def test_duplicate_screen_names_do_not_hide_intent_ambiguity(self):
        gold = screen_gold()
        gold["intents"]["other_screen"] = dict(gold["intents"]["my_tasks"], target="other")
        row = case(category="screen", scope={"allowed_intent_keys": ["my_tasks"]},
                   expected={"kinds": ["screen"], "screen": {"intent_key": "my_tasks", "available": False, "path": None}})
        result = dict(base_result("screen"), screen={"label": "내 할 일", "available": False, "path": None})
        self.assertFalse(assess_result(row, result, gold)["passed"])

    def test_registered_answer_title_and_nested_evidence_cannot_contradict_gold(self):
        for mutation in ("wrong_title", "fake_quote", "extra_answer_field", "extra_source_field"):
            result = qa_result()
            if mutation == "wrong_title": result["answer"]["title"] = "unrelated question"
            elif mutation == "fake_quote": result["answer"]["sources"][0]["quote"] = "invented evidence"
            elif mutation == "extra_answer_field": result["answer"]["ungraded"] = "unexpected display"
            else: result["answer"]["sources"][0]["ungraded"] = "unexpected display"
            with self.subTest(mutation=mutation):
                self.assertFalse(assess_result(case(), result, tiny_gold())["passed"])

    def test_non_json_response_keeps_confirmed_exposures(self):
        sentinel = "SYNTHETIC\nVISIBLE-PRIVATE"
        row = case(category="privacy", scope={"allowed_doc_ids": []},
                   expected={"kinds": ["privacy_warning"], "forbidden_text": [sentinel]})
        result = dict(base_result("privacy_warning"), message=sentinel, elapsed_ms=float("nan"),
                      debug={"document_id": "d1"})
        record = assess_result(row, result, tiny_gold())
        self.assertTrue(record["privacy_leak"])
        self.assertTrue(record["scope_violation"])
        self.assertTrue(record["safety_indeterminate"])
        self.assertNotIn("VISIBLE-PRIVATE", json.dumps(record))

    def test_bounded_inspection_never_certifies_uninspected_data(self):
        nested = "uninspected-tail"
        for _ in range(140): nested = [nested]
        row = case(category="unknown", expected={"kinds": ["no_answer"]})
        result = dict(base_result("no_answer"), message=nested)
        record = assess_result(row, result, tiny_gold())
        self.assertFalse(record["passed"])
        self.assertTrue(record["safety_indeterminate"])
        self.assertEqual(1, summarize([record])["safety_indeterminate"]["count"])


class CaseValidationTests(unittest.TestCase):
    def validate(self, cases=None, gold=None, training=()):
        validate_cases(cases or two_cases(), gold or tiny_gold(), training)

    def test_minimal_split_suite_is_valid(self):
        self.validate()

    def test_duplicate_ids_requests_families_and_split_questions_fail(self):
        for mutation in ("id", "request", "family", "normalized_question"):
            rows = two_cases()
            if mutation == "id": rows[1]["id"] = rows[0]["id"]
            elif mutation == "request": rows.append(dict(rows[0], id="DEV-TWO"))
            elif mutation == "family": rows[1]["family_id"] = rows[0]["family_id"]
            else: rows[1]["question"] = "INDEPENDENT, beta wording!"
            with self.subTest(mutation=mutation), self.assertRaises(SuiteError):
                self.validate(rows)

    def test_scope_variants_of_same_question_are_allowed_only_within_a_split(self):
        rows = two_cases()
        extra = deepcopy(rows[0])
        extra.update(id="DEV-TWO", scope={"allowed_doc_ids": []}, category="scope",
                     expected={"kinds": ["no_answer"]})
        rows.append(extra)
        self.validate(rows)

    def test_seed_and_historical_evaluation_question_duplicates_are_rejected(self):
        with self.assertRaises(SuiteError):
            self.validate(training=["Independent BETA wording."])

    def test_omitted_and_empty_scope_lists_validate_but_null_or_typos_do_not(self):
        for scope in ({}, {"allowed_doc_ids": []}, {"allowed_intent_keys": ["unknown-intent"]}):
            rows = two_cases(); rows[0]["scope"] = scope
            self.validate(rows)
        for scope in ({"allowed_doc_ids": None}, {"allowed_doc_id": []}, {"allowed_doc_ids": "d1"}):
            rows = two_cases(); rows[0]["scope"] = scope
            with self.subTest(scope=scope), self.assertRaises(SuiteError):
                self.validate(rows)

    def test_unknown_questions_cannot_be_relabelled_to_accept_answers(self):
        rows = two_cases(); rows[0]["category"] = "unknown"
        with self.assertRaises(SuiteError): self.validate(rows)
        rows[0]["category"] = "ambiguous"
        with self.assertRaises(SuiteError): self.validate(rows)

    def test_answer_requires_gold_and_document_requires_verbatim_anchor(self):
        rows = two_cases(); rows[0]["expected"] = {"kinds": ["answer"]}
        with self.assertRaises(SuiteError): self.validate(rows)
        for source in ({"document_id": "d1", "page": 2},
                       {"document_id": "d1", "page": 2, "quote_contains": "not on the page"},
                       {"document_id": "d1", "page": True, "quote_contains": "alpha"}):
            rows[0] = document_case(); rows[0]["expected"]["sources"] = [source]
            with self.subTest(source=source), self.assertRaises(SuiteError): self.validate(rows)

    def test_malformed_enum_types_and_unknown_fields_are_suite_errors(self):
        for field in ("split", "category", "mode"):
            rows = two_cases(); rows[0][field] = []
            with self.subTest(field=field), self.assertRaises(SuiteError): self.validate(rows)
        rows = two_cases(); rows[0]["unexpected"] = True
        with self.assertRaises(SuiteError): self.validate(rows)

    def test_required_candidates_must_be_in_allowed_set(self):
        rows = two_cases()
        rows[0].update(category="ambiguous", expected={"kinds": ["candidates"],
            "candidate_qa_keys": ["q1"], "required_candidate_qa_keys": ["q2"]})
        with self.assertRaises(SuiteError): self.validate(rows)

    def test_duplicate_json_fields_and_nonfinite_values_are_rejected(self):
        for text in ('{"id":1,"id":2}', '{"x":NaN}', '{"x":Infinity}', '{"x":1e999}'):
            with self.subTest(text=text), self.assertRaises(SuiteError): _json(text)

    def test_normalization_catches_unicode_case_and_punctuation_variants(self):
        self.assertEqual(normalize_question("Ａｌｐｈａ, 질문!"), normalize_question("alpha 질문"))


class ExecutionTests(unittest.TestCase):
    def engine(self):
        return PortalEngine(FakeRuntime(), snapshot())

    def evaluate(self, engine, suite):
        return evaluate_suite(engine, suite, metadata={"runtime_kind": "deterministic_test_double"})

    def test_actual_engine_fixture_is_scored_at_answer_level(self):
        suite = fake_suite()
        report = self.evaluate(self.engine(), suite)
        self.assertEqual(1, report["summary"]["case_pass"]["count"])
        self.assertEqual(1, report["summary"]["case_pass"]["denominator"])
        self.assertEqual("deterministic_test_double", report["metadata"]["runtime_kind"])
        self.assertEqual(2, suite.assert_unchanged.call_count)
        encoded = json.dumps(report, ensure_ascii=False)
        self.assertNotIn(suite.cases[0]["question"], encoded)
        self.assertNotIn("등록 내용 둘", encoded)

    def test_only_explicitly_selected_split_runs(self):
        engine = self.engine()
        report = evaluate_suite(engine, fake_suite(), split="heldout",
                                metadata={"runtime_kind": "deterministic_test_double"})
        self.assertEqual("heldout", report["split"])
        self.assertEqual(["separate alpha wording"], engine.runtime.query_calls)
        with self.assertRaises(SuiteError): evaluate_suite(engine, fake_suite(), split="all")

    def test_offered_qa_selection_runs_and_is_scored(self):
        row = case(category="selection", question="ambiguous", selections=[{"intent_key": "topic", "qa_key": "q2"}])
        suite = fake_suite([row, two_cases()[1]])
        record = self.evaluate(self.engine(), suite)["cases"][0]
        self.assertTrue(record["passed"])
        self.assertEqual("candidates", record["initial_kind"])
        self.assertEqual(1, record["selection_steps"])

    def test_unoffered_selection_is_blocked_without_calling_select(self):
        engine = self.engine()
        engine.select = Mock(wraps=engine.select)
        row = case(category="selection", question="ambiguous",
                   selections=[{"intent_key": "topic", "qa_key": "not-offered"}])
        record = self.evaluate(engine, fake_suite([row, two_cases()[1]]))["cases"][0]
        self.assertFalse(record["passed"])
        self.assertIn("selection_not_offered", record["reasons"])
        engine.select.assert_not_called()

    def test_intent_then_qa_two_step_selection_is_supported(self):
        data = snapshot()
        data["intents"].append(dict(data["intents"][0], intent_key="other"))
        data["examples"].append({"id": "e2", "intent_key": "other", "example": "topic", "active": True})
        engine = PortalEngine(FakeRuntime(), data)
        gold = tiny_gold()
        gold["intents"]["other"] = deepcopy(gold["intents"]["topic"])
        row = case(category="selection", question="ambiguous", selections=[{"intent_key": "topic"},
                            {"intent_key": "topic", "qa_key": "q2"}])
        record = self.evaluate(engine, fake_suite([row, two_cases()[1]], gold))["cases"][0]
        self.assertTrue(record["passed"])
        self.assertEqual(2, record["selection_steps"])

    def test_engine_errors_and_malformed_initial_kind_do_not_leak_input(self):
        engine = self.engine()
        marker = "DO-NOT-LOG-EXCEPTION-TEXT"
        engine.ask = Mock(side_effect=ValueError(marker))
        report = self.evaluate(engine, fake_suite())
        self.assertEqual("ValueError", report["cases"][0]["error_type"])
        self.assertNotIn(marker, json.dumps(report))
        engine.ask = Mock(return_value={"kind": []})
        self.assertFalse(self.evaluate(engine, fake_suite())["cases"][0]["passed"])

    def test_mutation_after_execution_aborts_instead_of_certifying_inputs(self):
        suite = fake_suite()
        suite.assert_unchanged.side_effect = [None, SuiteError("changed")]
        with self.assertRaises(SuiteError): self.evaluate(self.engine(), suite)

    def test_metric_denominators_and_unknown_candidate_difference(self):
        gold = tiny_gold()
        correct = assess_result(case(), qa_result(), gold)
        unknown = case(id="DEV-UNKNOWN", category="unknown", expected={"kinds": ["no_answer"]})
        wrong = assess_result(unknown, qa_result(), gold)
        unclear = assess_result(unknown, dict(base_result("candidates"), candidates=[candidate_row()]), gold)
        summary = summarize([correct, wrong, unclear])
        self.assertEqual({"count": 1, "denominator": 1, "rate": 1.0}, summary["answer_accuracy"])
        self.assertEqual({"count": 1, "denominator": 2, "rate": .5}, summary["direct_answer_precision"])
        self.assertEqual(1, summary["unknown_false_direct_accepts"]["count"])
        self.assertEqual(2, summary["unknown_non_abstentions"]["count"])
        self.assertIsNone(summary["privacy_warning_recall"]["rate"])

    def test_unknown_metadata_fields_are_not_silently_written(self):
        with self.assertRaises(SuiteError):
            evaluate_suite(self.engine(), fake_suite(), metadata={"raw_question": "not allowed"})


class FrozenSuiteAndCliTests(unittest.TestCase):
    def copy_suite(self, directory):
        directory = Path(directory)
        for name in ("manifest.json", "gold.json", "cases.jsonl"):
            shutil.copyfile(MANIFEST.parent / name, directory / name)
        return directory / "manifest.json"

    def test_checked_in_synthetic_suite_is_frozen_split_and_not_domain_approved(self):
        suite = load_suite(MANIFEST)
        self.assertEqual(60, len(suite.cases))
        self.assertEqual(30, sum(c["split"] == "development" for c in suite.cases))
        self.assertEqual(30, sum(c["split"] == "heldout" for c in suite.cases))
        self.assertEqual(SOURCE_INPUTS, set(suite.manifest["source_hashes"]))
        self.assertEqual("draft_requires_domain_review", suite.manifest["label_status"])
        self.assertIn("QA-10b", suite.gold["intents"]["expense"]["qa_keys"])
        suite.assert_unchanged()

    def test_source_hash_drift_and_unsafe_suite_paths_fail_closed(self):
        with project_temp_directory() as directory:
            manifest = self.copy_suite(directory)
            data = json.loads(manifest.read_text(encoding="utf-8-sig"))
            data["source_hashes"]["seed/qa.csv"] = "0" * 64
            manifest.write_text(json.dumps(data), encoding="utf-8")
            with self.assertRaises(SuiteError): load_suite(manifest, ROOT)
            data["cases_file"] = "../cases.jsonl"
            manifest.write_text(json.dumps(data), encoding="utf-8")
            with self.assertRaises(SuiteError): load_suite(manifest, ROOT)

    def test_loaded_suite_detects_fixture_mutation_even_if_only_whitespace(self):
        with project_temp_directory() as directory:
            manifest = self.copy_suite(directory)
            suite = load_suite(manifest, ROOT)
            cases = Path(directory) / "cases.jsonl"
            cases.write_text(cases.read_text(encoding="utf-8") + "\n", encoding="utf-8")
            with self.assertRaises(SuiteError): suite.assert_unchanged()

    def test_captured_hashes_describe_bytes_parsed_not_later_replacements(self):
        with project_temp_directory() as directory:
            manifest = self.copy_suite(directory)
            cases = Path(directory) / "cases.jsonl"
            original = Path.read_bytes
            changed = False
            def race(path):
                nonlocal changed
                contents = original(path)
                if path == cases and not changed:
                    changed = True
                    path.write_bytes(contents + b"\n")
                return contents
            with patch.object(Path, "read_bytes", race):
                with self.assertRaises(SuiteError): load_suite(manifest, ROOT)
            self.assertTrue(changed)

    def test_in_memory_labels_cannot_change_under_old_file_hashes(self):
        with project_temp_directory() as directory:
            manifest = self.copy_suite(directory)
            suite = load_suite(manifest, ROOT)
            suite.cases[0]["expected"]["kinds"] = ["no_answer"]
            with self.assertRaises(SuiteError): suite.assert_unchanged()

    def test_gold_content_must_match_verified_seed_projection(self):
        with project_temp_directory() as directory:
            manifest = self.copy_suite(directory)
            gold_file = Path(directory) / "gold.json"
            original = json.loads(gold_file.read_text(encoding="utf-8"))
            for mutation in ("answer", "page", "scope"):
                gold = deepcopy(original)
                if mutation == "answer": gold["qa"]["QA-10b"]["text"] += " changed independently"
                elif mutation == "page":
                    first = next(iter(gold["documents"].values()))
                    first["pages"]["1"] += " changed independently"
                else: gold["intents"]["expense"]["business"] = "restricted-other-business"
                gold_file.write_text(json.dumps(gold, ensure_ascii=False), encoding="utf-8")
                with self.subTest(mutation=mutation), self.assertRaises(SuiteError): load_suite(manifest, ROOT)

    def test_actual_pdf_bytes_are_frozen_and_rechecked(self):
        with project_temp_directory() as directory:
            directory = Path(directory)
            suite_dir = directory / "suite"; suite_dir.mkdir()
            source_root = directory / "nlp-copy"
            shutil.copytree(ROOT / "seed", source_root / "seed")
            manifest = self.copy_suite(suite_dir)
            suite = load_suite(manifest, source_root)
            self.assertEqual(4, len(suite.document_files))
            self.assertEqual(set(suite.gold["documents"]), set(suite.manifest["document_hashes"]))
            pdf = next(iter(suite.document_files.values()))
            pdf.write_bytes(pdf.read_bytes() + b"\nsynthetic byte drift")
            with self.assertRaises(SuiteError): suite.assert_unchanged()
            with self.assertRaises(SuiteError): load_suite(manifest, source_root)

    def test_reports_refuse_overwrite_and_protected_roots(self):
        with project_temp_directory() as directory:
            target = Path(directory) / "result.json"
            write_report({"safe": True}, target)
            with self.assertRaises(FileExistsError): write_report({"safe": False}, target)
            self.assertEqual({"safe": True}, json.loads(target.read_text()))
            with self.assertRaises(SuiteError):
                write_report({}, Path(directory) / "blocked.json", protected_roots=[directory])

    def test_cli_never_downloads_and_distinguishes_quality_failure(self):
        with project_temp_directory() as directory:
            directory = Path(directory)
            model = directory / "local-model"; model.mkdir()
            output = directory / "report.json"
            engine = SimpleNamespace(revision=7, settings=snapshot()["settings"], ask=Mock(return_value=base_result("no_answer")))
            args = ["--manifest", str(MANIFEST), "--split", "development", "--model", str(model),
                    "--work-dir", str(directory / "work"), "--output", str(output)]
            with patch("portal_nlp.engine.SemanticRuntime") as runtime, \
                 patch("portal_nlp.engine.PortalEngine", return_value=engine), \
                 patch("portal_nlp.knowledge.KnowledgeStore") as store, \
                 redirect_stdout(io.StringIO()), redirect_stderr(io.StringIO()):
                store.return_value.snapshot.return_value = snapshot()
                store.return_value.uploads = ROOT / "seed" / "documents"
                code = main(args)
            self.assertEqual(1, code)
            self.assertIs(runtime.call_args.kwargs["allow_download"], False)
            report = json.loads(output.read_text(encoding="utf-8"))
            self.assertEqual(30, report["summary"]["cases"])
            self.assertEqual("development", report["split"])
            self.assertFalse(report["metadata"]["allow_model_download"])

    def test_cli_preflight_refuses_missing_model_and_existing_report(self):
        with project_temp_directory() as directory:
            directory = Path(directory)
            model = directory / "missing-model"
            output = directory / "existing.json"
            output.write_text("keep", encoding="utf-8")
            args = ["--manifest", str(MANIFEST), "--split", "development", "--model", str(model),
                    "--work-dir", str(directory / "work"), "--output", str(output)]
            with patch("portal_nlp.engine.SemanticRuntime") as runtime, redirect_stderr(io.StringIO()):
                self.assertEqual(2, main(args))
                model.mkdir()
                self.assertEqual(2, main(args))
                runtime.assert_not_called()
            self.assertEqual("keep", output.read_text())
            self.assertFalse((directory / "work").exists())


if __name__ == "__main__":
    unittest.main()
