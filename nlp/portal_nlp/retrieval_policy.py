"""NLP-only semantic clarification policy. Scores are not probabilities.

Fresh knowledge stores receive these development-calibrated defaults. Existing
saved stores keep their thresholds until an authorized administrator opts in.
Only automatic answers use the stricter direct thresholds. Lower-confidence
recovery may expose authorized, selectable registered questions, never answers.
"""
from types import MappingProxyType

RETRIEVAL_POLICY_VERSION = "semantic-clarification-v2"
CLARIFICATION_DEFAULTS = MappingProxyType({
    "qa_candidate_min_score": .80,
    "qa_direct_min_score": .92,
    "candidate_intent_floor": .84,
    "candidate_document_min_score": .80,
    "candidate_page_min_margin": .008,
    "document_direct_min_score": .87,
})
