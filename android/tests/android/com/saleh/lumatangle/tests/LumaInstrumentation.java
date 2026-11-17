package com.saleh.lumatangle.tests;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Layout;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.saleh.lumatangle.BuildConfig;
import com.saleh.lumatangle.core.BoardEngine;
import com.saleh.lumatangle.core.LevelCatalog;
import com.saleh.lumatangle.core.ProgressState;
import com.saleh.lumatangle.core.SaveCodec;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Dependency-free native-view acceptance runner for the disposable Android preview.
 * Callback scopes use native view actions; input scope injects synthetic pointer/keys.
 * Never sets application progress directly. Not physical touch, TalkBack, or performance QA.
 */
public final class LumaInstrumentation extends Instrumentation {
    private static final String TARGET = "com.saleh.lumatangle.preview";
    private static final String ACTIVITY = "com.saleh.lumatangle.MainActivity";
    private volatile Activity current;
    private Bundle arguments;
    private UiAutomation automation;
    private File evidence;
    private long started;
    private long deadline;
    private int passed;
    private int failed;
    private int actions;
    private int lightsCompleted;
    private final JSONArray checks = new JSONArray();
    private final JSONArray screenshots = new JSONArray();
    private final JSONArray captureStability = new JSONArray();
    private final JSONArray landscapeBoardFraming = new JSONArray();
    private final JSONArray audits = new JSONArray();
    private final JSONArray inputEvents = new JSONArray();
    private final JSONArray inputTargetSettling = new JSONArray();
    private final JSONObject report = new JSONObject();
    private String scope;
    private String failure;

    @Override public void onCreate(Bundle args) {
        arguments = args == null ? new Bundle() : new Bundle(args);
        super.onCreate(args);
        start();
    }

    @Override public void callActivityOnResume(Activity activity) {
        super.callActivityOnResume(activity);
        if (ACTIVITY.equals(activity.getClass().getName())) current = activity;
    }

    @Override public void callActivityOnDestroy(Activity activity) {
        super.callActivityOnDestroy(activity);
        if (current == activity) current = null;
    }

    @Override public void onStart() {
        super.onStart();
        started = SystemClock.uptimeMillis();
        deadline = started + 270_000;
        scope = arguments.getString("scope", "smoke");
        try {
            if (!Arrays.asList("smoke", "campaign", "accessibility", "input").contains(scope)) {
                throw new IllegalArgumentException("scope must be smoke, campaign, accessibility, or input");
            }
            if (!TARGET.equals(getTargetContext().getPackageName()) || !BuildConfig.DEBUG
                    || !TARGET.equals(BuildConfig.APPLICATION_ID)) {
                throw new IllegalStateException("Native QA may target only the debug preview package");
            }
            String run = arguments.getString("runId", timestamp());
            if (!run.matches("[A-Za-z0-9_-]{1,90}")) throw new IllegalArgumentException("Invalid evidence runId");
            evidence = new File(new File(getTargetContext().getFilesDir(), "instrumentation-evidence"), run);
            if (evidence.exists() || !evidence.mkdirs()) throw new IllegalStateException("Use a new evidence runId");
            automation = getUiAutomation();
            if (automation == null) throw new IllegalStateException("UiAutomation is unavailable");
            report.put("startedAtUtc", timestamp());
            report.put("scope", scope);
            report.put("targetPackage", TARGET);
            report.put("model", Build.MODEL);
            report.put("manufacturer", Build.MANUFACTURER);
            report.put("sdkInt", Build.VERSION.SDK_INT);
            report.put("osRelease", Build.VERSION.RELEASE);
            report.put("osFingerprint", Build.FINGERPRINT);
            report.put("sourceDigestArgument", arguments.getString("sourceDigest", "not supplied"));
            report.put("method", "input".equals(scope)
                    ? "Synthetic emulator pointer/key events through UiAutomation.injectInputEvent; freshly measured screen bounds; actual gesture scrolling; read-only save verification"
                    : "Framework Instrumentation; native View.performClick after reveal, dialog accessibility click, actual UiAutomation screenshots, read-only save verification");
            report.put("limits", "No direct progress writes. Activity recreation/relaunch is not process death. Native view/layout checks are not full accessibility certification or manual TalkBack. No performance, thermal, or physical-device acceptance is asserted.");
            launch();
            report.put("initialFontScale", main(() -> current.getResources().getConfiguration().fontScale));
            report.put("density", main(() -> current.getResources().getDisplayMetrics().density));

            if (Boolean.parseBoolean(arguments.getString("recoveryExpected", "false"))) {
                if (!"smoke".equals(scope)) throw new IllegalArgumentException("recoveryExpected requires smoke scope");
                if (Boolean.parseBoolean(arguments.getString("resetBefore", "false"))) {
                    throw new IllegalArgumentException("Recovery fixture must not be reset before review");
                }
                recoveryRotation();
            } else {
                if (!Boolean.parseBoolean(arguments.getString("resetBefore", "false"))) {
                    throw new IllegalArgumentException("Mutating QA requires resetBefore=true on a disposable preview; reset is performed through the native confirmation UI");
                }
                if ("input".equals(scope)) {
                    inputScenario();
                } else {
                    resetThroughUI();
                    if ("campaign".equals(scope)) campaign();
                    else {
                        if ("accessibility".equals(scope)) {
                            final float wanted = Float.parseFloat(arguments.getString("expectedFontScale", "2.0"));
                            final float actual = main(() -> current.getResources().getConfiguration().fontScale);
                            check("Configured enlarged font is active", Math.abs(actual - wanted) < 0.06f,
                                    "expected=" + wanted + "; actual=" + actual + "; runner does not change global font settings");
                        }
                        smoke();
                        if ("accessibility".equals(scope)) enlargedBoardAndCollection();
                    }
                }
            }
            capture("final");
        } catch (Throwable problem) {
            failure = problem.getClass().getSimpleName() + ": " + String.valueOf(problem.getMessage());
            if (!(problem instanceof CheckFailure)) {
                failed++;
                addCheck("Runner exception", false, failure);
            }
            try { if (evidence != null && automation != null) capture("failure"); } catch (Throwable ignored) { }
        } finally {
            finishReport();
        }
    }

    private void launch() throws Exception {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.setComponent(new ComponentName(TARGET, ACTIVITY));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        current = startActivitySync(intent);
        await("Home screen loaded", () -> findTextStarting("0 / 36 lights complete") != null
                || findTextContaining("lights complete") != null, 10_000);
        stable();
        check("Target activity launched", main(() -> current != null && !current.isFinishing()), ACTIVITY);
    }

    private void resetThroughUI() throws Exception {
        click("Settings");
        click("Reset all progress");
        dialogClick("Start again");
        await("Fresh collection visible", () -> findText("0 / 36 lights complete") != null, 10_000);
        awaitSaved("Fresh native reset persisted", state -> state.totalCompleted() == 0
                && state.selectedLevel == 1 && state.sessions.isEmpty() && !state.auroraFrame);
        check("Reset performed through native confirmation", true, "Settings → Reset all progress → Start again");
    }

    private void smoke() throws Exception {
        auditNative("home-portrait");
        capture("home-portrait");
        click("How to play");
        awaitAXText("Let the light through");
        auditDialog("help-dialog");
        capture("help-dialog");
        dialogClick("Let’s play");
        openLevel(1);
        String initialStats = stats();
        View firstChannel = awaitView(v -> description(v).startsWith("Row ")
                && v.isClickable() && v.isEnabled(), 6_000);
        clickView(firstChannel, "Turn a native channel cell");
        check("Native channel button changes the board", !initialStats.equals(stats()), stats());
        awaitSaved("Native channel turn persisted", s -> s.sessions.containsKey(1)
                && s.sessions.get(1).moves == 1 && s.sessions.get(1).hints == 0);
        click("Undo");
        awaitSaved("Native channel undo persisted", s -> s.sessions.containsKey(1)
                && s.sessions.get(1).moves == 0 && s.sessions.get(1).hints == 0);
        String before = stats();
        click("Free hint");
        check("Hint changes the displayed native game state", !before.equals(stats()), stats());
        awaitSaved("Hint persisted", s -> s.sessions.containsKey(1) && s.sessions.get(1).moves == 1
                && s.sessions.get(1).hints == 1);
        String afterHint = stats();
        List<String> boardBefore = boardDescriptions();
        auditNative("first-light-portrait");
        capture("first-light-portrait");

        orient(Configuration.ORIENTATION_LANDSCAPE);
        check("Rotation preserves displayed turns and hints", afterHint.equals(stats()), stats());
        check("Rotation preserves all native cell descriptions", boardBefore.equals(boardDescriptions()), "Same ordered descriptions after Activity recreation");
        auditNative("first-light-landscape");
        captureLandscapeBoard("first-light-landscape");
        click("Undo");
        awaitSaved("Undo persisted without erasing hint usage", s -> s.sessions.containsKey(1)
                && s.sessions.get(1).moves == 0 && s.sessions.get(1).hints == 1);
        orient(Configuration.ORIENTATION_PORTRAIT);

        click("Settings");
        boolean initial = main(() -> ((Switch) findNative(v -> v instanceof Switch
                && "Brighter paths".equals(text(v)))).isChecked());
        click("Brighter paths");
        check("Native switch changes value", main(() -> ((Switch) findNative(v -> v instanceof Switch
                && "Brighter paths".equals(text(v)))).isChecked()) != initial, "Brighter paths");
        awaitSaved("Setting persisted", s -> s.brighterPaths == !initial);
        auditNative("settings-portrait");
        capture("settings-portrait");
        click("Back");
        String beforeRelaunch = stats();
        List<String> descriptions = boardDescriptions();
        finishAndRelaunch();
        openLevel(1);
        check("Activity relaunch reloads persisted turn/hint state", beforeRelaunch.equals(stats()), stats());
        check("Activity relaunch reloads board descriptions", descriptions.equals(boardDescriptions()), "Not a process-death test");
        click("Settings");
        check("Activity relaunch reloads setting", main(() -> ((Switch) findNative(v -> v instanceof Switch
                && "Brighter paths".equals(text(v)))).isChecked()) == !initial, "Brighter paths");
        click("Back");
        click("Restart");
        dialogClick("Keep playing");
        check("Cancelled restart keeps progress", beforeRelaunch.equals(stats()), stats());
        click("Restart");
        dialogClick("Restart");
        awaitSaved("Confirmed restart persists fresh attempt", s -> s.sessions.containsKey(1)
                && s.sessions.get(1).moves == 0 && s.sessions.get(1).hints == 0
                && s.sessions.get(1).history.isEmpty());
        check("No save warning after smoke flow", findText("Choose how to continue") == null
                && findText("Saving needs attention") == null, "Actual native save-status panel");
    }

    private void campaign() throws Exception {
        openLevel(1);
        for (BoardEngine.Level level : LevelCatalog.levels()) {
            deadline();
            await("Campaign light " + level.id + " opened", () -> findText(level.name) != null, 6_000);
            if (Arrays.asList(1, 9, 18, 27, 36).contains(level.id)) {
                auditNative("campaign-" + level.id + "-start");
                capture("campaign-" + level.id + "-start");
            }
            int turns = 0;
            while (findText("Beautifully connected.") == null) {
                if (turns++ >= level.tiles.length * 4 + 8) throw new IllegalStateException("Native hint route did not finish light " + level.id);
                String previous = stats();
                click("Free hint");
                check("Light " + level.id + " native hint " + turns + " changes state", !previous.equals(stats()), stats());
            }
            check("Light " + level.id + " native completion", findTextStarting("Light complete.") != null,
                    "Completion follows only native Free hint actions; no state injection");
            awaitSaved("Light " + level.id + " completion persisted", state -> state.completed.get(level.id)
                    && state.sessions.containsKey(level.id)
                    && BoardEngine.trace(level, state.sessions.get(level.id).rotations).solved);
            lightsCompleted++;
            if (Arrays.asList(1, 9, 18, 27, 36).contains(level.id)) capture("campaign-" + level.id + "-complete");
            click(level.id < 36 ? "Next light" : "Back to your collection");
        }
        check("All 36 completions visible in collection", findText("36 / 36 lights complete") != null, "End-of-campaign native collection");
        awaitSaved("All 36 completions persisted", s -> s.totalCompleted() == 36);
        capture("campaign-finale");
        finishAndRelaunch();
        check("All 36 completions restored after Activity relaunch", findText("36 / 36 lights complete") != null,
                "Cold Activity initialization reads disk; process remains instrumented");
        int completedButtons = main(() -> {
            int count = 0;
            for (View view : nativeViews()) {
                String label = description(view);
                if (label.startsWith("Light ") && label.contains(". Completed. ")) count++;
            }
            return count;
        });
        check("All 36 native collection items report Completed", completedButtons == 36, "count=" + completedButtons);
    }

    private void enlargedBoardAndCollection() throws Exception {
        click("Collection");
        auditNative("enlarged-collection");
        openLevel(36);
        auditNative("enlarged-final-board-portrait");
        check("Final board exposes every native cell", boardDescriptions().size() == LevelCatalog.level(36).tiles.length,
                "count=" + boardDescriptions().size());
        revealCell(0);
        revealCell(LevelCatalog.level(36).tiles.length - 1);
        capture("enlarged-final-board-portrait");
        orient(Configuration.ORIENTATION_LANDSCAPE);
        auditNative("enlarged-final-board-landscape");
        revealCell(0);
        revealCell(LevelCatalog.level(36).tiles.length - 1);
        click("Free hint");
        click("Undo");
        captureLandscapeBoard("enlarged-final-board-landscape");
        click("Settings");
        auditNative("enlarged-settings-landscape");
        click("How to play");
        auditDialog("enlarged-help-landscape");
        capture("enlarged-help-landscape");
        dialogClick("Let’s play");
        click("Back");
        orient(Configuration.ORIENTATION_PORTRAIT);
    }

    private void recoveryRotation() throws Exception {
        await("Seeded recovery warning visible", () -> findText("Choose how to continue") != null, 8_000);
        byte[] original = readFile(saveFile(), SaveCodec.MAX_FILE_BYTES + 1);
        report.put("recoveryOriginalSha256", sha256(original));
        openLevel(1);
        click("Free hint");
        String heldStats = stats();
        List<String> heldCells = boardDescriptions();
        check("Unsaved recovery progress is playable", heldStats.contains("1 hint"), heldStats);
        check("Recovery hold remains visible", findText("Choose how to continue") != null, "No automatic replacement");
        capture("recovery-held-portrait");
        orient(Configuration.ORIENTATION_LANDSCAPE);
        check("Held turns/hints survive rotation", heldStats.equals(stats()), stats());
        check("Held cell rotations and highlight survive rotation", heldCells.equals(boardDescriptions()), "Native cell description equality");
        check("Recovery banner survives rotation", findText("Choose how to continue") != null, "Hold remains unresolved");
        captureLandscapeBoard("recovery-held-landscape");
        orient(Configuration.ORIENTATION_PORTRAIT);
        check("Held turns survive rotation back", heldStats.equals(stats()), stats());
        check("Recovery original bytes unchanged during play and rotation", Arrays.equals(original, readFile(saveFile(), SaveCodec.MAX_FILE_BYTES + 1)), "No direct progress mutation by runner");
        click("Use this progress as a new save");
        dialogClick("Use progress");
        await("Explicit recovery finishes", () -> findText("Choose how to continue") == null && findTextContaining("stars lit") != null, 10_000);
        check("Explicit recovery keeps the chosen held state", heldStats.equals(stats()), stats());
        awaitSaved("Chosen held progress persisted after explicit UI decision", s -> s.sessions.containsKey(1)
                && s.sessions.get(1).moves == 1 && s.sessions.get(1).hints == 1);
        File preserved = new File(saveFile().getParentFile(), "progress.recovery.bin");
        check("Original recovery archive preserved exactly", preserved.exists()
                && Arrays.equals(original, readFile(preserved, SaveCodec.MAX_FILE_BYTES + 1)), "First recovery archive");
        capture("recovery-resolved");
    }

    /** Synthetic input only: no performClick, accessibility click, requestFocus, or programmatic scroll. */
    private void inputScenario() throws Exception {
        report.put("inputLimits", "Injected emulator events exercise Android input dispatch and actual hit regions. They are not physical touchscreen, keyboard hardware, TalkBack, animation-polish, or frame-time certification.");
        report.put("inputConfiguration", main(() -> {
            Configuration c = current.getResources().getConfiguration();
            android.util.DisplayMetrics d = current.getResources().getDisplayMetrics();
            JSONObject value = new JSONObject();
            value.put("hardware", Build.HARDWARE); value.put("product", Build.PRODUCT);
            value.put("screenWidthDp", c.screenWidthDp); value.put("screenHeightDp", c.screenHeightDp);
            value.put("orientation", c.orientation); value.put("fontScale", c.fontScale);
            value.put("widthPixels", d.widthPixels); value.put("heightPixels", d.heightPixels);
            value.put("densityDpi", d.densityDpi); value.put("keyboard", c.keyboard);
            value.put("keyboardHidden", c.keyboardHidden); value.put("hardKeyboardHidden", c.hardKeyboardHidden);
            value.put("touchscreen", c.touchscreen); value.put("uiMode", c.uiMode);
            return value;
        }));
        capture("input-launch");
        inputTap("Settings");
        inputTap("Reset all progress");
        inputDialogTap("Start again");
        await("Pointer reset returns to fresh collection", () -> findText("0 / 36 lights complete") != null, 10_000);
        awaitSaved("Pointer reset persisted", s -> s.totalCompleted() == 0 && s.selectedLevel == 1
                && s.sessions.isEmpty() && !s.auroraFrame);

        inputOpenLevel(1);
        final BoardEngine.Level first = LevelCatalog.level(1);
        awaitSaved("Pointer-opened first light persisted", s -> s.selectedLevel == 1 && s.sessions.containsKey(1));
        final int[] original = readProgress().sessions.get(1).rotations.clone();
        View cell = awaitView(v -> description(v).startsWith("Row ") && v.isClickable() && v.isEnabled(), 6_000);
        final int cellIndex = main(() -> inputCellIndex(cell, first));
        final int[] turned = BoardEngine.rotate(first, original, cellIndex, 1);
        inputReach(cell);
        capture("input-cell-before");
        inputTapView(cell, "First light channel " + cellIndex);
        awaitSaved("Pointer cell tap changes exact saved rotations", s -> s.sessions.containsKey(1)
                && s.sessions.get(1).moves == 1 && s.sessions.get(1).hints == 0
                && Arrays.equals(turned, s.sessions.get(1).rotations));
        capture("input-cell-after");
        inputTap("Undo");
        awaitSaved("Pointer undo restores exact board", s -> s.sessions.get(1).moves == 0
                && s.sessions.get(1).hints == 0 && Arrays.equals(original, s.sessions.get(1).rotations));
        inputTap("Free hint");
        awaitSaved("Pointer hint persisted", s -> s.sessions.get(1).moves == 1 && s.sessions.get(1).hints == 1);
        String heldStats = stats();
        List<String> heldCells = boardDescriptions();
        capture("input-hint");
        inputTap("Restart");
        inputDialogTap("Keep playing");
        check("Pointer-cancelled restart preserves displayed state", heldStats.equals(stats())
                && heldCells.equals(boardDescriptions()), stats());
        awaitSaved("Pointer-cancelled restart preserves saved state", s -> s.sessions.get(1).moves == 1
                && s.sessions.get(1).hints == 1);
        inputTap("Restart");
        inputDialogTap("Restart");
        awaitSaved("Pointer-confirmed restart resets this attempt", s -> s.sessions.get(1).moves == 0
                && s.sessions.get(1).hints == 0 && s.sessions.get(1).history.isEmpty()
                && Arrays.equals(first.initialRotations(), s.sessions.get(1).rotations));

        inputKeyboardTurn(first);
        inputTap("Settings");
        Switch switchView = (Switch) awaitView(v -> v instanceof Switch && "Brighter paths".equals(text(v)), 6_000);
        final boolean originalSetting = main(switchView::isChecked);
        inputTapView(switchView, "Brighter paths switch");
        check("Pointer toggles actual native switch", main(switchView::isChecked) != originalSetting, "Read actual checked state after injected down/up");
        awaitSaved("Pointer-changed setting persisted", s -> s.brighterPaths != originalSetting);
        inputTap("Back");
        inputTap("Collection");
        View lastLight = awaitView(v -> v instanceof Button && description(v).startsWith("Light 36 of 36,"), 6_000);
        check("Final collection light starts outside usable viewport", !main(() -> inputTarget(lastLight).usable()),
                "Required to establish real scroll reachability in this phone configuration");
        int eventsBeforeScroll = inputEvents.length();
        inputReach(lastLight);
        check("Injected swipe reaches final collection light", inputEvents.length() > eventsBeforeScroll
                && main(() -> inputTarget(lastLight).usable()), "No requestRectangleOnScreen or scrollTo used by input scope");
        capture("input-final-collection-reached");
        inputTapView(lastLight, "Final collection light");
        await("Final light opens after pointer tap", () -> findText(LevelCatalog.level(36).name) != null, 8_000);
        awaitSaved("Pointer-opened final light persisted", s -> s.selectedLevel == 36 && s.sessions.containsKey(36));
        BoardEngine.Level last = LevelCatalog.level(36);
        View firstCell = awaitView(v -> description(v).startsWith("Row 1, column 1,"), 6_000);
        View lastCell = awaitView(v -> description(v).startsWith("Row " + last.size + ", column " + last.size + ","), 6_000);
        boolean horizontalNeeded = main(() -> {
            HorizontalScrollView scroller = inputHorizontalAncestor(firstCell);
            return scroller != null && scroller.getChildCount() > 0
                    && scroller.getChildAt(0).getWidth() > scroller.getWidth() - scroller.getPaddingLeft() - scroller.getPaddingRight();
        });
        report.put("inputFinalBoardHorizontalScrollRequired", horizontalNeeded);
        inputReach(firstCell);
        check("Pointer scrolling reaches first final-board cell", main(() -> inputTarget(firstCell).usable()), "Actual visible screen bounds");
        inputReach(lastCell);
        check("Pointer scrolling reaches last final-board cell", main(() -> inputTarget(lastCell).usable()), "Actual visible screen bounds");
        capture("input-final-board-reached");
        inputTap("How to play");
        awaitAXText("Let the light through");
        capture("input-help-dialog");
        inputDialogTap("Let’s play");
        orient(Configuration.ORIENTATION_LANDSCAPE);
        auditNative("input-final-board-landscape");
        View landscapeCell = awaitView(v -> description(v).startsWith("Row " + last.size + ", column ")
                && v.isEnabled() && v.isClickable(), 6_000);
        final int landscapeIndex = main(() -> inputCellIndex(landscapeCell, last));
        ProgressState.Session beforeLandscapeTap = readProgress().sessions.get(last.id);
        final int landscapeMoves = beforeLandscapeTap.moves;
        final int landscapeHints = beforeLandscapeTap.hints;
        final int[] expectedLandscape = BoardEngine.rotate(last, beforeLandscapeTap.rotations, landscapeIndex, 1);
        inputReach(landscapeCell);
        capture("input-final-board-landscape-before-tap");
        inputTapView(landscapeCell, "Landscape last-row channel " + landscapeIndex);
        awaitSaved("Pointer hit after landscape resize persists exact rotation", s -> s.selectedLevel == last.id
                && s.sessions.get(last.id).moves == landscapeMoves + 1
                && s.sessions.get(last.id).hints == landscapeHints
                && Arrays.equals(expectedLandscape, s.sessions.get(last.id).rotations));
        List<String> landscapeDescriptions = boardDescriptions();
        capture("input-final-board-landscape-after-tap");
        orient(Configuration.ORIENTATION_PORTRAIT);
        check("Landscape pointer turn survives rotation back", landscapeDescriptions.equals(boardDescriptions()),
                "All ordered native cell descriptions remain equal");
        awaitSaved("Landscape pointer turn remains saved in portrait", s -> s.selectedLevel == last.id
                && s.sessions.get(last.id).moves == landscapeMoves + 1
                && s.sessions.get(last.id).hints == landscapeHints
                && Arrays.equals(expectedLandscape, s.sessions.get(last.id).rotations));
        check("Input flow has no save warning", findText("Choose how to continue") == null
                && findText("Saving needs attention") == null, "Actual application save-status panel");
    }

    private void inputKeyboardTurn(BoardEngine.Level level) throws Exception {
        View focused = null;
        for (int press = 0; press < 60; press++) {
            inputKey(KeyEvent.KEYCODE_TAB, "Keyboard focus traversal " + (press + 1));
            focused = main(() -> current.getCurrentFocus());
            final View candidate = focused;
            if (candidate != null && main(() -> description(candidate).startsWith("Row ")
                    && candidate.isClickable() && candidate.isEnabled())) break;
            focused = null;
        }
        final View cell = focused;
        check("Injected Tab reaches a rotatable native cell", cell != null,
                "Focus is driven only by injected key events; no direct requestFocus");
        check("Keyboard-focused cell is visibly reachable", main(() -> inputTarget(cell).usable()), main(() -> description(cell)));
        int index = main(() -> inputCellIndex(cell, level));
        final int[] expected = BoardEngine.rotate(level, readProgress().sessions.get(level.id).rotations, index, 1);
        capture("input-keyboard-focus");
        inputKey(KeyEvent.KEYCODE_ENTER, "Activate focused native cell with Enter");
        awaitSaved("Injected Enter turns focused channel", s -> s.sessions.get(level.id).moves == 1
                && s.sessions.get(level.id).hints == 0 && Arrays.equals(expected, s.sessions.get(level.id).rotations));
        capture("input-keyboard-after-enter");
        inputTap("Undo");
        awaitSaved("Pointer undo restores keyboard turn", s -> s.sessions.get(level.id).moves == 0
                && s.sessions.get(level.id).hints == 0
                && Arrays.equals(level.initialRotations(), s.sessions.get(level.id).rotations));
    }

    private void inputOpenLevel(int id) throws Exception {
        View view = awaitView(v -> v instanceof Button && description(v).startsWith("Light " + id + " of 36,"), 8_000);
        inputTapView(view, "Collection light " + id);
        await("Pointer-selected light title appears", () -> findText(LevelCatalog.level(id).name) != null, 8_000);
    }

    private void inputTap(String label) throws Exception {
        inputTapView(awaitView(v -> v instanceof Button && label.equals(text(v)), 8_000), label);
    }

    private void inputTapView(View view, String label) throws Exception {
        inputReach(view);
        InputTapGeometry settled = settleInputTarget(view, label);
        InputTapGeometry fresh = main(() -> inputTapGeometry(view));
        InputTarget target = fresh.target;
        check("Pointer target ready: " + label, fresh.ready && settled.matches(fresh),
                "Fresh geometry must still match the accepted stable sequence: " + fresh.evidence.toString());
        injectPointer(label, target.toJSON(), target.visible.exactCenterX(), target.visible.exactCenterY(),
                target.visible.exactCenterX(), target.visible.exactCenterY(), false);
    }

    /** Observe post-scroll rest before the original tap; never inject a retry or alter scrolling. */
    private InputTapGeometry settleInputTarget(View view, String label) throws Exception {
        inputWindow();
        long begin = SystemClock.uptimeMillis();
        JSONObject stability = new JSONObject();
        String id = String.format(Locale.US, "input-target-%03d", inputTargetSettling.length() + 1);
        stability.put("id", id); stability.put("label", label); stability.put("status", "SETTLING");
        stability.put("startedElapsedMs", begin - started);
        stability.put("method", "Read-only target and scroll-ancestor geometry plus consecutive identical compositor frames before one original injected tap");
        stability.put("limit", "Observed rest addresses post-scroll interception risk; it does not prove a particular platform cause. No retry, callback fallback, animation suppression, or scroll mutation is used.");
        inputTargetSettling.put(stability);
        Bitmap bitmap = null;
        InputTapGeometry accepted = null;
        String problem = null;
        try {
            bitmap = settledScreenshot(stability, view);
            accepted = main(() -> inputTapGeometry(view));
            stability.put("finalNativeRecheck", accepted.evidence);
            if (!accepted.ready || !accepted.signature.equals(stability.getString("acceptedInputSignature"))) {
                throw new IllegalStateException("Input target changed after the accepted stable frame sequence; no tap sent");
            }
            stability.put("status", "PASSED");
        } catch (Throwable settlingError) {
            problem = settlingError.getClass().getSimpleName() + ": " + String.valueOf(settlingError.getMessage());
            stability.put("status", "FAILED"); stability.put("exception", problem);
        } finally {
            if (bitmap != null) bitmap.recycle();
            stability.put("totalElapsedMs", SystemClock.uptimeMillis() - begin);
        }
        try {
            File metadata = new File(evidence, id + "-settling.json");
            if (metadata.exists()) throw new IllegalStateException("Refusing to overwrite input settling evidence");
            writeJSON(metadata, stability);
        } catch (Exception metadataError) {
            String detail = metadataError.getClass().getSimpleName() + ": " + String.valueOf(metadataError.getMessage());
            stability.put("metadataException", detail); stability.put("status", "FAILED");
            problem = problem == null ? detail : problem + "; metadata: " + detail;
        }
        check("Input target and compositor settled: " + label, problem == null,
                problem == null ? stability.getInt("stableFrames") + " identical frames across "
                        + stability.getLong("stableSpanMs") + "ms with unchanged target/scroll geometry; original tap still pending"
                        : problem);
        return accepted;
    }

    /** Called only on the main thread. Native geometry is observed, never changed. */
    private InputTapGeometry inputTapGeometry(View view) throws Exception {
        InputTarget target = inputTarget(view);
        boolean ready = target.enabled && target.clickable && target.usable() && !view.isLayoutRequested();
        JSONObject record = new JSONObject(); record.put("target", target.toJSON());
        record.put("targetIdentity", System.identityHashCode(view)); record.put("targetLayoutRequested", view.isLayoutRequested());
        StringBuilder signature = new StringBuilder();
        signature.append(System.identityHashCode(view)).append(':').append(target.full.flattenToString())
                .append(':').append(target.visible.flattenToString()).append(':').append(target.enabled)
                .append(':').append(target.clickable).append(':').append(view.isLayoutRequested());
        JSONArray ancestors = new JSONArray();
        ViewParent parent = view.getParent();
        while (parent instanceof View) {
            View ancestor = (View) parent;
            if (ancestor instanceof ScrollView || ancestor instanceof HorizontalScrollView) {
                InputTarget bounds = inputTarget(ancestor);
                JSONObject scroll = new JSONObject(); scroll.put("class", ancestor.getClass().getName());
                scroll.put("identity", System.identityHashCode(ancestor)); scroll.put("bounds", bounds.toJSON());
                scroll.put("scrollX", ancestor.getScrollX()); scroll.put("scrollY", ancestor.getScrollY());
                scroll.put("layoutRequested", ancestor.isLayoutRequested());
                scroll.put("paddingLeft", ancestor.getPaddingLeft()); scroll.put("paddingTop", ancestor.getPaddingTop());
                scroll.put("paddingRight", ancestor.getPaddingRight()); scroll.put("paddingBottom", ancestor.getPaddingBottom());
                ViewGroup group = (ViewGroup) ancestor;
                int childWidth = group.getChildCount() == 0 ? 0 : group.getChildAt(0).getWidth();
                int childHeight = group.getChildCount() == 0 ? 0 : group.getChildAt(0).getHeight();
                scroll.put("contentWidth", childWidth); scroll.put("contentHeight", childHeight); ancestors.put(scroll);
                ready &= ancestor.isAttachedToWindow() && ancestor.isShown() && !ancestor.isLayoutRequested();
                signature.append('|').append(System.identityHashCode(ancestor)).append(':')
                        .append(bounds.full.flattenToString()).append(':').append(bounds.visible.flattenToString())
                        .append(':').append(ancestor.getScrollX()).append(',').append(ancestor.getScrollY())
                        .append(':').append(ancestor.isLayoutRequested()).append(':').append(childWidth).append('x').append(childHeight)
                        .append(':').append(ancestor.getPaddingLeft()).append(',').append(ancestor.getPaddingTop())
                        .append(',').append(ancestor.getPaddingRight()).append(',').append(ancestor.getPaddingBottom());
            }
            parent = ancestor.getParent();
        }
        record.put("scrollAncestors", ancestors); record.put("ready", ready);
        return new InputTapGeometry(target, signature.toString(), ready, record);
    }

    private static final class InputTapGeometry {
        final InputTarget target; final String signature; final boolean ready; final JSONObject evidence;
        InputTapGeometry(InputTarget target, String signature, boolean ready, JSONObject evidence) {
            this.target = target; this.signature = signature; this.ready = ready; this.evidence = evidence;
        }
        boolean matches(InputTapGeometry other) {
            return other != null && ready && other.ready && signature.equals(other.signature);
        }
    }

    private void inputDialogTap(String label) throws Exception {
        awaitAXText(label);
        inputWindow();
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null) throw new IllegalStateException("Dialog tree unavailable for pointer coordinates");
        final int dialogWindowId = root.getWindowId();
        AccessibilityNodeInfo button = findAX(root, label, true);
        if (button == null) { root.recycle(); throw new IllegalStateException("Dialog pointer target missing: " + label); }
        Rect bounds = new Rect(); boolean ready;
        try {
            button.getBoundsInScreen(bounds);
            float density = main(() -> current.getResources().getDisplayMetrics().density);
            ready = button.isEnabled() && button.isVisibleToUser() && button.isClickable()
                    && bounds.width() / density >= 47.5f && bounds.height() / density >= 47.5f;
        } finally { button.recycle(); root.recycle(); }
        JSONObject target = new JSONObject(); target.put("label", label); target.put("visibleScreenBounds", bounds.flattenToString());
        target.put("coordinateSource", "Read-only dialog AccessibilityNodeInfo.getBoundsInScreen; no accessibility action performed");
        check("Dialog pointer target ready: " + label, ready, target.toString());
        injectPointer("Dialog " + label, target, bounds.exactCenterX(), bounds.exactCenterY(),
                bounds.exactCenterX(), bounds.exactCenterY(), false);
        await("Pointer dialog choice dismisses its window", () -> {
            AccessibilityNodeInfo active = automation.getRootInActiveWindow();
            if (active == null) return false;
            try { return active.getWindowId() != dialogWindowId; }
            finally { active.recycle(); }
        }, 6_000);
    }

    private void inputReach(View view) throws Exception {
        for (int attempt = 0; attempt < 60; attempt++) {
            deadline();
            if (main(() -> inputTarget(view).usable())) return;
            InputScroll plan = main(() -> inputScrollToward(view));
            check("A measured scroll route exists", plan != null, main(() -> description(view).isEmpty() ? text(view) : description(view)));
            int before = main(() -> plan.horizontal ? plan.scroller.getScrollX() : plan.scroller.getScrollY());
            Rect port = plan.viewport;
            float sx = plan.horizontal ? port.left + port.width() * (plan.forward ? .78f : .22f) : port.exactCenterX();
            float sy = plan.horizontal ? port.exactCenterY() : port.top + port.height() * (plan.forward ? .78f : .22f);
            float ex = plan.horizontal ? port.left + port.width() * (plan.forward ? .22f : .78f) : sx;
            float ey = plan.horizontal ? sy : port.top + port.height() * (plan.forward ? .22f : .78f);
            JSONObject target = new JSONObject(); target.put("viewportScreenBounds", port.flattenToString());
            target.put("axis", plan.horizontal ? "horizontal" : "vertical"); target.put("scrollBefore", before);
            injectPointer("Reach " + main(() -> shortLabel(view)), target, sx, sy, ex, ey, true);
            int after = main(() -> plan.horizontal ? plan.scroller.getScrollX() : plan.scroller.getScrollY());
            target.put("scrollAfter", after);
            check("Injected swipe moves native scroll container", after != before,
                    (plan.horizontal ? "x=" : "y=") + before + " → " + after);
        }
        check("Pointer scrolling reaches target within bound", false, main(() -> shortLabel(view)));
    }

    private InputScroll inputScrollToward(View view) {
        InputTarget target = inputTarget(view);
        int minimum = Math.round(48 * target.density);
        ScrollView vertical = inputVerticalAncestor(view);
        if (vertical != null) {
            Rect port = inputTarget(vertical).visible;
            int visibleHeight = Math.min(port.bottom, target.full.bottom) - Math.max(port.top, target.full.top);
            if (visibleHeight < Math.min(minimum, target.full.height()) - 1 && port.height() > minimum * 2) {
                return new InputScroll(vertical, new Rect(port), false, target.full.exactCenterY() > port.exactCenterY());
            }
        }
        HorizontalScrollView horizontal = inputHorizontalAncestor(view);
        if (horizontal != null) {
            Rect port = inputTarget(horizontal).visible;
            int visibleWidth = Math.min(port.right, target.full.right) - Math.max(port.left, target.full.left);
            if (visibleWidth < Math.min(minimum, target.full.width()) - 1 && port.width() > minimum * 2) {
                return new InputScroll(horizontal, new Rect(port), true, target.full.exactCenterX() > port.exactCenterX());
            }
        }
        return null;
    }

    private static ScrollView inputVerticalAncestor(View view) {
        ViewParent parent = view.getParent();
        while (parent instanceof View) { if (parent instanceof ScrollView) return (ScrollView) parent; parent = parent.getParent(); }
        return null;
    }

    private static HorizontalScrollView inputHorizontalAncestor(View view) {
        ViewParent parent = view.getParent();
        while (parent instanceof View) { if (parent instanceof HorizontalScrollView) return (HorizontalScrollView) parent; parent = parent.getParent(); }
        return null;
    }

    private InputTarget inputTarget(View view) {
        int[] location = new int[2]; view.getLocationOnScreen(location);
        Rect full = new Rect(location[0], location[1], location[0] + view.getWidth(), location[1] + view.getHeight());
        Rect visible = new Rect();
        if (!view.isAttachedToWindow() || !view.isShown() || !view.getGlobalVisibleRect(visible)) visible.setEmpty();
        else {
            // getGlobalVisibleRect is in root-view space, while injected events use screen space.
            // Using the root offset also avoids a ScrollView's own content-scroll coordinates.
            int[] rootLocation = new int[2]; view.getRootView().getLocationOnScreen(rootLocation);
            visible.offset(rootLocation[0], rootLocation[1]);
            if (!visible.intersect(full)) visible.setEmpty();
        }
        return new InputTarget(full, visible, view.getResources().getDisplayMetrics().density,
                shortLabel(view), view.isEnabled(), view.isClickable());
    }

    private static final class InputTarget {
        final Rect full, visible; final float density; final String label; final boolean enabled, clickable;
        InputTarget(Rect full, Rect visible, float density, String label, boolean enabled, boolean clickable) {
            this.full = full; this.visible = visible; this.density = density; this.label = label;
            this.enabled = enabled; this.clickable = clickable;
        }
        boolean usable() {
            return !visible.isEmpty() && full.width() > 0 && full.height() > 0
                    && visible.width() >= Math.min(full.width(), Math.round(48 * density)) - 1
                    && visible.height() >= Math.min(full.height(), Math.round(48 * density)) - 1;
        }
        JSONObject toJSON() throws Exception {
            JSONObject value = new JSONObject(); value.put("label", label); value.put("fullScreenBounds", full.flattenToString());
            value.put("visibleScreenBounds", visible.flattenToString()); value.put("density", density);
            value.put("enabled", enabled); value.put("clickable", clickable);
            value.put("coordinateSource", "Fresh native root-space getGlobalVisibleRect plus root getLocationOnScreen; full bounds from view getLocationOnScreen"); return value;
        }
    }

    private static final class InputScroll {
        final View scroller; final Rect viewport; final boolean horizontal, forward;
        InputScroll(View scroller, Rect viewport, boolean horizontal, boolean forward) {
            this.scroller = scroller; this.viewport = viewport; this.horizontal = horizontal; this.forward = forward;
        }
    }

    private void injectPointer(String label, JSONObject target, float sx, float sy, float ex, float ey, boolean swipe) throws Exception {
        deadline(); inputWindow();
        JSONObject operation = new JSONObject(); JSONArray events = new JSONArray();
        operation.put("kind", swipe ? "synthetic-pointer-swipe" : "synthetic-pointer-tap");
        operation.put("label", label); operation.put("target", target); operation.put("events", events);
        operation.put("elapsedMs", SystemClock.uptimeMillis() - started); inputEvents.put(operation);
        long downTime = SystemClock.uptimeMillis(); boolean accepted = false; boolean released = false;
        float lastX = sx, lastY = sy;
        try {
            accepted = injectMotion(downTime, MotionEvent.ACTION_DOWN, sx, sy, events);
            if (swipe && accepted) {
                for (int step = 1; step <= 20; step++) {
                    deadline(); SystemClock.sleep(20);
                    lastX = sx + (ex - sx) * step / 20; lastY = sy + (ey - sy) * step / 20;
                    accepted &= injectMotion(downTime, MotionEvent.ACTION_MOVE, lastX, lastY, events);
                    if (!accepted) break;
                }
            }
            SystemClock.sleep(swipe ? 80 : 55);
            released = injectMotion(downTime, MotionEvent.ACTION_UP, lastX, lastY, events);
            accepted &= released;
        } finally {
            if (!released) {
                try { injectMotion(downTime, MotionEvent.ACTION_CANCEL, lastX, lastY, events); }
                catch (Throwable ignored) { }
            }
            operation.put("injectionAccepted", accepted); operation.put("released", released);
            operation.put("durationMs", SystemClock.uptimeMillis() - downTime);
        }
        actions++;
        check("Injected pointer: " + label, accepted, "Synthetic touchscreen source; Android input dispatcher; coordinates recorded in injectedInputEvents");
        stable();
    }

    private boolean injectMotion(long downTime, int action, float x, float y, JSONArray events) throws Exception {
        long time = SystemClock.uptimeMillis();
        MotionEvent.PointerProperties pointer = new MotionEvent.PointerProperties();
        pointer.id = 0; pointer.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords position = new MotionEvent.PointerCoords();
        position.x = x; position.y = y; position.size = 1;
        position.pressure = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL ? 0 : 1;
        MotionEvent event = MotionEvent.obtain(downTime, time, action, 1,
                new MotionEvent.PointerProperties[] {pointer}, new MotionEvent.PointerCoords[] {position},
                0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        boolean accepted;
        try { accepted = automation.injectInputEvent(event, true); }
        finally { event.recycle(); }
        JSONObject record = new JSONObject(); record.put("action", MotionEvent.actionToString(action));
        record.put("uptimeMs", time); record.put("x", x); record.put("y", y); record.put("accepted", accepted);
        record.put("toolType", "synthetic finger"); record.put("source", "SOURCE_TOUCHSCREEN");
        events.put(record); return accepted;
    }

    private void inputKey(int code, String label) throws Exception {
        deadline(); inputWindow();
        JSONObject operation = new JSONObject(); operation.put("kind", "synthetic-key-pair");
        operation.put("label", label); operation.put("keyCode", code); operation.put("keyName", KeyEvent.keyCodeToString(code));
        operation.put("focusBefore", main(() -> current.getCurrentFocus() == null ? "none" : shortLabel(current.getCurrentFocus())));
        operation.put("elapsedMs", SystemClock.uptimeMillis() - started); inputEvents.put(operation);
        long time = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(time, time, KeyEvent.ACTION_DOWN, code, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
        boolean accepted = false; boolean upAccepted = false;
        try { accepted = automation.injectInputEvent(down, true); }
        finally {
            // KeyEvent has no public recycle API. These newly allocated immutable events
            // are reclaimed normally; only MotionEvent exposes public recycling.
            KeyEvent up = new KeyEvent(time, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
            upAccepted = automation.injectInputEvent(up, true);
            operation.put("downAccepted", accepted); operation.put("upAccepted", upAccepted);
        }
        actions++; stable();
        operation.put("focusAfter", main(() -> current.getCurrentFocus() == null ? "none" : shortLabel(current.getCurrentFocus())));
        check("Injected key: " + label, accepted && upAccepted, "Synthetic keyboard; actual focused view and saved effect checked separately");
    }

    private void inputWindow() throws Exception {
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null) throw new IllegalStateException("No foreground window before input injection");
        String owner;
        try { owner = String.valueOf(root.getPackageName()); }
        finally { root.recycle(); }
        if (!TARGET.equals(owner)) throw new IllegalStateException("Input aborted: foreground window belongs to " + owner);
    }

    private int inputCellIndex(View cell, BoardEngine.Level level) {
        String label = description(cell);
        for (int index = 0; index < level.tiles.length; index++) {
            String prefix = "Row " + (index / level.size + 1) + ", column " + (index % level.size + 1) + ",";
            if (label.startsWith(prefix)) return index;
        }
        throw new IllegalStateException("Native cell description has no valid board coordinate");
    }

    private ProgressState readProgress() throws Exception {
        return SaveCodec.decode(readFile(saveFile(), SaveCodec.MAX_FILE_BYTES));
    }

    private void openLevel(int id) throws Exception {
        if (findText("Collection") != null) click("Collection");
        View view = awaitView(v -> v instanceof Button && description(v).startsWith("Light " + id + " of 36,"), 8_000);
        clickView(view, "Open collection light " + id);
        await("Light title visible", () -> findText(LevelCatalog.level(id).name) != null, 8_000);
    }

    private void orient(int orientation) throws Exception {
        final int requested = orientation == Configuration.ORIENTATION_LANDSCAPE
                ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        main(() -> { current.setRequestedOrientation(requested); return null; });
        await("Requested orientation applied", () -> main(() -> {
            if (current == null || current.isDestroyed()) return false;
            View decor = current.getWindow().getDecorView();
            return current.getResources().getConfiguration().orientation == orientation
                    && (orientation == Configuration.ORIENTATION_LANDSCAPE ? decor.getWidth() > decor.getHeight() : decor.getHeight() > decor.getWidth());
        }) && findTextContaining("stars lit") != null, 10_000);
        stable();
        check("Native orientation reached", true, orientation == Configuration.ORIENTATION_LANDSCAPE ? "landscape" : "portrait");
    }

    private void finishAndRelaunch() throws Exception {
        Activity old = current;
        main(() -> { old.finish(); return null; });
        await("Activity finished", () -> current != old, 8_000);
        launch();
    }

    private String stats() throws Exception {
        View value = awaitView(v -> v instanceof TextView && text(v).contains("stars lit") && text(v).contains("turn"), 6_000);
        // Compare semantic status text; raw native layout and screenshot audits retain no-break spacing.
        return main(() -> text(value).replace('\u00A0', ' '));
    }

    private List<String> boardDescriptions() throws Exception {
        return main(() -> {
            List<String> values = new ArrayList<>();
            for (View view : nativeViews()) if (description(view).startsWith("Row ")) values.add(description(view));
            return values;
        });
    }

    private void revealCell(int index) throws Exception {
        BoardEngine.Level level = LevelCatalog.level(36);
        String prefix = "Row " + (index / level.size + 1) + ", column " + (index % level.size + 1) + ",";
        View view = awaitView(v -> description(v).startsWith(prefix), 5_000);
        reveal(view);
        check("Cell " + index + " reachable in enlarged board", main(() -> usableVisibleBounds(view)), prefix);
    }

    private void click(String value) throws Exception {
        View view = awaitView(v -> v instanceof Button && value.equals(text(v)), 8_000);
        clickView(view, value);
    }

    private void clickView(View view, String action) throws Exception {
        deadline();
        reveal(view);
        AtomicReference<String> outcome = new AtomicReference<>("Native control was not enabled, clickable, and visibly usable");
        boolean accepted = main(() -> {
            if (!view.isEnabled() || !view.isClickable() || !usableVisibleBounds(view)) return false;
            CompoundButton compound = view instanceof CompoundButton ? (CompoundButton) view : null;
            boolean checkedBefore = compound != null && compound.isChecked();
            boolean handled = view.performClick();
            boolean checkedAfter = compound != null && compound.isChecked();
            // CompoundButton toggles and dispatches OnCheckedChangeListener before
            // returning the ordinary OnClickListener result, which may be false.
            boolean changed = compound != null && checkedBefore != checkedAfter;
            outcome.set("View.performClick returned=" + handled + (compound == null ? ""
                    : "; checkedBefore=" + checkedBefore + "; checkedAfter=" + checkedAfter));
            return handled || changed;
        });
        actions++;
        check("Native action: " + action, accepted,
                "After requestRectangleOnScreen and enabled/clickable/visible checks: " + outcome.get());
        stable();
    }

    private void reveal(View view) throws Exception {
        main(() -> {
            view.requestRectangleOnScreen(new Rect(0, 0, view.getWidth(), view.getHeight()), true);
            return null;
        });
        stable();
    }

    private boolean usableVisibleBounds(View view) {
        Rect visible = new Rect();
        if (!view.isShown() || !view.getGlobalVisibleRect(visible)) return false;
        float density = view.getResources().getDisplayMetrics().density;
        int needed = Math.round(48 * density);
        return visible.width() >= Math.min(view.getWidth(), needed) - 1
                && visible.height() >= Math.min(view.getHeight(), needed) - 1;
    }

    private void dialogClick(String value) throws Exception {
        awaitAXText(value);
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null) throw new IllegalStateException("Dialog accessibility tree unavailable");
        AccessibilityNodeInfo button = findAX(root, value, true);
        if (button == null) throw new IllegalStateException("Dialog button missing: " + value);
        boolean accepted;
        try {
            button.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
            accepted = button.isEnabled() && button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        } finally { button.recycle(); root.recycle(); }
        actions++;
        check("Dialog action: " + value, accepted, "AccessibilityNodeInfo.ACTION_CLICK on target-package dialog");
        stable();
    }

    private void awaitAXText(String value) throws Exception {
        await("Dialog text " + value, () -> {
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            if (root == null) return false;
            try {
                if (!TARGET.contentEquals(root.getPackageName() == null ? "" : root.getPackageName())) return false;
                AccessibilityNodeInfo found = findAX(root, value, false);
                if (found != null) { found.recycle(); return true; }
                return false;
            } finally { root.recycle(); }
        }, 8_000);
    }

    private AccessibilityNodeInfo findAX(AccessibilityNodeInfo node, String value, boolean clickable) {
        if (value.contentEquals(node.getText() == null ? "" : node.getText()) && (!clickable || node.isClickable())) {
            return AccessibilityNodeInfo.obtain(node);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            AccessibilityNodeInfo found = findAX(child, value, clickable);
            child.recycle();
            if (found != null) return found;
        }
        return null;
    }

    private void auditNative(String name) throws Exception {
        stable();
        JSONObject boardLayoutSettlement = settleBoardGeometry();
        JSONObject audit = main(() -> {
            List<String> issues = new ArrayList<>();
            JSONArray views = new JSONArray();
            List<View> leaves = new ArrayList<>();
            float density = current.getResources().getDisplayMetrics().density;
            boolean requireSingleLineGameNavigation = findBoardGrid() != null
                    && current.getResources().getConfiguration().fontScale >= 1.3f;
            JSONArray navigationLayouts = new JSONArray();
            int targets = 0;
            int texts = 0;
            for (View view : nativeViews()) {
                if (!view.isShown()) continue;
                String content = text(view);
                String label = description(view);
                boolean cell = label.startsWith("Row ");
                boolean control = view.isClickable() || cell || view instanceof Switch;
                if (!control && content.isEmpty()) continue;
                Rect visible = new Rect();
                boolean intersects = view.getGlobalVisibleRect(visible);
                JSONObject info = new JSONObject();
                info.put("class", view.getClass().getName()); info.put("text", content);
                info.put("description", label); info.put("widthDp", view.getWidth() / density);
                info.put("heightDp", view.getHeight() / density); info.put("enabled", view.isEnabled());
                info.put("visibleRect", visible.flattenToString()); info.put("inViewport", intersects);
                views.put(info);
                if (control) {
                    targets++;
                    if (view.getWidth() / density < 47.5f || view.getHeight() / density < 47.5f) {
                        issues.add("Target below 48dp: " + shortLabel(view));
                    }
                    if (content.trim().isEmpty() && label.trim().isEmpty()) issues.add("Unlabeled native control: " + view.getClass().getName());
                    if (intersects && !horizontalScrollerAncestor(view) && visible.width() < view.getWidth() - Math.max(1, density)) {
                        issues.add("Unexpected horizontal clipping: " + shortLabel(view));
                    }
                }
                if (view instanceof TextView && !content.isEmpty()) {
                    texts++;
                    TextView text = (TextView) view;
                    Layout layout = text.getLayout();
                    info.put("lineCount", layout == null ? JSONObject.NULL : layout.getLineCount());
                    if (requireSingleLineGameNavigation && view instanceof Button
                            && ("Collection".equals(content) || "Settings".equals(content))) {
                        JSONObject navigation = new JSONObject(); navigation.put("label", content);
                        navigation.put("lineCount", layout == null ? JSONObject.NULL : layout.getLineCount());
                        navigation.put("widthDp", view.getWidth() / density); navigation.put("heightDp", view.getHeight() / density);
                        navigationLayouts.put(navigation);
                        if (layout == null || layout.getLineCount() != 1) {
                            issues.add("Large-font game navigation label must remain on one line: " + content);
                        }
                    }
                    if (layout == null) issues.add("Text layout missing: " + shortLabel(view));
                    else {
                        int width = view.getWidth() - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight();
                        int height = view.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom();
                        if (layout.getHeight() > height + Math.max(2, density)) issues.add("Text vertically clipped: " + shortLabel(view));
                        for (int line = 0; line < layout.getLineCount(); line++) {
                            if (layout.getEllipsisCount(line) > 0) issues.add("Text ellipsized: " + shortLabel(view));
                            if (layout.getLineLeft(line) < -2 * density || layout.getLineRight(line) > width + 2 * density) {
                                issues.add("Text horizontally clipped: " + shortLabel(view)); break;
                            }
                        }
                    }
                }
                if (intersects && (control || !content.isEmpty())) leaves.add(view);
            }
            for (int i = 0; i < leaves.size(); i++) {
                for (int j = i + 1; j < leaves.size(); j++) {
                    View a = leaves.get(i), b = leaves.get(j);
                    if (ancestor(a, b) || ancestor(b, a)) continue;
                    Rect ra = new Rect(), rb = new Rect();
                    if (!a.getGlobalVisibleRect(ra) || !b.getGlobalVisibleRect(rb)) continue;
                    Rect overlap = new Rect(ra);
                    if (overlap.intersect(rb) && overlap.width() > density && overlap.height() > density) {
                        issues.add("Visible sibling text/control overlap: " + shortLabel(a) + " / " + shortLabel(b));
                    }
                }
            }
            if (requireSingleLineGameNavigation && navigationLayouts.length() != 2) {
                issues.add("Large-font game navigation audit requires both Collection and Settings native buttons");
            }
            JSONObject boardGeometry = measureBoardGeometry(issues);
            JSONObject value = new JSONObject();
            value.put("name", name); value.put("fontScale", current.getResources().getConfiguration().fontScale);
            value.put("orientation", current.getResources().getConfiguration().orientation);
            value.put("nativeTargets", targets); value.put("textLayouts", texts);
            value.put("boardGeometry", boardGeometry); value.put("boardLayoutSettlement", boardLayoutSettlement);
            value.put("singleLineGameNavigationRequired", requireSingleLineGameNavigation);
            value.put("gameNavigationLayouts", navigationLayouts);
            value.put("issues", new JSONArray(issues)); value.put("views", views);
            value.put("limits", "Measured native bounds; scroll-edge vertical clipping allowed. Landscape board may exceed the actual viewport only at minimum 48dp cell height (one-pixel rounding tolerance). Horizontal board scrolling allowed. No pixel contrast, TalkBack, touch hit-testing, or full accessibility certification.");
            return value;
        });
        audits.put(audit);
        writeJSON(new File(evidence, name + "-native-layout.json"), audit);
        check("Native bounds/layout audit: " + name, audit.getJSONArray("issues").length() == 0,
                audit.getJSONArray("issues").toString());
    }

    /** Read the actual laid-out grid and scroll viewport; does not reproduce BoardView sizing. */
    private JSONObject measureBoardGeometry(List<String> issues) throws Exception {
        JSONObject value = new JSONObject();
        GridLayout grid = findBoardGrid();
        value.put("present", grid != null);
        value.put("selector", "GridLayout ancestor of native cell whose content description starts with Row ");
        if (grid == null) return value;
        ScrollView page = inputVerticalAncestor(grid);
        if (page == null) { issues.add("Native board has no vertical ScrollView ancestor"); return value; }
        float density = grid.getResources().getDisplayMetrics().density;
        int orientation = grid.getResources().getConfiguration().orientation;
        int minimumCellPx = Math.round(48 * density);
        final int roundingTolerancePx = 1;
        Rect viewport = boardViewport(page);
        InputTarget target = inputTarget(grid);
        Rect visible = new Rect(target.visible);
        if (!visible.intersect(viewport)) visible.setEmpty();
        JSONArray cells = new JSONArray();
        int minWidth = Integer.MAX_VALUE, maxWidth = 0, minHeight = Integer.MAX_VALUE, maxHeight = 0;
        for (int i = 0; i < grid.getChildCount(); i++) {
            View cell = grid.getChildAt(i);
            if (!description(cell).startsWith("Row ")) continue;
            minWidth = Math.min(minWidth, cell.getWidth()); maxWidth = Math.max(maxWidth, cell.getWidth());
            minHeight = Math.min(minHeight, cell.getHeight()); maxHeight = Math.max(maxHeight, cell.getHeight());
            JSONObject dimensions = new JSONObject(); dimensions.put("description", description(cell));
            dimensions.put("widthPx", cell.getWidth()); dimensions.put("heightPx", cell.getHeight());
            dimensions.put("widthDp", cell.getWidth() / density); dimensions.put("heightDp", cell.getHeight() / density);
            cells.put(dimensions);
        }
        if (cells.length() == 0) { minWidth = 0; minHeight = 0; issues.add("Native board grid exposes no measured cells"); }
        int viewportHeight = viewport.height();
        boolean fitsVertically = grid.getHeight() <= viewportHeight + roundingTolerancePx;
        boolean fitsHorizontally = grid.getWidth() <= viewport.width() + roundingTolerancePx;
        boolean cellsAtMinimumHeight = cells.length() > 0 && minHeight >= minimumCellPx - roundingTolerancePx
                && maxHeight <= minimumCellPx + roundingTolerancePx;
        boolean minimumOverflow = !fitsVertically && cellsAtMinimumHeight;
        if (viewportHeight <= 0) issues.add("Native board ScrollView has no visible content viewport");
        if (orientation == Configuration.ORIENTATION_LANDSCAPE && !fitsVertically && !cellsAtMinimumHeight) {
            issues.add("Landscape grid taller than actual ScrollView content viewport while cells are not at 48dp minimum: grid="
                    + grid.getHeight() + "px, viewport=" + viewportHeight + "px, cell heights="
                    + minHeight + ".." + maxHeight + "px, minimum=" + minimumCellPx + "px (tolerance1px)");
        }
        value.put("orientation", orientation); value.put("density", density);
        value.put("gridWidthPx", grid.getWidth()); value.put("gridHeightPx", grid.getHeight());
        value.put("gridWidthDp", grid.getWidth() / density); value.put("gridHeightDp", grid.getHeight() / density);
        value.put("gridPaddingTopPx", grid.getPaddingTop()); value.put("gridPaddingBottomPx", grid.getPaddingBottom());
        value.put("scrollViewHeightPx", page.getHeight()); value.put("scrollPaddingTopPx", page.getPaddingTop());
        value.put("scrollPaddingBottomPx", page.getPaddingBottom());
        value.put("contentViewportHeightPx", Math.max(0, page.getHeight() - page.getPaddingTop() - page.getPaddingBottom()));
        value.put("visibleContentViewportHeightPx", viewportHeight); value.put("visibleContentViewportHeightDp", viewportHeight / density);
        value.put("contentViewportScreenBounds", viewport.flattenToString());
        value.put("gridScreenBounds", target.full.flattenToString()); value.put("gridVisibleScreenBounds", visible.flattenToString());
        value.put("cellCount", cells.length()); value.put("cells", cells);
        value.put("minimumCellWidthPx", minWidth); value.put("maximumCellWidthPx", maxWidth);
        value.put("minimumCellHeightPx", minHeight); value.put("maximumCellHeightPx", maxHeight);
        value.put("touchMinimum48DpPx", minimumCellPx); value.put("roundingTolerancePx", roundingTolerancePx);
        value.put("fitsVerticalViewport", fitsVertically); value.put("fitsHorizontalViewport", fitsHorizontally);
        value.put("allCellHeightsAtMinimum", cellsAtMinimumHeight); value.put("permittedMinimumCellOverflow", minimumOverflow);
        value.put("gridTopVisible", !visible.isEmpty() && visible.top <= target.full.top + roundingTolerancePx);
        value.put("fullGridHeightVisible", visible.height() >= grid.getHeight() - roundingTolerancePx);
        value.put("fullGridVisible", visible.height() >= grid.getHeight() - roundingTolerancePx
                && visible.width() >= grid.getWidth() - roundingTolerancePx);
        value.put("method", "Independent measured native invariant; grid includes its padding and gaps; viewport is ScrollView content area clipped to its actual visible bounds; system insets are not subtracted twice");
        return value;
    }

    private GridLayout findBoardGrid() {
        for (View view : nativeViews()) {
            if (!description(view).startsWith("Row ")) continue;
            ViewParent parent = view.getParent();
            while (parent instanceof View) {
                if (parent instanceof GridLayout) return (GridLayout) parent;
                parent = parent.getParent();
            }
        }
        return null;
    }

    private Rect boardViewport(ScrollView page) {
        InputTarget bounds = inputTarget(page);
        Rect viewport = new Rect(bounds.full.left + page.getPaddingLeft(), bounds.full.top + page.getPaddingTop(),
                bounds.full.right - page.getPaddingRight(), bounds.full.bottom - page.getPaddingBottom());
        if (!viewport.intersect(bounds.visible)) viewport.setEmpty();
        return viewport;
    }

    private JSONObject settleBoardGeometry() throws Exception {
        long begin = SystemClock.uptimeMillis(), until = Math.min(deadline, begin + 2_000);
        JSONObject result = new JSONObject();
        if (main(this::findBoardGrid) == null) { result.put("boardPresent", false); return result; }
        result.put("boardPresent", true);
        String previous = null; int matches = 0, attempts = 0; long sameSince = 0;
        while (SystemClock.uptimeMillis() < until) {
            String signature = main(() -> {
                GridLayout grid = findBoardGrid();
                ScrollView page = grid == null ? null : inputVerticalAncestor(grid);
                if (grid == null || page == null || !grid.isLaidOut() || grid.isLayoutRequested()
                        || page.isLayoutRequested() || grid.getWidth() <= 0 || grid.getHeight() <= 0) return null;
                StringBuilder measured = new StringBuilder();
                measured.append(grid.getResources().getConfiguration().orientation).append(':')
                        .append(inputTarget(grid).full.flattenToString()).append(':').append(boardViewport(page).flattenToString());
                for (int i = 0; i < grid.getChildCount(); i++) {
                    View cell = grid.getChildAt(i); measured.append(':').append(cell.getWidth()).append('x').append(cell.getHeight());
                }
                return measured.toString();
            });
            attempts++;
            long now = SystemClock.uptimeMillis();
            if (signature != null && signature.equals(previous)) matches++;
            else { matches = signature == null ? 0 : 1; sameSince = now; previous = signature; }
            if (matches >= 3 && now - sameSince >= 150) {
                result.put("attempts", attempts); result.put("stableGeometrySpanMs", now - sameSince);
                result.put("settlingElapsedMs", now - begin); result.put("measuredSignature", signature); return result;
            }
            SystemClock.sleep(Math.min(50, Math.max(0, until - SystemClock.uptimeMillis())));
        }
        throw new IllegalStateException("Board geometry did not settle within2s; attempts=" + attempts + "; last=" + previous);
    }

    /** Callback-scope evidence framing only; never used by the synthetic input scope. */
    private void captureLandscapeBoard(String name) throws Exception {
        settleBoardGeometry();
        GridLayout grid = main(this::findBoardGrid);
        if (grid == null) throw new IllegalStateException("Landscape board evidence has no native grid");
        ScrollView page = main(() -> inputVerticalAncestor(grid));
        if (page == null) throw new IllegalStateException("Landscape board evidence has no vertical viewport");
        main(() -> {
            Rect viewport = boardViewport(page);
            page.scrollBy(0, inputTarget(grid).full.top - viewport.top);
            return null;
        });
        stable();
        JSONObject settlement = settleBoardGeometry();
        List<String> issues = new ArrayList<>();
        JSONObject framing = main(() -> measureBoardGeometry(issues));
        framing.put("name", name); framing.put("layoutSettlement", settlement);
        framing.put("framingAction", "Callback-scope evidence only: vertical ScrollView.scrollBy aligns the measured grid top to the measured viewport top; no gameplay state is changed");
        if (framing.getInt("orientation") != Configuration.ORIENTATION_LANDSCAPE) issues.add("Landscape board capture requested outside landscape");
        if (!framing.getBoolean("gridTopVisible")) issues.add("Grid top is not visible after measured top alignment");
        if (framing.getBoolean("fitsVerticalViewport") && !framing.getBoolean("fullGridHeightVisible")) {
            issues.add("Grid fits the vertical viewport but its full height is not visible after top alignment");
        }
        if (framing.getBoolean("fitsVerticalViewport") && framing.getBoolean("fitsHorizontalViewport")
                && !framing.getBoolean("fullGridVisible")) issues.add("Grid fits both viewport dimensions but is not fully visible");
        framing.put("issues", new JSONArray(issues)); landscapeBoardFraming.put(framing);
        writeJSON(new File(evidence, name + "-board-framing.json"), framing);
        check("Landscape board evidence framing: " + name, issues.isEmpty(),
                issues.isEmpty() ? framing.getBoolean("fullGridVisible") ? "Full native grid visible before settled capture"
                        : "Minimum-size overflow retained and measured; full-grid visibility is not claimed" : issues.toString());
        capture(name);
    }

    private void auditDialog(String name) throws Exception {
        stable();
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null) throw new IllegalStateException("Dialog tree unavailable");
        JSONObject result = new JSONObject(); JSONArray nodes = new JSONArray(); List<String> issues = new ArrayList<>();
        try {
            check("Dialog belongs to target app", TARGET.contentEquals(root.getPackageName() == null ? "" : root.getPackageName()), String.valueOf(root.getPackageName()));
            float density = main(() -> current.getResources().getDisplayMetrics().density);
            collectAX(root, nodes, issues, density);
            result.put("name", name); result.put("nodes", nodes); result.put("issues", new JSONArray(issues));
            result.put("limits", "Visible accessibility-node labels and 48dp bounds only; no pixel contrast or full text-layout audit of dialog windows.");
        } finally { root.recycle(); }
        writeJSON(new File(evidence, name + "-accessibility-nodes.json"), result);
        check("Dialog native accessibility bounds: " + name, issues.isEmpty(), issues.toString());
    }

    private void collectAX(AccessibilityNodeInfo node, JSONArray nodes, List<String> issues, float density) throws Exception {
        Rect bounds = new Rect(); node.getBoundsInScreen(bounds);
        String label = node.getText() == null ? "" : node.getText().toString();
        String description = node.getContentDescription() == null ? "" : node.getContentDescription().toString();
        JSONObject item = new JSONObject(); item.put("class", String.valueOf(node.getClassName()));
        item.put("text", label); item.put("description", description); item.put("bounds", bounds.flattenToString());
        item.put("visible", node.isVisibleToUser()); item.put("clickable", node.isClickable()); nodes.put(item);
        if (node.isVisibleToUser() && node.isClickable()) {
            if (label.isEmpty() && description.isEmpty()) issues.add("Unlabeled dialog control");
            if (bounds.width() / density < 47.5f || bounds.height() / density < 47.5f) issues.add("Dialog target below 48dp: " + label);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) { try { collectAX(child, nodes, issues, density); } finally { child.recycle(); } }
        }
    }

    private static boolean ancestor(View possible, View child) {
        ViewParent parent = child.getParent();
        while (parent instanceof View) { if (parent == possible) return true; parent = parent.getParent(); }
        return false;
    }

    private static boolean horizontalScrollerAncestor(View child) {
        ViewParent parent = child.getParent();
        while (parent instanceof View) {
            if (parent instanceof HorizontalScrollView) return true;
            parent = parent.getParent();
        }
        return false;
    }

    private View findText(String value) throws Exception { return main(() -> findNative(v -> value.equals(text(v)))); }
    private View findTextStarting(String value) throws Exception { return main(() -> findNative(v -> text(v).startsWith(value))); }
    private View findTextContaining(String value) throws Exception { return main(() -> findNative(v -> text(v).contains(value))); }
    private interface ViewFilter { boolean matches(View view); }

    private View findNative(ViewFilter wanted) {
        if (current == null || current.isDestroyed()) return null;
        for (View view : nativeViews()) if (view.isShown() && wanted.matches(view)) return view;
        return null;
    }

    private List<View> nativeViews() {
        List<View> values = new ArrayList<>();
        if (current != null && !current.isDestroyed()) collectViews(current.getWindow().getDecorView(), values);
        return values;
    }

    private void collectViews(View view, List<View> values) {
        values.add(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collectViews(group.getChildAt(i), values);
        }
    }

    private static String text(View view) { return view instanceof TextView ? ((TextView) view).getText().toString() : ""; }
    private static String description(View view) { return view.getContentDescription() == null ? "" : view.getContentDescription().toString(); }
    private static String shortLabel(View view) {
        String label = text(view).isEmpty() ? description(view) : text(view);
        return label.length() > 100 ? label.substring(0, 100) : label;
    }

    private View awaitView(ViewFilter filter, long timeout) throws Exception {
        AtomicReference<View> found = new AtomicReference<>();
        await("Requested native view appears", () -> {
            found.set(main(() -> findNative(filter)));
            return found.get() != null;
        }, timeout);
        return found.get();
    }

    private interface Condition { boolean matches() throws Exception; }
    private interface SaveCondition { boolean matches(ProgressState state); }

    private void await(String label, Condition condition, long timeout) throws Exception {
        long until = Math.min(deadline, SystemClock.uptimeMillis() + timeout);
        while (SystemClock.uptimeMillis() < until) {
            deadline();
            if (condition.matches()) return;
            SystemClock.sleep(40);
        }
        check(label, false, "Condition timed out after " + timeout + "ms");
    }

    private void awaitSaved(String label, SaveCondition predicate) throws Exception {
        await(label, () -> {
            try { return predicate.matches(SaveCodec.decode(readFile(saveFile(), SaveCodec.MAX_FILE_BYTES))); }
            catch (Exception pendingWrite) { return false; }
        }, 10_000);
        check(label, true, "Read-only decode of app-owned progress.bin after native actions");
    }

    private File saveFile() { return new File(new File(getTargetContext().getFilesDir(), "luma-progress"), "progress.bin"); }

    private <T> T main(Callable<T> body) throws Exception {
        AtomicReference<T> value = new AtomicReference<>(); AtomicReference<Throwable> error = new AtomicReference<>();
        runOnMainSync(() -> { try { value.set(body.call()); } catch (Throwable problem) { error.set(problem); } });
        if (error.get() != null) throw new IllegalStateException("Native view operation failed", error.get());
        return value.get();
    }

    private void stable() {
        deadline();
        waitForIdleSync();
        SystemClock.sleep(55);
        waitForIdleSync();
    }

    private void deadline() {
        if (SystemClock.uptimeMillis() >= deadline) throw new IllegalStateException("270-second native QA budget exceeded");
    }

    private void check(String name, boolean success, String detail) {
        if (success) passed++; else failed++;
        addCheck(name, success, detail);
        if (!success) throw new CheckFailure(name + ": " + detail);
    }

    private void addCheck(String name, boolean success, String detail) {
        try {
            JSONObject entry = new JSONObject(); entry.put("name", name); entry.put("passed", success);
            entry.put("detail", detail); entry.put("elapsedMs", SystemClock.uptimeMillis() - started); checks.put(entry);
            if (!success || name.contains("completion persisted")) {
                Bundle update = new Bundle(); update.putString("stream", (success ? "PASS " : "FAIL ") + name + "\n");
                sendStatus(0, update);
            }
        } catch (Exception ignored) { }
    }

    private void capture(String name) throws Exception {
        long begin = SystemClock.uptimeMillis();
        JSONObject stability = new JSONObject();
        stability.put("name", name); stability.put("status", "CAPTURING");
        stability.put("startedElapsedMs", begin - started);
        stability.put("method", "Consecutive full UiAutomation screenshots compared with Bitmap.sameAs on the instrumentation thread; native geometry read before and after each frame");
        stability.put("limit", "Pixel stability does not establish visual correctness, animation quality, frame-time performance, or physical-device acceptance. System animations are unchanged.");
        captureStability.put(stability);
        Bitmap bitmap = null;
        String problem = null;
        try {
            bitmap = settledScreenshot(stability);
            File file = new File(evidence, name + ".png");
            if (file.exists()) throw new IllegalStateException("Refusing to overwrite existing screenshot " + file.getName());
            try (FileOutputStream output = new FileOutputStream(file)) {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IllegalStateException("Screenshot encoding failed");
                output.flush(); output.getFD().sync();
            }
            JSONObject result = new JSONObject(); result.put("file", file.getName()); result.put("width", bitmap.getWidth());
            result.put("height", bitmap.getHeight()); result.put("bytes", file.length());
            result.put("sha256", sha256(readFile(file, 64 * 1024 * 1024)));
            result.put("stabilityFile", name + "-capture-stability.json");
            result.put("stableFrames", stability.getInt("stableFrames"));
            result.put("stableSpanMs", stability.getLong("stableSpanMs"));
            screenshots.put(result); stability.put("status", "PASSED");
        } catch (Throwable captureError) {
            problem = captureError.getClass().getSimpleName() + ": " + String.valueOf(captureError.getMessage());
            stability.put("status", "FAILED"); stability.put("exception", problem);
        } finally {
            if (bitmap != null) bitmap.recycle();
            stability.put("totalElapsedMs", SystemClock.uptimeMillis() - begin);
        }
        try {
            File metadata = new File(evidence, name + "-capture-stability.json");
            if (metadata.exists()) throw new IllegalStateException("Refusing to overwrite capture metadata " + metadata.getName());
            writeJSON(metadata, stability);
        } catch (Exception metadataError) {
            String detail = metadataError.getClass().getSimpleName() + ": " + String.valueOf(metadataError.getMessage());
            stability.put("metadataException", detail); stability.put("status", "FAILED");
            problem = problem == null ? detail : problem + "; metadata: " + detail;
        }
        // Record failures here as well as in the outer runner. If a later diagnostic capture
        // also fails, both capture records/checks remain in report.json and their sidecars.
        check("Stable compositor screenshot: " + name, problem == null,
                problem == null ? stability.getInt("stableFrames") + " identical frames across "
                        + stability.getLong("stableSpanMs") + "ms; geometry verified before/after"
                        : problem);
    }

    private Bitmap settledScreenshot(JSONObject stability) throws Exception {
        return settledScreenshot(stability, null);
    }

    private Bitmap settledScreenshot(JSONObject stability, View inputView) throws Exception {
        final long maximumWait = 6_000;
        final long minimumStableSpan = 500;
        final long sampleInterval = 100;
        final int minimumFrames = 3;
        long begin = SystemClock.uptimeMillis();
        long until = Math.min(deadline, begin + maximumWait);
        stability.put("maximumWaitMs", maximumWait); stability.put("effectiveWaitMs", Math.max(0, until - begin));
        stability.put("sampleIntervalMs", sampleInterval); stability.put("minimumStableSpanMs", minimumStableSpan);
        stability.put("minimumIdenticalFrames", minimumFrames);
        JSONArray attempts = new JSONArray(); stability.put("attempts", attempts);
        Bitmap previous = null;
        CaptureGeometry previousGeometry = null;
        InputTapGeometry previousInputGeometry = null;
        long stableSince = 0;
        int identicalFrames = 0;
        try {
            while (SystemClock.uptimeMillis() < until) {
                JSONObject attempt = new JSONObject(); attempts.put(attempt);
                attempt.put("number", attempts.length()); attempt.put("startedElapsedMs", SystemClock.uptimeMillis() - begin);
                Bitmap frame = null;
                try {
                    CaptureGeometry before = main(this::captureGeometry);
                    attempt.put("geometryBefore", before.toJSON());
                    InputTapGeometry inputBefore = inputView == null ? null : main(() -> inputTapGeometry(inputView));
                    if (inputBefore != null) attempt.put("inputGeometryBefore", inputBefore.evidence);
                    long screenshotStart = SystemClock.uptimeMillis();
                    frame = automation.takeScreenshot();
                    long capturedAt = SystemClock.uptimeMillis();
                    attempt.put("screenshotElapsedMs", capturedAt - begin);
                    attempt.put("screenshotCallMs", capturedAt - screenshotStart);
                    CaptureGeometry after = main(this::captureGeometry);
                    attempt.put("geometryAfter", after.toJSON());
                    InputTapGeometry inputAfter = inputView == null ? null : main(() -> inputTapGeometry(inputView));
                    if (inputAfter != null) attempt.put("inputGeometryAfter", inputAfter.evidence);
                    boolean geometryUnchanged = before.matches(after);
                    boolean inputGeometryUnchanged = inputView == null || inputBefore.matches(inputAfter);
                    String invalid = frame == null ? "UiAutomation returned no bitmap"
                            : !geometryUnchanged ? "Native geometry changed during screenshot"
                            : !inputGeometryUnchanged ? "Input target or scroll-ancestor geometry is changing or not ready"
                            : after.invalidReason(frame);
                    attempt.put("geometryUnchanged", geometryUnchanged);
                    if (inputView != null) attempt.put("inputGeometryUnchangedAndReady", inputGeometryUnchanged);
                    attempt.put("frameWidth", frame == null ? JSONObject.NULL : frame.getWidth());
                    attempt.put("frameHeight", frame == null ? JSONObject.NULL : frame.getHeight());
                    attempt.put("bitmapConfig", frame == null ? JSONObject.NULL : String.valueOf(frame.getConfig()));
                    attempt.put("geometryValid", invalid == null);
                    attempt.put("rejection", invalid == null ? JSONObject.NULL : invalid);
                    long comparisonStart = SystemClock.uptimeMillis();
                    boolean same = invalid == null && previous != null && previousGeometry != null
                            && previousGeometry.matches(after)
                            && (inputView == null || previousInputGeometry != null && previousInputGeometry.matches(inputAfter))
                            && frame.sameAs(previous);
                    attempt.put("comparisonMs", SystemClock.uptimeMillis() - comparisonStart);
                    attempt.put("sameAsPrevious", same);
                    if (invalid == null) {
                        if (same) identicalFrames++;
                        else { identicalFrames = 1; stableSince = capturedAt; }
                    } else { identicalFrames = 0; stableSince = 0; }
                    long stableSpan = identicalFrames == 0 ? 0 : capturedAt - stableSince;
                    attempt.put("identicalFrames", identicalFrames); attempt.put("stableSpanMs", stableSpan);
                    attempt.put("finishedElapsedMs", SystemClock.uptimeMillis() - begin);
                    if (previous != null) { previous.recycle(); previous = null; }
                    if (invalid == null) {
                        previous = frame; frame = null; previousGeometry = after; previousInputGeometry = inputAfter;
                    } else { previousGeometry = null; previousInputGeometry = null; }
                    if (identicalFrames >= minimumFrames && stableSpan >= minimumStableSpan
                            && SystemClock.uptimeMillis() <= until) {
                        stability.put("stableFrames", identicalFrames); stability.put("stableSpanMs", stableSpan);
                        stability.put("settlingElapsedMs", SystemClock.uptimeMillis() - begin);
                        stability.put("acceptedAttempt", attempts.length()); stability.put("acceptedGeometry", after.toJSON());
                        if (inputAfter != null) {
                            stability.put("acceptedInputGeometry", inputAfter.evidence);
                            stability.put("acceptedInputSignature", inputAfter.signature);
                        }
                        Bitmap result = previous; previous = null; return result;
                    }
                } catch (Exception sampleError) {
                    attempt.put("exception", sampleError.getClass().getSimpleName() + ": " + String.valueOf(sampleError.getMessage()));
                    throw sampleError;
                } finally {
                    if (frame != null) frame.recycle();
                }
                long remaining = until - SystemClock.uptimeMillis();
                if (remaining > 0) SystemClock.sleep(Math.min(sampleInterval, remaining));
            }
            stability.put("settlingElapsedMs", SystemClock.uptimeMillis() - begin);
            throw new IllegalStateException("No geometry-valid, stable compositor image within "
                    + Math.max(0, until - begin) + "ms; attempts=" + attempts.length()
                    + "; last identical-frame count=" + identicalFrames);
        } finally {
            if (previous != null) previous.recycle();
        }
    }

    @SuppressWarnings("deprecation")
    private CaptureGeometry captureGeometry() {
        Activity activity = current;
        if (activity == null || activity.isDestroyed() || activity.getWindow() == null) return new CaptureGeometry();
        View decor = activity.getWindow().getDecorView();
        if (!decor.isAttachedToWindow()) return new CaptureGeometry();
        Display display = activity.getWindowManager().getDefaultDisplay();
        if (display == null) return new CaptureGeometry();
        Point realSize = new Point(); display.getRealSize(realSize);
        return new CaptureGeometry(activity.getResources().getConfiguration().orientation,
                activity.getRequestedOrientation(), display.getDisplayId(), display.getRotation(),
                realSize.x, realSize.y, decor.getWidth(), decor.getHeight());
    }

    private static final class CaptureGeometry {
        final boolean available;
        final int orientation, requestedOrientation, displayId, displayRotation, displayWidth, displayHeight, decorWidth, decorHeight;
        CaptureGeometry() {
            available = false; orientation = Configuration.ORIENTATION_UNDEFINED;
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
            displayId = -1; displayRotation = -1; displayWidth = 0; displayHeight = 0; decorWidth = 0; decorHeight = 0;
        }
        CaptureGeometry(int orientation, int requestedOrientation, int displayId, int displayRotation,
                        int displayWidth, int displayHeight, int decorWidth, int decorHeight) {
            available = true; this.orientation = orientation; this.requestedOrientation = requestedOrientation;
            this.displayId = displayId; this.displayRotation = displayRotation;
            this.displayWidth = displayWidth; this.displayHeight = displayHeight;
            this.decorWidth = decorWidth; this.decorHeight = decorHeight;
        }
        boolean matches(CaptureGeometry other) {
            return other != null && available && other.available && orientation == other.orientation
                    && requestedOrientation == other.requestedOrientation && displayId == other.displayId
                    && displayRotation == other.displayRotation && displayWidth == other.displayWidth
                    && displayHeight == other.displayHeight && decorWidth == other.decorWidth && decorHeight == other.decorHeight;
        }
        int expectedOrientation() {
            if (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    || requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE) return Configuration.ORIENTATION_LANDSCAPE;
            if (requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    || requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT) return Configuration.ORIENTATION_PORTRAIT;
            return orientation;
        }
        String invalidReason(Bitmap bitmap) {
            if (!available) return "Activity/display geometry unavailable";
            if (displayId != Display.DEFAULT_DISPLAY) return "Full-display capture validation supports only the default display";
            if (displayWidth <= 0 || displayHeight <= 0 || decorWidth <= 0 || decorHeight <= 0) return "Native dimensions are not laid out";
            if (bitmap.getWidth() != displayWidth || bitmap.getHeight() != displayHeight) return "Bitmap dimensions do not match rotated real display dimensions";
            if (decorWidth > displayWidth || decorHeight > displayHeight) return "Activity decor extends beyond the current display dimensions";
            int expected = expectedOrientation();
            if (orientation != expected) return "Configured orientation does not match explicit Activity request";
            if (expected == Configuration.ORIENTATION_LANDSCAPE) {
                if (bitmap.getWidth() <= bitmap.getHeight() || decorWidth <= decorHeight) return "Landscape bitmap/decor aspect not reached";
            } else if (expected == Configuration.ORIENTATION_PORTRAIT) {
                if (bitmap.getHeight() <= bitmap.getWidth() || decorHeight <= decorWidth) return "Portrait bitmap/decor aspect not reached";
            } else return "Native orientation is undefined";
            return null;
        }
        JSONObject toJSON() throws Exception {
            JSONObject value = new JSONObject(); value.put("available", available); value.put("orientation", orientation);
            value.put("requestedOrientation", requestedOrientation); value.put("expectedOrientation", expectedOrientation());
            value.put("displayId", displayId); value.put("displayRotation", displayRotation);
            value.put("displayWidth", displayWidth); value.put("displayHeight", displayHeight);
            value.put("decorWidth", decorWidth); value.put("decorHeight", decorHeight);
            value.put("dimensionSource", "Display.getRealSize: full, rotation-adjusted app-accessible default-display region; fullscreen phone evidence only");
            return value;
        }
    }

    private void finishReport() {
        try {
            report.put("status", failed == 0 && failure == null ? "PASSED" : "FAILED");
            report.put("scope", scope); report.put("passedChecks", passed); report.put("failedChecks", failed);
            report.put("nativeActions", actions); report.put("campaignLightsCompletedThisRun", lightsCompleted);
            report.put("elapsedMs", SystemClock.uptimeMillis() - started); report.put("failure", failure == null ? JSONObject.NULL : failure);
            report.put("checks", checks); report.put("screenshots", screenshots); report.put("nativeLayoutAudits", audits);
            report.put("captureStability", captureStability);
            report.put("landscapeBoardFraming", landscapeBoardFraming);
            report.put("injectedInputEvents", inputEvents);
            report.put("inputTargetSettling", inputTargetSettling);
            if (evidence != null) writeJSON(new File(evidence, "report.json"), report);
        } catch (Exception writeFailure) {
            failed++; failure = "Could not preserve report: " + writeFailure;
        }
        Bundle result = new Bundle(); result.putInt("passed", passed); result.putInt("failed", failed);
        result.putInt("actions", actions); result.putString("scope", scope);
        result.putString("report", evidence == null ? "unavailable" : new File(evidence, "report.json").getAbsolutePath());
        result.putString("stream", "Luma native " + scope + ": " + passed + " passed checks, " + failed + " failed checks. "
                + (failure == null ? "" : failure) + "\nReport: " + result.getString("report") + "\n");
        finish(failed == 0 && failure == null ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    private static void writeJSON(File file, JSONObject value) throws Exception {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write((value.toString(2) + "\n").getBytes(StandardCharsets.UTF_8)); out.flush(); out.getFD().sync();
        }
    }

    private static byte[] readFile(File file, int maximum) throws Exception {
        if (file.length() > maximum) throw new IllegalStateException("Evidence exceeds read bound");
        try (FileInputStream in = new FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() > maximum - count) throw new IllegalStateException("Evidence exceeds read bound");
                out.write(buffer, 0, count);
            }
            return out.toByteArray();
        }
    }

    private static String sha256(byte[] bytes) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes); StringBuilder result = new StringBuilder();
        for (byte b : hash) result.append(String.format(Locale.US, "%02x", b & 255));
        return result.toString();
    }

    private static String timestamp() {
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMdd'T'HHmmssSSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC")); return format.format(new Date());
    }

    private static final class CheckFailure extends AssertionError {
        CheckFailure(String detail) { super(detail); }
    }
}
