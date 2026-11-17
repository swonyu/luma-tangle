package com.saleh.lumatangle.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Local game progress. A completed constellation stays completed when replayed. */
public final class ProgressState {
    public static final int HISTORY_LIMIT = 300;

    public int selectedLevel = 1;
    /** Completion bits use the authored level ID, so bit zero is unused. */
    public final BitSet completed = new BitSet();
    public final Map<Integer, Session> sessions = new TreeMap<>();
    public final Map<Integer, Integer> bestMoves = new TreeMap<>();
    public boolean haptics = true;
    public boolean brighterPaths = false;
    public boolean auroraFrame = false;

    public static final class Session {
        public int[] rotations;
        public int moves;
        public int hints;
        public final List<int[]> history = new ArrayList<>();

        public Session(int[] rotations) {
            if (rotations == null) throw new IllegalArgumentException("Missing board rotations");
            this.rotations = rotations.clone();
        }

        public Session copy() {
            Session result = new Session(rotations);
            result.moves = moves;
            result.hints = hints;
            for (int[] previous : history) {
                result.history.add(previous == null ? null : previous.clone());
            }
            return result;
        }
    }

    /** Returns the mutable session owned by this progress object. */
    public Session session(BoardEngine.Level level) {
        requireKnownLevel(level);
        Session result = sessions.get(level.id);
        if (result == null) {
            result = new Session(level.initialRotations());
            sessions.put(level.id, result);
        } else if (!validSession(level, result)) {
            throw new IllegalStateException("Invalid saved constellation session");
        }
        return result;
    }

    /** Applies one player action, including all members of a linked tile group. */
    public boolean turn(BoardEngine.Level level, int index, int steps, boolean isHint) {
        Session current = session(level);
        if (index < 0 || index >= current.rotations.length || Math.floorMod(steps, 4) == 0
                || BoardEngine.trace(level, current.rotations).solved) return false;
        int[] next = BoardEngine.rotate(level, current.rotations, index, steps);
        if (!BoardEngine.isValidState(level, next) || Arrays.equals(current.rotations, next)) {
            return false;
        }
        current.history.add(current.rotations.clone());
        if (current.history.size() > HISTORY_LIMIT) current.history.remove(0);
        current.rotations = next.clone();
        if (current.moves < Integer.MAX_VALUE) current.moves++;
        if (isHint && current.hints < Integer.MAX_VALUE) current.hints++;
        selectedLevel = level.id;
        if (BoardEngine.trace(level, next).solved) {
            completed.set(level.id);
            if (current.hints == 0 && current.moves > 0) {
                Integer previous = bestMoves.get(level.id);
                bestMoves.put(level.id, previous == null ? current.moves : Math.min(previous, current.moves));
            }
        }
        return true;
    }

    public boolean undo(BoardEngine.Level level) {
        Session current = session(level);
        if (current.history.isEmpty()) return false;
        current.rotations = current.history.remove(current.history.size() - 1).clone();
        current.moves = Math.max(0, current.moves - 1);
        // Hint usage belongs to the attempt and is not erased by undoing it.
        selectedLevel = level.id;
        return true;
    }

    public void restart(BoardEngine.Level level) {
        requireKnownLevel(level);
        sessions.put(level.id, new Session(level.initialRotations()));
        selectedLevel = level.id;
    }

    /** Home action destination; preserves an active replay and never changes saved state. */
    public int continuationLevel() {
        List<BoardEngine.Level> levels = LevelCatalog.levels();
        int selectedIndex = -1;
        for (int i = 0; i < levels.size(); i++) {
            if (levels.get(i).id == selectedLevel) { selectedIndex = i; break; }
        }
        if (selectedIndex >= 0) {
            BoardEngine.Level selected = levels.get(selectedIndex);
            Session active = sessions.get(selected.id);
            if (!completed.get(selected.id) || (active != null && validSession(selected, active)
                    && !BoardEngine.trace(selected, active.rotations).solved)) return selected.id;
            for (int offset = 1; offset <= levels.size(); offset++) {
                BoardEngine.Level next = levels.get((selectedIndex + offset) % levels.size());
                if (!completed.get(next.id)) return next.id;
            }
            return selected.id;
        }
        for (BoardEngine.Level level : levels) if (!completed.get(level.id)) return level.id;
        return levels.get(0).id;
    }

    public int totalCompleted() {
        return completed.cardinality();
    }

    /** Normalizes explicit in-memory edits. The decoder instead rejects invalid data atomically. */
    public void sanitize() {
        BitSet allowed = new BitSet();
        for (BoardEngine.Level level : LevelCatalog.levels()) allowed.set(level.id);
        completed.and(allowed);
        if (!knownLevel(selectedLevel)) selectedLevel = LevelCatalog.levels().get(0).id;
        Iterator<Map.Entry<Integer, Session>> it = sessions.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Session> entry = it.next();
            if (entry.getKey() == null || !knownLevel(entry.getKey())
                    || !validSession(LevelCatalog.level(entry.getKey()), entry.getValue())) it.remove();
        }
        Iterator<Map.Entry<Integer, Integer>> best = bestMoves.entrySet().iterator();
        while (best.hasNext()) {
            Map.Entry<Integer, Integer> entry = best.next();
            if (entry.getKey() == null || !knownLevel(entry.getKey())
                    || entry.getValue() == null || entry.getValue() <= 0) best.remove();
        }
    }

    public ProgressState copy() {
        ProgressState result = new ProgressState();
        result.selectedLevel = selectedLevel;
        result.completed.or(completed);
        for (Map.Entry<Integer, Session> entry : sessions.entrySet()) {
            result.sessions.put(entry.getKey(), entry.getValue() == null ? null : entry.getValue().copy());
        }
        result.bestMoves.putAll(bestMoves);
        result.haptics = haptics;
        result.brighterPaths = brighterPaths;
        result.auroraFrame = auroraFrame;
        return result;
    }

    static boolean knownLevel(int id) {
        try {
            return LevelCatalog.level(id) != null;
        } catch (IllegalArgumentException absent) {
            return false;
        }
    }

    static boolean validSession(BoardEngine.Level level, Session session) {
        if (session == null || session.moves < 0 || session.hints < 0
                || session.history.size() > HISTORY_LIMIT
                || !BoardEngine.isValidState(level, session.rotations)) return false;
        for (int[] previous : session.history) {
            if (!BoardEngine.isValidState(level, previous)) return false;
        }
        return true;
    }

    private static void requireKnownLevel(BoardEngine.Level level) {
        if (level == null || !knownLevel(level.id)) {
            throw new IllegalArgumentException("Unknown constellation");
        }
    }
}
