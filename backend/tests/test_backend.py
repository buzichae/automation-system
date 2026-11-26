"""인증 공급자/NLP는 테스트 대역이다. 실제 Google 인증·모델 정확도 검증이 아니다."""
import base64
from dataclasses import replace
import json
import os
from pathlib import Path
from unittest.mock import patch
import uuid
import time
import unittest
from urllib.parse import parse_qs, urlsplit

from fastapi.testclient import TestClient
import httpx
from sqlalchemy import select

from portal_backend import Settings, create_app
from portal_backend.db import OAuthState, Session, User, digest


class ProviderFake:
    def __init__(self):
        self.nonce = None
        self.overrides = {}
        self.exchanges = 0

    def authorization_url(self, settings, state, challenge, nonce):
        self.nonce = nonce
        self.challenge = challenge
        return 'https://accounts.google.com/fake?state=' + state

    async def exchange(self, settings, code, verifier):
        self.exchanges += 1
        return dict({'sub': 'test-subject', 'email': 'person@example.test', 'name': '합성 사용자',
                     'hd': 'example.test', 'email_verified': True, 'nonce': self.nonce,
                     'aud': settings.google_client_id, 'iss': 'https://accounts.google.com',
                     'exp': time.time()+300}, **self.overrides)


class BackendTests(unittest.TestCase):
    def setUp(self):
        directory = Path(__file__).resolve().parent / 'fixtures'
        self.seed = directory / 'users.json'
        self.settings = Settings(auth_mode='development', database_url='sqlite:///:memory:', testing=True,
                                 dev_users_file=self.seed, frontend_dist=directory/'missing-dist',
                                 nlp_service_token='test-only-service-token')
        self.received = []
        def upstream(request):
            self.received.append(request)
            if request.url.path.endswith('/file'):
                return httpx.Response(206, content=b'%PDF-test\x00\xff', headers={
                    'content-type': 'application/pdf', 'content-range': 'bytes 0-10/20',
                    'accept-ranges': 'bytes', 'content-disposition': 'inline; filename="test.pdf"',
                    'cache-control': 'private, no-store', 'set-cookie': 'bad=1'})
            return httpx.Response(200, json={'ready': True, 'updating': False, 'ok': True})
        self.transport = httpx.MockTransport(upstream)
        self.app = create_app(self.settings, nlp_transport=self.transport)
        self.client = TestClient(self.app, base_url=self.settings.public_origin)
        self.client.__enter__()
        self.addCleanup(self.client.__exit__, None, None, None)

    def login(self, key):
        session = self.client.get('/api/session').json()
        response = self.client.post('/api/development/login', json={'key': key}, headers={
            'Origin': self.settings.public_origin, 'X-CSRF-Token': session['csrf_token']})
        self.assertEqual(response.status_code, 200, response.text)
        self.csrf = response.json()['csrf_token']
        return response.json()['user']

    def headers(self):
        return {'Origin': self.settings.public_origin, 'X-CSRF-Token': self.csrf}

    def users(self):
        with self.app.state.session_factory() as db:
            return {u.subject.removeprefix('development:'): u.id for u in db.scalars(select(User))}

    def approve(self, user_id, **changes):
        return self.client.post('/api/admin/users/'+user_id+'/approval', headers=self.headers(), json={
            'approved': True, 'role': 'member', 'businesses': ['A'], **changes})

    def test_anonymous_session_and_csrf(self):
        response = self.client.get('/api/session')
        self.assertFalse(response.json()['authenticated'])
        self.assertIn('HttpOnly', response.headers['set-cookie'])
        self.assertEqual(self.client.post('/api/development/login', json={'key':'admin'}).status_code, 403)

    def test_rotation_and_logout_revoke(self):
        self.client.get('/api/session')
        old = self.client.cookies.get('portal_session')
        self.login('member')
        new = self.client.cookies.get('portal_session')
        self.assertNotEqual(old, new)
        with self.app.state.session_factory() as db:
            self.assertIsNone(db.get(Session, digest(old)))
            self.assertIsNotNone(db.get(Session, digest(new)))
        self.assertEqual(self.client.post('/api/logout', headers=self.headers()).status_code, 200)
        self.assertEqual(self.client.get('/api/nlp/documents?business=A').status_code, 401)

    def test_pending_has_no_nlp_or_admin(self):
        self.login('pending')
        self.assertEqual(self.client.get('/api/nlp/documents?business=A').status_code, 403)
        self.assertEqual(self.client.get('/api/admin/users').status_code, 403)

    def test_origin_and_csrf_required(self):
        self.login('admin')
        for headers in ({'Origin':'https://evil.invalid','X-CSRF-Token':self.csrf}, {'Origin': self.settings.public_origin}):
            self.assertEqual(self.client.post('/api/nlp/ask', json={}, headers=headers).status_code, 403)

    def test_no_client_context_trust_and_allowlists(self):
        self.login('member')
        self.client.get('/api/nlp/documents?business=A', headers={'X-Portal-Context': 'evil', 'Authorization':'Bearer browser'})
        request = self.received[-1]
        encoded = request.headers['x-portal-context']
        context = json.loads(base64.urlsafe_b64decode(encoded + '='*(-len(encoded)%4)))
        self.assertEqual(context['role'], 'member')
        self.assertNotIn('allowed_doc_ids', context)
        self.assertEqual(request.headers['authorization'], 'Bearer test-only-service-token')
        self.assertNotIn('cookie', request.headers)
        with self.app.state.session_factory.begin() as db:
            user = db.scalar(select(User).where(User.subject=='development:member'))
            user.allowed_doc_ids=[]
        self.client.get('/api/nlp/documents?business=A')
        value=self.received[-1].headers['x-portal-context']
        self.assertEqual(json.loads(base64.urlsafe_b64decode(value+'='*(-len(value)%4)))['allowed_doc_ids'], [])

    def test_proxy_allowlist_business_and_admin(self):
        self.login('member')
        for route in ('demo/login', 'demo/users', 'me', 'logout', 'arbitrary'):
            self.assertEqual(self.client.get('/api/nlp/'+route).status_code, 404)
        self.assertEqual(self.client.get('/api/nlp/documents?business=B').status_code, 403)
        self.assertEqual(self.client.get('/api/nlp/admin/knowledge').status_code, 403)

    def test_pdf_bytes_range_headers(self):
        self.login('member')
        response = self.client.get('/api/nlp/documents/doc-1/file?business=A', headers={'Range':'bytes=0-10'})
        self.assertEqual(response.status_code, 206)
        self.assertEqual(response.content, b'%PDF-test\x00\xff')
        self.assertEqual(response.headers['content-range'], 'bytes 0-10/20')
        self.assertNotIn('set-cookie', response.headers)
        self.assertEqual(self.received[-1].headers['range'], 'bytes=0-10')

    def test_multipart_unchanged(self):
        self.login('admin')
        raw=b'--boundary\r\nContent-Disposition: form-data; name="file"; filename="a.pdf"\r\n\r\n%PDF-\x00\xff\r\n--boundary--\r\n'
        response=self.client.post('/api/nlp/admin/documents', content=raw, headers={**self.headers(),'Content-Type':'multipart/form-data; boundary=boundary'})
        self.assertEqual(response.status_code, 200)
        self.assertEqual(self.received[-1].content, raw)

    def test_db_role_revocation_next_request(self):
        self.login('admin')
        with self.app.state.session_factory.begin() as db:
            user=db.scalar(select(User).where(User.subject=='development:admin'))
            user.role='member'
        self.assertEqual(self.client.get('/api/admin/users').status_code, 403)

    def test_last_admin_and_omitted_empty_permissions(self):
        self.login('admin')
        ids=self.users()
        self.assertEqual(self.approve(ids['admin']).status_code, 409)
        self.assertEqual(self.approve(ids['member'],allowed_doc_ids=[]).status_code,200)
        self.assertEqual(self.approve(ids['member']).json()['user']['allowed_doc_ids'], [])
        self.assertIsNone(self.approve(ids['member'],allowed_doc_ids=None).json()['user']['allowed_doc_ids'])

    def test_leader_cannot_escalate_or_cross_business(self):
        self.login('leader')
        ids=self.users()
        self.assertEqual(self.approve(ids['member'], role='admin').status_code,403)
        self.assertEqual(self.approve(ids['other']).status_code,403)
        self.assertEqual(self.approve(ids['admin']).status_code,403)
        self.assertEqual(self.approve(ids['pending']).status_code,200)

    def test_static_known_routes_and_missing_build(self):
        self.assertEqual(self.client.get('/ask').status_code,503)
        settings = replace(self.settings, frontend_dist=Path(__file__).resolve().parent/'fixtures'/'frontend_dist')
        with TestClient(create_app(settings, nlp_transport=self.transport)) as client:
            self.assertEqual(client.get('/ask').status_code,200)
        self.assertEqual(self.client.get('/invented').status_code,404)
        self.assertEqual(self.client.get('/assets/%2e%2e/index.html').status_code,404)

    def google_client(self, **changes):
        settings=replace(self.settings, auth_mode='google', google_client_id='test-client',
                         google_client_secret='test-only-secret', google_allowed_domains=frozenset({'example.test'}), **changes)
        fake=ProviderFake()
        app=create_app(settings, oauth_provider=fake, nlp_transport=self.transport)
        client=TestClient(app, base_url=settings.public_origin)
        client.__enter__()
        self.addCleanup(client.__exit__,None,None,None)
        return app, client, fake

    def callback(self, client):
        response=client.get('/auth/google/start',follow_redirects=False)
        state=parse_qs(urlsplit(response.headers['location']).query)['state'][0]
        return client.get('/auth/google/callback',params={'state':state,'code':'fake-code'},follow_redirects=False), state

    def test_google_missing_config_no_fallback(self):
        settings=replace(self.settings,auth_mode='google')
        with TestClient(create_app(settings,nlp_transport=self.transport)) as client:
            self.assertEqual(client.get('/api/session').status_code,200)
            self.assertFalse(client.get('/api/session').json()['google_configured'])
            self.assertEqual(client.get('/auth/google/start').status_code,503)
            self.assertEqual(client.get('/api/development/users').status_code,404)
            self.assertEqual(client.post('/api/development/login',json={'key':'admin'}).status_code,404)

    def test_google_new_user_pending_and_state_single_use(self):
        app,client,fake=self.google_client()
        response,state=self.callback(client)
        self.assertEqual(response.status_code,302)
        session=client.get('/api/session').json()
        self.assertEqual(session['user']['status'],'pending')
        self.assertEqual(session['user']['businesses'],[])
        self.assertEqual(session['user']['role'],'member')
        self.assertEqual(client.get('/auth/google/callback',params={'state':state,'code':'fake-code'}).status_code,400)
        self.assertEqual(fake.exchanges,1)

    def test_google_rejects_nonce_domain_email_audience_issuer_expiry(self):
        for override in ({'nonce':'wrong'},{'hd':'external.test'},{'email_verified':False},{'aud':'wrong'}, {'iss':'wrong'}, {'exp':0}):
            app,client,fake=self.google_client()
            fake.overrides=override
            response,_=self.callback(client)
            self.assertEqual(response.status_code,401)

    def test_google_browser_binding(self):
        app,client,fake=self.google_client()
        response=client.get('/auth/google/start',follow_redirects=False)
        state=parse_qs(urlsplit(response.headers['location']).query)['state'][0]
        client.cookies.clear()
        self.assertEqual(client.get('/auth/google/callback',params={'state':state,'code':'fake-code'}).status_code,400)
        self.assertEqual(fake.exchanges,0)

    def test_operator_only_initial_admin(self):
        app,client,fake=self.google_client(bootstrap_admin_emails=frozenset({'person@example.test'}))
        response,_=self.callback(client)
        self.assertEqual(response.status_code,302)
        self.assertEqual(client.get('/api/session').json()['user']['role'],'admin')

    def test_dev_session_cannot_authorize_google_on_shared_database(self):
        url='sqlite:///file:mode-'+uuid.uuid4().hex+'?mode=memory&cache=shared&uri=true'
        settings=replace(self.settings,database_url=url)
        devapp=create_app(settings,nlp_transport=self.transport)
        with TestClient(devapp,base_url=settings.public_origin) as development:
            csrf=development.get('/api/session').json()['csrf_token']
            response=development.post('/api/development/login',json={'key':'admin'},headers={
                'Origin':settings.public_origin,'X-CSRF-Token':csrf})
            self.assertEqual(response.status_code,200)
            cookie=development.cookies.get('portal_session')
            googleapp=create_app(replace(settings,auth_mode='google'),nlp_transport=self.transport)
            with TestClient(googleapp,base_url=settings.public_origin) as google:
                google.cookies.set('portal_session',cookie)
                self.assertEqual(google.get('/api/admin/users').status_code,401)
                self.assertFalse(google.get('/api/session').json()['authenticated'])
                self.assertEqual(google.get('/api/development/users').status_code,404)

    def test_missing_optional_google_file_keeps_google_unconfigured(self):
        with patch.dict('os.environ',{'PORTAL_AUTH_MODE':'google',
                                    'PORTAL_GOOGLE_CLIENT_CONFIG_FILE':str(self.seed.parent/'absent-google.json'),
                                    'PORTAL_GOOGLE_CLIENT_ID':'','PORTAL_GOOGLE_CLIENT_SECRET':''},clear=True):
            settings=Settings.from_env()
            self.assertFalse(settings.google_configured)
            self.assertEqual(settings.auth_mode,'google')

    def test_sqlite_requires_explicit_mode(self):
        with self.assertRaises(ValueError):
            Settings(database_url='sqlite:///:memory:')


@unittest.skipUnless(os.getenv('PORTAL_TEST_DATABASE_URL'), 'Disposable PostgreSQL URL not supplied')
class PostgreSQLPersistenceTests(unittest.TestCase):
    def test_approval_and_session_survive_new_app_and_connections(self):
        url=os.environ['PORTAL_TEST_DATABASE_URL']
        self.assertTrue(url.startswith('postgresql'), 'Use a dedicated disposable PostgreSQL database')
        fixture=Path(__file__).resolve().parent/'fixtures'/'users.json'
        settings=Settings(auth_mode='development',database_url=url,testing=True,dev_users_file=fixture)
        transport=httpx.MockTransport(lambda request:httpx.Response(200,json={'ready':True,'updating':False}))
        first=create_app(settings,nlp_transport=transport)
        with TestClient(first,base_url=settings.public_origin) as client:
            csrf=client.get('/api/session').json()['csrf_token']
            response=client.post('/api/development/login',json={'key':'admin'},headers={
                'Origin':settings.public_origin,'X-CSRF-Token':csrf})
            self.assertEqual(response.status_code,200)
            csrf=response.json()['csrf_token']
            cookie=client.cookies.get('portal_session')
            users=client.get('/api/admin/users').json()['users']
            member=next(user for user in users if user['name']=='합성 구성원')
            response=client.post('/api/admin/users/'+member['id']+'/approval',json={
                'approved':True,'role':'member','businesses':['B'],'allowed_doc_ids':[]},headers={
                'Origin':settings.public_origin,'X-CSRF-Token':csrf})
            self.assertEqual(response.status_code,200)
        # New engine/pool: both authorization state and opaque server session must persist.
        second=create_app(settings,nlp_transport=transport)
        with TestClient(second,base_url=settings.public_origin) as client:
            client.cookies.set('portal_session',cookie)
            self.assertTrue(client.get('/api/session').json()['authenticated'])
            users=client.get('/api/admin/users').json()['users']
            persisted=next(user for user in users if user['id']==member['id'])
            self.assertEqual(persisted['businesses'],['B'])
            self.assertEqual(persisted['allowed_doc_ids'],[])
            self.assertEqual(client.post('/api/logout',headers={
                'Origin':settings.public_origin,'X-CSRF-Token':csrf}).status_code,200)
        third=create_app(settings,nlp_transport=transport)
        with TestClient(third,base_url=settings.public_origin) as client:
            client.cookies.set('portal_session',cookie)
            self.assertFalse(client.get('/api/session').json()['authenticated'])


if __name__=='__main__':
    unittest.main()
