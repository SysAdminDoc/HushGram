"""Release text for HushGram, in the shape the shared Hush release driver asks every repo for.

  py -3.13 tools/release_text.py cut --version 0.0.28 [--date 2026-12-28] [--intro FILE]
  py -3.13 tools/release_text.py guide
  py -3.13 tools/release_text.py github-notes --version 0.0.28 --intro FILE --out FILE
  py -3.13 tools/release_text.py index --version 0.0.28 --created 2026-12-28T17:03:42
        --readme-summary FILE --bundle-summary FILE [--device-line TEXT] [--validation FILE]

The driver calls them in that order (guide right after cut). The notes come from
scripts/release/release_notes.py and the test counts from scripts/release/count_tests.py, the same
code CONTRIBUTING's step-by-step release uses, so both ways of releasing write the same text and
the release facts check reads either the same way.

cut moves the release's bullets under a dated `## <version> (<date>)` heading. When Unreleased holds
a `### HushGram v<version>` block, only that block moves, its `####` type headings promoted to `###`,
and every other bullet stays under Unreleased (the ones waiting on a device check, say). Without
one, all of Unreleased moves. Then any leftover **Instagram:** label comes off, the section is held
to the rules the notes are (typed headings, 40 words a bullet, no dashes), and so is the intro when
--intro names it. The README's version badge text and the settings capture test's version follow.

guide has nothing to do: HushGram keeps no developer guide with a source snapshot in it.

index writes patches-bundle.json the way CONTRIBUTING's step 8 does: the description is Manager's
changelog of the release ending in the validation sentence count_tests.py reads from this
checkout's test results (or --validation), the README's latest-release sentence names the release
and its patch count, and the bug form's placeholders name it. The driver's summaries and device line
are accepted and left out, since that description and sentence have a fixed form the release facts
check holds them to.

Copyright 2026 HushGram contributors. https://github.com/SysAdminDoc/HushGram
GPL-3.0-only.
"""

from __future__ import annotations

import argparse
import contextlib
import datetime
import io
import json
import re
import sys
from pathlib import Path
from typing import NoReturn

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "scripts" / "release"))

import count_tests  # noqa: E402
import release_notes  # noqa: E402

CHANGELOG = ROOT / "CHANGELOG.md"
README = ROOT / "README.md"
BUG_FORM = ROOT / ".github" / "ISSUE_TEMPLATE" / "bug_report.yml"
CATALOG = ROOT / "patches-list.json"
INDEX = ROOT / "patches-bundle.json"
VERSION_CATALOG = ROOT / "gradle" / "libs.versions.toml"
CAPTURE_TEST = (ROOT / "extensions" / "instagram" / "src" / "test" / "java" / "app" / "hushgram" / "extension"
                / "instagram" / "settings" / "SettingsVisualCaptureTest.java")
VERSION = re.compile(r"^\d+\.\d+\.\d+$")
RELEASES = "https://github.com/SysAdminDoc/HushGram/releases"


def fail(message: str) -> NoReturn:
    raise SystemExit(f"[release] {message}")


def warn(message: str) -> None:
    print(f"[release] warning: {message}")


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8").replace("\r\n", "\n")


def write(path: Path, text: str) -> None:
    path.write_text(text, encoding="utf-8", newline="\n")


def version_key(version: str) -> tuple[int, ...]:
    return tuple(int(part) for part in version.split("."))


def swap(text: str, pattern: str, replacement: str, where: str) -> str:
    """One line of text rewritten, or a stop naming the line that wasn't there."""
    new, count = re.subn(pattern, lambda _: replacement, text, count=1, flags=re.MULTILINE)
    if count != 1:
        fail(f"{where}: no line matched {pattern[:70]!r}")
    return new


def check_intro(intro: str) -> None:
    """The GitHub notes open with the intro, held to the summary rules release_notes.py has."""
    try:
        release_notes.check_summary("* " + " ".join(intro.split()))
    except release_notes.NotesError as error:
        fail(f"the intro: {error}")


def split_release(body: str, version: str) -> tuple[str, str]:
    """Unreleased's body as (what stays, what this release takes)."""
    blocks = list(re.finditer(r"^### HushGram v(\d+\.\d+\.\d+)[ \t]*$", body, re.MULTILINE))
    others = sorted({m.group(1) for m in blocks if m.group(1) != version})
    if others:
        fail(f"Unreleased holds a ### HushGram v{others[0]} block, not v{version}")
    if not blocks:
        return "", body
    if len(blocks) > 1:
        fail(f"Unreleased holds ### HushGram v{version} twice")
    start = blocks[0]
    following = re.search(r"^#{1,3} ", body[start.end():], re.MULTILINE)
    end = start.end() + following.start() if following else len(body)
    taken = re.sub(r"^#### ", "### ", body[start.end():end], flags=re.MULTILINE)
    return body[:start.start()] + body[end:], taken


def cut(args) -> None:
    if not VERSION.match(args.version):
        fail(f"{args.version} isn't X.Y.Z")
    date = args.date or datetime.datetime.now().astimezone().date().isoformat()
    text = read(CHANGELOG)
    if re.search(rf"^## {re.escape(args.version)} \(", text, re.MULTILINE):
        fail(f"the CHANGELOG already has {args.version}")
    match = re.search(r"^## Unreleased[ \t]*\n(.*?)(?=^## |\Z)", text, re.S | re.M)
    if not match:
        fail("the CHANGELOG has no ## Unreleased")
    newest = re.search(r"^## (\d+\.\d+\.\d+) \(", text, re.MULTILINE)
    if newest and version_key(args.version) <= version_key(newest.group(1)):
        fail(f"{args.version} has to be newer than {newest.group(1)}")
    kept, taken = split_release(match.group(1), args.version)
    if not taken.strip():
        fail(f"there's nothing under Unreleased for {args.version}")
    kept = kept.strip()
    new = ("## Unreleased\n\n" + (kept + "\n\n" if kept else "")
           + f"## {args.version} ({date})\n\n" + taken.strip() + "\n\n")
    text = text[:match.start()] + new + text[match.end():]
    text, dropped = release_notes.drop_labels(text, args.version)
    # The release's section is held to the notes' rules here, before anything is pushed or public.
    try:
        section, _, _ = release_notes.read_section(text, args.version)
        found = release_notes.read_bullets(section)
        total = sum(len(bullets) for bullets in found.values())
        if not total:
            raise release_notes.NotesError("the section has no bullets")
        release_notes.check_length(found)
        release_notes.check_summary(release_notes.read_summary(section))
        everything = "\n".join(bullet for bullets in found.values() for bullet in bullets)
        release_notes.check_dashes(everything, "the section")
        release_notes.check_clean(everything, "the section")
    except release_notes.NotesError as error:
        fail(f"CHANGELOG {args.version}: {error}")
    if args.intro:
        check_intro(read(Path(args.intro)))
    write(CHANGELOG, text)

    readme = read(README)
    readme, badges = re.subn(r'\balt="Version \d+\.\d+\.\d+"', f'alt="Version {args.version}"', readme)
    readme = re.sub(r"badge/version-\d+\.\d+\.\d+-", f"badge/version-{args.version}-", readme)
    if not badges:
        warn('README.md has no alt="Version X.Y.Z" on its version badge')
    write(README, readme)
    if CAPTURE_TEST.is_file():
        capture = read(CAPTURE_TEST)
        moved, count = re.subn(r'(getPatchesReleaseVersion\(\) \{ return ")\d+\.\d+\.\d+(";)',
                               lambda m: m.group(1) + args.version + m.group(2), capture)
        if count:
            write(CAPTURE_TEST, moved)
        else:
            warn(f"{CAPTURE_TEST.name} no longer names a release version")
    left = sum(1 for line in kept.split("\n") if line.startswith("* "))
    held = f", {left} left under Unreleased" if left else ""
    print(f"[release] {total} bullets under ## {args.version} ({date}){held}; "
          f"took the Instagram label off {dropped}")


def guide(args) -> None:
    print("[release] HushGram keeps no developer guide to sync")


def github_notes(args) -> None:
    intro = read(Path(args.intro)).strip()
    check_intro(intro)
    try:
        section, _, _ = release_notes.read_section(read(CHANGELOG), args.version)
        notes, kept = release_notes.build_github_notes(
            section, release_notes.read_target(CATALOG), release_notes.read_manager_floor(VERSION_CATALOG),
            " ".join(intro.split()))
    except release_notes.NotesError as error:
        fail(f"the GitHub notes: {error}")
    write(Path(args.out), notes)
    print(f"[release] notes for {args.version}: {kept} bullets, {len(notes)} characters")


def validation_sentence(path: str | None) -> str:
    """The description's last sentence, from a file or this checkout's own test results."""
    if path:
        return read(Path(path))
    out, err = io.StringIO(), io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        status = count_tests.main(["--root", str(ROOT), "--description"])
    sys.stdout.write(err.getvalue())
    if status != 0:
        fail("the test results can't be quoted (above). The release's test step writes them.")
    return out.getvalue()


def index(args) -> None:
    if not VERSION.match(args.version):
        fail(f"{args.version} isn't X.Y.Z")
    if not re.fullmatch(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}", args.created):
        fail(f"--created is the publish time in UTC without the Z, not {args.created}")
    try:
        section, date, previous = release_notes.read_section(read(CHANGELOG), args.version)
        description, carried = release_notes.build_notes(
            section, validation_sentence(args.validation), args.version, date, previous)
        target = release_notes.read_target(CATALOG)
    except release_notes.NotesError as error:
        fail(f"the index description: {error}")
    count = len(json.loads(read(CATALOG))["patches"])

    bundle = json.loads(read(INDEX)) if INDEX.is_file() else {}
    bundle.update({
        "created_at": args.created,
        "description": description.rstrip("\n"),
        "download_url": f"{RELEASES}/download/v{args.version}/patches-{args.version}.mpp",
        "version": args.version,
    })
    public_key = ROOT / "morphe-signing.pub"
    if public_key.is_file():
        bundle["public_key"] = read(public_key).strip()

    readme = swap(read(README),
                  r"^The latest release is \[v\d+\.\d+\.\d+\]\([^)\s]+\), with \d+ patches\.",
                  f"The latest release is [v{args.version}]({RELEASES}/tag/v{args.version}), with {count} patches.",
                  "README.md")
    form, versions = re.subn(r"^(\s*placeholder: HushGram )\d+\.\d+\.\d+( on Instagram )\S+$",
                             lambda m: f"{m.group(1)}{args.version}{m.group(2)}{target}",
                             read(BUG_FORM), count=1, flags=re.MULTILINE)
    form, sources = re.subn(r"^(\s*placeholder: HushGram )\d+\.\d+\.\d+( only, or HushGram )\d+\.\d+\.\d+( with )",
                            lambda m: f"{m.group(1)}{args.version}{m.group(2)}{args.version}{m.group(3)}",
                            form, count=1, flags=re.MULTILINE)
    if not versions or not sources:
        fail("bug_report.yml is missing its 'HushGram X on Instagram Y' or 'HushGram X only, or HushGram X with' placeholder")

    write(README, readme)
    write(BUG_FORM, form)
    write(INDEX, json.dumps(bundle, indent=2, ensure_ascii=False) + "\n")
    print(f"[release] index, README and bug form name v{args.version}: {count} patches for Instagram {target}, "
          f"{carried} bullets in the description (the driver's summaries and device line aren't part of it)")


def main() -> None:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("cut")
    p.add_argument("--version", required=True)
    p.add_argument("--date")
    p.add_argument("--intro", help="the GitHub notes' opening paragraph, checked now so publish can't refuse it")
    p.set_defaults(run=cut)
    p = sub.add_parser("guide")
    p.add_argument("--date")
    p.set_defaults(run=guide)
    p = sub.add_parser("github-notes")
    for name in ("--version", "--intro", "--out"):
        p.add_argument(name, required=True)
    p.set_defaults(run=github_notes)
    p = sub.add_parser("index")
    for name in ("--version", "--created", "--readme-summary", "--bundle-summary"):
        p.add_argument(name, required=True)
    p.add_argument("--device-line", default="")
    p.add_argument("--validation", help="a file with the validation sentence, instead of counting this checkout's results")
    p.set_defaults(run=index)
    args = parser.parse_args()
    args.run(args)


if __name__ == "__main__":
    main()
