#!/usr/bin/env python3
"""Real local-model HTTP acceptance checks, never a mock or browser UI test.

Run with an already configured Python environment and locally available model::

    python scripts/verify_real_service.py --model MODEL --cache-dir CACHE \
        --data-dir FRESH_TEST_DIRECTORY --output REPORT_JSON

The test owns only the fresh runtime directory and the report. Original seed
CSVs and official evaluation questions are never edited or used for training.
No dependencies are installed and model downloads are disabled. Failed checks
exit nonzero; a partial, content-minimized report is written even on failure.
"""
from __future__ import annotations

import argparse
import contextlib
from datetime import datetime, timezone
import hashlib
from http.cookiejar import CookieJar
import io
import json
import math
import os
from pathlib import Path
import re
import sqlite3
import sys
import threading
import time
from urllib.error import HTTPError
from urllib.parse import quote, urlencode
from urllib.request import HTTPCookieProcessor, ProxyHandler, Request, build_opener
import uuid

# Direct execution must not depend on the caller's current directory.
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
SEED = ROOT / "seed"
FIXTURE = ROOT / "tests" / "fixtures" / "portal_lifecycle.json"
CSV_NAMES = ("documents.csv", "eval_questions.csv", "intents.csv",
             "intent_examples.csv", "qa.csv")
KINDS = {"answer", "candidates", "no_answer", "privacy_warning", "screen"}


class CheckFailure(Exception):
    """Contains a static identifier only, never a response or user input."""


def hashes():
    return {name: hashlib.sha256((SEED / name).read_bytes()).hexdigest()
            for name in CSV_NAMES}


def safe_id(value):
    return isinstance(value, str) and re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,127}", value) is not None


def stamp():
    return datetime.now(timezone.utc).isoformat()


class Verifier:
    def __init__(self, report):
        self.report = report
        self.server = None
        self.thread = None
        self.runtime = None
        self.encoder = None
        self.store = None
        self.member = None
        self.admin = None
        self.business = None
        self.fixture = None
        self.uploaded_id = None
        self.scan_id = None
        self.registered_key = None
        self.lifecycle_log = None
        self.last_snapshot = None

    def check(self, name, condition):
        ok = bool(condition)
        self.report["checks"].append({"name": name, "ok": ok})
        return ok

    def require(self, name, condition):
        if not self.check(name, condition):
            raise CheckFailure(name)

    def phase(self, name, action):
        started = time.perf_counter()
        observation = {"name": name, "status": "running"}
        self.report["phases"].append(observation)
        try:
            action()
            observation["status"] = "checked"
        except CheckFailure:
            self.check(name + ".phase_completed", False)
            observation["status"] = "failed"
            observation["error"] = "assertion_failed"
        except Exception:
            self.check(name + ".unexpected_response", False)
            observation["status"] = "failed"
            observation["error"] = "unexpected_response_or_runtime_error"
        finally:
            observation["elapsed_ms"] = round((time.perf_counter() - started) * 1000, 2)

    def assert_reused(self, label):
        app = self.server.application
        self.check(label + ".same_runtime", app.runtime is self.runtime and app.engine.runtime is self.runtime)
        encoder = getattr(self.runtime, "_encoder", None)
        self.check(label + ".same_loaded_model", self.encoder is not None and encoder is self.encoder)

    def ask(self, question, label, client=None, business=None, mode="auto"):
        value = (client or self.member).json("POST", "/api/ask", label,
                    {"question": question, "business": business or self.business, "mode": mode})
        self.require(label + ".result_shape", isinstance(value, dict) and value.get("kind") in KINDS)
        self.check(label + ".not_generated", value.get("answer_generated") is False)
        elapsed = value.get("elapsed_ms")
        self.check(label + ".real_engine_latency", isinstance(elapsed, (int, float))
                   and not isinstance(elapsed, bool) and math.isfinite(elapsed) and elapsed >= 0)
        if value["kind"] != "privacy_warning":
            self.require(label + ".question_logged", type(value.get("log_id")) is int)
        return value

    def select_expected(self, result, label, expected_qa=None, expected_intents=()):
        """At most two clarification levels, only a genuinely offered choice."""
        used = []
        initial = result["kind"]
        observation = {"scenario": label, "initial_kind": initial, "final_kind": initial,
                       "selection_used": used, "engine_elapsed_ms": result.get("elapsed_ms")}
        self.report["scenarios"].append(observation)
        for _ in range(2):
            if result["kind"] != "candidates":
                break
            choices = result.get("candidates")
            self.require(label + ".candidate_list", isinstance(choices, list) and 0 < len(choices) <= 3)
            offered = []
            for choice in choices:
                if not isinstance(choice, dict):
                    continue
                if expected_qa is not None:
                    if choice.get("qa_key") == expected_qa:
                        offered.append(choice)
                    elif choice.get("qa_key") is None and choice.get("intent_key") in expected_intents:
                        offered.append(choice)
                elif choice.get("qa_key") is None and choice.get("intent_key") in expected_intents:
                    offered.append(choice)
            self.require(label + ".expected_choice_actually_offered", bool(offered))
            choice = offered[0]
            self.require(label + ".safe_choice_identifier", safe_id(choice.get("intent_key"))
                         and (choice.get("qa_key") is None or safe_id(choice["qa_key"])))
            payload = {"intent_key": choice["intent_key"]}
            if choice.get("qa_key") is not None:
                payload["qa_key"] = choice["qa_key"]
            used.append(dict(payload))
            result = self.member.json("POST", f"/api/ask/{result['log_id']}/select", label + ".select", payload)
            self.require(label + ".selection_shape", result.get("kind") in KINDS)
            observation["final_kind"] = result["kind"]
            observation["engine_elapsed_ms"] = result.get("elapsed_ms")
        return result

    def poll(self, job_id, label):
        self.require(label + ".job_identifier", isinstance(job_id, str)
                     and re.fullmatch(r"[a-f0-9]{32}", job_id) is not None)
        start = time.monotonic()
        seen = []
        observation = {"operation": label, "observed_states": seen}
        self.report["jobs"].append(observation)
        try:
            while time.monotonic() - start < 180:
                job = self.admin.json("GET", "/api/admin/jobs/" + job_id, label + ".poll")
                state = job.get("status")
                self.require(label + ".job_state", state in {"queued", "running", "done", "error"})
                if not seen or seen[-1] != state:
                    seen.append(state)
                if state in {"done", "error"}:
                    observation["final_state"] = state
                    self.require(label + ".job_succeeded", state == "done")
                    self.require(label + ".published_revision", type(job.get("revision")) is int
                                 and job["revision"] == self.server.application.engine.revision
                                 and job["revision"] == self.store.snapshot()["revision"])
                    self.assert_reused(label)
                    return job
                time.sleep(0.2)
            observation["final_state"] = "timeout"
            self.require(label + ".completed_within_180s", False)
        finally:
            observation["elapsed_ms"] = round((time.monotonic() - start) * 1000, 2)

    def initialize(self, args):
        from portal_nlp.engine import SemanticRuntime
        from portal_nlp.knowledge import KnowledgeStore
        from portal_nlp.web_server import E5_REVISION, create_server

        self.fixture = json.loads(FIXTURE.read_text(encoding="utf-8"))
        self.require("fixture.dummy_only", self.fixture.get("dummy_data_only") is True)
        data_dir = args.data_dir.resolve()
        output = args.output.resolve()
        self.require("runtime.not_source_or_seed", data_dir != ROOT and not data_dir.is_relative_to(SEED.resolve())
                     and not ROOT.is_relative_to(data_dir) and not data_dir.is_relative_to((ROOT / "portal_nlp").resolve())
                     and not data_dir.is_relative_to((ROOT / "tests").resolve()))
        self.require("runtime.fresh_directory", not data_dir.exists() or
                     (data_dir.is_dir() and not any(data_dir.iterdir())))
        self.require("report.outside_runtime", not output.is_relative_to(data_dir))
        cache_dir = args.cache_dir.resolve()
        self.require("cache.outside_runtime", not cache_dir.is_relative_to(data_dir))
        source_directories = (SEED.resolve(), (ROOT / "portal_nlp").resolve(),
                              (ROOT / "tests").resolve(), (ROOT / "scripts").resolve())
        self.require("cache.outside_source_directories", cache_dir != ROOT
                     and not ROOT.is_relative_to(cache_dir)
                     and not any(cache_dir == p or cache_dir.is_relative_to(p) for p in source_directories))
        self.store = KnowledgeStore(data_dir, SEED)
        start = time.perf_counter()
        self.runtime = SemanticRuntime(args.model, E5_REVISION, args.cache_dir, allow_download=False)
        # Construction on the main thread performs real native model initialization.
        # No engine_factory override: the production PortalEngine is mandatory.
        self.server = create_server(self.store, self.runtime, host="127.0.0.1", port=0,
                                    auth_mode="demo", seed_dir=SEED, data_dir=data_dir)
        self.encoder = getattr(self.runtime, "_encoder", None)
        self.require("runtime.real_model_loaded", self.encoder is not None)
        self.report["runtime"]["startup_elapsed_ms"] = round((time.perf_counter() - start) * 1000, 2)
        self.report["runtime"]["initial_revision"] = self.server.application.engine.revision
        self.thread = threading.Thread(target=self.server.serve_forever, kwargs={"poll_interval": 0.1},
                                       name="real-service-self-test", daemon=True)
        self.thread.start()
        self.member = Client(self, self.server.url)
        self.admin = Client(self, self.server.url)
        health = self.member.json("GET", "/api/health", "health")
        self.require("health.ready", health.get("ready") is True and health.get("stage") == "ready")
        users = self.member.json("GET", "/api/demo/users", "demo_users").get("users", [])
        self.business = self.fixture["business"]
        members = [u for u in users if u.get("role") == "member" and self.business in u.get("businesses", [])]
        admins = [u for u in users if u.get("role") == "admin" and self.business in u.get("businesses", [])]
        self.require("demo.member_and_admin_available", bool(members) and bool(admins))
        self.member.json("POST", "/api/demo/login", "member_login", {"user_id": members[0]["id"]})
        self.admin.json("POST", "/api/demo/login", "admin_login", {"user_id": admins[0]["id"]})
        self.require("sessions.independent_cookie_jars", self.member.jar is not self.admin.jar
                     and len(self.member.jar) == 1 and len(self.admin.jar) == 1)
        me = self.member.json("GET", "/api/me", "member_me")
        self.require("session.member_role", me.get("auth_mode") == "demo" and me.get("user", {}).get("role") == "member")
        self.require("session.admin_role", self.admin.json("GET", "/api/me", "admin_me").get("user", {}).get("role") == "admin")

    def seed_scenario(self, index):
        scenarios = json.loads((SEED / "demo_questions.json").read_text(encoding="utf-8-sig"))
        self.require("demo.actual_six_scenarios", isinstance(scenarios, list) and len(scenarios) == 6)
        row = scenarios[index]
        label = ("seed_annual", "seed_refund", "seed_document_p4", "seed_screen", "seed_out_of_scope", "seed_privacy")[index]
        question = row["question"]
        before = self.log_count() if index == 5 else None
        result = self.ask(question, label, mode=row.get("mode", "auto"))
        snapshot = self.admin.json("GET", "/api/admin/knowledge", label + ".knowledge")
        expected_qa = ("QA-01", "QA-10b")[index] if index < 2 else None
        if expected_qa:
            intent_keys = [r["intent_key"] for r in snapshot["intents"] if r.get("target_type") == "QA"
                           and (expected_qa == r.get("target") or expected_qa in r.get("qa_keys", []))]
            result = self.select_expected(result, label, expected_qa, intent_keys)
            expected = next(r for r in snapshot["qa"] if r["qa_key"] == expected_qa)
            answer = result.get("answer", {})
            self.check(label + ".registered_answer", result["kind"] == "answer"
                       and answer.get("mode") == "registered_qa" and answer.get("qa_key") == expected_qa
                       and answer.get("text") == expected["answer"])
            self.check(label + ".correct_source", any(s.get("document_id") == expected["source_doc_id"]
                       and s.get("page") == expected["source_page"] for s in answer.get("sources", [])))
            if index == 0:
                self.check_pdf(expected["source_doc_id"], self.business, "seed_pdf")
        elif index == 2:
            doc_intents = [r["intent_key"] for r in snapshot["intents"] if r.get("target_type") == "DOC" and r.get("target") == "doc-4"]
            result = self.select_expected(result, label, expected_intents=doc_intents)
            answer = result.get("answer", {})
            sources = answer.get("sources", [])
            self.check(label + ".document_page_four", result["kind"] == "answer"
                       and answer.get("mode") == "document_quote"
                       and any(s.get("document_id") == "doc-4" and s.get("page") == 4 for s in sources))
            page = self.member.json("GET", "/api/documents/doc-4/pages/4?" + urlencode({"business": self.business}), label + ".page")
            self.check(label + ".verbatim_grounding", bool(answer.get("text")) and answer["text"] in page.get("text", ""))
        elif index == 3:
            screen_intents = [r["intent_key"] for r in snapshot["intents"] if r.get("target_type") == "SCREEN" and r.get("target") == "/my-tasks"]
            result = self.select_expected(result, label, expected_intents=screen_intents)
            screen = result.get("screen", {})
            self.check(label + ".not_yet_team_screen", result["kind"] == "screen"
                       and screen.get("available") is False and screen.get("path") is None)
            self.report["observations"].append("Unavailable seed screen is not a completed team-screen integration.")
        elif index == 4:
            self.report["scenarios"].append({"scenario": label, "initial_kind": result["kind"],
                "final_kind": result["kind"], "selection_used": [], "engine_elapsed_ms": result.get("elapsed_ms")})
            self.check(label + ".no_answer", result["kind"] == "no_answer")
        else:
            self.report["scenarios"].append({"scenario": label, "initial_kind": result["kind"],
                "final_kind": result["kind"], "selection_used": [], "engine_elapsed_ms": result.get("elapsed_ms")})
            self.check(label + ".privacy_warning", result["kind"] == "privacy_warning")
            self.check(label + ".no_log_id", result.get("log_id") is None)
            self.check(label + ".no_raw_echo", question not in json.dumps(result, ensure_ascii=False)
                       and not any(part in json.dumps(result, ensure_ascii=False) for part in re.findall(r"\d[\d-]{5,}", question)))
            self.check(label + ".no_new_question_log", before == self.log_count())
            with sqlite3.connect(str(self.store.db_path)) as conn:
                self.check(label + ".raw_not_persisted", not any(question in str(value)
                    for table in ("knowledge", "questions", "audit")
                    for record in conn.execute("SELECT * FROM " + table) for value in record))

    def log_count(self):
        with sqlite3.connect(str(self.store.db_path)) as conn:
            return conn.execute("SELECT COUNT(*) FROM questions").fetchone()[0]

    def check_pdf(self, document_id, business, label):
        route = "/api/documents/" + quote(document_id, safe="") + "/file?" + urlencode({"business": business})
        status, headers, raw = self.member.raw("GET", route, label + ".full")
        self.require(label + ".real_pdf", status == 200 and headers.get("Content-Type", "").split(";")[0] == "application/pdf"
                     and raw.startswith(b"%PDF-") and len(raw) > 32)
        from pypdf import PdfReader
        self.check(label + ".parseable_pdf", len(PdfReader(io.BytesIO(raw), strict=True).pages) >= 1)
        self.check(label + ".inline", "inline" in headers.get("Content-Disposition", ""))
        status, headers, partial = self.member.raw("GET", route, label + ".range", headers={"Range": "bytes=0-31"})
        self.check(label + ".byte_range", status == 206 and partial == raw[:32]
                   and headers.get("Content-Range") == f"bytes 0-31/{len(raw)}"
                   and headers.get("Accept-Ranges") == "bytes")
        status, _, _ = self.member.raw("GET", route, label + ".invalid_range", headers={"Range": f"bytes={len(raw)}-"})
        self.check(label + ".invalid_range_416", status == 416)

    def access_denials(self):
        for route, name in (("/api/admin/knowledge", "knowledge"), ("/api/admin/questions", "inbox")):
            self.member.json("GET", route, "member_denied_" + name, expected=403)
        self.member.json("POST", "/api/admin/qa", "member_denied_write", {}, expected=403)
        unknown_business = "SELFTEST-UNAUTHORIZED-BUSINESS"
        self.member.json("POST", "/api/ask", "business_ask_denied",
                         {"question": "Dummy access test", "business": unknown_business}, expected=403)
        self.member.json("GET", "/api/documents?" + urlencode({"business": unknown_business}),
                         "business_documents_denied", expected=403)
        own = self.ask("Dummy question for ownership verification", "ownership_question")
        log_id = own["log_id"]
        self.admin.json("POST", f"/api/ask/{log_id}/no-answer", "ownership_feedback_denied", {}, expected=404)
        self.admin.json("POST", f"/api/ask/{log_id}/select", "ownership_selection_denied",
                        {"intent_key": "not-offered"}, expected=404)
        self.member.json("POST", f"/api/ask/{log_id}/select", "unoffered_selection_denied",
                         {"intent_key": "not-offered"}, expected=403)
        self.check("ownership.denied_feedback_unchanged", self.store.get_question(log_id).get("reported_no_answer") is False)

    def lifecycle_before(self):
        result = self.ask(self.fixture["question"], "lifecycle_before")
        self.lifecycle_log = result["log_id"]
        observation = {"initial_kind": result["kind"], "feedback_sent": False,
                       "initial_no_answer": result["kind"] == "no_answer"}
        self.report["lifecycle"] = observation
        if result["kind"] != "no_answer":
            # An irrelevant answer/candidate is not falsely relabeled a rejection.
            self.member.json("POST", f"/api/ask/{self.lifecycle_log}/no-answer", "lifecycle_explicit_unhelpful", {})
            observation["feedback_sent"] = True
        inbox = self.admin.json("GET", "/api/admin/questions", "lifecycle_inbox").get("questions", [])
        matches = [r for r in inbox if r.get("id") == self.lifecycle_log]
        self.require("lifecycle.visible_in_inbox", len(matches) == 1)
        self.check("lifecycle.honest_feedback_state", matches[0].get("reported_no_answer") is observation["feedback_sent"])

    def upload(self, scan=False):
        label = "scan_upload" if scan else "text_upload"
        title = self.fixture["scan_title" if scan else "document_title"]
        before = self.admin.json("GET", "/api/admin/knowledge", label + ".before")
        old_ids = {r["id"] for r in before["documents"]}
        pdf = make_pdf([] if scan else self.fixture["pdf_lines"])
        payload, content_type = multipart(title, self.business, pdf)
        job = self.admin.json("POST", "/api/admin/documents", label, raw_body=payload,
                              content_type=content_type, expected=202)
        self.poll(job.get("job_id"), label)
        self.member.json("GET", "/api/admin/jobs/" + job["job_id"], label + ".member_job_denied", expected=404)
        after = self.admin.json("GET", "/api/admin/knowledge", label + ".after")
        added = [d for d in after["documents"] if d["id"] not in old_ids]
        self.require(label + ".discovered_one_new_id", len(added) == 1 and added[0].get("title") == title)
        doc = added[0]
        document_id = doc["id"]
        self.require(label + ".safe_id", safe_id(document_id))
        if scan:
            self.scan_id = document_id
        else:
            self.uploaded_id = document_id
        self.check(label + ".revision_advanced", after["revision"] == before["revision"] + 1)
        self.check(label + ".status_and_page_count", doc.get("status") == ("no_text" if scan else "ready")
                   and doc.get("page_count") == 1)
        page = self.member.json("GET", f"/api/documents/{document_id}/pages/1?" + urlencode({"business": self.business}), label + ".page")
        self.check(label + ".page_metadata", page.get("page") == 1 and page.get("page_count") == 1
                   and page.get("document_id") == document_id and page.get("status") == doc["status"])
        if scan:
            self.check(label + ".empty_text", not page.get("text", "").strip())
        else:
            self.check(label + ".pypdf_extracted_real_text", all(marker in page.get("text", "") for marker in self.fixture["expected_text_markers"]))
            self.check_pdf(document_id, self.business, "uploaded_pdf")
            self.document_scope_denials(document_id)

    def document_scope_denials(self, document_id):
        users = self.admin.json("GET", "/api/demo/users", "scope.users")["users"]
        other = next((u for u in users if u.get("role") == "member" and self.business not in u.get("businesses", [])
                      and u.get("businesses")), None)
        self.require("scope.other_business_member_available", other is not None)
        client = Client(self, self.server.url)
        client.json("POST", "/api/demo/login", "scope.other_login", {"user_id": other["id"]})
        business = other["businesses"][0]
        suffix = "?" + urlencode({"business": business})
        client.json("GET", f"/api/documents/{document_id}/file" + suffix, "scope.pdf_denied", expected=404)
        client.json("GET", f"/api/documents/{document_id}/pages/1" + suffix, "scope.page_denied", expected=404)
        docs = client.json("GET", "/api/documents" + suffix, "scope.document_list").get("documents", [])
        self.check("scope.document_not_listed", all(d.get("id") != document_id for d in docs))
        client.json("POST", "/api/ask", "scope.spoofed_business_denied",
                    {"question": "Dummy question", "business": self.business}, expected=403)

    def register_and_ask(self):
        self.require("lifecycle.upload_available", self.uploaded_id is not None)
        before = self.admin.json("GET", "/api/admin/knowledge", "registration.before")
        old_qas = {r["qa_key"] for r in before["qa"]}
        payload = {key: self.fixture[key] for key in ("new_intent_name", "question", "answer", "source_page")}
        payload.update(source_doc_id=self.uploaded_id, business=self.business, add_example=True)
        job = self.admin.json("POST", "/api/admin/qa", "registration.submit", payload, expected=202)
        self.poll(job.get("job_id"), "registration")
        after = self.admin.json("GET", "/api/admin/knowledge", "registration.after")
        new_qas = [r for r in after["qa"] if r["qa_key"] not in old_qas]
        self.require("registration.one_new_qa", len(new_qas) == 1)
        qa = new_qas[0]
        self.registered_key = qa["qa_key"]
        self.require("registration.safe_qa_id", safe_id(self.registered_key))
        intents = [r for r in after["intents"] if r.get("name") == self.fixture["new_intent_name"]
                   and self.registered_key in r.get("qa_keys", [])]
        self.require("registration.new_intent_created", len(intents) == 1)
        self.check("registration.example_added", any(e.get("intent_key") == intents[0]["intent_key"]
                   and e.get("example") == self.fixture["question"] and e.get("active") is True for e in after["examples"]))
        self.check("registration.source_and_business", qa.get("source_doc_id") == self.uploaded_id
                   and qa.get("source_page") == 1 and qa.get("business") == self.business)
        result = self.ask(self.fixture["question"], "lifecycle_after")
        final = self.select_expected(result, "lifecycle_after", self.registered_key, [intents[0]["intent_key"]])
        self.report.setdefault("lifecycle", {})["final_initial_kind"] = result["kind"]
        self.report["lifecycle"]["final_kind"] = final["kind"]
        answer = final.get("answer", {})
        self.check("lifecycle.registered_answer_now_matches", final["kind"] == "answer"
                   and answer.get("mode") == "registered_qa" and answer.get("qa_key") == self.registered_key
                   and answer.get("text") == self.fixture["answer"])
        self.check("lifecycle.new_source_now_matches", any(s.get("document_id") == self.uploaded_id
                   and s.get("page") == 1 for s in answer.get("sources", [])))
        if self.lifecycle_log is not None:
            self.admin.json("POST", f"/api/admin/questions/{self.lifecycle_log}/resolve", "lifecycle.resolve", {})
            inbox = self.admin.json("GET", "/api/admin/questions", "lifecycle.resolved_inbox")["questions"]
            self.check("lifecycle.resolved_inbox_removed", all(r.get("id") != self.lifecycle_log for r in inbox))

    def direct_documents(self):
        self.require("direct_search.uploads_available", self.uploaded_id is not None and self.scan_id is not None)
        result = self.ask(self.fixture["document_search_question"], "direct_text_search", mode="documents")
        answer = result.get("answer", {})
        self.check("direct_search.uploaded_text_retrievable", result["kind"] == "answer"
                   and answer.get("mode") == "document_quote"
                   and any(s.get("document_id") == self.uploaded_id and s.get("page") == 1 for s in answer.get("sources", []))
                   and "ZEPHYR-VIOLET" in answer.get("text", ""))
        result = self.ask(self.fixture["scan_search_question"], "direct_scan_probe", mode="documents")
        self.check("direct_search.scan_never_a_source", result["kind"] in {"answer", "no_answer"}
                   and all(s.get("document_id") != self.scan_id for s in result.get("answer", {}).get("sources", [])))
        # Observe the real index as well: an HTTP result alone cannot prove that
        # a nonwinning scan document was not indexed.
        chunks = self.server.application.engine._chunks
        self.check("direct_search.no_scan_chunks", not any(c["document_id"] == self.scan_id for c in chunks))
        self.check("direct_search.text_has_chunks", any(c["document_id"] == self.uploaded_id for c in chunks))

    def settings_and_persistence(self, args):
        from portal_nlp.knowledge import KnowledgeStore
        before = self.admin.json("GET", "/api/admin/knowledge", "settings.before")
        old = before["settings"]["minimum_margin"]
        new = round(old + 0.001 if old < 0.999 else old - 0.001, 6)
        job = self.admin.json("PATCH", "/api/admin/settings", "settings.submit", {"minimum_margin": new}, expected=202)
        self.poll(job.get("job_id"), "settings")
        after = self.admin.json("GET", "/api/admin/knowledge", "settings.after")
        self.check("settings.persisted_and_published", after["settings"]["minimum_margin"] == new
                   and self.server.application.engine.settings["minimum_margin"] == new
                   and after["revision"] == before["revision"] + 1)
        reopened = KnowledgeStore(args.data_dir, SEED)
        snap = reopened.snapshot()
        self.check("reopen.full_snapshot_equal", snap == self.store.snapshot())
        self.check("reopen.revised_knowledge_survives", self.registered_key is not None
                   and any(q["qa_key"] == self.registered_key and q.get("source_doc_id") == self.uploaded_id for q in snap["qa"])
                   and any(d["id"] == self.scan_id and d["status"] == "no_text" for d in snap["documents"])
                   and snap["settings"]["minimum_margin"] == new)
        self.check("reopen.uploaded_file_survives", self.uploaded_id is not None
                   and reopened.document_path(self.uploaded_id) is not None)
        self.assert_reused("final")
        self.report["runtime"]["final_revision"] = self.server.application.engine.revision
        self.report["runtime"]["model_object_reused"] = getattr(self.runtime, "_encoder", None) is self.encoder

    def close(self):
        if self.server is None:
            return
        try:
            if self.thread is not None and self.thread.is_alive():
                self.server.shutdown()
                self.thread.join(timeout=10)
                self.check("cleanup.server_thread_stopped", not self.thread.is_alive())
        finally:
            # PortalHTTPServer.server_close also waits for Application.executor.
            self.server.server_close()
            self.check("cleanup.executor_closed", self.server.application.closed)


class Client:
    """No proxy, no browser, independent HTTP session; never reports headers/body."""
    def __init__(self, verifier, base):
        self.v = verifier
        self.base = base
        self.jar = CookieJar()
        self.opener = build_opener(ProxyHandler({}), HTTPCookieProcessor(self.jar))

    def raw(self, method, route, label, body=None, headers=None):
        started = time.perf_counter()
        req = Request(self.base + route, data=body, method=method, headers=headers or {})
        try:
            try:
                response = self.opener.open(req, timeout=180)
            except HTTPError as error:
                response = error
            with response:
                status = response.code
                # Keep only PDF protocol metadata locally, never cookie headers.
                safe_headers = {k: response.headers.get(k, "") for k in
                                ("Content-Type", "Content-Range", "Content-Disposition", "Accept-Ranges")}
                data = response.read(20 * 1024 * 1024 + 1)
                self.v.require(label + ".bounded_response", len(data) <= 20 * 1024 * 1024)
            self.v.report["http"].append({"operation": label, "status": status,
                 "elapsed_ms": round((time.perf_counter() - started) * 1000, 2)})
            return status, safe_headers, data
        except CheckFailure:
            raise
        except Exception:
            self.v.report["http"].append({"operation": label, "status": None,
                 "elapsed_ms": round((time.perf_counter() - started) * 1000, 2), "error": "http_transport_failed"})
            self.v.check(label + ".http_transport_available", False)
            raise CheckFailure("http_transport_failed") from None

    def json(self, method, route, label, value=None, expected=200, raw_body=None, content_type=None):
        headers = {}
        body = raw_body
        if value is not None:
            body = json.dumps(value, ensure_ascii=False, allow_nan=False).encode("utf-8")
            headers["Content-Type"] = "application/json"
        elif raw_body is not None:
            headers["Content-Type"] = content_type
        status, _, data = self.raw(method, route, label, body=body, headers=headers)
        self.v.require(label + ".http_status", status == expected)
        try:
            parsed = json.loads(data.decode("utf-8"))
        except (ValueError, UnicodeError):
            self.v.require(label + ".valid_json", False)
        self.v.require(label + ".json_object", isinstance(parsed, dict))
        if expected >= 400:
            self.v.check(label + ".structured_error", isinstance(parsed.get("error"), dict))
        return parsed


def make_pdf(lines):
    """Actual extractable Type1 ASCII text, or an actual blank scan-like PDF."""
    from pypdf import PdfWriter
    from pypdf.generic import DecodedStreamObject, DictionaryObject, NameObject
    writer = PdfWriter()
    page = writer.add_blank_page(width=612, height=792)
    if lines:
        font = DictionaryObject({NameObject("/Type"): NameObject("/Font"),
            NameObject("/Subtype"): NameObject("/Type1"), NameObject("/BaseFont"): NameObject("/Helvetica"),
            NameObject("/Encoding"): NameObject("/WinAnsiEncoding")})
        page[NameObject("/Resources")] = DictionaryObject({NameObject("/Font"):
            DictionaryObject({NameObject("/F1"): writer._add_object(font)})})
        commands = ["BT", "/F1 11 Tf", "16 TL", "45 740 Td"]
        for index, line in enumerate(lines):
            line.encode("ascii")
            escaped = line.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
            if index:
                commands.append("T*")
            commands.append("(" + escaped + ") Tj")
        commands.append("ET")
        stream = DecodedStreamObject()
        stream.set_data("\n".join(commands).encode("ascii"))
        page[NameObject("/Contents")] = writer._add_object(stream)
    out = io.BytesIO()
    writer.write(out)
    writer.close()
    return out.getvalue()


def multipart(title, business, pdf):
    boundary = "portal-selftest-" + uuid.uuid4().hex
    pieces = []
    for key, value in (("title", title), ("business", business)):
        pieces.append((f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\n'
                       '\r\n' + value + '\r\n').encode("utf-8"))
    pieces.append((f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="dummy.pdf"\r\n'
                   'Content-Type: application/pdf\r\n\r\n').encode("ascii") + pdf + b"\r\n")
    pieces.append(f"--{boundary}--\r\n".encode("ascii"))
    return b"".join(pieces), "multipart/form-data; boundary=" + boundary


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model", required=True)
    parser.add_argument("--cache-dir", required=True, type=Path)
    parser.add_argument("--data-dir", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args(argv)
    report = {"schema_version": 1, "started_at": stamp(), "status": "running",
              "scope": "real_model_loopback_http_self_test_not_host_browser_ui_test",
              "dummy_data_only": True, "checks": [], "phases": [], "scenarios": [],
              "jobs": [], "http": [], "observations": [],
              "runtime": {"class": "SemanticRuntime", "allow_download": False}}
    verifier = Verifier(report)
    start = time.perf_counter()
    fatal = False
    try:
        # Do not let native library logs or exception contents enter stdout.
        with open(os.devnull, "w", encoding="utf-8") as quiet, contextlib.redirect_stdout(quiet), contextlib.redirect_stderr(quiet):
            report["seed_csv_sha256_before"] = hashes()
            verifier.initialize(args)
            for index in range(6):
                verifier.phase("seed_scenario_" + str(index + 1), lambda i=index: verifier.seed_scenario(i))
            verifier.phase("access_and_ownership", verifier.access_denials)
            verifier.phase("lifecycle_before_registration", verifier.lifecycle_before)
            verifier.phase("real_text_pdf_upload", verifier.upload)
            verifier.phase("blank_pdf_upload", lambda: verifier.upload(scan=True))
            verifier.phase("new_qa_registration", verifier.register_and_ask)
            verifier.phase("direct_document_search", verifier.direct_documents)
            verifier.phase("settings_and_reopen", lambda: verifier.settings_and_persistence(args))
    except CheckFailure:
        fatal = True
        report["fatal_error"] = "startup_or_precondition_failed"
    except KeyboardInterrupt:
        fatal = True
        report["fatal_error"] = "interrupted"
    except Exception:
        fatal = True
        report["fatal_error"] = "startup_or_runtime_failed"
    finally:
        try:
            with open(os.devnull, "w", encoding="utf-8") as quiet, contextlib.redirect_stdout(quiet), contextlib.redirect_stderr(quiet):
                verifier.close()
        except Exception:
            verifier.check("cleanup.closed_safely", False)
        try:
            report["seed_csv_sha256_after"] = hashes()
            verifier.check("seed.five_original_csvs_unchanged", len(report.get("seed_csv_sha256_before", {})) == 5
                           and report["seed_csv_sha256_after"] == report.get("seed_csv_sha256_before"))
        except Exception:
            verifier.check("seed.hash_verification_available", False)
        failures = [c["name"] for c in report["checks"] if not c["ok"]]
        report["failed_checks"] = failures
        report["finished_at"] = stamp()
        report["elapsed_ms"] = round((time.perf_counter() - start) * 1000, 2)
        phase_failed = any(p["status"] == "failed" for p in report["phases"])
        report["status"] = "failed" if fatal or failures or phase_failed else "passed"
        report["observations"].append("Latency values are actual observed HTTP, engine, and job times; no accuracy score or completion percentage is inferred.")
        report["observations"].append("Only the new fictitious lifecycle question is registered as an example; official evaluation questions are never added to references.")
        try:
            output = args.output.resolve()
            # Never overwrite original source, fixtures, seed or evaluation files.
            protected = (SEED.resolve(), (ROOT / "portal_nlp").resolve(),
                         (ROOT / "scripts").resolve(), (ROOT / "tests").resolve())
            if any(output == p or output.is_relative_to(p) for p in protected) or output.suffix.lower() != ".json":
                raise CheckFailure("unsafe_report_path")
            output.parent.mkdir(parents=True, exist_ok=True)
            temporary = output.with_name(output.name + "." + uuid.uuid4().hex + ".tmp")
            temporary.write_text(json.dumps(report, ensure_ascii=False, indent=2, allow_nan=False) + "\n", encoding="utf-8")
            temporary.replace(output)
        except Exception:
            print('{"status":"failed","error":"report_write_failed"}')
            return 1
    print(json.dumps({"status": report["status"], "failed_check_count": len(report["failed_checks"]),
                      "report_written": True}, separators=(",", ":")))
    return 0 if report["status"] == "passed" else 1


if __name__ == "__main__":
    raise SystemExit(main())
