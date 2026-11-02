# NLP baseline evaluation

Engine: keyword
Normal top1: 43.75% (28/64)
Normal top3: 75.00% (48/64)
Unknown rejection: 66.67%
Privacy warnings: 100.00%
Nonprivacy p95: 0.32 ms

## Interpretation
Normal denominator excludes unknown/privacy labels.
Scores are not probabilities; default direct matching is disabled.
Threshold tables are diagnostic on this exposed evaluation set, not held-out calibration.
Intent correctness does not prove QA answer correctness.

## Dataset warnings
- Unrouted QA: QA-10b; intent routing alone cannot return this answer

## Limitations
- No generated answers or PDF passage retrieval in this baseline
- Top3 evaluates retrieval candidates even when policy chooses no_answer
- Threshold sweep uses the supplied evaluation set for diagnostics, not an independent validation result
- Default thresholds are uncalibrated and direct matches are disabled by default
- This host is not automatically the target Apple Silicon Mac
- Privacy guard uses limited patterns, not a complete PII detector
