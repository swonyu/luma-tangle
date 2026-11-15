import Foundation

public struct Chapter: Identifiable, Sendable {
    public var id: Int
    public var name: String
    public var subtitle: String
}

/// Original authored light networks. Coordinates are row/column pairs, connected in order.
/// A repeated four-way cell is a crossing, never a junction: rays keep their own direction.
public enum LevelCatalog {
    public static let chapters: [Chapter] = [
        Chapter(id: 1, name: "First light", subtitle: "A small turn changes everything"),
        Chapter(id: 2, name: "Branches", subtitle: "One light. More than one way."),
        Chapter(id: 3, name: "Over & under", subtitle: "Paths cross. Light carries on."),
        Chapter(id: 4, name: "In harmony", subtitle: "Some turns belong together")
    ]

    public static let levels: [Level] = [
        make(1, 1, "A little turn", "Tap the corner without a lock. Guide the light through the star to the hollow destination.",
             "30 31 32 22 12 13 14", stars: "22", movable: "32"),
        make(2, 1, "Around the bend", "Every corner turns clockwise. Light follows the connected channels.",
             "10 11 21 31 32 33 23 13 14", stars: "31 23", movable: "11 33"),
        make(3, 1, "Follow the thread", "Keep every star lit and connect the light to its destination. There is no timer.",
             "00 01 02 12 22 21 20 30 40 41 42 43 33 23 24", stars: "20 42 23", movable: "02 20 43"),
        make(4, 1, "The long way home", "Straight channels turn too. An open end means the light has further to travel.",
             "00 10 20 21 22 12 02 03 04 14 24 34 33 32 42 41 40", stars: "12 24 42"),
        make(5, 1, "Quiet switchback", "Take your time. Undo and restart are always here.",
             "20 10 00 01 02 03 13 23 22 21 31 41 42 43 44 34 24", stars: "02 22 43"),
        make(6, 1, "Golden hour", "Keep the light connected through every turn.",
             "40 41 31 21 11 01 02 12 22 32 33 34 24 14 04", stars: "11 22 34"),
        make(7, 1, "A soft zigzag", "A star lights only when a beam actually enters its channel.",
             "00 01 11 21 20 30 40 41 42 32 22 12 13 14 24 34 44 43", stars: "20 32 24"),
        make(8, 1, "Open sky", "Follow the unbroken thread from the solid source to the hollow destination.",
             "04 03 02 01 11 21 31 30 40 41 42 43 33 23 13 14 24 34 44", stars: "11 42 13"),
        make(9, 1, "Constellation", "The first constellation is almost complete. Find every star.",
             "00 10 20 21 11 12 02 03 13 23 22 32 42 43 33 34 24 14 04", stars: "11 03 42 34"),

        make(10, 2, "One becomes two", "A three-way tile splits the light. Send a branch to the star well, too.",
             "20 21 22 23 24", branches: ["22 12 02"], stars: "02 23", movable: "22"),
        make(11, 2, "A small detour", "Light can fill a star well and reach the destination at the same time.",
             "10 11 12 13 14", branches: ["12 22 32 31 30"], stars: "30 13"),
        make(12, 2, "Three wishes", "Every branch has a purpose. Light all three stars.",
             "40 41 31 21 22 23 24", branches: ["21 11 01", "23 33 43 44"], stars: "01 44 22"),
        make(13, 2, "Little tributaries", "Star wells are marked with a small circle. Their single opening must face the beam.",
             "20 21 11 12 13 23 33 34 44", branches: ["13 03 04", "33 32 31 41 40"], stars: "04 40 23"),
        make(14, 2, "The garden path", "A lit destination is one part of the puzzle. The stars need light as well.",
             "00 01 11 21 22 23 13 14 24 34 44", branches: ["21 20 30 40", "23 33 32 42"], stars: "40 42 14"),
        make(15, 2, "Two horizons", "Start at the source and look for the first channel that does not connect.",
             "40 30 20 21 22 12 02 03 04", branches: ["21 31 41 42 43 33 23 24", "12 11 10 00"], stars: "24 00 03"),
        make(16, 2, "Lantern tree", "A splitter welcomes light through any of its three openings.",
             "04 03 02 12 22 23 24 34 44", branches: ["22 21 20 10 00", "12 11 01"], stars: "00 01 34"),
        make(17, 2, "Many little rivers", "A larger garden. The same gentle rules.",
             "50 51 41 31 32 33 23 13 14 15 25 35 45 55", branches: ["31 30 20 10 00 01", "33 43 53 54", "13 12 11 21"], stars: "01 54 21", size: 6),
        make(18, 2, "A full canopy", "Three branches, one constellation. Hints are free whenever you want a nudge.",
             "00 01 11 21 22 23 33 43 44 45 35 25 15 05", branches: ["21 20 30 40 50 51", "23 13 03 04", "43 42 41 31"], stars: "51 04 31 44", size: 6),

        make(19, 3, "Passing through", "At a crossing, beams continue straight. They never turn or split.",
             "20 21 22 23 13 03 02 01 11 12 22 32 42 43 44", stars: "23 11 42"),
        make(20, 3, "The first knot", "The same crossing can carry light in two directions, independently.",
             "00 01 02 12 22 32 31 30 20 21 22 23 24 34 44 43 42", stars: "31 20 34"),
        make(21, 3, "Loop the loop", "Look past the crossing. The light may visit it again from another side.",
             "40 41 31 21 11 12 13 23 33 32 31 30 20 10 00 01 02 03 04 14 24 34 44", stars: "21 33 00 24"),
        make(22, 3, "Under the arch", "Crossings stay fixed. Shape the route around them.",
             "50 51 41 31 21 22 23 24 34 44 43 42 32 22 12 02 03 04 05 15 25 35 45 55", stars: "24 43 12 35", size: 6),
        make(23, 3, "Double stitch", "Two crossings make one continuous thread.",
             "20 21 22 23 24 25 15 05 04 03 02 12 22 32 42 43 44 34 24 14 13", stars: "25 12 43 14", size: 6),
        make(24, 3, "Over the moon", "A crossing carries light to the opposite edge, even when a turn looks tempting.",
             "50 40 30 20 21 22 23 24 25 15 05 04 03 13 23 33 43 42 41 31 21 11 01 00 10", stars: "24 03 43 11", size: 6),
        make(25, 3, "A branching braid", "Splitters divide the light. Crossings keep its direction. Their shapes tell them apart.",
             "30 31 32 33 23 13 12 11 21 22 32 42 52 53 54 44 34 35", branches: ["13 03 04 05"], stars: "05 21 54", size: 6),
        make(26, 3, "The hidden way", "Trace a route through both crossings, and leave a little light for the star well.",
             "00 01 02 12 22 32 42 43 44 34 24 14 04 05 15 25 24 23 22 21 20 30 40 50 51 52 53 54 55 45 35", branches: ["42 41 31"], stars: "31 14 20 54", size: 6),
        make(27, 3, "Woven light", "Three crossings. One patient, luminous line.",
             "20 21 22 23 24 25 15 05 04 14 24 34 44 43 33 23 13 03 02 12 22 32 42 52 53 54 55 45 35", stars: "25 44 03 52", size: 6),

        make(28, 4, "A shared turn", "Matching rings link tiles. Turn either one and both turn together.",
             "30 31 32 22 12 13 14", stars: "22", links: ["32 12"], movable: "32 12"),
        make(29, 4, "In step", "Linked tiles keep their relationship. Follow the ring patterns, as well as the channels.",
             "10 11 21 31 32 33 23 13 14", stars: "31 23", links: ["11 33", "31 13"]),
        make(30, 4, "A gentle duet", "One turn can solve two distant corners.",
             "04 03 02 12 22 21 20 30 40 41 42 43 33 23 24 14", stars: "22 41 23", links: ["02 20", "40 43"]),
        make(31, 4, "Together, apart", "Matching ring marks move together, even when the tile shapes are different.",
             "20 21 22 23 24", branches: ["22 12 02 01 00", "21 31 41 42 43 33"], stars: "00 33 23", links: ["12 31", "02 41", "22 21"]),
        make(32, 4, "A little ensemble", "Three pairs share this garden. A hint turns one tile or one linked pair.",
             "00 10 20 21 22 12 02 03 04 14 24 34 33 32 42 41 40", branches: ["22 23 13", "32 31 30"], stars: "13 30 41", links: ["20 04", "02 34", "22 32"]),
        make(33, 4, "Entwined", "Crossings remain independent. Ringed tiles turn in harmony.",
             "20 21 22 23 13 03 02 01 11 12 22 32 42 43 44", branches: ["13 14 04"], stars: "04 11 43", links: ["23 01", "12 32", "13 42"]),
        make(34, 4, "A distant echo", "Small changes travel far. Undo lets you explore without losing your place.",
             "50 51 41 31 21 22 23 24 34 44 43 42 32 22 12 02 03 04 05 15 25 35 45 55", branches: ["24 25"], stars: "25 43 12 45", links: ["21 44", "51 02", "31 35"], size: 6),
        make(35, 4, "The star choir", "Light every branch of this linked braid.",
             "50 40 30 20 21 22 23 24 25 15 05 04 03 13 23 33 43 42 41 31 21 11 01 00 10", branches: ["43 44 45 55"], stars: "55 24 11 00", links: ["20 41", "25 01", "13 31", "43 03"], size: 6),
        make(36, 4, "All the light we keep", "The last constellation brings every idea together. There is always another way to see it.",
             "20 21 22 23 24 25 15 05 04 14 24 34 44 43 33 23 13 03 02 12 22 32 42 52 53 54 55 45 35", branches: ["52 51 50"], stars: "50 25 03 54", links: ["25 44", "04 03", "14 33", "52 02"], size: 6)
    ]

    private static func cells(_ coordinates: String) -> [Cell] {
        coordinates.split(separator: " ").map {
            let digits = $0.compactMap(\.wholeNumberValue)
            precondition(digits.count == 2, "Use row/column coordinate pairs")
            return Cell(row: digits[0], col: digits[1])
        }
    }

    private static func direction(from first: Cell, to second: Cell) -> Direction {
        guard let direction = Direction.allCases.first(where: { first.neighbor($0) == second }) else {
            preconditionFailure("Authored paths must move one orthogonal cell at a time: \(first) → \(second)")
        }
        return direction
    }

    private static func make(_ id: Int, _ chapter: Int, _ name: String, _ subtitle: String,
                             _ route: String, branches: [String] = [], stars: String,
                             links: [String] = [], movable: String? = nil, size: Int = 5) -> Level {
        let main = cells(route)
        let source = main.first!
        let goal = main.last!
        var connections: [Cell: Set<Direction>] = [:]
        for path in [main] + branches.map(cells) {
            for (first, second) in zip(path, path.dropFirst()) {
                precondition(first.row < size && first.col < size && second.row < size && second.col < size)
                let heading = direction(from: first, to: second)
                connections[first, default: []].insert(heading)
                connections[second, default: []].insert(heading.opposite)
            }
        }
        let starCells = Set(cells(stars))
        let movableCells = movable.map { Set(cells($0)) }
        var groups: [Cell: Int] = [:]
        for (index, group) in links.enumerated() {
            for cell in cells(group) {
                precondition(groups[cell] == nil, "A tile belongs to only one linked group")
                groups[cell] = index + 1
            }
        }
        var tiles: [Tile] = []
        for row in 0..<size {
            for col in 0..<size {
                let cell = Cell(row: row, col: col)
                let ports = connections[cell, default: []]
                let kind: TileKind
                if cell == source { kind = .source }
                else if cell == goal { kind = .goal }
                else {
                    switch ports.count {
                    case 0: kind = .wall
                    case 1: kind = .terminal
                    case 2:
                        kind = ports.contains(where: { ports.contains($0.opposite) }) ? .straight : .elbow
                    case 3: kind = .splitter
                    case 4: kind = .cross
                    default: preconditionFailure("Unsupported network degree")
                    }
                }
                var tile = Tile(kind: kind, locked: kind == .source || kind == .goal || kind == .wall || kind == .cross,
                                group: groups[cell], star: starCells.contains(cell))
                if let movableCells, !movableCells.contains(cell) { tile.locked = true }
                tile.rotation = (0..<4).first(where: { rotation in
                    var candidate = tile; candidate.rotation = rotation
                    return Set(candidate.ports) == ports
                }) ?? 0
                precondition(Set(tile.ports) == ports, "Tile geometry must match authored paths")
                precondition(!tile.star || kind != .wall, "Stars belong on a light path")
                precondition(tile.group == nil || tile.isRotatable, "Linked tiles must rotate")
                tiles.append(tile)
            }
        }
        let solution = tiles.map(\.rotation)
        for i in tiles.indices where tiles[i].isRotatable {
            let delta: Int
            // Teaching boards begin exactly one clockwise tap away at each movable tile.
            if movable != nil { delta = 3 }
            else if let group = tiles[i].group { delta = (id + group) % 3 + 1 }
            else if tiles[i].kind == .straight { delta = 1 }
            else { delta = (i * 7 + id * 3) % 3 + 1 }
            tiles[i].rotation = (tiles[i].rotation + delta) % 4
        }
        return Level(id: id, chapter: chapter, name: name, subtitle: subtitle, size: size, tiles: tiles, solution: solution)
    }
}
