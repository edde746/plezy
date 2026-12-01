import json
import sys
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest import mock

SCRIPT_DIR = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPT_DIR))

import deploy
from deploy import (
    DeployError,
    State,
    bump_pubspec_text,
    resolve_phases,
)


class BumpPubspecTextTest(unittest.TestCase):
    PUBSPEC = """\
name: plezy
description: A media client.
version: 2.12.1+230
environment:
  sdk: ">=3.12.0 <4.0.0"
dependencies:
  some_package:
    version: 9.9.9+999
"""

    def test_replaces_only_the_top_level_version(self) -> None:
        result = bump_pubspec_text(self.PUBSPEC, "2.13.0", 231)
        self.assertIn("version: 2.13.0+231\n", result)
        self.assertIn("    version: 9.9.9+999\n", result)
        self.assertNotIn("2.12.1+230", result)
        self.assertEqual(result.count("\n"), self.PUBSPEC.count("\n"))

    def test_rejects_pubspec_without_version(self) -> None:
        with self.assertRaises(ValueError):
            bump_pubspec_text("name: plezy\n", "2.13.0", 231)



class ResolvePhasesTest(unittest.TestCase):
    def test_default_selects_all_phases_in_order(self) -> None:
        self.assertEqual(resolve_phases(None, None), deploy.PHASES)

    def test_only_keeps_preflight_and_canonical_order(self) -> None:
        self.assertEqual(
            resolve_phases(["publish", "farm_start"], None),
            ["preflight", "farm_start", "publish"],
        )

    def test_skip_removes_phases(self) -> None:
        selected = resolve_phases(None, ["changelog", "bump"])
        self.assertNotIn("changelog", selected)
        self.assertNotIn("bump", selected)
        self.assertIn("farm_start", selected)

    def test_preflight_can_be_skipped_explicitly(self) -> None:
        self.assertEqual(resolve_phases(["release"], ["preflight"]), ["release"])

    def test_unknown_phase_raises(self) -> None:
        with self.assertRaises(DeployError):
            resolve_phases(["appstore"], None)
        with self.assertRaises(DeployError):
            resolve_phases(None, ["nope"])




class BuildFarmTest(unittest.TestCase):
    @staticmethod
    def _context(state: State) -> deploy.Context:
        return deploy.Context(
            args=SimpleNamespace(dry_run=False, yes=True),
            state=state,
            phases=["farm_start", "farm_wait"],
        )

    def test_start_passes_release_tag_and_records_only_the_new_run(self) -> None:
        state = State(version="2.15.0", build_number=131)
        state.data["release_sha"] = "abc123"
        responses = [
            SimpleNamespace(returncode=0, stdout=json.dumps([{"databaseId": 10}])),
            SimpleNamespace(returncode=0, stdout=""),
            SimpleNamespace(
                returncode=0,
                stdout=json.dumps(
                    [
                        {
                            "databaseId": 12,
                            "displayTitle": "Build abc123",
                            "headSha": "abc123",
                            "status": "completed",
                            "createdAt": "2026-08-18T00:00:01Z",
                        },
                        {
                            "databaseId": 11,
                            "displayTitle": "Release 2.15.0",
                            "headSha": "abc123",
                            "status": "completed",
                            "createdAt": "2026-08-18T00:00:00Z",
                        },
                        {
                            "databaseId": 10,
                            "headSha": "abc123",
                            "status": "completed",
                            "createdAt": "2026-08-17T00:00:00Z",
                        },
                    ]
                ),
            ),
        ]
        with (
            mock.patch.object(deploy, "run", side_effect=responses) as run_command,
            mock.patch.object(deploy.time, "sleep"),
            mock.patch.object(state, "save"),
        ):
            deploy.phase_farm_start(self._context(state))

        dispatch = run_command.call_args_list[1].args[0]
        self.assertIn("release_tag=2.15.0", dispatch)
        self.assertEqual(state.data["farm_run_id"], 11)

    def test_start_resumes_discovery_without_dispatching_twice(self) -> None:
        state = State(version="2.15.0", build_number=131)
        state.data.update(
            {
                "release_sha": "abc123",
                "farm_dispatch": {
                    "headSha": "abc123",
                    "previousRunIds": [10],
                },
            }
        )
        response = SimpleNamespace(
            returncode=0,
            stdout=json.dumps(
                [
                    {
                        "databaseId": 11,
                        "displayTitle": "Release 2.15.0",
                        "headSha": "abc123",
                        "status": "queued",
                        "createdAt": "2026-08-18T00:00:00Z",
                    }
                ]
            ),
        )
        with (
            mock.patch.object(deploy, "run", return_value=response) as run_command,
            mock.patch.object(deploy.time, "sleep"),
            mock.patch.object(state, "save"),
        ):
            deploy.phase_farm_start(self._context(state))

        run_command.assert_called_once()
        self.assertEqual(run_command.call_args.args[0][:4], ["gh", "run", "list", "--workflow"])
        self.assertEqual(state.data["farm_run_id"], 11)
        self.assertNotIn("farm_dispatch", state.data)

    def test_wait_only_checks_build_completion(self) -> None:
        state = State(version="2.15.0", build_number=131)
        state.data["farm_run_id"] = 11
        response = SimpleNamespace(
            returncode=0,
            stdout=json.dumps({"status": "completed", "conclusion": "success"}),
        )
        with mock.patch.object(deploy, "run", return_value=response) as run_command:
            deploy.phase_farm_wait(self._context(state))

        run_command.assert_called_once_with(
            ["gh", "run", "view", "11", "--json", "status,conclusion"],
            capture=True,
            echo=False,
        )


class GitHubReleaseTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self._notes_dir = Path(self._tmp.name) / "notes"
        self._notes_dir.mkdir()
        (self._notes_dir / "github.md").write_text("Release notes\n", encoding="utf-8")
        self._notes_patch = mock.patch.object(deploy, "NOTES_DIR", self._notes_dir)
        self._notes_patch.start()

    def tearDown(self) -> None:
        self._notes_patch.stop()
        self._tmp.cleanup()

    @staticmethod
    def _context() -> deploy.Context:
        state = State(version="2.15.0", build_number=131)
        state.data["release_sha"] = "abc123"
        return deploy.Context(
            args=SimpleNamespace(dry_run=False, yes=True),
            state=state,
            phases=["release"],
        )

    @staticmethod
    def _release_info(assets: set[str]) -> SimpleNamespace:
        return SimpleNamespace(
            returncode=0,
            stdout=json.dumps(
                {
                    "isDraft": True,
                    "targetCommitish": "abc123",
                    "assets": [{"name": name} for name in sorted(assets)],
                }
            ),
        )

    def test_verifies_workflow_assets_then_attaches_notes(self) -> None:
        responses = [
            self._release_info(set(deploy.RELEASE_ASSET_NAMES)),
            SimpleNamespace(returncode=0, stdout=""),
        ]
        with mock.patch.object(deploy, "run", side_effect=responses) as run_command:
            deploy.phase_release(self._context())

        edit = run_command.call_args_list[1].args[0]
        self.assertEqual(edit[:4], ["gh", "release", "edit", "2.15.0"])
        self.assertIn(str(self._notes_dir / "github.md"), edit)

    def test_rejects_incomplete_draft_before_editing(self) -> None:
        for missing in ("plezy-macos.dmg", "appcast.xml", "plezy-windows-installer.exe"):
            with self.subTest(missing=missing):
                assets = set(deploy.RELEASE_ASSET_NAMES) - {missing}
                with mock.patch.object(
                    deploy,
                    "run",
                    return_value=self._release_info(assets),
                ) as run_command:
                    with self.assertRaisesRegex(DeployError, missing):
                        deploy.phase_release(self._context())

                run_command.assert_called_once()


class StateTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self._original = deploy.STATE_PATH
        deploy.STATE_PATH = Path(self._tmp.name) / "state.json"

    def tearDown(self) -> None:
        deploy.STATE_PATH = self._original
        self._tmp.cleanup()

    def test_round_trip(self) -> None:
        state = State(version="2.13.0", build_number=231)
        state.data["farm_run_id"] = 42
        state.mark_done("changelog")
        loaded = State.load()
        self.assertIsNotNone(loaded)
        self.assertEqual(loaded.version, "2.13.0")
        self.assertEqual(loaded.build_number, 231)
        self.assertEqual(loaded.done, ["changelog"])
        self.assertEqual(loaded.data, {"farm_run_id": 42})

    def test_mark_done_is_idempotent(self) -> None:
        state = State(version="2.13.0", build_number=231)
        state.mark_done("publish")
        state.mark_done("publish")
        self.assertEqual(State.load().done, ["publish"])

    def test_load_returns_none_without_file(self) -> None:
        self.assertIsNone(State.load())


class InitializeStateTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self._original_root = deploy.ROOT
        self._original_deploy_dir = deploy.DEPLOY_DIR
        self._original_state_path = deploy.STATE_PATH
        deploy.ROOT = Path(self._tmp.name)
        deploy.DEPLOY_DIR = deploy.ROOT / "build" / "deploy"
        deploy.STATE_PATH = deploy.DEPLOY_DIR / "state.json"
        (deploy.ROOT / "pubspec.yaml").write_text("version: 2.14.0+130\n", encoding="utf-8")

    def tearDown(self) -> None:
        deploy.ROOT = self._original_root
        deploy.DEPLOY_DIR = self._original_deploy_dir
        deploy.STATE_PATH = self._original_state_path
        self._tmp.cleanup()

    @staticmethod
    def _args(*, dry_run: bool) -> SimpleNamespace:
        return SimpleNamespace(
            version="2.15.0",
            build_number=None,
            fresh=True,
            dry_run=dry_run,
        )

    def _write_previous_release(self) -> Path:
        State(version="2.14.0", build_number=130, done=["publish"]).save()
        note = deploy.DEPLOY_DIR / "notes" / "github.md"
        note.parent.mkdir(parents=True)
        note.write_text("old release notes\n", encoding="utf-8")
        return note

    def test_fresh_release_removes_state_and_generated_outputs(self) -> None:
        old_note = self._write_previous_release()

        state = deploy.initialize_state(self._args(dry_run=False))

        self.assertEqual((state.version, state.build_number), ("2.15.0", 131))
        self.assertFalse(old_note.exists())
        self.assertEqual(State.load(), state)

    def test_dry_run_fresh_release_preserves_existing_outputs(self) -> None:
        old_note = self._write_previous_release()

        state = deploy.initialize_state(self._args(dry_run=True))

        self.assertEqual((state.version, state.build_number), ("2.15.0", 131))
        self.assertEqual(old_note.read_text(encoding="utf-8"), "old release notes\n")
        self.assertEqual(State.load().version, "2.14.0")


class DeferredPhaseTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self._original_state_path = deploy.STATE_PATH
        deploy.STATE_PATH = Path(self._tmp.name) / "state.json"

    def tearDown(self) -> None:
        deploy.STATE_PATH = self._original_state_path
        self._tmp.cleanup()

    @staticmethod
    def _context(state: State, **args) -> deploy.Context:
        defaults = {
            "dry_run": False,
            "yes": False,
        }
        defaults.update(args)
        return deploy.Context(
            args=SimpleNamespace(**defaults),
            state=state,
            phases=["publish"],
        )

    def test_deferred_phase_remains_pending_in_release_state(self) -> None:
        state = State(version="2.15.0", build_number=131)
        args = SimpleNamespace(
            only=["publish"],
            skip=None,
            notes="cl.txt",
            dry_run=False,
        )

        def defer(_ctx) -> None:
            raise deploy.PhaseDeferred

        with (
            mock.patch.object(deploy, "initialize_state", return_value=state),
            mock.patch.object(deploy, "resolve_phases", return_value=["publish"]),
            mock.patch.dict(deploy.PHASE_FUNCTIONS, {"publish": defer}, clear=True),
            mock.patch.object(deploy, "print_summary"),
        ):
            self.assertEqual(deploy.cmd_release(args), 0)

        self.assertNotIn("publish", State.load().done)

    def test_publish_decline_defers_phase(self) -> None:
        ctx = self._context(State(version="2.15.0", build_number=131))

        with mock.patch.object(deploy.Context, "confirm", return_value=False):
            with self.assertRaises(deploy.PhaseDeferred):
                deploy.phase_publish(ctx)

    def test_publish_does_not_commit_or_push_package_metadata(self) -> None:
        ctx = self._context(State(version="2.15.0", build_number=131))

        with (
            mock.patch.object(deploy.Context, "confirm", return_value=True),
            mock.patch.object(deploy, "run") as run_command,
        ):
            deploy.phase_publish(ctx)

        run_command.assert_called_once_with(
            ["gh", "release", "edit", "2.15.0", "--draft=false"]
        )

class SplitPhaseListsTest(unittest.TestCase):
    def test_splits_commas_and_repeats(self) -> None:
        self.assertEqual(
            deploy._split_phase_lists(["changelog,farm_start", "farm_wait"]),
            ["changelog", "farm_start", "farm_wait"],
        )

    def test_none_passthrough(self) -> None:
        self.assertIsNone(deploy._split_phase_lists(None))
        self.assertIsNone(deploy._split_phase_lists([]))


if __name__ == "__main__":
    unittest.main()
