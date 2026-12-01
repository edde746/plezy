#!/usr/bin/env python3
"""Plezy GitHub release pipeline.

    python3 scripts/release/deploy.py release --version 2.13.0 --notes cl.txt

Phases (in order):
    preflight   validate tools and git state
    changelog   stage the supplied GitHub release notes
    bump        bump pubspec version, commit, push
    farm_start  trigger .github/workflows/build.yml for a tagged draft release
    farm_wait   wait for the build workflow
    release     verify the draft release and attach release notes
    publish     publish the GitHub release

The Plezy F-Droid repository picks up the signed Android APKs after publication.
State is checkpointed to build/deploy/state.json. Rerun the release command to
resume a failed run. GitHub auth comes from the gh CLI.
"""

from __future__ import annotations

import argparse
import json
import re
import shlex
import shutil
import subprocess
import sys
import time
from dataclasses import dataclass, field
from pathlib import Path

SCRIPT_DIR = Path(__file__).resolve().parent
SCRIPTS_DIR = SCRIPT_DIR.parent
ROOT = SCRIPTS_DIR.parent
sys.path.insert(0, str(SCRIPTS_DIR))

from pubspec_version import parse_pubspec_version  # noqa: E402

DEPLOY_DIR = ROOT / "build" / "deploy"
STATE_PATH = DEPLOY_DIR / "state.json"
NOTES_DIR = DEPLOY_DIR / "notes"

REPO = "OpenMediaClient/plezy"

PHASES = [
    "preflight",
    "changelog",
    "bump",
    "farm_start",
    "farm_wait",
    "release",
    "publish",
]

RELEASE_ASSET_NAMES = frozenset(
    {
        "appcast.xml",
        "plezy-android-arm64-v8a.tar.gz",
        "plezy-android-armeabi-v7a.tar.gz",
        "plezy-android-x86_64.tar.gz",
        "plezy-ios.ipa",
        "plezy-linux-arm64.AppImage",
        "plezy-linux-arm64.AppImage.zsync",
        "plezy-linux-arm64.deb",
        "plezy-linux-arm64.flatpak",
        "plezy-linux-arm64.pkg.tar.zst",
        "plezy-linux-arm64.rpm",
        "plezy-linux-arm64.tar.gz",
        "plezy-linux-x64.AppImage",
        "plezy-linux-x64.AppImage.zsync",
        "plezy-linux-x64.deb",
        "plezy-linux-x64.flatpak",
        "plezy-linux-x64.pkg.tar.zst",
        "plezy-linux-x64.rpm",
        "plezy-linux-x64.tar.gz",
        "plezy-macos.dmg",
        "plezy-windows-installer.exe",
    }
)


class DeployError(Exception):
    """Fatal, user-actionable pipeline failure."""


class PhaseDeferred(Exception):
    """A phase intentionally left pending for a later resume."""


# ---------------------------------------------------------------------------
# Pure helpers (unit-tested in test_deploy.py)
# ---------------------------------------------------------------------------


def bump_pubspec_text(text: str, new_version: str, new_build: int) -> str:
    """Replace the single top-level version line, validating both sides."""
    parse_pubspec_version(text)  # raises on malformed/missing version
    replacement = f"version: {new_version}+{new_build}"
    lines = text.splitlines(keepends=True)
    out: list[str] = []
    replaced = False
    for line in lines:
        if not replaced and re.match(r"^version:[ \t]", line):
            newline = "\n" if line.endswith("\n") else ""
            out.append(replacement + newline)
            replaced = True
        else:
            out.append(line)
    if not replaced:
        raise DeployError("pubspec.yaml has no top-level version line")
    result = "".join(out)
    parse_pubspec_version(result)
    return result


def resolve_phases(only: list[str] | None, skip: list[str] | None) -> list[str]:
    """Select phases in canonical order; preflight rides along unless skipped."""
    only = only or []
    skip = skip or []
    for name in [*only, *skip]:
        if name not in PHASES:
            raise DeployError(f"unknown phase {name!r}; valid: {', '.join(PHASES)}")
    selected = []
    for phase in PHASES:
        if only and phase not in only and phase != "preflight":
            continue
        if phase in skip:
            continue
        selected.append(phase)
    return selected


# ---------------------------------------------------------------------------
# State
# ---------------------------------------------------------------------------


@dataclass
class State:
    version: str = ""
    build_number: int = 0
    done: list[str] = field(default_factory=list)
    data: dict = field(default_factory=dict)

    @classmethod
    def load(cls) -> "State | None":
        if not STATE_PATH.is_file():
            return None
        raw = json.loads(STATE_PATH.read_text(encoding="utf-8"))
        return cls(
            version=raw.get("version", ""),
            build_number=raw.get("build_number", 0),
            done=raw.get("done", []),
            data=raw.get("data", {}),
        )

    def save(self) -> None:
        STATE_PATH.parent.mkdir(parents=True, exist_ok=True)
        STATE_PATH.write_text(
            json.dumps(
                {
                    "version": self.version,
                    "build_number": self.build_number,
                    "done": self.done,
                    "data": self.data,
                },
                indent=2,
            )
            + "\n",
            encoding="utf-8",
        )

    def mark_done(self, phase: str) -> None:
        if phase not in self.done:
            self.done.append(phase)
        self.save()


@dataclass
class Context:
    args: argparse.Namespace
    state: State
    phases: list[str]

    @property
    def dry_run(self) -> bool:
        return bool(self.args.dry_run)

    @property
    def version(self) -> str:
        return self.state.version

    @property
    def tag(self) -> str:
        return self.state.version

    @property
    def build_number(self) -> int:
        return self.state.build_number

    def confirm(self, prompt: str) -> bool:
        if self.args.yes:
            log(f"--yes: auto-confirming: {prompt}")
            return True
        if not sys.stdin.isatty():
            raise DeployError(
                f"interactive confirmation required ({prompt!r}) but stdin is not a "
                "TTY; rerun interactively or pass --yes"
            )
        answer = input(f"{prompt} [y/N] ").strip().lower()
        return answer in ("y", "yes")


# ---------------------------------------------------------------------------
# Process / logging helpers
# ---------------------------------------------------------------------------


def log(message: str) -> None:
    print(f"\033[1m==>\033[0m {message}", flush=True)


def run(
    cmd: list[str],
    *,
    cwd: Path = ROOT,
    check: bool = True,
    capture: bool = False,
    echo: bool = True,
) -> subprocess.CompletedProcess:
    if echo:
        print(f"    $ {shlex.join(cmd)}", flush=True)
    result = subprocess.run(
        cmd,
        cwd=cwd,
        capture_output=capture,
        text=True,
    )
    if check and result.returncode != 0:
        detail = ""
        if capture:
            detail = "\n" + (result.stderr or result.stdout or "").strip()
        raise DeployError(f"command failed ({result.returncode}): {shlex.join(cmd)}{detail}")
    return result


def dry_guard(ctx: Context, description: str) -> bool:
    """True when the action must be skipped because of --dry-run."""
    if ctx.dry_run:
        log(f"[dry-run] would {description}")
        return True
    return False


def require_tool(name: str, hint: str = "") -> None:
    if shutil.which(name) is None:
        suffix = f" ({hint})" if hint else ""
        raise DeployError(f"required tool not found on PATH: {name}{suffix}")


def git_output(args: list[str]) -> str:
    return run(["git", *args], capture=True, echo=False).stdout.strip()


# ---------------------------------------------------------------------------
# Phase: preflight
# ---------------------------------------------------------------------------


def phase_preflight(ctx: Context) -> None:
    # Requirements are checked only for phases that will actually run this
    # invocation; a resume after e.g. `changelog` must not re-demand --notes.
    pending = set(ctx.phases) - set(ctx.state.done)

    require_tool("git")
    branch = git_output(["branch", "--show-current"])
    if branch != "main":
        raise DeployError(f"releases run from main; current branch is {branch!r}")

    dirty = [
        line
        for line in git_output(["status", "--porcelain"]).splitlines()
        if line and not line.startswith("??")
    ]
    if dirty and "bump" in pending and not ctx.dry_run:
        raise DeployError(
            "tracked files have uncommitted changes; commit or stash before releasing:\n  "
            + "\n  ".join(dirty)
        )

    if not re.fullmatch(r"\d+\.\d+\.\d+", ctx.version):
        raise DeployError(f"version must be semver (e.g. 2.13.0); got {ctx.version!r}")

    tag_exists = bool(git_output(["tag", "-l", ctx.tag]))
    if tag_exists and {"bump", "release"} <= pending:
        raise DeployError(f"tag {ctx.tag} already exists; pick a new version")

    if pending & {"farm_start", "farm_wait", "release", "publish"}:
        require_tool("gh", "GitHub CLI")
        run(["gh", "auth", "status"], capture=True, echo=False)

    notes = getattr(ctx.args, "notes", None)
    if "changelog" in pending:
        if not notes:
            raise DeployError("changelog phase requires --notes <file>")
        if not Path(notes).is_file():
            raise DeployError(f"notes file not found: {notes}")

# ---------------------------------------------------------------------------
# Phase: changelog
# ---------------------------------------------------------------------------

def phase_changelog(ctx: Context) -> None:
    notes_file = Path(ctx.args.notes)
    if dry_guard(ctx, f"stage GitHub release notes from {notes_file}"):
        return

    notes_text = notes_file.read_text(encoding="utf-8")
    NOTES_DIR.mkdir(parents=True, exist_ok=True)
    (NOTES_DIR / "github.md").write_text(notes_text, encoding="utf-8")


# ---------------------------------------------------------------------------
# Phase: bump
# ---------------------------------------------------------------------------


def phase_bump(ctx: Context) -> None:
    """Bump pubspec and push main.

    The build workflow creates the tag and draft release only after every
    release artifact succeeds.
    """
    pubspec = ROOT / "pubspec.yaml"
    text = pubspec.read_text(encoding="utf-8")
    current_full, _ = parse_pubspec_version(text)
    current_name = current_full.split("+", 1)[0]
    target_full = f"{ctx.version}+{ctx.build_number}"
    if current_full == target_full:
        log(f"bump: pubspec already at {target_full}")
    else:
        if dry_guard(ctx, f"bump pubspec {current_full} -> {target_full}, commit, push"):
            return
        pubspec.write_text(bump_pubspec_text(text, ctx.version, ctx.build_number), encoding="utf-8")
        if current_name == ctx.version:
            message = f"chore: bump build number to {ctx.build_number}"
        else:
            message = f"chore: bump version to {ctx.version}"
        # Pathspec commit: never sweeps unrelated staged work into the bump.
        run(["git", "commit", "-m", message, "--", "pubspec.yaml"])
    if dry_guard(ctx, "push main"):
        return
    run(["git", "push", "origin", "main"])
    ctx.state.data["release_sha"] = git_output(["rev-parse", "HEAD"])
    ctx.state.save()


# ---------------------------------------------------------------------------
# Phases: farm_start / farm_wait (GitHub Actions build farm)
# ---------------------------------------------------------------------------


def phase_farm_start(ctx: Context) -> None:
    if dry_guard(ctx, "trigger build.yml for the tagged draft release and record the run id"):
        return
    head = ctx.state.data.get("release_sha") or git_output(["rev-parse", "HEAD"])
    dispatch = ctx.state.data.get("farm_dispatch")
    if isinstance(dispatch, dict) and dispatch.get("headSha") == head:
        previous_ids = set(dispatch.get("previousRunIds", []))
        log("farm: resuming run discovery after an interrupted dispatch")
    else:
        previous = run(
            [
                "gh",
                "run",
                "list",
                "--workflow",
                "build.yml",
                "--branch",
                "main",
                "--limit",
                "20",
                "--json",
                "databaseId",
            ],
            capture=True,
            echo=False,
        )
        previous_ids = {
            entry["databaseId"] for entry in json.loads(previous.stdout or "[]")
        }
        ctx.state.data["farm_dispatch"] = {
            "headSha": head,
            "previousRunIds": sorted(previous_ids),
        }
        ctx.state.save()
        run(
            [
                "gh",
                "workflow",
                "run",
                "build.yml",
                "--ref",
                "main",
                "--field",
                f"release_tag={ctx.tag}",
            ]
        )
    log("farm: waiting for the workflow run to appear")
    deadline = time.monotonic() + 180
    while time.monotonic() < deadline:
        time.sleep(10)
        result = run(
            [
                "gh",
                "run",
                "list",
                "--workflow",
                "build.yml",
                "--branch",
                "main",
                "--limit",
                "20",
                "--json",
                "databaseId,displayTitle,headSha,status,createdAt",
            ],
            capture=True,
            echo=False,
        )
        runs = json.loads(result.stdout or "[]")
        for entry in runs:
            if (
                entry["databaseId"] not in previous_ids
                and entry["headSha"] == head
                and entry.get("displayTitle") == f"Release {ctx.tag}"
            ):
                ctx.state.data["farm_run_id"] = entry["databaseId"]
                ctx.state.data.pop("farm_dispatch", None)
                ctx.state.save()
                log(f"farm: run {entry['databaseId']} started")
                return
    ctx.state.data.pop("farm_dispatch", None)
    ctx.state.save()
    raise DeployError(
        "farm: build.yml run did not appear within 3 minutes; "
        "dispatch marker cleared, so rerunning farm_start is safe"
    )


def phase_farm_wait(ctx: Context) -> None:
    if dry_guard(ctx, "wait for build.yml to finish"):
        return
    run_id = ctx.state.data.get("farm_run_id")
    if not run_id:
        raise DeployError("farm_wait: no farm_run_id in state; run farm_start first")
    log(f"farm: waiting for run {run_id} (this takes a while)")
    while True:
        result = run(
            ["gh", "run", "view", str(run_id), "--json", "status,conclusion"],
            capture=True,
            echo=False,
        )
        info = json.loads(result.stdout)
        if info["status"] == "completed":
            if info["conclusion"] != "success":
                raise DeployError(
                    f"farm: run {run_id} concluded {info['conclusion']!r}; "
                    f"see https://github.com/{REPO}/actions/runs/{run_id}"
                )
            break
        time.sleep(30)
    log(f"farm: run {run_id} completed")


# ---------------------------------------------------------------------------
# Phase: release (GitHub)
# ---------------------------------------------------------------------------


def phase_release(ctx: Context) -> None:
    if dry_guard(ctx, "verify the build workflow's draft release and attach release notes"):
        return
    result = run(
        [
            "gh",
            "release",
            "view",
            ctx.tag,
            "--json",
            "isDraft,targetCommitish,assets",
        ],
        capture=True,
        check=False,
        echo=False,
    )
    if result.returncode != 0:
        raise DeployError(
            f"release: build workflow did not create draft {ctx.tag}; "
            f"inspect run {ctx.state.data.get('farm_run_id', 'unknown')}"
        )
    info = json.loads(result.stdout)
    if not info.get("isDraft"):
        raise DeployError(f"release: {ctx.tag} exists but is not a draft")

    expected_sha = ctx.state.data.get("release_sha")
    if expected_sha and info.get("targetCommitish") != expected_sha:
        raise DeployError(
            f"release: {ctx.tag} targets {info.get('targetCommitish')}, expected {expected_sha}"
        )

    actual_assets = {asset["name"] for asset in info.get("assets", [])}
    missing = sorted(RELEASE_ASSET_NAMES - actual_assets)
    unexpected = sorted(actual_assets - RELEASE_ASSET_NAMES)
    if missing or unexpected:
        details = []
        if missing:
            details.append("missing: " + ", ".join(missing))
        if unexpected:
            details.append("unexpected: " + ", ".join(unexpected))
        raise DeployError("release: draft asset set is invalid (" + "; ".join(details) + ")")

    body = NOTES_DIR / "github.md"
    if not body.is_file():
        raise DeployError(f"release: notes not found at {body}")
    run(
        [
            "gh",
            "release",
            "edit",
            ctx.tag,
            "--title",
            ctx.version,
            "--notes-file",
            str(body),
        ]
    )
    log(f"release: verified draft {ctx.tag} with {len(actual_assets)} assets")


# ---------------------------------------------------------------------------
# Phase: publish
# ---------------------------------------------------------------------------


def phase_publish(ctx: Context) -> None:
    if dry_guard(ctx, "publish the GitHub release"):
        return
    if not ctx.confirm(f"Publish GitHub release {ctx.tag}?"):
        log("publish: skipped; rerun with --only publish when ready")
        raise PhaseDeferred

    run(["gh", "release", "edit", ctx.tag, "--draft=false"])
    log(f"publish: release {ctx.tag} is live")


# ---------------------------------------------------------------------------
# Summary
# ---------------------------------------------------------------------------

PHASE_LINKS = {
    "release": f"https://github.com/{REPO}/releases",
    "publish": f"https://github.com/{REPO}/releases",
}


def print_summary(ctx: Context) -> None:
    print(f"\nRelease {ctx.version}+{ctx.build_number} summary")
    for phase in PHASES:
        if phase == "preflight":
            continue
        if phase not in ctx.phases:
            status = "skipped"
        elif phase in ctx.state.done:
            status = "done"
        else:
            status = "PENDING"
        link = PHASE_LINKS.get(phase, "")
        print(f"  {phase:<12} {status:<8} {link}")
    print()


# ---------------------------------------------------------------------------
# Subcommands
# ---------------------------------------------------------------------------

PHASE_FUNCTIONS = {
    "preflight": phase_preflight,
    "changelog": phase_changelog,
    "bump": phase_bump,
    "farm_start": phase_farm_start,
    "farm_wait": phase_farm_wait,
    "release": phase_release,
    "publish": phase_publish,
}


def initialize_state(args: argparse.Namespace) -> State:
    if args.fresh:
        state = None
        if DEPLOY_DIR.exists() and not getattr(args, "dry_run", False):
            shutil.rmtree(DEPLOY_DIR)
    else:
        state = State.load()
    if state:
        if args.version and args.version != state.version:
            raise DeployError(
                f"state at {STATE_PATH} is for {state.version}; finish it, or pass "
                "--fresh to discard it"
            )
        if args.build_number and args.build_number != state.build_number:
            raise DeployError(
                f"state at {STATE_PATH} is for build {state.build_number}; pass "
                "--fresh to discard it"
            )
        log(f"resuming release {state.version}+{state.build_number} "
            f"(done: {', '.join(state.done) or 'nothing'})")
        return state
    if not args.version:
        raise DeployError("--version is required for a new release")
    _, current_build = parse_pubspec_version((ROOT / "pubspec.yaml").read_text(encoding="utf-8"))
    build_number = args.build_number or int(current_build) + 1
    state = State(version=args.version, build_number=build_number)
    if not getattr(args, "dry_run", False):
        state.save()
    return state


def cmd_release(args: argparse.Namespace) -> int:
    state = initialize_state(args)
    # The release plan (phase selection + notes source) persists in state so a
    # bare `release` resume repeats the original invocation instead of widening.
    if args.only is None and state.data.get("only") is not None:
        args.only = state.data["only"]
    if args.skip is None and state.data.get("skip") is not None:
        args.skip = state.data["skip"]
    if args.notes is None and state.data.get("notes"):
        args.notes = state.data["notes"]
    state.data["only"] = args.only
    state.data["skip"] = args.skip
    state.data["notes"] = args.notes
    if not args.dry_run:
        state.save()
    phases = resolve_phases(args.only, args.skip)
    ctx = Context(args=args, state=state, phases=phases)

    for phase in phases:
        if phase in state.done:
            log(f"{phase}: already done, skipping")
            continue
        log(f"phase: {phase}")
        try:
            PHASE_FUNCTIONS[phase](ctx)
        except PhaseDeferred:
            continue
        except KeyboardInterrupt:
            print()
            log(f"interrupted during {phase!r}; state saved, rerun `release` to resume")
            return 130
        except DeployError as error:
            print(f"\nERROR in phase {phase!r}: {error}", file=sys.stderr)
            if not ctx.dry_run:
                print(
                    f"State saved to {STATE_PATH}; fix the problem and rerun "
                    "`python3 scripts/release/deploy.py release` to resume.",
                    file=sys.stderr,
                )
            return 1
        if not ctx.dry_run and phase != "preflight":
            state.mark_done(phase)

    print_summary(ctx)
    return 0


def cmd_changelog(args: argparse.Namespace) -> int:
    args.dry_run = False
    ctx = Context(args=args, state=State(), phases=["changelog"])
    phase_changelog(ctx)
    print(f"  {NOTES_DIR / 'github.md'}")
    return 0


def cmd_status(_args: argparse.Namespace) -> int:
    state = State.load()
    if not state:
        print("no release in progress")
        return 0
    print(f"release {state.version}+{state.build_number}")
    for phase in PHASES:
        marker = "x" if phase in state.done else " "
        print(f"  [{marker}] {phase}")
    if state.data:
        print(json.dumps(state.data, indent=2))
    return 0


def cmd_clean(_args: argparse.Namespace) -> int:
    subprocess.run(["./gradlew", "clean"], cwd=ROOT / "android", check=False)
    subprocess.run(
        ["xcodebuild", "clean", "-workspace", "Runner.xcworkspace", "-scheme", "Runner"],
        cwd=ROOT / "ios",
        check=False,
    )
    subprocess.run(["flutter", "clean"], cwd=ROOT, check=False)
    if DEPLOY_DIR.exists():
        shutil.rmtree(DEPLOY_DIR)
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="deploy.py",
        description="Plezy production deployment pipeline",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog="phases: " + " ".join(PHASES),
    )
    sub = parser.add_subparsers(dest="command", required=True)

    release = sub.add_parser("release", help="run the release pipeline")
    release.add_argument("--version", help="semver for a new release (e.g. 2.13.0)")
    release.add_argument("--notes", help="path to the raw release notes file")
    release.add_argument("--build-number", type=int,
                         help="use this build number instead of pubspec+1 "
                              "(for a tree whose version was already bumped)")
    release.add_argument("--only", action="append", metavar="PHASE",
                         help="run only these phases (repeatable, comma-separated)")
    release.add_argument("--skip", action="append", metavar="PHASE",
                         help="skip these phases (repeatable, comma-separated)")
    release.add_argument("--dry-run", action="store_true",
                         help="print external actions without performing them")
    release.add_argument("--yes", action="store_true",
                         help="assume yes for confirmation prompts")
    release.add_argument("--fresh", action="store_true",
                         help="discard any in-progress release state")
    release.set_defaults(func=cmd_release)

    changelog = sub.add_parser("changelog", help="stage GitHub release notes only")
    changelog.add_argument("--notes", required=True, help="path to the raw release notes file")
    changelog.set_defaults(func=cmd_changelog)

    status = sub.add_parser("status", help="show in-progress release state")
    status.set_defaults(func=cmd_status)

    clean = sub.add_parser("clean", help="clean build artifacts (gradle, xcode, flutter)")
    clean.set_defaults(func=cmd_clean)

    return parser


def _split_phase_lists(values: list[str] | None) -> list[str] | None:
    if not values:
        return None
    result: list[str] = []
    for value in values:
        result.extend(part.strip() for part in value.split(",") if part.strip())
    return result


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    if hasattr(args, "only"):
        args.only = _split_phase_lists(args.only)
        args.skip = _split_phase_lists(args.skip)
    try:
        return args.func(args)
    except DeployError as error:
        print(f"Error: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
