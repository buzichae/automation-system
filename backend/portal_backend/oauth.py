"""실제 Google 코드 교환과 google-auth 서명 검증. 테스트만 공급자를 대체한다."""
import asyncio
import hmac
import time
from urllib.parse import urlencode
import httpx
from google.auth.transport.requests import Request
from google.oauth2 import id_token


class GoogleProvider:
    def authorization_url(self, settings, state, challenge, nonce):
        return 'https://accounts.google.com/o/oauth2/v2/auth?' + urlencode({
            'client_id': settings.google_client_id, 'redirect_uri': settings.redirect_uri,
            'response_type': 'code', 'scope': 'openid email profile', 'state': state,
            'code_challenge': challenge, 'code_challenge_method': 'S256', 'nonce': nonce,
            'prompt': 'select_account',
        })

    async def exchange(self, settings, code, verifier):
        async with httpx.AsyncClient(timeout=15, follow_redirects=False) as client:
            response = await client.post('https://oauth2.googleapis.com/token', data={
                'grant_type': 'authorization_code', 'code': code, 'code_verifier': verifier,
                'redirect_uri': settings.redirect_uri, 'client_id': settings.google_client_id,
                'client_secret': settings.google_client_secret,
            })
            response.raise_for_status()
            token = response.json()['id_token']
        # verify_oauth2_token validates signature, audience, expiry and Google issuer.
        return await asyncio.to_thread(id_token.verify_oauth2_token, token, Request(), settings.google_client_id)


def validate_claims(claims, settings, nonce):
    """SDK 검증 후에도 Workspace/nonce와 필수 클레임을 독립적으로 확인한다."""
    email = claims.get('email', '')
    domain = email.rpartition('@')[2].lower() if isinstance(email, str) else ''
    if (claims.get('iss') not in {'accounts.google.com', 'https://accounts.google.com'}
            or claims.get('aud') != settings.google_client_id
            or not isinstance(claims.get('exp'), (int, float)) or claims['exp'] <= time.time()
            or claims.get('email_verified') is not True
            or not isinstance(claims.get('nonce'), str) or not hmac.compare_digest(claims['nonce'], nonce)
            or not isinstance(claims.get('sub'), str) or not claims['sub'] or len(claims['sub']) > 200
            or not isinstance(email, str) or len(email) > 320 or not domain
            or domain not in settings.google_allowed_domains
            or str(claims.get('hd', '')).lower() != domain):
        raise ValueError('Invalid Google identity')
    name = claims.get('name', email)
    if not isinstance(name, str) or not name.strip() or len(name) > 256:
        name = email[:256]
    return claims['sub'], email.lower(), name
