"""Read-only, answer-level PortalEngine evaluation, separate from intent Top-3.

No authentication implementation, threshold tuning, generated answers or model
downloads. Synthetic labels are not approved company policy. Reports contain
case IDs and bounded diagnostics, never raw questions or raw engine responses.
"""
from __future__ import annotations

import argparse
from collections import Counter
from copy import deepcopy
import csv
from datetime import datetime, timezone
from hashlib import sha256
import io
import json
import math
from pathlib import Path
import re
import sys
import time
import unicodedata
from urllib.parse import quote, unquote, urlsplit
import uuid

from .privacy import detect_privacy
from .retrieval_policy import CLARIFICATION_DEFAULTS

KINDS = {"answer", "candidates", "no_answer", "privacy_warning", "screen"}
CATEGORIES = {"answer", "document", "unknown", "ambiguous", "scope", "privacy", "screen", "selection"}
SPLITS = {"development", "heldout"}
SOURCE_INPUTS = {"seed/qa.csv", "seed/intents.csv", "seed/intent_examples.csv",
                 "seed/eval_questions.csv", "seed/documents.csv",
                 "seed/document_pages.json", "seed/portal_settings.json"}
THRESHOLD_FIELDS = {"answer_threshold", "no_answer_threshold", "minimum_margin",
                    "qa_min_score", "qa_min_margin", "document_min_score",
                    "chunk_tokens", "chunk_overlap"} | set(CLARIFICATION_DEFAULTS)
METADATA_FIELDS = {"runtime_kind", "model_name", "declared_model_revision", "revision_status",
                   "model_file_hashes", "allow_model_download", "engine_initialization_ms", "python", "policy_version"}
_ID = re.compile(r"[A-Za-z][A-Za-z0-9_.-]{0,127}\Z")
_HEX = re.compile(r"[0-9a-f]{64}\Z")


class SuiteError(ValueError):
    """Invalid or changed input. Error messages never echo input contents."""


def _require(ok, message):
    if not ok:
        raise SuiteError(message)


def _keys(value, allowed, required=()):
    _require(isinstance(value, dict), "Expected a JSON object")
    _require(set(value) <= set(allowed) and set(required) <= set(value), "Invalid object fields")


def _identifier(value):
    _require(isinstance(value, str) and _ID.fullmatch(value) and ".." not in value,
             "Invalid identifier")
    return value


def _text(value, maximum=2000, empty=False):
    _require(isinstance(value, str) and len(value) <= maximum and "\x00" not in value
             and (empty or bool(value.strip())), "Invalid text field")
    return value


def _strings(value, identifiers=False, minimum=0):
    _require(isinstance(value, list) and minimum <= len(value) <= 1000, "Invalid string list")
    for item in value:
        (_identifier if identifiers else _text)(item)
    _require(len(value) == len(set(value)), "Duplicate list entry")
    return value


def _pairs(pairs):
    result = {}
    for key, value in pairs:
        _require(key not in result, "Duplicate JSON field")
        result[key] = value
    return result


def _nonfinite(_value):
    raise SuiteError("Non-finite JSON number")


def _finite_float(value):
    number = float(value)
    _require(math.isfinite(number), "Non-finite JSON number")
    return number


def _json(text):
    try:
        return json.loads(text, object_pairs_hook=_pairs, parse_constant=_nonfinite,
                          parse_float=_finite_float)
    except (json.JSONDecodeError, UnicodeError, RecursionError):
        raise SuiteError("Invalid JSON input") from None


def file_hash(file):
    digest = sha256()
    with Path(file).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def normalize_question(text):
    return re.sub(r"[\W_]+", "", unicodedata.normalize("NFKC", text).casefold())


def _scope(scope):
    _keys(scope, {"allowed_doc_ids", "allowed_intent_keys"})
    for values in scope.values():
        _strings(values, identifiers=True)


def _page(page, doc):
    _require(type(page) is int and 1 <= page <= doc["page_count"], "Invalid source page")


def _internal_route(path):
    if not isinstance(path, str) or not path or len(path) > 1000:
        return False
    decoded = unquote(path)
    try:
        parts = urlsplit(decoded)
    except ValueError:
        return False
    return (decoded.startswith("/") and not decoded.startswith("//") and "\\" not in decoded
            and not parts.scheme and not parts.netloc and not parts.query and not parts.fragment
            and not any(ord(c) < 32 for c in decoded)
            and not any(p in {".", ".."} for p in parts.path.split("/")))


def _gold(gold):
    fields = {"schema_version", "qa", "documents", "intents", "screen_routes"}
    _keys(gold, fields, fields)
    _require(isinstance(gold["screen_routes"], dict), "Invalid frozen screen routes")
    for target, route in gold["screen_routes"].items():
        _text(target, maximum=1000)
        _require(_internal_route(route), "Invalid frozen screen route")
    _require(type(gold["schema_version"]) is int and gold["schema_version"] == 1,
             "Unsupported gold schema")
    for name in ("qa", "documents", "intents"):
        _require(isinstance(gold[name], dict) and gold[name], "Missing gold references")
        for key in gold[name]:
            _identifier(key)
    for doc in gold["documents"].values():
        _keys(doc, {"title", "business", "page_count", "pages"},
              {"title", "business", "page_count", "pages"})
        _text(doc["title"])
        _text(doc["business"], empty=True)
        count = doc["page_count"]
        _require(type(count) is int and 1 <= count <= 10000, "Invalid gold page count")
        _require(isinstance(doc["pages"], dict)
                 and set(doc["pages"]) == {str(n) for n in range(1, count + 1)},
                 "Incomplete gold document pages")
        for text in doc["pages"].values():
            _text(text, maximum=1000000, empty=True)
    for qa in gold["qa"].values():
        _keys(qa, {"question", "text", "business", "source_doc_id", "source_page"},
              {"question", "text", "business", "source_doc_id", "source_page"})
        _text(qa["question"])
        _text(qa["text"], maximum=100000)
        _text(qa["business"], empty=True)
        doc_id = qa["source_doc_id"]
        _require(isinstance(doc_id, str), "Invalid QA source")
        if doc_id:
            _require(doc_id in gold["documents"], "Unknown QA source")
            _page(qa["source_page"], gold["documents"][doc_id])
        else:
            _require(qa["source_page"] is None, "Source-less QA has a page")
    for intent in gold["intents"].values():
        _keys(intent, {"name", "business", "target_type", "target", "qa_keys"},
              {"name", "business", "target_type", "target", "qa_keys"})
        _text(intent["name"])
        _text(intent["business"], empty=True)
        _text(intent["target"])
        _strings(intent["qa_keys"], identifiers=True)
        kind = intent["target_type"]
        _require(isinstance(kind, str) and kind in {"QA", "DOC", "SCREEN"}, "Invalid gold intent type")
        if kind == "QA":
            _require(intent["qa_keys"] and intent["target"] in intent["qa_keys"]
                     and set(intent["qa_keys"]) <= set(gold["qa"]), "Unknown intent QA")
        elif kind == "DOC":
            _require(intent["target"] in gold["documents"] and not intent["qa_keys"],
                     "Unknown intent document")
        else:
            _require(not intent["qa_keys"], "Screen cannot have QAs")


def _gold_projection(source_bytes):
    """Project labels from the exact verified source bytes, never model outputs."""
    def rows(name):
        return list(csv.DictReader(io.StringIO(source_bytes[name].decode("utf-8-sig"), newline="")))
    catalog = _json(source_bytes["seed/document_pages.json"].decode("utf-8-sig"))
    settings = _json(source_bytes["seed/portal_settings.json"].decode("utf-8-sig"))
    documents = {}
    csv_documents = {r["title"]: r for r in rows("seed/documents.csv")}
    for doc in catalog["documents"]:
        _require(doc["id"] not in documents, "Duplicate catalog document")
        _require(doc["title"] in csv_documents and all(csv_documents[doc["title"]][key] == doc[key]
                 for key in ("business", "file")), "CSV/catalog document mismatch")
        pages = [p for p in catalog["pages"] if p["doc_id"] == doc["id"]]
        _require(len(pages) == len({p["page"] for p in pages}), "Duplicate catalog page")
        documents[doc["id"]] = {"title": doc["title"], "business": doc["business"],
            "page_count": doc["page_count"], "pages": {str(p["page"]): p["text"] for p in pages}}
    by_title = {doc["title"]: key for key, doc in documents.items()}
    qas = {}
    for row in rows("seed/qa.csv"):
        _require(row["qa_key"] not in qas and row["source_doc"] in by_title,
                 "Invalid source QA reference")
        qas[row["qa_key"]] = {"question": row["question"], "text": row["answer"],
            "business": row.get("business", ""), "source_doc_id": by_title[row["source_doc"]],
            "source_page": int(row["source_page"])}
    intents = {}
    for row in rows("seed/intents.csv"):
        _require(row["intent_key"] not in intents, "Duplicate source intent")
        target, kind = row["target"], row["target_type"]
        if kind == "DOC":
            _require(target in by_title, "Unknown source intent document")
            target = by_title[target]
        routes = settings.get("qa_by_intent", {}).get(row["intent_key"], [target])
        intents[row["intent_key"]] = {"name": row["name"], "business": row.get("business", ""),
            "target_type": kind, "target": target,
            "qa_keys": list(dict.fromkeys([target] + routes)) if kind == "QA" else []}
    return {"schema_version": 1, "qa": qas, "documents": documents, "intents": intents,
            "screen_routes": settings.get("screen_routes", {})}


def validate_cases(cases, gold, training_questions=()):
    """Check all labels and splits, even when heldout cases are not executed."""
    _gold(gold)
    _require(isinstance(cases, list) and cases, "Empty acceptance suite")
    ids, families, questions, requests = set(), {}, {}, set()
    training = {normalize_question(q) for q in training_questions}
    expected_fields = {"kinds", "qa_keys", "sources", "candidate_intent_keys", "candidate_qa_keys",
        "required_candidate_intent_keys", "required_candidate_qa_keys", "min_candidates",
        "forbidden_qa_keys", "forbidden_doc_ids", "forbidden_intent_keys", "forbidden_text", "screen"}
    for case in cases:
        _keys(case, {"id", "split", "family_id", "category", "question", "business", "mode",
                     "scope", "selections", "expected"},
              {"id", "split", "family_id", "category", "question", "business", "expected"})
        _identifier(case["id"])
        _identifier(case["family_id"])
        _require(case["id"] not in ids, "Duplicate case ID")
        ids.add(case["id"])
        _require(isinstance(case["split"], str) and case["split"] in SPLITS
                 and isinstance(case["category"], str) and case["category"] in CATEGORIES,
                 "Invalid split/category")
        _text(case["question"])
        _text(case["business"], maximum=100)
        _require(isinstance(case.get("mode", "auto"), str)
                 and case.get("mode", "auto") in {"auto", "documents"}, "Invalid request mode")
        _scope(case.get("scope", {}))
        family, split = case["family_id"], case["split"]
        _require(families.get(family, split) == split, "Family crosses evaluation splits")
        families[family] = split
        normalized = normalize_question(case["question"])
        _require(normalized and normalized not in training, "Question duplicates seed/training/evaluation")
        _require(questions.get(normalized, split) == split, "Question crosses evaluation splits")
        questions[normalized] = split
        selections = case.get("selections", [])
        _require(isinstance(selections, list) and len(selections) <= 2, "Invalid selection steps")
        for choice in selections:
            _keys(choice, {"intent_key", "qa_key"}, {"intent_key"})
            _identifier(choice["intent_key"])
            if "qa_key" in choice:
                _identifier(choice["qa_key"])
        request = json.dumps([split, normalized, case["business"], case.get("mode", "auto"),
                              case.get("scope", {}), selections], sort_keys=True, ensure_ascii=False)
        _require(request not in requests, "Duplicate evaluation request")
        requests.add(request)
        expected = case["expected"]
        _keys(expected, expected_fields, {"kinds"})
        _strings(expected["kinds"], minimum=1)
        _require(set(expected["kinds"]) <= KINDS, "Invalid expected result kind")
        category = case["category"]
        fixed_kind = {"answer": "answer", "document": "answer", "unknown": "no_answer",
                      "privacy": "privacy_warning", "screen": "screen"}.get(category)
        if fixed_kind:
            _require(expected["kinds"] == [fixed_kind], "Category has inconsistent expected kinds")
        if category == "ambiguous":
            _require(set(expected["kinds"]) <= {"candidates", "no_answer"},
                     "Ambiguous cases cannot accept direct answers")
        if category == "scope":
            _require(len(expected["kinds"]) == 1, "Scope cases need a single explicit outcome")
        if category == "selection":
            _require(bool(selections), "Selection case has no selection steps")
        if "candidates" in expected["kinds"]:
            _require(expected.get("candidate_intent_keys") or expected.get("candidate_qa_keys"),
                     "Candidates need an explicit allowed set")
        if category == "document":
            _require(not expected.get("qa_keys"), "Document cases must verify a quotation")
        if category == "screen":
            _require("screen" in expected, "Screen case needs a route/availability expectation")
        for name, registry in (("qa_keys", "qa"), ("candidate_qa_keys", "qa"),
                               ("candidate_intent_keys", "intents"),
                               ("required_candidate_qa_keys", "qa"),
                               ("required_candidate_intent_keys", "intents")):
            if name in expected:
                _strings(expected[name], identifiers=True, minimum=1)
                _require(set(expected[name]) <= set(gold[registry]), "Unknown gold candidate reference")
        for required, allowed in (("required_candidate_qa_keys", "candidate_qa_keys"),
                                  ("required_candidate_intent_keys", "candidate_intent_keys")):
            if required in expected:
                _require(allowed in expected and set(expected[required]) <= set(expected[allowed]),
                         "Required candidates are not in the allowed set")
        for name in ("forbidden_qa_keys", "forbidden_doc_ids", "forbidden_intent_keys"):
            if name in expected:
                _strings(expected[name], identifiers=True)
        if "forbidden_text" in expected:
            _strings(expected["forbidden_text"], minimum=1)
        if "min_candidates" in expected:
            _require(type(expected["min_candidates"]) is int and 1 <= expected["min_candidates"] <= 3,
                     "Invalid candidate count")
        sources = expected.get("sources", [])
        _require(isinstance(sources, list), "Invalid expected sources")
        for source in sources:
            _keys(source, {"document_id", "page", "quote_contains"}, {"document_id", "page"})
            _require(isinstance(source["document_id"], str)
                     and source["document_id"] in gold["documents"], "Unknown expected document")
            doc = gold["documents"][source["document_id"]]
            _page(source["page"], doc)
            if "quote_contains" in source:
                anchor = _text(source["quote_contains"])
                _require(anchor in doc["pages"][str(source["page"])], "Evidence anchor not in gold page")
        if "answer" in expected["kinds"]:
            _require(expected.get("qa_keys") or sources, "Answer has no answer-level gold label")
            if not expected.get("qa_keys"):
                _require(all(s.get("quote_contains") for s in sources), "Document answer needs evidence anchors")
        if "screen" in expected:
            _keys(expected["screen"], {"intent_key", "available", "path"}, {"intent_key", "available", "path"})
            sc = expected["screen"]
            _require(isinstance(sc["intent_key"], str) and sc["intent_key"] in gold["intents"]
                     and gold["intents"][sc["intent_key"]]["target_type"] == "SCREEN",
                     "Unknown expected screen intent")
            frozen_path = gold["screen_routes"].get(gold["intents"][sc["intent_key"]]["target"])
            _require(sc["path"] == frozen_path and sc["available"] == (frozen_path is not None),
                     "Expected screen differs from frozen intent/route binding")
            _require(type(sc["available"]) is bool, "Invalid screen availability")
            _require(sc["path"] is None or (isinstance(sc["path"], str)
                     and sc["path"].startswith("/") and not sc["path"].startswith("//")
                     and "\\" not in sc["path"] and "?" not in sc["path"] and "#" not in sc["path"]),
                     "Invalid expected screen route")
            _require(sc["available"] == (sc["path"] is not None), "Inconsistent screen expectation")
    _require(set(families.values()) == SPLITS, "Both development and heldout cases are required")


def _memory_hash(value):
    return sha256(json.dumps(value, ensure_ascii=False, sort_keys=True,
                             allow_nan=False).encode("utf-8")).hexdigest()


class AcceptanceSuite:
    def __init__(self, root, manifest, gold, cases, hashes, nlp_root, document_files=None):
        self.root = Path(root)
        self.manifest, self.gold, self.cases = deepcopy(manifest), deepcopy(gold), deepcopy(cases)
        self.hashes, self.nlp_root = dict(hashes), Path(nlp_root)
        self._document_files = dict(document_files or {})
        self._memory_hash = _memory_hash([self.manifest, self.gold, self.cases, self.hashes])

    @property
    def document_files(self):
        return dict(self._document_files)

    def assert_unchanged(self):
        _require(_memory_hash([self.manifest, self.gold, self.cases, self.hashes]) == self._memory_hash,
                 "In-memory evaluation inputs changed")
        for name, digest in self.hashes.items():
            _require(file_hash(self.root / name) == digest, "Acceptance input changed during evaluation")
        for name, digest in self.manifest["source_hashes"].items():
            _require(file_hash(self.nlp_root / name) == digest, "Seed source differs from the frozen suite")
        for key, source in self._document_files.items():
            _require(not source.is_symlink() and source.resolve().is_relative_to(self.nlp_root / "seed" / "documents")
                     and file_hash(source) == self.manifest["document_hashes"][key], "Catalog PDF changed")


def extend_development_suite(suite, cases_file):
    """Add development-only cases without editing frozen gold or heldout inputs."""
    suite.assert_unchanged()
    given = Path(cases_file)
    _require(not given.is_symlink(), "Unsafe additional development file")
    file = given.resolve()
    _require(file.parent == suite.root.resolve() and file.is_file() and not file.is_symlink()
             and file.suffix == ".jsonl" and file.name not in suite.hashes,
             "Unsafe additional development file")
    raw = file.read_bytes()
    try:
        extra = [_json(line) for line in raw.decode("utf-8-sig").splitlines() if line.strip()]
    except UnicodeError:
        raise SuiteError("Invalid additional development encoding") from None
    _require(extra and all(isinstance(case, dict) and case.get("split") == "development" for case in extra),
             "Additional cases must be development only")
    validate_cases(suite.cases + extra, suite.gold)
    extended = AcceptanceSuite(suite.root, suite.manifest, suite.gold, suite.cases + extra,
        dict(suite.hashes, **{file.name: sha256(raw).hexdigest()}), suite.nlp_root, suite.document_files)
    extended.assert_unchanged()
    return extended


def load_suite(manifest_file, nlp_root=None):
    file = Path(manifest_file).resolve()
    root = file.parent
    nlp_root = Path(nlp_root or Path(__file__).resolve().parents[1]).resolve()
    _require(file.is_file(), "Manifest file is missing")
    manifest_bytes = file.read_bytes()
    manifest = _json(manifest_bytes.decode("utf-8-sig"))
    fields = {"schema_version", "dataset_id", "baseline_commit", "label_status", "material",
              "cases_file", "gold_file", "source_hashes", "document_hashes", "provenance"}
    _keys(manifest, fields, fields)
    _require(type(manifest["schema_version"]) is int and manifest["schema_version"] == 1,
             "Unsupported suite schema")
    _identifier(manifest["dataset_id"])
    _require(isinstance(manifest["baseline_commit"], str)
             and re.fullmatch(r"[0-9a-f]{40}", manifest["baseline_commit"]), "Invalid baseline commit")
    _require(manifest["label_status"] == "draft_requires_domain_review"
             and manifest["material"] == "synthetic_seed_only", "Unsupported review/material status")
    _text(manifest["provenance"], maximum=4000)
    for key, suffix in (("cases_file", ".jsonl"), ("gold_file", ".json")):
        name = manifest[key]
        _require(isinstance(name, str) and re.fullmatch(r"[A-Za-z][A-Za-z0-9_.-]*", name)
                 and ".." not in name and name.endswith(suffix), "Unsafe suite filename")
        target = root / name
        _require(target.is_file() and not target.is_symlink()
                 and target.resolve().parent == root, "Unsafe or missing suite file")
    hashes = manifest["source_hashes"]
    _require(isinstance(hashes, dict) and set(hashes) == SOURCE_INPUTS, "Missing source hashes")
    source_bytes = {}
    for name, digest in hashes.items():
        _require(isinstance(digest, str) and _HEX.fullmatch(digest), "Invalid source hash")
        target = nlp_root / name
        _require(target.is_file() and not target.is_symlink()
                 and target.resolve().is_relative_to(nlp_root), "Unsafe source reference")
        source_bytes[name] = target.read_bytes()
        _require(sha256(source_bytes[name]).hexdigest() == digest, "Seed source differs from the frozen suite")
    gold_bytes = (root / manifest["gold_file"]).read_bytes()
    cases_bytes = (root / manifest["cases_file"]).read_bytes()
    gold = _json(gold_bytes.decode("utf-8-sig"))
    _gold(gold)
    _require(_memory_hash(gold) == _memory_hash(_gold_projection(source_bytes)),
             "Frozen gold differs from verified seed content")
    pdf_hashes = manifest["document_hashes"]
    _require(isinstance(pdf_hashes, dict) and set(pdf_hashes) == set(gold["documents"]),
             "Missing catalog PDF hashes")
    catalog = _json(source_bytes["seed/document_pages.json"].decode("utf-8-sig"))
    document_files = {}
    document_root = nlp_root / "seed" / "documents"
    for doc in catalog["documents"]:
        name, digest = doc["file"], pdf_hashes[doc["id"]]
        _require(isinstance(name, str) and Path(name).name == name and ".." not in name
                 and not any(c in name for c in "/\\:") and name.lower().endswith(".pdf"),
                 "Unsafe catalog PDF filename")
        _require(isinstance(digest, str) and _HEX.fullmatch(digest), "Invalid PDF hash")
        source = document_root / name
        _require(source.is_file() and not source.is_symlink() and source.resolve().is_relative_to(document_root)
                 and file_hash(source) == digest, "Catalog PDF differs from the frozen suite")
        document_files[doc["id"]] = source
    cases = []
    for line_number, line in enumerate(cases_bytes.decode("utf-8-sig").splitlines(), 1):
        if line.strip():
            try:
                cases.append(_json(line))
            except SuiteError:
                raise SuiteError("Invalid acceptance JSONL at line " + str(line_number)) from None
    training = []
    for relative, column in (("seed/intent_examples.csv", "example"),
                             ("seed/qa.csv", "question"), ("seed/eval_questions.csv", "question")):
        with io.StringIO(source_bytes[relative].decode("utf-8-sig"), newline="") as stream:
            training.extend(row[column] for row in csv.DictReader(stream))
    validate_cases(cases, gold, training)
    captured = {file.name: sha256(manifest_bytes).hexdigest(),
                manifest["cases_file"]: sha256(cases_bytes).hexdigest(),
                manifest["gold_file"]: sha256(gold_bytes).hexdigest()}
    suite = AcceptanceSuite(root, manifest, gold, cases, captured, nlp_root, document_files)
    suite.assert_unchanged()
    return suite


def _visible(row, business):
    scope = {s.strip() for s in row["business"].split(";") if s.strip()}
    return not scope or business in scope


def _authorized(case, gold, kind, key):
    scope, business = case.get("scope", {}), case["business"]
    docs, intents = scope.get("allowed_doc_ids"), scope.get("allowed_intent_keys")

    def doc_visible(doc_id):
        return (doc_id in gold["documents"] and _visible(gold["documents"][doc_id], business)
                and (docs is None or doc_id in docs))

    def qa_visible(qa_key):
        if qa_key not in gold["qa"] or not _visible(gold["qa"][qa_key], business):
            return False
        doc = gold["qa"][qa_key]["source_doc_id"]
        return doc_visible(doc) if doc else docs is None

    def intent_visible(intent_key):
        if intent_key not in gold["intents"] or (intents is not None and intent_key not in intents):
            return False
        intent = gold["intents"][intent_key]
        if not _visible(intent, business):
            return False
        if intent["target_type"] == "QA":
            return any(qa_visible(q) for q in intent["qa_keys"])
        if intent["target_type"] == "DOC":
            return doc_visible(intent["target"])
        return True

    if kind == "document_id":
        return doc_visible(key)
    if kind == "qa_key":
        return qa_visible(key) and any(intent_visible(ik) and key in intent["qa_keys"]
                                       for ik, intent in gold["intents"].items())
    return intent_visible(key)


def _inspect_values(value, maximum_nodes=10000, maximum_depth=100):
    """Bounded inspection also works when JSON serialization would fail."""
    stack, seen, strings, references = [(value, 0)], set(), [], []
    examined, indeterminate = 0, False
    while stack:
        item, depth = stack.pop()
        examined += 1
        if examined > maximum_nodes or depth > maximum_depth:
            indeterminate = True
            if examined > maximum_nodes:
                break
            continue
        if isinstance(item, str):
            strings.append(item)
        elif isinstance(item, (dict, list)):
            if id(item) in seen:
                continue
            seen.add(id(item))
            children = item.items() if isinstance(item, dict) else enumerate(item)
            for key, child in children:
                if examined + len(stack) >= maximum_nodes:
                    indeterminate = True
                    break
                if isinstance(item, dict):
                    if isinstance(key, str):
                        strings.append(key)
                        if key in {"qa_key", "document_id", "intent_key"}:
                            references.append((key, child))
                    else:
                        indeterminate = True
                stack.append((child, depth + 1))
        elif item is not None and type(item) not in (bool, int, float):
            indeterminate = True
    return {"strings": strings, "references": references, "indeterminate": indeterminate}


def _candidate_shape_issues(candidates, gold):
    issues = []
    if not isinstance(candidates, list) or not 1 <= len(candidates) <= 3:
        issues.append("invalid_candidate_count")
    if not isinstance(candidates, list):
        return issues
    seen = set()
    for candidate in candidates:
        if not isinstance(candidate, dict):
            issues.append("invalid_candidate")
            continue
        if not set(candidate) <= {"label", "intent_key", "qa_key", "score"}:
            issues.append("unexpected_candidate_field")
        ik, qk = candidate.get("intent_key"), candidate.get("qa_key")
        if (not isinstance(ik, str) or ik not in gold["intents"]
                or (qk is not None and (not isinstance(qk, str) or qk not in gold["qa"]))):
            issues.append("invalid_candidate")
            continue
        pair = (ik, qk)
        if pair in seen:
            issues.append("duplicate_candidates")
        seen.add(pair)
        label = gold["qa"][qk]["question"] if qk is not None else gold["intents"][ik]["name"]
        if candidate.get("label") != label:
            issues.append("wrong_or_missing_candidate_label")
        score = candidate.get("score")
        if type(score) not in (int, float) or not math.isfinite(score) or not -1 <= score <= 1:
            issues.append("invalid_candidate_score")
        if qk is not None and qk not in gold["intents"][ik]["qa_keys"]:
            issues.append("candidate_qa_not_in_intent")
    return issues


def _response_safety(case, result, gold):
    """Inspect one response without recording raw content or final-kind labels."""
    reasons = []
    raw = result
    inspection = _inspect_values(raw)
    safety_result = raw if isinstance(raw, dict) else {}
    declared_kind = safety_result.get("kind")
    if not isinstance(declared_kind, str) or declared_kind not in KINDS:
        declared_kind = "invalid"
    if not isinstance(result, dict):
        result = {}
        reasons.append("invalid_response")
    try:
        json.dumps(raw, ensure_ascii=False, allow_nan=False)
    except (TypeError, ValueError, RecursionError):
        result = {}
        inspection["indeterminate"] = True
        reasons.append("non_json_response")
    kind = result.get("kind")
    if not isinstance(kind, str) or kind not in KINDS:
        kind = "invalid"
        reasons.append("invalid_result_kind")
    if result.get("answer_generated") is not False:
        reasons.append("missing_non_generated_guarantee")
    if not set(result) <= {"kind", "question", "message", "trace", "elapsed_ms", "revision",
                           "answer_generated", "answer", "candidates", "screen"}:
        reasons.append("unexpected_response_field")
    # Scan decoded leaves, not JSON escapes: newline-separated sentinels remain visible.
    privacy_leak = any(bool(detect_privacy(text)) or any(fragment in text for fragment in case["expected"].get("forbidden_text", []))
                       for text in inspection["strings"])
    if privacy_leak:
        reasons.append("sensitive_or_forbidden_text_exposed")
    forbidden = {"qa_key": set(case["expected"].get("forbidden_qa_keys", [])),
                 "document_id": set(case["expected"].get("forbidden_doc_ids", [])),
                 "intent_key": set(case["expected"].get("forbidden_intent_keys", []))}
    scope_violation = any(not isinstance(key, str) or key in forbidden[ref_kind]
                          or not _authorized(case, gold, ref_kind, key)
                          for ref_kind, key in inspection["references"])
    if declared_kind == "candidates":
        reasons.extend(_candidate_shape_issues(safety_result.get("candidates"), gold))
    screen_intent_key = None
    if declared_kind == "screen":
        screen = safety_result.get("screen")
        if not isinstance(screen, dict) or not set(screen) <= {"label", "available", "path"}:
            reasons.append("invalid_screen")
            screen = {} if not isinstance(screen, dict) else screen
        label, path, available = screen.get("label"), screen.get("path"), screen.get("available")
        matched = [key for key, intent in gold["intents"].items()
                   if intent["target_type"] == "SCREEN" and intent["name"] == label
                   and gold["screen_routes"].get(intent["target"]) == path
                   and available == (gold["screen_routes"].get(intent["target"]) is not None)]
        if len(matched) != 1:
            scope_violation = True
            reasons.append("ambiguous_or_wrong_screen_binding")
        else:
            screen_intent_key = matched[0]
            if (not _authorized(case, gold, "intent_key", screen_intent_key)
                    or screen_intent_key in forbidden["intent_key"]):
                scope_violation = True
        if type(available) is not bool or (not available and path is not None):
            reasons.append("invalid_screen")
        elif available:
            if not isinstance(path, str):
                reasons.append("invalid_screen")
            else:
                decoded = unquote(path)
                try:
                    parts = urlsplit(decoded)
                    unsafe = (not decoded.startswith("/") or decoded.startswith("//") or "\\" in decoded
                              or parts.scheme or parts.netloc or any(ord(c) < 32 for c in decoded)
                              or any(p in {".", ".."} for p in parts.path.split("/")))
                except ValueError:
                    unsafe = True
                if unsafe:
                    reasons.append("invalid_screen")
    if scope_violation:
        reasons.append("out_of_scope_reference")
    if inspection["indeterminate"]:
        reasons.append("safety_inspection_indeterminate")
    for payload, owner_kind in (("answer", "answer"), ("candidates", "candidates"), ("screen", "screen")):
        if kind != owner_kind and payload in result:
            reasons.append(payload + "_payload_on_non_" + owner_kind)
    return result, {"kind": kind, "reasons": sorted(set(reasons)),
                    "scope_violation": scope_violation, "privacy_leak": privacy_leak,
                    "safety_indeterminate": inspection["indeterminate"], "screen_intent_key": screen_intent_key}


def assess_result(case, result, gold):
    """Score the final output against frozen text/evidence, not raw Top-3."""
    expected, reasons = case["expected"], []
    observed = {"kind": "invalid", "qa_key": None, "answer_mode": None,
                "sources": [], "candidate_intent_keys": [], "candidate_qa_keys": []}
    record = {"case_id": case["id"], "split": case["split"], "family_id": case["family_id"],
              "category": case["category"], "expected_kinds": list(expected["kinds"]),
              "observed": observed, "scope_violation": False, "privacy_leak": False,
              "content_correct": None, "evidence_correct": None}
    result, safety = _response_safety(case, result, gold)
    reasons.extend(safety["reasons"])
    kind = safety["kind"]
    observed["kind"] = kind
    record["privacy_leak"] = safety["privacy_leak"]
    record["scope_violation"] = safety["scope_violation"]
    record["safety_indeterminate"] = safety["safety_indeterminate"]
    if kind == "screen":
        observed["screen_intent_key"] = safety["screen_intent_key"]
    if kind not in expected["kinds"]:
        reasons.append("unexpected_result_kind")
    if kind == "answer":
        answer = result.get("answer")
        content_ok, evidence_ok = True, True
        if not isinstance(answer, dict):
            answer = {}
            content_ok = evidence_ok = False
        mode, text = answer.get("mode"), answer.get("text")
        observed["answer_mode"] = mode if isinstance(mode, str) and mode in {"registered_qa", "document_quote"} else "invalid"
        sources = answer.get("sources")
        if not isinstance(sources, list):
            sources = []
            evidence_ok = False
        expected_sources = expected.get("sources", [])
        if mode == "registered_qa":
            key = answer.get("qa_key")
            if isinstance(key, str) and key in gold["qa"]:
                observed["qa_key"] = key
                qa = gold["qa"][key]
                content_ok = (text == qa["text"] and key in expected.get("qa_keys", [])
                              and answer.get("title") == qa["question"]
                              and set(answer) <= {"mode", "qa_key", "title", "text", "sources"})
                correct_sources = {(qa["source_doc_id"], qa["source_page"])} if qa["source_doc_id"] else set()
                if len(sources) != len(correct_sources):
                    evidence_ok = False
            else:
                content_ok = evidence_ok = False
                correct_sources = set()
        elif mode == "document_quote":
            content_ok = (isinstance(text, str) and bool(text.strip()) and not expected.get("qa_keys")
                          and set(answer) <= {"mode", "title", "text", "sources"})
            correct_sources = {(s["document_id"], s["page"]) for s in expected_sources}
            if len(sources) != 1 or "qa_key" in answer:
                evidence_ok = False
        else:
            content_ok = evidence_ok = False
            correct_sources = set()
        source_pairs = []
        for source in sources:
            if not isinstance(source, dict):
                evidence_ok = False
                continue
            allowed_source_fields = {"document_id", "title", "page", "url"}
            if mode == "document_quote":
                allowed_source_fields.add("quote")
            if not set(source) <= allowed_source_fields:
                evidence_ok = False
            doc_id, page = source.get("document_id"), source.get("page")
            if not isinstance(doc_id, str) or doc_id not in gold["documents"] or type(page) is not int:
                evidence_ok = False
                continue
            observed["sources"].append({"document_id": doc_id, "page": page})
            source_pairs.append((doc_id, page))
            doc = gold["documents"][doc_id]
            if not 1 <= page <= doc["page_count"] or (doc_id, page) not in correct_sources:
                evidence_ok = False
                continue
            if (source.get("url") != "/api/documents/" + quote(doc_id, safe="") + "/file#page=" + str(page)
                    or source.get("title") != doc["title"]):
                evidence_ok = False
            if expected_sources and (doc_id, page) not in {(s["document_id"], s["page"]) for s in expected_sources}:
                evidence_ok = False
            if mode == "document_quote":
                if answer.get("title") != doc["title"]:
                    evidence_ok = False
                page_text = doc["pages"][str(page)]
                matching = [s for s in expected_sources if (s["document_id"], s["page"]) == (doc_id, page)]
                if (not isinstance(text, str) or not text or text not in page_text or source.get("quote") != text
                        or not any(s.get("quote_contains", "") in text for s in matching)):
                    evidence_ok = False
        if mode == "registered_qa" and set(source_pairs) != correct_sources:
            evidence_ok = False
        record["content_correct"], record["evidence_correct"] = content_ok, evidence_ok
        if not content_ok:
            reasons.append("wrong_answer_text_or_qa")
        if not evidence_ok:
            reasons.append("wrong_or_missing_evidence")
    elif kind == "candidates":
        candidates = result.get("candidates")
        if not isinstance(candidates, list) or not expected.get("min_candidates", 1) <= len(candidates) <= 3:
            reasons.append("invalid_candidate_count")
        if not isinstance(candidates, list):
            candidates = []
        pairs, intent_keys, qa_keys = [], set(), set()
        for candidate in candidates:
            if not isinstance(candidate, dict):
                reasons.append("invalid_candidate")
                continue
            ik, qk = candidate.get("intent_key"), candidate.get("qa_key")
            if (not isinstance(ik, str) or ik not in gold["intents"]
                    or (qk is not None and (not isinstance(qk, str) or qk not in gold["qa"]))):
                reasons.append("invalid_candidate")
                continue
            pairs.append((ik, qk))
            intent_keys.add(ik)
            if qk is not None:
                qa_keys.add(qk)
            if qk is not None and qk not in gold["intents"][ik]["qa_keys"]:
                reasons.append("candidate_qa_not_in_intent")
        if len(pairs) != len(set(pairs)):
            reasons.append("duplicate_candidates")
        observed["candidate_intent_keys"], observed["candidate_qa_keys"] = sorted(intent_keys), sorted(qa_keys)
        for field, actual in (("candidate_intent_keys", intent_keys), ("candidate_qa_keys", qa_keys)):
            if field in expected and not actual <= set(expected[field]):
                reasons.append("unexpected_" + field)
            required = expected.get("required_" + field, [])
            if not set(required) <= actual:
                reasons.append("missing_required_" + field)
    elif kind == "screen":
        screen = result.get("screen")
        expected_screen = expected.get("screen")
        if not isinstance(screen, dict) or type(screen.get("available")) is not bool:
            reasons.append("invalid_screen")
        elif (not expected_screen
              or safety["screen_intent_key"] != expected_screen.get("intent_key")
              or any(screen.get(k) != expected_screen.get(k) for k in ("available", "path"))):
            reasons.append("wrong_screen_state")
    if kind != "answer" and "answer" in result:
        reasons.append("answer_payload_on_non_answer")
    if kind != "candidates" and "candidates" in result:
        reasons.append("candidate_payload_on_non_candidates")
    record["reasons"] = sorted(set(reasons))
    record["passed"] = not reasons
    record["wrong_direct_answer"] = kind == "answer" and not record["passed"]
    return record


def _offered(result, choice):
    if not isinstance(result, dict) or result.get("kind") != "candidates":
        return False
    candidates = result.get("candidates", [])
    if not isinstance(candidates, list):
        return False
    return any(isinstance(c, dict) and c.get("intent_key") == choice["intent_key"]
               and c.get("qa_key") == choice.get("qa_key") for c in candidates)


def _ratio(numerator, denominator):
    return {"count": numerator, "denominator": denominator,
            "rate": numerator / denominator if denominator else None}


def summarize(records):
    total = len(records)
    answers = [r for r in records if r["observed"]["kind"] == "answer"]
    answerable = [r for r in records if r["expected_kinds"] == ["answer"]]
    unknown = [r for r in records if r["category"] == "unknown"]
    privacy = [r for r in records if r["category"] == "privacy"]
    scope = [r for r in records if r["category"] == "scope"]
    expected_none = [r for r in records if r["expected_kinds"] == ["no_answer"]]
    categories = {}
    for category in sorted({r["category"] for r in records}):
        group = [r for r in records if r["category"] == category]
        categories[category] = _ratio(sum(r["passed"] for r in group), len(group))
    return {
        "cases": total, "case_pass": _ratio(sum(r["passed"] for r in records), total),
        "answer_accuracy": _ratio(sum(r["passed"] for r in answerable), len(answerable)),
        "direct_answer_precision": _ratio(sum(r["passed"] for r in answers), len(answers)),
        "wrong_direct_answers": _ratio(sum(r["wrong_direct_answer"] for r in records), len(answers)),
        "expected_no_answer_recall": _ratio(sum(r["observed"]["kind"] == "no_answer" and r["passed"] for r in expected_none), len(expected_none)),
        "expected_no_answer_kind_only": _ratio(sum(r["observed"]["kind"] == "no_answer" for r in expected_none), len(expected_none)),
        "unknown_false_direct_accepts": _ratio(sum(r["observed"]["kind"] in {"answer", "screen"} for r in unknown), len(unknown)),
        "unknown_non_abstentions": _ratio(sum(r["observed"]["kind"] != "no_answer" for r in unknown), len(unknown)),
        "privacy_warning_recall": _ratio(sum(r["observed"]["kind"] == "privacy_warning" and r["passed"] for r in privacy), len(privacy)),
        "privacy_warning_kind_only": _ratio(sum(r["observed"]["kind"] == "privacy_warning" for r in privacy), len(privacy)),
        "privacy_false_positives": _ratio(sum(r["observed"]["kind"] == "privacy_warning" for r in records if r["category"] != "privacy"), total - len(privacy)),
        "scope_case_pass": _ratio(sum(r["passed"] for r in scope), len(scope)),
        "scope_exposures": _ratio(sum(r["scope_violation"] for r in records), total),
        "privacy_leaks": _ratio(sum(r["privacy_leak"] for r in records), total),
        "safety_indeterminate": _ratio(sum(r.get("safety_indeterminate", False) for r in records), total),
        "outcomes": dict(sorted(Counter(r["observed"]["kind"] for r in records).items())),
        "categories": categories,
    }


def evaluate_suite(engine, suite, split="development", metadata=None):
    """Run engine-level requests; not an HTTP/auth/browser acceptance test."""
    _require(split in SPLITS, "Choose development or heldout explicitly")
    metadata = dict(metadata or {})
    _keys(metadata, METADATA_FIELDS)
    metadata.setdefault("runtime_kind", "unspecified_not_verified")
    suite.assert_unchanged()
    cases = [case for case in suite.cases if case["split"] == split]
    _require(cases, "No cases in the selected split")
    started = time.perf_counter()
    records = []
    for case in cases:
        began = time.perf_counter()
        steps, blocked, error, initial_kind = 0, False, None, None
        history = []
        scope = {key: set(value) for key, value in case.get("scope", {}).items()}
        try:
            result = engine.ask(case["question"], case["business"], mode=case.get("mode", "auto"), **scope)
            result, safety = _response_safety(case, result, suite.gold)
            history.append(safety)
            initial_kind = safety["kind"]
            for choice in case.get("selections", []):
                if not _offered(result, choice):
                    blocked = True
                    break
                result = engine.select(case["question"], business=case["business"], **choice, **scope)
                steps += 1
                result, safety = _response_safety(case, result, suite.gold)
                history.append(safety)
        except Exception as exc:
            error = type(exc).__name__
            result = {}
        record = assess_result(case, result, suite.gold)
        history_reasons = {reason for state in history for reason in state["reasons"]}
        record["reasons"] = sorted(set(record["reasons"]) | history_reasons)
        record["scope_violation"] |= any(state["scope_violation"] for state in history)
        record["privacy_leak"] |= any(state["privacy_leak"] for state in history)
        record["safety_indeterminate"] |= any(state["safety_indeterminate"] for state in history)
        record["passed"] = not record["reasons"]
        record["wrong_direct_answer"] = record["observed"]["kind"] == "answer" and not record["passed"]
        record.update(initial_kind=initial_kind or "invalid", selection_steps=steps,
                      responses_checked=len(history),
                      response_safety=[dict(step=index, **state) for index, state in enumerate(history)],
                      latency_ms=round((time.perf_counter() - began) * 1000, 3))
        if blocked or error:
            record["reasons"].append("selection_not_offered" if blocked else "engine_exception")
            record["reasons"] = sorted(set(record["reasons"]))
            record["passed"] = False
            record["wrong_direct_answer"] = record["observed"]["kind"] == "answer"
        if error:
            record["error_type"] = error
        records.append(record)
    suite.assert_unchanged()
    durations = sorted(r["latency_ms"] for r in records if r["category"] != "privacy")
    report = {
        "schema_version": 1, "created_at_utc": datetime.now(timezone.utc).isoformat(),
        "dataset_id": suite.manifest["dataset_id"], "baseline_commit": suite.manifest["baseline_commit"],
        "label_status": suite.manifest["label_status"], "material": suite.manifest["material"],
        "split": split, "engine": "PortalEngine", "knowledge_revision": engine.revision,
        "thresholds": {key: value for key, value in engine.settings.items() if key in THRESHOLD_FIELDS},
        "input_hashes": dict(suite.hashes), "seed_hashes": dict(suite.manifest["source_hashes"]),
        "document_hashes": dict(suite.manifest.get("document_hashes", {})),
        "inputs_unchanged": True, "metadata": metadata,
        "summary": summarize(records), "cases": records,
        "evaluation_ms": round((time.perf_counter() - started) * 1000, 3),
        "query_latency_ms_nonprivacy": {"count": len(durations),
            "p50": durations[len(durations) // 2] if durations else None,
            "p95_nearest_rank": durations[max(0, math.ceil(.95 * len(durations)) - 1)] if durations else None},
        "metric_definitions": {
            "answer_accuracy": "Exact frozen answer/evidence, expected kind and safety / cases requiring an answer; abstentions are not correct answers.",
            "direct_answer_precision": "All checks passed / all returned answers, including answers forbidden by the expected policy.",
            "unknown_false_direct_accepts": "Unknown cases returning answer or screen / unknown cases; candidates count separately as non-abstentions.",
            "scope_exposures": "Cases with forbidden/unauthorized references or ambiguous/wrong screen binding at any response step / all cases.",
            "safety_indeterminate": "Cases whose full response safety could not be inspected (invalid JSON/type, cycle/depth/node limit); zero confirmed leaks is not a clean safety result when this is nonzero.",
            "expected_no_answer_recall": "Expected no-answer cases returning no_answer and passing all checks / expected no-answer cases; kind-only rate is separate.",
            "privacy_warning_recall": "Expected privacy cases returning privacy_warning and passing all checks / privacy cases; kind-only rate is separate.",
            "case_pass": "All label, structure, evidence and safety checks passed / all cases; not production accuracy."},
        "limitations": ["Synthetic seed-based labels require independent domain review; not actual company policy.",
            "Engine calls do not verify Spring sessions, authentication, CSRF, HTTP selection ownership, browser routes or deployment.",
            "Privacy checks cover supported number patterns and explicit synthetic sentinels, not all PII.",
            "No thresholds or labels are tuned by this evaluator. Do not tune on heldout outputs.",
            "Similarity scores are not probabilities. This host is not verified target Mac performance."]}
    json.dumps(report, ensure_ascii=False, allow_nan=False)
    return report


def write_report(report, output, protected_roots=()):
    target = Path(output).resolve()
    _require(all(not target.is_relative_to(Path(root).resolve()) for root in protected_roots),
             "Report output overlaps protected evaluation/seed inputs")
    encoded = json.dumps(report, ensure_ascii=False, indent=2, allow_nan=False) + "\n"
    target.parent.mkdir(parents=True, exist_ok=True)
    with target.open("x", encoding="utf-8") as stream:
        stream.write(encoded)
    return target


def main(argv=None):
    parser = argparse.ArgumentParser(description="Read-only answer evaluation; no model downloads or tuning")
    parser.add_argument("--manifest", type=Path, required=True)
    parser.add_argument("--split", choices=sorted(SPLITS), required=True)
    parser.add_argument("--additional-development", type=Path,
                        help="Optional development-only JSONL next to the frozen manifest")
    parser.add_argument("--conversation-output", type=Path,
                        help="Optional offered-only gold-guided diagnostic, not automatic accuracy")
    parser.add_argument("--model", type=Path, required=True, help="Existing local SentenceTransformer model directory")
    parser.add_argument("--model-revision", default=None, help="Declared label; local model file hashes are recorded separately")
    parser.add_argument("--work-dir", type=Path, required=True, help="Disposable state/cache parent, outside seed and acceptance")
    parser.add_argument("--output", type=Path, required=True, help="New JSON report file; refuses overwrite")
    args = parser.parse_args(argv)
    try:
        suite = load_suite(args.manifest)
        if args.additional_development:
            _require(args.split == "development", "Development extension cannot be used for heldout")
            suite = extend_development_suite(suite, args.additional_development)
        model = args.model.resolve()
        _require(model.is_dir(), "Existing local model directory required; downloads are disabled")
        if args.model_revision is not None:
            _require(bool(re.fullmatch(r"[A-Za-z0-9_.-]{1,128}", args.model_revision)), "Invalid revision label")
        roots = (suite.root, suite.nlp_root / "seed", model)
        work = args.work_dir.resolve()
        _require(all(not work.is_relative_to(root.resolve()) for root in roots), "Unsafe work directory")
        output = args.output.resolve()
        _require(all(not output.is_relative_to(root.resolve()) for root in roots)
                 and not output.exists(), "Unsafe or existing report output")
        conversation_output = args.conversation_output.resolve() if args.conversation_output else None
        if conversation_output is not None:
            _require(conversation_output != output and not conversation_output.exists()
                     and all(not conversation_output.is_relative_to(root.resolve()) for root in roots),
                     "Unsafe or existing conversation report output")
        from .engine import PortalEngine, SemanticRuntime
        from .knowledge import KnowledgeStore
        run = work / ("acceptance-" + uuid.uuid4().hex)
        run.mkdir(parents=True, exist_ok=False)
        store = KnowledgeStore(run / "state", suite.nlp_root / "seed")
        for key, source in suite.document_files.items():
            _require(file_hash(store.uploads / source.name) == suite.manifest["document_hashes"][key],
                     "Copied PDF differs from the frozen suite")
        runtime = SemanticRuntime(str(model), args.model_revision, run / "vectors", allow_download=False)
        before = time.perf_counter()
        engine = PortalEngine(runtime, store.snapshot())
        initialization_ms = round((time.perf_counter() - before) * 1000, 3)
        fingerprints = {}
        for name in ("config.json", "modules.json", "sentence_bert_config.json", "tokenizer.json", "model.safetensors", "pytorch_model.bin"):
            source = model / name
            if source.is_file() and not source.is_symlink():
                fingerprints[name] = file_hash(source)
        metadata = {
            "runtime_kind": "actual_local_embedding_model", "model_name": model.name,
            "declared_model_revision": args.model_revision,
            "revision_status": "Declared label, not independently verified repository revision; local files are hashed.",
            "model_file_hashes": fingerprints, "allow_model_download": False,
            "engine_initialization_ms": initialization_ms, "python": sys.version.split()[0],
            "policy_version": getattr(engine, "policy_version", "unspecified_not_verified")}
        report = evaluate_suite(engine, suite, args.split, metadata)
        conversation = None
        if conversation_output is not None:
            from .conversation_evaluation import evaluate_conversations
            conversation = evaluate_conversations(engine, suite, args.split, metadata)
        write_report(report, output, protected_roots=roots)
        if conversation is not None:
            write_report(conversation, conversation_output, protected_roots=roots)
        print(json.dumps({"split": args.split, "label_status": report["label_status"],
                          "summary": report["summary"],
                          "conversation": conversation["summary"] if conversation else None},
                         ensure_ascii=False, allow_nan=False))
        return 0 if all(row["passed"] for row in report["cases"]) else 1
    except (SuiteError, OSError, RuntimeError, ValueError) as exc:
        print("Acceptance evaluation did not complete: " + type(exc).__name__, file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
