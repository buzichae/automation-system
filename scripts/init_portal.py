"""Create ignored local configuration, preserving every existing real value."""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import secrets
import tempfile

ROOT = Path(__file__).resolve().parents[1]
KEY = re.compile(r"^[A-Za-z_][A-Za-z0-9_]*$")


def placeholder(value: str) -> bool:
    value = value.strip().lower()
    return (not value or value in {"changeme", "change-me", "replace-me", "your-client-id", "your-client-secret"}
            or value.startswith(("replace-with-", "<")) and (not value.startswith("<") or value.endswith(">")))


def env_values(text: str) -> dict[str, str]:
    """Read a deliberately small, non-executable dotenv subset."""
    values = {}
    for line in text.splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        if stripped.startswith("export "):
            stripped = stripped[7:]
        key, separator, value = stripped.partition("=")
        key, value = key.strip(), value.strip()
        if not separator or not KEY.fullmatch(key):
            raise ValueError("Invalid local environment syntax; use KEY=value lines")
        if value.startswith('"'):
            try:
                value = json.loads(value)
            except ValueError:
                raise ValueError("Use JSON-style quoted environment strings") from None
        elif value.startswith("'") and value.endswith("'"):
            value = value[1:-1]
        else:
            value = re.split(r"\s+#", value, maxsplit=1)[0].rstrip()
        if not isinstance(value, str) or "\n" in value or "\r" in value or "\x00" in value:
            raise ValueError("Environment values must be single-line strings")
        if key in values:
            raise ValueError("Duplicate local environment key: " + key)
        values[key] = value
    return values


def private_dir(directory: Path) -> Path:
    directory.mkdir(parents=True, exist_ok=True, mode=0o700)
    if os.name != "nt":
        directory.chmod(0o700)
    return directory


def private_write(target: Path, text: str) -> None:
    private_dir(target.parent)
    descriptor, temporary = tempfile.mkstemp(prefix=".portal-", dir=target.parent)
    try:
        with os.fdopen(descriptor, "w", encoding="utf-8", newline="\n") as stream:
            stream.write(text)
        os.chmod(temporary, 0o600)
        os.replace(temporary, target)
    finally:
        Path(temporary).unlink(missing_ok=True)


def initialize(root: Path, env_file: Path) -> list[str]:
    old = env_file.read_text(encoding="utf-8-sig") if env_file.exists() else ""
    values = env_values(old)
    defaults = {
        "DB_HOST": "localhost", "DB_PORT": "5432", "DB_NAME": "portal", "DB_USER": "portal",
        "DB_PASSWORD": secrets.token_urlsafe(36), "DB_PUBLISHED_PORT": "5432",
        "PORTAL_PUBLISHED_PORT": "8080", "PORTAL_PUBLIC_ORIGIN": "http://localhost:8080",
        "PORTAL_AUTH_MODE": "google", "NLP_SERVICE_TOKEN": secrets.token_urlsafe(48),
        "PORTAL_GOOGLE_CLIENT_ID": "", "PORTAL_GOOGLE_CLIENT_SECRET": "",
        "PORTAL_GOOGLE_ALLOWED_DOMAINS": "", "PORTAL_BOOTSTRAP_ADMIN_EMAILS": "",
        "LOCAL_UID": str(os.getuid() if hasattr(os, "getuid") else 1000),
        "LOCAL_GID": str(os.getgid() if hasattr(os, "getgid") else 1000),
    }
    changed = [key for key, value in defaults.items() if key not in values or placeholder(values[key]) and values[key] != value]
    lines = []
    for line in old.splitlines():
        stripped = line.strip().removeprefix("export ")
        key = stripped.partition("=")[0].strip()
        lines.append(key + "=" + json.dumps(defaults[key]) if key in changed else line)
    existing = set(values)
    lines.extend(key + "=" + json.dumps(defaults[key]) for key in changed if key not in existing)
    if changed or not env_file.exists():
        private_write(env_file, "\n".join(lines) + "\n")
    else:
        os.chmod(env_file, 0o600)
    for name in ("local-config", "local-data/postgres", "local-data/postgres-logs", "local-data/nlp", "local-data/model-cache"):
        private_dir(root / name)
    return changed


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--env-file", type=Path, default=ROOT / ".env")
    args = parser.parse_args(argv)
    try:
        changed = initialize(ROOT, args.env_file.resolve())
    except (OSError, ValueError):
        parser.exit(1, "Local configuration could not be initialized; check file access and dotenv syntax.\n")
    print("Initialized keys: " + (", ".join(changed) if changed else "none (existing values preserved)"))
    print("Google credentials and allowed domains must be operator-configured. No account is automatically made admin.")
    if os.name == "nt":
        print("Windows: keep this directory in your private user profile; chmod does not replace Windows ACLs.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
