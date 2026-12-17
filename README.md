# Luma Tangle

An original offline light-routing puzzle collection for iPhone and Android.
Rotate channels to connect the source, illuminate every star, and reach the
destination. All 36 authored constellations across four chapters remain open;
hints, undo, restart, saved sessions and accessibility never depend on ads.

This repository contains development source. The game runs offline without service keys.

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

The Android host tests need a JDK that can compile Java 17. They run without
the Android SDK and produce no APK.

```sh
python3 android/tools/build_sdk.py \
  --jdk /path/to/jdk \
  --output /path/to/new-isolated-output \
  --tests-only
```

The current Java port passes the authored Swift comparison fixture. A fresh
export from the hardened Swift engine still matches all 2,865 recorded states
byte for byte. This establishes core behavior for those states, not native UI
or physical-device parity. See `android/README.md` for package and instrumentation
commands. Use fresh output folders and keep signing keys outside this repository.

## Run on iPhone

Open [LumenWeave.xcodeproj](LumenWeave.xcodeproj) in Xcode. Choose the **LumenWeave** scheme and select an iPhone simulator running iOS 17 or later. The [project definition](project.yml) is included for XcodeGen.

The app supports portrait and landscape. Earlier accessibility checks found issues. Current VoiceOver and TalkBack behavior, small and large layouts, haptics and sustained performance still need device testing.
