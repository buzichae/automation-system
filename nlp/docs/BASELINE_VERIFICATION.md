# 이전 분류 실험의 실행 검증 기록

서비스 확장 전 기록을 보존한 문서입니다. 아래 미구현 목록은 당시 기준이며 현재 상태는 상위 `VERIFICATION.md`를 보세요.

# 실행 검증 결과

검증일: 2026-11-02 (Asia/Seoul)
환경: Windows AMD64 / Python 3.13.12 / CPU 2 threads 환경변수 설정.

## 완료
- 실제 임베딩 모델 로딩, 128개 예시 임베딩 저장/캐시 재사용, 일반/특수 평가 실행 완료.
- 키워드/임베딩/혼합 비교 완료. 일반 Top-3: 75.00% / 93.75% / 87.50%.
- 개인정보 경고는 세 방식 모두 3/3, 비개인정보 오경고 0건.
- 공식 평가 파일 미수정, 세 방식 입력 SHA-256 동일.
- 모델 가중치 SHA256: 1a55775f53449dac10a2bcbc312469fac40b96d53198c407081a831f81c98477 확인 완료.
- PyPI 공식 wheel 42개 SHA-256 확인, 격리 배치 후 pip check 통과.
- 코드 자동 테스트 30개가 기존·새 임베딩 환경에서 모두 통과했습니다. 새 실행 기록은 reports/test-results-evaluated.txt 참고.

## 이전 차단 상태 해소
이전에는 임베딩 패키지가 없었지만, 허용된 HTTP 도구로 공개 파일을 받아 임시 폴더에 오프라인 배치하여 실제 실행했습니다. reports/embedding-attempt.txt와 environment.json은 당시의 기록이며 현재 상태를 뜻하지 않습니다.
현재 실행 환경은 reports/environment-evaluated.json, 의존성은 DEPENDENCIES_EVALUATED.md, 비교 결과는 EXPERIMENT_REPORT.md를 보세요.

## 아직 검증/구현하지 않은 범위
- 임베딩/혼합의 답 없음 판정: 현재 0/6, 별도 개발 세트로 보정 필요.
- PDF 본문 검색, 관리자 CRUD/색인 자동 갱신, 질문 로그 DB 및 웹 API 연동.
- 의도 분류를 넘어선 실제 Q&A 답변 정확도, QA-10b 연결.
- 운영 Apple Silicon Mac/Docker 실측. 이 Windows 수치로 운영 Mac 통과를 주장하지 않습니다.

전역 패키지는 설치하지 않았습니다. 모델과 패키지는 세션 임시 폴더에만 배치했으며 ZIP에는 포함하지 않습니다.
이 프로젝트는 전체 포털 완성품이 아닌 NLP 분류/평가 실험 모듈입니다.
