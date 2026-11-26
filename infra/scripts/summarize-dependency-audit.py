"""Print the package count and known advisory IDs from an OSV JSON result."""
import json
from pathlib import Path
import sys


def summarize(report):
    results = report.get("results") if isinstance(report, dict) else None
    if not isinstance(results, list):
        raise ValueError("Audit result is missing or incomplete")
    scanned, findings = set(), set()
    for result in results:
        packages = result.get("packages")
        if not isinstance(packages, list):
            raise ValueError("Audit package results are missing")
        for item in packages:
            package = item["package"]
            coordinate = (package["ecosystem"], package["name"], package["version"])
            scanned.add(coordinate)
            for advisory in item.get("vulnerabilities", []):
                findings.add((*coordinate, advisory["id"]))
    if not scanned:
        raise ValueError("No packages were audited")
    print(f"Audited packages: {len(scanned)}; package/advisory findings: {len(findings)}")
    for ecosystem, name, version, advisory in sorted(findings):
        print(f"{ecosystem} {name}=={version}: https://osv.dev/vulnerability/{advisory}")
    return 1 if findings else 0


def main():
    try:
        return summarize(json.loads(Path(sys.argv[1]).read_text(encoding="utf-8")))
    except (OSError, ValueError, KeyError, TypeError, IndexError):
        print("Audit result unavailable or invalid; check the failed resolver/scanner step.", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
