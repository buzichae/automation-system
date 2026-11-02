"""Conservative pattern guard. Never retain matched values in results."""
from __future__ import annotations
import re

_RRN = re.compile(r"(?<!\d)\d{6}\s*[-–]?\s*[1-4]\d{6}(?!\d)")
_PHONE = re.compile(r"(?<!\d)01[016789][\s.\-]?\d{3,4}[\s.\-]?\d{4}(?!\d)")
_ACCOUNT = re.compile(r"(?<!\d)(?:\d{2,6}[\s\-]\d{2,6}[\s\-]\d{2,8}|\d{10,16})(?!\d)")
_ACCOUNT_CONTEXT = re.compile(r"계좌|통장|입금|송금")
_DATE = re.compile(r"\d{4}[-\s]\d{1,2}[-\s]\d{1,2}")


def detect_privacy(text: str) -> list[str]:
    kinds = []
    if _RRN.search(text):
        kinds.append("resident_number")
    if _PHONE.search(text):
        kinds.append("phone_number")
    if _ACCOUNT_CONTEXT.search(text):
        if any(not _DATE.fullmatch(match.group()) for match in _ACCOUNT.finditer(text)):
            kinds.append("account_number")
    return kinds


def safe_question(text: str) -> str:
    # Pattern coverage is finite; this is not a complete personal-data detector.
    return "[개인정보 패턴 감지: 질문 원문 미저장]" if detect_privacy(text) else text
