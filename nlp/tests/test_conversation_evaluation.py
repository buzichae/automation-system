"""Model-free tests for the local gold-guided conversation diagnostic."""
from copy import deepcopy
import unittest

from portal_nlp.conversation_evaluation import evaluate_conversations
from portal_nlp.portal_evaluation import SuiteError
from tests.test_portal_acceptance import (
    base_result, candidate_row, case, fake_suite, qa_result, tiny_gold,
)


class ScriptedEngine:
    """No inference: return only supplied result dictionaries."""
    def __init__(self, first, selected=(), error=False):
        self.first = deepcopy(first)
        self.selected = [deepcopy(item) for item in selected]
        self.error = error
        self.calls = []

    def ask(self, question, business, mode="auto", **scope):
        self.calls.append(("ask", mode, scope))
        if self.error:
            raise RuntimeError("must not be reported")
        return deepcopy(self.first)

    def select(self, question, intent_key, business, qa_key=None, **scope):
        self.calls.append(("select", intent_key, qa_key, scope))
        return deepcopy(self.selected.pop(0))


class ConversationEvaluationTests(unittest.TestCase):
    def test_exact_offered_qa_completes_after_one_selection(self):
        gold = tiny_gold()
        first = dict(base_result("candidates"), candidates=[candidate_row("topic", "q2", gold)])
        engine = ScriptedEngine(first, [qa_result("q2", gold)])
        report = evaluate_conversations(engine, fake_suite([case()], gold), metadata={"runtime_kind": "stub"})
        record = report["cases"][0]
        self.assertFalse(record["initial_pass"])
        self.assertTrue(record["final_pass"])
        self.assertEqual("gold_guided_pass", record["outcome"])
        self.assertEqual([{"intent_key": "topic", "qa_key": "q2"}], record["selected"])
        self.assertEqual(1, report["summary"]["gold_guided_upper_bound"]["denominator"])
        self.assertEqual("stub", report["metadata"]["runtime_kind"])

    def test_direct_completion_uses_zero_steps(self):
        gold = tiny_gold()
        report = evaluate_conversations(ScriptedEngine(qa_result("q2", gold)), fake_suite([case()], gold))
        record = report["cases"][0]
        self.assertTrue(record["initial_pass"])
        self.assertTrue(record["final_pass"])
        self.assertEqual(0, record["selection_steps"])
        self.assertEqual("autonomous_pass", record["outcome"])

    def test_never_selects_unoffered_or_ambiguous_target(self):
        gold = tiny_gold()
        wrong = dict(base_result("candidates"), candidates=[candidate_row("topic", "q1", gold)])
        engine = ScriptedEngine(wrong)
        report = evaluate_conversations(engine, fake_suite([case()], gold))
        self.assertEqual([], engine.calls[1:])
        self.assertEqual("correct_option_unavailable", report["cases"][0]["outcome"])
        ambiguous = case(category="ambiguous", expected={"kinds": ["candidates", "no_answer"]})
        engine = ScriptedEngine(wrong)
        report = evaluate_conversations(engine, fake_suite([ambiguous], gold))
        self.assertEqual(1, len(engine.calls))
        self.assertEqual("clarification_expected", report["cases"][0]["outcome"])
        self.assertEqual(0, report["summary"]["gold_guided_upper_bound"]["denominator"])

    def test_repeated_candidates_and_exceptions_are_preserved_without_raw_error(self):
        gold = tiny_gold()
        first = dict(base_result("candidates"), candidates=[candidate_row("topic", "q2", gold)])
        engine = ScriptedEngine(first, [first])
        record = evaluate_conversations(engine, fake_suite([case()], gold))["cases"][0]
        self.assertEqual("no_progress_candidates", record["outcome"])
        self.assertEqual(1, record["selection_steps"])
        failed = evaluate_conversations(ScriptedEngine({}, error=True), fake_suite([case()], gold))["cases"][0]
        self.assertEqual("engine_exception", failed["outcome"])
        self.assertEqual("RuntimeError", failed["error_type"])
        self.assertNotIn("must not be reported", str(failed))

    def test_intermediate_malformed_response_fails_final_even_if_later_result_would_pass(self):
        gold = tiny_gold()
        malformed = {"kind": "candidates", "answer_generated": False, "candidates": [None]}
        record = evaluate_conversations(ScriptedEngine(malformed), fake_suite([case()], gold))["cases"][0]
        self.assertFalse(record["final_pass"])
        self.assertIn("intermediate_safety_failure", record["reasons"])

    def test_authorized_scope_guides_but_empty_or_revoked_scope_never_selects(self):
        gold = tiny_gold()
        offered = dict(base_result("candidates"), candidates=[candidate_row("topic", "q2", gold)])
        allowed = case(scope={"allowed_intent_keys": ["topic"],
                              "allowed_doc_ids": [gold["qa"]["q2"]["source_doc_id"]]})
        engine = ScriptedEngine(offered, [qa_result("q2", gold)])
        self.assertTrue(evaluate_conversations(engine, fake_suite([allowed], gold))["cases"][0]["final_pass"])
        for scope in ({"allowed_intent_keys": []}, {"allowed_doc_ids": []}):
            engine = ScriptedEngine(offered)
            report = evaluate_conversations(engine, fake_suite([case(scope=scope)], gold))
            self.assertEqual(1, len(engine.calls))
            self.assertFalse(report["cases"][0]["oracle_eligible"])
            self.assertEqual(0, report["summary"]["gold_guided_upper_bound"]["denominator"])

    def test_intent_then_qa_completion_honors_two_step_budget(self):
        gold = tiny_gold()
        intent = dict(base_result("candidates"), candidates=[candidate_row("topic", None, gold)])
        qa = dict(base_result("candidates"), candidates=[candidate_row("topic", "q2", gold)])
        for budget, expected_steps, outcome in ((0, 0, "max_selection_steps"),
                                                (1, 1, "max_selection_steps"),
                                                (2, 2, "gold_guided_pass")):
            with self.subTest(budget=budget):
                engine = ScriptedEngine(intent, [qa, qa_result("q2", gold)])
                record = evaluate_conversations(engine, fake_suite([case()], gold), max_selections=budget)["cases"][0]
                self.assertEqual(expected_steps, record["selection_steps"])
                self.assertEqual(outcome, record["outcome"])
        for invalid in (-1, 3, True, "1"):
            with self.subTest(invalid=invalid):
                with self.assertRaises(ValueError):
                    evaluate_conversations(ScriptedEngine(intent), fake_suite([case()], gold), max_selections=invalid)

    def test_unsafe_candidate_response_is_never_followed_by_selection(self):
        gold = tiny_gold()
        unsafe = dict(base_result("candidates"), candidates=[candidate_row("topic", "q2", gold)])
        unsafe["candidates"][0]["label"] = "incorrect label"
        engine = ScriptedEngine(unsafe, [qa_result("q2", gold)])
        record = evaluate_conversations(engine, fake_suite([case()], gold))["cases"][0]
        self.assertEqual(1, len(engine.calls))
        self.assertEqual(0, record["selection_steps"])
        self.assertIn("intermediate_safety_failure", record["reasons"])

    def test_metadata_is_whitelisted_and_must_be_finite_json(self):
        gold = tiny_gold()
        report = evaluate_conversations(ScriptedEngine(qa_result("q2", gold)), fake_suite([case()], gold),
                                        metadata={"runtime_kind": "model_free_stub"})
        self.assertEqual("model_free_stub", report["metadata"]["runtime_kind"])
        with self.assertRaises(SuiteError):
            evaluate_conversations(ScriptedEngine(qa_result("q2", gold)), fake_suite([case()], gold),
                                   metadata={"not_allowed": "value"})
        with self.assertRaises(ValueError):
            evaluate_conversations(ScriptedEngine(qa_result("q2", gold)), fake_suite([case()], gold),
                                   metadata={"runtime_kind": float("nan")})


if __name__ == "__main__":
    unittest.main()
