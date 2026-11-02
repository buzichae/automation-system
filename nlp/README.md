# 질문 분류와 문서 검색

- 담당자: 미정
- 기술 스택: 팀 합의 후 작성
- 담당 범위: 질문 분류와 문서 검색

## 실행 및 사용 방법

프로젝트 구성 후 작성합니다.

---

## 2026-11-02 추가: NLP 분류·평가 베이스라인

위 내용은 초기 폴더 안내입니다. 아래에는 현재 실행 가능한 분류·평가 모듈과 실험 결과를 정리했습니다. 전체 물어보기 기능의 완성본은 아닙니다.

저장소 루트에서 먼저 `cd nlp` 후 아래 명령을 실행하세요. 모델·가상환경·캐시·비밀값은 저장소에 넣지 않았습니다.

### AI 활용 기록(현재)

Aside가 코드·테스트·실험 보고서 초안 작성과 실행을 보조했습니다. 사람의 코드 이해·리뷰 및 최종 인수 검증은 별도로 필요합니다. 공식 평가 파일은 변경하지 않았습니다. 사람의 검토·수정 사례는 리뷰 후 실제 내용으로 보완해야 합니다.

# IT Lab NLP Starter

교육과정 포털의 **첫 번째 NLP 베이스라인**입니다. LLM 생성 없이 의도 분류와 평가부터 검증합니다. 운영 포털 전체나 완성된 F10/F16/F17 구현은 아닙니다.

## 이번 실행에서 확인한 결과

- 키워드 Top-3 75.00%, 임베딩 93.75%, 혼합 87.50% (같은 일반 평가 64문항).
- 임베딩 질문 응답 p95 51.54 ms. Windows CPU에서 warmup 후 측정했으며 운영 Mac 검증은 별도입니다.
- 임베딩/혼합의 답 없음 판정은 0/6이므로, 검색 성능이 좋아졌다고 서비스가 완성된 것은 아닙니다.
- `EXPERIMENT_REPORT.md`, `VERIFICATION.md`, `reports/comparison/`에 실측 결과와 오답을 기록했습니다.
- 모델은 서버 시작 때 한 번 로드하고 재사용하세요. 이번 최초 준비는 약 155초였습니다.
- 재현할 때 모델 revision `614241f622f53c4eeff9890bdc4f31cfecc418b3`를 고정하는 것이 좋습니다.
- `requirements-evaluated-windows-py313.txt`는 Windows용 wheel 해시를 담은 파일입니다. macOS에는 그대로 적용하지 마세요.

## 구현 범위

- UTF-8 BOM CSV 로더, 참조/중복 검증, 원본 SHA-256 기록
- 한국어 문자 n-gram + 단어 TF-IDF 키워드 검색 (추가 패키지 불필요)
- Sentence Transformers 로컬 임베딩 검색 어댑터
- 키워드 + 임베딩 reciprocal-rank-fusion 혼합 검색
- 의도별 최고 예시 점수 집계, 서로 다른 의도 Top-3
- 개인정보 패턴 검사: 주민등록번호, 휴대전화, 계좌번호 일부 형식
- 후보 / 답 없음 / 개인정보 경고 정책
- 일반 64문항, 답 없음 6문항, 개인정보 3문항 분리 평가
- 오답/혼동/기준값별 진단 CSV, JSON 및 Markdown 보고서

## 1. 먼저 실행하기: 설치 없이 키워드 기준선

Python 3.10 이상에서 이 폴더를 현재 작업 폴더로 사용합니다.

```console
python -m portal_nlp doctor
python -m portal_nlp validate
python -m unittest discover -s tests -v
python -m portal_nlp evaluate --engine keyword --output reports/keyword
python -m portal_nlp predict --engine keyword --question "연차 신청은 어디서 해요"
```

`reports/keyword/`에 `summary.json`, `predictions.csv`, `errors.csv`, `confusions.csv`, `thresholds.csv`, `report.md`가 생성됩니다. CSV는 엑셀 호환 UTF-8 BOM입니다.

평가 파일의 정답 열은 `expected_intent`입니다. 명세서 예제의 `intent`와 다릅니다. `seed/eval_questions.csv`를 수정하거나 학습 예시 파일로 복사하지 마세요. 이 프로젝트에 포함한 시드 CSV 5개는 첨부 더미 팩의 바이트 그대로 복사한 자료입니다. 명세서 원문은 포함하지 않았습니다.

## 2. 로컬 임베딩 실행

인터넷 설치가 가능한 개발 환경에서 가상환경을 만들고 선택 의존성을 설치합니다.

```console
python -m venv .venv
# Windows PowerShell: .venv\Scripts\Activate.ps1
# macOS/Linux: source .venv/bin/activate
python -m pip install -e ".[embedding]"
python -m portal_nlp evaluate --engine embedding --allow-download --output reports/embedding
python -m portal_nlp compare --output reports/comparison
```

- 기본 모델 후보: `intfloat/multilingual-e5-small` (모델 카드 MIT).
- 첫 준비 때만 `--allow-download`를 사용합니다. 이후 기본값은 로컬 파일만 읽습니다.
- 질문을 외부 모델 API에 보내지 않습니다. 모델 파일을 내려받아 로컬에서 계산합니다.
- 의도 예시 매칭은 대칭 유사도이므로 E5의 질문과 예시 양쪽에 `query: ` 접두사를 붙입니다. 향후 문서 구절 검색에는 질문 `query: ` / 본문 `passage: `를 별도로 사용하세요.
- `--model jhgan/ko-sroberta-multitask --prefix-scheme none`으로 명세서 예제 모델을 비교할 수 있습니다. 모델별 라이선스 확인 후 확정하세요.
- 제출 전 `--revision <모델 커밋>`을 고정하고 설치 버전을 별도로 잠그세요. 현재 선택 의존성 버전 범위는 재현 가능한 최종 lock 파일이 아닙니다.
- 임베딩 패키지/모델이 없으면 오류로 끝납니다. 키워드 결과를 임베딩 결과로 위장하는 자동 대체는 없습니다.

## 3. 점수와 기준값

초깃값은 바로 매치 기준 0.60, 답 없음 기준 0.20, 1·2위 점수 차이 0.04입니다. 모두 **검증 전 설정값**이며 확률이 아닙니다. 혼합 검색의 RRF 점수는 임베딩 코사인 점수와 같은 의미가 아닙니다. 엔진별로 별도 기준을 실험하세요.

안전을 위해 직접 매치 판정은 기본적으로 꺼져 있습니다. 보정 후에만 `--enable-direct-match`로 `intent_match`를 허용하세요. 그 경우에도 이 모듈은 답변을 생성하거나 Q&A 본문을 자동 반환하지 않습니다.

```console
python -m portal_nlp evaluate --engine keyword --answer-threshold 0.75 --no-answer-threshold 0.25 --minimum-margin 0.08 --output reports/keyword-tuned
```

`thresholds.csv`는 64개 일반 질문 + 6개 답 없음 질문에서 바로 매치했을 때의 비율/정답률/답 없음 오수락을 계산합니다. 공개된 평가 세트에서 만든 **진단 결과**이며 독립 검증 성능으로 포장하면 안 됩니다. 기준값은 별도 개발 질문으로 고르고 공식 파일은 변경하지 않은 회귀 평가에 사용하세요.

정상 질문 Top-3는 정책상 후보를 숨겨도 내부 검색 후보 기준으로 계산합니다. 이를 최종 답변 정확도나 사용자에게 실제 제시한 후보의 성공률과 혼동하지 마세요. 혼합 전체 지표는 참고 지표이고 운영 측 공식 채점 방식은 별도 확인이 필요합니다.

## 4. 백엔드 연동 지점

```python
from portal_nlp.dataset import load_dataset
from portal_nlp.rankers import KeywordRanker
from portal_nlp.classifier import Classifier

dataset = load_dataset("seed")
classifier = Classifier(dataset, KeywordRanker([e.text for e in dataset.examples]))
result = classifier.predict("휴가 신청 방법", business="사업 1",
                            allowed_intent_keys=server_allowed_intents)
```

- `allowed_intent_keys`는 인증된 서버가 계산해야 합니다. 클라이언트가 보낸 값을 신뢰하면 안 됩니다.
- 현재 사업 빈 칸은 공통 지식으로 취급합니다. 운영 측/PM 확인이 필요한 MVP 해석입니다.
- 결과는 `decision`, `candidates`, `score`, `margin`, `target_type`, `target` 등을 담습니다.
- `QA`는 등록 답변 조회, `DOC`는 문서 구절 검색, `SCREEN`은 프론트의 base path를 고려한 내부 경로 이동으로 연결해야 합니다.
- 실제 답변/문서를 조회할 때도 백엔드에서 사업과 접근 권한을 다시 검사하세요. 이 분류기는 인증 서버가 아닙니다.
- 관리자 예시 변경 후에는 Dataset과 Ranker를 새로 만들고 검증이 끝난 새 인스턴스로 원자적으로 교체하는 방식으로 연결하세요. 현재는 CLI 재실행으로 갱신하며 관리자 API/자동 갱신은 아직 없습니다.

## 5. 알려진 데이터 이슈와 남은 일

1. `QA-10b`(개인 비용 환급)는 어느 의도의 target에도 연결되지 않습니다. 로더가 경고합니다. `expense` 정답 라벨은 유지하고 Q&A 2차 검색 또는 별도 연결 설정을 설계해야 합니다. 현재 의도 분류 성공을 답변 성공으로 주장하지 않습니다.
2. 운영 안내서와 사업 2 템플릿의 수치 차이는 PM 확인이 필요합니다.
3. PDF 추출·토큰 길이 기준 구절 분할·문서 검색·뷰어 연결은 다음 단계입니다. 현재 PDF 본문/원본 파일은 번들에 포함하지 않습니다.
4. 관리자 CRUD/색인 즉시 갱신, 사용자 선택/답 없음 DB 기록, 서비스 API는 다음 단계입니다.
5. 개인정보 정규식은 일부 형식만 검출합니다. 완전한 개인정보 제거/보안 통제를 대신하지 않습니다. 웹/프록시/APM에서도 원문이 먼저 기록되지 않도록 해야 합니다.
6. 모델 성능과 1초 응답 조건은 운영 Apple Silicon Mac의 Docker 환경에서 별도로 실측해야 합니다. 개발 환경의 키워드 속도로 통과를 주장하지 마세요.
7. 이 번들의 실행 검증 상태는 `VERIFICATION.md`를 확인하세요.

## 6. Docker 키워드 실행 (선택)

```console
docker compose run --rm nlp-eval
```

키워드 평가용 단발 작업입니다. 포털 전체 서비스 Compose를 대체하지 않습니다. 시드 파일은 읽기 전용으로, 결과는 호스트 `reports/docker` 폴더에 보관합니다. ARM 지원 공식 Python 이미지를 사용하지만 운영 Mac에서 이 구성의 실제 실행 검증은 별도입니다.

## 개발 순서

1. 키워드 평가 결과 확인, 오답 쌍 정리
2. 같은 데이터로 임베딩/혼합 비교 (숫자는 실제 실행 후 기록)
3. 개발용 질문 세트와 기준값 선정
4. PDF 구절 검색 + 사업/권한 필터
5. 관리자 변경 반영, API/로그 연동
6. 운영 Mac 속도 측정 및 발표 자료

프로젝트 코드는 운영 측 팀 저장소로 옮긴 뒤 PR로 리뷰받으세요. 외부 Public 저장소에 올리지 마세요. API 키·토큰·실제 업무 데이터·명세서 원문을 AI 도구에 추가로 전달하지 마세요.
