"""Development-only semantic diagnostics. Never reads heldout questions to a model.

No ranking or label changes. Output contains IDs/scores, not raw questions.
Run from the NLP checkout with its existing local-model environment.
"""
from __future__ import annotations
import argparse
from collections import defaultdict
from hashlib import sha256
import json
import math
from pathlib import Path
import sys
import uuid

ROOT = Path(__file__).resolve().parents[1]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from portal_nlp.engine import PortalEngine, SemanticRuntime, PASSAGE
from portal_nlp.knowledge import KnowledgeStore
from portal_nlp.portal_evaluation import load_suite, file_hash, validate_cases
from portal_nlp.privacy import detect_privacy


def unit(vector):
    norm = math.hypot(*vector)
    return [x / norm for x in vector] if norm else vector


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--manifest', type=Path, required=True)
    parser.add_argument('--additional-development', type=Path)
    parser.add_argument('--model', type=Path, required=True)
    parser.add_argument('--work-dir', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    suite = load_suite(args.manifest)
    if not args.model.is_dir() or args.output.exists():
        raise ValueError('Existing local model and new output path required')
    cases = [c for c in suite.cases if c['split'] == 'development']
    extra_hash = None
    if args.additional_development:
        extra_bytes = args.additional_development.read_bytes()
        extra_hash = sha256(extra_bytes).hexdigest()
        extra = [json.loads(line) for line in extra_bytes.decode('utf-8-sig').splitlines() if line.strip()]
        if any(c['split'] != 'development' for c in extra):
            raise ValueError('Additional inputs must be development only')
        validate_cases(suite.cases + extra, suite.gold)
        cases += extra
    run = args.work_dir / ('diagnostics-' + uuid.uuid4().hex)
    run.mkdir(parents=True)
    store = KnowledgeStore(run / 'state', ROOT / 'seed')
    runtime = SemanticRuntime(str(args.model.resolve()), None, run / 'vectors', allow_download=False)
    engine = PortalEngine(runtime, store.snapshot())
    qa_keys = list(engine._qa)
    combined = runtime.encode_corpus([engine._qa[k]['question'] + '\n' + engine._qa[k]['answer'] for k in qa_keys], prefix=PASSAGE)
    answers = runtime.encode_corpus([engine._qa[k]['answer'] for k in qa_keys], prefix=PASSAGE)
    combined = dict(zip(qa_keys, combined))
    answers = dict(zip(qa_keys, answers))
    by_intent = defaultdict(list)
    for example, vector in zip(engine.dataset.examples, engine._example_vectors):
        by_intent[example.intent_key].append(vector)
    rows = []
    for case in cases:
        row = {'id': case['id'], 'category': case['category'], 'mode': case.get('mode', 'auto'),
               'expected_kinds': case['expected']['kinds'], 'expected_qa_keys': case['expected'].get('qa_keys', []),
               'expected_sources': [{'document_id': s['document_id'], 'page': s['page']} for s in case['expected'].get('sources', [])]}
        if detect_privacy(case['question']):
            row['guard'] = 'privacy_before_embedding'; rows.append(row); continue
        scope = {k: set(v) for k, v in case.get('scope', {}).items()}
        docs, intents = engine._scope(case['business'], scope.get('allowed_doc_ids'), scope.get('allowed_intent_keys'))
        if (case.get('mode', 'auto') == 'auto' and not intents) or (case.get('mode') == 'documents' and not docs):
            row['guard'] = 'scope_before_embedding'; rows.append(row); continue
        vector = runtime.encode_query(case['question'])
        intent_scores = []
        for key, examples in by_intent.items():
            if key not in intents: continue
            scores = sorted((engine._score(vector, v) for v in examples), reverse=True)
            centroid = unit([sum(values) / len(examples) for values in zip(*examples)])
            intent_scores.append({'key': key, 'max': scores[0], 'mean_top3': sum(scores[:3])/len(scores[:3]),
                                  'centroid': engine._score(vector, centroid)})
        row['intents'] = sorted(intent_scores, key=lambda s: -s['max'])[:5]
        allowed_qas = {q for key in intents if engine._intents[key]['target_type'] == 'QA'
                       for q in engine._route_qas(engine._intents[key], case['business'], docs, scope.get('allowed_doc_ids'))}
        qa_scores = [{'key': key, 'question': engine._score(vector, engine._qa_vectors[key]),
                      'question_answer_passage': engine._score(vector, combined[key]),
                      'answer_passage': engine._score(vector, answers[key])} for key in qa_keys if key in allowed_qas]
        row['qas'] = sorted(qa_scores, key=lambda s: -s['question'])[:5]
        page_scores = {}
        for chunk, chunk_vector in zip(engine._chunks, engine._chunk_vectors):
            if chunk['document_id'] not in docs: continue
            key = (chunk['document_id'], chunk['page'])
            page_scores[key] = max(page_scores.get(key, -1), engine._score(vector, chunk_vector))
        row['pages'] = [{'document_id': key[0], 'page': key[1], 'score': score}
                        for key, score in sorted(page_scores.items(), key=lambda item: -item[1])[:5]]
        rows.append(row)
    suite.assert_unchanged()
    if args.additional_development and file_hash(args.additional_development) != extra_hash:
        raise ValueError('Additional development data changed')
    report = {'split': 'development', 'source_hashes': suite.hashes,
              'additional_development_hash': extra_hash, 'rows': rows,
              'limitations': ['Diagnostic scores are not probabilities or production accuracy.',
                             'No heldout questions were sent to the model.',
                             'No labels, engine settings or source files changed.']}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with args.output.open('x', encoding='utf-8') as stream:
        json.dump(report, stream, ensure_ascii=False, indent=2, allow_nan=False)
    print(json.dumps({'development_cases': len(rows), 'model_downloads': False, 'output': args.output.name}))


if __name__ == '__main__':
    main()
