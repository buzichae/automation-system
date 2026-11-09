"""동일 출처 포털 BFF. 권한과 NLP 컨텍스트는 매 요청 DB에서 읽는다."""
from contextlib import asynccontextmanager
import base64
import hashlib
import hmac
import json
from pathlib import Path
import re
import secrets
import time

from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import FileResponse, JSONResponse, RedirectResponse, Response
import httpx
from sqlalchemy import delete, select, update
from sqlalchemy.exc import SQLAlchemyError

from .config import Settings
from .db import Business, Guard, OAuthState, Session, User, context, database, digest, initialize, public_user, rotate_session
from .oauth import GoogleProvider, validate_claims

COOKIE = 'portal_session'
OAUTH_COOKIE = 'portal_oauth'
MAX_BODY = 16 * 1024 * 1024 + 65536
SPA_ROUTES = {'/', '/login', '/ask', '/documents', '/admin/knowledge', '/admin/users'}
NLP_ROUTES = {
    'GET': [r'health', r'examples', r'documents', r'documents/[^/]+/(?:file|pages/[0-9]+)',
            r'admin/knowledge', r'admin/questions', r'admin/jobs/[a-f0-9]{32}'],
    'HEAD': [r'documents/[^/]+/file'],
    'POST': [r'ask', r'ask/[0-9]{1,18}/(?:select|no-answer)', r'admin/(?:intents|examples|qa|documents)',
             r'admin/questions/[0-9]{1,18}/resolve'],
    'PATCH': [r'admin/settings'],
}


def fail(status, message='요청을 처리할 수 없습니다.'):
    raise HTTPException(status, detail=message)


def strings(value, *, limit=2048, business=False):
    if not isinstance(value, list) or len(value) > limit or any(
            not isinstance(x, str) or not x.strip() or len(x) > (100 if business else 256)
            or any(ord(c) < 32 or ord(c) == 127 for c in x) or (business and ';' in x) for x in value):
        fail(400, '목록 값을 확인해 주세요.')
    return list(dict.fromkeys(value))


async def body_bytes(request, limit=MAX_BODY):
    chunks = bytearray()
    async for chunk in request.stream():
        chunks.extend(chunk)
        if len(chunks) > limit:
            fail(413, '요청 크기가 너무 큽니다.')
    return bytes(chunks)


async def json_body(request):
    try:
        raw = await body_bytes(request, 65536)
        def unique(pairs):
            result = {}
            for key, value in pairs:
                if key in result:
                    raise ValueError()
                result[key] = value
            return result
        value = json.loads(raw, object_pairs_hook=unique, parse_constant=lambda _: (_ for _ in ()).throw(ValueError()))
        if not isinstance(value, dict):
            raise ValueError()
        return value
    except (ValueError, UnicodeError, RecursionError):
        fail(400, 'JSON 요청을 확인해 주세요.')


def create_app(settings=None, *, oauth_provider=None, nlp_transport=None):
    settings = settings or Settings.from_env()
    engine, factory = database(settings)
    provider = oauth_provider or GoogleProvider()

    @asynccontextmanager
    async def lifespan(app):
        try:
            initialize(engine, factory, settings)
            app.state.db_ready = True
        except (SQLAlchemyError, OSError, ValueError):
            app.state.db_ready = False
        async with httpx.AsyncClient(base_url=settings.nlp_url, timeout=60, follow_redirects=False,
                                     transport=nlp_transport) as client:
            app.state.nlp = client
            yield
        engine.dispose()

    app = FastAPI(lifespan=lifespan, docs_url=None, redoc_url=None, openapi_url=None)
    app.state.settings = settings
    app.state.engine = engine
    app.state.session_factory = factory
    app.state.db_ready = False

    @app.exception_handler(HTTPException)
    async def error(request, exc):
        return JSONResponse({'error': {'code': 'request_rejected', 'message': exc.detail}}, status_code=exc.status_code)

    @app.middleware('http')
    async def security(request, call_next):
        try:
            response = await call_next(request)
        except SQLAlchemyError:
            response = JSONResponse({'error': {'code': 'database_unavailable', 'message': '데이터베이스를 확인해 주세요.'}}, status_code=503)
        response.headers['X-Content-Type-Options'] = 'nosniff'
        response.headers['Referrer-Policy'] = 'no-referrer'
        response.headers['X-Frame-Options'] = 'SAMEORIGIN'
        response.headers['Content-Security-Policy'] = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; frame-src 'self'; connect-src 'self'; img-src 'self' data:; object-src 'none'; base-uri 'none'; frame-ancestors 'self'"
        if not request.url.path.startswith('/assets/'):
            response.headers.setdefault('Cache-Control', 'no-store')
        return response

    def db_required():
        if not app.state.db_ready:
            fail(503, '데이터베이스를 확인해 주세요.')
        return factory()

    def get_session(db, request):
        token = request.cookies.get(COOKIE, '')
        row = db.get(Session, digest(token)) if token else None
        return row if row and row.auth_mode == settings.auth_mode and row.expires > time.time() else None

    def user_required(db, request, approved=True):
        session = get_session(db, request)
        user = db.get(User, session.user_id) if session and session.user_id else None
        if not user or not user.subject.startswith('google:' if settings.auth_mode == 'google' else 'development:'):
            fail(401, '로그인이 필요합니다.')
        if approved and user.status != 'approved':
            fail(403, '관리자 승인이 필요합니다.')
        return user

    def mutation(db, request):
        session = get_session(db, request)
        csrf = request.headers.get('x-csrf-token', '')
        if (request.headers.get('origin') != settings.public_origin or not session or not csrf
                or not hmac.compare_digest(session.csrf, csrf)
                or request.headers.get('sec-fetch-site') == 'cross-site'):
            fail(403, '요청 출처 또는 보안 토큰을 확인해 주세요.')

    def set_cookie(response, name, token, seconds, path='/'):
        response.set_cookie(name, token, max_age=seconds, path=path, httponly=True,
                            secure=settings.secure_cookie, samesite='lax')

    async def nlp_health():
        try:
            response = await app.state.nlp.get('/api/health', timeout=2)
            data = response.json() if response.status_code == 200 else {}
            return {'ready': data.get('ready') is True, 'updating': data.get('updating') is True}
        except (httpx.HTTPError, ValueError, AttributeError):
            return {'ready': False, 'updating': False}

    @app.get('/api/health')
    async def health():
        return {'ready': app.state.db_ready, 'google_configured': settings.google_configured,
                'auth_mode': settings.auth_mode}

    @app.get('/api/session')
    async def session_info(request: Request):
        result = {'authenticated': False, 'auth_mode': settings.auth_mode,
                  'google_configured': settings.google_configured, 'google_login_url': '/auth/google/start',
                  'user': None, 'nlp': await nlp_health()}
        if settings.auth_mode == 'google' and not settings.google_configured:
            result['notice'] = 'Google 로그인 설정이 없습니다. 운영자가 웹 OAuth 클라이언트와 허용 Workspace 도메인을 설정해야 합니다.'
        elif settings.auth_mode == 'development':
            result['notice'] = '개발 모드: 합성 테스트 계정이며 실제 Google 인증이 아닙니다.'
        response = JSONResponse(result)
        try:
            if not app.state.db_ready:
                raise SQLAlchemyError()
            with factory() as db:
                row = get_session(db, request)
                if row is None:
                    token, row = rotate_session(db, request.cookies.get(COOKIE), None, settings)
                    set_cookie(response, COOKIE, token, settings.session_seconds)
                user = db.get(User, row.user_id) if row.user_id else None
                if user and not user.subject.startswith('google:' if settings.auth_mode == 'google' else 'development:'):
                    user = None
                result.update(authenticated=bool(user), user=public_user(user) if user else None, csrf_token=row.csrf)
        except SQLAlchemyError:
            result['notice'] = '데이터베이스 연결이 준비되지 않았습니다. ' + result.get('notice', '')
        response.body = json.dumps(result, ensure_ascii=False).encode('utf-8')
        response.headers['content-length'] = str(len(response.body))
        return response

    @app.post('/api/logout')
    async def logout(request: Request):
        with db_required() as db:
            mutation(db, request)
            row = get_session(db, request)
            db.delete(row)
            db.commit()
        response = JSONResponse({'ok': True})
        response.delete_cookie(COOKIE, path='/', httponly=True, secure=settings.secure_cookie, samesite='lax')
        return response

    @app.get('/api/development/users')
    async def dev_users():
        if settings.auth_mode != 'development':
            fail(404)
        with db_required() as db:
            users = db.scalars(select(User).where(User.subject.startswith('development:'))).all()
            return {'users': [{'key': u.subject.removeprefix('development:'), 'name': u.name, 'role': u.role, 'businesses': u.businesses} for u in users]}

    @app.post('/api/development/login')
    async def dev_login(request: Request):
        if settings.auth_mode != 'development':
            fail(404)
        with db_required() as db:
            mutation(db, request)
            data = await json_body(request)
            key = data.get('key')
            if not isinstance(key, str) or len(key) > 100:
                fail(400)
            user = db.scalar(select(User).where(User.subject == 'development:' + key))
            if not user:
                fail(401)
            token, row = rotate_session(db, request.cookies.get(COOKIE), user.id, settings)
            response = JSONResponse({'user': public_user(user), 'csrf_token': row.csrf, 'development': True})
            set_cookie(response, COOKIE, token, settings.session_seconds)
            return response

    @app.get('/auth/google/start')
    async def google_start(request: Request):
        if settings.auth_mode != 'google':
            fail(404)
        if not settings.google_configured:
            fail(503, 'Google 웹 OAuth 클라이언트와 허용 Workspace 도메인이 설정되지 않았습니다.')
        with db_required() as db:
            state, browser, verifier, nonce = [secrets.token_urlsafe(32) for _ in range(4)]
            db.execute(delete(OAuthState).where(OAuthState.expires < time.time()))
            db.add(OAuthState(state_hash=digest(state), browser_hash=digest(browser), verifier=verifier, nonce=nonce, expires=time.time()+600))
            db.commit()
        challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b'=').decode()
        response = RedirectResponse(provider.authorization_url(settings, state, challenge, nonce), status_code=302)
        set_cookie(response, OAUTH_COOKIE, browser, 600, '/auth/google')
        return response

    @app.get('/auth/google/callback')
    async def google_callback(request: Request):
        if settings.auth_mode != 'google' or not settings.google_configured:
            fail(503, 'Google 로그인이 설정되지 않았습니다.')
        state = request.query_params.get('state', '')
        code = request.query_params.get('code', '')
        if (not state or len(state) > 128 or not code or len(code) > 4096
                or any(len(request.query_params.getlist(k)) != 1 for k in ('state', 'code'))):
            fail(400, '로그인 요청을 다시 시작해 주세요.')
        with db_required() as db:
            row = db.scalar(select(OAuthState).where(OAuthState.state_hash == digest(state)).with_for_update())
            browser = request.cookies.get(OAUTH_COOKIE, '')
            if not row or row.expires < time.time() or not browser or not hmac.compare_digest(row.browser_hash, digest(browser)):
                fail(400, '로그인 요청을 다시 시작해 주세요.')
            verifier, nonce = row.verifier, row.nonce
            # DELETE predicate makes state single-use even for concurrent SQLite callbacks.
            consumed = db.execute(delete(OAuthState).where(OAuthState.state_hash == row.state_hash))
            if consumed.rowcount != 1:
                fail(400)
            db.commit()
            try:
                claims = await provider.exchange(settings, code, verifier)
                subject, email, name = validate_claims(claims, settings, nonce)
            except Exception:
                fail(401, 'Google 인증을 확인할 수 없습니다. 다시 로그인해 주세요.')
            # Serialize all grant changes including initial operator bootstrap.
            db.execute(update(Guard).where(Guard.key == 'authorization').values(version=Guard.version+1))
            user = db.scalar(select(User).where(User.subject == 'google:' + subject))
            if user is None:
                user = User(subject='google:' + subject, email=email, verified=True, name=name,
                            role='member', status='pending', businesses=[])
                admins = db.scalar(select(User.id).where(User.role == 'admin', User.status == 'approved', User.subject.startswith('google:')).limit(1))
                if email in settings.bootstrap_admin_emails and admins is None:
                    user.role, user.status = 'admin', 'approved'
                db.add(user)
                db.flush()
            else:
                user.email, user.name, user.verified = email, name, True
            token, session = rotate_session(db, request.cookies.get(COOKIE), user.id, settings)
            response = RedirectResponse('/ask' if user.status == 'approved' else '/login', status_code=302)
            set_cookie(response, COOKIE, token, settings.session_seconds)
            response.delete_cookie(OAUTH_COOKIE, path='/auth/google')
            return response

    @app.get('/api/admin/users')
    async def users(request: Request):
        with db_required() as db:
            actor = user_required(db, request)
            if actor.role not in {'admin', 'leader'}:
                fail(403)
            rows = db.scalars(select(User).where(User.subject.startswith('google:' if settings.auth_mode == 'google' else 'development:')).order_by(User.name)).all()
            if actor.role == 'leader':
                rows = [u for u in rows if u.role == 'member' and set(u.businesses) <= set(actor.businesses)]
            return {'users': [public_user(u) for u in rows],
                    'businesses': list(db.scalars(select(Business.name).where(Business.active == True))) if actor.role == 'admin' else actor.businesses}

    @app.post('/api/admin/users/{user_id}/approval')
    async def approval(user_id: str, request: Request):
        data = await json_body(request)
        with db_required() as db:
            mutation(db, request)
            db.execute(update(Guard).where(Guard.key == 'authorization').values(version=Guard.version+1))
            actor = user_required(db, request)
            target = db.get(User, user_id)
            if actor.role not in {'admin', 'leader'}:
                fail(403)
            if target is None or not target.subject.startswith('google:' if settings.auth_mode == 'google' else 'development:'):
                fail(404)
            role, approved = data.get('role'), data.get('approved')
            if role not in {'admin', 'leader', 'member'} or not isinstance(approved, bool):
                fail(400)
            grants = strings(data.get('businesses'), business=True, limit=128)
            active = set(db.scalars(select(Business.name).where(Business.active == True)))
            if not set(grants) <= active:
                fail(400, '등록된 활성 사업을 선택해 주세요.')
            if actor.role == 'leader':
                if (role != 'member' or target.role != 'member' or not set(target.businesses) <= set(actor.businesses)
                        or not set(grants) <= set(actor.businesses)):
                    fail(403)
                # Leaders approve, but cannot broaden explicit document/intent restrictions.
                for key in ('allowed_doc_ids', 'allowed_intent_keys'):
                    if key in data and data[key] != getattr(target, key):
                        fail(403)
            if target.role == 'admin' and target.status == 'approved' and (role != 'admin' or not approved):
                others = db.scalar(select(User.id).where(User.role == 'admin', User.status == 'approved', User.id != target.id,
                                                         User.subject.startswith('google:' if settings.auth_mode == 'google' else 'development:')).limit(1))
                if others is None:
                    fail(409, '마지막 승인 관리자는 변경할 수 없습니다.')
            target.role, target.status, target.businesses = role, ('approved' if approved else 'pending'), grants
            for key in ('allowed_doc_ids', 'allowed_intent_keys'):
                if key in data:
                    setattr(target, key, None if data[key] is None else strings(data[key]))
            db.commit()
            return {'user': public_user(target)}

    @app.get('/api/admin/businesses')
    async def businesses(request: Request):
        with db_required() as db:
            if user_required(db, request).role != 'admin':
                fail(403)
            return {'businesses': [{'name': b.name, 'active': b.active} for b in db.scalars(select(Business).order_by(Business.name))]}

    @app.post('/api/admin/businesses')
    async def add_business(request: Request):
        data = await json_body(request)
        name = strings([data.get('name')], business=True)[0]
        with db_required() as db:
            mutation(db, request)
            if user_required(db, request).role != 'admin':
                fail(403)
            row = db.get(Business, name)
            if row is None:
                db.add(Business(name=name, active=True))
            else:
                row.active = True
            db.commit()
            return {'businesses': [{'name': b.name, 'active': b.active} for b in db.scalars(select(Business).order_by(Business.name))]}

    @app.api_route('/api/nlp/{route:path}', methods=['GET', 'HEAD', 'POST', 'PATCH', 'PUT', 'DELETE', 'OPTIONS'])
    async def proxy(route: str, request: Request):
        if not any(re.fullmatch(pattern, route) for pattern in NLP_ROUTES.get(request.method, [])):
            fail(404)
        if any(part in {'.', '..'} for part in route.split('/')) or '%' in route or '\\' in route:
            fail(404)
        with db_required() as db:
            user = user_required(db, request)
            if route.startswith('admin/') and user.role != 'admin':
                fail(403)
            if request.method not in {'GET', 'HEAD'}:
                mutation(db, request)
            supplied = request.query_params.getlist('business')
            if supplied and (len(supplied) != 1 or supplied[0] not in user.businesses):
                fail(403)
            portal_context = context(user)
        if not settings.nlp_service_token:
            fail(503, 'NLP 서비스 인증 설정이 없습니다.')
        headers = {name: request.headers[name] for name in ('range', 'if-none-match', 'content-type', 'accept') if name in request.headers}
        headers['Authorization'] = 'Bearer ' + settings.nlp_service_token
        headers['X-Portal-Context'] = base64.urlsafe_b64encode(json.dumps(portal_context, ensure_ascii=False, separators=(',', ':')).encode()).rstrip(b'=').decode()
        body = await body_bytes(request) if request.method not in {'GET', 'HEAD'} else b''
        try:
            upstream = await app.state.nlp.request(request.method, '/api/' + route,
                                                   params=list(request.query_params.multi_items()), headers=headers, content=body)
        except httpx.HTTPError:
            fail(502, 'NLP 서비스에 연결할 수 없습니다.')
        # Never expose upstream cookies, auth headers, redirects or arbitrary URLs.
        response_headers = {name: upstream.headers[name] for name in (
            'content-type', 'content-range', 'accept-ranges', 'content-disposition', 'etag', 'cache-control', 'last-modified') if name in upstream.headers}
        if 300 <= upstream.status_code < 400 and upstream.status_code != 304:
            fail(502, 'NLP 응답을 확인할 수 없습니다.')
        return Response(upstream.content if request.method != 'HEAD' else b'', status_code=upstream.status_code, headers=response_headers)

    @app.get('/assets/{asset:path}')
    async def asset_file(asset: str):
        assets = (Path(settings.frontend_dist) / 'assets').resolve()
        candidate = (assets / asset).resolve()
        if not candidate.is_relative_to(assets) or not candidate.is_file():
            fail(404)
        return FileResponse(candidate)

    @app.get('/{route:path}')
    async def frontend(route: str):
        if '/' + route not in SPA_ROUTES:
            fail(404)
        index = Path(settings.frontend_dist) / 'index.html'
        if not index.is_file():
            fail(503, '프런트엔드 빌드가 없습니다. frontend에서 npm ci 및 npm run build를 실행해 주세요.')
        return FileResponse(index, media_type='text/html')

    return app
