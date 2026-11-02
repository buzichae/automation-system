# 의존성 및 라이선스 검토

프로젝트 자체의 배포/이용 조건은 운영 측과 팀이 정합니다. 이 파일은 프로젝트에 임의로 오픈소스 라이선스를 부여하지 않습니다.

## 기본 실행
- Python 표준 라이브러리만 사용. Python 배포판의 PSF License 확인.
- Docker 기본 이미지: 공식 python:3.11-slim. Python 및 이미지 내 OS 패키지의 각 라이선스 확인.

## 선택 의존성 (설치 시 최종 버전·전이 의존성 목록 추가 필요)
- sentence-transformers: Apache-2.0. https://github.com/UKPLab/sentence-transformers
- NumPy: BSD-3-Clause. https://numpy.org/doc/stable/license.html
- PyTorch 등 전이 의존성은 설치 후 별도로 고정/기록해야 합니다. 현재 번들은 완성된 SBOM이나 최종 라이선스 감사 결과가 아닙니다.
- 기본 모델 후보 intfloat/multilingual-e5-small: 모델 카드 MIT. https://huggingface.co/intfloat/multilingual-e5-small
- jhgan/ko-sroberta-multitask: 비교 후보일 뿐입니다. 최종 채택 전 라이선스와 이용 조건을 확인하세요. https://huggingface.co/jhgan/ko-sroberta-multitask
- PyMuPDF는 아직 의존성에 포함하지 않았습니다. AGPL/상용 이중 라이선스이므로 추후 PDF 모듈 도입 전에 운영 조건을 검토하세요.

최종 제출 전 설치된 정확한 버전, 라이선스 원문/고지 의무, 모델 리비전, 사용한 런타임을 확정해야 합니다.
