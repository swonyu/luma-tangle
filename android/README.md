# Luma Tangle for Android

An offline, framework-native counterpart of the authored Luma Tangle puzzle
campaign. The Android project is independent of the iOS project and does not
modify its source, build outputs, signing configuration, or device state.

## Project

- All 36 authored puzzles and four chapters, with independent crossing beams,
  linked turns, stars, free hints, undo, restart and progress tracking.
- Resolution-independent vector artwork and native controls. Each board cell
  has a spoken description; controls use at least 48 dp targets. Text wraps and
  pages scroll at enlarged system font sizes and in either orientation.
- Local versioned, checksummed saves, an atomic replacement protocol, a rolling
  backup, preserved recovery originals, and an explicit recovery choice.
- No network permission, remote service, account, advertising SDK or live ad
  request. The optional local cosmetic mock is debug-only and opt-in.

`app/src/main/java/com/saleh/lumatangle/core` contains the platform-independent
engine, catalog, persistence, and mock reward state machine. The presentation
uses Android framework views; no third-party runtime dependency is required.

## Build with installed tools

Requirements: Android SDK platform 36, build-tools 36.0.0, and a JDK capable of
compiling Java 17. The scripts do not download tools or accept licenses.

```sh
python3 tools/build_sdk.py \
  --sdk /path/to/android-sdk \
  --jdk /path/to/jdk \
  --output /path/to/new-isolated-output \
  --variant debug
```

Every output path must be new. The driver runs the host test suites, compiles
resources and Java, creates dex, aligns the APK, and signs a local preview. It
records source hashes, tool results, and artifact hashes in the output folder.
Keep outputs outside this source directory.

For compatible preview updates, pass `--debug-keystore` with the first build's
`preview-only.jks`. That key is for local testing only and must remain outside
the repository. Omitting it creates a new local key, which cannot update an
installation signed with the previous key without reinstalling.

`--variant release` produces an **unsigned APK**, not a store submission.
`--tests-only` runs just the host suites with the JDK. Omit `--sdk` for this
mode. In `build-evidence.json`, the SDK and variant are null and there is no
`apk` entry. The [host command](../README.md#host-verification-on-macos) runs
from the repository root.

To check both kinds of build evidence, set `JAVA_HOME` to the JDK and
`ANDROID_HOME` to the SDK and run `python3 tests/test_build_sdk.py` from
`android/`. The unsigned APK check is skipped if `ANDROID_HOME` is unset.

A conventional Gradle configuration is
also supplied with Android Gradle Plugin 8.13.2 and Gradle 8.13 compatibility;
no Gradle wrapper or downloaded dependency cache is bundled. Validation through
the SDK driver does not establish that the Gradle path has been run.

Debug application ID: `com.saleh.lumatangle.preview`.
Release application ID: `com.saleh.lumatangle`.
Compile/target SDK: 36. Minimum SDK: 26.

## Verification

The host suites cover puzzle rules, all authored solutions, deterministic stress
states, save validation/recovery, and the release-disabled cosmetic mock.
`SwiftParityTests` compares the port against the generated fixture produced by
the unchanged Swift engine. See `SOURCE_PROVENANCE.md`.

The dependency-free native instrumentation runner and instructions are under
`tests/android`. Build it against a passed debug output and the same preview key:

```sh
python3 tools/build_instrumentation.py \
  --sdk /path/to/android-sdk \
  --jdk /path/to/jdk \
  --app-build /path/to/passed-debug-output \
  --debug-keystore /path/to/preview-only.jks \
  --output /path/to/new-test-output
```

Native acceptance intentionally uses a disposable preview installation and
explicit reset flags. Source files never contain a real user's save. Automated
view and emulator checks do not establish physical touch, TalkBack usability,
power-loss durability, performance, thermal behavior or release readiness.

## Optional cosmetic preview

In a debug build only, the `enableRewardedPreview=true` launch extra exposes a
clearly labeled local simulation. No ad is fetched or served. A valid simulated
earned callback can unlock an outline; puzzles and hints never depend on it.
Release builds reject this flow. Actual advertising requires separate SDK,
privacy, consent, account and store review before integration or activation.

## Repository handoff

This folder is intended as an `android/` addition to the existing Luma Tangle
repository through its sole repository coordinator. Preserve the established
iOS files and append source commits. Do not commit keystores, build artifacts,
emulator state, user saves, screenshots, private coordination notes, or private
QA evidence. Native test source and authored reference fixtures are source;
individual run outputs remain separate.
