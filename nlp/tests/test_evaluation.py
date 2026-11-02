from __future__ import annotations
import csv
import hashlib
import json
from pathlib import Path
from tests.helpers import project_temp_directory
import unittest
from portal_nlp.classifier import Classifier, Policy
from types import SimpleNamespace
from portal_nlp.dataset import load_dataset
from portal_nlp.evaluation import evaluate, percentile, write_reports
from portal_nlp.rankers import KeywordRanker

ROOT = Path(__file__).resolve().parents[1]


class EvaluationTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.dataset = load_dataset(ROOT / "seed")
        cls.classifier = Classifier(cls.dataset, KeywordRanker([e.text for e in cls.dataset.examples]))
        cls.eval_file = ROOT / "seed" / "eval_questions.csv"
        cls.before = hashlib.sha256(cls.eval_file.read_bytes()).hexdigest()
        cls.summary, cls.rows, cls.thresholds, cls.confusions = evaluate(cls.classifier, cls.eval_file)

    def test_special_labels_have_separate_denominators(self):
        self.assertEqual(self.summary["normal"]["count"], 64)
        self.assertEqual(self.summary["unknown"]["count"], 6)
        self.assertEqual(self.summary["privacy"]["count"], 3)
        self.assertEqual(len(self.rows), 73)

    def test_privacy_rows_are_redacted(self):
        rows = [r for r in self.rows if r["category"] == "privacy"]
        self.assertEqual(len(rows), 3)
        self.assertTrue(all(r["decision"] == "privacy_warning" for r in rows))
        self.assertTrue(all("원문 미저장" in r["question"] for r in rows))
        self.assertTrue(all(not r["top1"] for r in rows))

    def test_source_file_is_unchanged(self):
        after = hashlib.sha256(self.eval_file.read_bytes()).hexdigest()
        self.assertEqual(self.before, after)
        self.assertTrue(self.summary["evaluation_file_unchanged"])

    def test_thresholds_include_unknown_rejections(self):
        self.assertEqual(len(self.thresholds), 12)
        for row in self.thresholds:
            self.assertLessEqual(row["correct_count"], row["accepted_count"])
            self.assertLessEqual(row["accepted_count"], 70)
            self.assertLessEqual(row["unknown_false_accepts"], 6)
            if row["direct_precision"] is not None:
                self.assertTrue(0 <= row["direct_precision"] <= 1)

    def test_reports_are_written_and_csv_has_bom(self):
        with project_temp_directory() as directory:
            output = Path(directory)
            write_reports(output, self.summary, self.rows, self.thresholds, self.confusions)
            self.assertEqual(len(list(output.iterdir())), 6)
            self.assertEqual((output / "predictions.csv").read_bytes()[:3], b"\xef\xbb\xbf")
            with (output / "predictions.csv").open(encoding="utf-8-sig", newline="") as stream:
                self.assertEqual(len(list(csv.DictReader(stream))), 73)
            self.assertEqual(json.loads((output / "summary.json").read_text(encoding="utf-8"))["normal"]["count"], 64)

    def test_latency_excludes_privacy_short_circuits(self):
        self.assertEqual(self.summary["latency_ms_nonprivacy"]["count"], 70)
        self.assertGreaterEqual(self.summary["latency_ms_nonprivacy"]["p95"], 0)

    def test_top3_does_not_count_fourth_or_fifth_candidate(self):
        keys = list(self.dataset.intents)[:5]
        class FiveCandidateClassifier:
            dataset = self.dataset
            policy = Policy(top_k=5)
            ranker = SimpleNamespace(name="fake")
            def predict(self, question):
                return {"decision": "candidates", "score": 0.5, "margin": 0.01,
                        "candidates": [{"intent_key": key} for key in keys]}
        summary, rows, _, _ = evaluate(FiveCandidateClassifier(), self.eval_file)
        self.assertEqual(summary["normal"]["top3_hits"], 12)
        self.assertTrue(all(len(json.loads(row["top3"])) == 3 for row in rows))

    def test_percentile_interpolates(self):
        self.assertEqual(percentile([], .95), 0)
        self.assertEqual(percentile([1, 3], .5), 2)


if __name__ == "__main__":
    unittest.main()
