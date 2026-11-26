"""Install a checksum-pinned official OSV-Scanner binary into a task-local path."""
import argparse
import hashlib
import os
from pathlib import Path
import platform
import tempfile
from urllib.request import Request, urlopen

VERSION = "2.7.1"
# Official v2.7.1 release asset SHA-256 digests; reviewed 2026-11-25.
# https://github.com/google/osv-scanner/releases/tag/v2.7.1 (Apache-2.0)
DIGESTS = {
    "linux_amd64": "fb7dab19a8bd9bbe5c3189f09d4b7ee1820c9553a23bac202648a56efd2f6ee8",
    "linux_arm64": "983d22fbad9724514e3fcc6acc83b5fa64c5ffa6b0d9f510028f22c1b223ff81",
    "darwin_amd64": "b8420d5485ba792626315f1bf9a5a2046e971d38eea75bf9090c38852dbc3b1b",
    "darwin_arm64": "b22c02877a811c8f78956e8643efa554932b7378f590d13f8e97d4e9448a29f3",
    "windows_amd64": "7121dcf420aefbbf89a7f0050c4d3094e079ff93afd334dfc96f16b02ec85800",
    "windows_arm64": "5f3998b55c9268f8468502bbcb60645038fd5b145ee5e685e6ae2a32e923afc7",
}


def asset_name(system, machine):
    architecture = {"x86_64": "amd64", "amd64": "amd64", "aarch64": "arm64", "arm64": "arm64"}.get(machine.lower())
    key = system.lower() + "_" + str(architecture)
    if key not in DIGESTS:
        raise ValueError("Unsupported scanner platform")
    return key, "osv-scanner_" + key + (".exe" if system.lower() == "windows" else "")


def install(output, system=None, machine=None, opener=urlopen):
    key, asset = asset_name(system or platform.system(), machine or platform.machine())
    expected = DIGESTS[key]
    output.parent.mkdir(parents=True, exist_ok=True)
    if output.is_file() and hashlib.sha256(output.read_bytes()).hexdigest() == expected:
        output.chmod(0o700)
        return
    request = Request(f"https://github.com/google/osv-scanner/releases/download/v{VERSION}/{asset}",
                      headers={"User-Agent": "AX-Portal-dependency-audit"})
    temporary = None
    try:
        with opener(request, timeout=90) as response, tempfile.NamedTemporaryFile(dir=output.parent, delete=False) as target:
            temporary = Path(target.name)
            digest = hashlib.sha256()
            while block := response.read(1024 * 1024):
                target.write(block)
                digest.update(block)
            target.flush()
            os.fsync(target.fileno())
        if digest.hexdigest() != expected:
            raise ValueError("OSV-Scanner checksum mismatch; binary was not installed")
        temporary.chmod(0o700)
        os.replace(temporary, output)
    finally:
        if temporary is not None:
            temporary.unlink(missing_ok=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    install(args.output.absolute())
    print(f"Verified OSV-Scanner {VERSION}: {args.output}")


if __name__ == "__main__":
    main()
