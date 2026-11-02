"""Guard, scope and aggregate unique intent candidates. Never generate answers."""
from __future__ import annotations
from dataclasses import asdict, dataclass
import math
from .dataset import Dataset
from .privacy import detect_privacy
from .rankers import Ranker


@dataclass(frozen=True)
class Policy:
    answer_threshold: float = 0.60
    no_answer_threshold: float = 0.20
    minimum_margin: float = 0.04
    top_k: int = 3
    enable_direct_match: bool = False

    def __post_init__(self):
        if not 0 <= self.no_answer_threshold <= self.answer_threshold <= 1:
            raise ValueError("Require 0 <= no_answer_threshold <= answer_threshold <= 1")
        if not 0 <= self.minimum_margin <= 1 or self.top_k < 1:
            raise ValueError("Invalid margin or candidate count")


class Classifier:
    def __init__(self, dataset: Dataset, ranker: Ranker, policy: Policy | None = None):
        self.dataset = dataset
        self.ranker = ranker
        self.policy = policy or Policy()

    def predict(self, question: str, business: str | None = None,
                allowed_intent_keys: set[str] | None = None) -> dict:
        if not isinstance(question, str) or not question.strip():
            raise ValueError("Question must be nonempty text")
        kinds = detect_privacy(question)
        if kinds:
            return {"decision": "privacy_warning", "candidates": [], "privacy_types": kinds,
                    "message": "개인정보를 지운 뒤 다시 질문해 주세요.", "engine": self.ranker.name}
        if len(question) > 2000:
            raise ValueError("Question exceeds the 2000-character limit")
        allowed = self.dataset.allowed_keys(business)
        if allowed_intent_keys is not None:
            # Must come from authenticated backend context, not trusted request input.
            allowed &= allowed_intent_keys
        scores = self.ranker.score(question)
        if len(scores) != len(self.dataset.examples):
            raise RuntimeError("Ranker output size does not match indexed examples")
        best = {}
        for example, raw in zip(self.dataset.examples, scores):
            if example.intent_key not in allowed:
                continue
            value = float(raw)
            if not math.isfinite(value):
                raise RuntimeError("Ranker returned a non-finite score")
            if value > 0:
                best[example.intent_key] = max(best.get(example.intent_key, -1.0), value)
        ranked = sorted(best.items(), key=lambda item: (-item[1], item[0]))[:self.policy.top_k]
        candidates = []
        for key, score in ranked:
            item = self.dataset.intents[key]
            candidates.append({"intent_key": key, "name": item.name, "score": score,
                               "target_type": item.target_type, "target": item.target})
        first = candidates[0]["score"] if candidates else 0.0
        second = candidates[1]["score"] if len(candidates) > 1 else 0.0
        margin = first - second
        eligible = bool(candidates and first >= self.policy.answer_threshold
                        and margin >= self.policy.minimum_margin)
        if not candidates or first < self.policy.no_answer_threshold:
            decision = "no_answer"
        elif eligible and self.policy.enable_direct_match:
            decision = "intent_match"
        else:
            decision = "candidates"
        return {"decision": decision, "candidates": candidates, "score": first,
                "margin": margin, "engine": self.ranker.name,
                "direct_match_eligible": eligible,
                "score_is_probability": False, "policy": asdict(self.policy),
                "answer_generated": False}
