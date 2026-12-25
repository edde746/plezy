#!/usr/bin/env python3

import contextlib
import io
from pathlib import Path
import tempfile
import unittest

from check_workflow_security import check_workflow, main


SAFE_SHA = "a" * 40
ROOT = Path(__file__).resolve().parents[2]
CI_PATH = Path(".github/workflows/ci.yml")


class WorkflowSecurityTests(unittest.TestCase):
    def check(self, text: str, path: Path | None = None) -> list[str]:
        return check_workflow(path or Path(".github/workflows/test.yml"), text)

    def test_accepts_read_only_pull_request_workflow_with_pinned_action(self) -> None:
        errors = self.check(
            f"""name: Test
on:
  pull_request: {{}}
jobs:
  test:
    permissions: {{contents: read}}
    steps:
      - name: Checkout
        uses: "actions/checkout@{SAFE_SHA}" # reviewed pin
        with:
          persist-credentials: "false"
"""
        )
        self.assertEqual(errors, [])

    def test_accepts_the_repositorys_workflows(self) -> None:
        for path in sorted((ROOT / ".github/workflows").glob("*.yml")):
            with self.subTest(workflow=path.name):
                relative = path.relative_to(ROOT)
                self.assertEqual(self.check(path.read_text(encoding="utf-8"), relative), [])

    def test_accepts_benign_ci_names_runners_and_commands(self) -> None:
        changed = (ROOT / CI_PATH).read_text(encoding="utf-8")
        for old, new in (
            ("name: CI\n", "name: Continuous integration\n"),
            ("  linux:\n", "  ubuntu:\n"),
            ("name: Website\n", "name: Site checks\n"),
            ("runs-on: ubuntu-latest", "runs-on: internal-linux"),
            ("scripts/ci_server_checks.sh", "scripts/server_checks.sh"),
        ):
            self.assertIn(old, changed)
            changed = changed.replace(old, new, 1)

        self.assertEqual(self.check(changed, CI_PATH), [])

    def test_accepts_a_different_immutable_action_pin(self) -> None:
        workflow = f"jobs:\n  test:\n    steps:\n      - uses: actions/setup-go@{'b' * 40}\n"
        self.assertEqual(self.check(workflow), [])

    def test_rejects_action_references_that_are_not_a_full_commit_sha(self) -> None:
        for reference in (
            "actions/checkout@v7",
            "owner/action@main",
            "owner/action@0123456",
            "owner/action@${{ inputs.ref }}",
            "docker://alpine:3",
            "not-a-reference",
            f"docker://alpine@{SAFE_SHA}",
            f"owner/action@main@{SAFE_SHA}",
            f"owner@{SAFE_SHA}",
            f"&pin owner/action@{SAFE_SHA}",
            f"!!str owner/action@{SAFE_SHA}",
            f"|\n          owner/action@{SAFE_SHA}\n          # part of the value",
        ):
            with self.subTest(reference=reference):
                errors = self.check(f"jobs:\n  test:\n    steps:\n      - uses: {reference}\n")
                self.assertTrue(any("full commit SHA" in error for error in errors))

    def test_accepts_local_actions_and_reusable_workflows_by_commit(self) -> None:
        for reference in ("./.github/actions/local", f"owner/repository/sub/action@{SAFE_SHA}"):
            with self.subTest(reference=reference):
                self.assertEqual(self.check(f"jobs:\n  test:\n    steps:\n      - uses: {reference}\n"), [])

    def test_checks_every_workflow_and_local_composite_action(self) -> None:
        composite = "runs:\n  using: composite\n  steps:\n    - uses: owner/action@main\n"
        files = {
            ".github/workflows/first.yml": "jobs:\n  test:\n    steps:\n      - uses: owner/action@main\n",
            ".github/workflows/second.yaml": "jobs:\n  call:\n    uses: owner/workflow@main\n",
            ".github/actions/third/action.yml": composite,
            ".github/actions/fourth/action.yaml": composite,
        }
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name, text in files.items():
                path = root / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text, encoding="utf-8")
            stderr = io.StringIO()
            with contextlib.redirect_stderr(stderr):
                status = main(root)

        self.assertEqual(status, 1)
        for location in ("first.yml:4", "second.yaml:3", "third/action.yml:4", "fourth/action.yaml:4"):
            with self.subTest(location=location):
                self.assertIn(f"{location}: external action must use a full commit SHA", stderr.getvalue())

    def test_rejects_missing_checkout_credential_guard_on_pull_requests(self) -> None:
        errors = self.check(
            f"""on: [pull_request]
jobs:
  test:
    steps:
      - uses: actions/checkout@{SAFE_SHA}
        with:
          fetch-depth: 1
      - run: echo 'persist-credentials: false elsewhere is not enough'
"""
        )
        self.assertTrue(any("discard GitHub credentials" in error for error in errors))

    def test_rejects_secrets_in_pull_request_workflow(self) -> None:
        errors = self.check(
            "on:\n  pull_request:\njobs:\n  test:\n    env:\n      TOKEN: ${{ secrets.TOKEN }}\n"
        )
        self.assertTrue(any("must not reference repository secrets" in error for error in errors))

    def test_rejects_all_secrets_at_once_in_pull_request_workflow(self) -> None:
        for step in (
            "steps:\n      - run: echo '${{ toJSON(secrets) }}'\n",
            "steps:\n      - run: echo ok\n        env:\n          TOKEN: ${{ secrets['TOKEN'] }}\n",
            f"uses: owner/repo/.github/workflows/build.yml@{SAFE_SHA}\n    secrets: inherit\n",
        ):
            with self.subTest(step=step):
                errors = self.check(f"on:\n  pull_request:\njobs:\n  test:\n    {step}")
                self.assertTrue(any("must not reference repository secrets" in error for error in errors))

    def test_accepts_the_word_secrets_outside_an_expression(self) -> None:
        self.assertEqual(
            self.check("on:\n  pull_request:\njobs:\n  test:\n    steps:\n      - run: scan --for secrets\n"), []
        )

    def test_rejects_block_or_flow_write_permission_on_pull_requests(self) -> None:
        block_errors = self.check(
            "on:\n  pull_request:\njobs:\n  test:\n    permissions:\n      contents: write\n"
        )
        flow_errors = self.check(
            "on: {pull_request: {}}\npermissions: {contents: write}\n"
        )
        self.assertTrue(any("must not request write permissions" in error for error in block_errors))
        self.assertTrue(any("must not request write permissions" in error for error in flow_errors))

    def test_rejects_every_permission_at_once_on_pull_requests(self) -> None:
        for permissions in ("permissions: write-all\n", "permissions: 'write-all' # all\n"):
            with self.subTest(permissions=permissions):
                errors = self.check(f"on:\n  pull_request:\n{permissions}")
                self.assertTrue(any("must not request write permissions" in error for error in errors))

    def test_rejects_privileged_untrusted_triggers(self) -> None:
        target_errors = self.check("on:\n  pull_request_target:\n")
        run_errors = self.check("on: [push, workflow_run]\n")
        self.assertTrue(any("pull_request_target" in error for error in target_errors))
        self.assertTrue(any("workflow_run" in error for error in run_errors))

    def test_rejects_mutable_raw_github_download(self) -> None:
        errors = self.check(
            "jobs:\n  test:\n    steps:\n      - run: curl https://raw.githubusercontent.com/o/r/main/tool.sh\n"
        )
        self.assertTrue(any("immutable commit" in error for error in errors))

    def test_rejects_ci_fail_open_constructs(self) -> None:
        continued = self.check(
            "jobs:\n  test:\n    steps:\n      - continue-on-error: ${{ github.event_name == 'push' }}\n        run: ./check\n",
            CI_PATH,
        )
        suppressed = self.check(
            "jobs:\n  test:\n    steps:\n      - run: ./check || true\n",
            CI_PATH,
        )
        explicit_false = self.check(
            "jobs:\n  test:\n    steps:\n      - continue-on-error: false\n        run: ./check\n",
            CI_PATH,
        )
        self.assertTrue(any("continue-on-error" in error for error in continued))
        self.assertTrue(any("suppress failure" in error for error in suppressed))
        self.assertEqual(explicit_false, [])

    def test_comments_do_not_create_security_findings(self) -> None:
        errors = self.check(
            """on:
  push:
# pull_request_target:
jobs:
  test:
    steps:
      # uses: actions/checkout@main
      - run: echo safe
"""
        )
        self.assertEqual(errors, [])


if __name__ == "__main__":
    unittest.main()
