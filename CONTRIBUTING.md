# Contributing

Bug reports, fixes for a new Instagram build, new patches and pull requests are all welcome.

If you open an issue, include:

- the Instagram version and build number you patched (APKMirror shows both, for example 460.0.0.45.74, build 386614099)
- the Morphe Manager version and the HushGram version
- the patches you selected
- what you expected and what happened, with steps to get there
- a diagnostic report, or screenshots if it's visual. Take private messages and account details out of screenshots first.

GitHub doesn't let the person who opened an issue reopen it once a maintainer closes it, so a closing comment always says how to get it reopened: comment there and we'll reopen it.

## When a new Instagram build breaks a patch

Instagram renames most of its code every week, so a patch never looks for a method by its name. Each one anchors on something Instagram keeps from build to build: a log string, a server field name, a manifest component, or a call into Android itself. When patching stops, the message names the anchor it couldn't find.

To fix it, find where that anchor went in the new build and tighten the fingerprint so it matches exactly one method again. A fingerprint that matches two methods fails too, on purpose. A guess that lands on the wrong method gives you an app that looks patched and does nothing, or worse.

When the behavior is unclear, compare the original Meta-signed Instagram build with a HushGram build. Follow the README's [factory-baseline procedure](README.md#establishing-a-factory-baseline) and keep the two installs' results separate. Turning HushGram switches off doesn't remove the hooks from its build.

## Adding a switch

A new switch can live in folders of its own, so two people adding one each change no line in common. For a feature called Dim:

- `extensions/instagram/src/main/java/app/hushgram/extension/instagram/dim/DimFeature.java` is a public class that extends `RegisteredFamily`. It declares its `BooleanSetting` switches as its own static fields and passes them, main switch first, to `super("DIM", "<patch name>", ...)` from a public constructor with no arguments. Its `status()` answers false. Its `rows(Rows rows)` adds each row with `rows.toggle(L10n.t("Explore"), SWITCH, L10n.t("<title>"), L10n.t("<summary>"))`, at the end of the category whose title comes first; a category the page doesn't show gets nothing. `metaSees()` names the settings that get the red !.
- `DimFeature.tsv` beside it holds the feature's text, one `language<TAB>English<TAB>translation` row per line, a row in every language for each string the shared tables don't have. `py -3.13 -I scripts/gen-l10n.py` checks those rows with the shared tables and writes `DimFeatureText.java` beside the table, never touching the shared tables or the generated parts.
- `provenance-fragment.json` beside them lists the files written for HushGram, with original rules only. Code ported from elsewhere still gets its rule in `provenance.json`.
- `patches/src/main/kotlin/app/morphe/patches/instagram/dim/DimPatch.kt` is the patch. Its `execute` calls `enableFeatureStatus("$EXTENSION_PACKAGE/dim/DimFeature;")`, which makes `status()` answer true. Its folder gets a `provenance-fragment.json` too, and an `injected-mutation-contracts.txt` for any rule DexDiff needs, read as if it were in `scripts/injected-mutation-contracts.txt`. Put the tests in the matching test folders.

The build's generated `FeatureIndex` finds every `*Feature.java` that extends `RegisteredFamily`, so no list gets a line. The diagnostic report, Patch health, backups, search, Pause and the red ! treat the family like a `PatchFamily` constant, and `DefaultCatalogTest` puts its patch in simple mode without a line of its own. Regenerate `patches-list.json` with `:patches:generatePatchesList`: it's the one shared file a new patch still changes, and git merges two new entries unless their names sort next to each other. A patch kept out of simple mode still needs its reason in `DefaultSelectionPolicyTest` and its line in `DefaultCatalogTest`'s opt-in list. A switch for an existing patch, or a row that isn't a plain switch, still goes in `PatchFamily` and the category's file. Moving a feature's rows into the shared tables later, and deleting its table, is one change.

## Building and checking

Read the README's build section first. The build needs no GitHub token: the Morphe patcher comes from Maven Central, and the build leaves out the GitHub Packages registry even when `GITHUB_TOKEN` is set. It runs on Gradle 9.9.4, Android Gradle Plugin 9.5.3 and Kotlin 2.4.21, with Morphe patcher 2.9.1, and local patch checks need Morphe Desktop 2.8.0 or newer. Run `:patches:generatePatchesList` before `:patches:buildAndroid`.

Before a change goes in:

- `./gradlew :patches:test :extensions:instagram:testDebugUnitTest` with `HUSHGRAM_FIXTURE_DIR` set, so the tests that read real Instagram builds run instead of skipping.
- `./gradlew :extensions:instagram:lint :extensions:shared:library:lint`. Instagram runs on Android 9, so a call Android added later needs a version check, and lint catches the ones that don't have it.
- `scripts/verify-all-patches.ps1` on every build the catalog declares. It applies every patch in one run without forcing anything, checks the CLI's own report, and compares the patched manifest to Meta's against `scripts/manifest-delta-allowlist.txt`. The allowlist approves the three advertising permissions `Remove the advertising ID` takes out and the version code `Change version code` raises, and nothing else.

`scripts/install-hooks.ps1` installs a pre-push hook. An everyday push runs only the quick commit checks, so it's done in seconds. They check each pushed commit's committer and trailers, and look for tracked files that name the maintainer's machine or a phone. The build and tests run for a release push, or for any push made with `HUSHGRAM_FULL_GATE=1`. Then the pushed tip is built in a clean worktree and gets the unit tests, both lints, the patch list check and the bundle, and each build the catalog declares is patched when `HUSHGRAM_FIXTURE_DIR` holds it. On those pushes a changed PowerShell script has every tracked script parsed first, and a script with its own suite runs that suite. A change to the README, the CHANGELOG or another file a release states facts from runs `scripts/validate-release-facts.ps1` too. Set `HUSHGRAM_SKIP_PRE_PUSH=1` to push without it.

## Releasing

While a version is being prepared, keep its notes under `## Unreleased`, followed by `### HushGram v<version>` and `#### Features`, `#### Bug Fixes` or `#### Improvements`. When releasing it, replace that version heading with the dated heading below and promote the type headings to `###`.

A release waits for the maintainer. The pre-push hook stops a push that carries a tag or `patches-bundle.json` unless `HUSHGRAM_ALLOW_RELEASE=1` is set for that one push. With it set, the hook's builds and patch runs also go ahead of everything else in the machine's build queue. It takes two commits:

1. The source commit. The CHANGELOG moves the version's notes out of `## Unreleased` into a dated `## <version> (YYYY-MM-DD)` heading, and its bullets, sorted under `### Features`, `### Bug Fixes` and `### Improvements`, are what Morphe Manager shows. A bullet about Instagram needs no label, because HushGram patches nothing else and Manager 2.2.0 and later show a one-app source's whole changelog. It can open with a topic, like `**Glass tab bar:**`. A change to the scripts or tests opens with `**Tooling:**`. Once the heading is dated, `py -3.13 -I scripts/release/release_notes.py --drop-labels --version <version>` takes off any `**Instagram:**` label left from before November 2026. The README's latest-release sentence keeps naming the previous release until the index commit. Before pushing, run `scripts/release/preflight.ps1 -Version <version>`. In a few minutes it checks the checkout, the fixtures and the desktop CLI, the release facts, the CHANGELOG section the notes come from (every bullet short and under a type heading, no dashes) and the patch tests that read no Instagram build, so a slip turns up before the gate's long run does.
2. Push it with `HUSHGRAM_FIXTURE_DIR` and `HUSHGRAM_ALLOW_RELEASE=1` set. The hook builds and tests the commit in a clean worktree, patches each Instagram build the catalog declares, and keeps the bundle, its SBOM, the test results and the patch runs outside the repository, under the commit's hash in `HUSHGRAM_GATE_CACHE` (or `%LOCALAPPDATA%\HushGram\gate` when that isn't set). Without the fixtures the patch tests skip, and a skipped test stops the release.
3. Run `scripts/build-release-receipt.ps1 -WorkDir <a scratch folder> -FromGate` with `HUSHGRAM_FIXTURE_DIR` and `HUSHGRAM_DESKTOP_JAR` set. It asks OSV about every library the SBOM lists, then holds each declared Instagram build to the verdicts in the CLI's report. With `-FromGate` it copies the gate's bundle and SBOM into `patches/build/release` when none was built here, and reads the gate's patch run of a build instead of patching it again when that run used the same bundle, APK, catalog and CLI. Anything else is patched here, and every check runs either way. If a patch fails or a high or critical advisory turns up, it writes nothing. Otherwise you get `release-receipt-<version>.json` in the repository root, where git ignores it, and `SHA256SUMS.txt` beside the bundle, and a copy of both goes in with the gate's run. An advisory that can't reach anything the bundle does can go in `scripts/advisory-exceptions.txt` with a reason, for 90 days at most.
4. Run `scripts/validate-release-facts.ps1 -FromGate -AllowPublishedIndexLag -SkipDescriptionTestCount`. It holds the README, the CHANGELOG, the bug form and the source ledger to the generated patch list, holds the receipt to the same catalog, toolchain and Instagram builds, and reads the test results the gate kept for the commit. The two allowances are there because `patches-bundle.json` still names the previous release until step 8, and the description that quotes the test counts is written in step 8 too.
5. Run `scripts/release/patch-all-builds.ps1 -OutDir <a scratch folder> -FromGate` to try the bundle on every Instagram build in the fixture folder, not only the declared ones. Each build gets a line with the patches it applied and missed and the CLI's warnings. A build kept as a bundle is patched from the bundle, and one kept only as its base split says so. A declared build that misses a patch fails the run. An older or forced build that misses some doesn't, unless you add `-RequireAll`.
6. Write the notes with `py -3.13 -I scripts/release/release_notes.py --version <version> --validation <file> --out <file> --description-out <file>`. They're laid out for Morphe Manager, which draws a release's notes as a New card and a Fixes card of short bullets: the version heading with its compare link to the previous tag and the section's date, then Features, Bug Fixes and Improvements with every bullet of the CHANGELOG section exactly once, then a last `### Validation` section holding one sentence. There's no intro, install list or requirements, since the README has those. It refuses a bullet outside a type heading, an unknown heading, a commit link, an image and a dash. A leftover `**Instagram:**` label never reaches either text. `--out` writes the text for the GitHub release, which leaves the Tooling bullets out, and `--description-out` writes Manager's text as a JSON string for the description in `patches-bundle.json`. `py -3.13 -I scripts/release/count_tests.py --gate --description` prints the validation sentence from the gate's test results for the commit you're on, and the validation file holds just that line.
7. Walk the whole app first. Patch Instagram from `patches/build/release/patches-<version>.mpp`, install it on a release phone or an emulator, and go through every HushGram settings page and every patched screen. The walk writes `walk-receipt.json` (see `scripts/walk-receipt.ps1`), and a release can't go public without a full PASS with no crash for that exact bundle. Then run `scripts/release/publish-release.ps1 -Version <version> -Notes <the notes from step 6> -Walk <walk-receipt.json>` from the source commit. It checks the walk and the four files (`patches-<version>.mpp`, `patches-<version>.cdx.json`, the receipt and `SHA256SUMS.txt`), and only then publishes the GitHub release `v<version>` on that commit with those notes and files.
8. The index commit. `patches-bundle.json` points at the published bundle. Its description is the notes from step 6, so it opens with the version heading and ends with the sentence "Validation: N runtime tests passed locally. All N patch tests passed too." Set the GitHub repository description to name the version, patch count and Instagram build, which the bundle description no longer carries (`gh repo edit --description`). The README's latest-release sentence becomes "The latest release is [v<version>](<release page>), with N patches." and keeps the Morphe add-source link. Before pushing, run `scripts/validate-release-facts.ps1 -FromGate` again, this time with no allowances: the index names this release now, and a release clone has no test results of its own, so `-FromGate` reads the gate's. Push it with `HUSHGRAM_ALLOW_RELEASE=1` set. When the push changes nothing but those index lines on top of a commit the gate passed, the hook doesn't build or test again. It reads the gate's kept results and receipt, then downloads what the release published, holds every file to `SHA256SUMS.txt` and the receipt, compares the bundle with the one the gate built byte for byte, holds the description's counts to the gate's test results, reads the GitHub description and asks OSV again. It also wants a source census from the last 14 days, so run `scripts/audit-instagram-sources.ps1` first if the ledger's is older. `scripts/release/preflight.ps1 -Version <version>` says so before any of this starts. A push that changes anything else gets the whole gate.

If the gate's run is gone (the cache was cleared, or the source commit was pushed from another machine), build in a clean checkout of the source commit with `./gradlew :extensions:instagram:testDebugUnitTest :patches:test :patches:generatePatchesList :patches:buildAndroid` and `HUSHGRAM_FIXTURE_DIR` set, then run steps 3 to 8 there without `-FromGate`. The index push then has to come from that same checkout, so the receipt, the bundle and the test results are still there.

`scripts/test-release-tooling.ps1` covers all of this without a network or a phone, running the hook's own checks. The index push's check runs against stand-ins for GitHub, Morphe and OSV, and the check other gated pushes get runs with its network lookups left out. The hook runs it on a release push, or with `HUSHGRAM_FULL_GATE=1`, when one of these scripts or a file they read changes.

## Settings for your machine

Nothing in the repository points at a folder or a phone on anybody's machine. These variables do that instead, and none of them has a default:

- `HUSHGRAM_FIXTURE_DIR` is the folder holding the Instagram builds the fixture tests and scripts read. They're hundreds of megabytes each, so they aren't in the repository.
- `HUSHGRAM_DESKTOP_JAR` is the Morphe desktop CLI jar. `HUSHGRAM_WORKDIR` or a jar under `build/morphe-tools` works too.
- `HUSHGRAM_DEVICE_SERIAL` is the adb serial of a test phone for `scripts/patch-for-device.ps1`. Keep your own phone out of it: a re-signed Instagram can't install over the Play Store copy without uninstalling it, which signs you out.

## Source notices

Keep every existing copyright, license, author credit and source-origin notice when you modify or move a file, and don't remove a notice unless the code it covers is gone from the file. Most of this code came from Hushfacebook and, before it, from Morphe and ReVanced, all GPL-3.0. In this ecosystem a missing notice has already ended in DMCA takedowns more than once.

New source written for this project may use:

```text
/*
 * Copyright <year> HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
```

Code taken from another project keeps its notices and gets a `Forked from:` line with the file's URL at the commit it came from. Record it in `provenance.json` too. A rule naming a single file wins over the folder rule around it. `ProvenanceTest` fails when a shipped file matches no rule or two, when a rule names an upstream that NOTICE doesn't, or when a file's header doesn't link a repository of its rule. A script in `scripts/` that came from another project is named in its rule one file at a time, and its header (the help block, the leading comments or the docstring) is held to the same check.

Code can only come from a source that `sources/instagram-sources.json` lists as adopted. That takes the commit the code came from, a licence that works with GPL-3.0, the source in NOTICE and its rule in `provenance.json`. `scripts/test-instagram-sources.ps1` refuses the ledger without any of them. A source the ledger calls behavior-only is never copied from, only read for what it does. When you find a new source, run `scripts/audit-instagram-sources.ps1`, which reports what moved since the last census.
