"""Test fixtures confined to the checkout, using ordinary directory permissions."""
from contextlib import contextmanager
from pathlib import Path
import shutil
import uuid


@contextmanager
def project_temp_directory():
    root = Path(__file__).resolve().parents[1]
    # tempfile's private 0700 ACL can be inaccessible to a constrained Windows token.
    # Keep all assertions unchanged and isolate files in a normally created directory.
    directory = root / (".test-work-" + uuid.uuid4().hex)
    directory.mkdir()
    try:
        yield str(directory)
    finally:
        shutil.rmtree(directory)
