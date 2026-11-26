"""SQLite knowledge snapshots; no model loading. Optional pypdf 6.21.4, BSD-3-Clause."""
from __future__ import annotations
from contextlib import contextmanager
from copy import deepcopy
from datetime import datetime, timezone
import hashlib
import json
import math
from pathlib import Path
import re
import shutil
import sqlite3
from urllib.parse import unquote, urlsplit
import uuid
from .dataset import read_csv
from .privacy import detect_privacy
from .retrieval_policy import CLARIFICATION_DEFAULTS
from .business_context import resolve_business_context


class KnowledgeError(ValueError):
    """Invalid knowledge or unsafe input; messages never contain input content."""


class RevisionConflict(KnowledgeError):
    """The published snapshot no longer matches the staged revision."""


_DEFAULTS = dict(answer_threshold=.92, no_answer_threshold=.88, minimum_margin=.04,
                 qa_min_score=.86, qa_min_margin=.025, document_min_score=.72,
                 chunk_tokens=384, chunk_overlap=40, screen_routes={}, **CLARIFICATION_DEFAULTS)
_ID = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,127}\Z")
_TABLES = {"intent": ("intents", "intent_key"), "example": ("examples", "id"),
           "qa": ("qa", "qa_key"), "document": ("documents", "id")}


def _now():
    return datetime.now(timezone.utc).isoformat(timespec="microseconds").replace("+00:00", "Z")


def _text(value, field, maximum=2000, empty=False):
    if not isinstance(value, str) or len(value) > maximum or "\x00" in value:
        raise KnowledgeError("Invalid " + field)
    if not empty and not value.strip():
        raise KnowledgeError("Empty " + field)
    return value


def _key(value):
    if not isinstance(value, str) or not _ID.fullmatch(value) or ".." in value:
        raise KnowledgeError("Invalid identifier")
    return value


def _scope(value):
    _text(value, "business", 1000, empty=True)
    parts = [p.strip() for p in value.split(";") if p.strip()]
    if len(set(parts)) != len(parts) or any(len(p) > 100 for p in parts):
        raise KnowledgeError("Invalid business scope")
    return set(parts)


def _reference_scope(child, source):
    child, source = _scope(child), _scope(source)
    if source and (not child or not child <= source):
        raise KnowledgeError("Reference crosses business scope")


def _filename(value):
    _text(value, "PDF filename", 240)
    if (unquote(value) != value or ".." in value or any(c in value for c in '/\\:\x00')
            or Path(value).name != value or not value.lower().endswith(".pdf")):
        raise KnowledgeError("Unsafe PDF filename")
    return value


def _internal_path(value):
    _text(value, "screen path", 1000)
    decoded = unquote(value)
    parsed = urlsplit(decoded)
    if (not decoded.startswith("/") or decoded.startswith("//") or "\\" in decoded
            or parsed.scheme or parsed.netloc or any(ord(c) < 32 for c in decoded)
            or any(p in {".", ".."} for p in parsed.path.split("/"))):
        raise KnowledgeError("Screen route must be an internal path")


def _json(value):
    try:
        return json.dumps(value, ensure_ascii=False, allow_nan=False, separators=(",", ":"))
    except (ValueError, TypeError, RecursionError):
        raise KnowledgeError("Value must be finite JSON") from None


def _safe_log(value):
    if isinstance(value, str) and detect_privacy(value):
        raise KnowledgeError("Personal information cannot be stored")
    if isinstance(value, dict):
        for key, item in value.items():
            _safe_log(key)
            _safe_log(item)
    elif isinstance(value, (list, tuple)):
        for item in value:
            _safe_log(item)


def extract_pdf(file: Path, max_pages=300) -> dict:
    """Extract embedded text only. Encrypted, invalid and excessive PDFs fail closed."""
    if type(max_pages) is not int or not 1 <= max_pages <= 10000:
        raise KnowledgeError("Invalid PDF page limit")
    try:
        from pypdf import PdfReader  # optional deployment pin: 6.21.4, BSD-3-Clause
    except ImportError:
        raise RuntimeError("PDF extraction requires pypdf==6.21.4 (BSD-3-Clause)") from None
    try:
        with Path(file).open("rb") as stream:
            if stream.read(5) != b"%PDF-":
                raise KnowledgeError("Invalid PDF")
            stream.seek(0)
            reader = PdfReader(stream, strict=True)
            if reader.is_encrypted:
                raise KnowledgeError("Encrypted PDF is not supported")
            count = len(reader.pages)
            if not 1 <= count <= max_pages:
                raise KnowledgeError("PDF page limit exceeded or empty PDF")
            pages = [{"page": i, "text": p.extract_text() or ""}
                     for i, p in enumerate(reader.pages, 1)]
            return {"page_count": count, "pages": pages,
                    "status": "ready" if any(p["text"].strip() for p in pages) else "no_text"}
    except KnowledgeError:
        raise
    except Exception:
        raise KnowledgeError("PDF could not be extracted") from None


class KnowledgeStore:
    extract_pdf = staticmethod(extract_pdf)

    def __init__(self, data_dir: Path, seed_dir: Path):
        self.data_dir, self.seed_dir = Path(data_dir), Path(seed_dir)
        self.data_dir.mkdir(parents=True, exist_ok=True, mode=0o777)
        self.uploads = self.data_dir / "uploads"
        self.uploads.mkdir(exist_ok=True, mode=0o777)
        if self.uploads.is_symlink() or not self.uploads.resolve().is_relative_to(self.data_dir.resolve()):
            raise KnowledgeError("Unsafe uploads directory")
        self._uploads_root = self.uploads.resolve()
        self.db_path = self.data_dir / "knowledge.sqlite3"
        if self.db_path.is_symlink():
            raise KnowledgeError("Unsafe database path")
        with self._connection() as conn:
            conn.executescript("""
                CREATE TABLE IF NOT EXISTS knowledge (
                    id INTEGER PRIMARY KEY CHECK(id=1), revision INTEGER NOT NULL, snapshot TEXT NOT NULL);
                CREATE TABLE IF NOT EXISTS questions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT NOT NULL,
                    business TEXT NOT NULL, question TEXT NOT NULL, result TEXT NOT NULL,
                    created_at TEXT NOT NULL, reported_no_answer INTEGER NOT NULL DEFAULT 0,
                    resolved INTEGER NOT NULL DEFAULT 0);
                CREATE TABLE IF NOT EXISTS audit (
                    id INTEGER PRIMARY KEY AUTOINCREMENT, actor TEXT NOT NULL,
                    operation TEXT NOT NULL, revision INTEGER, question_id INTEGER, created_at TEXT NOT NULL);
                CREATE INDEX IF NOT EXISTS questions_inbox ON questions(resolved,business);
                CREATE TABLE IF NOT EXISTS portal_businesses (
                    id INTEGER PRIMARY KEY, scope_key TEXT NOT NULL UNIQUE,
                    name TEXT NOT NULL, aliases TEXT NOT NULL);
            """)
            conn.execute("BEGIN IMMEDIATE")
            if conn.execute("SELECT 1 FROM knowledge WHERE id=1").fetchone() is None:
                data = self._bootstrap()
                self._validate(data)
                conn.execute("INSERT INTO knowledge VALUES(1,?,?)", (1, _json(data)))
                self._audit_row(conn, "system", "bootstrap", 1)

    @contextmanager
    def _connection(self):
        conn = sqlite3.connect(str(self.db_path), timeout=30)
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA foreign_keys=ON")
        conn.execute("PRAGMA busy_timeout=30000")
        try:
            yield conn
            conn.commit()
        except BaseException:
            conn.rollback()
            raise
        finally:
            conn.close()

    @staticmethod
    def _audit_row(conn, actor, operation, revision=None, question_id=None):
        _text(actor, "actor", 200)
        _text(operation, "operation", 200)
        _safe_log([actor, operation])
        conn.execute("INSERT INTO audit(actor,operation,revision,question_id,created_at) VALUES(?,?,?,?,?)",
                     (actor, operation, revision, question_id, _now()))

    def _bootstrap(self):
        root = self.seed_dir
        catalog = json.loads((root / "document_pages.json").read_text(encoding="utf-8-sig"))
        settings_file = root / "portal_settings.json"
        if not settings_file.is_file():
            settings_file = root / "mvp_settings.json"
        settings = deepcopy(_DEFAULTS)
        if settings_file.is_file():
            settings.update(json.loads(settings_file.read_text(encoding="utf-8-sig")))
        data = dict(revision=1, intents=[], examples=[], qa=[], documents=[], settings=settings)
        doc_rows = read_csv(root / "documents.csv", {"title", "business", "file", "url"})
        by_title = {d["title"]: d for d in doc_rows}
        if len(by_title) != len(doc_rows):
            raise KnowledgeError("Duplicate catalog title")
        registered = set()
        for item in catalog["documents"]:
            row = by_title.get(item["title"])
            if row is None or row["file"] != item["file"] or row["business"] != item["business"]:
                raise KnowledgeError("PDF catalog does not match CSV")
            name = _filename(item["file"])
            source = root / "documents" / name
            if source.is_symlink() or not source.resolve().is_relative_to((root / "documents").resolve()):
                raise KnowledgeError("Unsafe catalog PDF")
            destination = self.uploads / name
            if destination.is_symlink() or not source.is_file():
                raise KnowledgeError("Unsafe or missing catalog PDF")
            shutil.copyfile(source, destination)
            pages = [{"page": p["page"], "text": p["text"]}
                     for p in catalog["pages"] if p["doc_id"] == item["id"]]
            data["documents"].append(dict(item, pages=pages, active=True,
                status="ready" if any(p["text"].strip() for p in pages) else "no_text"))
            registered.add(item["id"])
        if any(p["doc_id"] not in registered for p in catalog["pages"]):
            raise KnowledgeError("Page references unknown document")
        documents = {d["title"]: d for d in data["documents"]}
        for row in read_csv(root / "qa.csv", {"qa_key", "question", "answer", "source_doc", "source_page"}):
            source = documents.get(row["source_doc"])
            if source is None:
                raise KnowledgeError("QA source is not a catalog PDF")
            data["qa"].append(dict(qa_key=row["qa_key"], business=row.get("business", ""),
                question=row["question"], answer=row["answer"], source_doc_id=source["id"],
                source_page=int(row["source_page"]), active=True))
        qas = {q["qa_key"]: q for q in data["qa"]}
        for row in read_csv(root / "intents.csv", {"intent_key", "name", "business", "target_type", "target"}):
            intent = dict(row, active=True, qa_keys=[])
            if row["target_type"] == "DOC":
                if row["target"] not in documents:
                    raise KnowledgeError("Unknown seed document target")
                source = documents[row["target"]]
                intent["target"] = source["id"]
                # Explicitly narrow legacy shared routes to their restricted source.
                if not intent["business"]:
                    intent["business"] = source["business"]
            elif row["target_type"] == "QA":
                routes = settings.get("qa_by_intent", {}).get(row["intent_key"], [row["target"]])
                intent["qa_keys"] = list(dict.fromkeys([row["target"]] + routes))
                if any(k not in qas for k in intent["qa_keys"]):
                    raise KnowledgeError("Unknown seed QA route")
                scopes = [_scope(qas[k]["business"]) for k in intent["qa_keys"]]
                if not intent["business"] and scopes and any(scopes):
                    restricted = [s for s in scopes if s]
                    intersection = set.intersection(*restricted)
                    if not intersection:
                        raise KnowledgeError("Incompatible seed route scopes")
                    intent["business"] = ";".join(sorted(intersection))
            data["intents"].append(intent)
        for row in read_csv(root / "intent_examples.csv", {"intent_key", "example"}):
            digest = hashlib.sha256((row["intent_key"] + "\0" + row["example"]).encode()).hexdigest()[:24]
            data["examples"].append(dict(id="example-" + digest, active=True, **row))
        return data

    def snapshot(self) -> dict:
        with self._connection() as conn:
            return json.loads(conn.execute("SELECT snapshot FROM knowledge WHERE id=1").fetchone()["snapshot"])

    def resolve_businesses(self, values, known_businesses=()):
        """Bind trusted IDs atomically, without rewriting snapshots or logs."""
        with self._connection() as conn:
            conn.execute("BEGIN IMMEDIATE")
            previous = {str(row["id"]): {"scope_key": row["scope_key"], "name": row["name"],
                                        "aliases": json.loads(row["aliases"])}
                        for row in conn.execute("SELECT * FROM portal_businesses")}
            labels, registry = resolve_business_context(values, previous, known_businesses)
            for ident, row in registry.items():
                if row != previous.get(ident):
                    conn.execute("""INSERT INTO portal_businesses(id,scope_key,name,aliases) VALUES(?,?,?,?)
                                    ON CONFLICT(id) DO UPDATE SET name=excluded.name,aliases=excluded.aliases""",
                                 (int(ident), row["scope_key"], row["name"], _json(row["aliases"])))
            return labels

    def _validate(self, data):
        if not isinstance(data, dict) or type(data.get("revision")) is not int or data["revision"] < 1:
            raise KnowledgeError("Invalid snapshot revision")
        _json(data)
        if self.uploads.is_symlink() or self.uploads.resolve() != self._uploads_root:
            raise KnowledgeError("Uploads directory changed unexpectedly")
        indexed = {}
        for plural, key in _TABLES.values():
            rows = data.get(plural)
            if not isinstance(rows, list) or len(rows) > 100000:
                raise KnowledgeError("Invalid knowledge collection")
            indexed[plural] = {}
            for row in rows:
                if not isinstance(row, dict):
                    raise KnowledgeError("Invalid knowledge row")
                ident = _key(row.get(key))
                if ident in indexed[plural]:
                    raise KnowledgeError("Duplicate identifier")
                if type(row.get("active")) is not bool:
                    raise KnowledgeError("active must be boolean")
                indexed[plural][ident] = row
        docs, qas, intents = indexed["documents"], indexed["qa"], indexed["intents"]
        files = set()
        for doc in docs.values():
            _text(doc.get("title"), "document title", 300)
            _scope(doc.get("business"))
            name = _filename(doc.get("file"))
            if name.casefold() in files:
                raise KnowledgeError("Duplicate PDF filename")
            files.add(name.casefold())
            file = self.uploads / name
            if file.is_symlink() or not file.resolve().is_relative_to(self.uploads.resolve()) or not file.is_file():
                raise KnowledgeError("PDF is not a registered upload")
            count = doc.get("page_count")
            if type(count) is not int or not 1 <= count <= 300:
                raise KnowledgeError("Invalid page count")
            if doc.get("status") not in {"ready", "no_text"}:
                raise KnowledgeError("Invalid document status")
            pages = doc.get("pages")
            if not isinstance(pages, list) or len(pages) != count:
                raise KnowledgeError("Document needs exactly one entry per page")
            seen = set()
            for page in pages:
                if not isinstance(page, dict) or type(page.get("page")) is not int or not 1 <= page["page"] <= count or page["page"] in seen:
                    raise KnowledgeError("Invalid document page")
                seen.add(page["page"])
                _text(page.get("text"), "page text", 1000000, empty=True)
            if (doc["status"] == "ready") != any(p["text"].strip() for p in pages):
                raise KnowledgeError("Document status disagrees with extracted text")
        for qa in qas.values():
            _scope(qa.get("business"))
            _text(qa.get("question"), "question", 4000)
            _text(qa.get("answer"), "answer", 50000)
            source = docs.get(_key(qa.get("source_doc_id")))
            if source is None:
                raise KnowledgeError("Unknown QA source")
            if type(qa.get("source_page")) is not int or not 1 <= qa["source_page"] <= source["page_count"]:
                raise KnowledgeError("QA source page is outside document")
            _reference_scope(qa["business"], source["business"])
        for intent in intents.values():
            _text(intent.get("name"), "intent name", 300)
            _scope(intent.get("business"))
            kind, routes = intent.get("target_type"), intent.get("qa_keys")
            if not isinstance(routes, list) or any(not isinstance(k, str) for k in routes) or len(set(routes)) != len(routes):
                raise KnowledgeError("Invalid QA routes")
            for route in routes:
                _key(route)
            if kind in {"QA", "DOC"}:
                _key(intent.get("target"))
            if kind == "QA":
                if intent.get("target") not in routes or not routes:
                    raise KnowledgeError("QA target must be in qa_keys")
                for key in routes:
                    source = qas.get(key)
                    if source is None:
                        raise KnowledgeError("Unknown QA route")
                    _reference_scope(intent["business"], source["business"])
            elif kind == "DOC":
                if routes or intent.get("target") not in docs:
                    raise KnowledgeError("Unknown document route")
                _reference_scope(intent["business"], docs[intent["target"]]["business"])
            elif kind == "SCREEN":
                if routes:
                    raise KnowledgeError("SCREEN cannot contain QA routes")
                _internal_path(intent.get("target"))
            else:
                raise KnowledgeError("Unsupported target type")
        pairs = set()
        for row in data["examples"]:
            _text(row.get("example"), "example", 4000)
            if _key(row.get("intent_key")) not in intents:
                raise KnowledgeError("Unknown example intent")
            pair = (row["intent_key"], " ".join(row["example"].split()).casefold())
            if pair in pairs:
                raise KnowledgeError("Duplicate example pair")
            pairs.add(pair)
        settings = data.get("settings")
        if not isinstance(settings, dict):
            raise KnowledgeError("Invalid settings")
        for key in ("answer_threshold", "no_answer_threshold", "minimum_margin", "qa_min_score", "qa_min_margin", "document_min_score"):
            value = settings.get(key)
            if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value) or not 0 <= value <= 1:
                raise KnowledgeError("Invalid threshold")
        for key in CLARIFICATION_DEFAULTS:
            if key in settings:
                value = settings[key]
                if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value) or not 0 <= value <= 1:
                    raise KnowledgeError("Invalid clarification threshold")
        if settings["answer_threshold"] < settings["no_answer_threshold"]:
            raise KnowledgeError("Answer threshold must not be below no-answer threshold")
        budget, overlap = settings.get("chunk_tokens"), settings.get("chunk_overlap")
        if type(budget) is not int or not 16 <= budget <= 512 or type(overlap) is not int or not 0 <= overlap < budget:
            raise KnowledgeError("Invalid chunk settings")
        routes = settings.get("screen_routes")
        if not isinstance(routes, dict):
            raise KnowledgeError("Invalid screen routes")
        for key, route in routes.items():
            _internal_path(key)
            _internal_path(route)

    def prepare_change(self, kind: str, payload: dict) -> dict:
        if not isinstance(payload, dict) or kind not in {*_TABLES, "settings"}:
            raise KnowledgeError("Unknown change kind or invalid payload")
        data, payload = self.snapshot(), deepcopy(payload)
        _json(payload)
        if kind == "settings":
            if set(payload) - set(_DEFAULTS):
                raise KnowledgeError("Unsupported setting")
            data["settings"].update(payload)
        else:
            plural, key = _TABLES[kind]
            ident = payload[key] if key in payload else ("QA-" if kind == "qa" else kind + "-") + uuid.uuid4().hex[:24]
            _key(ident)
            old = next((r for r in data[plural] if r[key] == ident), None)
            defaults = {"active": True}
            if kind != "example":
                defaults["business"] = ""
            if kind == "intent":
                defaults["qa_keys"] = []
            row = dict(old or defaults)
            intent_keys = payload.pop("intent_keys", []) if kind == "qa" else []
            add_example = payload.pop("add_example", True) if kind == "qa" else False
            create_intent = kind == "qa" and "new_intent_name" in payload
            new_name = payload.pop("new_intent_name") if create_intent else None
            if create_intent:
                _text(new_name, "new intent name", 300)
            if type(add_example) is not bool or not isinstance(intent_keys, list) or any(not isinstance(k, str) for k in intent_keys) or len(set(intent_keys)) != len(intent_keys):
                raise KnowledgeError("Invalid QA attachment options")
            row.update(payload)
            row[key] = ident
            if kind == "intent" and row.get("target_type") == "QA" and "qa_keys" not in payload:
                row["qa_keys"] = list(dict.fromkeys([row.get("target")] + row.get("qa_keys", [])))
            if old is None:
                data[plural].append(row)
            else:
                data[plural][data[plural].index(old)] = row
            if kind == "qa":
                if create_intent:
                    new_key = "intent-" + uuid.uuid4().hex[:24]
                    data["intents"].append(dict(intent_key=new_key, name=new_name.strip(),
                        business=row.get("business", ""), target_type="QA", target=ident,
                        qa_keys=[ident], active=row.get("active", True)))
                    intent_keys.append(new_key)
                for intent_key in intent_keys:
                    intent = next((i for i in data["intents"] if i["intent_key"] == intent_key), None)
                    if intent is None or intent["target_type"] != "QA":
                        raise KnowledgeError("Only existing QA intents accept QA attachments")
                    _reference_scope(intent["business"], row.get("business", ""))
                    if ident not in intent["qa_keys"]:
                        intent["qa_keys"].append(ident)
                    if add_example:
                        normalized = " ".join(row.get("question", "").split()).casefold()
                        match = next((e for e in data["examples"] if e["intent_key"] == intent_key and " ".join(e["example"].split()).casefold() == normalized), None)
                        if match:
                            match["active"] = True
                        else:
                            data["examples"].append(dict(id="example-" + uuid.uuid4().hex[:24],
                                intent_key=intent_key, example=row.get("question"), active=True))
        data["revision"] += 1
        self._validate(data)
        return data

    def commit_change(self, candidate, expected_revision: int, actor: str, operation: str) -> dict:
        candidate = deepcopy(candidate)
        self._validate(candidate)
        if type(expected_revision) is not int or candidate["revision"] != expected_revision + 1:
            raise RevisionConflict("Candidate revision does not follow expected revision")
        encoded = _json(candidate)
        with self._connection() as conn:
            conn.execute("BEGIN IMMEDIATE")
            changed = conn.execute("UPDATE knowledge SET revision=?,snapshot=? WHERE id=1 AND revision=?",
                                   (candidate["revision"], encoded, expected_revision)).rowcount
            if changed != 1:
                raise RevisionConflict("Knowledge changed; prepare the change again")
            self._audit_row(conn, actor, operation, candidate["revision"])
        return deepcopy(candidate)

    def log_question(self, user_id, business, question, result) -> int:
        _text(user_id, "user ID", 200)
        _text(business, "business", 100)
        if ";" in business:
            raise KnowledgeError("A question belongs to one active business")
        _text(question, "question", 4000)
        if not isinstance(result, dict):
            raise KnowledgeError("Invalid result")
        _safe_log([user_id, business, question, result])
        encoded = _json(result)
        with self._connection() as conn:
            cursor = conn.execute("INSERT INTO questions(user_id,business,question,result,created_at) VALUES(?,?,?,?,?)",
                                  (user_id, business, question, encoded, _now()))
            return cursor.lastrowid

    @staticmethod
    def _question(row):
        if row is None:
            return None
        result = dict(row)
        result["result"] = json.loads(result["result"])
        result["reported_no_answer"] = bool(result["reported_no_answer"])
        result["resolved"] = bool(result["resolved"])
        return result

    def get_question(self, log_id, user_id=None) -> dict | None:
        with self._connection() as conn:
            sql, args = "SELECT * FROM questions WHERE id=?", [log_id]
            if user_id is not None:
                sql += " AND user_id=?"
                args.append(user_id)
            return self._question(conn.execute(sql, args).fetchone())

    def update_question(self, log_id, user_id, result):
        if not isinstance(result, dict):
            raise KnowledgeError("Invalid result")
        _safe_log(result)
        encoded = _json(result)
        with self._connection() as conn:
            if conn.execute("UPDATE questions SET result=? WHERE id=? AND user_id=?",
                            (encoded, log_id, user_id)).rowcount != 1:
                raise PermissionError("Question is unavailable to this user")

    def report_no_answer(self, log_id, user_id):
        with self._connection() as conn:
            if conn.execute("UPDATE questions SET reported_no_answer=1 WHERE id=? AND user_id=?",
                            (log_id, user_id)).rowcount != 1:
                raise PermissionError("Question is unavailable to this user")

    def inbox(self, businesses: list[str]) -> list[dict]:
        if not isinstance(businesses, list) or any(not isinstance(b, str) for b in businesses):
            raise KnowledgeError("Invalid inbox businesses")
        if not businesses:
            return []
        with self._connection() as conn:
            placeholders = ",".join("?" for _ in businesses)
            rows = conn.execute("SELECT * FROM questions WHERE resolved=0 AND business IN (" + placeholders + ") ORDER BY id DESC", businesses).fetchall()
            questions = [self._question(r) for r in rows]
            return [q for q in questions if q["reported_no_answer"] or q["result"].get("kind") == "no_answer"]

    def resolve_question(self, log_id, actor):
        with self._connection() as conn:
            conn.execute("BEGIN IMMEDIATE")
            row = conn.execute("SELECT resolved FROM questions WHERE id=?", (log_id,)).fetchone()
            if row is None:
                raise KnowledgeError("Unknown question")
            if not row["resolved"]:
                conn.execute("UPDATE questions SET resolved=1 WHERE id=?", (log_id,))
                self._audit_row(conn, actor, "resolve_question", question_id=log_id)

    def audit(self, limit=100) -> list[dict]:
        if type(limit) is not int or not 1 <= limit <= 1000:
            raise KnowledgeError("Audit limit must be between 1 and 1000")
        with self._connection() as conn:
            return [dict(row) for row in conn.execute("SELECT * FROM audit ORDER BY id DESC LIMIT ?", (limit,))]

    def document_path(self, doc_id) -> Path | None:
        if (not isinstance(doc_id, str) or not _ID.fullmatch(doc_id) or ".." in doc_id
                or self.uploads.is_symlink() or self.uploads.resolve() != self._uploads_root):
            return None
        doc = next((d for d in self.snapshot()["documents"] if d["id"] == doc_id and d["active"]), None)
        if doc is None:
            return None
        try:
            file = self.uploads / _filename(doc["file"])
            if file.is_symlink() or not file.resolve().is_relative_to(self.uploads.resolve()) or not file.is_file():
                return None
            return file.resolve()
        except (KnowledgeError, OSError):
            return None
