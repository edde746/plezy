import unittest
from pathlib import Path

import yaml


class ReleaseWorkflowTest(unittest.TestCase):
    def test_published_stable_drafts_can_dispatch_pages(self) -> None:
        root = Path(__file__).resolve().parents[3]
        dispatcher = yaml.load(
            (root / '.github/workflows/pages-on-release.yml').read_text(encoding='utf-8'),
            Loader=yaml.BaseLoader,
        )

        self.assertEqual(['published'], dispatcher['on']['release']['types'])
        self.assertIn('!github.event.release.prerelease', dispatcher['jobs']['publish']['if'])
