# Luma Tangle

Rotate channels to light every star and reach the destination. All 36 puzzles across four chapters are open from the start. Play offline on iPhone or Android.

<p align="center">
  <a href="docs/play.jpg"><img src="docs/play.jpg" width="280" alt="A beam from the left stops at a vertical tile. Three stars and the destination are still dark."></a><br>
  <em>Level 19 on the iPhone simulator. Turn the tile beside the source to reach the locked crossing.</em>
</p>

## Run on iPhone

Open [LumenWeave.xcodeproj](LumenWeave.xcodeproj) in Xcode. Run **LumenWeave** on an iPhone simulator with iOS 17 or later. The [XcodeGen project](project.yml) is included.

In **The collection**, open level 19, **Passing through**. Tap the vertical tile just right of the source. The beam crosses the center from left to right. All three stars stay dark. **Undo** restores the vertical tile.

## Source layout

The [iPhone app](App) calls the [Swift game rules](Sources/GameCore). The [Android port](android) has its own Java implementation and a set of recorded Swift results.

### Trace a crossing

If the beam turns at the center, pause where [BoardEngine.trace](Sources/GameCore/BoardEngine.swift) chooses `exits`. A ray entering from the west should leave only to the east, even when the vertical path also carries light.

Tap the locked crossing. The move count and undo history should stay unchanged. [GameModel.turn](App/GameModel.swift) checks `isRotatable` before recording the move.

## Current improvements

**Continue your journey** keeps an unfinished replay open. After a solve, it skips completed puzzles and wraps back to earlier chapters. The [navigation tests](Tests/GameCoreTests/JourneyNavigationTests.swift) cover both cases.

If saving pauses on iPhone, open **Review saved progress**. The app keeps an unreadable original in place if it can’t archive it. Confirming **Reset all progress** erases the original and recovery copies.

## Host verification on macOS

Run `swift test --jobs 2` from the repository root with Swift 6 on macOS 13 or later to check [beam routing](Tests/GameCoreTests/BoardEngineTests.swift), sessions and save recovery.

Run the Android host tests from the same directory with Python 3 and JDK 17 on macOS.

```sh
jdk=$(/usr/libexec/java_home -v 17) &&
out=$(mktemp -d "${TMPDIR:-/tmp}/luma.XXXXXXXX") &&
python3 android/tools/build_sdk.py --jdk "$jdk" --output "$out/checks" --tests-only
```

The Java tests compare 2,865 recorded Swift states. Results go to `$out/checks/build-evidence.json`. No Android SDK is required and no APK is built. See the [Android guide](android/README.md) for packaging and device tests. Keep signing keys outside the repository.

The game uses original vector and procedural art, with no accounts, analytics or purchases. Hints, undo and restarts work offline. The reward mock is disabled in production.

Earlier accessibility checks found issues. VoiceOver, TalkBack, layouts, haptics and performance still need device testing.
