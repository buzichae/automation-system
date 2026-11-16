"""Stream a tar.gz of one SQLite snapshot and its registered PDFs from NLP."""

from contextlib import closing
import json
from pathlib import Path
import sqlite3
import sys
import tarfile
from tempfile import TemporaryDirectory


def write_archive(state: Path) -> None:
    database = state / "knowledge.sqlite3"
    uploads = state / "uploads"
    if state.is_symlink() or database.is_symlink() or uploads.is_symlink():
        raise ValueError("NLP state, database, and uploads must use their normal storage paths")

    with TemporaryDirectory(prefix="portal-nlp-backup-") as temp:
        snapshot = Path(temp) / database.name
        with closing(sqlite3.connect(f"{database.as_uri()}?mode=ro")) as source:
            with closing(sqlite3.connect(snapshot)) as target:
                source.backup(target)
                if target.execute("PRAGMA quick_check").fetchone() != ("ok",):
                    raise ValueError("NLP SQLite snapshot failed its integrity check")
                row = target.execute("SELECT snapshot FROM knowledge WHERE id=1").fetchone()
                if row is None:
                    raise ValueError("NLP knowledge snapshot is missing")
                documents = json.loads(row[0])["documents"]

        # NLP adds each PDF under a new filename before committing its catalog entry.
        # Include only files referenced by the snapshot, including inactive documents.
        files = []
        for document in documents:
            name = document["file"]
            if "/" in name or "\\" in name or not name.lower().endswith(".pdf"):
                raise ValueError("Unexpected PDF filename in the NLP snapshot")
            path = uploads / name
            if path.is_symlink() or not path.is_file():
                raise ValueError("A PDF referenced by the NLP snapshot is missing or invalid")
            files.append(path)

        with tarfile.open(mode="w|gz", fileobj=sys.stdout.buffer) as archive:
            archive.add(snapshot, arcname=snapshot.name)
            archive.add(uploads, arcname="uploads", recursive=False)
            for path in files:
                archive.add(path, arcname=f"uploads/{path.name}", recursive=False)


if __name__ == "__main__":
    write_archive(Path("/data/state"))
