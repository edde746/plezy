from __future__ import annotations

import hashlib
import io
import json
import subprocess
import sys
import tarfile
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from scripts.fdroid import fetch_release
from scripts.fdroid.site_config import PUBLISHED_STATE_URL

REPOSITORY_ROOT = Path(__file__).resolve().parents[3]
ARCHIVES = {
    "arm64-v8a": "plezy-android-arm64-v8a.tar.gz",
    "armeabi-v7a": "plezy-android-armeabi-v7a.tar.gz",
    "x86_64": "plezy-android-x86_64.tar.gz",
}


class FetchReleaseCommandTest(unittest.TestCase):
    def test_download_accepts_only_official_release_asset_urls(self) -> None:
        release_path = "/plezy/releases/download/2.9.1/plezy-android-arm64-v8a.tar.gz"
        with tempfile.TemporaryDirectory() as temporary_directory:
            archive = Path(temporary_directory) / "asset.tar.gz"
            with patch.object(fetch_release, "urlopen", return_value=io.BytesIO(b"archive")):
                size = fetch_release._download(
                    f"https://github.com/OpenMediaClient{release_path}", archive, False
                )
                with self.assertRaisesRegex(fetch_release.ReleaseError, "unexpected release asset URL"):
                    fetch_release._download(
                        f"https://github.com/other-owner{release_path}", archive, False
                    )

            self.assertEqual(7, size)
            self.assertEqual(b"archive", archive.read_bytes())

    def test_waits_for_first_stable_release(self) -> None:
        args = fetch_release.parse_args(["--output-dir", "unused"])
        with patch.object(fetch_release, "_read_json_url", return_value=None) as read:
            result = fetch_release.fetch_release(args)

        self.assertFalse(result["publish"])
        self.assertEqual("no-stable-release", result["reason"])
        self.assertEqual(
            [
                "https://api.github.com/repos/OpenMediaClient/plezy/releases/latest",
                PUBLISHED_STATE_URL,
            ],
            [call.args[0] for call in read.call_args_list],
        )

    def test_downloads_digest_pinned_apks_from_a_stable_release(self) -> None:
        with tempfile.TemporaryDirectory() as temporary_directory:
            temporary_path = Path(temporary_directory)
            assets = []
            expected_apks: dict[str, bytes] = {}

            for asset_id, (abi, archive_name) in enumerate(ARCHIVES.items(), start=10):
                apk_bytes = f"fixture-apk-for-{abi}".encode()
                expected_apks[abi] = apk_bytes
                archive_path = temporary_path / archive_name
                with tarfile.open(archive_path, "w:gz") as archive:
                    member = tarfile.TarInfo("plezy.apk")
                    member.size = len(apk_bytes)
                    archive.addfile(member, io.BytesIO(apk_bytes))

                archive_bytes = archive_path.read_bytes()
                assets.append(
                    {
                        "id": asset_id,
                        "name": archive_name,
                        "size": len(archive_bytes),
                        "digest": f"sha256:{hashlib.sha256(archive_bytes).hexdigest()}",
                        "browser_download_url": archive_path.as_uri(),
                    }
                )

            release_metadata = {
                "id": 12345,
                "tag_name": "2.9.1",
                "name": "Plezy 2.9.1",
                "draft": False,
                "prerelease": False,
                "published_at": "2026-07-13T12:00:00Z",
                "html_url": "https://github.com/OpenMediaClient/plezy/releases/tag/2.9.1",
                "assets": assets,
            }
            metadata_path = temporary_path / "release.json"
            metadata_path.write_text(json.dumps(release_metadata), encoding="utf-8")
            fingerprint = "8" * 64
            state_path = temporary_path / "status.json"
            state_path.write_text(json.dumps({
                "repository": {"fingerprint": fingerprint},
                "upstream": {"release_id": 12344, "tag": "2.9.0"},
                "apks": [],
            }), encoding="utf-8")
            output_path = temporary_path / "output"

            result = subprocess.run(
                [
                    sys.executable,
                    "-m",
                    "scripts.fdroid.fetch_release",
                    "--release-metadata",
                    str(metadata_path),
                    "--published-state",
                    str(state_path),
                    "--output-dir",
                    str(output_path),
                    "--allow-local-assets",
                ],
                cwd=REPOSITORY_ROOT,
                capture_output=True,
                text=True,
                check=False,
            )

            self.assertEqual(0, result.returncode, result.stderr)
            manifest = json.loads((output_path / "release.json").read_text(encoding="utf-8"))
            self.assertTrue(manifest["publish"])
            self.assertEqual(12345, manifest["release"]["id"])
            self.assertEqual("2.9.1", manifest["release"]["tag"])
            self.assertEqual(fingerprint, manifest["previous_publication"]["repository_fingerprint"])
            self.assertEqual(set(ARCHIVES), {asset["abi"] for asset in manifest["assets"]})

            for asset in manifest["assets"]:
                apk_path = output_path / asset["apk_path"]
                self.assertEqual(expected_apks[asset["abi"]], apk_path.read_bytes())
                self.assertEqual(
                    hashlib.sha256(expected_apks[asset["abi"]]).hexdigest(),
                    asset["apk_sha256"],
                )

    def test_rejects_changed_assets_before_downloading_a_published_tag(self) -> None:
        with tempfile.TemporaryDirectory() as temporary_directory:
            temporary_path = Path(temporary_directory)
            assets = [
                {
                    "id": asset_id,
                    "name": archive_name,
                    "size": 100 + asset_id,
                    "digest": f"sha256:{str(asset_id) * 64}"[:71],
                    "browser_download_url": "https://github.com/should-not-be-downloaded",
                }
                for asset_id, archive_name in enumerate(ARCHIVES.values(), start=1)
            ]
            release_metadata = {
                "id": 12345,
                "tag_name": "2.9.1",
                "name": "Plezy 2.9.1",
                "draft": False,
                "prerelease": False,
                "published_at": "2026-07-13T12:00:00Z",
                "html_url": "https://github.com/OpenMediaClient/plezy/releases/tag/2.9.1",
                "assets": assets,
            }
            published_state = {
                "schema_version": 1,
                "repository": {"fingerprint": "8" * 64},
                "upstream": {
                    "release_id": 12345,
                    "tag": "2.9.1",
                    "assets": [
                        {
                            "id": asset["id"],
                            "name": asset["name"],
                            "size": asset["size"] + 1,
                            "sha256": str(asset["digest"]).removeprefix("sha256:"),
                        }
                        for asset in assets
                    ],
                },
                "apks": [
                    {
                        "abi": abi,
                        "version_code": 1000 + index,
                        "sha256": str(index) * 64,
                    }
                    for index, abi in enumerate(ARCHIVES, start=1)
                ],
            }
            metadata_path = temporary_path / "release.json"
            state_path = temporary_path / "status.json"
            metadata_path.write_text(json.dumps(release_metadata), encoding="utf-8")
            state_path.write_text(json.dumps(published_state), encoding="utf-8")
            output_path = temporary_path / "output"

            result = subprocess.run(
                [
                    sys.executable,
                    "-m",
                    "scripts.fdroid.fetch_release",
                    "--release-metadata",
                    str(metadata_path),
                    "--published-state",
                    str(state_path),
                    "--output-dir",
                    str(output_path),
                ],
                cwd=REPOSITORY_ROOT,
                capture_output=True,
                text=True,
                check=False,
            )

            self.assertNotEqual(0, result.returncode)
            self.assertIn("assets changed beneath the already-published release tag", result.stderr)
            self.assertFalse((output_path / "apks").exists())


if __name__ == "__main__":
    unittest.main()
