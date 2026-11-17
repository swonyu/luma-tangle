package com.saleh.lumatangle.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Android-independent port of LumenWeave's Foundation board engine.
 * Directions name a tile's edge: north=0, east=1, south=2, west=3.
 * All operations are local and leave supplied rotation arrays unchanged.
 */
public final class BoardEngine {
    public static final int NORTH = 0;
    public static final int EAST = 1;
    public static final int SOUTH = 2;
    public static final int WEST = 3;
    public static final int CENTER = -1;

    private BoardEngine() { }

    public enum Kind { SOURCE, GOAL, ELBOW, STRAIGHT, SPLITTER, CROSS, WALL, TERMINAL }

    public static final class Tile {
        public final Kind kind;
        public final int rotation;
        public final boolean locked;
        public final Integer group;
        public final boolean star;

        public Tile(Kind kind, int rotation, boolean locked, Integer group, boolean star) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.rotation = Math.floorMod(rotation, 4);
            this.locked = locked;
            this.group = group;
            this.star = star;
        }

        public Tile(Kind kind, int rotation) { this(kind, rotation, false, null, false); }
        public Tile(Kind kind) { this(kind, 0); }

        public boolean isRotatable() {
            return !locked && kind != Kind.SOURCE && kind != Kind.GOAL
                    && kind != Kind.WALL && kind != Kind.CROSS;
        }

        /** Sorted ports at the supplied absolute rotation, not a delta. */
        public int[] ports(int rotation) {
            final int[] base;
            switch (kind) {
                case SOURCE:
                case GOAL:
                case TERMINAL: base = new int[]{NORTH}; break;
                case ELBOW: base = new int[]{NORTH, EAST}; break;
                case STRAIGHT: base = new int[]{NORTH, SOUTH}; break;
                case SPLITTER: base = new int[]{NORTH, EAST, WEST}; break;
                case CROSS: base = new int[]{NORTH, EAST, SOUTH, WEST}; break;
                case WALL: base = new int[0]; break;
                default: throw new AssertionError(kind);
            }
            int normalized = Math.floorMod(rotation, 4);
            for (int i = 0; i < base.length; i++) base[i] = (base[i] + normalized) % 4;
            Arrays.sort(base);
            return base;
        }
    }

    public static final class Level {
        public final int id;
        public final int chapter;
        public final int size;
        public final String name;
        public final String subtitle;
        /** Detached arrays. Treat these authored values as read-only. */
        public final Tile[] tiles;
        public final int[] solution;

        public Level(int id, int chapter, String name, String subtitle, int size,
                     Tile[] tiles, int[] solution) {
            this.id = id;
            this.chapter = chapter;
            this.name = Objects.requireNonNull(name, "name");
            this.subtitle = Objects.requireNonNull(subtitle, "subtitle");
            this.size = size;
            this.tiles = Objects.requireNonNull(tiles, "tiles").clone();
            this.solution = Objects.requireNonNull(solution, "solution").clone();
        }

        public int[] initialRotations() {
            int[] result = new int[tiles.length];
            for (int i = 0; i < result.length; i++) result[i] = tiles[i].rotation;
            return result;
        }

        public int starCount() {
            int result = 0;
            for (Tile tile : tiles) if (tile != null && tile.star) result++;
            return result;
        }
    }

    public static final class Segment {
        public final int index;
        public final int from;
        public final int to;

        public Segment(int index, int from, int to) {
            this.index = index;
            this.from = from;
            this.to = to;
        }

        @Override public boolean equals(Object value) {
            if (this == value) return true;
            if (!(value instanceof Segment)) return false;
            Segment other = (Segment) value;
            return index == other.index && from == other.from && to == other.to;
        }

        @Override public int hashCode() { return Objects.hash(index, from, to); }
        @Override public String toString() { return index + ":" + from + ">" + to; }
    }

    public static final class Trace {
        public final BitSet litCells;
        public final BitSet collectedStars;
        public final boolean goalReached;
        public final boolean solved;
        public final boolean loopDetected;
        public final List<Segment> segments;

        private Trace(BitSet litCells, BitSet collectedStars, boolean goalReached,
                      boolean solved, boolean loopDetected, List<Segment> segments) {
            this.litCells = (BitSet) litCells.clone();
            this.collectedStars = (BitSet) collectedStars.clone();
            this.goalReached = goalReached;
            this.solved = solved;
            this.loopDetected = loopDetected;
            this.segments = Collections.unmodifiableList(new ArrayList<>(segments));
        }
    }

    public static final class Hint {
        public final int index;
        public final int steps;

        public Hint(int index, int steps) { this.index = index; this.steps = steps; }
        @Override public boolean equals(Object value) {
            if (this == value) return true;
            if (!(value instanceof Hint)) return false;
            Hint other = (Hint) value;
            return index == other.index && steps == other.steps;
        }
        @Override public int hashCode() { return Objects.hash(index, steps); }
        @Override public String toString() { return index + ":" + steps; }
    }

    private static final class PendingRay {
        final int row;
        final int col;
        final int entry;
        final Set<Long> ancestors;

        PendingRay(int row, int col, int entry, Set<Long> ancestors) {
            this.row = row;
            this.col = col;
            this.entry = entry;
            this.ancestors = ancestors;
        }
    }

    /** Null rotations use the level's initial state, as in the Swift API. */
    public static Trace trace(Level level, int[] rotations) {
        BitSet lit = new BitSet();
        BitSet stars = new BitSet();
        List<Segment> segments = new ArrayList<>();
        if (!hasValidShape(level) || (rotations != null && rotations.length != level.tiles.length)) {
            return new Trace(lit, stars, false, false, false, segments);
        }
        int[] state = rotations == null ? level.initialRotations() : rotations;
        int[][] ports = new int[level.tiles.length][];
        for (int i = 0; i < ports.length; i++) ports[i] = level.tiles[i].ports(state[i]);
        List<PendingRay> queue = new ArrayList<>();
        for (int index = 0; index < level.tiles.length; index++) {
            Tile tile = level.tiles[index];
            if (tile.kind != Kind.SOURCE) continue;
            lit.set(index);
            if (tile.star) stars.set(index);
            if (ports[index].length == 0) continue;
            int exit = ports[index][0];
            segments.add(new Segment(index, CENTER, exit));
            queue.add(neighbor(level, index, exit, Collections.emptySet()));
        }
        Set<Long> visited = new HashSet<>();
        boolean goalReached = false;
        boolean loopDetected = false;
        for (int cursor = 0; cursor < queue.size(); cursor++) {
            PendingRay ray = queue.get(cursor);
            // Out-of-bounds coordinates can never be an ancestor. Checking them before
            // forming a linear index also prevents east/west wrapping across rows.
            if (ray.row < 0 || ray.col < 0 || ray.row >= level.size || ray.col >= level.size) continue;
            int index = ray.row * level.size + ray.col;
            long key = ((long) index) * 4 + ray.entry;
            // This precedes global de-duplication deliberately: true cycles and a
            // second branch converging on an already-visited ray are different.
            if (ray.ancestors.contains(key)) { loopDetected = true; continue; }
            if (!visited.add(key)) continue;
            Tile tile = level.tiles[index];
            if (!contains(ports[index], ray.entry) || tile.kind == Kind.SOURCE) continue;
            lit.set(index);
            if (tile.star) stars.set(index);
            if (tile.kind == Kind.GOAL || tile.kind == Kind.TERMINAL) {
                if (tile.kind == Kind.GOAL) goalReached = true;
                segments.add(new Segment(index, ray.entry, CENTER));
                continue;
            }
            Set<Long> nextAncestors = new HashSet<>(ray.ancestors);
            nextAncestors.add(key);
            if (tile.kind == Kind.CROSS) {
                int exit = opposite(ray.entry);
                segments.add(new Segment(index, ray.entry, exit));
                queue.add(neighbor(level, index, exit, nextAncestors));
            } else {
                for (int exit : ports[index]) {
                    if (exit == ray.entry) continue;
                    segments.add(new Segment(index, ray.entry, exit));
                    queue.add(neighbor(level, index, exit, nextAncestors));
                }
            }
        }
        return new Trace(lit, stars, goalReached,
                goalReached && stars.cardinality() == level.starCount(), loopDetected, segments);
    }

    /** Invalid targets and malformed arrays are returned unchanged by value. */
    public static int[] rotate(Level level, int[] rotations, int index, int steps) {
        if (rotations == null) return new int[0];
        int[] result = rotations.clone();
        if (!hasValidShape(level) || result.length != level.tiles.length
                || index < 0 || index >= level.tiles.length || !level.tiles[index].isRotatable()) return result;
        Tile tile = level.tiles[index];
        int delta = Math.floorMod(steps, 4);
        for (int i = 0; i < result.length; i++) {
            Tile candidate = level.tiles[i];
            if (i == index || (tile.group != null && tile.group.equals(candidate.group) && candidate.isRotatable())) {
                result[i] = (Math.floorMod(result[i], 4) + delta) % 4;
            }
        }
        return result;
    }

    /** Align a tile/group along the current beam before considering the remaining board. */
    public static Hint hint(Level level, int[] rotations) {
        if (!hasValidShape(level) || rotations == null || rotations.length != level.tiles.length
                || level.solution.length != level.tiles.length) return null;
        Trace light = trace(level, rotations);
        if (light.solved) return null;
        Set<Integer> candidates = new LinkedHashSet<>();
        for (Segment segment : light.segments) {
            candidates.add(segment.index);
            if (segment.to != CENTER) {
                int next = neighborIndex(level, segment.index, segment.to);
                if (next >= 0) candidates.add(next);
            }
        }
        for (int i = 0; i < level.tiles.length; i++) candidates.add(i);
        for (int index : candidates) {
            Tile tile = level.tiles[index];
            if (tile.isRotatable() && !Arrays.equals(tile.ports(rotations[index]), tile.ports(level.solution[index]))) {
                int steps = Math.floorMod(Math.floorMod(level.solution[index], 4)
                        - Math.floorMod(rotations[index], 4), 4);
                return new Hint(index, steps);
            }
        }
        return null;
    }

    /** The same fixed-tile and linked-delta rules used to sanitize the iOS saves. */
    public static boolean isValidState(Level level, int[] rotations) {
        if (!hasValidShape(level) || rotations == null || rotations.length != level.tiles.length) return false;
        Map<Integer, Integer> groupDeltas = new HashMap<>();
        for (int i = 0; i < rotations.length; i++) {
            if (rotations[i] < 0 || rotations[i] > 3) return false;
            Tile tile = level.tiles[i];
            if (!tile.isRotatable() && rotations[i] != tile.rotation) return false;
            if (tile.group != null) {
                int delta = Math.floorMod(rotations[i] - tile.rotation, 4);
                Integer previous = groupDeltas.putIfAbsent(tile.group, delta);
                if (previous != null && previous != delta) return false;
            }
        }
        return true;
    }

    private static boolean hasValidShape(Level level) {
        if (level == null || level.size <= 0 || ((long) level.size) * level.size != level.tiles.length) return false;
        for (Tile tile : level.tiles) if (tile == null) return false;
        return true;
    }

    private static boolean contains(int[] values, int wanted) {
        for (int value : values) if (value == wanted) return true;
        return false;
    }

    private static int opposite(int direction) { return (direction + 2) % 4; }

    private static PendingRay neighbor(Level level, int index, int exit, Set<Long> ancestors) {
        int row = index / level.size;
        int col = index % level.size;
        if (exit == NORTH) row--;
        else if (exit == EAST) col++;
        else if (exit == SOUTH) row++;
        else if (exit == WEST) col--;
        return new PendingRay(row, col, opposite(exit), ancestors);
    }

    private static int neighborIndex(Level level, int index, int direction) {
        PendingRay ray = neighbor(level, index, direction, Collections.emptySet());
        return ray.row < 0 || ray.col < 0 || ray.row >= level.size || ray.col >= level.size
                ? -1 : ray.row * level.size + ray.col;
    }
}
