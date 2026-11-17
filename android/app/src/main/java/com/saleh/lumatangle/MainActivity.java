package com.saleh.lumatangle;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import com.saleh.lumatangle.core.BoardEngine;
import com.saleh.lumatangle.core.BoardEngine.Hint;
import com.saleh.lumatangle.core.BoardEngine.Level;
import com.saleh.lumatangle.core.BoardEngine.Trace;
import com.saleh.lumatangle.core.LevelCatalog;
import com.saleh.lumatangle.core.ProgressState;
import com.saleh.lumatangle.core.ProgressStore;
import com.saleh.lumatangle.core.RewardPreview;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Offline, framework-native Android presentation of the authored Luma Tangle campaign. */
public final class MainActivity extends Activity {
    // A process-wide serial queue also orders the old/new Activity's writes during rotation.
    private static final ExecutorService SAVE_QUEUE = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Only the in-process Activity recreation handoff. Cold launches still read validated disk state. */
    private static final class Continuity {
        ProgressStore store;
        ProgressState state;
        boolean loading;
        boolean initialPresentationDone;
        boolean recoveryRequired;
        boolean saveFailed;
        boolean pendingReset;
        long generation;
        long lastResetGeneration = -1;
        String lastResetDestination;
        WeakReference<MainActivity> host = new WeakReference<>(null);

        MainActivity liveHost() {
            MainActivity value = host.get();
            return value != null && value.alive && !value.isFinishing() ? value : null;
        }
    }
    private Continuity continuity;
    private FrameLayout root;
    private ScrollView page;
    private LinearLayout content;
    private LinearLayout savePanel;
    private TextView saveStatus;
    private ProgressStore store;
    private ProgressState state;
    private RewardPreview preview;
    private boolean recoveryRequired;
    private boolean saveFailed;
    private boolean alive = true;
    private boolean savingChoice;
    private boolean savePanelRendered;
    private boolean renderedRecovery;
    private boolean renderedFailure;
    private String screen = "home";
    private String settingsReturnScreen = "home";
    private int requestedLevel = -1;
    private int restoredScroll;
    private int restoredCell = -1;
    private int highlightedCell = -1;
    private BoardView board;
    private TextView gameStats;
    private TextView gameStatus;
    private LinearLayout completion;
    private Button undoButton;
    private Button hintButton;
    private AlertDialog rewardDialog;
    private OnBackInvokedCallback backCallback;

    @Override protected void onCreate(Bundle savedInstanceState) {
        setTheme(R.style.AppTheme);
        super.onCreate(savedInstanceState);
        Object retained = getLastNonConfigurationInstance();
        continuity = retained instanceof Continuity ? (Continuity) retained : new Continuity();
        continuity.host = new WeakReference<>(this);
        if (savedInstanceState != null) {
            screen = savedInstanceState.getString("destination", "home");
            settingsReturnScreen = savedInstanceState.getString("settingsReturn", "home");
            requestedLevel = savedInstanceState.getInt("level", -1);
            restoredScroll = savedInstanceState.getInt("scroll", 0);
            restoredCell = savedInstanceState.getInt("focusedCell", -1);
            highlightedCell = savedInstanceState.getInt("highlightedCell", -1);
        } else if (BuildConfig.DEBUG && getIntent().hasExtra("openLevel")) {
            requestedLevel = getIntent().getIntExtra("openLevel", 1);
            if (requestedLevel >= 1 && requestedLevel <= LevelCatalog.levels().size()) screen = "game";
            else requestedLevel = -1;
        }
        preview = new RewardPreview(BuildConfig.DEBUG
                && getIntent().getBooleanExtra("enableRewardedPreview", false), !BuildConfig.DEBUG);
        root = new FrameLayout(this);
        root.setBackground(LumaArt.background());
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = bars.left; top = bars.top; right = bars.right; bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft(); top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight(); bottom = insets.getSystemWindowInsetBottom();
                if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                    left = Math.max(left, insets.getDisplayCutout().getSafeInsetLeft());
                    top = Math.max(top, insets.getDisplayCutout().getSafeInsetTop());
                    right = Math.max(right, insets.getDisplayCutout().getSafeInsetRight());
                    bottom = Math.max(bottom, insets.getDisplayCutout().getSafeInsetBottom());
                }
            }
            view.setPadding(left, top, right, bottom);
            return insets;
        });
        setContentView(root);
        // PhoneWindow needs its DecorView before API 30+ exposes the insets controller.
        configureWindow();
        root.requestApplyInsets();
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = this::navigateBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        }
        if (continuity.state != null) {
            adoptContinuity();
            if (!continuity.initialPresentationDone) {
                if (requestedLevel >= 1 && requestedLevel <= LevelCatalog.levels().size()) state.selectedLevel = requestedLevel;
                continuity.initialPresentationDone = true;
            }
            if (savingChoice) {
                showOpening("Keeping your previous files and saving your choice…");
            } else {
                // A reset may have finished after the old Activity saved its navigation Bundle.
                if (savedInstanceState != null && continuity.lastResetDestination != null
                        && (savedInstanceState.getLong("storeGeneration", 0) < continuity.generation
                        || (savedInstanceState.getBoolean("saveChoicePending", false)
                        && savedInstanceState.getLong("storeGeneration", 0) == continuity.lastResetGeneration))) {
                    screen = continuity.lastResetDestination;
                    highlightedCell = -1;
                    restoredScroll = 0;
                    restoredCell = -1;
                }
                showDestination();
                restoreViewport();
            }
            return;
        }
        showOpening("Opening your lights…");
        if (continuity.loading) return;
        continuity.loading = true;
        File saveDirectory = new File(getFilesDir(), "luma-progress");
        final Continuity shared = continuity;
        SAVE_QUEUE.execute(() -> {
            ProgressStore loadedStore = new ProgressStore(saveDirectory);
            ProgressStore.LoadResult loaded = loadedStore.load();
            MAIN.post(() -> {
                shared.loading = false;
                shared.store = loadedStore;
                shared.state = loaded.state;
                shared.recoveryRequired = loaded.recoveryRequired;
                MainActivity host = shared.liveHost();
                if (host == null) return;
                host.adoptContinuity();
                if (host.requestedLevel >= 1 && host.requestedLevel <= LevelCatalog.levels().size()) {
                    host.state.selectedLevel = host.requestedLevel;
                }
                shared.initialPresentationDone = true;
                host.showDestination();
                host.restoreViewport();
            });
        });
    }

    private void adoptContinuity() {
        store = continuity.store;
        state = continuity.state;
        recoveryRequired = continuity.recoveryRequired;
        saveFailed = continuity.saveFailed;
        savingChoice = continuity.pendingReset;
    }

    private void restoreViewport() {
        if (page == null) return;
        page.post(() -> {
            if (!alive || page == null) return;
            page.scrollTo(0, restoredScroll);
            if (board != null && "game".equals(screen)) board.restoreCellFocus(restoredCell);
            restoredScroll = 0; restoredCell = -1;
        });
    }

    @Override public Object onRetainNonConfigurationInstance() {
        return continuity;
    }

    private void configureWindow() {
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            if (getWindow().getInsetsController() != null) getWindow().getInsetsController()
                    .setSystemBarsAppearance(0, android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        if (Build.VERSION.SDK_INT >= 29) getWindow().setNavigationBarContrastEnforced(false);
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putString("destination", screen);
        outState.putString("settingsReturn", settingsReturnScreen);
        outState.putInt("level", state == null ? requestedLevel : state.selectedLevel);
        outState.putInt("scroll", page == null ? 0 : page.getScrollY());
        outState.putInt("focusedCell", board == null ? -1 : board.focusedCell());
        outState.putInt("highlightedCell", highlightedCell);
        outState.putLong("storeGeneration", continuity == null ? 0 : continuity.generation);
        outState.putBoolean("saveChoicePending", continuity != null && continuity.pendingReset);
        super.onSaveInstanceState(outState);
    }

    @Override protected void onPause() {
        super.onPause();
        if (preview != null) {
            preview.cancel();
            preview.setConsent(false);
        }
        if (rewardDialog != null) { rewardDialog.dismiss(); rewardDialog = null; }
    }

    @Override protected void onStop() {
        if (state != null && store != null && !savingChoice) saveProgress();
        super.onStop();
    }

    @Override protected void onDestroy() {
        alive = false;
        if (continuity != null && continuity.host.get() == this) continuity.host = new WeakReference<>(null);
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        }
        super.onDestroy();
    }

    @Override public void onBackPressed() { navigateBack(); }

    private void navigateBack() {
        if (savingChoice) return;
        if (state == null) { finish(); return; }
        if ("settings".equals(screen)) {
            if ("game".equals(settingsReturnScreen)) showGame(state.selectedLevel); else showHome();
        } else if ("game".equals(screen)) showHome();
        else finish();
    }

    private void showDestination() {
        if ("game".equals(screen)) showGame(state.selectedLevel);
        else if ("settings".equals(screen)) showSettings();
        else showHome();
    }

    private void showOpening(String message) {
        root.removeAllViews();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(28), dp(28), dp(28), dp(28));
        box.addView(text("Luma Tangle", 35, LumaArt.INK, true));
        TextView caption = text(message, 17, LumaArt.MUTED, false);
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(0, dp(18), 0, 0);
        box.addView(caption);
        root.addView(box, new FrameLayout.LayoutParams(-1, -1));
        page = null;
    }

    private void beginPage(String destination) {
        screen = destination;
        board = null;
        savePanel = null;
        saveStatus = null;
        savePanelRendered = false;
        root.removeAllViews();
        page = new ScrollView(this);
        page.setFillViewport(true);
        page.setClipToPadding(false);
        page.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        content = new ContentColumn();
        content.setPadding(dp(20), dp(18), dp(20), dp(30));
        ScrollView.LayoutParams params = new ScrollView.LayoutParams(-1, -2);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(content, params);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showHome() {
        beginPage("home");
        LinearLayout nav = row();
        boolean stackedNav = getResources().getConfiguration().fontScale >= 1.3f;
        if (stackedNav) nav.setOrientation(LinearLayout.VERTICAL);
        TextView brand = text("LUMA TANGLE", 13, LumaArt.TEAL, true);
        brand.setLetterSpacing(.13f);
        nav.addView(brand, stackedNav ? new LinearLayout.LayoutParams(-1, -2)
                : new LinearLayout.LayoutParams(0, -2, 1));
        Button settings = button("Settings", false, view -> openSettings());
        LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(stackedNav ? -1 : -2, -2);
        if (stackedNav) settingsParams.topMargin = dp(10);
        nav.addView(settings, settingsParams);
        add(nav, 0);
        TextView title = heading("A little light.\nA new way through.", 35);
        add(title, 24);
        add(text("Turn the channels. Gather every star.\nBring the light home.", 17, LumaArt.MUTED, false), 12);
        LumaArt.ConstellationView art = new LumaArt.ConstellationView(this);
        add(art, 12, dp(142));
        LinearLayout facts = card();
        TextView count = text(state.totalCompleted() + " / " + LevelCatalog.levels().size() + " lights complete", 21, LumaArt.INK, true);
        facts.addView(count);
        TextView detail = text("Four chapters · no timer · play offline", 14, LumaArt.MUTED, false);
        detail.setPadding(0, dp(6), 0, 0);
        facts.addView(detail);
        add(facts, 6);
        int continueId = suggestedLevel();
        Level next = LevelCatalog.level(continueId);
        ProgressState.Session existing = state.sessions.get(continueId);
        boolean started = existing != null && existing.moves > 0;
        String action = state.totalCompleted() == LevelCatalog.levels().size() ? "Revisit " : started ? "Continue " : "Begin ";
        add(button(action + next.name, true, view -> showGame(next.id)), 16);
        if (state.totalCompleted() == 0) add(text("Tap any unlocked channel once to turn it clockwise. Free hints and undo are always available.", 14, LumaArt.MUTED, false), 10);
        add(button("How to play", false, view -> showHelp()), 10);
        addSavePanel();
        add(sectionLabel("YOUR COLLECTION"), 30);
        add(text("Every light is yours to explore.", 16, LumaArt.MUTED, false), 6);
        List<Level> levels = LevelCatalog.levels();
        boolean paired = getResources().getConfiguration().fontScale < 1.35f
                && getResources().getConfiguration().screenWidthDp >= 370;
        for (LevelCatalog.Chapter chapter : LevelCatalog.CHAPTERS) {
            add(heading(String.format(java.util.Locale.US, "%02d", chapter.id) + "  " + chapter.name, 24), 26);
            add(text(chapter.subtitle, 14, LumaArt.MUTED, false), 5);
            LinearLayout currentRow = null;
            int column = 0;
            for (Level level : levels) {
                if (level.chapter != chapter.id) continue;
                Button tile = levelButton(level);
                if (paired) {
                    if (column == 0) { currentRow = row(); add(currentRow, 10); }
                    // Wrap-content rows must measure the card itself, including an odd final
                    // card beside the one-pixel spacer; MATCH_PARENT can collapse that row.
                    LinearLayout.LayoutParams item = new LinearLayout.LayoutParams(0, -2, 1);
                    item.setMargins(column == 0 ? 0 : dp(5), 0, column == 0 ? dp(5) : 0, 0);
                    currentRow.addView(tile, item);
                    column = (column + 1) % 2;
                } else add(tile, 9);
            }
            if (paired && column == 1 && currentRow != null) currentRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        }
        add(text("A quiet puzzle, at your own pace.", 14, LumaArt.MUTED, false), 30);
        content.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
    }

    private int suggestedLevel() {
        return state.continuationLevel();
    }

    private Button levelButton(Level level) {
        boolean completed = state.completed.get(level.id);
        Integer best = state.bestMoves.get(level.id);
        String detail = completed ? "Complete" : "Explore";
        if (completed && best != null) detail += " · " + best + (best == 1 ? " turn" : " turns");
        Button result = button(String.format(java.util.Locale.US, "%02d", level.id) + "  " + level.name + "\n" + detail,
                false, view -> showGame(level.id));
        result.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        result.setMinHeight(dp(82));
        result.setTextSize(15);
        result.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        result.setContentDescription("Light " + level.id + " of 36, " + level.name + ". "
                + (completed ? "Completed. " : "Not yet completed. ") + "Open puzzle.");
        result.setBackground(ripple(completed ? Color.rgb(18, 50, 53) : LumaArt.PANEL,
                completed ? Color.rgb(72, 130, 120) : LumaArt.BORDER, 17));
        return result;
    }

    private void showGame(int levelId) {
        final Level level;
        try { level = LevelCatalog.level(levelId); }
        catch (IllegalArgumentException invalid) { showHome(); return; }
        boolean sameLevel = state.selectedLevel == levelId;
        state.selectedLevel = levelId;
        state.session(level);
        if (!sameLevel) highlightedCell = -1;
        beginPage("game");
        LinearLayout nav = row();
        boolean stackedNav = getResources().getConfiguration().fontScale >= 1.3f;
        Button collectionButton = button("Collection", false, view -> showHome());
        Button settingsButton = button("Settings", false, view -> openSettings());
        if (stackedNav) {
            nav.setOrientation(LinearLayout.VERTICAL);
            nav.addView(collectionButton, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams settingsParams = new LinearLayout.LayoutParams(-1, -2);
            settingsParams.topMargin = dp(9);
            nav.addView(settingsButton, settingsParams);
        } else {
            weighted(nav, collectionButton, true);
            weighted(nav, settingsButton, false);
        }
        add(nav, 0);
        String chapterName = "";
        for (LevelCatalog.Chapter chapter : LevelCatalog.CHAPTERS) if (chapter.id == level.chapter) chapterName = chapter.name;
        add(sectionLabel(chapterName.toUpperCase(java.util.Locale.ROOT) + "  /  " + String.format(java.util.Locale.US, "%02d", level.id)), 24);
        add(heading(level.name, 30), 9);
        add(text(level.subtitle, 16, LumaArt.MUTED, false), 8);
        gameStats = text("", 15, LumaArt.GOLD, true);
        gameStats.setPadding(0, 0, 0, dp(3));
        add(gameStats, 17);
        board = new BoardView(this);
        board.setListener(this::turnCell);
        add(board, 9);
        gameStatus = text("", 15, LumaArt.INK, false);
        gameStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        gameStatus.setPadding(dp(15), dp(13), dp(15), dp(13));
        gameStatus.setBackground(LumaArt.panel(this, LumaArt.PANEL, LumaArt.BORDER, 15));
        add(gameStatus, 15);
        LinearLayout actions = new LinearLayout(this);
        boolean vertical = getResources().getConfiguration().fontScale >= 1.3f;
        actions.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        undoButton = button("Undo", false, view -> undo());
        hintButton = button("Free hint", true, view -> applyHint());
        if (vertical) {
            actions.addView(undoButton, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(9);
            actions.addView(hintButton, p);
        } else { weighted(actions, undoButton, true); weighted(actions, hintButton, false); }
        add(actions, 14);
        LinearLayout secondary = row();
        weighted(secondary, button("Restart", false, view -> confirmRestart()), true);
        weighted(secondary, button("How to play", false, view -> showHelp()), false);
        add(secondary, 9);
        completion = card();
        completion.setBackground(LumaArt.panel(this, Color.rgb(19, 53, 51), Color.rgb(78, 139, 120), 22));
        completion.addView(heading("Beautifully connected.", 26));
        TextView win = text("Every star is lit, and the light has reached its destination.", 16, LumaArt.MUTED, false);
        win.setPadding(0, dp(10), 0, dp(15)); completion.addView(win);
        Button next = button(level.id < LevelCatalog.levels().size() ? "Next light" : "Back to your collection",
                true, view -> { if (level.id < LevelCatalog.levels().size()) showGame(level.id + 1); else showHome(); });
        completion.addView(next, new LinearLayout.LayoutParams(-1, -2));
        add(completion, 20);
        addSavePanel();
        add(text("Filled circle: source · hollow circle: destination\nStar: collect light · number: linked channels · lock: fixed", 13, LumaArt.MUTED, false), 20);
        updateGame(null);
        saveProgress();
        content.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
    }

    private void turnCell(int index) {
        Level level = LevelCatalog.level(state.selectedLevel);
        if (!state.turn(level, index, 1, false)) return;
        highlightedCell = -1;
        haptic();
        String message = level.tiles[index].group == null
                ? "Turned row " + (index / level.size + 1) + ", column " + (index % level.size + 1) + " clockwise."
                : "Turned linked group " + level.tiles[index].group + " together.";
        updateGame(message);
        saveProgress();
    }

    private void applyHint() {
        Level level = LevelCatalog.level(state.selectedLevel);
        Hint hint = BoardEngine.hint(level, state.session(level).rotations);
        if (hint == null) { updateGame("No turn is needed here."); return; }
        if (!state.turn(level, hint.index, hint.steps, true)) return;
        highlightedCell = hint.index;
        haptic();
        updateGame("A little nudge: row " + (hint.index / level.size + 1) + ", column "
                + (hint.index % level.size + 1) + (level.tiles[hint.index].group == null ? " is aligned." : " and its linked channels are aligned."));
        saveProgress();
    }

    private void undo() {
        Level level = LevelCatalog.level(state.selectedLevel);
        if (state.undo(level)) { highlightedCell = -1; haptic(); updateGame("Your previous turn is restored."); saveProgress(); }
    }

    private void confirmRestart() {
        showDialog(new AlertDialog.Builder(this).setTitle("Restart this light?")
                .setMessage("This puzzle’s current turns and undo history will reset. Completed lights and your best records stay saved.")
                .setNegativeButton("Keep playing", (dialog, which) -> { })
                .setPositiveButton("Restart", (dialog, which) -> {
                    state.restart(LevelCatalog.level(state.selectedLevel)); highlightedCell = -1;
                    updateGame("A fresh start. Take your time."); saveProgress();
                }).create());
    }

    private void updateGame(String message) {
        if (board == null || !"game".equals(screen)) return;
        Level level = LevelCatalog.level(state.selectedLevel);
        ProgressState.Session session = state.session(level);
        Trace trace = BoardEngine.trace(level, session.rotations);
        board.setPuzzle(level, session.rotations, trace, state.brighterPaths, state.auroraFrame, highlightedCell);
        gameStats.setText(trace.collectedStars.cardinality() + " / " + level.starCount() + " stars lit  ·  "
                + session.moves + (session.moves == 1 ? "\u00A0turn" : "\u00A0turns")
                + (session.hints > 0 ? "  ·  " + session.hints + (session.hints == 1 ? "\u00A0hint" : "\u00A0hints") : ""));
        String status = trace.solved ? "Light complete. Every star is lit. The next light is ready below."
                : trace.goalReached ? "The destination is connected. Keep every star lit to finish."
                : trace.loopDetected ? "The light circles back. Try turning a channel to open a way through."
                : "Tap an unlocked channel to turn it clockwise. Connect every star to the light.";
        gameStatus.setText(trace.solved || message == null ? status : message + "\n" + status);
        undoButton.setEnabled(!session.history.isEmpty());
        hintButton.setEnabled(!trace.solved && BoardEngine.hint(level, session.rotations) != null);
        completion.setVisibility(trace.solved ? View.VISIBLE : View.GONE);
    }

    private void haptic() {
        if (state.haptics && root != null) root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    private void openSettings() {
        settingsReturnScreen = screen;
        showSettings();
    }

    private void showSettings() {
        beginPage("settings");
        add(button("Back", false, view -> navigateBack()), 0);
        add(sectionLabel("MAKE YOURSELF AT HOME"), 24);
        add(heading("A quieter kind of play.", 32), 9);
        add(text("Choose what feels comfortable. Your puzzles stay available offline.", 16, LumaArt.MUTED, false), 12);
        add(setting("Haptic feedback", "A small response when you turn a channel. Your device’s vibration settings are respected.",
                state.haptics, value -> { state.haptics = value; saveProgress(); }), 24);
        add(setting("Brighter paths", "Increase the brightness and width of lit channels. Shapes and spoken descriptions also identify each tile.",
                state.brighterPaths, value -> { state.brighterPaths = value; saveProgress(); }), 13);
        LinearLayout calm = card();
        calm.addView(text("Still by design", 18, LumaArt.INK, true));
        TextView calmText = text("No timer, flashing lights or looping animation. Text follows your device’s font size. Every board cell supports spoken descriptions and keyboard focus.", 15, LumaArt.MUTED, false);
        calmText.setPadding(0, dp(8), 0, 0); calm.addView(calmText); add(calm, 13);
        add(button("How to play", false, view -> showHelp()), 18);
        addSavePanel();
        if (preview.isEnabled()) addMockCard();
        LinearLayout privacy = card();
        privacy.addView(text("Your progress, on this device", 18, LumaArt.INK, true));
        TextView explanation = text("Gameplay has no network dependency. Your settings and progress are stored in this app’s private storage. This version has no advertising SDK, analytics or account sign-in. System backup may include app data according to the app and device settings.", 15, LumaArt.MUTED, false);
        explanation.setPadding(0, dp(9), 0, 0); privacy.addView(explanation); add(privacy, 22);
        add(sectionLabel("A NEW BEGINNING"), 26);
        add(text("Start the collection again whenever you want. This requires confirmation.", 15, LumaArt.MUTED, false), 7);
        add(button("Reset all progress", false, view -> confirmResetAll()), 12);
        add(text("Luma Tangle\n" + (BuildConfig.DEBUG ? "Android development preview" : "Made for a moment of quiet"), 13, LumaArt.MUTED, false), 28);
        content.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
    }

    private interface ToggleAction { void changed(boolean checked); }

    private LinearLayout setting(String title, String detail, boolean checked, ToggleAction action) {
        LinearLayout box = card();
        Switch control = new Switch(this);
        control.setText(title);
        control.setTextSize(18);
        control.setTextColor(LumaArt.INK);
        control.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        control.setSingleLine(false);
        control.setMinHeight(dp(52));
        control.setSwitchPadding(dp(18));
        control.setThumbTintList(new ColorStateList(new int[][] {new int[] {android.R.attr.state_checked}, new int[] {}},
                new int[] {LumaArt.TEAL, LumaArt.MUTED}));
        control.setTrackTintList(new ColorStateList(new int[][] {new int[] {android.R.attr.state_checked}, new int[] {}},
                new int[] {Color.rgb(53, 114, 105), LumaArt.BORDER}));
        control.setChecked(checked);
        control.setOnCheckedChangeListener((button, value) -> action.changed(value));
        box.addView(control, new LinearLayout.LayoutParams(-1, -2));
        TextView description = text(detail, 14, LumaArt.MUTED, false);
        description.setPadding(0, dp(4), 0, 0);
        box.addView(description);
        return box;
    }

    private void showHelp() {
        LinearLayout help = new LinearLayout(this);
        help.setOrientation(LinearLayout.VERTICAL);
        help.setPadding(dp(22), dp(12), dp(22), dp(20));
        helpStep(help, "01  Turn a channel", "Tap an unlocked tile to turn it clockwise. The filled circle is the source. The hollow circle is the destination.");
        helpStep(help, "02  Follow the light", "Light travels only through connected openings. A star counts when the light actually enters its channel. Connect the destination and every star to finish.");
        helpStep(help, "03  Take your time", "Undo, free hints and restarting are always available. A hint aligns one tile or linked group with a known solution; it is not a penalty or a paid action.");
        helpStep(help, "A few new possibilities", "Locks stay fixed. Numbered tiles belong to a linked group and turn together. Branches divide the light. At a crossing, the two paths pass over and under each other without joining.");
        helpStep(help, "Play in your own way", "Spoken tile descriptions include row, column, openings, light, star and link status. Keyboard arrows move focus and Enter activates a tile. Larger text and both phone orientations are supported by scrolling layouts.");
        ScrollView scroller = new ScrollView(this); scroller.addView(help);
        showDialog(new AlertDialog.Builder(this).setTitle("Let the light through")
                .setView(scroller).setPositiveButton("Let’s play", (dialog, which) -> { }).create());
    }

    private void helpStep(LinearLayout box, String title, String description) {
        TextView label = text(title, 19, LumaArt.TEAL, true);
        label.setPadding(0, dp(18), 0, dp(7));
        if (Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        box.addView(label);
        box.addView(text(description, 16, LumaArt.INK, false));
    }

    private void addSavePanel() {
        saveStatus = text("Progress stays on this device", 12, LumaArt.MUTED, false);
        add(saveStatus, 14);
        savePanel = card();
        savePanel.setBackground(LumaArt.panel(this, Color.rgb(49, 38, 34), Color.rgb(123, 94, 70), 18));
        add(savePanel, 9);
        refreshSaveStatus();
    }

    private void refreshSaveStatus() {
        if (saveStatus != null) saveStatus.setText(recoveryRequired ? "Saved data needs attention"
                : saveFailed ? "Progress has not been saved yet" : "Progress stays on this device");
        if (savePanel == null) return;
        if (savePanelRendered && renderedRecovery == recoveryRequired && renderedFailure == saveFailed) return;
        savePanelRendered = true;
        renderedRecovery = recoveryRequired;
        renderedFailure = saveFailed;
        savePanel.removeAllViews();
        savePanel.setVisibility(recoveryRequired || saveFailed ? View.VISIBLE : View.GONE);
        if (recoveryRequired) {
            savePanel.addView(text("Choose how to continue", 19, LumaArt.WARNING, true));
            TextView warning = text("An existing save could not be used safely. It has not been replaced. You can keep exploring, but new progress remains in this session until you deliberately choose a new save.", 15, LumaArt.INK, false);
            warning.setPadding(0, dp(9), 0, dp(12)); savePanel.addView(warning);
            savePanel.addView(button("Use this progress as a new save", false, view -> confirmRecovery()), new LinearLayout.LayoutParams(-1, -2));
        } else if (saveFailed) {
            savePanel.addView(text("Saving needs attention", 19, LumaArt.WARNING, true));
            TextView warning = text("Your current progress is still available in this session. The previous saved data has not been deliberately reset. Please try saving again before leaving.", 15, LumaArt.INK, false);
            warning.setPadding(0, dp(9), 0, dp(12)); savePanel.addView(warning);
            savePanel.addView(button("Try saving again", false, view -> saveProgress()), new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private void saveProgress() {
        if (store == null || state == null || continuity.pendingReset) return;
        final ProgressState snapshot = state.copy();
        final ProgressStore destination = store;
        final Continuity shared = continuity;
        final long generation = shared.generation;
        SAVE_QUEUE.execute(() -> {
            boolean succeeded = destination.save(snapshot);
            boolean recovery = destination.hasRecovery();
            MAIN.post(() -> {
                // Older writes physically precede reset on SAVE_QUEUE; their UI receipts cannot
                // overwrite the new generation, including while a reset is awaiting completion.
                if (shared.generation != generation || shared.pendingReset) return;
                shared.saveFailed = !succeeded;
                shared.recoveryRequired = recovery;
                MainActivity host = shared.liveHost();
                if (host != null) { host.adoptContinuity(); host.refreshSaveStatus(); }
            });
        });
    }

    private void confirmRecovery() {
        showDialog(new AlertDialog.Builder(this).setTitle("Use the progress shown here?")
                .setMessage("The progress currently shown will become your new active save. Existing recovery files will be kept. This choice will not restore data that could not be read.")
                .setNegativeButton("Keep reviewing", (dialog, which) -> { })
                .setPositiveButton("Use progress", (dialog, which) -> commitNewSave(state.copy(), false)).create());
    }

    private void confirmResetAll() {
        showDialog(new AlertDialog.Builder(this).setTitle("Start the collection again?")
                .setMessage("This resets completed lights, active puzzles, best-turn records, settings and the local cosmetic. Existing recovery copies are preserved. You can cancel and keep playing.")
                .setNegativeButton("Keep progress", (dialog, which) -> { })
                .setPositiveButton("Start again", (dialog, which) -> commitNewSave(new ProgressState(), true)).create());
    }

    private void commitNewSave(ProgressState replacement, boolean returnHome) {
        if (continuity.pendingReset) return;
        final Continuity shared = continuity;
        final ProgressStore destination = store;
        final long generation = ++shared.generation;
        shared.pendingReset = true;
        savingChoice = true;
        final String returnScreen = screen;
        showOpening("Keeping your previous files and saving your choice…");
        SAVE_QUEUE.execute(() -> {
            boolean succeeded = destination.reset(replacement);
            boolean recovery = destination.hasRecovery();
            MAIN.post(() -> {
                if (shared.generation != generation) return;
                shared.pendingReset = false;
                shared.saveFailed = !succeeded;
                shared.recoveryRequired = recovery;
                if (succeeded) shared.state = replacement;
                shared.lastResetGeneration = generation;
                shared.lastResetDestination = succeeded && returnHome ? "home" : returnScreen;
                MainActivity host = shared.liveHost();
                if (host == null) return;
                host.adoptContinuity();
                host.screen = shared.lastResetDestination;
                if (succeeded && returnHome) host.highlightedCell = -1;
                host.restoredScroll = 0;
                host.restoredCell = -1;
                host.showDestination();
            });
        });
    }

    private void addMockCard() {
        LinearLayout mock = card();
        mock.setBackground(LumaArt.panel(this, Color.rgb(37, 35, 56), Color.rgb(104, 87, 130), 20));
        mock.addView(text("Local cosmetic preview", 19, LumaArt.LAVENDER, true));
        TextView detail = text("Developer test only. No ad is served and no network request is made. An optional aurora outline changes the board’s appearance, never its rules, hints or progress.", 15, LumaArt.INK, false);
        detail.setPadding(0, dp(9), 0, dp(13)); mock.addView(detail);
        mock.addView(button(state.auroraFrame ? "Preview the cosmetic again" : "Try the local preview", false,
                view -> offerMock()), new LinearLayout.LayoutParams(-1, -2));
        if (state.auroraFrame) {
            TextView earned = text("Aurora outline is enabled on this device.", 14, LumaArt.TEAL, true);
            earned.setPadding(0, dp(12), 0, dp(10)); mock.addView(earned);
            mock.addView(button("Remove the outline", false, view -> {
                state.auroraFrame = false; saveProgress(); showSettings();
            }), new LinearLayout.LayoutParams(-1, -2));
        }
        add(mock, 22);
    }

    private void offerMock() {
        if (!preview.isEnabled()) return;
        preview.setConsent(false);
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(12), dp(22), dp(12));
        box.addView(text("This is an SDK-free local simulation, not an advertisement or a real consent form. Completing the simulation adds a decorative aurora outline on this device. You can decline without losing anything.", 16, LumaArt.INK, false));
        CheckBox choice = new CheckBox(this);
        choice.setText("Allow this local test for this session");
        choice.setTextColor(LumaArt.INK); choice.setTextSize(16); choice.setMinHeight(dp(64));
        choice.setSingleLine(false); box.addView(choice, new LinearLayout.LayoutParams(-1, -2));
        ScrollView choiceScroll = new ScrollView(this);
        choiceScroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("An optional local preview")
                .setView(choiceScroll).setNegativeButton("No thanks", (d, which) -> preview.cancel())
                .setPositiveButton("Start preview", null).create();
        dialog.setOnShowListener(ignored -> {
            styleDialog(dialog);
            Button start = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            start.setEnabled(false);
            choice.setOnCheckedChangeListener((v, checked) -> { preview.setConsent(checked); start.setEnabled(checked); });
            start.setOnClickListener(view -> {
                long token = preview.request();
                if (token <= 0 || !preview.loaded(token) || !preview.present(token)) { preview.cancel(); dialog.dismiss(); return; }
                dialog.dismiss(); showMockPresentation(token);
            });
        });
        dialog.setOnCancelListener(d -> { preview.cancel(); preview.setConsent(false); });
        rewardDialog = dialog;
        dialog.show();
    }

    private void showMockPresentation(long token) {
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Local simulation is showing")
                .setMessage("No ad has loaded or played. This manual test screen simulates a provider’s earned-reward callback. Cancel earns no cosmetic. Your free offline game is available either way.")
                .setNegativeButton("Cancel", (d, which) -> preview.dismiss(token))
                .setPositiveButton("Simulate earned reward", (d, which) -> {
                    if (preview.earned(token)) { state.auroraFrame = true; saveProgress(); showSettings(); }
                }).create();
        dialog.setOnCancelListener(d -> preview.dismiss(token));
        rewardDialog = dialog;
        showDialog(dialog);
    }

    private void showDialog(AlertDialog dialog) {
        dialog.setOnShowListener(ignored -> styleDialog(dialog));
        dialog.show();
    }

    private void styleDialog(AlertDialog dialog) {
        for (int which : new int[] {AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            Button button = dialog.getButton(which);
            if (button == null) continue;
            button.setTextColor(LumaArt.TEAL);
            button.setAllCaps(false);
            button.setSingleLine(false);
            button.setMinHeight(dp(48));
        }
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private void weighted(LinearLayout row, View child, boolean first) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(first ? 0 : dp(5), 0, first ? dp(5) : 0, 0);
        row.addView(child, p);
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(17), dp(18), dp(17));
        card.setBackground(LumaArt.panel(this, LumaArt.PANEL, LumaArt.BORDER, 21));
        return card;
    }

    private TextView text(String value, float size, int color, boolean medium) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        text.setLineSpacing(dp(3), 1f);
        text.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY);
        text.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        return text;
    }

    private TextView heading(String value, float size) {
        TextView heading = text(value, size, LumaArt.INK, false);
        heading.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        heading.setLineSpacing(dp(1), 1f);
        if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        return heading;
    }

    private TextView sectionLabel(String value) {
        TextView label = text(value, 12, LumaArt.TEAL, true);
        label.setLetterSpacing(.11f);
        if (Build.VERSION.SDK_INT >= 28) label.setAccessibilityHeading(true);
        return label;
    }

    private Button button(String label, boolean primary, View.OnClickListener action) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setSingleLine(false);
        button.setMaxLines(Integer.MAX_VALUE);
        button.setTextSize(16);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setLineSpacing(dp(2), 1f);
        button.setTextColor(new ColorStateList(new int[][] {new int[] {-android.R.attr.state_enabled}, new int[] {}},
                new int[] {primary ? Color.rgb(52, 83, 80) : Color.rgb(146, 170, 181), primary ? Color.rgb(12, 42, 42) : LumaArt.INK}));
        button.setMinHeight(dp(52));
        button.setMinimumHeight(dp(52));
        button.setMinWidth(dp(48));
        button.setPadding(dp(16), dp(12), dp(16), dp(12));
        button.setBackground(ripple(primary ? LumaArt.TEAL : LumaArt.PANEL_LIGHT,
                primary ? LumaArt.TEAL : LumaArt.BORDER, 16));
        button.setStateListAnimator(null);
        button.setOnClickListener(action);
        return button;
    }

    private RippleDrawable ripple(int fill, int stroke, float radius) {
        GradientDrawable background = LumaArt.panel(this, fill, stroke, radius);
        GradientDrawable mask = LumaArt.panel(this, Color.WHITE, Color.WHITE, radius);
        return new RippleDrawable(ColorStateList.valueOf(Color.argb(35, 255, 255, 255)), background, mask);
    }

    private void add(View view, int topMargin) { add(view, topMargin, -2); }

    private void add(View view, int topMargin, int height) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, height);
        p.topMargin = dp(topMargin);
        content.addView(view, p);
    }

    private int dp(float value) { return LumaArt.dp(this, value); }

    /** Keeps long text readable on wide displays while retaining a full scrolling surface. */
    private final class ContentColumn extends LinearLayout {
        ContentColumn() { super(MainActivity.this); setOrientation(VERTICAL); }
        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = Math.min(View.MeasureSpec.getSize(widthMeasureSpec), dp(760));
            super.onMeasure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), heightMeasureSpec);
        }
    }
}
