import com.saleh.lumatangle.core.BoardEngine;
import com.saleh.lumatangle.core.BoardEngine.Hint;
import com.saleh.lumatangle.core.BoardEngine.Kind;
import com.saleh.lumatangle.core.BoardEngine.Level;
import com.saleh.lumatangle.core.BoardEngine.Segment;
import com.saleh.lumatangle.core.BoardEngine.Tile;
import com.saleh.lumatangle.core.BoardEngine.Trace;
import com.saleh.lumatangle.core.LevelCatalog;
import com.saleh.lumatangle.core.ProgressState;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Standalone host-Java assertions. These tests do not establish native Android/device acceptance. */
public final class CoreTests {
    private static int assertions;
    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        long started = System.nanoTime();
        run("ports and normalized rotations", CoreTests::ports);
        run("corner illumination and exact beam segments", CoreTests::corner);
        run("closed entry cannot collect a star", CoreTests::closedEntry);
        run("splitter requires every star as well as the goal", CoreTests::splitter);
        run("crossing never turns or splits", CoreTests::singleCrossing);
        run("independent beams cross without mixing", CoreTests::twoAxisCrossing);
        run("authored crossing carries both axes", CoreTests::authoredCrossing);
        run("true loop is detected and bounded", CoreTests::cycle);
        run("converging beams are not a cycle", CoreTests::convergence);
        run("board edges do not wrap across rows", CoreTests::edgeDoesNotWrap);
        run("locked and invalid rotation targets do nothing", CoreTests::rotationGuards);
        run("linked rotations and four-turn restoration", CoreTests::linkedTurns);
        run("malformed inputs fail closed", CoreTests::malformed);
        run("save validation rejects corruption", CoreTests::stateValidation);
        run("straight half-turn is an equivalent solution", CoreTests::equivalentStraight);
        run("36 authored campaign solutions and chapter structure", CoreTests::campaignSolutions);
        run("hints complete every campaign from eight reachable states", CoreTests::campaignHints);
        run("teaching levels need one, two, then three turns", CoreTests::onboarding);
        run("first hint visibly advances early complex boards", CoreTests::firstHintAdvances);
        run("2304 deterministic stress states and bounded traces", CoreTests::stress);
        run("callers cannot mutate the canonical catalog", CoreTests::catalogIsolation);
        run("trace and rotation inputs remain unchanged", CoreTests::valueIsolation);
        run("continue preserves replay and advances through unfinished puzzles", CoreTests::continueJourney);
        double elapsed = (System.nanoTime() - started) / 1_000_000_000.0;
        System.out.printf("CoreTests: %d passed, %d failed; %d assertions; %.3fs%n", passed, failed, assertions, elapsed);
        if (failed != 0) throw new AssertionError(failed + " core test groups failed");
    }

    private static void continueJourney() {
        ProgressState state = new ProgressState();
        state.selectedLevel = 5;
        check(state.continuationLevel() == 5, "unfinished selected puzzle stays selected");
        state.completed.set(5);
        state.session(LevelCatalog.level(5));
        check(state.continuationLevel() == 5, "an unfinished replay stays reachable from Continue");
        state.session(LevelCatalog.level(5)).rotations = LevelCatalog.level(5).solution.clone();
        state.completed.set(6);
        check(state.continuationLevel() == 7, "advance past completed neighbors before wrapping");
        state.selectedLevel = 36;
        state.completed.set(36);
        state.session(LevelCatalog.level(36)).rotations = LevelCatalog.level(36).solution.clone();
        state.completed.set(1); state.completed.set(2);
        check(state.continuationLevel() == 3, "last puzzle wraps to earlier unfinished chapter");
        state.selectedLevel = Integer.MAX_VALUE;
        check(state.continuationLevel() == 3, "unknown selection recovers to unfinished puzzle");
        for (Level level : LevelCatalog.levels()) state.completed.set(level.id);
        state.selectedLevel = 36;
        check(state.continuationLevel() == 36, "completed collection retains chosen revisit");
        check(state.sessions.size() == 2, "recommendation never creates extra sessions");
    }

    private static void run(String name, Runnable body) {
        try {
            body.run();
            passed++;
            System.out.println("PASS " + name);
        } catch (Throwable failure) {
            failed++;
            System.out.println("FAIL " + name + ": " + failure);
            failure.printStackTrace(System.out);
        }
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private static void ints(int[] actual, int[] expected, String message) {
        check(Arrays.equals(actual, expected), message + ": " + Arrays.toString(actual)
                + " != " + Arrays.toString(expected));
    }

    private static Tile tile(Kind kind, int rotation, boolean star) {
        return new Tile(kind, rotation, false, null, star);
    }

    private static final class Placement {
        final int row, col;
        final Tile tile;
        Placement(int row, int col, Tile tile) { this.row = row; this.col = col; this.tile = tile; }
    }

    private static Placement at(int row, int col, Tile tile) { return new Placement(row, col, tile); }

    /** Hand-authored fixtures independent of LevelCatalog's route constructor. */
    private static Level board(int size, Placement... placements) {
        Tile[] tiles = new Tile[size * size];
        Arrays.fill(tiles, new Tile(Kind.WALL, 0, true, null, false));
        for (Placement placement : placements) tiles[placement.row * size + placement.col] = placement.tile;
        int[] solution = new int[tiles.length];
        for (int i = 0; i < tiles.length; i++) solution[i] = tiles[i].rotation;
        return new Level(999, 0, "Hand-authored fixture", "", size, tiles, solution);
    }

    private static Level cornerBoard() {
        return board(3, at(1, 0, new Tile(Kind.SOURCE, 1)),
                at(1, 1, tile(Kind.ELBOW, 3, true)), at(0, 1, new Tile(Kind.GOAL, 2)));
    }

    private static BitSet bits(int... indices) {
        BitSet result = new BitSet();
        for (int index : indices) result.set(index);
        return result;
    }

    private static List<Segment> segmentsAt(Trace trace, int index) {
        List<Segment> result = new ArrayList<>();
        for (Segment segment : trace.segments) if (segment.index == index) result.add(segment);
        return result;
    }

    private static void ports() {
        ints(new Tile(Kind.ELBOW).ports(0), new int[]{0, 1}, "elbow north/east");
        ints(new Tile(Kind.ELBOW).ports(1), new int[]{1, 2}, "clockwise elbow");
        ints(new Tile(Kind.ELBOW).ports(-1), new int[]{0, 3}, "counterclockwise elbow");
        ints(new Tile(Kind.SPLITTER).ports(2), new int[]{1, 2, 3}, "splitter ports sorted");
        ints(new Tile(Kind.CROSS).ports(3), new int[]{0, 1, 2, 3}, "cross has all edges");
        ints(new Tile(Kind.WALL).ports(2), new int[0], "wall has no edges");
        ints(new Tile(Kind.ELBOW).ports(Integer.MIN_VALUE), new int[]{0, 1}, "extreme negative normalized");
        check(new Tile(Kind.ELBOW, -1).rotation == 3, "stored rotation normalized");
    }

    private static void corner() {
        Trace trace = BoardEngine.trace(cornerBoard(), null);
        check(trace.solved && trace.goalReached, "corner reaches destination and star");
        check(trace.collectedStars.equals(bits(4)), "only the entered star is collected");
        check(trace.litCells.equals(bits(1, 3, 4)), "only connected cells are lit");
        check(trace.segments.equals(Arrays.asList(new Segment(3, -1, 1),
                new Segment(4, 3, 0), new Segment(1, 2, -1))), "ordered directed segments");
    }

    private static void closedEntry() {
        Level level = cornerBoard();
        int[] turned = BoardEngine.rotate(level, level.initialRotations(), 4, 1);
        Trace trace = BoardEngine.trace(level, turned);
        check(!trace.solved && !trace.goalReached, "closed corner does not pass light");
        check(trace.collectedStars.isEmpty(), "a star cannot be collected through a closed edge");
        check(trace.litCells.equals(bits(3)), "closed tile is not lit");
    }

    private static void splitter() {
        Level level = board(3, at(1, 0, new Tile(Kind.SOURCE, 1)),
                at(1, 1, new Tile(Kind.SPLITTER)), at(1, 2, new Tile(Kind.GOAL, 3)),
                at(0, 1, tile(Kind.TERMINAL, 2, true)));
        Trace solved = BoardEngine.trace(level, null);
        check(solved.solved && segmentsAt(solved, 4).size() == 2, "two splitter exits are illuminated");
        Trace missingStar = BoardEngine.trace(level, BoardEngine.rotate(level, level.initialRotations(), 1, 1));
        check(missingStar.goalReached && !missingStar.solved, "goal without all stars cannot win");
        check(missingStar.collectedStars.isEmpty(), "rotated terminal keeps its star unlit");
    }

    private static void singleCrossing() {
        Level level = board(3, at(1, 0, new Tile(Kind.SOURCE, 1)),
                at(1, 1, new Tile(Kind.CROSS)), at(1, 2, tile(Kind.TERMINAL, 3, true)),
                at(0, 1, new Tile(Kind.GOAL, 2)));
        Trace trace = BoardEngine.trace(level, null);
        check(trace.collectedStars.cardinality() == 1, "horizontal branch reaches star");
        check(!trace.goalReached && !trace.litCells.get(1), "cross never turns into vertical goal");
        check(segmentsAt(trace, 4).equals(Arrays.asList(new Segment(4, 3, 1))), "cross keeps incoming axis");
    }

    private static void twoAxisCrossing() {
        Level level = board(5, at(2, 0, new Tile(Kind.SOURCE, 1)),
                at(2, 1, new Tile(Kind.STRAIGHT, 1)), at(2, 2, new Tile(Kind.CROSS)),
                at(2, 3, new Tile(Kind.STRAIGHT, 1)), at(2, 4, new Tile(Kind.GOAL, 3)),
                at(0, 2, new Tile(Kind.SOURCE, 2)), at(1, 2, new Tile(Kind.STRAIGHT)),
                at(3, 2, new Tile(Kind.STRAIGHT)), at(4, 2, tile(Kind.TERMINAL, 0, true)));
        Trace trace = BoardEngine.trace(level, null);
        Set<Segment> crossing = new HashSet<>(segmentsAt(trace, 12));
        check(crossing.equals(new HashSet<>(Arrays.asList(new Segment(12, 0, 2), new Segment(12, 3, 1)))),
                "two directions remain separate at the crossing");
        check(trace.solved && !trace.loopDetected, "independent crossing beams finish without a cycle");
    }

    private static void authoredCrossing() {
        Level level = LevelCatalog.level(19);
        Trace trace = BoardEngine.trace(level, level.solution);
        check(trace.solved, "authored crossing route solves");
        check(new HashSet<>(segmentsAt(trace, 12)).equals(new HashSet<>(Arrays.asList(
                new Segment(12, 3, 1), new Segment(12, 0, 2)))), "same route visits both independent axes");
    }

    private static void cycle() {
        Level level = board(3, at(1, 0, new Tile(Kind.SOURCE, 1)),
                at(1, 1, new Tile(Kind.SPLITTER)), at(0, 1, new Tile(Kind.ELBOW, 1)),
                at(0, 2, tile(Kind.ELBOW, 2, true)), at(1, 2, new Tile(Kind.ELBOW, 3)),
                at(2, 2, new Tile(Kind.GOAL)));
        Trace trace = BoardEngine.trace(level, null);
        check(trace.loopDetected, "ancestor ray repetition is a true cycle");
        check(!trace.goalReached, "disconnected goal stays dark");
        check(trace.segments.size() < 20, "cycle trace terminates with bounded work");
        check(trace.collectedStars.cardinality() == 1, "loop does not double-count stars");
    }

    private static void convergence() {
        // Two sources enter different ports of one splitter; their outgoing goal ray
        // converges, but each reverse branch ends at the other source. No cycle exists.
        Level level = board(3, at(0, 1, new Tile(Kind.SOURCE, 2)),
                at(1, 0, new Tile(Kind.SOURCE, 1)), at(1, 1, tile(Kind.SPLITTER, 0, true)),
                at(1, 2, new Tile(Kind.GOAL, 3)));
        Trace trace = BoardEngine.trace(level, null);
        check(trace.solved, "both sources reach shared goal");
        check(!trace.loopDetected, "duplicate global ray is convergence, not an ancestor cycle");
        check(segmentsAt(trace, 5).size() == 1, "converged destination ray is evaluated once");
        check(trace.collectedStars.cardinality() == 1, "converged star counted once");
    }

    private static void edgeDoesNotWrap() {
        Level level = board(3, at(0, 2, new Tile(Kind.SOURCE, 1)), at(1, 0, tile(Kind.GOAL, 3, true)));
        Trace trace = BoardEngine.trace(level, null);
        check(trace.litCells.equals(bits(2)), "east exit at row edge must leave the board");
        check(!trace.goalReached && trace.collectedStars.isEmpty(), "linear-index neighbor must not wrap");
    }

    private static void rotationGuards() {
        Level level = cornerBoard();
        int[] original = level.initialRotations();
        for (int index : new int[]{3, 1, 8, -1, level.tiles.length}) {
            ints(BoardEngine.rotate(level, original, index, 1), original, "fixed/invalid target " + index);
        }
        ints(BoardEngine.rotate(level, original, 4, 4), original, "four turns restore state");
        check(BoardEngine.rotate(level, original, 4, -1)[4] == 2, "negative turns normalized");
        check(BoardEngine.rotate(level, original, 4, Integer.MAX_VALUE)[4] == 2, "large delta cannot overflow");
    }

    private static void linkedTurns() {
        Level level = LevelCatalog.level(28);
        int first = 17, second = 7;
        check(level.tiles[first].group.equals(level.tiles[second].group), "teaching linked pair matches");
        int[] initial = level.initialRotations();
        int[] rotated = BoardEngine.rotate(level, initial, first, 1);
        check(rotated[first] == (initial[first] + 1) % 4, "selected linked tile turns");
        check(rotated[second] == (initial[second] + 1) % 4, "distant linked tile turns equally");
        ints(BoardEngine.rotate(level, rotated, second, 3), initial, "four group turns restore every tile");
        check(BoardEngine.isValidState(level, rotated), "synchronized linked state remains valid");
    }

    private static void malformed() {
        Level level = cornerBoard();
        check(!BoardEngine.trace(level, new int[0]).solved, "truncated state fails closed");
        check(BoardEngine.hint(level, new int[0]) == null, "truncated state has no hint");
        ints(BoardEngine.rotate(level, new int[0], 4, 1), new int[0], "truncated rotation unchanged");
        Level shortBoard = new Level(999, 0, "broken", "", 3, Arrays.copyOf(level.tiles, 8), new int[8]);
        check(!BoardEngine.trace(shortBoard, null).solved, "non-square board fails closed");
        check(BoardEngine.hint(shortBoard, new int[8]) == null, "non-square board does not hint");
        check(!BoardEngine.isValidState(shortBoard, new int[8]), "non-square save rejected");
        Level huge = new Level(999, 0, "overflow fixture", "", Integer.MAX_VALUE, new Tile[0], new int[0]);
        check(!BoardEngine.trace(huge, null).solved, "size multiplication cannot overflow into valid shape");
        check(!BoardEngine.trace(null, null).solved, "null level fails closed");
        check(BoardEngine.hint(level, null) == null, "null explicit hint state rejected");
    }

    private static void stateValidation() {
        Level level = LevelCatalog.level(28);
        int[] initial = level.initialRotations();
        check(BoardEngine.isValidState(level, initial), "authored initial state valid");
        check(BoardEngine.isValidState(level, level.solution), "authored linked solution valid");
        int[] invalid = initial.clone();
        invalid[17] = (invalid[17] + 1) % 4;
        check(!BoardEngine.isValidState(level, invalid), "one desynchronized group member is rejected");
        invalid = initial.clone();
        invalid[15] = (invalid[15] + 1) % 4;
        check(!BoardEngine.isValidState(level, invalid), "source rotation corruption is rejected");
        invalid = initial.clone();
        invalid[17] = 4;
        check(!BoardEngine.isValidState(level, invalid), "out-of-range positive save rotation rejected");
        invalid[17] = -1;
        check(!BoardEngine.isValidState(level, invalid), "negative save rotation rejected");
        check(!BoardEngine.isValidState(level, null), "null save rejected");
        check(!BoardEngine.isValidState(level, new int[initial.length - 1]), "truncated save rejected");
    }

    private static void equivalentStraight() {
        Level level = board(3, at(1, 0, new Tile(Kind.SOURCE, 1)),
                at(1, 1, tile(Kind.STRAIGHT, 1, true)), at(1, 2, new Tile(Kind.GOAL, 3)));
        int[] state = level.initialRotations();
        state[4] += 2;
        check(BoardEngine.trace(level, state).solved, "180-degree straight remains solved");
        check(BoardEngine.hint(level, state) == null, "hint must accept equivalent straight geometry");
    }

    private static void campaignSolutions() {
        List<Level> levels = LevelCatalog.levels();
        check(levels.size() == 36 && LevelCatalog.CHAPTERS.length == 4, "complete authored collection");
        int[] chapters = new int[4];
        for (int i = 0; i < levels.size(); i++) {
            Level level = levels.get(i);
            check(level.id == i + 1, "sequential authored ID");
            check(level.chapter >= 1 && level.chapter <= 4, "known chapter");
            chapters[level.chapter - 1]++;
            check(level.size == 5 || level.size == 6, "supported board size");
            check(level.tiles.length == level.size * level.size && level.solution.length == level.tiles.length, "complete tile arrays");
            int sources = 0, goals = 0;
            Map<Integer, Integer> groups = new HashMap<>();
            for (Tile tile : level.tiles) {
                if (tile.kind == Kind.SOURCE) sources++;
                if (tile.kind == Kind.GOAL) goals++;
                if (tile.group != null) groups.put(tile.group, groups.getOrDefault(tile.group, 0) + 1);
            }
            check(sources == 1 && goals == 1, "one source and goal on level " + level.id);
            check(level.starCount() > 0, "level contains stars");
            check(BoardEngine.isValidState(level, level.initialRotations()), "valid initial rotations");
            check(!BoardEngine.trace(level, null).solved, "level " + level.id + " initially unsolved");
            Trace solved = BoardEngine.trace(level, level.solution);
            check(solved.solved, "authored solution " + level.id);
            check(solved.collectedStars.cardinality() == level.starCount(), "all authored stars reached");
            check(solved.segments.size() <= level.tiles.length * 8, "authored trace bounded");
            if (level.chapter == 4) check(!groups.isEmpty(), "linked chapter has linked tiles");
            for (int count : groups.values()) check(count >= 2, "group has more than one tile");
        }
        ints(chapters, new int[]{9, 9, 9, 9}, "nine levels in every chapter");
    }

    private static void campaignHints() {
        long generator = 0x4C554D41L;
        int completed = 0;
        for (Level level : LevelCatalog.levels()) {
            for (int scramble = 0; scramble < 8; scramble++) {
                int[] state = level.initialRotations();
                if (scramble > 0) {
                    for (int i = 0; i < 24; i++) {
                        generator = generator * 6364136223846793005L + 1442695040888963407L;
                        int index = (int) ((generator >>> 32) % level.tiles.length);
                        state = BoardEngine.rotate(level, state, index, 1);
                    }
                }
                int count = 0;
                while (!BoardEngine.trace(level, state).solved && count <= level.tiles.length) {
                    Hint hint = BoardEngine.hint(level, state);
                    check(hint != null, "missing hint: level " + level.id + " scramble " + scramble);
                    check(hint.equals(BoardEngine.hint(level, state)), "hint deterministic");
                    int[] next = BoardEngine.rotate(level, state, hint.index, hint.steps);
                    check(!Arrays.equals(next, state), "hint changes a tile/group");
                    check(BoardEngine.isValidState(level, next), "hint preserves linked/fixed validity");
                    state = next;
                    count++;
                }
                check(BoardEngine.trace(level, state).solved, "hint campaign failed level " + level.id);
                check(count <= level.tiles.length, "hint count bounded");
                completed++;
            }
        }
        check(completed == 288, "all 36 by eight reachable campaigns completed");
    }

    private static void onboarding() {
        for (int id = 1; id <= 3; id++) {
            Level level = LevelCatalog.level(id);
            int[] state = level.initialRotations();
            int turns = 0;
            while (!BoardEngine.trace(level, state).solved && turns < 10) {
                Hint hint = BoardEngine.hint(level, state);
                check(hint != null && hint.steps == 1, "teaching hint is one clockwise turn");
                state = BoardEngine.rotate(level, state, hint.index, hint.steps);
                turns++;
            }
            check(turns == id && BoardEngine.trace(level, state).solved, "teaching count for " + id);
        }
    }

    private static void firstHintAdvances() {
        for (int id : new int[]{4, 5, 19}) {
            Level level = LevelCatalog.level(id);
            Trace before = BoardEngine.trace(level, null);
            Hint hint = BoardEngine.hint(level, level.initialRotations());
            check(hint != null, "early complex board has a hint");
            Trace after = BoardEngine.trace(level, BoardEngine.rotate(level, level.initialRotations(), hint.index, hint.steps));
            check(after.litCells.cardinality() > before.litCells.cardinality(), "first hint advances light on " + id);
        }
    }

    private static void stress() {
        long generator = 0x53544152L;
        int count = 0;
        for (Level level : LevelCatalog.levels()) {
            int[] state = level.initialRotations();
            for (int i = 0; i < 64; i++) {
                generator = generator * 2862933555777941757L + 3037000493L;
                int index = (int) ((generator >>> 32) % level.tiles.length);
                state = BoardEngine.rotate(level, state, index, 1);
                Trace first = BoardEngine.trace(level, state);
                Trace second = BoardEngine.trace(level, state);
                check(first.segments.equals(second.segments), "deterministic segments");
                check(first.litCells.equals(second.litCells) && first.collectedStars.equals(second.collectedStars), "deterministic illumination");
                check(first.solved == second.solved && first.loopDetected == second.loopDetected, "deterministic status");
                check(first.segments.size() <= level.tiles.length * 8, "stress trace bounded");
                count++;
            }
        }
        check(count == 2304, "all seeded stress states tested");
    }

    private static void catalogIsolation() {
        Level first = LevelCatalog.level(1);
        int initial = first.tiles[0].rotation;
        int solution = first.solution[0];
        first.tiles[0] = new Tile(Kind.CROSS);
        first.solution[0] = 99;
        Level again = LevelCatalog.level(1);
        check(again.tiles[0].kind != Kind.CROSS && again.tiles[0].rotation == initial,
                "caller tile-array mutations do not reach canonical data");
        check(again.solution[0] == solution, "caller solution-array mutations do not reach canonical data");
        boolean unknownRejected = false;
        try { LevelCatalog.level(37); } catch (IllegalArgumentException expected) { unknownRejected = true; }
        check(unknownRejected, "unknown level rejected explicitly");
    }

    private static void valueIsolation() {
        Level level = cornerBoard();
        int[] state = level.initialRotations();
        int[] original = state.clone();
        Trace first = BoardEngine.trace(level, state);
        int[] rotated = BoardEngine.rotate(level, state, 4, 1);
        ints(state, original, "trace and rotate preserve supplied state");
        rotated[4] = 99;
        ints(state, original, "result does not alias input");
        first.litCells.clear();
        check(BoardEngine.trace(level, state).litCells.equals(bits(1, 3, 4)), "trace results do not share mutable bits");
        ints(level.initialRotations(), original, "level authored rotations untouched");
    }
}
