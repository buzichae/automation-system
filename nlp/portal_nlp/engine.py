"""Local semantic retrieval without generated answers or keyword replacement.

Adapter protocol: tokenizer, max_seq_length, encode_corpus(texts, prefix),
encode_query(text). Reuse one runtime when publishing new snapshot indexes.
"""
from __future__ import annotations
from copy import deepcopy
import hashlib
import json
import math
import os
from pathlib import Path
import threading
import time
import unicodedata
from urllib.parse import quote, urlsplit
import uuid

from .classifier import Classifier, Policy
from .dataset import Dataset, Example, Intent, split_values
from .privacy import detect_privacy, safe_question
from .retrieval_policy import RETRIEVAL_POLICY_VERSION

QUERY = "query: "
PASSAGE = "passage: "


def _vector(value, dimension=None):
    if hasattr(value, "tolist"):
        value = value.tolist()
    if not isinstance(value, (list, tuple)) or not value:
        raise ValueError("Embedding must be a nonempty vector")
    try:
        row = tuple(float(x) for x in value)
    except (TypeError, ValueError, OverflowError) as exc:
        raise ValueError("Invalid embedding vector") from exc
    if dimension is not None and len(row) != dimension:
        raise ValueError("Embedding dimension mismatch")
    if not all(math.isfinite(x) for x in row):
        raise ValueError("Embedding contains non-finite values")
    norm = math.hypot(*row)
    if not math.isfinite(norm) or norm == 0:
        raise ValueError("Embedding has invalid norm")
    return tuple(x / norm for x in row)


class SemanticRuntime:
    """Thread-safe lazy local model and content/prefix/model keyed JSON cache."""
    def __init__(self, model: str, revision: str | None, cache_dir: Path,
                 allow_download=False, model_id="intfloat/multilingual-e5-small"):
        self.model = str(model)
        self.revision = revision
        self.model_id = model_id
        self.cache_dir = Path(cache_dir)
        self.allow_download = bool(allow_download)
        self._lock = threading.RLock()
        self._encoder = None
        self._dimension = None
        self._memory = {}

    def _load(self):
        if self._encoder is None:
            try:
                from sentence_transformers import SentenceTransformer
            except ImportError as exc:
                raise RuntimeError("로컬 임베딩 실행 의존성이 설치되지 않았습니다.") from exc
            encoder = SentenceTransformer(self.model, revision=self.revision,
                                          local_files_only=not self.allow_download,
                                          device="cpu")
            dimension_method = getattr(encoder, "get_embedding_dimension", None)
            dimension = (dimension_method() if dimension_method is not None
                         else encoder.get_sentence_embedding_dimension())
            if not isinstance(dimension, int) or dimension < 1:
                raise ValueError("Invalid model embedding dimension")
            self._dimension = dimension
            self._encoder = encoder

    @property
    def tokenizer(self):
        with self._lock:
            self._load()
            return self._encoder.tokenizer

    @property
    def max_seq_length(self):
        with self._lock:
            self._load()
            limit = int(self._encoder.max_seq_length)
            token_limit = int(getattr(self._encoder.tokenizer, "model_max_length", limit))
            return min(limit, token_limit)

    def tokenize(self, text, **kwargs):
        # Fast tokenizers can mutate truncation/padding state during encode.
        with self._lock:
            self._load()
            return self._encoder.tokenizer(text, **kwargs)

    def _key(self, text, prefix):
        first = self._encoder[0] if hasattr(self._encoder, "__getitem__") else None
        config = getattr(getattr(first, "auto_model", None), "config", None)
        payload = [self.model, self.model_id, self.revision,
                   getattr(config, "_commit_hash", None), self.max_seq_length, prefix, text]
        return hashlib.sha256(json.dumps(payload, ensure_ascii=False).encode()).hexdigest()

    def _encode(self, texts, prefix, cache):
        if prefix not in (QUERY, PASSAGE):
            raise ValueError("Unsupported embedding prefix")
        texts = list(texts)
        if not texts:
            return []
        if any(not isinstance(text, str) or not text.strip() for text in texts):
            raise ValueError("Embedding text must be nonempty")
        with self._lock:
            self._load()
            rows, missing = {}, {}
            if cache:
                self.cache_dir.mkdir(parents=True, exist_ok=True)
            for i, text in enumerate(texts):
                key = self._key(text, prefix)
                cached = self._memory.get(key) if cache else None
                file = self.cache_dir / (key + ".json")
                if cached is None and cache and file.is_file():
                    try:
                        cached = json.loads(file.read_text(encoding="utf-8"))
                    except (ValueError, OSError) as exc:
                        raise ValueError("Invalid embedding cache") from exc
                if cached is not None:
                    rows[i] = _vector(cached, self._dimension)
                    self._memory[key] = rows[i]
                else:
                    missing.setdefault(key, (text, []))[1].append(i)
            if missing:
                encoded = self._encoder.encode([prefix + item[0] for item in missing.values()],
                    normalize_embeddings=True, convert_to_numpy=True, show_progress_bar=False)
                if len(encoded) != len(missing):
                    raise ValueError("Embedding row count mismatch")
                for (key, (_, indexes)), raw in zip(missing.items(), encoded):
                    row = _vector(raw, self._dimension)
                    if cache:
                        target = self.cache_dir / (key + ".json")
                        temporary = self.cache_dir / (key + "." + uuid.uuid4().hex + ".tmp")
                        try:
                            temporary.write_text(json.dumps(row, allow_nan=False), encoding="utf-8")
                            os.replace(temporary, target)
                        finally:
                            temporary.unlink(missing_ok=True)
                        self._memory[key] = row
                    for i in indexes:
                        rows[i] = row
            return [rows[i] for i in range(len(texts))]

    def encode_corpus(self, texts, prefix=QUERY):
        return self._encode(texts, prefix, True)

    def encode_query(self, text):
        # User queries are never persisted in the corpus cache.
        return self._encode([text], QUERY, False)[0]


def _visible(row, business):
    scope = split_values(row.get("business", ""))
    return row.get("active", True) is True and (not scope or business in scope)


def _example_question_key(value):
    normalized = unicodedata.normalize("NFKC", value).casefold()
    return "".join(character for character in normalized if not character.isspace()).rstrip("?!.。")


def _internal_path(value):
    if not isinstance(value, str) or not value.startswith("/"):
        return None
    if value.startswith("//") or "\\" in value or any(ord(c) < 32 for c in value):
        return None
    parts = urlsplit(value)
    return value if not parts.scheme and not parts.netloc else None


class _ScoredRanker:
    name = "local_semantic"
    def __init__(self, scores):
        self.scores = scores
    def score(self, query):
        return self.scores


class PortalEngine:
    """Independent snapshot index; publish a new instance on administrator edits."""
    def __init__(self, runtime, data: dict):
        self.runtime = runtime
        self._data = deepcopy(data)
        self.revision = int(self._data.get("revision", 0))
        self._settings = deepcopy(self._data.get("settings", {}))
        self.policy = Policy(answer_threshold=float(self.settings.get("answer_threshold", .92)),
            no_answer_threshold=float(self.settings.get("no_answer_threshold", .88)),
            minimum_margin=float(self.settings.get("minimum_margin", .04)),
            top_k=3, enable_direct_match=True)
        self.qa_min_score = self._threshold("qa_min_score", .86)
        self.qa_min_margin = self._threshold("qa_min_margin", .025)
        self.document_min_score = self._threshold("document_min_score", .72)
        # Clarification is distinct from automatic answering. Existing saved
        # snapshots without these optional fields retain their old thresholds.
        self.qa_candidate_min_score = min(self.qa_min_score,
            self._threshold("qa_candidate_min_score", self.qa_min_score))
        self.qa_direct_min_score = max(self.qa_min_score,
            self._threshold("qa_direct_min_score", self.qa_min_score))
        self.candidate_intent_floor = min(self.policy.no_answer_threshold,
            self._threshold("candidate_intent_floor", self.policy.no_answer_threshold))
        self.candidate_document_min_score = max(self.document_min_score,
            self._threshold("candidate_document_min_score", self.document_min_score))
        self.candidate_page_min_margin = self._threshold("candidate_page_min_margin", 0.)
        self.document_direct_min_score = max(self.document_min_score,
            self._threshold("document_direct_min_score", self.document_min_score))
        self._settings.update(qa_candidate_min_score=self.qa_candidate_min_score,
            qa_direct_min_score=self.qa_direct_min_score, candidate_intent_floor=self.candidate_intent_floor,
            candidate_document_min_score=self.candidate_document_min_score,
            candidate_page_min_margin=self.candidate_page_min_margin,
            document_direct_min_score=self.document_direct_min_score)
        self._data["settings"] = deepcopy(self._settings)
        self._intents = {r["intent_key"]: r for r in self._data.get("intents", []) if r.get("active", True) is True}
        self._qa = {r["qa_key"]: r for r in self._data.get("qa", []) if r.get("active", True) is True}
        self._documents = {r["id"]: r for r in self._data.get("documents", []) if r.get("active", True) is True}
        intents = {k: Intent(k, r["name"], split_values(r.get("business", "")), r["target_type"], r["target"])
                   for k, r in self._intents.items()}
        examples = [Example(r["intent_key"], r["example"]) for r in self._data.get("examples", [])
                    if r.get("active", True) is True and r["intent_key"] in intents]
        self.dataset = Dataset(intents, examples, self._qa, self._documents, [], {})
        self._dimension = None
        self._example_vectors = self._corpus([r.text for r in examples], QUERY)
        self._qa_keys = tuple(self._qa)
        self._qa_vectors = dict(zip(self._qa_keys, self._corpus([self._qa[k]["question"] for k in self._qa_keys], QUERY)))
        self._chunks = tuple(chunk for doc in self._documents.values() for chunk in self._chunks_for(doc))
        self._chunk_vectors = self._corpus([c["embedding_text"] for c in self._chunks], PASSAGE)

    @property
    def data(self):
        return deepcopy(self._data)

    @property
    def settings(self):
        return deepcopy(self._settings)

    @property
    def policy_version(self):
        return RETRIEVAL_POLICY_VERSION

    def _threshold(self, name, default):
        raw = self._settings.get(name, default)
        if isinstance(raw, bool) or not isinstance(raw, (int, float)):
            raise ValueError("Invalid retrieval threshold")
        value = float(raw)
        if not math.isfinite(value) or not 0 <= value <= 1:
            raise ValueError("Invalid retrieval threshold")
        return value

    def _corpus(self, texts, prefix):
        if not texts:
            return ()
        raw = self.runtime.encode_corpus(texts, prefix=prefix)
        if len(raw) != len(texts):
            raise ValueError("Embedding row count mismatch")
        result = []
        for row in raw:
            row = _vector(row, self._dimension)
            if self._dimension is None:
                self._dimension = len(row)
            result.append(row)
        return tuple(result)

    def _chunks_for(self, doc):
        if doc.get("status", "ready") != "ready":
            return
        tokenizer = getattr(self.runtime, "tokenize", None)
        if tokenizer is None:
            tokenizer = self.runtime.tokenizer
        limit = int(self.runtime.max_seq_length)
        size = int(self.settings.get("chunk_tokens", 384))
        overlap = int(self.settings.get("chunk_overlap", 40))
        if size < 1 or overlap < 0 or overlap >= size or limit < 1:
            raise ValueError("Invalid document chunk settings")
        header = PASSAGE + doc["title"] + "\n"
        overhead = len(tokenizer(header, add_special_tokens=True)["input_ids"])
        budget = min(size, limit - overhead)
        if budget < 1:
            return
        for page in doc.get("pages", []):
            number = int(page["page"])
            if number < 1 or number > int(doc.get("page_count", 0)):
                raise ValueError("Invalid document page number")
            text = page["text"]
            if not text.strip():
                continue
            offsets = tokenizer(text, add_special_tokens=False, return_offsets_mapping=True).get("offset_mapping")
            if offsets is None:
                raise ValueError("Document indexing requires tokenizer offsets")
            offsets = [(int(a), int(b)) for a, b in offsets if b > a]
            if any(a < 0 or b > len(text) or a >= b for a, b in offsets):
                raise ValueError("Invalid tokenizer offsets")
            start = 0
            while start < len(offsets):
                end = min(len(offsets), start + budget)
                while end > start:
                    a, b = offsets[start][0], offsets[end - 1][1]
                    passage = doc["title"] + "\n" + text[a:b]
                    if len(tokenizer(PASSAGE + passage, add_special_tokens=True)["input_ids"]) <= limit:
                        break
                    end -= 1
                if end <= start:
                    raise ValueError("Document token budget cannot fit a source token")
                yield {"document_id": doc["id"], "title": doc["title"], "page": number,
                       "quote": text[a:b], "embedding_text": passage}
                if end == len(offsets):
                    break
                start = max(start + 1, end - min(overlap, end - start - 1))

    def _allowed_docs(self, business, allowlist):
        return {k for k, r in self._documents.items() if _visible(r, business)
                and (allowlist is None or k in allowlist)}

    def allowed_documents(self, business, allowed_doc_ids=None):
        allowed = self._allowed_docs(business, allowed_doc_ids)
        return [{k: deepcopy(r.get(k)) for k in ("id", "title", "business", "page_count", "status")}
                for key, r in self._documents.items() if key in allowed]

    def _qa_allowed(self, qa, business, docs, doc_allowlist):
        if not _visible(qa, business):
            return False
        doc = qa.get("source_doc_id", "")
        if doc:
            if doc not in docs:
                return False
            page = qa.get("source_page")
            return isinstance(page, int) and 1 <= page <= int(self._documents[doc].get("page_count", 0))
        return doc_allowlist is None

    def _route_qas(self, intent, business, docs, doc_allowlist):
        keys = intent.get("qa_keys") or [intent.get("target")]
        return [k for k in dict.fromkeys(keys) if k in self._qa
                and self._qa_allowed(self._qa[k], business, docs, doc_allowlist)]

    def _scope(self, business, doc_allowlist, intent_allowlist):
        docs = self._allowed_docs(business, doc_allowlist)
        intents = set()
        for key, intent in self._intents.items():
            if not _visible(intent, business) or (intent_allowlist is not None and key not in intent_allowlist):
                continue
            kind = intent["target_type"]
            if kind == "QA" and not self._route_qas(intent, business, docs, doc_allowlist):
                continue
            if kind == "DOC" and intent["target"] not in docs:
                continue
            intents.add(key)
        return docs, intents

    @staticmethod
    def _score(a, b):
        return max(-1., min(1., sum(x * y for x, y in zip(a, b))))

    @staticmethod
    def _step(title, detail, status="done"):
        return {"title": title, "detail": detail, "status": status}

    def _result(self, kind, question, trace, started, message, **extra):
        return dict(kind=kind, question=question, message=message, trace=trace,
                    elapsed_ms=round((time.perf_counter() - started) * 1000, 2),
                    revision=self.revision, answer_generated=False, **extra)

    def _guard(self, question, started):
        if not isinstance(question, str) or not question.strip():
            raise ValueError("Question must be nonempty text")
        if detect_privacy(question):
            return self._result("privacy_warning", safe_question(question),
                [self._step("개인정보 확인", "개인정보 패턴을 감지해 검색을 중단했습니다.", "blocked")],
                started, "개인정보를 지운 뒤 다시 질문해 주세요.")
        if len(question) > 2000:
            raise ValueError("Question exceeds the 2000-character limit")
        return None

    def _none(self, question, trace, started):
        return self._result("no_answer", question, trace + [self._step("답변 확인", "권한 범위에서 기준을 충족하는 등록 답변이나 문서 구절을 찾지 못했습니다.", "unavailable")],
                            started, "확인할 수 있는 답변이 없습니다. 질문을 더 구체적으로 적어 주세요.")

    def _source(self, doc_id, page, text=None):
        source = {"document_id": doc_id, "title": self._documents[doc_id]["title"],
                  "page": page, "url": "/api/documents/" + quote(doc_id, safe="") + "/file#page=" + str(page)}
        if text is not None:
            source["quote"] = text
        return source

    def _qa_answer(self, question, key, trace, started):
        qa = self._qa[key]
        sources = [self._source(qa["source_doc_id"], qa["source_page"])] if qa.get("source_doc_id") else []
        return self._result("answer", question, trace + [self._step("등록 답변 확인", "등록된 질문과 답변을 그대로 표시합니다.")],
            started, "등록된 답변입니다.", answer={"title": qa["question"], "text": qa["answer"],
            "qa_key": key, "mode": "registered_qa", "sources": sources})

    def _documents_answer(self, question, vector, docs, trace, started):
        scored = [(self._score(vector, v), c) for c, v in zip(self._chunks, self._chunk_vectors)
                  if c["document_id"] in docs]
        if not scored:
            return self._none(question, trace, started)
        score, chunk = max(scored, key=lambda item: item[0])
        trace = trace + [self._step("문서 구절 비교", "허용된 문서의 페이지별 구절과 질문의 의미 유사도를 비교했습니다.")]
        if score < self.document_direct_min_score:
            return self._none(question, trace, started)
        source = self._source(chunk["document_id"], chunk["page"], chunk["quote"])
        return self._result("answer", question, trace, started, "문서 원문에서 찾은 구절입니다.",
            answer={"title": chunk["title"], "text": chunk["quote"], "mode": "document_quote", "sources": [source]})

    def _route(self, question, key, vector, business, docs, doc_allowlist, trace, started, qa_key=None,
               allow_direct=True):
        intent = self._intents[key]
        kind = intent["target_type"]
        if kind == "QA":
            keys = self._route_qas(intent, business, docs, doc_allowlist)
            if qa_key is not None:
                return self._qa_answer(question, qa_key, trace, started) if qa_key in keys else self._none(question, trace, started)
            ranked = sorted(((k, self._score(vector, self._qa_vectors[k])) for k in keys), key=lambda p: (-p[1], p[0]))
            trace = trace + [self._step("등록 질문 비교", "선택된 분류에 연결된 허용 질문을 비교했습니다.")]
            if not ranked or ranked[0][1] < self.qa_candidate_min_score:
                return self._none(question, trace, started)
            close_second = (len(ranked) > 1 and ranked[1][1] >= self.qa_candidate_min_score
                            and ranked[0][1] - ranked[1][1] < self.qa_min_margin)
            if not allow_direct or ranked[0][1] < self.qa_direct_min_score or close_second:
                candidates = [{"label": self._qa[k]["question"], "intent_key": key, "qa_key": k, "score": score}
                              for k, score in ranked[:3] if score >= self.qa_candidate_min_score
                              and (k == ranked[0][0] or ranked[0][1] - score < self.qa_min_margin)]
                return self._result("candidates", question, trace, started,
                    "관련 등록 질문을 선택해 주세요. 선택 전에는 답변을 단정하지 않습니다.", candidates=candidates)
            return self._qa_answer(question, ranked[0][0], trace, started)
        if qa_key is not None:
            return self._none(question, trace, started)
        if kind == "DOC":
            return self._documents_answer(question, vector, docs & {intent["target"]}, trace, started)
        if kind == "SCREEN":
            route = _internal_path(self.settings.get("screen_routes", {}).get(intent["target"]))
            return self._result("screen", question, trace + [self._step("화면 경로 확인", "등록된 내부 경로를 확인했습니다." if route else "연결 가능한 내부 경로가 등록되지 않았습니다.", "done" if route else "unavailable")],
                started, "연결된 화면입니다." if route else "이 화면은 아직 연결되지 않았습니다.",
                screen={"label": intent["name"], "path": route, "available": route is not None})
        return self._none(question, trace, started)

    def _page_scores(self, vector, docs):
        scores = {}
        for chunk, embedding in zip(self._chunks, self._chunk_vectors):
            if chunk["document_id"] in docs:
                page = (chunk["document_id"], chunk["page"])
                scores[page] = max(scores.get(page, -1.), self._score(vector, embedding))
        return scores

    def _recover_candidates(self, question, vector, scores, business, docs, intents,
                            doc_allowlist, trace, started):
        """Recover selectable facts only when question, intent and source agree.

        Never turn this lower-confidence recovery into an automatic answer.
        No lexical trigger rules or evaluation labels enter this path.
        """
        if self.candidate_intent_floor >= self.policy.no_answer_threshold:
            return self._none(question, trace, started)
        scored_pages = self._page_scores(vector, docs)
        if not scored_pages:
            return self._none(question, trace, started)
        ordered_pages = sorted(scored_pages.items(), key=lambda item: item[1], reverse=True)
        best_page, page_score = ordered_pages[0]
        runner_up = ordered_pages[1][1] if len(ordered_pages) > 1 else 0.
        if (page_score < self.candidate_document_min_score
                or page_score - runner_up < self.candidate_page_min_margin):
            return self._none(question, trace, started)
        permitted_qas = {qa_key for key in intents if self._intents[key]["target_type"] == "QA"
                        for qa_key in self._route_qas(self._intents[key], business, docs, doc_allowlist)}
        qa_scores = {key: self._score(vector, self._qa_vectors[key]) for key in permitted_qas}
        global_qa_score = max(qa_scores.values(), default=-1.)
        intent_scores = {}
        for example, score in zip(self.dataset.examples, scores):
            if example.intent_key in intents:
                intent_scores[example.intent_key] = max(intent_scores.get(example.intent_key, -1.), score)
        recovered = {}
        for key in sorted(intents):
            intent = self._intents[key]
            if intent_scores.get(key, -1.) < self.candidate_intent_floor or intent["target_type"] != "QA":
                continue
            for qa_key in self._route_qas(intent, business, docs, doc_allowlist):
                qa = self._qa[qa_key]
                if (qa.get("source_doc_id"), qa.get("source_page")) != best_page:
                    continue
                score = qa_scores[qa_key]
                if score >= self.qa_candidate_min_score and global_qa_score - score <= self.qa_min_margin:
                    candidate = {"label": qa["question"], "intent_key": key, "qa_key": qa_key, "score": score}
                    old = recovered.get(qa_key)
                    if old is None or (score, key) > (old["score"], old["intent_key"]):
                        recovered[qa_key] = candidate
        # A supported topic may still need a payment-method or other QA choice.
        # Retain nearby questions in that same authorized topic, not just the
        # anchor page, while demanding evidence on each additional source page.
        anchored = dict(recovered)
        for anchor in anchored.values():
            key = anchor["intent_key"]
            for qa_key in self._route_qas(self._intents[key], business, docs, doc_allowlist):
                qa, score = self._qa[qa_key], qa_scores[qa_key]
                source_score = scored_pages.get((qa.get("source_doc_id"), qa.get("source_page")), -1.)
                if (score >= self.qa_candidate_min_score and source_score >= self.candidate_document_min_score
                        and 0 <= anchor["score"] - score < self.qa_min_margin and qa_key not in recovered):
                    recovered[qa_key] = {"label": qa["question"], "intent_key": key, "qa_key": qa_key, "score": score}
        candidates = sorted(recovered.values(), key=lambda c: (-c["score"], c["qa_key"], c["intent_key"]))[:3]
        if not candidates:
            return self._none(question, trace, started)
        trace = trace + [self._step("등록 질문 재확인", "분류 예시·등록 질문·허용 근거 페이지가 함께 맞는 후보만 제시했습니다.")]
        return self._result("candidates", question, trace, started,
            "확실히 답하기 어려워 관련 등록 질문을 제시합니다. 맞는 질문을 선택해 주세요.", candidates=candidates)

    def _example_faqs(self, business, allowed_doc_ids, allowed_intent_keys):
        """Build the public quick-pick list from this authorized snapshot, not classifier examples."""
        docs, intents = self._scope(business, allowed_doc_ids, allowed_intent_keys)
        keys = {key for intent in self._intents.values() if intent["intent_key"] in intents
                and intent["target_type"] == "QA" for key in self._route_qas(intent, business, docs, allowed_doc_ids)}
        identities = {}
        for key in self._qa_keys:
            if key in keys:
                identity = _example_question_key(self._qa[key]["question"])
                identities.setdefault(identity, []).append(key)
        result = []
        for key in self._qa_keys:
            if key not in keys:
                continue
            qa = self._qa[key]
            question = qa["question"].strip()
            identity = _example_question_key(question)
            if (not identity or len(identities[identity]) != 1 or detect_privacy(question)
                    or not qa.get("source_doc_id")):
                continue
            # Bound to the same business, knowledge revision and canonical FAQ.
            # The ID is a selector, not an authorization token.
            binding = json.dumps([self.revision, business, key, question], ensure_ascii=False, separators=(",", ":"))
            selector = hashlib.sha256(binding.encode("utf-8")).hexdigest()[:32]
            result.append((selector, question, key))
            if len(result) == 4:
                break
        return result

    def faq_examples(self, business, allowed_doc_ids=None, allowed_intent_keys=None):
        return [{"example_id": selector, "label": question, "question": question}
                for selector, question, _ in self._example_faqs(business, allowed_doc_ids, allowed_intent_keys)]

    def answer_example(self, example_id, question, business, allowed_doc_ids=None, allowed_intent_keys=None):
        started = time.perf_counter()
        guarded = self._guard(question, started)
        if guarded:
            return guarded
        for selector, registered, key in self._example_faqs(business, allowed_doc_ids, allowed_intent_keys):
            if selector == example_id and registered == question.strip():
                trace = [self._step("예시 질문 확인", "현재 사업에서 열람할 수 있는 등록 질문과 근거를 다시 확인했습니다.")]
                return self._qa_answer(registered, key, trace, started)
        return None

    def ask(self, question: str, business: str, mode="auto", allowed_doc_ids=None, allowed_intent_keys=None):
        started = time.perf_counter()
        guarded = self._guard(question, started)
        if guarded:
            return guarded
        if mode not in ("auto", "documents"):
            raise ValueError("Unsupported question mode")
        docs, intents = self._scope(business, allowed_doc_ids, allowed_intent_keys)
        trace = [self._step("개인정보 확인", "검색을 차단하는 개인정보 패턴이 없습니다."),
                 self._step("열람 범위 확인", "허용된 사업과 지식 범위만 검색합니다.")]
        if (mode == "documents" and not docs) or (mode == "auto" and not intents):
            return self._none(question, trace, started)
        vector = _vector(self.runtime.encode_query(question), self._dimension)
        if mode == "documents":
            return self._documents_answer(question, vector, docs, trace, started)
        scores = [self._score(vector, v) for v in self._example_vectors]
        prediction = Classifier(self.dataset, _ScoredRanker(scores), self.policy).predict(question, business, intents)
        trace.append(self._step("질문 분류", "질문과 등록 예시의 의미 유사도를 비교했습니다."))
        if prediction["decision"] == "no_answer":
            return self._recover_candidates(question, vector, scores, business, docs, intents,
                                            allowed_doc_ids, trace, started)
        if prediction["decision"] == "intent_match":
            return self._route(question, prediction["candidates"][0]["intent_key"], vector, business, docs, allowed_doc_ids, trace, started)
        eligible = [r for r in prediction["candidates"] if r["score"] >= self.policy.no_answer_threshold]
        if len(eligible) == 1 and eligible[0]["target_type"] == "QA":
            return self._route(question, eligible[0]["intent_key"], vector, business, docs,
                               allowed_doc_ids, trace, started, allow_direct=False)
        if len(eligible) > 1 and all(row["target_type"] == "QA" for row in eligible):
            keys = {key for row in eligible
                    for key in self._route_qas(self._intents[row["intent_key"]], business, docs, allowed_doc_ids)}
            support = {key: self._score(vector, self._qa_vectors[key]) for key in keys}
            if not support or max(support.values()) < self.qa_min_score:
                pages = self._page_scores(vector, docs)
                best_page, page_score = max(pages.items(), key=lambda item: item[1]) if pages else (None, -1.)
                grounded = page_score >= self.candidate_document_min_score and any(
                    score >= self.qa_candidate_min_score
                    and (self._qa[key].get("source_doc_id"), self._qa[key].get("source_page")) == best_page
                    for key, score in support.items())
                if not grounded:
                    return self._none(question, trace, started)
        candidates = [{"label": r["name"], "intent_key": r["intent_key"], "score": r["score"]}
                      for r in eligible]
        return self._result("candidates", question, trace, started, "어떤 내용인지 선택해 주세요.", candidates=candidates[:3])

    def select(self, question, intent_key, business, qa_key=None, allowed_doc_ids=None, allowed_intent_keys=None):
        started = time.perf_counter()
        guarded = self._guard(question, started)
        if guarded:
            return guarded
        docs, intents = self._scope(business, allowed_doc_ids, allowed_intent_keys)
        trace = [self._step("선택 권한 확인", "선택한 분류와 근거의 열람 범위를 다시 확인했습니다.")]
        if intent_key not in intents:
            return self._none(question, trace, started)
        vector = _vector(self.runtime.encode_query(question), self._dimension)
        return self._route(question, intent_key, vector, business, docs, allowed_doc_ids, trace, started, qa_key)
