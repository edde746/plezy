"""Write the F-Droid add-repository QR code and state for the next deployment."""

import json
import sys
from pathlib import Path

import segno

from .site_config import REPOSITORY_URL


def write_site_files(manifest_path: Path, destination: Path, fingerprint: str) -> None:
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    release = manifest["release"]
    state = {
        "schema_version": 1,
        "repository": {"url": REPOSITORY_URL, "fingerprint": fingerprint},
        "upstream": {
            "release_id": release["id"],
            "tag": release["tag"],
            "assets": manifest["upstream_assets"],
        },
        "apks": manifest["apks"],
    }
    (destination / "status.json").write_text(json.dumps(state, indent=2) + "\n", encoding="utf-8")
    add_url = f"{REPOSITORY_URL}?fingerprint={fingerprint.upper()}"
    segno.make_qr(add_url, error="h").save(destination / "repository.svg", scale=6, border=4, light="white")


if __name__ == "__main__":
    write_site_files(Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3])
