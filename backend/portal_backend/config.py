"""환경 설정. Google 기본값과 개발 전용 SQLite를 명시적으로 분리한다."""
from dataclasses import dataclass, field
import json
import os
from pathlib import Path
from urllib.parse import urlsplit
from sqlalchemy.engine import URL

BACKEND = Path(__file__).resolve().parents[1]


def csv(value):
    return frozenset(part.strip().lower() for part in value.split(',') if part.strip())


@dataclass(frozen=True)
class Settings:
    auth_mode: str = 'google'
    database_url: str = field(default='postgresql+psycopg://portal@localhost:5432/portal', repr=False)
    public_origin: str = 'http://localhost:8080'
    nlp_url: str = 'http://127.0.0.1:8081'
    nlp_service_token: str = field(default='', repr=False)
    google_client_id: str = ''
    google_client_secret: str = field(default='', repr=False)
    google_allowed_domains: frozenset = frozenset()
    bootstrap_admin_emails: frozenset = frozenset()
    dev_users_file: Path = BACKEND / 'seed' / 'dev_users.json'
    frontend_dist: Path = BACKEND.parent / 'frontend' / 'dist'
    testing: bool = False
    session_seconds: int = 43200

    def __post_init__(self):
        if self.database_url.startswith('postgresql://'):
            object.__setattr__(self, 'database_url', self.database_url.replace('postgresql://', 'postgresql+psycopg://', 1))
        if self.auth_mode not in {'google', 'development'}:
            raise ValueError('PORTAL_AUTH_MODE must be google or development')
        if self.database_url.startswith('sqlite') and not (self.testing or self.auth_mode == 'development'):
            raise ValueError('SQLite requires explicit development or test mode')
        if not self.database_url.startswith(('sqlite', 'postgresql')):
            raise ValueError('PostgreSQL is required outside explicit development/tests')
        for url in (self.public_origin, self.nlp_url):
            parsed = urlsplit(url)
            if parsed.scheme not in {'http', 'https'} or not parsed.hostname or parsed.username or parsed.password or parsed.query or parsed.fragment:
                raise ValueError('Invalid portal origin or NLP URL')
        if urlsplit(self.public_origin).path not in {'', '/'}:
            raise ValueError('PORTAL_PUBLIC_ORIGIN must not have a path')
        object.__setattr__(self, 'public_origin', self.public_origin.rstrip('/'))
        object.__setattr__(self, 'nlp_url', self.nlp_url.rstrip('/'))
        object.__setattr__(self, 'google_allowed_domains', frozenset(x.lower() for x in self.google_allowed_domains))
        object.__setattr__(self, 'bootstrap_admin_emails', frozenset(x.lower() for x in self.bootstrap_admin_emails))

    @property
    def google_configured(self):
        return bool(self.google_client_id and self.google_client_secret and self.google_allowed_domains)

    @property
    def secure_cookie(self):
        return self.public_origin.startswith('https://')

    @property
    def redirect_uri(self):
        return self.public_origin + '/auth/google/callback'

    @classmethod
    def from_env(cls):
        client_id = os.getenv('PORTAL_GOOGLE_CLIENT_ID', '')
        client_secret = os.getenv('PORTAL_GOOGLE_CLIENT_SECRET', '')
        config_file = os.getenv('PORTAL_GOOGLE_CLIENT_CONFIG_FILE')
        if config_file:
            try:
                config = json.loads(Path(config_file).read_text(encoding='utf-8-sig'))['web']
                client_id = client_id or config['client_id']
                client_secret = client_secret or config['client_secret']
            except FileNotFoundError:
                pass  # Optional secret mount absent: keep Google explicitly unconfigured.
            except (OSError, ValueError, KeyError, TypeError):
                raise ValueError('Google web client configuration cannot be read') from None
        return cls(auth_mode=os.getenv('PORTAL_AUTH_MODE', 'google'),
                   database_url=os.getenv('PORTAL_DATABASE_URL') or URL.create(
                       'postgresql+psycopg', username=os.getenv('DB_USER', 'portal'),
                       password=os.getenv('DB_PASSWORD'), host=os.getenv('DB_HOST', 'localhost'),
                       port=int(os.getenv('DB_PORT', '5432')), database=os.getenv('DB_NAME', 'portal')
                   ).render_as_string(hide_password=False),
                   public_origin=os.getenv('PORTAL_PUBLIC_ORIGIN', cls.public_origin),
                   nlp_url=os.getenv('PORTAL_NLP_URL', cls.nlp_url),
                   nlp_service_token=os.getenv('NLP_SERVICE_TOKEN', ''),
                   google_client_id=client_id, google_client_secret=client_secret,
                   google_allowed_domains=csv(os.getenv('PORTAL_GOOGLE_ALLOWED_DOMAINS', '')),
                   bootstrap_admin_emails=csv(os.getenv('PORTAL_BOOTSTRAP_ADMIN_EMAILS', '')),
                   dev_users_file=Path(os.getenv('PORTAL_DEV_USERS_FILE', str(BACKEND / 'seed' / 'dev_users.json'))))
