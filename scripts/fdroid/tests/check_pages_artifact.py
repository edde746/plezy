import json
import subprocess
import tempfile
import unittest
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import urljoin

from scripts.fdroid.site_config import PROJECT_DIR, REPOSITORY_URL, SITE_URL


class PageAssets(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.links = []
        self.images = []

    def handle_starttag(self, tag, attrs):
        attributes = dict(attrs)
        if tag == "a" and attributes.get("href"):
            self.links.append(attributes["href"])
        if tag == "img" and attributes.get("src"):
            self.images.append(attributes["src"])


class PagesArtifactTest(unittest.TestCase):
    def test_published_install_page_links_to_its_repository_and_has_a_qr_asset(self) -> None:
        fingerprint = "a" * 64
        qr = b'<svg xmlns="http://www.w3.org/2000/svg" width="1" height="1"/>'
        with tempfile.TemporaryDirectory(prefix="plezy-pages-fixture-") as directory:
            fixture = Path(directory)
            (fixture / "status.json").write_text(
                json.dumps({"repository": {"fingerprint": fingerprint}}), encoding="utf-8",
            )
            (fixture / "repository.svg").write_bytes(qr)
            result = subprocess.run(
                ["bash", "scripts/fdroid/build_pages.sh", str(fixture)],
                cwd=PROJECT_DIR, capture_output=True, text=True,
            )
            self.assertEqual(0, result.returncode, result.stderr)

        artifact = PROJECT_DIR / "website/build"
        install_page = f"{SITE_URL}/fdroid/"
        page = PageAssets()
        page.feed((artifact / "fdroid/index.html").read_text(encoding="utf-8"))
        self.assertIn(f"https://fdroid.link/#{REPOSITORY_URL}?fingerprint={fingerprint.upper()}", page.links)
        self.assertIn(f"{install_page}repository.svg", [urljoin(install_page, image) for image in page.images])
        self.assertEqual(qr, (artifact / "fdroid/repository.svg").read_bytes())


if __name__ == "__main__":
    unittest.main()
