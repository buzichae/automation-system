"""Check the real HTTPS trial-login flow without printing credentials or cookies."""
import argparse
from http.cookiejar import CookieJar
import json
import os
from pathlib import Path
import re
import ssl
import sys
from urllib.error import HTTPError, URLError
from urllib.parse import unquote, urlsplit
from urllib.request import (HTTPCookieProcessor, HTTPRedirectHandler, HTTPSHandler,
                            Request, build_opener)


class CheckFailed(Exception):
    pass


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, request, response, code, message, headers, newurl):
        return None


def require(condition, message):
    if not condition:
        raise CheckFailed(message)


class HTTPSCheck:
    def __init__(self, url, ca_file=None):
        parsed = urlsplit(url)
        require(parsed.scheme == 'https' and parsed.hostname, 'Use an HTTPS URL.')
        require(not parsed.username and not parsed.password and not parsed.query and not parsed.fragment,
                'The URL must not contain credentials, a query or a fragment.')
        self.path = parsed.path.rstrip('/')
        require(re.fullmatch(r'(/[A-Za-z0-9_-]+)+', self.path), 'Include BASE_PATH, for example /portal.')
        self.base = url.rstrip('/')
        self.origin = 'https://' + parsed.netloc
        self.jar = CookieJar()
        # Hostname and certificate validation remain enabled, including test CAs.
        context = ssl.create_default_context(cafile=str(Path(ca_file)) if ca_file else None)
        self.opener = build_opener(NoRedirect(), HTTPSHandler(context=context), HTTPCookieProcessor(self.jar))

    def request(self, path, method='GET', payload=None, csrf=True, headers=None):
        fields = {'X-Requested-With': 'fetch'}
        fields.update(headers or {})
        data = None
        if payload is not None:
            data = json.dumps(payload).encode('utf-8')
            fields['Content-Type'] = 'application/json'
        if method != 'GET':
            fields['Origin'] = self.origin
            token = next((cookie for cookie in self.jar if cookie.name == 'XSRF-TOKEN' and cookie.path == self.path), None)
            if csrf and token:
                fields['X-XSRF-TOKEN'] = unquote(token.value)
        try:
            response = self.opener.open(Request(self.base + path, data=data, method=method, headers=fields), timeout=30)
        except HTTPError as error:
            response = error
        with response:
            response.read()
            return response.status

    def cookie(self, name):
        matches = [cookie for cookie in self.jar if cookie.name == name and cookie.path == self.path]
        require(len(matches) == 1, name + ' must use the configured BASE_PATH.')
        return matches[0]

    def check(self, email, password):
        require(self.request('/api/me') == 401, 'Anonymous /api/me must return 401.')
        require(self.cookie('XSRF-TOKEN').secure, 'XSRF-TOKEN must be Secure behind HTTPS.')
        credentials = {'email': email, 'password': password}
        require(self.request('/api/auth/login', 'POST', credentials, csrf=False) == 403,
                'A login without the CSRF header must return 403.')
        require(self.request('/api/auth/login', 'POST', credentials) == 200, 'Trial login must return 200.')
        try:
            session = self.cookie('SESSION')
            attributes = {key.lower(): value for key, value in session._rest.items()}
            require(session.secure, 'SESSION must be Secure.')
            require('httponly' in attributes, 'SESSION must be HttpOnly.')
            require(str(attributes.get('samesite', '')).lower() == 'lax', 'SESSION must use SameSite=Lax.')
            require(self.request('/api/me') == 200, 'Authenticated /api/me must return 200.')

            # Force a fresh CSRF cookie so spoofed origin/prefix processing is observable.
            for cookie in list(self.jar):
                if cookie.name == 'XSRF-TOKEN':
                    self.jar.clear(cookie.domain, cookie.path, cookie.name)
            forged = {'Forwarded': 'for=192.0.2.1;proto=http;host=untrusted.invalid',
                      'X-Forwarded-Proto': 'http', 'X-Forwarded-Host': 'untrusted.invalid',
                      'X-Forwarded-Port': '80', 'X-Forwarded-Prefix': '/untrusted'}
            require(self.request('/api/me', headers=forged) == 200, 'The proxy must replace untrusted forwarded headers.')
            require(self.cookie('XSRF-TOKEN').secure, 'Spoofed headers must not downgrade the CSRF cookie.')
        finally:
            # Refresh the normal CSRF cookie before ending this check's own session.
            self.request('/api/me')
            require(self.request('/api/auth/logout', 'POST', {}) == 204, 'Logout must return 204.')
        require(self.request('/api/me') == 401, 'Logged-out /api/me must return 401.')
        return {'certificate_and_hostname_verified': True, 'anonymous': 401, 'missing_csrf': 403,
                'trial_login': 200, 'authenticated': 200, 'secure_session_and_csrf_cookies': True,
                'session_httponly_and_samesite_lax': True, 'forwarded_header_spoofing_blocked': True,
                'base_path_preserved': True, 'logout': 204, 'after_logout': 401}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--url', required=True, help='HTTPS origin and BASE_PATH, e.g. https://portal.example.com/portal')
    parser.add_argument('--ca-file', help='Optional trusted CA PEM for a local rehearsal')
    args = parser.parse_args()
    email, password = os.environ.get('PORTAL_CHECK_EMAIL'), os.environ.get('PORTAL_CHECK_PASSWORD')
    try:
        require(email and password, 'Set PORTAL_CHECK_EMAIL and PORTAL_CHECK_PASSWORD in the process environment.')
        result = HTTPSCheck(args.url, args.ca_file).check(email, password)
    except CheckFailed as error:
        print('HTTPS check failed: ' + str(error), file=sys.stderr)
        return 1
    except (URLError, OSError, ValueError):
        print('HTTPS check failed: verify connectivity, URL, CA trust and certificate hostname.', file=sys.stderr)
        return 1
    print(json.dumps(result))
    return 0


if __name__ == '__main__':
    sys.exit(main())
