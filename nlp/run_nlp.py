"""Source-checkout runner that works from any current directory."""
from pathlib import Path
import sys
from portal_nlp.cli import main

root = Path(__file__).resolve().parent
args = sys.argv[1:]
command = args[0] if args else ""
if command in {"validate", "predict", "evaluate", "compare"} and "--data-dir" not in args:
    args += ["--data-dir", str(root / "seed")]
if command in {"evaluate", "compare"}:
    if "--eval-file" not in args:
        args += ["--eval-file", str(root / "seed" / "eval_questions.csv")]
    if "--output" not in args:
        engine = next((args[i + 1] for i, value in enumerate(args[:-1]) if value == "--engine"), "keyword")
        engine = next((value.split("=", 1)[1] for value in args if value.startswith("--engine=")), engine)
        args += ["--output", str(root / "reports" / ("comparison" if command == "compare" else engine))]
raise SystemExit(main(args))
