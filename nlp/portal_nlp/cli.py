"""CLI entry points. Keyword mode needs only Python's standard library."""
from __future__ import annotations
import argparse
import importlib.util
import json
from pathlib import Path
import platform
import sys
import time
from .classifier import Classifier, Policy
from .dataset import DatasetError, load_dataset
from .evaluation import evaluate, write_reports
from .rankers import EmbeddingRanker, HybridRanker, KeywordRanker


def build_ranker(args, texts: list[str]):
    if args.engine == "keyword":
        return KeywordRanker(texts)
    embedding = EmbeddingRanker(texts, args.model, args.cache_dir,
                revision=args.revision, allow_download=args.allow_download,
                device=args.device, prefix_scheme=args.prefix_scheme)
    return embedding if args.engine == "embedding" else HybridRanker(KeywordRanker(texts), embedding)


def parser() -> argparse.ArgumentParser:
    root = argparse.ArgumentParser(description="IT Lab local intent-classification baseline")
    sub = root.add_subparsers(dest="command", required=True)
    sub.add_parser("doctor", help="Inspect runtime and optional dependencies")
    sub.add_parser("validate", help="Validate the supplied seed data").add_argument("--data-dir", default="seed")
    for name in ("predict", "evaluate", "compare"):
        command = sub.add_parser(name)
        command.add_argument("--data-dir", default="seed")
        command.add_argument("--engine", choices=("keyword", "embedding", "hybrid"), default="keyword")
        command.add_argument("--model", default="intfloat/multilingual-e5-small")
        command.add_argument("--revision", default=None, help="Pin a model commit for final reproducibility")
        command.add_argument("--cache-dir", default=".cache/embeddings")
        command.add_argument("--allow-download", action="store_true", help="Explicitly permit a one-time model download")
        command.add_argument("--device", default="cpu")
        command.add_argument("--prefix-scheme", choices=("auto", "none", "e5"), default="auto")
        command.add_argument("--answer-threshold", type=float, default=0.60)
        command.add_argument("--no-answer-threshold", type=float, default=0.20)
        command.add_argument("--minimum-margin", type=float, default=0.04)
        command.add_argument("--enable-direct-match", action="store_true",
                             help="Use only after calibration; still does not generate an answer")
        if name == "predict":
            command.add_argument("--question", required=True)
            command.add_argument("--business", default=None)
        else:
            command.add_argument("--eval-file", default="seed/eval_questions.csv")
            command.add_argument("--output", default=None)
    return root


def main(argv=None) -> int:
    args = parser().parse_args(argv)
    try:
        if args.command == "doctor":
            print(json.dumps({"python": sys.version.split()[0], "machine": platform.machine(),
                "optional_packages": {name: importlib.util.find_spec(name) is not None
                for name in ("numpy", "torch", "sentence_transformers")}}, indent=2))
            return 0
        if args.command in {"evaluate", "compare"} and args.output is None:
            args.output = "reports/comparison" if args.command == "compare" else f"reports/{args.engine}"
        dataset = load_dataset(args.data_dir)
        if args.command == "validate":
            print(json.dumps({"intents": len(dataset.intents), "examples": len(dataset.examples),
                "qa": len(dataset.qa), "documents": len(dataset.documents),
                "warnings": dataset.warnings, "source_hashes": dataset.hashes}, ensure_ascii=False, indent=2))
            return 0
        policy = Policy(answer_threshold=args.answer_threshold,
                        no_answer_threshold=args.no_answer_threshold,
                        minimum_margin=args.minimum_margin,
                        enable_direct_match=args.enable_direct_match)
        texts = [item.text for item in dataset.examples]
        start = time.perf_counter()
        if args.command == "compare":
            # Deliberately fail if dependencies/model are unavailable; never relabel keyword results as embeddings.
            keyword = KeywordRanker(texts)
            args.engine = "embedding"
            embedding = build_ranker(args, texts)
            rankers = [keyword, embedding, HybridRanker(keyword, embedding)]
        else:
            rankers = [build_ranker(args, texts)]
        setup_seconds = time.perf_counter() - start
        if args.command == "predict":
            result = Classifier(dataset, rankers[0], policy).predict(args.question, business=args.business)
            print(json.dumps(result, ensure_ascii=False, indent=2))
            return 0
        comparison = []
        for ranker in rankers:
            classifier = Classifier(dataset, ranker, policy)
            # Warmup is explicit and excluded from per-question latency; model setup is reported separately.
            classifier.predict("업무 관련 정보를 확인하고 싶어요")
            summary, predictions, thresholds, confusions = evaluate(classifier, args.eval_file)
            summary["setup_seconds_all_engines"] = setup_seconds
            summary["model"] = ({"name": args.model, "revision": args.revision,
                "device": args.device, "allow_download": args.allow_download,
                "note": "Unpinned revision; pin a commit before final benchmarking" if not args.revision else "Pinned revision requested"}
                if ranker.name != "keyword" else None)
            output = Path(args.output) / ranker.name if args.command == "compare" else Path(args.output)
            write_reports(output, summary, predictions, thresholds, confusions)
            comparison.append({"engine": ranker.name, "top1": summary["normal"]["top1_accuracy"],
                "top3": summary["normal"]["top3_recall"],
                "unknown_recall": summary["unknown"]["no_answer_recall"],
                "privacy_recall": summary["privacy"]["warning_recall"],
                "p95_ms": summary["latency_ms_nonprivacy"]["p95"], "output": str(output)})
        if args.command == "compare":
            Path(args.output).mkdir(parents=True, exist_ok=True)
            (Path(args.output) / "comparison.json").write_text(json.dumps(comparison, ensure_ascii=False, indent=2), encoding="utf-8")
        print(json.dumps(comparison, ensure_ascii=False, indent=2))
        return 0
    except (DatasetError, OSError, RuntimeError, ValueError) as exc:
        # Do not echo question text or traceback that could expose personal input.
        print(f"ERROR: {type(exc).__name__}. Check dataset paths, policy, dependencies and local model cache.", file=sys.stderr)
        if args.command == "compare" or getattr(args, "engine", "keyword") != "keyword":
            print("Embedding mode needs optional packages and a cached model. Use --allow-download only during preparation.", file=sys.stderr)
        return 2
