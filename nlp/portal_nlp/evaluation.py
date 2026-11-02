"""Reproducible evaluation. Special labels never enter normal top-k denominators."""
from __future__ import annotations
from collections import Counter
import csv
from dataclasses import asdict
from datetime import datetime, timezone
import hashlib
import json
import platform
from pathlib import Path
import statistics
import sys
import time
from .classifier import Classifier
from .dataset import load_evaluation
from .privacy import safe_question


def percentile(values: list[float], fraction: float) -> float:
    if not values:
        return 0.0
    values = sorted(values)
    position = (len(values) - 1) * fraction
    low = int(position)
    high = min(low + 1, len(values) - 1)
    return values[low] + (values[high] - values[low]) * (position - low)


def rate(numerator: int, denominator: int) -> float | None:
    return numerator / denominator if denominator else None


def evaluate(classifier: Classifier, evaluation_file: str | Path) -> tuple[dict, list[dict], list[dict], list[dict]]:
    file = Path(evaluation_file)
    before = hashlib.sha256(file.read_bytes()).hexdigest()
    rows = load_evaluation(file, set(classifier.dataset.intents))
    predictions = []
    confusions = Counter()
    normal = top1_hits = top3_hits = privacy_total = privacy_hits = unknown_total = unknown_hits = 0
    privacy_false_positives = 0
    query_times = []
    for index, row in enumerate(rows, 1):
        start = time.perf_counter()
        result = classifier.predict(row["question"])
        elapsed = (time.perf_counter() - start) * 1000
        truth = row["expected_intent"]
        # Recall@3 must remain @3 even when a caller requests more candidates.
        candidates = result["candidates"][:3]
        keys = [item["intent_key"] for item in candidates]
        first = keys[0] if keys else ""
        category = "normal"
        passed = False
        if truth == "개인정보 경고":
            category = "privacy"
            privacy_total += 1
            passed = result["decision"] == "privacy_warning"
            privacy_hits += int(passed)
        elif truth == "답 없음":
            category = "unknown"
            unknown_total += 1
            passed = result["decision"] == "no_answer"
            unknown_hits += int(passed)
        else:
            normal += 1
            top1_hits += int(first == truth)
            passed = truth in keys
            top3_hits += int(passed)
            if first != truth:
                confusions[(truth, first or "no_candidate")] += 1
        if truth != "개인정보 경고":
            query_times.append(elapsed)
            privacy_false_positives += int(result["decision"] == "privacy_warning")
        predictions.append({"row": index, "question": safe_question(row["question"]),
            "expected_intent": truth, "category": category, "decision": result["decision"],
            "top1": first, "top3": json.dumps(keys, ensure_ascii=False),
            "score": result.get("score", 0.0), "margin": result.get("margin", 0.0),
            "top1_correct": first == truth if category == "normal" else "",
            "case_passed": passed, "latency_ms": elapsed})
    after = hashlib.sha256(file.read_bytes()).hexdigest()
    if before != after:
        raise RuntimeError("Evaluation source changed while running")
    threshold_rows = []
    eligible_rows = [row for row in predictions if row["category"] != "privacy"]
    for threshold in (0.20, 0.30, 0.40, 0.50, 0.60, 0.65, 0.70, 0.75, 0.80, 0.85, 0.90, 0.95):
        accepted = [row for row in eligible_rows if row["top1"] and row["score"] >= threshold
                    and row["margin"] >= classifier.policy.minimum_margin]
        correct = sum(row["category"] == "normal" and row["top1"] == row["expected_intent"]
                      for row in accepted)
        threshold_rows.append({"threshold": threshold, "accepted_count": len(accepted),
            "correct_count": correct, "direct_coverage": rate(len(accepted), len(eligible_rows)),
            "direct_precision": rate(correct, len(accepted)),
            "unknown_false_accepts": sum(row["category"] == "unknown" for row in accepted)})
    summary = {"created_at_utc": datetime.now(timezone.utc).isoformat(),
        "engine": classifier.ranker.name, "policy": asdict(classifier.policy),
        "normal": {"count": normal, "top1_hits": top1_hits, "top1_accuracy": rate(top1_hits, normal),
                   "top3_hits": top3_hits, "top3_recall": rate(top3_hits, normal)},
        "unknown": {"count": unknown_total, "no_answer_hits": unknown_hits,
                    "no_answer_recall": rate(unknown_hits, unknown_total)},
        "privacy": {"count": privacy_total, "warning_hits": privacy_hits,
                    "warning_recall": rate(privacy_hits, privacy_total),
                    "false_positives_on_nonprivacy": privacy_false_positives},
        "combined_case_pass_rate": rate(top3_hits + unknown_hits + privacy_hits, len(rows)),
        "combined_definition": "normal: truth in raw top3; unknown: no_answer; privacy: privacy_warning. Not an official grading metric.",
        "latency_ms_nonprivacy": {"count": len(query_times),
            "mean": statistics.mean(query_times) if query_times else 0.0,
            "p50": percentile(query_times, 0.50), "p95": percentile(query_times, 0.95),
            "max": max(query_times, default=0.0),
            "over_1000ms": sum(value > 1000 for value in query_times)},
        "environment": {"python": sys.version.split()[0], "platform": platform.platform(),
                        "machine": platform.machine()},
        "source_hashes": {**classifier.dataset.hashes, file.name: before},
        "evaluation_file_unchanged": before == after,
        "dataset_warnings": classifier.dataset.warnings,
        "limitations": ["No generated answers or PDF passage retrieval in this baseline",
            "Top3 evaluates retrieval candidates even when policy chooses no_answer",
            "Threshold sweep uses the supplied evaluation set for diagnostics, not an independent validation result",
            "Default thresholds are uncalibrated and direct matches are disabled by default",
            "This host is not automatically the target Apple Silicon Mac",
            "Privacy guard uses limited patterns, not a complete PII detector"]}
    confusion_rows = [{"expected": expected, "predicted": predicted, "count": count}
                      for (expected, predicted), count in sorted(confusions.items(), key=lambda item: (-item[1], item[0]))]
    return summary, predictions, threshold_rows, confusion_rows


def _write_csv(file: Path, rows: list[dict], fields: list[str]) -> None:
    with file.open("w", encoding="utf-8-sig", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=fields)
        writer.writeheader()
        for row in rows:
            # Protect spreadsheet viewers from CSV formula execution.
            safe = {key: ("'" + value if isinstance(value, str) and value.startswith(("=", "+", "-", "@")) else value)
                    for key, value in row.items()}
            writer.writerow(safe)


def write_reports(output: str | Path, summary: dict, predictions: list[dict],
                  thresholds: list[dict], confusions: list[dict]) -> None:
    output = Path(output)
    output.mkdir(parents=True, exist_ok=True)
    (output / "summary.json").write_text(json.dumps(summary, ensure_ascii=False, indent=2), encoding="utf-8")
    _write_csv(output / "predictions.csv", predictions,
        ["row", "question", "expected_intent", "category", "decision", "top1", "top3", "score", "margin", "top1_correct", "case_passed", "latency_ms"])
    _write_csv(output / "thresholds.csv", thresholds,
        ["threshold", "accepted_count", "correct_count", "direct_coverage", "direct_precision", "unknown_false_accepts"])
    _write_csv(output / "confusions.csv", confusions, ["expected", "predicted", "count"])
    _write_csv(output / "errors.csv", [row for row in predictions if not row["case_passed"] or row["top1_correct"] is False],
        ["row", "question", "expected_intent", "category", "decision", "top1", "top3", "score", "margin", "top1_correct", "case_passed", "latency_ms"])
    def pct(value):
        return "N/A" if value is None else f"{value:.2%}"
    text = ["# NLP baseline evaluation", "", f"Engine: {summary['engine']}",
        f"Normal top1: {pct(summary['normal']['top1_accuracy'])} ({summary['normal']['top1_hits']}/{summary['normal']['count']})",
        f"Normal top3: {pct(summary['normal']['top3_recall'])} ({summary['normal']['top3_hits']}/{summary['normal']['count']})",
        f"Unknown rejection: {pct(summary['unknown']['no_answer_recall'])}",
        f"Privacy warnings: {pct(summary['privacy']['warning_recall'])}",
        f"Nonprivacy p95: {summary['latency_ms_nonprivacy']['p95']:.2f} ms", "",
        "## Interpretation", "Normal denominator excludes unknown/privacy labels.",
        "Scores are not probabilities; default direct matching is disabled.",
        "Threshold tables are diagnostic on this exposed evaluation set, not held-out calibration.",
        "Intent correctness does not prove QA answer correctness.", "", "## Dataset warnings"]
    text += ["- " + item for item in summary["dataset_warnings"]]
    text += ["", "## Limitations"] + ["- " + item for item in summary["limitations"]]
    (output / "report.md").write_text("\n".join(text) + "\n", encoding="utf-8")
