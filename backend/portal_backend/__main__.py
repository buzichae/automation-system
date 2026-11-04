"""네이티브/컨테이너 실행 및 운영자 DB 초기화 명령."""
import argparse
import json
from pathlib import Path
import sys
import threading
import time

from sqlalchemy import select, update
import uvicorn

from .app import create_app
from .config import Settings
from .db import Guard, User, database, initialize


def main():
    parser = argparse.ArgumentParser(description='포털 BFF 서버')
    parser.add_argument('--host', default='127.0.0.1')
    parser.add_argument('--port', type=int, default=8080)
    parser.add_argument('--state-file', type=Path)
    parser.add_argument('--init-db', action='store_true')
    parser.add_argument('--bootstrap-admin', metavar='VERIFIED_EMAIL')
    args = parser.parse_args()
    try:
        settings = Settings.from_env()
        if args.init_db or args.bootstrap_admin:
            engine, factory = database(settings)
            initialize(engine, factory, settings)
            if args.bootstrap_admin:
                email = args.bootstrap_admin.lower().strip()
                if email not in settings.bootstrap_admin_emails:
                    raise ValueError('Operator bootstrap allowlist required')
                with factory.begin() as db:
                    db.execute(update(Guard).where(Guard.key == 'authorization').values(version=Guard.version+1))
                    if db.scalar(select(User.id).where(User.role == 'admin', User.status == 'approved', User.subject.startswith('google:'))):
                        raise ValueError('Initial admin already configured')
                    user = db.scalar(select(User).where(User.email == email, User.verified == True))
                    if not user or not user.subject.startswith('google:'):
                        raise ValueError('Verified Google account required')
                    user.role, user.status = 'admin', 'approved'
            engine.dispose()
            print('포털 데이터베이스 초기화를 완료했습니다.')
            return
        app = create_app(settings)
        server = uvicorn.Server(uvicorn.Config(app, host=args.host, port=args.port, access_log=False, log_level='warning'))
        if args.state_file:
            def ready_file():
                while not server.started and not server.should_exit:
                    time.sleep(.1)
                if server.started:
                    args.state_file.parent.mkdir(parents=True, exist_ok=True)
                    temp = args.state_file.with_suffix(args.state_file.suffix + '.tmp')
                    temp.write_text(json.dumps({'ready': True, 'url': settings.public_origin,
                                                'ready_url': settings.public_origin + '/api/health'}), encoding='utf-8')
                    temp.replace(args.state_file)
            threading.Thread(target=ready_file, daemon=True).start()
        try:
            server.run()
        finally:
            if args.state_file:
                args.state_file.unlink(missing_ok=True)
    except Exception:
        # No connection strings, OAuth code/state or credentials in console output.
        print('포털을 시작할 수 없습니다. 데이터베이스와 로컬 환경 설정을 확인해 주세요.', file=sys.stderr)
        raise SystemExit(1) from None


if __name__ == '__main__':
    main()
