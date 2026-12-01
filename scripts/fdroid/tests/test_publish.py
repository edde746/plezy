import subprocess
import tempfile
import unittest
from pathlib import Path

PROJECT_DIR = Path(__file__).resolve().parents[3]


class PublishCommandTest(unittest.TestCase):
    def test_preserves_an_already_published_destination(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            workspace = Path(directory)
            release = workspace / 'release.json'
            release.write_text('{}', encoding='utf-8')
            output = workspace / 'fdroid'
            repo = output / 'repo'
            repo.mkdir(parents=True)
            index = repo / 'entry.jar'
            index.write_bytes(b'existing index')
            status = output / 'status.json'
            status.write_text('existing release', encoding='utf-8')

            result = subprocess.run(
                ['bash', 'scripts/fdroid/publish.sh', str(release), str(output)],
                cwd=PROJECT_DIR,
                capture_output=True,
                text=True,
            )

            self.assertNotEqual(0, result.returncode)
            self.assertIn('Output directory already exists', result.stderr)
            self.assertEqual(b'existing index', index.read_bytes())
            self.assertEqual('existing release', status.read_text(encoding='utf-8'))
