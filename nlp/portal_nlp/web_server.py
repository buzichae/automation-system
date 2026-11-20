"""Same-origin, loopback HTTP adapter for the immutable semantic engine.

Portal mode is a backend-to-backend API: a trusted portal backend supplies both
its service Bearer token and the base64url UTF-8 JSON X-Portal-Context header.
The browser must never receive that token. Demo identities are explicitly test
accounts, not an implementation of Google login.
"""
from __future__ import annotations

import argparse
import base64
import binascii
from concurrent.futures import ThreadPoolExecutor
from copy import deepcopy
from email import policy
from email.parser import BytesParser
import hmac
from http import HTTPStatus
from http.cookies import SimpleCookie, CookieError
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import re
import secrets
import sys
import threading
import time
from urllib.parse import parse_qs, unquote, urlsplit
import uuid

from .privacy import detect_privacy, safe_question
from .retrieval_policy import CLARIFICATION_DEFAULTS
from .business_context import (BusinessContextConflict, InvalidBusinessContext,
                               display_businesses)

E5_REVISION = "614241f622f53c4eeff9890bdc4f31cfecc418b3"
MAX_JSON = 64 * 1024
MAX_PDF = 16 * 1024 * 1024
MAX_MULTIPART = MAX_PDF + 64 * 1024
COOKIE = "portal_nlp_demo"
SESSION_SECONDS = 12 * 60 * 60
ROLES = {"admin", "member", "leader"}


class APIError(Exception):
    def __init__(self, status=400, code="invalid_request", message="요청을 확인해 주세요."):
        self.status, self.code, self.message = status, code, message
        super().__init__(code)


def _object(pairs):
    value = {}
    for key, item in pairs:
        if key in value:
            raise ValueError("duplicate field")
        value[key] = item
    return value


def _json(raw):
    return json.loads(raw, object_pairs_hook=_object,
                      parse_constant=lambda _: (_ for _ in ()).throw(ValueError("nonfinite")))


def _text(value, limit=256, empty=False):
    if not isinstance(value, str) or len(value) > limit or (not empty and not value.strip()):
        raise APIError()
    if any(ord(ch) < 32 or ord(ch) == 127 for ch in value):
        raise APIError()
    return value


def _list(value, limit=128):
    if not isinstance(value, list) or len(value) > limit:
        raise APIError()
    return list(dict.fromkeys(_text(item) for item in value))


def _businesses(value):
    if not isinstance(value, str):
        raise APIError()
    return {piece.strip() for piece in value.split(";") if piece.strip()}


def _scope(row, businesses):
    return bool(row.get("active", True)) and (not _businesses(row.get("business", "")) or
                                               bool(_businesses(row.get("business", "")) & set(businesses)))


def _known_businesses(data):
    result = set()
    configured = data.get("settings", {}).get("businesses", [])
    if isinstance(configured, dict):
        result.update(str(key) for key in configured if str(key).strip())
    elif isinstance(configured, list):
        for item in configured:
            if isinstance(item, str) and item.strip():
                result.add(item)
            elif isinstance(item, dict) and isinstance(item.get("name"), str):
                result.add(item["name"])
    for collection in ("intents", "qa", "documents"):
        for row in data.get(collection, []):
            result.update(_businesses(row.get("business", "")))
    # An explicitly empty catalog is an empty operating installation, not a
    # tenant named "공통". A phantom tenant would block its first admin upload.
    if not result and configured == [] and "businesses" in data.get("settings", {}):
        return []
    return sorted(result) or ["공통"]


def _allowed_hosts(port, configured=None):
    """Explicit DNS/IP names only; never wildcard, scheme, path or userinfo."""
    configured = os.environ.get("NLP_ALLOWED_HOSTS", "127.0.0.1,localhost") if configured is None else configured
    names = {"127.0.0.1", "localhost"}
    for item in configured.split(","):
        name = item.strip().lower()
        if not name or len(name) > 253 or any(not re.fullmatch(r"[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?", label)
                                              for label in name.split(".")):
            raise ValueError("invalid NLP_ALLOWED_HOSTS hostname")
        names.add(name)
    result = {f"{name}:{port}" for name in names}
    if port == 80:
        result.update(names)
    return result


def _public_user(user):
    return {key: deepcopy(user[key]) for key in ("id", "name", "role", "businesses")}


def _privacy_result(revision):
    return {"kind": "privacy_warning", "question": "[개인정보 패턴 감지: 질문 원문 미저장]",
            "message": "개인정보를 제외하고 다시 질문해 주세요.", "trace": [],
            "elapsed_ms": 0, "revision": revision, "answer_generated": False, "log_id": None}


class Application:
    """One runtime, one published immutable engine, and serialized update jobs."""
    def __init__(self, store, runtime, *, auth_mode="portal", service_token=None,
                 seed_dir=None, web_dir=None, engine_factory=None, model=None, data_dir=None):
        if auth_mode not in {"demo", "portal"}:
            raise ValueError("unsupported authentication mode")
        if auth_mode == "portal" and (not isinstance(service_token, str) or not service_token.strip()):
            raise ValueError("NLP_SERVICE_TOKEN is required in portal mode")
        if engine_factory is None:
            from .engine import PortalEngine
            engine_factory = PortalEngine
        self.store, self.runtime, self.engine_factory = store, runtime, engine_factory
        self.engine = engine_factory(runtime, store.snapshot())
        self.auth_mode, self._service_token = auth_mode, service_token
        self.seed_dir = Path(seed_dir) if seed_dir else None
        self.data_dir = Path(data_dir) if data_dir is not None else None
        self.web_dir = Path(web_dir) if web_dir else Path(__file__).with_name("web")
        self.model = str(model or getattr(runtime, "model_id", "local-semantic-model"))
        self.lock = threading.RLock()
        self.update_lock = threading.Lock()
        self.question_lock = threading.RLock()
        self.jobs = {}
        self.sessions = {}
        self.executor = ThreadPoolExecutor(max_workers=1, thread_name_prefix="knowledge-update")
        self.closed = False
        businesses = _known_businesses(self.engine.data)
        self.demo_users = [{"id": "demo-admin", "name": "테스트 관리자", "role": "admin",
                            "businesses": businesses}]
        for index, business in enumerate(businesses, 1):
            for role, label in (("member", "구성원"), ("leader", "리더")):
                self.demo_users.append({"id": f"demo-{role}-{index}",
                                       "name": f"테스트 {label} · {business}",
                                       "role": role, "businesses": [business]})

    def close(self):
        # Exclude new submissions, but never hold the job lock while joining:
        # running jobs need it to publish their final state.
        with self.lock:
            self.closed = True
        self.executor.shutdown(wait=True, cancel_futures=False)
        with self.lock:
            self.sessions.clear()

    def context(self, handler):
        if self.auth_mode == "demo":
            session = self.cookie(handler)
            with self.lock:
                entry = self.sessions.get(session)
                if entry and entry[1] > time.monotonic():
                    return deepcopy(entry[0])
                self.sessions.pop(session, None)
            raise APIError(401, "authentication_required", "로그인이 필요합니다.")
        authorization = handler.headers.get_all("Authorization", [])
        context = handler.headers.get_all("X-Portal-Context", [])
        if len(authorization) != 1 or len(context) != 1:
            raise APIError(401, "authentication_required", "인증이 필요합니다.")
        supplied = authorization[0]
        if not supplied.startswith("Bearer ") or not hmac.compare_digest(
                supplied[7:].encode("utf-8"), self._service_token.encode("utf-8")):
            raise APIError(401, "authentication_required", "인증이 필요합니다.")
        encoded = context[0]
        if len(encoded) > 16384 or not re.fullmatch(r"[A-Za-z0-9_-]+={0,2}", encoded):
            raise APIError(401, "invalid_context", "인증 정보를 확인해 주세요.")
        try:
            data = _json(base64.b64decode(encoded + "=" * (-len(encoded) % 4),
                                         altchars=b"-_", validate=True).decode("utf-8"))
            if not isinstance(data, dict):
                raise APIError()
            user = {"id": _text(data.get("id"), limit=200), "name": _text(data.get("name", data.get("id"))),
                    "role": data.get("role")}
            if user["role"] not in ROLES:
                raise APIError()
            for key in ("allowed_doc_ids", "allowed_intent_keys"):
                if key in data:
                    user[key] = _list(data[key], limit=2048)
            labels = self.store.resolve_businesses(data.get("businesses"), _known_businesses(self.engine.data))
            user["businesses"] = list(labels)
            user["_business_labels"] = labels
            handler._business_labels = labels
            return user
        except BusinessContextConflict:
            raise APIError(409, "business_context_conflict", "사업 정보 연결을 확인해 주세요.") from None
        except InvalidBusinessContext:
            raise APIError(401, "invalid_context", "인증 정보를 확인해 주세요.") from None
        except (ValueError, TypeError, UnicodeError, binascii.Error, APIError, RecursionError):
            raise APIError(401, "invalid_context", "인증 정보를 확인해 주세요.") from None

    @staticmethod
    def cookie(handler):
        try:
            cookies = SimpleCookie()
            cookies.load(handler.headers.get("Cookie", ""))
            return cookies[COOKIE].value if COOKIE in cookies else ""
        except CookieError:
            return ""

    def login(self, handler, user_id):
        user = next((item for item in self.demo_users if item["id"] == user_id), None)
        if not user:
            raise APIError(401, "unknown_demo_user", "테스트 계정을 선택해 주세요.")
        token = secrets.token_urlsafe(32)
        with self.lock:
            self.sessions.pop(self.cookie(handler), None)
            now = time.monotonic()
            self.sessions = {key: value for key, value in self.sessions.items() if value[1] > now}
            self.sessions[token] = (deepcopy(user), now + SESSION_SECONDS)
        return user, token

    @staticmethod
    def admin(user):
        if user["role"] != "admin":
            raise APIError(403, "forbidden", "관리자 권한이 필요합니다.")

    @staticmethod
    def question_history(user):
        # Historical raw text has no document/intent provenance. Even explicit
        # full lists cannot prove that the original question was in scope.
        if any(key in user for key in ("allowed_doc_ids", "allowed_intent_keys")):
            raise APIError(403, "forbidden", "질문 기록 접근 권한이 없습니다.")

    @staticmethod
    def business(user, value):
        value = _text(value, limit=100)
        if ";" in value:
            raise APIError()
        labels = user.get("_business_labels", {business: business for business in user["businesses"]})
        scopes = [scope for scope in user["businesses"] if labels.get(scope) == value]
        if len(scopes) != 1:
            raise APIError(403, "forbidden", "접근할 수 없는 사업입니다.")
        return scopes[0]

    def change_payload(self, user, kind, payload):
        payload = deepcopy(payload)
        if kind != "settings" and "business" in payload:
            value = _text(payload["business"], limit=1000, empty=True)
            payload["business"] = ";".join(self.business(user, part.strip())
                                           for part in value.split(";") if part.strip())
        return payload

    @staticmethod
    def engine_scope(user):
        return {key: set(user[key]) if key in user else None
                for key in ("allowed_doc_ids", "allowed_intent_keys")}

    def visible_snapshot(self, user):
        engine = self.engine
        data = deepcopy(engine.data)
        allowed_docs = {item["id"] for business in user["businesses"]
                        for item in engine.allowed_documents(business,
                            allowed_doc_ids=self.engine_scope(user)["allowed_doc_ids"])}
        intents = [row for row in data.get("intents", []) if _scope(row, user["businesses"])
                   and ("allowed_intent_keys" not in user or row["intent_key"] in user["allowed_intent_keys"])
                   and (row.get("target_type") != "DOC" or row.get("target") in allowed_docs)]
        intent_ids = {row["intent_key"] for row in intents}
        qa_ids = {key for row in intents for key in row.get("qa_keys", [])}
        qa_ids.update(row.get("target") for row in intents if row.get("target_type") == "QA")
        qa = [row for row in data.get("qa", []) if _scope(row, user["businesses"])
              and ("allowed_intent_keys" not in user or row["qa_key"] in qa_ids)
              and (not row.get("source_doc_id") or row["source_doc_id"] in allowed_docs)]
        qa_visible = {row["qa_key"] for row in qa}
        for row in intents:
            if "qa_keys" in row:
                row["qa_keys"] = [key for key in row["qa_keys"] if key in qa_visible]
            if row.get("target_type") == "QA" and row.get("target") not in qa_visible:
                row["target"] = ""
        intents = [row for row in intents if row.get("target_type") != "QA"
                   or row.get("target") in qa_visible
                   or any(key in qa_visible for key in row.get("qa_keys", []))]
        intent_ids = {row["intent_key"] for row in intents}
        # Settings can contain business catalogs and old routing maps. Do not leak
        # arbitrary configuration from another tenant via the admin snapshot.
        safe_settings = {key: value for key, value in data.get("settings", {}).items()
                         if key in {"answer_threshold", "no_answer_threshold", "minimum_margin",
                                    "qa_min_score", "qa_min_margin", "document_min_score",
                                    "chunk_tokens", "chunk_overlap", "screen_routes", *CLARIFICATION_DEFAULTS}}
        routes = safe_settings.get("screen_routes", {})
        safe_settings["screen_routes"] = {target: value for target, value in routes.items()
                                           if target in {row.get("target") for row in intents
                                                         if row.get("target_type") == "SCREEN"}}
        return {"revision": engine.revision, "intents": intents, "qa": qa,
                "examples": [row for row in data.get("examples", [])
                             if row.get("active", True) and row["intent_key"] in intent_ids],
                "documents": [{key: value for key, value in row.items() if key != "file"}
                              for row in data.get("documents", []) if row["id"] in allowed_docs],
                "settings": safe_settings}

    def authorize_change(self, user, kind, payload):
        self.admin(user)
        data = self.engine.data
        all_scope = set(_known_businesses(data)) <= set(user["businesses"])
        if kind == "qa" and "new_intent_name" in payload:
            _text(payload["new_intent_name"], limit=300)
            if "allowed_intent_keys" in user:
                raise APIError(403, "forbidden", "새 분류 생성 권한이 없습니다.")
        if kind == "settings":
            if not all_scope or any(key in user for key in ("allowed_doc_ids", "allowed_intent_keys")):
                raise APIError(403, "forbidden", "설정 변경 권한이 없습니다.")
            allowed = {"answer_threshold", "no_answer_threshold", "minimum_margin", "qa_min_score",
                       "qa_min_margin", "document_min_score", "chunk_tokens", "chunk_overlap", *CLARIFICATION_DEFAULTS}
            if not payload or set(payload) - allowed:
                raise APIError()
            return
        collections = {"intent": ("intents", "intent_key"), "example": ("examples", "id"),
                       "qa": ("qa", "qa_key"), "document": ("documents", "id")}
        collection, id_key = collections[kind]
        existing = next((row for row in data.get(collection, []) if row.get(id_key) == payload.get(id_key)
                         and payload.get(id_key)), None)
        visible = self.visible_snapshot(user)
        if existing and not any(row.get(id_key) == existing[id_key] for row in visible[collection]):
            raise APIError(403, "forbidden", "변경 권한이 없습니다.")
        if kind == "example":
            intent = payload.get("intent_key", (existing or {}).get("intent_key"))
            parent = next((row for row in data.get("intents", []) if row["intent_key"] == intent), None)
            if not parent:
                raise APIError()
            rows = [parent]
            if existing:
                old_parent = next((row for row in data.get("intents", [])
                                   if row["intent_key"] == existing["intent_key"]), None)
                if old_parent:
                    rows.append(old_parent)
        else:
            rows = ([existing] if existing else []) + [{"business": payload.get("business", (existing or {}).get("business", ""))}]
        for row in rows:
            business_set = _businesses(row.get("business", ""))
            if (not business_set and not all_scope) or not business_set <= set(user["businesses"]):
                raise APIError(403, "forbidden", "변경 권한이 없습니다.")
        visible_intents = {row["intent_key"] for row in visible["intents"]}
        intent_keys = payload.get("intent_keys", [])
        if not isinstance(intent_keys, list):
            raise APIError()
        for key in intent_keys:
            _text(key)
            parent = next((row for row in visible["intents"] if row["intent_key"] == key), None)
            if not parent:
                raise APIError(403, "forbidden", "변경 권한이 없습니다.")
            parent_businesses = _businesses(parent.get("business", ""))
            if (not parent_businesses and not all_scope) or not parent_businesses <= set(user["businesses"]):
                raise APIError(403, "forbidden", "변경 권한이 없습니다.")
        if kind == "intent" and "allowed_intent_keys" in user and payload.get("intent_key") not in user["allowed_intent_keys"]:
            raise APIError(403, "forbidden", "변경 권한이 없습니다.")
        if kind == "example" and payload.get("intent_key", (existing or {}).get("intent_key")) not in visible_intents:
            raise APIError(403, "forbidden", "변경 권한이 없습니다.")
        if kind == "document" and "allowed_doc_ids" in user and payload.get("id") not in user["allowed_doc_ids"]:
            raise APIError(403, "forbidden", "변경 권한이 없습니다.")
        source = payload.get("source_doc_id", (existing or {}).get("source_doc_id"))
        if source and source not in {row["id"] for row in visible["documents"]}:
            raise APIError(403, "forbidden", "변경 권한이 없습니다.")
        if kind == "intent":
            if "qa_keys" in payload and not isinstance(payload["qa_keys"], list):
                raise APIError()
            if payload.get("target_type", (existing or {}).get("target_type")) == "QA":
                target = payload.get("target", (existing or {}).get("target"))
                if target and target not in {r["qa_key"] for r in visible["qa"]}:
                    raise APIError(403, "forbidden", "변경 권한이 없습니다.")
            if payload.get("target_type", (existing or {}).get("target_type")) == "DOC":
                if payload.get("target", (existing or {}).get("target")) not in {r["id"] for r in visible["documents"]}:
                    raise APIError(403, "forbidden", "변경 권한이 없습니다.")
            if any(key not in {r["qa_key"] for r in visible["qa"]} for key in payload.get("qa_keys", [])):
                raise APIError(403, "forbidden", "변경 권한이 없습니다.")

    def authorize_candidate(self, user, previous, candidate):
        """Recheck generated/attached rows after prepare, before build or commit.

        A QA edit can create intents/examples or modify existing intent routes;
        authorizing only the submitted QA row would miss those side effects.
        """
        self.admin(user)
        permitted = set(user["businesses"])
        all_scope = set(_known_businesses(previous)) <= permitted
        doc_ids = set(user["allowed_doc_ids"]) if "allowed_doc_ids" in user else None
        intent_ids = set(user["allowed_intent_keys"]) if "allowed_intent_keys" in user else None

        def check_business(row):
            businesses = _businesses(row.get("business", ""))
            if (not businesses and not all_scope) or not businesses <= permitted:
                raise APIError(403, "forbidden", "변경 권한이 없습니다.")

        for collection, key in (("intents", "intent_key"), ("examples", "id"),
                                ("qa", "qa_key"), ("documents", "id")):
            before = {row[key]: row for row in previous.get(collection, [])}
            after = {row[key]: row for row in candidate.get(collection, [])}
            for identifier in before.keys() | after.keys():
                if before.get(identifier) == after.get(identifier):
                    continue
                for row, data in ((before.get(identifier), previous), (after.get(identifier), candidate)):
                    if row is None:
                        continue
                    if collection == "examples":
                        parent = next((item for item in data["intents"] if item["intent_key"] == row["intent_key"]), None)
                        if parent is None or (intent_ids is not None and parent["intent_key"] not in intent_ids):
                            raise APIError(403, "forbidden", "변경 권한이 없습니다.")
                        check_business(parent)
                        continue
                    check_business(row)
                    if collection == "documents" and doc_ids is not None and identifier not in doc_ids:
                        raise APIError(403, "forbidden", "변경 권한이 없습니다.")
                    if collection == "qa":
                        if row.get("source_doc_id") and doc_ids is not None and row["source_doc_id"] not in doc_ids:
                            raise APIError(403, "forbidden", "변경 권한이 없습니다.")
                        if intent_ids is not None and not any(item["intent_key"] in intent_ids and
                                (identifier in item.get("qa_keys", []) or
                                 (item.get("target_type") == "QA" and item.get("target") == identifier))
                                for item in data["intents"]):
                            raise APIError(403, "forbidden", "변경 권한이 없습니다.")
                    if collection == "intents":
                        if intent_ids is not None and identifier not in intent_ids:
                            raise APIError(403, "forbidden", "변경 권한이 없습니다.")
                        if row.get("target_type") == "DOC" and doc_ids is not None and row.get("target") not in doc_ids:
                            raise APIError(403, "forbidden", "변경 권한이 없습니다.")
        if previous.get("settings", {}) != candidate.get("settings", {}):
            changed = {key: value for key, value in candidate.get("settings", {}).items()
                       if previous.get("settings", {}).get(key) != value}
            self.authorize_change(user, "settings", changed)

    def submit(self, user, kind, payload, upload=None):
        job_id = uuid.uuid4().hex
        try:
            self.authorize_change(user, kind, payload)
            # Queue insertion and executor acceptance are atomic with close().
            with self.lock:
                if self.closed:
                    raise RuntimeError("application closed")
                self.jobs[job_id] = {"id": job_id, "status": "queued", "message": "변경 대기 중입니다.",
                                     "_owner": user["id"], "_businesses": list(user["businesses"])}
                try:
                    self.executor.submit(self._run_job, job_id, deepcopy(user), kind, deepcopy(payload), upload)
                except Exception:
                    self.jobs.pop(job_id, None)
                    raise
        except Exception as error:
            if upload:
                Path(upload).unlink(missing_ok=True)
            if isinstance(error, APIError):
                raise
            raise APIError(503, "unavailable", "변경을 시작할 수 없습니다.") from None
        return job_id

    def _run_job(self, job_id, user, kind, payload, upload):
        succeeded = False
        try:
            with self.update_lock:
                with self.lock:
                    self.jobs[job_id].update(status="running", message="검색 자료를 반영하고 있습니다.")
                self.authorize_change(user, kind, payload)
                if upload:
                    from .knowledge import extract_pdf
                    payload.update(extract_pdf(Path(upload), max_pages=300))
                old = self.engine
                # Compare persisted state, not the engine's effective settings:
                # optional defaults and score clamps are not administrator edits.
                previous = self.store.snapshot()
                candidate = self.store.prepare_change(kind, payload)
                self.authorize_candidate(user, previous, candidate)
                new_engine = self.engine_factory(self.runtime, candidate)
                self.store.commit_change(candidate, expected_revision=old.revision,
                                         actor=user["id"], operation=kind)
                with self.lock:
                    self.engine = new_engine
                    succeeded = True
                    self.jobs[job_id].update(status="done", message="검색에 반영했습니다.", revision=new_engine.revision)
        except Exception:
            with self.lock:
                self.jobs[job_id].update(status="error", message="변경하지 못했습니다. 입력 자료를 확인해 주세요.",
                                         error={"code": "update_failed", "message": "변경하지 못했습니다."})
        finally:
            if upload and not succeeded:
                Path(upload).unlink(missing_ok=True)


class PortalHTTPServer(ThreadingHTTPServer):
    # ThreadingMixIn joins non-daemon handlers before Application.close().
    daemon_threads = False
    block_on_close = True
    allow_reuse_address = True

    def handle_error(self, request, client_address):
        # The default implementation prints exceptions including request data.
        pass

    def server_close(self):
        super().server_close()
        if hasattr(self, "application"):
            self.application.close()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "PortalNLP"
    sys_version = ""

    @property
    def app(self):
        return self.server.application

    def log_message(self, format, *args):
        pass

    def send_error(self, code, message=None, explain=None):
        self.close_connection = True
        self.respond(code, {"error": {"code": "http_error", "message": "요청을 처리할 수 없습니다."}})

    def _security(self):
        hosts = self.headers.get_all("Host", [])
        if len(hosts) != 1 or hosts[0].lower() not in self.server.allowed_hosts:
            raise APIError(403, "invalid_host", "허용되지 않은 요청입니다.")
        origins = self.headers.get_all("Origin", [])
        if len(origins) > 1 or (origins and origins[0] != "http://" + hosts[0]):
            raise APIError(403, "invalid_origin", "허용되지 않은 요청입니다.")
        if self.headers.get("Sec-Fetch-Site") == "cross-site":
            raise APIError(403, "invalid_origin", "허용되지 않은 요청입니다.")
        if self.headers.get_all("Transfer-Encoding"):
            raise APIError(400)
        lengths = self.headers.get_all("Content-Length", [])
        if len(lengths) > 1 or (lengths and not re.fullmatch(r"[0-9]{1,10}", lengths[0])):
            raise APIError()

    def _headers(self, status, content_type, length, extra=None, pdf=False):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(length))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Referrer-Policy", "no-referrer")
        self.send_header("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; "
                         "img-src 'self' data:; connect-src 'self'; frame-src 'self'; object-src 'none'; "
                         "base-uri 'none'; form-action 'self'; frame-ancestors " + ("'self'" if pdf else "'none'"))
        if not pdf:
            self.send_header("X-Frame-Options", "DENY")
        else:
            self.send_header("X-Frame-Options", "SAMEORIGIN")
        if self.close_connection:
            self.send_header("Connection", "close")
        for key, value in (extra or {}).items():
            self.send_header(key, value)
        self.end_headers()

    def respond(self, status, value, extra=None):
        value = display_businesses(value, getattr(self, "_business_labels", {}))
        data = json.dumps(value, ensure_ascii=False, allow_nan=False, separators=(",", ":")).encode("utf-8")
        self._headers(status, "application/json; charset=utf-8", len(data), extra)
        if self.command != "HEAD":
            self.wfile.write(data)

    def _body(self, maximum=MAX_JSON):
        length = self.headers.get("Content-Length")
        if length is None:
            raise APIError(411, "length_required", "요청 길이가 필요합니다.")
        size = int(length)
        if size > maximum:
            raise APIError(413, "too_large", "허용 크기를 초과했습니다.")
        raw = self.rfile.read(size)
        if len(raw) != size:
            raise APIError()
        return raw

    def body(self):
        if self.headers.get_content_type() != "application/json":
            raise APIError(415, "unsupported_type", "JSON 요청이 필요합니다.")
        try:
            value = _json(self._body().decode("utf-8"))
            if not isinstance(value, dict):
                raise APIError()
            return value
        except (ValueError, UnicodeError, RecursionError):
            raise APIError() from None

    def _query(self, query):
        if len(query) > 4096:
            raise APIError()
        values = parse_qs(query, keep_blank_values=True, max_num_fields=16)
        if any(len(value) != 1 for value in values.values()):
            raise APIError()
        return {key: value[0] for key, value in values.items()}

    def do_GET(self):
        self._dispatch()

    def do_POST(self):
        self._dispatch()

    def do_PATCH(self):
        self._dispatch()

    def do_HEAD(self):
        self._dispatch()

    def _dispatch(self):
        self._business_labels = {}
        try:
            self.connection.settimeout(15)
            self._security()
            parsed = urlsplit(self.path)
            if parsed.scheme or parsed.netloc or len(parsed.path) > 2048:
                raise APIError()
            route = unquote(parsed.path, errors="strict")
            query = self._query(parsed.query)
            if self.command in {"GET", "HEAD"}:
                if int(self.headers.get("Content-Length", "0")):
                    raise APIError()
                return self.get(route, query)
            if self.command in {"POST", "PATCH"}:
                return self.post(route)
            raise APIError(405, "method_not_allowed", "지원하지 않는 요청입니다.")
        except APIError as error:
            self.close_connection = True
            self.respond(error.status, {"error": {"code": error.code, "message": error.message}})
        except (BrokenPipeError, ConnectionResetError, TimeoutError):
            self.close_connection = True
        except Exception:
            self.close_connection = True
            self.respond(500, {"error": {"code": "internal_error", "message": "요청을 처리할 수 없습니다."}})

    def _me(self, user):
        return {"user": _public_user(user), "businesses": list(user["businesses"]),
                "auth_mode": self.app.auth_mode, "revision": self.app.engine.revision}

    def _document(self, user, document_id, business):
        business = self.app.business(user, business)
        engine = self.app.engine
        permitted = engine.allowed_documents(business, allowed_doc_ids=self.app.engine_scope(user)["allowed_doc_ids"])
        if document_id not in {item["id"] for item in permitted}:
            raise APIError(404, "not_found", "자료를 찾을 수 없습니다.")
        row = next((item for item in engine.data["documents"] if item["id"] == document_id), None)
        if not row:
            raise APIError(404, "not_found", "자료를 찾을 수 없습니다.")
        return row

    def get(self, route, query):
        if route == "/api/health":
            with self.app.lock:
                updating = any(job["status"] in {"queued", "running"} for job in self.app.jobs.values())
                value = {"ready": True, "stage": "ready", "message": "질문할 수 있습니다.",
                         "model": self.app.model, "revision": self.app.engine.revision, "updating": updating}
            return self.respond(200, value)
        if route == "/api/demo/users":
            if self.app.auth_mode != "demo":
                raise APIError(404, "not_found", "찾을 수 없습니다.")
            return self.respond(200, {"users": [_public_user(user) for user in self.app.demo_users]})
        if not route.startswith("/api/"):
            return self.static(route)
        user = self.app.context(self)
        if route == "/api/me":
            return self.respond(200, self._me(user))
        if route == "/api/examples":
            business = self.app.business(user, query.get("business"))
            if self.app.auth_mode == "demo":
                try:
                    rows = _json((self.app.seed_dir / "demo_questions.json").read_text(encoding="utf-8-sig")) if self.app.seed_dir else []
                except (OSError, ValueError):
                    rows = []
                if isinstance(rows, dict):
                    rows = rows.get(business, rows.get("examples", []))
                examples = [{key: row[key] for key in ("label", "question", "mode") if key in row}
                            for row in rows if isinstance(row, dict) and isinstance(row.get("question"), str)
                            and (not row.get("business") or business in _businesses(row["business"]))]
            else:
                scope_user = dict(user, businesses=[business])
                snapshot = self.app.visible_snapshot(scope_user)
                examples = [{"label": row["example"][:60], "question": row["example"]}
                            for row in snapshot["examples"] if not detect_privacy(row["example"])]
            return self.respond(200, {"examples": examples[:100]})
        if route == "/api/documents":
            business = self.app.business(user, query.get("business"))
            documents = self.app.engine.allowed_documents(business, allowed_doc_ids=self.app.engine_scope(user)["allowed_doc_ids"])
            return self.respond(200, {"documents": [{key: row.get(key) for key in ("id", "title", "business", "page_count", "status")} for row in documents]})
        match = re.fullmatch(r"/api/documents/([^/]+)/(file|pages/([0-9]+))", route)
        if match:
            row = self._document(user, match[1], query.get("business"))
            if match[2] == "file":
                return self.pdf(row["id"])
            number = int(match[3])
            if not 1 <= number <= row.get("page_count", 0):
                raise APIError(404, "not_found", "페이지를 찾을 수 없습니다.")
            page = next((item for item in row.get("pages", []) if item["page"] == number), {})
            return self.respond(200, {"document_id": row["id"], "title": row["title"], "page": number,
                                      "page_count": row["page_count"], "text": page.get("text", ""), "status": row["status"]})
        if route.startswith("/api/admin/"):
            match = re.fullmatch(r"/api/admin/jobs/([a-f0-9]{32})", route)
            if match:
                with self.app.lock:
                    job = deepcopy(self.app.jobs.get(match[1]))
                if not job or (job["_owner"] != user["id"] and
                               (user["role"] != "admin" or not set(job["_businesses"]) <= set(user["businesses"]))):
                    raise APIError(404, "not_found", "작업을 찾을 수 없습니다.")
                return self.respond(200, {key: value for key, value in job.items() if not key.startswith("_")})
            self.app.admin(user)
            if route == "/api/admin/knowledge":
                return self.respond(200, self.app.visible_snapshot(user))
            if route == "/api/admin/questions":
                self.app.question_history(user)
                rows = self.app.store.inbox(user["businesses"])
                rows = [self._safe_log(row) for row in rows if row.get("business") in user["businesses"]]
                return self.respond(200, {"questions": rows})
        raise APIError(404, "not_found", "찾을 수 없습니다.")

    @staticmethod
    def _safe_log(row):
        keys = ("id", "business", "question", "created_at", "result", "reported_no_answer", "resolved")
        result = {key: deepcopy(row.get(key)) for key in keys}
        if detect_privacy(str(result.get("question", ""))):
            result["question"] = safe_question(str(result["question"]))
            result["result"] = _privacy_result(None)
        return result

    def _owned(self, user, log_id):
        row = self.app.store.get_question(int(log_id), user_id=user["id"])
        if not row or row.get("user_id") != user["id"] or row.get("business") not in user["businesses"]:
            raise APIError(404, "not_found", "질문을 찾을 수 없습니다.")
        if detect_privacy(row["question"]):
            raise APIError(400)
        return row

    def post(self, route):
        if route == "/api/demo/login" and self.command == "POST":
            if self.app.auth_mode != "demo":
                raise APIError(404, "not_found", "찾을 수 없습니다.")
            body = self.body()
            user, token = self.app.login(self, _text(body.get("user_id")))
            return self.respond(200, self._me(user), {"Set-Cookie": f"{COOKIE}={token}; Path=/; HttpOnly; SameSite=Strict; Max-Age={SESSION_SECONDS}"})
        user = self.app.context(self)
        if route == "/api/logout" and self.command == "POST":
            self.body()
            with self.app.lock:
                self.app.sessions.pop(self.app.cookie(self), None)
            return self.respond(200, {"ok": True}, {"Set-Cookie": f"{COOKIE}=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0"})
        if route == "/api/ask" and self.command == "POST":
            body = self.body()
            question = body.get("question")
            if not isinstance(question, str) or not question.strip() or len(question) > 2000:
                raise APIError()
            business = self.app.business(user, body.get("business"))
            mode = body.get("mode", "auto")
            if not isinstance(mode, str) or mode not in {"auto", "documents"}:
                raise APIError()
            engine = self.app.engine
            if detect_privacy(question):
                return self.respond(200, _privacy_result(engine.revision))
            result = engine.ask(question, business, mode=mode, **self.app.engine_scope(user))
            if result.get("kind") == "privacy_warning":
                return self.respond(200, _privacy_result(engine.revision))
            result = deepcopy(result)
            result["log_id"] = self.app.store.log_question(user["id"], business, question, result)
            return self.respond(200, result)
        match = re.fullmatch(r"/api/ask/([0-9]{1,18})/(select|no-answer)", route)
        if match and self.command == "POST":
            body = self.body()
            with self.app.question_lock:
                row = self._owned(user, match[1])
                if match[2] == "no-answer":
                    self.app.store.report_no_answer(row["id"], user["id"])
                    return self.respond(200, {"ok": True})
                intent_key = _text(body.get("intent_key"))
                qa_key = body.get("qa_key")
                if qa_key is not None:
                    _text(qa_key)
                previous = row.get("result", {})
                if isinstance(previous, str):
                    previous = _json(previous)
                if not any(choice.get("intent_key") == intent_key and choice.get("qa_key") == qa_key
                           for choice in previous.get("candidates", [])):
                    raise APIError(403, "invalid_selection", "제공된 후보를 선택해 주세요.")
                result = self.app.engine.select(row["question"], intent_key, row["business"], qa_key=qa_key,
                                                **self.app.engine_scope(user))
                if result.get("kind") == "privacy_warning":
                    return self.respond(200, _privacy_result(self.app.engine.revision))
                self.app.store.update_question(row["id"], user["id"], result)
                return self.respond(200, dict(result, log_id=row["id"]))
        if route.startswith("/api/admin/"):
            self.app.admin(user)
            if route == "/api/admin/documents" and self.command == "POST":
                return self.upload(user)
            body = self.body()
            match = re.fullmatch(r"/api/admin/questions/([0-9]{1,18})/resolve", route)
            if match and self.command == "POST":
                self.app.question_history(user)
                row = self.app.store.get_question(int(match[1]))
                if not row or row.get("business") not in user["businesses"]:
                    raise APIError(404, "not_found", "질문을 찾을 수 없습니다.")
                self.app.store.resolve_question(row["id"], user["id"])
                return self.respond(200, {"ok": True})
            kinds = {"/api/admin/intents": "intent", "/api/admin/examples": "example", "/api/admin/qa": "qa"}
            kind = kinds.get(route) if self.command == "POST" else "settings" if route == "/api/admin/settings" and self.command == "PATCH" else None
            if kind:
                return self.respond(202, {"job_id": self.app.submit(user, kind, self.app.change_payload(user, kind, body))})
        raise APIError(404, "not_found", "찾을 수 없습니다.")

    def upload(self, user):
        content_type = self.headers.get("Content-Type", "")
        if self.headers.get_content_type() != "multipart/form-data" or len(content_type) > 256:
            raise APIError(415, "unsupported_type", "PDF 업로드 요청이 필요합니다.")
        raw = self._body(MAX_MULTIPART)
        try:
            message = BytesParser(policy=policy.default).parsebytes(
                b"Content-Type: " + content_type.encode("ascii") + b"\r\nMIME-Version: 1.0\r\n\r\n" + raw)
            if not message.is_multipart() or message.defects:
                raise APIError()
            fields, pdf = {}, None
            parts = list(message.iter_parts())
            if len(parts) > 4:
                raise APIError()
            for part in parts:
                if part.get_content_disposition() != "form-data" or part.is_multipart() or part.defects:
                    raise APIError()
                name = part.get_param("name", header="content-disposition")
                if name not in {"file", "title", "business"} or name in fields:
                    raise APIError()
                value = part.get_payload(decode=True)
                fields[name] = True
                if name == "file":
                    if not value or len(value) > MAX_PDF or not value.startswith(b"%PDF-"):
                        raise APIError(400, "invalid_pdf", "PDF 파일을 확인해 주세요.")
                    pdf = value
                else:
                    if len(value) > 2048:
                        raise APIError()
                    fields[name] = value.decode("utf-8")
            if pdf is None:
                raise APIError()
            title = _text(fields.get("title"), limit=256)
            business = _text(fields.get("business"), empty=True)
            payload = {"id": "doc-" + uuid.uuid4().hex, "title": title, "business": business,
                       "file": uuid.uuid4().hex + ".pdf", "active": True}
            payload = self.app.change_payload(user, "document", payload)
            self.app.authorize_change(user, "document", payload)
            # Store upload directory is defined by the contract, never by a client
            # filename or an arbitrary document path supplied in request JSON.
            if self.app.data_dir is None:
                raise APIError(503, "upload_unavailable", "업로드 저장소를 사용할 수 없습니다.")
            root = self.app.data_dir.resolve() / "uploads"
            root.mkdir(parents=True, exist_ok=True)
            target = root / payload["file"]
            created = False
            try:
                with target.open("xb") as file:
                    created = True
                    file.write(pdf)
                job_id = self.app.submit(user, "document", payload, upload=target)
            except Exception:
                if created:
                    target.unlink(missing_ok=True)
                raise
            return self.respond(202, {"job_id": job_id})
        except (ValueError, UnicodeError, TypeError):
            raise APIError() from None

    def pdf(self, document_id):
        file = self.app.store.document_path(document_id)
        if not file or not Path(file).is_file():
            raise APIError(404, "not_found", "파일을 찾을 수 없습니다.")
        with Path(file).open("rb") as stream:
            size = os.fstat(stream.fileno()).st_size
            start, end, status = 0, size - 1, 200
            extra = {"Content-Disposition": 'inline; filename="document.pdf"', "Accept-Ranges": "bytes"}
            # Range applies to GET only. HEAD describes the full representation.
            ranges = self.headers.get_all("Range", []) if self.command == "GET" else []
            if ranges:
                match = re.fullmatch(r"bytes=([0-9]*)-([0-9]*)", ranges[0]) if len(ranges) == 1 and len(ranges[0]) <= 128 else None
                if not match or not any(match.groups()):
                    return self.respond(416, {"error": {"code": "invalid_range", "message": "요청 범위를 확인해 주세요."}},
                                        {"Content-Range": f"bytes */{size}"})
                if match[1]:
                    start = int(match[1])
                    end = min(int(match[2]), size - 1) if match[2] else size - 1
                else:
                    start = max(0, size - int(match[2]))
                if not 0 <= start <= end < size:
                    return self.respond(416, {"error": {"code": "invalid_range", "message": "요청 범위를 확인해 주세요."}},
                                        {"Content-Range": f"bytes */{size}"})
                status = 206
                extra["Content-Range"] = f"bytes {start}-{end}/{size}"
            self._headers(status, "application/pdf", max(0, end - start + 1), extra, pdf=True)
            if self.command != "HEAD":
                stream.seek(start)
                remaining = end - start + 1
                while remaining > 0:
                    chunk = stream.read(min(65536, remaining))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    remaining -= len(chunk)

    def static(self, route):
        files = {"/": ("index.html", "text/html; charset=utf-8"),
                 "/index.html": ("index.html", "text/html; charset=utf-8"),
                 "/app.js": ("app.js", "application/javascript; charset=utf-8"),
                 "/styles.css": ("styles.css", "text/css; charset=utf-8")}
        if route not in files:
            raise APIError(404, "not_found", "찾을 수 없습니다.")
        name, mime = files[route]
        root = self.app.web_dir.resolve()
        target = (root / name).resolve()
        if target.parent != root or not target.is_file():
            raise APIError(404, "not_found", "찾을 수 없습니다.")
        data = target.read_bytes()
        self._headers(200, mime, len(data))
        if self.command != "HEAD":
            self.wfile.write(data)


def create_server(store, runtime, *, host="127.0.0.1", port=0, auth_mode="portal",
                  service_token=None, seed_dir=None, web_dir=None, engine_factory=None, model=None, data_dir=None):
    """Build ready state before binding. Caller owns serve_forever/server_close."""
    if host not in {"127.0.0.1", "localhost", "0.0.0.0"}:
        raise ValueError("unsupported bind address")
    application = Application(store, runtime, auth_mode=auth_mode, service_token=service_token,
                              seed_dir=seed_dir, web_dir=web_dir, engine_factory=engine_factory, model=model, data_dir=data_dir)
    try:
        server = PortalHTTPServer((host, port), Handler)
    except Exception:
        application.close()
        raise
    server.application = application
    port = server.server_address[1]
    try:
        server.allowed_hosts = _allowed_hosts(port)
    except Exception:
        server.server_close()
        raise
    server.url = f"http://127.0.0.1:{port}"
    return server


def _write_state(path, url, ready, auth_mode):
    if path:
        target = Path(path)
        target.parent.mkdir(parents=True, exist_ok=True)
        temporary = target.with_name(target.name + "." + uuid.uuid4().hex + ".tmp")
        temporary.write_text(json.dumps({"url": url, "ready": ready,
                                        "auth_mode": auth_mode, "pid": os.getpid()}), encoding="utf-8")
        temporary.replace(target)


def _state(path, server, ready):
    _write_state(path, server.url, ready, server.application.auth_mode)


def main(argv=None):
    parser = argparse.ArgumentParser(description="로컬 임베딩 물어보기 API")
    parser.add_argument("--model", default="intfloat/multilingual-e5-small")
    parser.add_argument("--model-id", default="intfloat/multilingual-e5-small")
    parser.add_argument("--revision", default=E5_REVISION)
    root = Path(__file__).resolve().parents[1]
    parser.add_argument("--data-dir", type=Path, default=root / "data")
    parser.add_argument("--seed-dir", type=Path, default=root / "seed")
    parser.add_argument("--cache-dir", type=Path, default=root / ".model-cache")
    parser.add_argument("--host", choices=("127.0.0.1", "localhost", "0.0.0.0"), default="127.0.0.1",
                        help="default loopback; 0.0.0.0 requires explicit container deployment opt-in")
    parser.add_argument("--port", type=int, default=os.environ.get("NLP_PORT", "8765"))
    parser.add_argument("--state-file", type=Path)
    parser.add_argument("--demo", action="store_true")
    parser.add_argument("--allow-model-download", action="store_true")
    args = parser.parse_args(argv)
    if not 0 <= args.port <= 65535:
        parser.error("port must be between 0 and 65535")
    demo = args.demo or os.environ.get("NLP_DEMO", "").lower() in {"1", "true", "yes"} or os.environ.get("NLP_AUTH_MODE") == "demo"
    token = os.environ.get("NLP_SERVICE_TOKEN")
    if not demo and (not token or not token.strip()):
        parser.error("NLP_SERVICE_TOKEN is required in portal mode")
    server = None
    try:
        _write_state(args.state_file, "", False, "demo" if demo else "portal")
        from .knowledge import KnowledgeStore
        from .engine import SemanticRuntime
        store = KnowledgeStore(args.data_dir, args.seed_dir)
        # Native model initialization deliberately stays on the main thread.
        runtime = SemanticRuntime(args.model, args.revision, args.cache_dir,
                                  allow_download=args.allow_model_download, model_id=args.model_id)
        server = create_server(store, runtime, host=args.host, port=args.port, auth_mode="demo" if demo else "portal",
                               service_token=token, seed_dir=args.seed_dir, model=args.model_id, data_dir=args.data_dir)
        _state(args.state_file, server, True)
        print(server.url, flush=True)
        server.serve_forever(poll_interval=0.2)
    except KeyboardInterrupt:
        return 0
    except Exception:
        print("NLP startup or service failed; check local configuration.", file=sys.stderr)
        return 1
    finally:
        if server:
            try:
                _state(args.state_file, server, False)
            finally:
                server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
