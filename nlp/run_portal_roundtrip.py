"""Opt-in development integration smoke: backend ASGI -> live loopback NLP.

No browser, actual Google provider, production DB or Docker is used. The model
must already exist locally. Credentials remain in memory/child environment.
Requires both backend and NLP optional dependencies in the Python environment.
"""
from __future__ import annotations
import argparse
import csv
from datetime import datetime, timezone
import json
import os
from pathlib import Path
import secrets
import subprocess
import sys
import time
from urllib.parse import quote, urlsplit

NLP_ROOT = Path(__file__).resolve().parent
REPO_ROOT = NLP_ROOT.parent
MODEL_REVISION = "614241f622f53c4eeff9890bdc4f31cfecc418b3"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model", required=True, help="Prepared local model directory; never downloads")
    parser.add_argument("--work-dir", type=Path, required=True, help="A new disposable directory, not an existing DB")
    parser.add_argument("--cache-dir", type=Path)
    parser.add_argument("--timeout", type=float, default=360)
    parser.add_argument("--report", type=Path, default=NLP_ROOT / "reports" / "portal-roundtrip-smoke.json")
    args = parser.parse_args(argv)
    if args.timeout <= 0:
        parser.error("timeout must be positive")
    model = Path(args.model).resolve()
    if not model.is_dir():
        parser.error("model must be an existing local directory")
    work = args.work_dir.resolve()
    if any(part.casefold() in {"tmp", "temp"} for part in work.parts):
        parser.error("NLP data must not live in a tmp/temp path component")
    if work.exists():
        parser.error("work-dir must be new; never reuse an existing application DB")
    sys.path.insert(0, str(REPO_ROOT / "backend"))
    try:
        import httpx  # noqa: F401: check dependencies before starting a heavy model.
        from fastapi.testclient import TestClient
        from sqlalchemy import select
        from portal_backend import Settings, create_app
        from portal_backend.db import User
    except ImportError:
        print("Missing backend dependencies; install the backend and NLP requirements.", file=sys.stderr)
        return 2
    work.mkdir(parents=True)
    state_file = work / "nlp-state.json"
    service_token = secrets.token_urlsafe(32)
    env = dict(os.environ)
    env.update({"NLP_SERVICE_TOKEN": service_token, "NLP_AUTH_MODE": "portal", "NLP_DEMO": "0",
                "HF_HUB_OFFLINE": "1", "TRANSFORMERS_OFFLINE": "1", "HF_HUB_DISABLE_TELEMETRY": "1",
                "HF_HUB_DISABLE_PROGRESS_BARS": "1", "TOKENIZERS_PARALLELISM": "false",
                "OMP_NUM_THREADS": "2", "MKL_NUM_THREADS": "2", "PYTHONUNBUFFERED": "1"})
    command = [sys.executable, "-B", str(NLP_ROOT / "run_portal.py"),
               "--model", str(model), "--revision", MODEL_REVISION,
               "--host", "127.0.0.1", "--port", "0",
               "--seed-dir", str(NLP_ROOT / "seed"),
               "--data-dir", str(work / "knowledge"),
               "--cache-dir", str((args.cache_dir or work / "vectors").resolve()),
               "--state-file", str(state_file)]
    records = []
    report = {"created_at_utc": datetime.now(timezone.utc).isoformat(),
              "auth_mode": "development_synthetic", "backend_transport": "in_process_ASGI_TestClient",
              "nlp_transport": "real_loopback_HTTP", "model": "intfloat/multilingual-e5-small",
              "model_revision": MODEL_REVISION, "google_sso_verified": False,
              "browser_ui_verified": False, "docker_verified": False,
              "production_database_used": False, "cases": records}
    process = None
    started = time.perf_counter()
    def check(name, passed, **details):
        records.append({"case": name, "passed": bool(passed), **details})
        if not passed:
            raise AssertionError(name)
    try:
        with (work / "nlp-process.log").open("wb") as log:
            process = subprocess.Popen(command, cwd=str(NLP_ROOT), env=env,
                                       stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT)
            print("NLP_STARTING: local model only; no credential output", flush=True)
            deadline = time.monotonic() + args.timeout
            announced = 0
            state = None
            while time.monotonic() < deadline:
                if process.poll() is not None:
                    raise RuntimeError("NLP process ended before readiness")
                if state_file.exists():
                    try:
                        candidate = json.loads(state_file.read_text(encoding="utf-8"))
                    except (ValueError, OSError):
                        candidate = None
                    if candidate and candidate.get("ready"):
                        state = candidate
                        break
                elapsed = int(time.perf_counter() - started)
                if elapsed >= announced + 30:
                    announced = elapsed
                    print("NLP_PREPARING_SECONDS=" + str(elapsed), flush=True)
                time.sleep(.5)
            if state is None:
                raise TimeoutError("NLP readiness deadline exceeded")
            upstream = urlsplit(state.get("url", ""))
            if (upstream.scheme != "http" or upstream.hostname != "127.0.0.1" or not upstream.port
                    or upstream.username or upstream.password or upstream.query or upstream.fragment
                    or state.get("auth_mode") != "portal"):
                raise RuntimeError("Unexpected NLP endpoint or authentication mode")
            report["nlp_startup_seconds"] = round(time.perf_counter() - started, 3)
            print("NLP_READY: checking synthetic-auth backend roundtrip", flush=True)
            settings = Settings(auth_mode="development", database_url="sqlite:///:memory:", testing=True,
                public_origin="http://localhost:8080", nlp_url=state["url"], nlp_service_token=service_token,
                dev_users_file=REPO_ROOT / "backend" / "seed" / "dev_users.json",
                frontend_dist=work / "no-frontend-build")
            app = create_app(settings)
            with TestClient(app, base_url=settings.public_origin) as client:
                def login(key):
                    initial = client.get("/api/session").json()
                    response = client.post("/api/development/login", json={"key": key}, headers={
                        "Origin": settings.public_origin, "X-CSRF-Token": initial["csrf_token"]})
                    if response.status_code != 200:
                        raise AssertionError("Synthetic development login failed")
                    return response.json()["csrf_token"]
                def headers(csrf):
                    return {"Origin": settings.public_origin, "X-CSRF-Token": csrf}
                query = {"business": "사업 1", "question": "연차는 어떻게 신청하나요?", "mode": "auto"}
                response = client.get("/api/nlp/documents", params={"business": "사업 1"})
                check("anonymous_is_blocked", response.status_code == 401, status=response.status_code)
                login("synthetic-pending")
                response = client.get("/api/nlp/documents", params={"business": "사업 1"})
                check("pending_user_is_blocked", response.status_code == 403, status=response.status_code)
                csrf = login("synthetic-member")
                response = client.post("/api/nlp/ask", json=query, headers=headers(csrf))
                check("approved_member_reaches_real_nlp", response.status_code == 200, status=response.status_code)
                result = response.json()
                if result.get("kind") == "candidates":
                    choice = next((c for c in result.get("candidates", [])
                                   if c.get("intent_key") == "annual_leave"), None)
                    if choice is not None:
                        response = client.post("/api/nlp/ask/" + str(result["log_id"]) + "/select",
                            json={"intent_key": choice["intent_key"], **({"qa_key": choice["qa_key"]}
                                  if choice.get("qa_key") is not None else {})}, headers=headers(csrf))
                        check("provided_candidate_can_be_selected", response.status_code == 200, status=response.status_code)
                        result = response.json()
                answer = result.get("answer", {})
                with (NLP_ROOT / "seed" / "qa.csv").open(encoding="utf-8-sig", newline="") as stream:
                    expected = next(r for r in csv.DictReader(stream) if r["qa_key"] == "QA-01")
                check("registered_annual_leave_answer", result.get("kind") == "answer"
                      and answer.get("qa_key") == "QA-01" and answer.get("text") == expected["answer"].strip(),
                      kind=result.get("kind"), qa_key=answer.get("qa_key"))
                sources = answer.get("sources", [])
                check("registered_source_page", bool(sources) and sources[0].get("page") == 1
                      and sources[0].get("title") == expected["source_doc"], page=sources[0].get("page") if sources else None)
                doc_id = sources[0]["document_id"]
                pdf_path = "/api/nlp/documents/" + quote(doc_id, safe="") + "/file"
                response = client.get(pdf_path, params={"business": "사업 1"}, headers={"Range": "bytes=0-3"})
                check("authorized_pdf_range", response.status_code == 206 and response.content == b"%PDF",
                      status=response.status_code, bytes=len(response.content))
                response = client.get("/api/nlp/documents", params={"business": "사업 2"})
                check("other_business_is_blocked", response.status_code == 403, status=response.status_code)
                response = client.get("/api/nlp/admin/knowledge")
                check("member_cannot_use_admin", response.status_code == 403, status=response.status_code)
                sensitive = "900101-1234567"
                response = client.post("/api/nlp/ask", json={**query, "question": "주민번호 " + sensitive + "로 신청해줘"},
                                       headers=headers(csrf))
                privacy = response.json()
                check("privacy_not_echoed", response.status_code == 200 and privacy.get("kind") == "privacy_warning"
                      and sensitive not in json.dumps(privacy, ensure_ascii=False), status=response.status_code,
                      kind=privacy.get("kind"))
                with app.state.session_factory.begin() as db:
                    user = db.scalar(select(User).where(User.subject == "development:synthetic-member"))
                    user.allowed_doc_ids = []
                response = client.post("/api/nlp/ask", json=query, headers=headers(csrf))
                restricted = response.json()
                check("db_allowlist_reaches_nlp", response.status_code == 200 and restricted.get("kind") == "no_answer"
                      and expected["answer"] not in json.dumps(restricted, ensure_ascii=False), status=response.status_code,
                      kind=restricted.get("kind"))
                response = client.get(pdf_path, params={"business": "사업 1"})
                check("restricted_pdf_is_blocked", response.status_code in {403, 404}
                      and not response.content.startswith(b"%PDF"), status=response.status_code)
                response = client.post("/api/logout", headers=headers(csrf))
                check("logout_succeeds", response.status_code == 200, status=response.status_code)
                response = client.get("/api/nlp/documents", params={"business": "사업 1"})
                check("logout_revokes_access", response.status_code == 401, status=response.status_code)
            report["successful"] = True
    except Exception as exc:
        # No raw exception messages, tokens, cookies, CSRF values or input bodies.
        report["successful"] = False
        report["error_type"] = type(exc).__name__
        print("ROUNDTRIP_FAILED=" + type(exc).__name__, flush=True)
    finally:
        if process is not None and process.poll() is None:
            process.terminate()
            try:
                process.wait(timeout=15)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=10)
        if state_file.exists():
            state_file.write_text(json.dumps({"ready": False, "stopped_by_test_runner": True}), encoding="utf-8")
        report["total_seconds"] = round(time.perf_counter() - started, 3)
        report["passed"] = sum(r["passed"] for r in records)
        report["total"] = len(records)
        args.report.parent.mkdir(parents=True, exist_ok=True)
        args.report.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
        print(json.dumps({"successful": report.get("successful", False), "passed": report["passed"],
                          "total": report["total"], "error_type": report.get("error_type")}, ensure_ascii=False), flush=True)
    return 0 if report.get("successful") else 1


if __name__ == "__main__":
    raise SystemExit(main())
