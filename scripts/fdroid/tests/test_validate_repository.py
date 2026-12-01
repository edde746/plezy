from __future__ import annotations

import hashlib
import json
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

from scripts.fdroid.site_config import REPOSITORY_URL
from scripts.fdroid.validate_repository import SIGNED_INDEXES

REPOSITORY_ROOT = Path(__file__).resolve().parents[3]
FIXTURE_PASSWORD = "test-signing-only"
APK_SIGNER = "9" * 64
VERSION_CODES = {
    "arm64-v8a": 2121,
    "armeabi-v7a": 1121,
    "x86_64": 4121,
}


def _prepare_repository(directory: Path) -> tuple[Path, Path]:
    fdroid_root = directory / "fdroid"
    repo_dir = fdroid_root / "repo"
    repo_dir.mkdir(parents=True)
    apks = []
    index_v1_packages = []
    index_v2_versions = {}
    for abi, version_code in VERSION_CODES.items():
        filename = f"io.github.openmediaclient.plezy_{version_code}.apk"
        apk_path = repo_dir / filename
        apk_path.write_bytes(f"verified-{abi}".encode())
        digest = hashlib.sha256(apk_path.read_bytes()).hexdigest()
        apk = {
            "abi": abi,
            "package_id": "io.github.openmediaclient.plezy",
            "version_name": "2.9.1",
            "version_code": version_code,
            "min_sdk": 25,
            "target_sdk": 36,
            "sha256": digest,
            "signer_sha256": APK_SIGNER,
            "repo_filename": filename,
        }
        apks.append(apk)
        index_v1_packages.append(
            {
                "apkName": filename,
                "versionName": "2.9.1",
                "versionCode": version_code,
                "hash": digest,
                "hashType": "sha256",
                "nativecode": [abi],
            }
        )
        index_v2_versions[digest] = {
            "file": {
                "name": f"/{filename}",
                "sha256": digest,
                "size": apk_path.stat().st_size,
            },
            "manifest": {
                "versionCode": version_code,
                "versionName": "2.9.1",
                "nativecode": [abi],
                "usesSdk": {
                    "minSdkVersion": 25,
                    "targetSdkVersion": 36,
                },
                "signer": {"sha256": [APK_SIGNER]},
            },
        }

    manifest = {
        "schema_version": 1,
        "release": {
            "id": 12345,
            "tag": "2.9.1",
            "name": "Plezy 2.9.1",
            "url": "https://github.com/OpenMediaClient/plezy/releases/tag/2.9.1",
            "published_at": "2026-07-13T12:00:00Z",
        },
        "upstream_assets": [],
        "apks": apks,
    }
    manifest_path = directory / "verified.json"
    manifest_path.write_text(json.dumps(manifest), encoding="utf-8")

    index_v1 = {
        "repo": {
            "name": "Plezy",
            "address": REPOSITORY_URL,
        },
        "apps": [
            {
                "packageName": "io.github.openmediaclient.plezy",
                "allowedAPKSigningKeys": [APK_SIGNER],
                "categories": ["Multimedia"],
                "license": "GPL-3.0-only",
                "sourceCode": "https://github.com/OpenMediaClient/plezy",
            }
        ],
        "packages": {"io.github.openmediaclient.plezy": index_v1_packages},
    }
    with zipfile.ZipFile(repo_dir / "index-v1.jar", "w") as archive:
        archive.writestr("index-v1.json", json.dumps(index_v1))

    index_v2 = {
        "repo": {
            "name": "Plezy",
            "address": REPOSITORY_URL,
            "categories": {"Multimedia": {"name": {"en-US": "Multimedia"}}},
        },
        "packages": {
            "io.github.openmediaclient.plezy": {
                "metadata": {
                    "preferredSigner": APK_SIGNER,
                    "categories": ["Multimedia"],
                    "license": "GPL-3.0-only",
                    "sourceCode": "https://github.com/OpenMediaClient/plezy",
                },
                "versions": index_v2_versions,
            }
        },
    }
    index_v2_bytes = (
        json.dumps(index_v2, indent=2, sort_keys=True) + "\n"
    ).encode()
    (repo_dir / "index-v2.json").write_bytes(index_v2_bytes)
    entry = {
        "version": 20002,
        "index": {
            "name": "/index-v2.json",
            "sha256": hashlib.sha256(index_v2_bytes).hexdigest(),
            "size": len(index_v2_bytes),
            "numPackages": 1,
        },
        "diffs": {},
    }
    with zipfile.ZipFile(repo_dir / "entry.jar", "w") as archive:
        archive.writestr("entry.json", json.dumps(entry))
    with zipfile.ZipFile(repo_dir / "index.jar", "w") as archive:
        archive.writestr("index.xml", "<fdroid />")
    return fdroid_root, manifest_path


class ValidateRepositoryCommandTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        workspace = tempfile.TemporaryDirectory()
        cls.addClassCleanup(workspace.cleanup)
        cls.keystore = Path(workspace.name) / "fixture.p12"
        key_options = ["-keystore", str(cls.keystore), "-storepass", FIXTURE_PASSWORD, "-alias", "fixture"]
        subprocess.run(
            ["keytool", "-genkeypair", "-keyalg", "RSA", "-keysize", "2048",
             "-validity", "30", "-dname", "CN=Plezy Disposable Test", *key_options],
            capture_output=True,
            check=True,
        )
        certificate = subprocess.check_output(["keytool", "-exportcert", *key_options])
        cls.fingerprint = hashlib.sha256(certificate).hexdigest()

    def _sign_indexes(self, fdroid_root: Path) -> None:
        for filename in SIGNED_INDEXES:
            algorithm = [] if filename == "entry.jar" else ["-digestalg", "SHA1", "-sigalg", "SHA1withRSA"]
            subprocess.run(
                ["jarsigner", "-keystore", str(self.keystore), "-storepass", FIXTURE_PASSWORD,
                 *algorithm, str(fdroid_root / "repo" / filename), "fixture"],
                capture_output=True,
                check=True,
            )

    def _run_validator(
        self, fdroid_root: Path, manifest_path: Path, fingerprint: str | None = None
    ) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            [
                sys.executable,
                "-m",
                "scripts.fdroid.validate_repository",
                "--fdroid-root",
                str(fdroid_root),
                "--manifest",
                str(manifest_path),
                "--repo-fingerprint",
                fingerprint or self.fingerprint,
                "--jarsigner",
                "jarsigner",
                "--keytool",
                "keytool",
            ],
            cwd=REPOSITORY_ROOT,
            capture_output=True,
            text=True,
            check=False,
        )

    def test_accepts_signed_indexes_for_apks_without_tracking(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            fdroid_root, manifest_path = _prepare_repository(Path(directory))
            self._sign_indexes(fdroid_root)

            result = self._run_validator(fdroid_root, manifest_path)

            self.assertEqual(0, result.returncode, result.stderr)
            self.assertIn("generated repository is valid", result.stdout)

    def test_rejects_index_v2_that_does_not_match_the_signed_entry(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            fdroid_root, manifest_path = _prepare_repository(Path(directory))
            self._sign_indexes(fdroid_root)
            (fdroid_root / "repo" / "index-v2.json").write_text(
                '{"tampered": true}\n',
                encoding="utf-8",
            )

            result = self._run_validator(fdroid_root, manifest_path)

            self.assertNotEqual(0, result.returncode)
            self.assertIn("signed entry index field sha256", result.stderr)

    def test_rejects_unsigned_index(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            fdroid_root, manifest_path = _prepare_repository(Path(directory))

            result = self._run_validator(fdroid_root, manifest_path)

            self.assertNotEqual(0, result.returncode)
            self.assertIn("entry.jar signature did not verify", result.stderr)

    def test_rejects_an_unsigned_member_in_a_signed_index(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            fdroid_root, manifest_path = _prepare_repository(Path(directory))
            self._sign_indexes(fdroid_root)
            with zipfile.ZipFile(fdroid_root / "repo" / "entry.jar", "a") as archive:
                archive.writestr("extra.txt", "unsigned fixture data")

            result = self._run_validator(fdroid_root, manifest_path)

            self.assertNotEqual(0, result.returncode)
            self.assertIn("entry.jar must contain exactly the entry.json payload", result.stderr)

    def test_rejects_an_index_signed_by_a_different_key(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            fdroid_root, manifest_path = _prepare_repository(Path(directory))
            self._sign_indexes(fdroid_root)

            result = self._run_validator(fdroid_root, manifest_path, "0" * 64)

            self.assertNotEqual(0, result.returncode)
            self.assertIn("do not match", result.stderr)


if __name__ == "__main__":
    unittest.main()
