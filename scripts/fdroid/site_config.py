"""Derive the F-Droid publication URLs from the Pages website configuration."""

import json
import sys
from pathlib import Path

PROJECT_DIR = Path(__file__).resolve().parents[2]
SITE_URL = json.loads((PROJECT_DIR / "website/site.json").read_text(encoding="utf-8"))["url"].rstrip("/")
REPOSITORY_URL = f"{SITE_URL}/fdroid/repo"
PUBLISHED_STATE_URL = f"{SITE_URL}/fdroid/status.json"


if __name__ == "__main__":
    workspace = Path(sys.argv[1])
    with (workspace / "config.yml").open("a", encoding="utf-8") as config:
        config.write(f"\nrepo_url: {json.dumps(REPOSITORY_URL)}\n")
    with Path(sys.argv[2]).open("a", encoding="utf-8") as metadata:
        metadata.write(f"\nWebSite: {json.dumps(SITE_URL + '/')}\n")
