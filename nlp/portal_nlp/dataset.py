"""Read the supplied schema without changing the source CSV files."""
from __future__ import annotations
import csv
import hashlib
from dataclasses import dataclass
from pathlib import Path


class DatasetError(ValueError):
    pass


def read_csv(file: Path, required: set[str]) -> list[dict[str, str]]:
    with file.open(encoding="utf-8-sig", newline="") as stream:
        reader = csv.DictReader(stream)
        missing = required - set(reader.fieldnames or [])
        if missing:
            raise DatasetError(f"{file.name}: missing columns {sorted(missing)}")
        rows = []
        for line, row in enumerate(reader, 2):
            if None in row or any(value is None for value in row.values()):
                raise DatasetError(f"{file.name}:{line}: inconsistent column count")
            rows.append({key: value.strip() for key, value in row.items()})
        return rows


def split_values(value: str) -> frozenset[str]:
    return frozenset(part.strip() for part in value.split(";") if part.strip())


@dataclass(frozen=True)
class Intent:
    key: str
    name: str
    businesses: frozenset[str]
    target_type: str
    target: str


@dataclass(frozen=True)
class Example:
    intent_key: str
    text: str


@dataclass
class Dataset:
    intents: dict[str, Intent]
    examples: list[Example]
    qa: dict[str, dict[str, str]]
    documents: dict[str, dict[str, str]]
    warnings: list[str]
    hashes: dict[str, str]

    def allowed_keys(self, business: str | None = None) -> set[str]:
        # MVP convention: an empty business field means shared knowledge.
        return {key for key, item in self.intents.items()
                if business is None or not item.businesses or business in item.businesses}


def load_dataset(root: str | Path) -> Dataset:
    root = Path(root)
    paths = {name: root / name for name in
             ("intents.csv", "intent_examples.csv", "qa.csv", "documents.csv")}
    for file in paths.values():
        if not file.is_file():
            raise DatasetError(f"Missing input: {file}")
    qa_rows = read_csv(paths["qa.csv"], {"qa_key", "question", "answer", "source_doc", "source_page"})
    doc_rows = read_csv(paths["documents.csv"], {"title", "business", "file", "url"})
    qa = {}
    documents = {}
    for row in qa_rows:
        if not row["qa_key"] or row["qa_key"] in qa:
            raise DatasetError("Empty or duplicate qa_key")
        qa[row["qa_key"]] = row
    for row in doc_rows:
        if not row["title"] or row["title"] in documents:
            raise DatasetError("Empty or duplicate document title")
        documents[row["title"]] = row
    intents = {}
    for row in read_csv(paths["intents.csv"], {"intent_key", "name", "business", "target_type", "target"}):
        key, kind, target = row["intent_key"], row["target_type"], row["target"]
        if not key or key in intents:
            raise DatasetError("Empty or duplicate intent_key")
        if kind not in {"QA", "DOC", "SCREEN"}:
            raise DatasetError(f"{key}: unsupported target_type {kind}")
        if kind == "QA" and target not in qa:
            raise DatasetError(f"{key}: missing QA target {target}")
        if kind == "DOC" and target not in documents:
            raise DatasetError(f"{key}: missing document target {target}")
        if kind == "SCREEN" and (not target.startswith("/") or target.startswith("//")):
            raise DatasetError(f"{key}: screen target must be an internal path")
        intents[key] = Intent(key, row["name"], split_values(row["business"]), kind, target)
    examples = []
    seen = set()
    for row in read_csv(paths["intent_examples.csv"], {"intent_key", "example"}):
        key, text = row["intent_key"], row["example"]
        if key not in intents or not text:
            raise DatasetError("Example references unknown intent or has empty text")
        pair = (key, text)
        if pair in seen:
            raise DatasetError(f"Duplicate example for {key}")
        seen.add(pair)
        examples.append(Example(key, text))
    if not examples:
        raise DatasetError("No examples to index")
    warnings = []
    routed = {item.target for item in intents.values() if item.target_type == "QA"}
    for key in sorted(qa.keys() - routed):
        warnings.append(f"Unrouted QA: {key}; intent routing alone cannot return this answer")
    example_keys = {item.intent_key for item in examples}
    for key in sorted(intents.keys() - example_keys):
        warnings.append(f"Intent without examples: {key}")
    hashes = {name: hashlib.sha256(file.read_bytes()).hexdigest() for name, file in paths.items()}
    return Dataset(intents, examples, qa, documents, warnings, hashes)


def load_evaluation(file: str | Path, intent_keys: set[str]) -> list[dict[str, str]]:
    rows = read_csv(Path(file), {"question", "expected_intent"})
    valid = intent_keys | {"답 없음", "개인정보 경고"}
    for line, row in enumerate(rows, 2):
        if not row["question"] or row["expected_intent"] not in valid:
            raise DatasetError(f"Evaluation row {line}: empty question or unknown label")
    return rows
