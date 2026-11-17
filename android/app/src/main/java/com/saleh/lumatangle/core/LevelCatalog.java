package com.saleh.lumatangle.core;

import com.saleh.lumatangle.core.BoardEngine.Kind;
import com.saleh.lumatangle.core.BoardEngine.Level;
import com.saleh.lumatangle.core.BoardEngine.Tile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The original 36 authored LumenWeave levels, preserving names, routes, stars,
 * links, teaching moves and initial rotations. No levels are downloaded.
 * Route literals transcribed from the preserved Swift reference whose SHA-256 is
 * 61ddb89e9d141cf6bfaa4165d4924a0ed265256eb6b060bffef408dc1d7a6d44.
 * Construction is a port, not independent evidence of cross-platform parity.
 */
public final class LevelCatalog {
    private static final String[] NONE = new String[0];

    public static final class Chapter {
        public final int id;
        public final String name;
        public final String subtitle;
        public Chapter(int id, String name, String subtitle) {
            this.id = id; this.name = name; this.subtitle = subtitle;
        }
    }

    public static final Chapter[] CHAPTERS = {
        new Chapter(1, "First light", "A small turn changes everything"),
        new Chapter(2, "Branches", "One light. More than one way."),
        new Chapter(3, "Over & under", "Paths cross. Light carries on."),
        new Chapter(4, "In harmony", "Some turns belong together")
    };

    private static final List<Level> CATALOG = buildCatalog();
    private LevelCatalog() { }

    /** Returns detached level arrays so no caller can edit the canonical catalog. */
    public static List<Level> levels() {
        List<Level> copy = new ArrayList<>(CATALOG.size());
        for (Level level : CATALOG) copy.add(copy(level));
        return Collections.unmodifiableList(copy);
    }

    public static Level level(int id) {
        if (id < 1 || id > CATALOG.size()) throw new IllegalArgumentException("Unknown constellation " + id);
        return copy(CATALOG.get(id - 1));
    }

    private static Level copy(Level level) {
        return new Level(level.id, level.chapter, level.name, level.subtitle,
                level.size, level.tiles, level.solution);
    }

    private static List<Level> buildCatalog() {
        List<Level> levels = new ArrayList<>(36);
        levels.add(make(1, 1, "A little turn",
                "Tap the corner without a lock. Guide the light through the star to the hollow destination.",
                "30 31 32 22 12 13 14", NONE, "22",
                NONE, "32", 5));
        levels.add(make(2, 1, "Around the bend",
                "Every corner turns clockwise. Light follows the connected channels.",
                "10 11 21 31 32 33 23 13 14", NONE, "31 23",
                NONE, "11 33", 5));
        levels.add(make(3, 1, "Follow the thread",
                "Keep every star lit and connect the light to its destination. There is no timer.",
                "00 01 02 12 22 21 20 30 40 41 42 43 33 23 24", NONE, "20 42 23",
                NONE, "02 20 43", 5));
        levels.add(make(4, 1, "The long way home",
                "Straight channels turn too. An open end means the light has further to travel.",
                "00 10 20 21 22 12 02 03 04 14 24 34 33 32 42 41 40", NONE, "12 24 42",
                NONE, null, 5));
        levels.add(make(5, 1, "Quiet switchback",
                "Take your time. Undo and restart are always here.",
                "20 10 00 01 02 03 13 23 22 21 31 41 42 43 44 34 24", NONE, "02 22 43",
                NONE, null, 5));
        levels.add(make(6, 1, "Golden hour",
                "Keep the light connected through every turn.",
                "40 41 31 21 11 01 02 12 22 32 33 34 24 14 04", NONE, "11 22 34",
                NONE, null, 5));
        levels.add(make(7, 1, "A soft zigzag",
                "A star lights only when a beam actually enters its channel.",
                "00 01 11 21 20 30 40 41 42 32 22 12 13 14 24 34 44 43", NONE, "20 32 24",
                NONE, null, 5));
        levels.add(make(8, 1, "Open sky",
                "Follow the unbroken thread from the solid source to the hollow destination.",
                "04 03 02 01 11 21 31 30 40 41 42 43 33 23 13 14 24 34 44", NONE, "11 42 13",
                NONE, null, 5));
        levels.add(make(9, 1, "Constellation",
                "The first constellation is almost complete. Find every star.",
                "00 10 20 21 11 12 02 03 13 23 22 32 42 43 33 34 24 14 04", NONE, "11 03 42 34",
                NONE, null, 5));
        levels.add(make(10, 2, "One becomes two",
                "A three-way tile splits the light. Send a branch to the star well, too.",
                "20 21 22 23 24", new String[]{"22 12 02"}, "02 23",
                NONE, "22", 5));
        levels.add(make(11, 2, "A small detour",
                "Light can fill a star well and reach the destination at the same time.",
                "10 11 12 13 14", new String[]{"12 22 32 31 30"}, "30 13",
                NONE, null, 5));
        levels.add(make(12, 2, "Three wishes",
                "Every branch has a purpose. Light all three stars.",
                "40 41 31 21 22 23 24", new String[]{"21 11 01", "23 33 43 44"}, "01 44 22",
                NONE, null, 5));
        levels.add(make(13, 2, "Little tributaries",
                "Star wells are marked with a small circle. Their single opening must face the beam.",
                "20 21 11 12 13 23 33 34 44", new String[]{"13 03 04", "33 32 31 41 40"}, "04 40 23",
                NONE, null, 5));
        levels.add(make(14, 2, "The garden path",
                "A lit destination is one part of the puzzle. The stars need light as well.",
                "00 01 11 21 22 23 13 14 24 34 44", new String[]{"21 20 30 40", "23 33 32 42"}, "40 42 14",
                NONE, null, 5));
        levels.add(make(15, 2, "Two horizons",
                "Start at the source and look for the first channel that does not connect.",
                "40 30 20 21 22 12 02 03 04", new String[]{"21 31 41 42 43 33 23 24", "12 11 10 00"}, "24 00 03",
                NONE, null, 5));
        levels.add(make(16, 2, "Lantern tree",
                "A splitter welcomes light through any of its three openings.",
                "04 03 02 12 22 23 24 34 44", new String[]{"22 21 20 10 00", "12 11 01"}, "00 01 34",
                NONE, null, 5));
        levels.add(make(17, 2, "Many little rivers",
                "A larger garden. The same gentle rules.",
                "50 51 41 31 32 33 23 13 14 15 25 35 45 55", new String[]{"31 30 20 10 00 01", "33 43 53 54", "13 12 11 21"}, "01 54 21",
                NONE, null, 6));
        levels.add(make(18, 2, "A full canopy",
                "Three branches, one constellation. Hints are free whenever you want a nudge.",
                "00 01 11 21 22 23 33 43 44 45 35 25 15 05", new String[]{"21 20 30 40 50 51", "23 13 03 04", "43 42 41 31"}, "51 04 31 44",
                NONE, null, 6));
        levels.add(make(19, 3, "Passing through",
                "At a crossing, beams continue straight. They never turn or split.",
                "20 21 22 23 13 03 02 01 11 12 22 32 42 43 44", NONE, "23 11 42",
                NONE, null, 5));
        levels.add(make(20, 3, "The first knot",
                "The same crossing can carry light in two directions, independently.",
                "00 01 02 12 22 32 31 30 20 21 22 23 24 34 44 43 42", NONE, "31 20 34",
                NONE, null, 5));
        levels.add(make(21, 3, "Loop the loop",
                "Look past the crossing. The light may visit it again from another side.",
                "40 41 31 21 11 12 13 23 33 32 31 30 20 10 00 01 02 03 04 14 24 34 44", NONE, "21 33 00 24",
                NONE, null, 5));
        levels.add(make(22, 3, "Under the arch",
                "Crossings stay fixed. Shape the route around them.",
                "50 51 41 31 21 22 23 24 34 44 43 42 32 22 12 02 03 04 05 15 25 35 45 55", NONE, "24 43 12 35",
                NONE, null, 6));
        levels.add(make(23, 3, "Double stitch",
                "Two crossings make one continuous thread.",
                "20 21 22 23 24 25 15 05 04 03 02 12 22 32 42 43 44 34 24 14 13", NONE, "25 12 43 14",
                NONE, null, 6));
        levels.add(make(24, 3, "Over the moon",
                "A crossing carries light to the opposite edge, even when a turn looks tempting.",
                "50 40 30 20 21 22 23 24 25 15 05 04 03 13 23 33 43 42 41 31 21 11 01 00 10", NONE, "24 03 43 11",
                NONE, null, 6));
        levels.add(make(25, 3, "A branching braid",
                "Splitters divide the light. Crossings keep its direction. Their shapes tell them apart.",
                "30 31 32 33 23 13 12 11 21 22 32 42 52 53 54 44 34 35", new String[]{"13 03 04 05"}, "05 21 54",
                NONE, null, 6));
        levels.add(make(26, 3, "The hidden way",
                "Trace a route through both crossings, and leave a little light for the star well.",
                "00 01 02 12 22 32 42 43 44 34 24 14 04 05 15 25 24 23 22 21 20 30 40 50 51 52 53 54 55 45 35", new String[]{"42 41 31"}, "31 14 20 54",
                NONE, null, 6));
        levels.add(make(27, 3, "Woven light",
                "Three crossings. One patient, luminous line.",
                "20 21 22 23 24 25 15 05 04 14 24 34 44 43 33 23 13 03 02 12 22 32 42 52 53 54 55 45 35", NONE, "25 44 03 52",
                NONE, null, 6));
        levels.add(make(28, 4, "A shared turn",
                "Matching rings link tiles. Turn either one and both turn together.",
                "30 31 32 22 12 13 14", NONE, "22",
                new String[]{"32 12"}, "32 12", 5));
        levels.add(make(29, 4, "In step",
                "Linked tiles keep their relationship. Follow the ring patterns, as well as the channels.",
                "10 11 21 31 32 33 23 13 14", NONE, "31 23",
                new String[]{"11 33", "31 13"}, null, 5));
        levels.add(make(30, 4, "A gentle duet",
                "One turn can solve two distant corners.",
                "04 03 02 12 22 21 20 30 40 41 42 43 33 23 24 14", NONE, "22 41 23",
                new String[]{"02 20", "40 43"}, null, 5));
        levels.add(make(31, 4, "Together, apart",
                "Matching ring marks move together, even when the tile shapes are different.",
                "20 21 22 23 24", new String[]{"22 12 02 01 00", "21 31 41 42 43 33"}, "00 33 23",
                new String[]{"12 31", "02 41", "22 21"}, null, 5));
        levels.add(make(32, 4, "A little ensemble",
                "Three pairs share this garden. A hint turns one tile or one linked pair.",
                "00 10 20 21 22 12 02 03 04 14 24 34 33 32 42 41 40", new String[]{"22 23 13", "32 31 30"}, "13 30 41",
                new String[]{"20 04", "02 34", "22 32"}, null, 5));
        levels.add(make(33, 4, "Entwined",
                "Crossings remain independent. Ringed tiles turn in harmony.",
                "20 21 22 23 13 03 02 01 11 12 22 32 42 43 44", new String[]{"13 14 04"}, "04 11 43",
                new String[]{"23 01", "12 32", "13 42"}, null, 5));
        levels.add(make(34, 4, "A distant echo",
                "Small changes travel far. Undo lets you explore without losing your place.",
                "50 51 41 31 21 22 23 24 34 44 43 42 32 22 12 02 03 04 05 15 25 35 45 55", new String[]{"24 25"}, "25 43 12 45",
                new String[]{"21 44", "51 02", "31 35"}, null, 6));
        levels.add(make(35, 4, "The star choir",
                "Light every branch of this linked braid.",
                "50 40 30 20 21 22 23 24 25 15 05 04 03 13 23 33 43 42 41 31 21 11 01 00 10", new String[]{"43 44 45 55"}, "55 24 11 00",
                new String[]{"20 41", "25 01", "13 31", "43 03"}, null, 6));
        levels.add(make(36, 4, "All the light we keep",
                "The last constellation brings every idea together. There is always another way to see it.",
                "20 21 22 23 24 25 15 05 04 14 24 34 44 43 33 23 13 03 02 12 22 32 42 52 53 54 55 45 35", new String[]{"52 51 50"}, "50 25 03 54",
                new String[]{"25 44", "04 03", "14 33", "52 02"}, null, 6));
        return Collections.unmodifiableList(levels);
    }

    private static Level make(int id, int chapter, String name, String subtitle,
                              String route, String[] branches, String stars,
                              String[] links, String movable, int size) {
        int[] main = cells(route, size);
        require(main.length >= 2, "Every authored route needs a source and destination");
        int source = main[0];
        int goal = main[main.length - 1];
        int[] connections = new int[size * size];
        List<int[]> paths = new ArrayList<>();
        paths.add(main);
        for (String branch : branches) paths.add(cells(branch, size));
        for (int[] path : paths) {
            for (int i = 0; i + 1 < path.length; i++) {
                int heading = direction(path[i], path[i + 1], size);
                connections[path[i]] |= 1 << heading;
                connections[path[i + 1]] |= 1 << ((heading + 2) % 4);
            }
        }
        Set<Integer> starCells = asSet(cells(stars, size));
        Set<Integer> movableCells = movable == null ? null : asSet(cells(movable, size));
        Integer[] groups = new Integer[connections.length];
        for (int group = 0; group < links.length; group++) {
            for (int index : cells(links[group], size)) {
                require(groups[index] == null, "A tile belongs to only one linked group");
                groups[index] = group + 1;
            }
        }
        Tile[] solved = new Tile[connections.length];
        int[] solution = new int[connections.length];
        for (int index = 0; index < solved.length; index++) {
            int mask = connections[index];
            int count = Integer.bitCount(mask);
            Kind kind;
            if (index == source) kind = Kind.SOURCE;
            else if (index == goal) kind = Kind.GOAL;
            else {
                switch (count) {
                    case 0: kind = Kind.WALL; break;
                    case 1: kind = Kind.TERMINAL; break;
                    case 2: kind = mask == 5 || mask == 10 ? Kind.STRAIGHT : Kind.ELBOW; break;
                    case 3: kind = Kind.SPLITTER; break;
                    case 4: kind = Kind.CROSS; break;
                    default: throw new IllegalStateException("Unsupported network degree");
                }
            }
            boolean locked = kind == Kind.SOURCE || kind == Kind.GOAL
                    || kind == Kind.WALL || kind == Kind.CROSS
                    || (movableCells != null && !movableCells.contains(index));
            int rotation = -1;
            Tile geometry = new Tile(kind);
            for (int candidate = 0; candidate < 4; candidate++) {
                if (portMask(geometry.ports(candidate)) == mask) { rotation = candidate; break; }
            }
            require(rotation >= 0, "Tile geometry must match authored paths");
            boolean star = starCells.contains(index);
            require(!star || kind != Kind.WALL, "Stars belong on a light path");
            solved[index] = new Tile(kind, rotation, locked, groups[index], star);
            require(groups[index] == null || solved[index].isRotatable(), "Linked tiles must rotate");
            solution[index] = rotation;
        }
        Tile[] tiles = new Tile[solved.length];
        for (int index = 0; index < solved.length; index++) {
            Tile tile = solved[index];
            int rotation = tile.rotation;
            if (tile.isRotatable()) {
                int delta;
                if (movable != null) delta = 3;
                else if (tile.group != null) delta = (id + tile.group) % 3 + 1;
                else if (tile.kind == Kind.STRAIGHT) delta = 1;
                else delta = (index * 7 + id * 3) % 3 + 1;
                rotation = (rotation + delta) % 4;
            }
            tiles[index] = new Tile(tile.kind, rotation, tile.locked, tile.group, tile.star);
        }
        return new Level(id, chapter, name, subtitle, size, tiles, solution);
    }

    private static int[] cells(String coordinates, int size) {
        if (coordinates.trim().isEmpty()) return new int[0];
        String[] words = coordinates.trim().split("\\s+");
        int[] result = new int[words.length];
        for (int i = 0; i < words.length; i++) {
            String pair = words[i];
            require(pair.length() == 2 && Character.isDigit(pair.charAt(0))
                    && Character.isDigit(pair.charAt(1)), "Use row/column coordinate pairs");
            int row = Character.digit(pair.charAt(0), 10);
            int col = Character.digit(pair.charAt(1), 10);
            require(row >= 0 && col >= 0 && row < size && col < size, "Authored cell is outside its board");
            result[i] = row * size + col;
        }
        return result;
    }

    private static Set<Integer> asSet(int[] values) {
        Set<Integer> result = new HashSet<>();
        for (int value : values) result.add(value);
        return result;
    }

    private static int direction(int first, int second, int size) {
        int dr = second / size - first / size;
        int dc = second % size - first % size;
        if (dr == -1 && dc == 0) return BoardEngine.NORTH;
        if (dr == 0 && dc == 1) return BoardEngine.EAST;
        if (dr == 1 && dc == 0) return BoardEngine.SOUTH;
        if (dr == 0 && dc == -1) return BoardEngine.WEST;
        throw new IllegalStateException("Authored paths must move one orthogonal cell at a time");
    }

    private static int portMask(int[] ports) {
        int mask = 0;
        for (int port : ports) mask |= 1 << port;
        return mask;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
