# Luma Tangle

An original offline light-routing puzzle collection for iPhone and Android.
Rotate channels to connect the source, illuminate every star, and reach the
destination. All 36 authored constellations across four chapters remain open;
hints, undo, restart, saved sessions and accessibility never depend on ads.

This is a private development source checkpoint. It is not a released or fully
accepted app. Private QA evidence, preview keys, credentials, build output and
device state stay outside the repository. Original projects remain preserved.

## Source layout

- `App`, `Sources`, `AppTests`, `Tests`, `UITests`: native iPhone app, deterministic
  Swift core, real session/persistence model and tests.
- `android`: the existing framework-native Android counterpart, host tests,
  instrumentation source and a generated Swift comparison fixture.
- `scripts`: bounded, ownership-aware iPhone build/QA helpers and original asset
  generation. A helper is not a grant to acquire a shared build slot.

Gameplay uses original vector/procedural artwork. There are no player accounts,
backend, analytics or purchases in the current apps. Optional reward work is a
local mock, disabled in production; it is not live advertising or monetization.

## Current improvements

Continue retains an unfinished replay and advances to the next unfinished
constellation after a solved puzzle, wrapping through earlier chapters. When the
whole collection is complete, the iPhone home action opens the collection.
Rotation arithmetic handles extreme values without overflow, malformed board
shapes fail closed, and no-op turns leave moves, hints, undo and saved data alone.

The iPhone recovery flow preserves distinct unreadable originals and avoids
storing duplicates. If the bounded archive cannot safely keep another original,
ordinary saving pauses and a Review saved progress action explains the state.
Only the explicit Reset all progress confirmation erases the retained copies.

## Host verification on macOS

The Swift package compiles the same `App/GameModel.swift` used by the iPhone app.
Its tests execute local save/reload, all-level progression, replay and recovery;
UIKit announcements, haptics and native rendering require separate acceptance.
With the existing Swift toolchain:

```sh
swift test --jobs 2
```

Android host verification uses an installed Java SDK and requires no downloads:

```sh
python3 android/tools/build_sdk.py \
  --sdk /path/to/android-sdk \
  --jdk /path/to/jdk \
  --output /path/to/new-isolated-output \
  --tests-only
```

The current Java port passes the authored Swift comparison fixture. A fresh
export from the hardened Swift engine still matches all 2,865 recorded states
byte for byte. This establishes core behavior for those states, not native UI
or physical-device parity. See `android/README.md` for package and instrumentation
commands. Use fresh output folders and keep signing keys outside this repository.

## Native iPhone build and remaining acceptance

Open `LumenWeave.xcodeproj`; `project.yml` is its XcodeGen source. The current
project targets iPhone on iOS 17 and later, in portrait and landscape, with signing
unconfigured. Use the shared native coordinator's agreed slot before heavy work:

```sh
scripts/with-ios-lock.sh xcodebuild \
  -project LumenWeave.xcodeproj -scheme LumenWeave \
  -destination 'generic/platform=iOS Simulator' \
  -derivedDataPath /path/to/new-isolated-DerivedData \
  CODE_SIGNING_ALLOWED=NO build
```

The wrapper never waits for or removes another owner's lock, bounds its own
work and only cleans up verified owned resources. No native command is queued
by this source checkout. Historical native accessibility failures, exact-current
compact/large layout checks, device sound/haptics, VoiceOver/TalkBack, sustained
performance and release-binary acceptance remain distinct from host tests.

Publisher identity, approved public support/privacy destinations, name/rights,
signing, distribution and store review remain with the release coordinator.
No upload or publication is performed by these source changes.
