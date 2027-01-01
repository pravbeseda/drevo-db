# AGENTS.md

`drevo-db` builds the offline databases of the Orthodox encyclopedia "Древо" from the site's export. It is the
producer of the database format; the Android app and the iOS app only read it. Its own code and docs are English;
`make.sh` and the export are in Russian.

## Related repositories

All checked out side by side under `~/Work/drevo/`.

| Repository | Role |
|---|---|
| `drevo-yii` | The site (legacy PHP) and the backend |
| `drevo-web` | The new web front end (Angular) |
| `drevo-db` | This repository: export → `main` + `patch` SQLite databases |
| `drevo-android` | Android reader; ships the databases as OBB expansion files, its `release-prepare.sh` takes them from the GitHub Releases here |
| `drevo-ios` | iOS reader, planned; bundles the same two files |

## Pipeline

`.github/workflows/build-database.yml` builds and publishes a `patch` on the 1st of every month by running `make.sh`
with its questions answered; a `full` build is started by hand, there or locally. `build-due.sh` holds a scheduled run
back until the site has the month's export (by its `Last-Modified`) and once the month has a release; a run on the 1st
leaves a missing export to the next one, the run on the 2nd fails. Pull `main` before a local build: the workflow
commits `build-history.txt` there.

`./make.sh [patch|full]` runs `DB/download.sh` (fetches `https://drevo-info.ru/drevo2.tar.gz` and unpacks it into
`DB/drevo.txt` and `DB/stat.txt`; what produces that archive on the server is not recorded here),
builds the generator with Gradle and runs it from the repository root — it reads and writes `./DB/` relative to the
working directory. Each database is named after its build date, `YYMMDD`: `patch` writes
`DB/patch.<YYMMDD>.ru.drevoinfo.obb` against the newest `main`; `full` writes a new `main` and `patch` pair under the
same date. A second build on the same day is refused before the download, by the files in `DB/` or the line in
`build-history.txt`; a rebuild deletes both. Before a `patch`, `fetch-main.sh` downloads the newest published `main`
unless `DB/` has it, so a `full` build made elsewhere is never patched against an older `main`. `MakeScriptTest` runs
`make.sh` with fakes for the downloads, Gradle, the generator and `publish.sh`; `FetchMainScriptTest` and
`BuildDueScriptTest` cover the other two scripts. `DB/` is git-ignored except `download.sh`.

`make.sh` ends with `publish.sh`, which can also be run on its own from the repository root. It publishes the
newest pair as the GitHub Release `db-<main>-<patch>` after a confirmation, with `patch`, `stat.txt` and
`SHA256SUMS`. The notes carry the `Count:` line and the steps that follow in `drevo-android`, a reminder for the
maintainer. `main` (~320 MB) is attached only when no earlier release holds it, and the notes name the one that does.
`SHA256SUMS` always covers both databases. The script refuses a pair that `build-history.txt` does not record and a
release that is already published; a draft left by an interrupted run does not stop it, and a tag left behind by a
deleted release is reused. `PublishScriptTest` runs it against a fake `gh` and `git`.

`build-history.txt` is a log, not test output: `make.sh` appends the `Count:` line and the patch size after every
build, and the maintainer reads the patch's growth there to decide when to rebuild `main` with `full`. After a
release `publish.sh` commits the changed log straight to `main` with `--no-verify`, pulls with rebase and pushes —
the one deliberate exception to the hook. On any other branch it leaves the commit to the maintainer.

The format both clients read is defined in `docs/format.md`.

## Build & test

JDK 21, and `jq` for the script tests (macOS 15+ and the CI runner ship it). Versions live in
`gradle/libs.versions.toml` alone, and Renovate (`renovate.json5`) updates them. An update that changes what the
generator writes fails `FixturesTest`, so a green Renovate PR is safe to automerge.

```bash
./gradlew build            # compile, unit tests, spotlessCheck — what CI runs
./gradlew spotlessApply    # format; ktlint style comes from .editorconfig, shared with drevo-android
./gradlew generateFixtures # rebuild fixtures/ after an intended change to the output
git config core.hooksPath .githooks   # once per checkout: refuses commits on main, runs spotlessCheck
```

New code is Kotlin. Logic lives in plain classes without JDBC and is written test-first with plain JUnit 4
(`org.junit.Assert`, no mocking library); `Generator.kt` holds the JDBC wiring, `Main.kt`
the command line, and `Fixtures.kt` builds `fixtures/` on top of `Generator`.

## Changing what the generator writes

Both clients read these files, so a change to what the generator writes is a change to `docs/format.md`, made in the
same pull request. `FixturesTest` compares `fixtures/` with a fresh build, its schema, rows and header fields alike:
an intended change runs `./gradlew generateFixtures` and commits the diff, which is what reviewers and both clients
see. The fixtures hold a handful of articles, so a change to parsing is also checked against the real export: build a
patch before and after the change in a scratch directory (a `DB/` holding a symlink to `DB/drevo.txt` and a copy of the
newest `main`, then `build/install/drevo-db/bin/drevo-db patch <main> 900` from there) and compare
`sqlite3 <file> .dump` of the two. Compare dumps, never file bytes: the page layout changes with every `sqlite-jdbc`
version. A difference is either the intended change or a bug.

Trim with `javaTrim()`, not Kotlin's `trim()`: the original generator used Java's `String.trim()`, which keeps a
no-break space that Kotlin's would strip, and the stored titles and texts depend on it.
