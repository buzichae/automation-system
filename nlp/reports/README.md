# 보고서 읽는 순서

1. ../EXPERIMENT_REPORT.md: 최종 비교와 해석
2. comparison/comparison.json 및 comparison/{keyword,embedding,hybrid}/: 동일 조건의 실제 3방식 비교
3. test-results-evaluated.txt: 새 임베딩 환경에서 30개 테스트 통과
4. environment-evaluated.json, evaluated-dependencies.json, freeze-evaluated-windows-py313.txt: 현재 평가 환경
5. offline-install-plan.json: 모델 리비전, 해시, 격리 실행 방식

embedding/: 최초 실제 임베딩 실행. comparison/은 이후 같은 입력으로 다시 비교한 결과입니다.
keyword/: 최초 키워드 기준선.
embedding-attempt.txt와 environment.json은 패키지가 없던 초기 기록입니다. 이후 차단이 해결되어 실제 실행에 성공했습니다. 현재 실패 상태가 아닙니다.
thresholds.csv는 공개 평가 세트에서 탐색한 진단 자료이며 독립 개발 세트 보정 결과가 아닙니다.
