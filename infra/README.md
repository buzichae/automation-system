# 실행·배포·백업 설정

- 담당자: 미정
- 기술 스택: Docker Compose, PostgreSQL 16 + pgvector
- 담당 범위: 실행·배포·백업 설정

## 실행 및 사용 방법

현재는 DB만 실행합니다. 백엔드와 NLP 연결은 이후 추가합니다.

1. 저장소 최상위에서 `.env.example`을 `.env`로 복사합니다.
2. `.env`의 `DB_PASSWORD`를 로컬 개발용 비밀번호로 바꿉니다. 실제 값은 저장소에 올리지 않습니다.
3. 아래 명령으로 설정을 확인하고 DB를 실행합니다.

```sh
docker compose config --quiet
docker compose up -d db
docker compose ps
```

`db`가 healthy 상태이면 연결 준비가 된 것입니다. 오류는 `docker compose logs --tail 100 db`로 확인합니다.

DB 파일은 호스트의 `local-data/postgres/`에 저장되며 Git에서 제외됩니다. `docker compose down`으로 서비스를 종료해도 이 폴더는 유지됩니다. 이 폴더를 삭제하면 데이터가 사라집니다.

| 환경변수 | 용도 | 예시/기본값 | 필수 여부 |
| --- | --- | --- | --- |
| DB_HOST | 이후 연결할 백엔드의 Compose 내부 DB 호스트 | db | 백엔드 연결 시 필요 |
| DB_PORT | Compose 내부 DB 포트 | 5432 | 백엔드 연결 시 필요 |
| DB_NAME | 최초 생성할 데이터베이스 이름 | portal | 필수 |
| DB_USER | 최초 생성할 DB 사용자 | portal | 필수 |
| DB_PASSWORD | 최초 생성할 DB 비밀번호 | 기본값 없음, 예시를 교체 | 필수 |
| DB_PUBLISHED_PORT | 개발 장비에서 접근하는 포트 | 5432 | 선택 |

컨테이너의 백엔드는 `db:5432`, 호스트의 DB 도구는 `127.0.0.1:5432`로 연결합니다. 호스트 포트가 충돌하면 `DB_PUBLISHED_PORT`만 변경합니다. 현재 호스트 포트는 로컬 개발용이며 운영 프록시 통합 시 재검토합니다.

DB 계정 변수는 빈 데이터 폴더로 처음 실행할 때 적용됩니다. 이미 초기화한 DB는 `.env`만 바꿔도 계정과 비밀번호가 변경되지 않습니다.

pgvector가 포함된 이미지를 사용하지만 `CREATE EXTENSION vector`와 테이블 생성은 백엔드의 Flyway 마이그레이션에서 처리합니다. 벡터 차원도 NLP 담당자와 합의한 뒤 마이그레이션에 반영합니다.

실제 Mac 실행, 장비 부팅 후 자동 기동, 백업·복구는 아직 검증하지 않았습니다.

## CI

`.github/workflows/ci.yml`은 모든 push와 PR에서 다음 검사를 실행합니다. GitHub Actions에서 수동 실행도 가능합니다.

- Frontend: Node.js 22에서 잠금 파일 기반 설치, lint, 운영 빌드, `npm audit` 실행. high 이상 취약점 또는 검사 오류가 있으면 실패합니다.
- NLP: Python 3.13에서 데이터 검증, 기존 오프라인 단위 테스트, Python 패키지 빌드. 모델 다운로드와 임베딩 성능 평가는 포함하지 않습니다.
- Compose: 실제 비밀값 없이 `.env.example`로 루트 설정을 검사하고, NLP 평가용 Compose도 검사합니다.

프론트에는 아직 테스트 명령이 없으므로 단위/E2E 테스트는 포함하지 않습니다. 백엔드 코드 반영 후 백엔드 테스트·빌드·의존성 검사와 공통 업무 규칙 테스트를 추가해야 합니다. NLP 선택 의존성(임베딩)의 취약점 검사도 후속 작업입니다.

이 CI는 배포하거나 main 병합을 자동으로 차단하지 않습니다. 병합 차단은 저장소 관리자가 별도로 필수 검사 규칙을 설정해야 합니다.
