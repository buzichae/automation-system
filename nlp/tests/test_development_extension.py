"""Model-free development-suite extension and CLI wiring tests.

Heldout inputs are copied and compared as opaque bytes only.  These tests never
read or print heldout question or label content, and never initialize inference.
"""
from copy import deepcopy
from contextlib import redirect_stdout
import io
import json
from pathlib import Path
import shutil
from types import SimpleNamespace
import unittest
from unittest.mock import patch

from portal_nlp import portal_evaluation
from portal_nlp.portal_evaluation import SuiteError, extend_development_suite, load_suite
from tests.helpers import project_temp_directory


ROOT = Path(__file__).resolve().parents[1]
MANIFEST = ROOT / "acceptance" / "manifest.json"


class DevelopmentExtensionTests(unittest.TestCase):
    def _copied_suite(self, directory):
        copied = Path(directory) / "acceptance-copy"
        shutil.copytree(ROOT / "acceptance", copied)
        return load_suite(copied / "manifest.json", nlp_root=ROOT), copied

    @staticmethod
    def _development_rows(suite, count=4):
        source = next(row for row in suite.cases if row["split"] == "development")
        rows = []
        for number in range(count):
            row = deepcopy(source)
            row["id"] = "DEV-EXT-" + str(number + 1)
            row["family_id"] = "extension_family_" + str(number + 1)
            row["question"] = row["question"] + " extension " + str(number + 1)
            rows.append(row)
        return rows

    @staticmethod
    def _write_rows(path, rows):
        path.write_text("\n".join(json.dumps(row, ensure_ascii=False) for row in rows) + "\n", encoding="utf-8")

    def test_valid_extension_keeps_heldout_bytes_and_reaches_expected_counts(self):
        with project_temp_directory() as directory:
            suite, copied = self._copied_suite(directory)
            original_cases = (copied / "cases.jsonl").read_bytes()
            extra = copied / "additional-development.jsonl"
            self._write_rows(extra, self._development_rows(suite, 24))
            extended = extend_development_suite(suite, extra)
            self.assertEqual(54, sum(row["split"] == "development" for row in extended.cases))
            self.assertEqual(30, sum(row["split"] == "heldout" for row in extended.cases))
            self.assertEqual(original_cases, (copied / "cases.jsonl").read_bytes())
            self.assertIn(extra.name, extended.hashes)

    def test_extension_hash_detects_post_load_mutation(self):
        with project_temp_directory() as directory:
            suite, copied = self._copied_suite(directory)
            extra = copied / "additional-development.jsonl"
            self._write_rows(extra, self._development_rows(suite))
            extended = extend_development_suite(suite, extra)
            extra.write_bytes(extra.read_bytes() + b"\n")
            with self.assertRaises(SuiteError):
                extended.assert_unchanged()

    def test_rejects_heldout_duplicate_outside_and_invalid_extensions(self):
        with project_temp_directory() as directory:
            suite, copied = self._copied_suite(directory)
            heldout = self._development_rows(suite, 1)
            heldout[0]["split"] = "heldout"
            cases = [
                (copied / "heldout-extension.jsonl", heldout),
                (copied / "duplicate-extension.jsonl", [deepcopy(next(row for row in suite.cases if row["split"] == "development"))]),
                (copied / "invalid-schema.jsonl", [{}]),
            ]
            for file, rows in cases:
                self._write_rows(file, rows)
                with self.subTest(file=file.name):
                    with self.assertRaises(SuiteError):
                        extend_development_suite(suite, file)
            outside = Path(directory) / "outside.jsonl"
            self._write_rows(outside, self._development_rows(suite, 1))
            with self.assertRaises(SuiteError):
                extend_development_suite(suite, outside)
            invalid_json = copied / "invalid-json.jsonl"
            invalid_json.write_text("{not-json}\n", encoding="utf-8")
            with self.assertRaises(SuiteError):
                extend_development_suite(suite, invalid_json)

    def test_cli_writes_both_reports_and_returns_quality_status_without_inference(self):
        with project_temp_directory() as directory:
            root = Path(directory)
            acceptance = root / "acceptance"
            acceptance.mkdir()
            model, work = root / "model", root / "work"
            model.mkdir()
            output, conversation = root / "report.json", root / "conversation.json"
            suite = SimpleNamespace(root=acceptance, nlp_root=ROOT, document_files={},
                                    manifest={"document_hashes": {}}, cases=[])
            suite.assert_unchanged = lambda: None
            class Store:
                uploads = root
                def __init__(self, *_args): pass
                def snapshot(self): return {}
            class Runtime:
                def __init__(self, *_args, **_kwargs): pass
            class Engine:
                policy_version = "stub"
                def __init__(self, *_args): pass
            writes = []
            reports = [
                {"label_status": "draft_requires_domain_review", "summary": {"case_pass": {"rate": 1}}, "cases": [{"passed": True}]},
                {"label_status": "draft_requires_domain_review", "summary": {"case_pass": {"rate": 1}}, "cases": [{"passed": False}]},
            ]
            argv = ["--manifest", str(acceptance / "manifest.json"), "--split", "development",
                    "--model", str(model), "--work-dir", str(work), "--output", str(output),
                    "--conversation-output", str(conversation)]
            with patch.object(portal_evaluation, "load_suite", return_value=suite), \
                 patch("portal_nlp.knowledge.KnowledgeStore", Store), \
                 patch("portal_nlp.engine.SemanticRuntime", Runtime), \
                 patch("portal_nlp.engine.PortalEngine", Engine), \
                 patch.object(portal_evaluation, "evaluate_suite", side_effect=lambda *_args: reports.pop(0)), \
                 patch("portal_nlp.conversation_evaluation.evaluate_conversations", return_value={"summary": {"case_pass": {"rate": 1}}}), \
                 patch.object(portal_evaluation, "write_report", side_effect=lambda report, target, **_kw: writes.append((report, target))):
                with redirect_stdout(io.StringIO()):
                    self.assertEqual(0, portal_evaluation.main(argv))
            self.assertEqual([output.resolve(), conversation.resolve()], [target for _, target in writes])
            self.assertEqual(2, len(writes))
            reports = [{"label_status": "draft_requires_domain_review", "summary": {}, "cases": [{"passed": False}]}]
            writes.clear()
            with patch.object(portal_evaluation, "load_suite", return_value=suite), \
                 patch("portal_nlp.knowledge.KnowledgeStore", Store), \
                 patch("portal_nlp.engine.SemanticRuntime", Runtime), \
                 patch("portal_nlp.engine.PortalEngine", Engine), \
                 patch.object(portal_evaluation, "evaluate_suite", side_effect=lambda *_args: reports.pop(0)), \
                 patch.object(portal_evaluation, "write_report", side_effect=lambda report, target, **_kw: writes.append((report, target))):
                with redirect_stdout(io.StringIO()):
                    self.assertEqual(1, portal_evaluation.main(argv[:-2]))
            self.assertEqual(1, len(writes))


if __name__ == "__main__":
    unittest.main()
