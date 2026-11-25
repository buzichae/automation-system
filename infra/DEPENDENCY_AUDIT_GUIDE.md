# Spring·NLP 의존성 취약점 검사

명세의 클라우드 CI 완료 기준인 테스트·빌드·의존성 취약점 검사 중, 기존 `npm audit`에 없던 Spring과 운영 NLP 검사다. `.github/workflows/dependency-audit.yml`이 main/dev push, PR 생성·갱신, 수동 실행에서 동작한다. 데이터베이스·운영 앱·Docker를 시작하지 않고 `itlab-fast` Linux 러너를 사용한다.

## 검사 범위와 판정

| 대상 | 버전을 얻는 방법 | 범위 |
| --- | --- | --- |
| Spring | 기존 Gradle 프로젝트에 검사 전용 init script를 적용해 실제 선택된 Maven 좌표를 내보냄 | `runtimeClasspath`, `compileClasspath`, `testRuntimeClasspath`, `annotationProcessor`, `testAnnotationProcessor`의 직접·전이 의존성. 플랫폼/BOM 좌표도 포함 |
| NLP | 운영 이미지가 사용하는 `nlp/requirements-service.txt`를 uv로 해석 | Python 3.13, Linux ARM64·x64 두 대상의 직접·전이 의존성. 임베딩·Torch·PDF 포함 |
| 프론트 | 기존 CI의 `npm audit --audit-level=high` | 프론트 잠금 파일 기준. 이번 작업에서 정책 변경 없음 |

Spring·NLP는 OSV-Scanner로 알려진 취약점을 조회한다. 심각도·수정 버전 유무로 자동 제외하지 않으며, 별도 무시 목록도 두지 않는다. **취약점 발견, 의존성 해석 실패, 검사기/네트워크 오류, 빈 검사 결과는 CI 실패**다. 모델·라이브러리를 실제 설치하거나 앱 기능을 실행하는 작업은 아니다. uv는 메타데이터로 대상 플랫폼의 의존성을 해석하고 소스 배포물 빌드는 허용하지 않는다.

검사 목록·JSON 결과는 실패 시에도 Actions artifact에 14일 보관한다. 실행 로그에는 패키지 수와 발견된 공개 advisory 링크를 요약한다. 예외로 통과시키는 대신, 해당 의존성의 경로와 수정 버전을 검토하고 담당자와 변경 후 재검사한다.

조직 무료 비공개 저장소에는 보호 규칙을 강제하지 못한다는 운영 측 답변에 따라, **팀원 1명 이상 리뷰와 모든 해당 CI 성공을 확인한 후 수동 병합**한다. 워크플로 파일 자체가 GitHub의 병합 버튼을 잠그는 것은 아니다. 검사 실패 PR을 그대로 병합하지 않는다.

## 검사 도구

| 도구 | 고정 버전 | 용도·라이선스 |
| --- | --- | --- |
| [OSV-Scanner](https://github.com/google/osv-scanner/releases/tag/v2.7.1) | 2.7.1 | Maven·PyPI 알려진 취약점 조회. Apache-2.0 |
| [uv](https://pypi.org/project/uv/0.13.10/) | 0.13.10 | 무설치 대상 플랫폼 의존성 해석. MIT OR Apache-2.0 |
| Gradle wrapper | 저장소의 9.8.2 | 기존 프로젝트 버전 해석. 추가 Gradle 플러그인 없음 |

OSV 바이너리는 공식 릴리스 파일만 내려받고, 저장소에 고정한 SHA-256과 일치할 때만 설치한다. Linux/macOS/Windows의 ARM64·x64를 구분하며 검사 도구는 작업별 폴더에 둔다. uv도 작업 전용 가상환경에 설치한다. 두 도구는 애플리케이션 이미지나 런타임 의존성에 추가하지 않는다.

OSV에는 공개 패키지 이름·버전 등 검사 식별자가 전송된다. 이 작업은 소스 파일, 환경 파일, 사용자 데이터, DB 내용이나 비밀값을 입력으로 사용하지 않는다. 문서화한 custom inventory 형식과 전체 버전이 해석된 requirements만 명시적으로 전달한다. [OSV 지원 형식](https://google.github.io/osv-scanner/supported-languages-and-lockfiles/)과 [uv CLI](https://docs.astral.sh/uv/reference/cli/#uv-pip-compile)를 따른다.

## 수동 실행 — macOS/Linux 저장소 루트

JDK 21·Python 3.13·인터넷 연결이 필요하다. 기존 운영 환경 파일을 사용하지 않는다.

```sh
audit_dir="$PWD/local-data/dependency-audit"
mkdir -p "$audit_dir"
python3 -B infra/scripts/install-osv-scanner.py --output "$audit_dir/osv-scanner"

bash backend/gradlew -p backend --no-daemon --console=plain \
  -I "$PWD/infra/scripts/export-audit-dependencies.gradle" \
  -PauditOutput="$audit_dir/spring.osv-scanner.json" exportAuditDependencies

"$audit_dir/osv-scanner" scan source --format json --all-packages --all-vulns \
  --no-ignore --no-resolve --output-file "$audit_dir/spring-audit.json" \
  --lockfile "osv-scanner:$audit_dir/spring.osv-scanner.json"
python3 -B infra/scripts/summarize-dependency-audit.py "$audit_dir/spring-audit.json"
```

NLP는 두 Linux 대상별로 실행한다. Mac 자체 Python 패키지가 아니라 **Mac 안에서 실행될 Linux 컨테이너**의 플랫폼을 대상으로 한다.

```sh
python3 -m venv "$audit_dir/tools"
"$audit_dir/tools/bin/python" -m pip install uv==0.13.10

for target in aarch64-unknown-linux-gnu x86_64-unknown-linux-gnu; do
  "$audit_dir/tools/bin/uv" pip compile nlp/requirements-service.txt \
    --python-version 3.13 --python-platform "$target" --no-python-downloads \
    --only-binary=:all: --no-header --no-annotate --upgrade \
    --cache-dir "$audit_dir/uv-cache" --output-file "$audit_dir/nlp-$target-requirements.txt" || exit 1
  "$audit_dir/osv-scanner" scan source --format json --all-packages --all-vulns \
    --no-ignore --no-resolve --output-file "$audit_dir/nlp-$target-audit.json" \
    --lockfile "requirements.txt:$audit_dir/nlp-$target-requirements.txt" || exit 1
  python3 -B infra/scripts/summarize-dependency-audit.py "$audit_dir/nlp-$target-audit.json" || exit 1
done
```

Windows에서는 설치된 Python 경로를 사용하고 검사기 출력 이름을 `osv-scanner.exe`로 지정한다. Gradle은 `backend/gradlew.bat`, 가상환경 도구는 `tools/Scripts/python.exe`·`uv.exe`를 사용한다. uv는 Windows에서도 Linux 대상의 메타데이터를 해석할 수 있다. Python 3.13이 없는 로컬 시험에서는 빌드용 인터프리터 경고가 나올 수 있으므로 실제 CI의 Python 3.13 결과도 확인한다.

## 검증 기록 — 2026-11-25

코드 기준 dev `4657e2c`에서 수행했다.

- Windows JDK 21/Gradle 9.8.2로 Spring 의존성 160개를 해석하고 실제 OSV 조회에서 발견 0건, 종료 코드 0을 확인했다.
- 운영 NLP 핀을 Python 3.13의 Linux ARM64·x64 대상으로 각각 해석해 각 65개를 실제 OSV 조회했다. 두 대상 모두 발견 0건, 종료 코드 0이었다. 패키지·모델은 설치하지 않았다.
- 설치하지 않은 시험 좌표(Log4j 2.14.1, requests 2.19.1)를 별도 파일에 넣어 알려진 취약점 발견 시 종료 코드 1을 확인했다. 이 입력은 운영 의존성에 추가하지 않았다.
- 연결할 수 없는 임시 프록시로 조회 오류가 성공으로 처리되지 않는지 확인했다. 시스템 프록시나 Docker 설정은 변경하지 않았다.
- 오프라인 검사는 바이너리 변조·다운로드 실패 시 설치 거절, 기존 파일 보존, ARM64/x64 선택, 빈 결과 거절과 취약점 결과 실패를 검증한다. 실제 데이터베이스 조회와 구분해 CI에서도 실행한다.

이는 **검사 시점의 알려진 취약점 결과**다. OS 패키지/컨테이너 이미지, Gradle 플러그인·검사 도구 자체의 전체 전이 의존성, 애플리케이션 보안 점검을 대신하지 않는다. Python 전이 버전은 현재 운영 파일이 완전히 고정하지 않으므로 새로 해석한 목록이 과거 빌드 이미지와 같다고 보장하지 않는다. 배포 이미지의 설치 결과·OS/라이브러리는 최종 운영 보안 점검에서 별도로 확인한다.
