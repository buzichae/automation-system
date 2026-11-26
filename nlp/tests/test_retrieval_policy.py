"""Model-free checks for NLP-only clarification and conservative direct answers."""
from copy import deepcopy
import json
import math
from pathlib import Path
import unittest

from portal_nlp.engine import PortalEngine
from portal_nlp.knowledge import KnowledgeError, KnowledgeStore
from portal_nlp.retrieval_policy import CLARIFICATION_DEFAULTS, RETRIEVAL_POLICY_VERSION
from tests.helpers import project_temp_directory
from tests.test_engine import FakeRuntime, snapshot

ROOT = Path(__file__).resolve().parents[1]


class LowIntentRuntime(FakeRuntime):
    def vector(self, text):
        if text == "topic":
            return [.85, math.sqrt(1. - .85 ** 2), 0.]
        return super().vector(text)


class NearRuntime(FakeRuntime):
    def vector(self, text):
        if text == "near-alpha":
            return [.95, math.sqrt(1. - .95 ** 2), 0.]
        if text == "near-beta":
            return [math.sqrt(1. - .95 ** 2), .95, 0.]
        return super().vector(text)


def recovery_data():
    data = snapshot()
    data["settings"].update(answer_threshold=.96, no_answer_threshold=.90,
        candidate_intent_floor=.80, candidate_document_min_score=.80,
        qa_candidate_min_score=.60, qa_direct_min_score=.96)
    return data


class ClarificationPolicyTests(unittest.TestCase):
    def test_low_confidence_recovery_requires_choice_never_returns_answer(self):
        runtime = LowIntentRuntime()
        engine = PortalEngine(runtime, recovery_data())
        result = engine.ask("alpha", "A")
        self.assertEqual("candidates", result["kind"])
        self.assertEqual(["q1"], [row["qa_key"] for row in result["candidates"]])
        self.assertNotIn("answer", result)
        self.assertNotIn("sources", result)
        self.assertFalse(result["answer_generated"])
        self.assertEqual(["alpha"], runtime.query_calls)
        chosen = engine.select("alpha", "topic", "A", qa_key="q1")
        self.assertEqual("q1", chosen["answer"]["qa_key"])
        self.assertEqual("registered_qa", chosen["answer"]["mode"])

    def test_recovery_is_disabled_for_saved_settings_without_opt_in(self):
        data = recovery_data()
        data["settings"].pop("candidate_intent_floor")
        engine = PortalEngine(LowIntentRuntime(), data)
        self.assertEqual("no_answer", engine.ask("alpha", "A")["kind"])

    def test_recovery_requires_matching_source_page_and_document_evidence(self):
        for mode in ("wrong_page", "no_relevant_page", "no_text"):
            with self.subTest(mode=mode):
                data = recovery_data()
                if mode == "wrong_page":
                    data["qa"][0]["source_page"] = 2
                elif mode == "no_relevant_page":
                    for page in data["documents"][0]["pages"]:
                        page["text"] = "beta unrelated page"
                else:
                    data["documents"][0]["status"] = "no_text"
                self.assertEqual("no_answer", PortalEngine(LowIntentRuntime(), data).ask("alpha", "A")["kind"])

    def test_recovery_never_bypasses_empty_allowlists_or_business_scope(self):
        engine = PortalEngine(LowIntentRuntime(), recovery_data())
        for scope in ({"allowed_doc_ids": set()}, {"allowed_intent_keys": set()}):
            with self.subTest(scope=scope):
                self.assertEqual("no_answer", engine.ask("alpha", "A", **scope)["kind"])
                self.assertEqual("no_answer", engine.select("alpha", "topic", "A", qa_key="q1", **scope)["kind"])
        data = recovery_data()
        data["qa"][0]["business"] = "B"
        result = PortalEngine(LowIntentRuntime(), data).ask("alpha", "A")
        self.assertEqual("no_answer", result["kind"])
        self.assertNotIn(data["qa"][0]["answer"], json.dumps(result, ensure_ascii=False))

    def test_recovery_candidates_are_at_most_three_unique_registered_questions(self):
        data = recovery_data()
        for index in range(3, 7):
            key = "q" + str(index)
            data["qa"].append(dict(data["qa"][0], qa_key=key, question="alpha question " + str(index)))
            data["intents"][0]["qa_keys"].append(key)
        duplicate = dict(data["intents"][0], intent_key="duplicate")
        data["intents"].append(duplicate)
        data["examples"].append(dict(data["examples"][0], id="duplicate-example", intent_key="duplicate"))
        result = PortalEngine(LowIntentRuntime(), data).ask("alpha", "A")
        candidates = result["candidates"]
        self.assertEqual(3, len(candidates))
        self.assertEqual(3, len({row["qa_key"] for row in candidates}))
        self.assertTrue(all(row["qa_key"] in data["intents"][0]["qa_keys"] for row in candidates))

    def test_stricter_qa_direct_gate_offers_choice_but_explicit_selection_works(self):
        data = snapshot()
        data["settings"]["qa_direct_min_score"] = .98
        engine = PortalEngine(NearRuntime(), data)
        result = engine.ask("near-alpha", "A")
        self.assertEqual("candidates", result["kind"])
        self.assertEqual(["q1"], [row["qa_key"] for row in result["candidates"]])
        self.assertEqual("q1", engine.select("near-alpha", "topic", "A", qa_key="q1")["answer"]["qa_key"])

    def test_single_intent_candidate_does_not_silently_become_automatic_answer(self):
        data = snapshot()
        data["examples"][0]["example"] = "beta example"
        data["settings"].update(answer_threshold=.99, no_answer_threshold=.90)
        result = PortalEngine(NearRuntime(), data).ask("near-beta", "A")
        self.assertEqual("candidates", result["kind"])
        self.assertEqual(["q2"], [row["qa_key"] for row in result["candidates"]])

    def test_document_direct_gate_can_abstain_without_changing_verbatim_sources(self):
        data = snapshot()
        data["settings"]["document_direct_min_score"] = .98
        engine = PortalEngine(NearRuntime(), data)
        self.assertEqual("no_answer", engine.ask("near-beta", "A", mode="documents")["kind"])
        result = engine.ask("beta", "A", mode="documents")
        self.assertEqual("beta original page two", result["answer"]["text"])
        self.assertEqual(2, result["answer"]["sources"][0]["page"])

    def test_effective_settings_record_clamps_and_policy_version(self):
        data = snapshot()
        data["settings"].update(qa_candidate_min_score=.99, qa_direct_min_score=.1,
            candidate_intent_floor=.99, candidate_document_min_score=.1, document_direct_min_score=.1)
        engine = PortalEngine(FakeRuntime(), data)
        self.assertEqual(.6, engine.settings["qa_candidate_min_score"])
        self.assertEqual(.6, engine.settings["qa_direct_min_score"])
        self.assertEqual(.2, engine.settings["candidate_intent_floor"])
        self.assertEqual(.7, engine.settings["candidate_document_min_score"])
        self.assertEqual(.7, engine.settings["document_direct_min_score"])
        self.assertEqual(RETRIEVAL_POLICY_VERSION, engine.policy_version)
        self.assertEqual(engine.settings, engine.data["settings"])
        self.assertNotIn("qa_direct_min_score", snapshot()["settings"])

    def test_new_threshold_types_and_ranges_fail_closed(self):
        for key in CLARIFICATION_DEFAULTS:
            for value in (True, False, ".8", None, float("nan"), float("inf"), -.1, 1.1):
                with self.subTest(key=key, value_type=type(value).__name__):
                    data = snapshot()
                    data["settings"][key] = value
                    with self.assertRaises(ValueError):
                        PortalEngine(FakeRuntime(), data)

    def test_fresh_store_defaults_are_validated_without_changing_seed(self):
        with project_temp_directory() as directory:
            store = KnowledgeStore(Path(directory) / "state", ROOT / "seed")
            for key, value in CLARIFICATION_DEFAULTS.items():
                self.assertEqual(value, store.snapshot()["settings"][key])
                for invalid in (True, "0.8", None, -.1, 1.1):
                    with self.subTest(key=key, value_type=type(invalid).__name__):
                        with self.assertRaises(KnowledgeError):
                            store.prepare_change("settings", {key: invalid})
                candidate = store.prepare_change("settings", {key: value})
                self.assertEqual(value, candidate["settings"][key])

    def test_recovery_rejects_tied_document_pages(self):
        data = recovery_data()
        data["settings"]["candidate_page_min_margin"] = .008
        data["documents"][0]["pages"][1]["text"] = "alpha other page"
        self.assertEqual("no_answer", PortalEngine(LowIntentRuntime(), data).ask("alpha", "A")["kind"])

    def test_global_qa_agreement_never_uses_hidden_questions(self):
        class OutlierRuntime(LowIntentRuntime):
            def vector(self, text):
                return [.8, .6, 0.] if text == "alpha question" else super().vector(text)
        for business, expected in (("", "no_answer"), ("B", "candidates")):
            with self.subTest(business=business):
                data = recovery_data()
                data["qa"].append(dict(data["qa"][0], qa_key="q3", question="other registered question",
                                       source_page=2, business=business))
                data["intents"][0]["qa_keys"].append("q3")
                result = PortalEngine(OutlierRuntime(), data).ask("alpha", "A")
                self.assertEqual(expected, result["kind"])
                if expected == "candidates":
                    self.assertEqual(["q1"], [row["qa_key"] for row in result["candidates"]])

    def test_well_separated_candidate_does_not_include_lower_ranked_question(self):
        class SeparatedRuntime(FakeRuntime):
            def vector(self, text):
                value = {"alpha question": .92, "beta question": .84}.get(text)
                return [value, math.sqrt(1 - value * value), 0.] if value is not None else super().vector(text)
        data = snapshot()
        data["settings"]["qa_direct_min_score"] = .99
        result = PortalEngine(SeparatedRuntime(), data).ask("alpha", "A")
        self.assertEqual("candidates", result["kind"])
        self.assertEqual(["q1"], [row["qa_key"] for row in result["candidates"]])

    def test_weak_multitopic_prototypes_without_faq_or_document_support_abstain(self):
        class UnsupportedRuntime(FakeRuntime):
            def vector(self, text):
                return [0., 0., 1.] if text.startswith("handbook\n") else super().vector(text)
        data = snapshot()
        data["settings"].update(qa_min_score=.8, qa_candidate_min_score=.6)
        data["intents"].append(dict(data["intents"][0], intent_key="other"))
        data["examples"].append(dict(data["examples"][0], id="other-example", intent_key="other"))
        self.assertEqual("no_answer", PortalEngine(UnsupportedRuntime(), data).ask("ambiguous", "A")["kind"])

    def test_document_consensus_can_support_clarification_below_direct_qa_threshold(self):
        class NearBetaRuntime(FakeRuntime):
            def vector(self, text):
                return [math.sqrt(1 - .85 ** 2), .85, 0.] if text == "near-beta" else super().vector(text)
        data = snapshot()
        data["settings"].update(qa_min_score=.86, qa_candidate_min_score=.8, candidate_document_min_score=.8)
        data["intents"].append(dict(data["intents"][0], intent_key="other"))
        data["examples"].append(dict(data["examples"][0], id="other-example", intent_key="other"))
        result = PortalEngine(NearBetaRuntime(), data).ask("near-beta", "A")
        self.assertEqual("candidates", result["kind"])
        self.assertEqual(2, len(result["candidates"]))
        self.assertNotIn("answer", result)

    def test_privacy_and_unknown_still_stop_recovery(self):
        runtime = LowIntentRuntime()
        engine = PortalEngine(runtime, recovery_data())
        self.assertEqual("privacy_warning", engine.ask("연락처 010-1234-5678", "A")["kind"])
        self.assertEqual([], runtime.query_calls)
        self.assertEqual("no_answer", engine.ask("unknown", "A")["kind"])


if __name__ == "__main__":
    unittest.main()
