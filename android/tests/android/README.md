# Luma Android native acceptance runner

The runner is `com.saleh.lumatangle.tests.LumaInstrumentation`; the test package is
`com.saleh.lumatangle.preview.tests` and the target is
`com.saleh.lumatangle.preview`. It refuses the release build. The manifest is
`tests/android/AndroidManifest.xml`. It uses framework Android APIs only and is
compatible with API 26 and newer. Compile against the Android SDK plus the
**same preview app classes** (including generated `BuildConfig` and core classes).
Dex the runner classes only into the test APK; the target app supplies its own
classes at instrumentation runtime. Sign both APKs with the same preview key.

## Running on a disposable preview

These tests play and deliberately reset the app through its native UI. Use only
the dedicated preview app on an isolated emulator or a device whose preview data
is approved for replacement. Normal scopes require the explicit argument
`resetBefore=true`; there is no silent fixture injection. The runner does not
change global settings, call adb, clear application data, or write progress files.

Example commands use the caller's already selected adb server/device:

```sh
adb shell am instrument -w -r \
  -e scope smoke -e resetBefore true -e runId smoke_001 \
  com.saleh.lumatangle.preview.tests/com.saleh.lumatangle.tests.LumaInstrumentation

adb shell am instrument -w -r \
  -e scope campaign -e resetBefore true -e runId campaign_001 \
  com.saleh.lumatangle.preview.tests/com.saleh.lumatangle.tests.LumaInstrumentation

adb shell am instrument -w -r \
  -e scope accessibility -e resetBefore true -e expectedFontScale 2.0 \
  -e runId accessibility_2x_001 \
  com.saleh.lumatangle.preview.tests/com.saleh.lumatangle.tests.LumaInstrumentation

adb shell am instrument -w -r \
  -e scope input -e resetBefore true -e runId input_001 \
  com.saleh.lumatangle.preview.tests/com.saleh.lumatangle.tests.LumaInstrumentation
```

Use a new `runId` each time; existing evidence directories are never overwritten.
The optional `sourceDigest` string is recorded as a caller-supplied identifier,
not asserted to be independently verified by the runner. Apply and verify any
font-scale/device configuration externally before the accessibility scope. The
runner asserts the actual application `Configuration.fontScale` and fails on a
mismatch. Its internal budget is 270 seconds; the caller should also enforce an
external timeout in case the Android framework or app is unresponsive.

Status-text comparisons normalize nonbreaking spaces between a turn/hint count
and its noun to ordinary spaces. Native text-layout audits and screenshots retain
the actual displayed spacing and wrapping; no gameplay value is normalized.

| Scope | Actual checks |
| --- | --- |
| `smoke` | Launch and native reset confirmation; help dialog; native channel turn/undo; free hint; settings; portrait/landscape recreation; Activity finish/relaunch with disk readback; cancel/confirm restart; native labels, target bounds and text layouts. |
| `campaign` | All 36 lights solved using the visible Free hint button and completion/Next light controls; every completion decoded from the saved file; final collection and Activity relaunch; screenshots and layout audits at representative lights. |
| `accessibility` | Smoke flow plus the actual enlarged-font check, full collection layout, final 6×6 board, first/last cell reachability, portrait/landscape, settings and help dialog. |
| `input` | Synthetic pointer down/up and swipe events through Android input dispatch; actual reset/dialog choices, channel turn/undo, hint, cancelled/confirmed restart, keyboard Tab traversal/Enter, native switch, and final collection/board reachability. A fresh last-row hit after final-board landscape resize is checked against exact saved rotations, then verified again in portrait. |

### Synthetic emulator input scope

The separate `input` scope uses `UiAutomation.injectInputEvent` with touchscreen
source and finger pointer type. Every tap uses freshly measured visible native
bounds in screen coordinates. Native clipping is read in root coordinates and
translated using the root's actual screen location. Dialog bounds are read from
accessibility nodes; no accessibility click action is performed in this scope.
Offscreen controls are reached using injected swipes, and the actual native
scroll offset must change. There is no `performClick`, direct `requestFocus`,
`requestRectangleOnScreen`, or `scrollTo` shortcut in the input flow.

Before each original native-view pointer tap, a bounded settling check requires
unchanged target bounds/readiness and ScrollView ancestor bounds, scroll offsets,
content extent, and layout state, together with identical compositor frames
spanning at least 500 ms (minimum three frames; six-second maximum). It rechecks
native geometry immediately before the single tap. Changed geometry or failure
to settle fails the test; there is no tap retry or callback fallback. This
observes post-scroll rest, including visual effects that scroll offsets alone
can miss, without claiming a proven cause for an earlier missed tap. Attempts
are retained in `inputTargetSettling` and `input-target-NNN-settling.json`.

The keyboard portion injects Tab pairs until a rotatable cell has real keyboard
focus, then injects Enter and checks the exact expected saved rotations. Failure
to reach or activate a usable cell is reported as a failure, not a skipped pass.
The first and final board cells are checked for visible reachability; horizontal
overflow is recorded when required by the actual device configuration. The
collection's final light must begin offscreen so that this phone test establishes
scroll reachability. Use the existing callback scopes for other form factors if
that prerequisite does not hold; do not reinterpret this prerequisite failure as
an application defect.

The report adds `inputConfiguration` and `injectedInputEvents`: measured target
bounds, tap/swipe coordinates, event times, injection results, before/after
scroll positions, and keyboard focus. Screenshots record launch, channel changes,
keyboard focus, final collection/board reachability, and dialog state. Input is
aborted if the foreground window is not owned by the preview app. These are
**synthetic emulator inputs**, not physical touchscreen/hardware-keyboard tests,
TalkBack tests, animation-quality approval, or frame-time measurements. The
existing callback scopes retain their original method and assertions.

Primary Android API references:

- [UiAutomation.injectInputEvent](https://developer.android.com/reference/android/app/UiAutomation#injectInputEvent(android.view.InputEvent,boolean))
- [MotionEvent.obtain](https://developer.android.com/reference/android/view/MotionEvent)
- [View bounds and screen-coordinate APIs](https://developer.android.com/reference/android/view/View)
- [Instrumentation input and thread behavior](https://developer.android.com/reference/android/app/Instrumentation)

## Seeded recovery and held-state rotation

The caller may prepare a clearly identified corrupt-save fixture **outside the
runner** on the disposable preview before launch. This mode assumes a fresh
fallback state, a corrupt `files/luma-progress/progress.bin`, and no earlier
recovery archive or valid backup. Preserve the seeded bytes and preparation log
as evidence. Do not use a real user's save.

```sh
adb shell am instrument -w -r \
  -e scope smoke -e recoveryExpected true -e resetBefore false \
  -e runId recovery_rotation_001 \
  com.saleh.lumatangle.preview.tests/com.saleh.lumatangle.tests.LumaInstrumentation
```

The runner checks that the recovery banner appears, plays a native hint without
replacing the original save, rotates both ways, compares displayed counts and
every cell description, and verifies the original bytes remain unchanged. It
then explicitly chooses **Use this progress as a new save → Use progress** and
verifies that the selected held state is saved and the original recovery archive
is byte-for-byte identical. The runner never injects its own progress fixture.

## Evidence and interpretation

Every run writes under the target app's private files directory:

```text
files/instrumentation-evidence/<runId>/
  report.json
  *.png
  *-capture-stability.json
  *-board-framing.json
  input-target-*-settling.json
  *-native-layout.json
  *-accessibility-nodes.json
```

The finish bundle reports `passed`, `failed`, `actions`, `scope`, and the absolute
report path. `report.json` records checks, timing, model/OS/fingerprint, actual
font configuration, screenshots with SHA-256 and dimensions, native layout
details, and the number of campaign lights completed in that run. A failure
records the failed condition and attempts a diagnostic screenshot. Preserve the
entire directory using the coordinator's existing evidence-transfer mechanism;
for a debug app, `adb exec-out run-as com.saleh.lumatangle.preview cat <relative
file>` can read a specific file without changing app data.

### Settled screenshot evidence

Every screenshot now samples the actual compositor through
`UiAutomation.takeScreenshot()` until at least three consecutive full bitmaps
match via `Bitmap.sameAs` **and** their stable span reaches 500 ms. Sampling waits
approximately 100 ms between attempts and has a six-second budget, limited
further by the run's remaining 270-second budget. An app-main-thread idle receipt
alone is not used as proof that the system rotation animation has finished.
System animations and device settings are not changed.

Each sample records native geometry before and after capture: configured and
requested orientation, display rotation and ID, rotation-adjusted real display
dimensions, and laid-out Activity decor dimensions. Those readings must agree,
the bitmap must match the full default-display dimensions, and its aspect must
match the configured/requested orientation. A geometry change, pixel difference,
or unavailable frame resets the consecutive-match sequence. Comparisons run on
the instrumentation thread. The six-second deadline is checked after platform
calls and comparisons too, so a late result cannot be accepted as within-budget;
the caller's external timeout remains necessary if an Android platform call hangs.

`report.json` includes `captureStability`, and each capture has a
`<name>-capture-stability.json` sidecar containing every attempt, before/after
geometry, comparison result, timing, consecutive-frame count, and elapsed stable
span. A timeout or capture/encoding exception records a failed check and explicit
error; no unsettled image is promoted to an accepted PNG. A failed diagnostic
capture also retains its own failure record. Existing screenshot and stability
files are never overwritten.

This dimension gate is designed for the current full-screen phone emulator on
the default display. Partitioned, secondary-display, or freeform-window evidence
needs an appropriate dimension policy before use. Identical pixels establish a
stable observation window; they do not establish correct artwork, a good
animation, or good frame times. New stable screenshots still require visual
review. Older evidence retains the capture behavior of its original runner and
must not be retrospectively relabeled as settled.

API references: [Bitmap.sameAs](https://developer.android.com/reference/android/graphics/Bitmap#sameAs(android.graphics.Bitmap)),
[UiAutomation.takeScreenshot](https://developer.android.com/reference/android/app/UiAutomation#takeScreenshot()),
and [Display.getRealSize](https://developer.android.com/reference/android/view/Display#getRealSize(android.graphics.Point)).

Actions in `smoke`, `campaign`, and `accessibility` are precisely labeled: ordinary native controls use `View.performClick`
after scrolling them into a usable visible region; dialog controls use
`AccessibilityNodeInfo.ACTION_CLICK`. This verifies actual application callbacks
and native controls, **not touch hit testing or TalkBack operation**. The separate
`input` scope adds synthetic Android input dispatch and measured hit locations;
physical touch remains unverified.
Saved-state checks only read and decode app-produced bytes.

The native layout audit checks measured 48 dp minimum control bounds, labels,
TextView layout/ellipsis/clipping, and overlapping sibling text/control regions.
At large font scales, it explicitly requires the game’s native Collection and
Settings button layouts to each have one line; visible mid-word wrapping fails.
It also records actual board-grid height, every cell's dimensions, orientation,
and the ancestor vertical ScrollView's content viewport (padding removed and
clipped to its visible bounds; system insets are not subtracted twice). In
landscape, an oversized grid fails unless every cell height is already at the
48 dp minimum, allowing one physical pixel for rounding. This is an independent
measured invariant, not a reproduction of the board's sizing formula. Geometry
must settle across at least 150 ms before measurement, within a two-second bound.

The existing `smoke` flow exercises the 5×5 board; `accessibility` also exercises
the final 6×6 board with externally configured enlarged text. Their landscape
screenshots, and recovery's landscape screenshot, align the grid top to the
measured viewport and require the complete grid to be visible whenever it fits.
`*-board-framing.json` records the result; legitimate minimum-size overflow is
explicitly identified. This evidence-only programmatic framing is confined to
callback scopes. The `input` scope keeps injected scrolling and pointer events,
including its new landscape last-row tap after fresh layout measurement.

The audit allows intentional vertical scrolling and horizontal board scrolling. Dialog
checks cover accessibility-node labels and visible target bounds. Screenshots
still need visual review: these checks do not establish text/path contrast,
color-independent readability, focus order, full accessibility certification,
or visual polish. Activity relaunch is not process-death recovery. No frame-time,
thermal, battery, physical-device, store, or release acceptance is asserted by
this runner.
