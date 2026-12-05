# AGENTS.md

Guidance for contributors and coding agents working on MoonCast.

## Project

MoonCast is an AirPlay receiver for Android TV. The repository has four modules:

| Module | Contents |
|---|---|
| `core` | Protocol, session and media logic in pure Java 17. No Android dependencies. |
| `harness` | JVM receiver and end-to-end fixtures built on `core`. |
| `app` | The Android TV application. |
| `bench` | Local emulator and interoperability tooling. |

## Prerequisites

- JDK 17 through 24
- Python 3
- Android SDK Platform 35 and Build-Tools 35

## Verification

Run this before submitting any change:

```sh
python3 -m unittest discover -s bench -p 'test_*.py' -v
./gradlew :core:test :harness:test :app:assembleDebug :app:testDebugUnitTest
```

Run this before publishing a build:

```sh
python3 -m unittest discover -s bench -p 'test_*.py' -v
./gradlew :core:test :harness:test :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:lintRelease :app:assembleRelease :app:bundleRelease
```

Report any failing or skipped step with its output.

## Changes

- Keep changes narrow. Fix one independently reviewable defect per commit.
- Every bug fix needs a regression test at the layer where the defect occurs. A protocol defect is covered in `core`, for instance, and an Android one in `app`.
- Fix root causes and avoid broad rewrites or speculative changes.
- Do not add commit trailers unless a contribution genuinely requires attribution.
- Write comments, commit messages and documentation about the code as published: what it does and why. Leave out personal names and any context or history that is not in this repository.

## Architecture

- Preserve module boundaries. `core` stays free of Android APIs, and platform-specific behavior stays in `app`.
- A fix for one platform must not silently change behavior on another.
- `core` and `harness` must remain compatible with Java 17, in both language features and library APIs.
- Keep API, protocol, advertised capabilities and documentation in agreement. Advertise only behavior that is implemented and tested.

## Media invariants

- Never discard a compressed screen frame before it is decoded. Rendering may drop late output, but decoding must not break the reference chain.
- Audio and video are scheduled from sender timestamps with the same common delay. Do not give either stream its own offset.

## Compatibility and cryptographic material

- Changes to generated compatibility data or cryptographic interoperability material require a dedicated review and test vectors.
- Document what each such artifact does and how it is verified. Never present one as opaque or unexplained.
- Do not include private provenance.

## Testing against devices

- Native and interoperability behavior needs evidence from an appropriate environment. A passing JVM test does not prove Android or sender behavior.
- Ordinary tests must not write to real televisions. Use dedicated emulators or the local benches in `bench`.

## Confidentiality

- Keep secrets, credentials, local paths, device addresses and private logs out of source, tests and reports.
- Supply local configuration through the documented environment variables and example files.

## Build and dependencies

- Always build with the Gradle wrapper (`./gradlew`).
- When dependencies change, update the dependency locks and verification metadata in the same commit.
- Do not weaken or bypass dependency verification.
