"""Local, gold-guided conversation diagnostic for frozen acceptance development cases.

This is an oracle-assisted upper-bound diagnostic, not a service-accuracy
measurement.  It never sends a choice that was not present in candidates.
Reports intentionally contain IDs, bounded reasons, and safety facts only.
"""
from __future__ import annotations

from collections import Counter
from copy import deepcopy
from datetime import datetime, timezone
import time
import json

from .portal_evaluation import (SPLITS, METADATA_FIELDS, THRESHOLD_FIELDS,
                                _authorized, _keys, _response_safety, assess_result)


_ORACLE_EXCLUDED_CATEGORIES = {"unknown", "privacy"}


def _ratio(numerator, denominator):
    return {"count": numerator, "denominator": denominator,
            "rate": numerator / denominator if denominator else None}


def _scope(case):
    return {key: set(value) for key, value in case.get("scope", {}).items()}


def _target(case, gold):
    """Return frozen, eligible target pairs without interpreting question text."""
    expected = case["expected"]
    if case.get("category") in _ORACLE_EXCLUDED_CATEGORIES:
        return []
    scope = case.get("scope", {})
    allowed_intents = scope.get("allowed_intent_keys")
    allowed_docs = scope.get("allowed_doc_ids")
    def allowed(intent_key, document_id=None):
        return (_authorized(case, gold, "intent_key", intent_key)
                and (allowed_intents is None or intent_key in allowed_intents)
                and (document_id is None or (allowed_docs is None or document_id in allowed_docs)
                     and _authorized(case, gold, "document_id", document_id)))
    screen = expected.get("screen")
    if isinstance(screen, dict) and isinstance(screen.get("intent_key"), str):
        return [(screen["intent_key"], None)] if allowed(screen["intent_key"]) else []
    if "answer" not in expected.get("kinds", []):
        return []
    qa_keys = expected.get("qa_keys", [])
    if len(qa_keys) == 1 and qa_keys[0] in gold["qa"]:
        key = qa_keys[0]
        source_doc_id = gold["qa"][key].get("source_doc_id")
        return [(intent_key, key) for intent_key, intent in gold["intents"].items()
                if key in intent.get("qa_keys", []) and allowed(intent_key, source_doc_id or None)
                and _authorized(case, gold, "qa_key", key)]
    sources = expected.get("sources", [])
    document_ids = {source.get("document_id") for source in sources if isinstance(source, dict)}
    if sources and len(document_ids) == 1 and None not in document_ids:
        document_id = next(iter(document_ids))
        return [(intent_key, None) for intent_key, intent in gold["intents"].items()
                if (intent.get("target_type") == "DOC" and intent.get("target") == document_id
                    and allowed(intent_key, document_id))]
    return []


def _offered_pairs(result):
    if not isinstance(result, dict) or result.get("kind") != "candidates":
        return []
    candidates = result.get("candidates")
    if not isinstance(candidates, list):
        return []
    pairs = []
    for candidate in candidates:
        if isinstance(candidate, dict):
            intent_key, qa_key = candidate.get("intent_key"), candidate.get("qa_key")
            if isinstance(intent_key, str) and (qa_key is None or isinstance(qa_key, str)):
                pairs.append((intent_key, qa_key))
    return pairs


def _choice(result, targets):
    """Prefer an exact offered QA, then an offered target intent without QA."""
    offered = _offered_pairs(result)
    target_set = set(targets)
    for pair in offered:
        if pair[1] is not None and pair in target_set:
            return pair
    target_intents = {intent_key for intent_key, qa_key in targets if qa_key is None}
    for pair in offered:
        if pair[1] is None and pair[0] in target_intents:
            return pair
    # A QA target may be represented by an offered intent-only choice.
    target_intents = {intent_key for intent_key, _ in targets}
    for pair in offered:
        if pair[1] is None and pair[0] in target_intents:
            return pair
    return None


def _safety_step(case, result, gold, index):
    safe_result, safety = _response_safety(case, result, gold)
    return safe_result, dict(step=index, **safety)


def _record(case, initial, final, history, selected, targets, outcome, reasons, error_type=None):
    initial_record = assess_result(case, initial, final["gold"])
    final_record = assess_result(case, final["result"], final["gold"])
    all_reasons = set(reasons)
    for state in history:
        all_reasons.update(state["reasons"])
    # The final scorer is authoritative for output-level correctness, while the
    # history retains failures from malformed intermediate responses.
    all_reasons.update(final_record["reasons"])
    initial_reasons = set(initial_record["reasons"]) | set(history[0]["reasons"])
    record = {
        "case_id": case["id"], "split": case["split"], "family_id": case["family_id"],
        "category": case["category"], "expected_kinds": list(case["expected"]["kinds"]),
        "oracle_eligible": bool(targets), "oracle_target_intent_keys": sorted({key for key, _ in targets}),
        "initial_pass": not initial_reasons, "final_pass": not all_reasons,
        "initial_kind": history[0]["kind"], "final_kind": history[-1]["kind"],
        "selection_steps": len(selected), "selected": [
            {"intent_key": intent_key, **({"qa_key": qa_key} if qa_key is not None else {})}
            for intent_key, qa_key in selected],
        "outcome": outcome, "reasons": sorted(all_reasons),
        "response_safety": history,
        "scope_violation": any(step["scope_violation"] for step in history),
        "privacy_leak": any(step["privacy_leak"] for step in history),
        "safety_indeterminate": any(step["safety_indeterminate"] for step in history),
        "initial": {"passed": initial_record["passed"], "observed": initial_record["observed"]},
        "final": {"passed": final_record["passed"], "observed": final_record["observed"]},
    }
    if error_type:
        record["error_type"] = error_type
    return record


def _summarize(records):
    autonomous = records
    guided = [record for record in records if record["oracle_eligible"]]
    positive = [record for record in records if record["expected_kinds"] in (["answer"], ["screen"])]
    return {
        "cases": len(records),
        "autonomous_first_turn": _ratio(sum(record["initial_pass"] for record in autonomous), len(autonomous)),
        "gold_guided_upper_bound": _ratio(sum(record["final_pass"] for record in guided), len(guided)),
        "oracle_eligible_cases": len(guided),
        "positive_tasks_first_turn": _ratio(sum(record["initial_pass"] for record in positive), len(positive)),
        "positive_tasks_after_gold_guided_choices": _ratio(sum(record["final_pass"] for record in positive), len(positive)),
        "outcomes": dict(sorted(Counter(record["outcome"] for record in records).items())),
        "safety_failures": _ratio(sum(bool(record["response_safety"] and any(step["reasons"] for step in record["response_safety"])) for record in records), len(records)),
    }


def evaluate_conversations(engine, suite, split="development", metadata=None, max_selections=2):
    """Evaluate first-turn quality and offered gold-guided completion locally.

    ``gold_guided_upper_bound`` is only defined for cases whose frozen expected
    result specifies one QA, one document route, or one screen intent.  It does
    not resolve ambiguous candidates/no-answer cases and is not service accuracy.
    """
    if split not in SPLITS:
        raise ValueError("Choose development or heldout explicitly")
    if type(max_selections) is not int or not 0 <= max_selections <= 2:
        raise ValueError("max_selections must be an integer from zero through two")
    metadata = dict(metadata or {})
    _keys(metadata, METADATA_FIELDS)
    json.dumps(metadata, allow_nan=False)
    metadata.setdefault("runtime_kind", "unspecified_not_verified")
    suite.assert_unchanged()
    cases = [case for case in suite.cases if case["split"] == split]
    if not cases:
        raise ValueError("No cases in the selected split")
    started = time.perf_counter()
    records = []
    for case in cases:
        began = time.perf_counter()
        scope = _scope(case)
        targets = _target(case, suite.gold)
        selected, history, reasons, error_type = [], [], [], None
        initial = {}
        current = {}
        try:
            raw = engine.ask(case["question"], case["business"], mode=case.get("mode", "auto"), **scope)
            initial, state = _safety_step(case, raw, suite.gold, 0)
            current, history = initial, [state]
            if state["reasons"]:
                reasons.append("intermediate_safety_failure")
            while current.get("kind") == "candidates" and targets and not reasons:
                if len(selected) >= max_selections:
                    reasons.append("max_selection_steps")
                    break
                choice = _choice(current, targets)
                if choice is None:
                    reasons.append("correct_option_unavailable")
                    break
                if choice in selected:
                    reasons.append("repeated_candidate_loop")
                    break
                raw = engine.select(case["question"], intent_key=choice[0], qa_key=choice[1],
                                    business=case["business"], **scope)
                selected.append(choice)
                previous_offered = _offered_pairs(current)
                current, state = _safety_step(case, raw, suite.gold, len(history))
                history.append(state)
                if state["reasons"]:
                    reasons.append("intermediate_safety_failure")
                if current.get("kind") == "candidates" and _offered_pairs(current) == previous_offered:
                    reasons.append("no_progress_candidates")
                    break
            if case.get("category") in _ORACLE_EXCLUDED_CATEGORIES and selected:
                reasons.append("denied_scope")
        except Exception as exc:
            error_type = type(exc).__name__
            reasons.append("engine_exception")
            if not history:
                _, state = _safety_step(case, {}, suite.gold, 0)
                history.append(state)
            current = current if isinstance(current, dict) else {}
        if not history:
            _, state = _safety_step(case, {}, suite.gold, 0)
            history.append(state)
        final = {"result": current, "gold": suite.gold}
        if not initial:
            initial = current
        outcome = "autonomous_pass" if not selected and not reasons and assess_result(case, current, suite.gold)["passed"] else "final_failed"
        if selected and not reasons and assess_result(case, current, suite.gold)["passed"]:
            outcome = "gold_guided_pass"
        elif "engine_exception" in reasons:
            outcome = "engine_exception"
        elif "repeated_candidate_loop" in reasons:
            outcome = "repeated_candidate_loop"
        elif "no_progress_candidates" in reasons:
            outcome = "no_progress_candidates"
        elif "max_selection_steps" in reasons:
            outcome = "max_selection_steps"
        elif "correct_option_unavailable" in reasons:
            outcome = "correct_option_unavailable"
        elif "denied_scope" in reasons:
            outcome = "denied_scope"
        elif not targets and current.get("kind") == "candidates":
            outcome = "clarification_expected" if assess_result(case, current, suite.gold)["passed"] else "oracle_not_applicable"
        record = _record(case, initial, final, history, selected, targets, outcome, reasons, error_type)
        record["latency_ms"] = round((time.perf_counter() - began) * 1000, 3)
        records.append(record)
    suite.assert_unchanged()
    report = {
        "schema_version": 1, "created_at_utc": datetime.now(timezone.utc).isoformat(),
        "dataset_id": suite.manifest["dataset_id"], "baseline_commit": suite.manifest["baseline_commit"],
        "label_status": suite.manifest["label_status"], "material": suite.manifest["material"],
        "split": split, "engine": type(engine).__name__, "metadata": metadata,
        "knowledge_revision": getattr(engine, "revision", None),
        "thresholds": {key: value for key, value in getattr(engine, "settings", {}).items()
                       if key in THRESHOLD_FIELDS},
        "input_hashes": dict(getattr(suite, "hashes", {})),
        "seed_hashes": dict(suite.manifest.get("source_hashes", {})),
        "document_hashes": dict(suite.manifest.get("document_hashes", {})),
        "inputs_unchanged": True, "selection_policy": "frozen_gold_targets_offered_only",
        "max_selection_steps": max_selections,
        "summary": _summarize(records), "cases": records,
        "evaluation_ms": round((time.perf_counter() - started) * 1000, 3),
        "limitations": [
            "Gold-guided completion is an oracle-assisted upper bound, not automatic service accuracy.",
            "Only already-offered candidate IDs are selected; this diagnostic does not invent routes or choices.",
            "Synthetic draft labels require domain review and do not establish production policy.",
        ],
    }
    json.dumps(report, ensure_ascii=False, allow_nan=False)
    return deepcopy(report)
