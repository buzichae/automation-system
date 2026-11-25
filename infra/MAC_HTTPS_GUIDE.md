# 운영 Mac·HTTPS 연결

이 문서는 **운영 측 TLS 프록시 뒤에 앱을 연결하는 구성**이다. 앱 Compose가 인증서를 발급하거나 443 포트를 공개하지 않는다. 현재 저장소는 Spring Boot 4.1.2 기준이다. 운영 Mac 접속과 실제 도메인·인증서 연결은 운영 측과 수행해야 하며, 아래 로컬 검증 기록과 구분한다.

요청 경로는 `브라우저 → 운영 HTTPS 프록시 → 프론트 Nginx → Spring → DB/NLP`다. 프론트 Nginx는 승인된 외부 호스트·HTTPS 포트를 설정값으로 만들고 클라이언트의 전달 헤더는 제거한다. Spring은 이 내부 프록시가 만든 정보로 HTTPS 요청을 인식한다. [Spring Boot 4.1 프록시 문서](https://docs.spring.io/spring-boot/4.1/how-to/webserver.html#howto.webserver.use-behind-a-proxy-server), [Nginx 헤더 교체 문서](https://nginx.org/en/docs/http/ngx_http_proxy_module.html#proxy_set_header)

## 운영 측과 맞출 정보

| 항목 | 확인할 값 |
| --- | --- |
| 실행 장비 | 배정된 Mac·실행 계정·Colima 프로필과 Docker context |
| 외부 주소 | 도메인, HTTPS 포트(기본 443), 전체 하위 경로 `BASE_PATH` |
| TLS 프록시 | 실제 실행 위치, 앱으로 연결할 업스트림, 인증서 관리 주체 |
| 데이터 | 장비의 절대 데이터 경로, NLP 실행 UID/GID, 기존 자료 복구 여부 |

프록시가 Mac 호스트에서 실행되면 업스트림은 `http://127.0.0.1:<PORTAL_HTTP_PORT>`다. 프록시가 컨테이너라면 그 컨테이너의 `127.0.0.1`은 Mac 호스트가 아니다. 운영 측과 앱의 `edge` 네트워크에 연결할지 또는 다른 승인된 내부 경로를 사용할지 먼저 맞춘다. 이 문서의 앱 포트는 계속 루프백에만 바인딩한다.

## Mac 준비와 실행

배정된 운영 계정에서 먼저 실행 환경을 기록한다.

```sh
uname -m
colima version
colima status
docker context show
docker info --format '{{.Architecture}}'
docker compose version
id -u
id -g
```

Colima가 정지 상태라면 운영 측이 정한 프로필로 시작한다. 공유 CI 런타임과 혼동해 다른 프로필이나 장비 서비스를 정지하지 않는다. 메모리·CPU 배정과 장비 부팅 시 Colima 기동은 해당 Mac에서 운영 측과 확인한다.

이미 배포된 네 컨테이너의 로그인 후 복구는 [Mac 기존 포털 복구](MAC_STARTUP_GUIDE.md)를 따른다. 승인 context가 준비되면 기존 컨테이너만 시작하며 Colima 설정/기동을 대신하지 않는다. 사용자 로그인 전 무인 부팅과 실제 재부팅 확인은 운영 측 적용 후 검증한다.

[운영 Compose 안내](PRODUCTION_GUIDE.md)에 따라 비밀 환경 파일과 호스트 폴더를 준비한다. 기존 자료를 옮길 때는 [백업·복구 안내](BACKUP_RESTORE_GUIDE.md)의 빈 대상 복원 절차를 사용한다. Windows의 PostgreSQL 데이터 폴더를 Mac에 그대로 복사하는 방식으로 대체하지 않는다.

`.env.production`에는 다음을 실제 배정값으로 설정한다. 비밀번호·토큰은 저장소에 넣지 않는다.

| 값 | 예시·조건 |
| --- | --- |
| PORTAL_DATA_DIR | Mac의 데이터 절대 경로. postgres·nlp 하위 폴더 사전 생성 |
| PORTAL_HTTP_PORT | 운영 TLS 프록시가 내부 연결할 포트, 기본 3080 |
| BASE_PATH | 외부 URL의 전체 하위 경로. 예: `/portal` 또는 배정된 중첩 경로 |
| PORTAL_PUBLIC_HOST | 도메인만 입력. `https://`, 경로, 포트 제외 |
| PORTAL_HTTPS_PORT | 외부 HTTPS 포트, 기본 443 |
| LOCAL_UID, LOCAL_GID | NLP 호스트 폴더 소유자의 UID/GID |

다음 override가 `SESSION_COOKIE_SECURE=true`와 `SERVER_FORWARD_HEADERS_STRATEGY=framework`를 적용한다. 기본 HTTP 개발 구성은 그대로다. `PORTAL_PUBLIC_HOST`가 비어 있으면 HTTPS 구성의 시작 전 설정 검사가 실패한다.

```sh
production=(--env-file .env.production \
  -f infra/compose.production.yaml -f infra/compose.production.https.yaml)

docker compose "${production[@]}" config --quiet
docker compose "${production[@]}" up -d --build --wait --wait-timeout 650
docker compose "${production[@]}" ps
```

프로젝트 이름을 지정했다면 위 배열에 같은 `-p`를 넣어 모든 명령에서 사용한다. 백업에도 같은 Compose 옵션을 전달한다. `BASE_PATH`를 바꿀 때는 프론트 이미지를 다시 빌드한다. 데이터와 인증 설정은 기존 운영 안내를 따른다.

운영 측 프록시는 외부 하위 경로를 삭제하지 않고 앱으로 넘겨야 한다. 예를 들어 Mac 호스트에서 실행하는 기존 Nginx HTTPS 서버에 연결할 때 다음과 같은 경로 전달이 필요하다. 실제 도메인·인증서 설정은 그 서버의 운영 구성을 따른다.

```nginx
# 기존 HTTPS server 블록 안의 예시. 실제 BASE_PATH·업스트림 포트로 변경.
location ~ ^/portal(?:/|$) {
    proxy_pass http://127.0.0.1:3080;
    proxy_set_header Host $host;
    client_max_body_size 21m;
}
```

앱은 외부 입력의 `Forwarded`, `X-Forwarded-Prefix`, `X-Forwarded-Ssl`을 제거하고 호스트·포트·HTTPS 정보를 승인된 설정값으로 교체한다. `X-Forwarded-For`는 앱 프록시에 접속한 주소로 재설정하므로 실제 브라우저 IP를 보존하는 구성까지 검증한 것은 아니다. 운영 감사 로그의 IP 정책은 실제 TLS 프록시 연결 후 확인한다.

## 외부 주소 점검

네 서비스가 healthy인 것만으로 외부 HTTPS 연결을 완료했다고 보지 않는다. 실제 외부 도메인에서 화면·정적 파일·로그인·PDF를 확인한다. `127.0.0.1:<PORTAL_HTTP_PORT>`는 내부 업스트림·헬스체크용 주소이며 사용자 점검은 HTTPS 주소를 사용한다.

현재 시험용 로그인 흐름은 Python 표준 라이브러리 점검 도구로 확인할 수 있다. 해당 환경의 시험용 계정과 공통 비밀번호를 사용한다. 비밀번호는 명령줄 인수나 Git 파일에 쓰지 않는다.

```sh
read -r -p '외부 HTTPS 주소(하위 경로 포함): ' PORTAL_CHECK_URL
read -r -p '시험용 계정 이메일: ' PORTAL_CHECK_EMAIL
read -r -s -p '시험용 로그인 비밀번호: ' PORTAL_CHECK_PASSWORD
printf '\n'
export PORTAL_CHECK_EMAIL PORTAL_CHECK_PASSWORD

python3 infra/scripts/check-https-portal.py --url "$PORTAL_CHECK_URL"
unset PORTAL_CHECK_URL PORTAL_CHECK_EMAIL PORTAL_CHECK_PASSWORD
```

URL에는 실제 하위 경로를 한 번만 넣는다. 예: `https://portal.example.com/portal`. 비표준 포트면 도메인 뒤에 `:포트`도 포함한다. 운영 시스템 CA를 사용하며 인증서·호스트 이름 검증을 끄는 옵션은 없다. 로컬 리허설용 CA만 `--ca-file <CA PEM>`으로 명시할 수 있다.

도구는 비로그인 401, CSRF 헤더 없는 로그인 403, 정상 로그인·조회 200, SESSION의 Secure·HttpOnly·SameSite=Lax, XSRF 쿠키 Secure·하위 경로, 위조 전달 헤더 입력 후 쿠키 보호, 로그아웃 204·이후 401을 확인한다. 비밀번호·쿠키·프로필 본문은 출력하지 않으며 외부 리다이렉트도 따라가지 않는다. Google 제공 인증 연계를 검증하는 도구는 아니다.

## 로컬 검증 기록 — 2026-11-23

Windows Docker Desktop에서 기존 개발 프로젝트와 분리된 Linux 컨테이너·빈 DB/NLP 폴더를 사용했다. 운영의 도메인·인증서를 변경하지 않고 `localhost` 검증용 인증서와 루프백 TLS 프록시를 별도로 만들었다. 코드 기준은 `98af5a6`, 앱 이미지는 직전 백업 리허설과 같은 Spring Boot 4.1.2·프론트·NLP 이미지다.

| 항목 | 결과 |
| --- | --- |
| Compose 설정 | 기존 운영 경계와 HTTPS override 검사 6개, Compose v2.24.4·v5.6.1 모두 통과 |
| 인증서 | 명시한 로컬 인증서로 TLS·호스트 검증 성공. 신뢰하지 않은 인증서와 호스트 이름 불일치는 거절 |
| 로그인 | 401 → CSRF 없는 요청 403 → 정상 로그인·내 정보 200 → 로그아웃 204 → 401 |
| 쿠키 | SESSION Secure·HttpOnly·SameSite=Lax, XSRF Secure 및 BASE_PATH 유지 |
| 전달 헤더 | 실제 Nginx→수신 서버에서 위조 Host·프로토콜·포트·IP 교체와 Forwarded·Prefix·Ssl 제거 확인 |
| 문서 | HTTPS 업로드 202·추출 완료, PDF 내용 해시 일치·조회 200·Range 206·로그아웃 후 401 |
| 서비스 | HTTPS override로 DB·Spring·NLP·프론트 모두 healthy |

이 기록은 실제 Mac ARM64 빌드·폴더 권한·Colima 부팅 복구·운영 인증서 갱신·외부 도메인 연결의 완료 기록이 아니다. 해당 결과는 배정된 장비와 실제 프록시에서 추가한다.

## 서비스 로그 보관

도메인 연결 후 [로그 보관 안내](LOG_RETENTION_GUIDE.md)에 따라 같은 Docker context·프로젝트·HTTPS Compose 옵션으로 호스트 수집기를 실행한다. Docker 용량 회전과 별도로 날짜별 파일을 최소 14일 유지한다. Mac의 사용자 에이전트 생성·등록·최근 성공 시각 확인과 컨테이너 교체 전 마지막 수집 절차도 해당 안내를 따른다. 실제 Mac 등록 및 로그아웃/장비 재시작 시 운영 방식은 현장에서 확인한다.
