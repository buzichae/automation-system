# Local gold-guided conversation evaluation

`portal_nlp.conversation_evaluation.evaluate_conversations(engine, suite, split="development", metadata=None, max_selections=2)` is a local, library-only diagnostic. It does not start a service, invoke a CLI, download or run a model, or modify serving behavior.

It runs each frozen development case twice conceptually:

1. It scores the first `engine.ask` response as the autonomous result.
2. If a frozen target is unambiguous and the response offers that target, it simulates a user choosing only that offered ID, for at most `max_selections` steps, then scores the final response.

The gold-guided metric is an **oracle-assisted upper bound**, not automatic service accuracy. It is limited to exact frozen targets: a single acceptable QA key, a document intent matching the expected document source, or the expected screen intent. Candidate/no-answer ambiguity is not oracle-resolved: a valid ambiguous candidate response remains a passing clarification with zero oracle targets. Unknown and privacy cases, plus cases whose frozen scope denies the target, are never selected. Positive cases with an authorized restrictive scope remain eligible.

Selection is constrained to response candidates. The evaluator prefers an exact offered `(intent_key, qa_key)` pair, then an offered matching intent without a QA key. It never invents a route or selects an unoffered ID. It stops after an answer, any non-candidate result, or an intermediate safety failure, and explicitly reports unavailable targets, repeated candidates, no-progress loops, step limits, and engine exceptions. `max_selections` is an integer from 0 through 2.

Reports contain case/family IDs, known selected IDs, outcomes, bounded reasons, per-step safety flags, initial/final pass state, and autonomous versus gold-guided denominators. They include suite hashes, selected thresholds, and the draft label status. They do not contain raw questions, raw responses, or exception messages. Safety findings from every response step, including malformed results, remain attached to the case. Metadata is limited to the existing evaluator metadata allowlist, must be finite JSON, and includes `runtime_kind` (default: `unspecified_not_verified`).

This evaluator reuses `assess_result` and `_response_safety` from `portal_evaluation`, so it inherits exact frozen-answer, evidence, scope, privacy, and response-shape validation. Its model-free tests use scripted stubs only; passing them does not demonstrate real inference quality.

Example local test command:

```powershell
python -m unittest tests.test_conversation_evaluation
```

## 정답 응답 전체와 선택 가능한 사례의 분모

- `positive_tasks_first_turn`: 기대 결과가 정확히 `answer` 또는 `screen`인 모든 사례의 첫 응답 충족률입니다.
- `positive_tasks_after_gold_guided_choices`: 같은 전체 사례를 분모로 하여, 허용된 정답 유도 선택을 마친 뒤 충족한 비율입니다. 선택 가능한 경로가 없다고 분모에서 빼지 않습니다. 자동으로 완료된 문서 검색도 포함합니다.
- `gold_guided_upper_bound`: 정답에 대응하는 허용된 분류/QA 선택 경로가 있는 사례만 분모로 사용하는 조건부 지표입니다. 따라서 전체 기대 정답 응답 25건과 선택 경로가 있는 23건의 분모가 다를 수 있습니다.

두 선택 후 지표 모두 정답을 미리 알고 후보를 고른 상한 실험입니다. 실제 사용자의 선택 성공률이나 자동 답변 정확도가 아닙니다. 화면 미연결 상태의 올바른 안내도 NLP 계약 충족으로 세지만, 실제 화면이 구현·연동되었다는 뜻은 아닙니다.
