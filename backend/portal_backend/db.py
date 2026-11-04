"""포털 전용 테이블. NLP 지식 저장소와 기존 클라우드 스키마는 변경하지 않는다."""
import hashlib
import json
from pathlib import Path
import secrets
import time
import uuid

from sqlalchemy import Boolean, Float, ForeignKey, JSON, String, create_engine, select
from sqlalchemy.orm import DeclarativeBase, Mapped, mapped_column, sessionmaker
from sqlalchemy.pool import StaticPool


class Base(DeclarativeBase):
    pass


class User(Base):
    __tablename__ = 'portal_users'
    id: Mapped[str] = mapped_column(String(64), primary_key=True, default=lambda: uuid.uuid4().hex)
    subject: Mapped[str] = mapped_column(String(256), unique=True)
    email: Mapped[str | None] = mapped_column(String(320), nullable=True)
    verified: Mapped[bool] = mapped_column(Boolean, default=False)
    name: Mapped[str] = mapped_column(String(256))
    role: Mapped[str] = mapped_column(String(16), default='member')
    status: Mapped[str] = mapped_column(String(16), default='pending')
    businesses: Mapped[list] = mapped_column(JSON, default=list)
    allowed_doc_ids: Mapped[list | None] = mapped_column(JSON, nullable=True)
    allowed_intent_keys: Mapped[list | None] = mapped_column(JSON, nullable=True)


class Session(Base):
    __tablename__ = 'portal_sessions'
    token_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    user_id: Mapped[str | None] = mapped_column(ForeignKey('portal_users.id'), nullable=True)
    auth_mode: Mapped[str] = mapped_column(String(16))
    csrf: Mapped[str] = mapped_column(String(128))
    expires: Mapped[float] = mapped_column(Float)


class OAuthState(Base):
    __tablename__ = 'portal_oauth_states'
    state_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    browser_hash: Mapped[str] = mapped_column(String(64))
    verifier: Mapped[str] = mapped_column(String(128))
    nonce: Mapped[str] = mapped_column(String(128))
    expires: Mapped[float] = mapped_column(Float)


class Business(Base):
    __tablename__ = 'portal_businesses'
    name: Mapped[str] = mapped_column(String(100), primary_key=True)
    active: Mapped[bool] = mapped_column(Boolean, default=True)


class Guard(Base):
    __tablename__ = 'portal_guards'
    key: Mapped[str] = mapped_column(String(32), primary_key=True)
    version: Mapped[int] = mapped_column(default=0)


def digest(value):
    return hashlib.sha256(value.encode('utf-8')).hexdigest()


def public_user(user):
    return {key: getattr(user, key) for key in ('id', 'name', 'email', 'role', 'status', 'businesses', 'allowed_doc_ids', 'allowed_intent_keys')}


def context(user):
    value = {key: getattr(user, key) for key in ('id', 'name', 'role', 'businesses')}
    for key in ('allowed_doc_ids', 'allowed_intent_keys'):
        if getattr(user, key) is not None:
            value[key] = getattr(user, key)
    return value


def database(settings):
    kwargs = {'pool_pre_ping': True}
    if settings.database_url.startswith('sqlite'):
        kwargs['connect_args'] = {'check_same_thread': False}
        if ':memory:' in settings.database_url:
            kwargs['poolclass'] = StaticPool
    engine = create_engine(settings.database_url, **kwargs)
    return engine, sessionmaker(engine, expire_on_commit=False)


def initialize(engine, factory, settings):
    Base.metadata.create_all(engine)
    with factory.begin() as db:
        if db.get(Guard, 'authorization') is None:
            db.add(Guard(key='authorization', version=0))
        catalog = json.loads((Path(__file__).resolve().parents[1] / 'seed' / 'businesses.json').read_text(encoding='utf-8-sig'))
        for name in catalog.get('businesses', []):
            if not isinstance(name, str) or not name.strip() or len(name) > 100 or ';' in name:
                raise ValueError('Invalid business catalog')
            if db.get(Business, name) is None:
                db.add(Business(name=name, active=True))
                db.flush()
        if settings.auth_mode == 'development':
            seed = json.loads(Path(settings.dev_users_file).read_text(encoding='utf-8-sig'))
            rows = seed.get('users', []) if isinstance(seed, dict) else seed
            if not isinstance(rows, list):
                raise ValueError('Development users must be a JSON list')
            for row in rows:
                key = row['key']
                if not isinstance(key, str) or not key or len(key) > 100 or row['role'] not in {'member', 'leader', 'admin'}:
                    raise ValueError('Invalid development profile')
                businesses = row.get('businesses', [])
                if not isinstance(businesses, list) or any(not isinstance(x, str) or not x.strip() or len(x) > 100 or ';' in x for x in businesses):
                    raise ValueError('Invalid development businesses')
                subject = 'development:' + key
                if db.scalar(select(User).where(User.subject == subject)) is None:
                    db.add(User(subject=subject, name=row['name'], email=row.get('email'), verified=False,
                                role=row['role'], status=row.get('status', 'approved'), businesses=businesses,
                                allowed_doc_ids=row.get('allowed_doc_ids'), allowed_intent_keys=row.get('allowed_intent_keys')))
                for name in businesses:
                    if db.get(Business, name) is None:
                        db.add(Business(name=name, active=True))
                        db.flush()


def rotate_session(db, old_token, user_id, settings):
    old = db.get(Session, digest(old_token)) if old_token else None
    if old is not None:
        db.delete(old)
    token = secrets.token_urlsafe(32)
    row = Session(token_hash=digest(token), user_id=user_id, auth_mode=settings.auth_mode, csrf=secrets.token_urlsafe(32),
                  expires=time.time() + settings.session_seconds)
    db.add(row)
    db.commit()
    return token, row
