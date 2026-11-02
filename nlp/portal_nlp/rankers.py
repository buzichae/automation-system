"""Comparable keyword / embedding / hybrid example-ranking engines."""
from __future__ import annotations
import hashlib
import json
import math
import re
from collections import Counter
from pathlib import Path
from typing import Protocol


class Ranker(Protocol):
    name: str
    def score(self, query: str) -> list[float]: ...


def features(text: str) -> Counter[str]:
    text = re.sub(r"\s+", " ", text.casefold()).strip()
    parts = re.findall(r"[가-힣a-z0-9]+", text)
    result = Counter("w:" + item for item in parts)
    compact = "".join(parts)
    for length in (2, 3, 4):
        result.update("c:" + compact[start:start + length]
                      for start in range(max(0, len(compact) - length + 1)))
    return result


class KeywordRanker:
    """Word + Korean character n-gram TF-IDF cosine; no morphology dependency."""
    name = "keyword"

    def __init__(self, texts: list[str]):
        counters = [features(text) for text in texts]
        frequency = Counter(term for counter in counters for term in counter)
        self.idf = {term: math.log((1 + len(texts)) / (1 + count)) + 1
                    for term, count in frequency.items()}
        self.vectors = [self._vector(counter) for counter in counters]

    def _vector(self, counter: Counter[str]) -> dict[str, float]:
        weighted = {term: (1 + math.log(count)) * self.idf[term]
                    for term, count in counter.items() if term in self.idf}
        norm = math.sqrt(sum(value * value for value in weighted.values())) or 1
        return {term: value / norm for term, value in weighted.items()}

    def score(self, query: str) -> list[float]:
        vector = self._vector(features(query))
        return [sum(value * other.get(term, 0) for term, value in vector.items())
                for other in self.vectors]


class EmbeddingRanker:
    """Precompute examples. Network/model downloads require explicit opt-in."""
    name = "embedding"

    def __init__(self, texts: list[str], model_name: str, cache_dir: str | Path,
                 revision: str | None = None, allow_download: bool = False,
                 device: str = "cpu", prefix_scheme: str = "auto"):
        try:
            import numpy as np
            from sentence_transformers import SentenceTransformer
        except ImportError as exc:
            raise RuntimeError("Embedding dependencies missing. Install: pip install -e '.[embedding]'") from exc
        self.np = np
        self.scheme = ("e5" if "e5" in model_name.casefold() else "none") if prefix_scheme == "auto" else prefix_scheme
        self.model_name = model_name
        self.revision = revision
        self.device = device
        self.model = SentenceTransformer(model_name, revision=revision, device=device,
                                         local_files_only=not allow_download)
        # Intent example matching is symmetric: E5 uses query: on both sides.
        self.query_prefix = "query: " if self.scheme == "e5" else ""
        key = hashlib.sha256(json.dumps({"texts": texts, "model": model_name,
                    "revision": revision, "scheme": self.scheme,
                    "max_seq_length": self.model.max_seq_length},
                    ensure_ascii=False, sort_keys=True).encode()).hexdigest()
        cache_dir = Path(cache_dir)
        cache_dir.mkdir(parents=True, exist_ok=True)
        cache_file = cache_dir / (key + ".npy")
        if cache_file.exists():
            self.vectors = np.load(cache_file, allow_pickle=False)
            if self.vectors.ndim != 2 or len(self.vectors) != len(texts):
                raise RuntimeError("Invalid embedding cache; remove this cache file and rebuild")
        else:
            self.vectors = self.model.encode([self.query_prefix + text for text in texts],
                        normalize_embeddings=True, convert_to_numpy=True, show_progress_bar=False)
            with cache_file.open("wb") as stream:
                np.save(stream, self.vectors, allow_pickle=False)

    def score(self, query: str) -> list[float]:
        vector = self.model.encode([self.query_prefix + query], normalize_embeddings=True,
                                  convert_to_numpy=True, show_progress_bar=False)[0]
        return (self.vectors @ vector).tolist()


class HybridRanker:
    """Reciprocal-rank fusion; its rank score is NOT a calibrated confidence."""
    name = "hybrid"

    def __init__(self, keyword: Ranker, embedding: Ranker, rank_constant: int = 60):
        if rank_constant < 1:
            raise ValueError("rank_constant must be positive")
        self.keyword = keyword
        self.embedding = embedding
        self.rank_constant = rank_constant

    def score(self, query: str) -> list[float]:
        raw_lists = [self.keyword.score(query), self.embedding.score(query)]
        if len(raw_lists[0]) != len(raw_lists[1]):
            raise RuntimeError("Hybrid rankers have different index sizes")
        fused = [0.0] * len(raw_lists[0])
        for scores in raw_lists:
            order = sorted(range(len(scores)), key=lambda index: (-scores[index], index))
            for rank, index in enumerate(order, 1):
                if scores[index] > 0:
                    fused[index] += 1 / (self.rank_constant + rank)
        maximum = 2 / (self.rank_constant + 1)
        return [score / maximum for score in fused]
