import Foundation

public enum Direction: Int, CaseIterable, Codable, Hashable, Sendable {
    case north = 0, east, south, west

    public var opposite: Direction { rotated(by: 2) }
    public func rotated(by steps: Int) -> Direction {
        Direction(rawValue: ((rawValue + steps % 4) % 4 + 4) % 4)!
    }
    public var spokenName: String { ["up", "right", "down", "left"][rawValue] }
}

public struct Cell: Hashable, Codable, Sendable {
    public var row: Int
    public var col: Int

    public init(row: Int, col: Int) { self.row = row; self.col = col }
    public func neighbor(_ direction: Direction) -> Cell {
        switch direction {
        case .north: Cell(row: row - 1, col: col)
        case .east: Cell(row: row, col: col + 1)
        case .south: Cell(row: row + 1, col: col)
        case .west: Cell(row: row, col: col - 1)
        }
    }
}

public enum TileKind: String, Codable, CaseIterable, Sendable {
    case source, goal, elbow, straight, splitter, cross, wall, terminal

    public var spokenName: String {
        switch self {
        case .source: "light source"
        case .goal: "destination"
        case .elbow: "corner"
        case .straight: "straight"
        case .splitter: "splitter"
        case .cross: "crossing"
        case .wall: "empty space"
        case .terminal: "star well"
        }
    }
}

public struct Tile: Codable, Equatable, Sendable {
    public var kind: TileKind
    public var rotation: Int
    public var locked: Bool
    public var group: Int?
    public var star: Bool

    public init(kind: TileKind, rotation: Int = 0, locked: Bool = false, group: Int? = nil, star: Bool = false) {
        self.kind = kind
        self.rotation = ((rotation % 4) + 4) % 4
        self.locked = locked
        self.group = group
        self.star = star
    }

    public var ports: [Direction] {
        let base: [Direction]
        switch kind {
        case .source, .goal, .terminal: base = [.north]
        case .elbow: base = [.north, .east]
        case .straight: base = [.north, .south]
        case .splitter: base = [.north, .east, .west]
        case .cross: base = Direction.allCases
        case .wall: base = []
        }
        return base.map { $0.rotated(by: rotation) }.sorted { $0.rawValue < $1.rawValue }
    }

    public var isRotatable: Bool { !locked && kind != .source && kind != .goal && kind != .wall && kind != .cross }
}

public struct Level: Identifiable, Codable, Equatable, Sendable {
    public var id: Int
    public var chapter: Int
    public var name: String
    public var subtitle: String
    public var size: Int
    public var tiles: [Tile]
    /// One authored solution. Other valid solutions are accepted by the tracer.
    public var solution: [Int]

    public init(id: Int, chapter: Int, name: String, subtitle: String, size: Int, tiles: [Tile], solution: [Int]) {
        self.id = id; self.chapter = chapter; self.name = name; self.subtitle = subtitle
        self.size = size; self.tiles = tiles; self.solution = solution
    }

    var hasValidShape: Bool { size > 0 && tiles.count / size == size && tiles.count % size == 0 }
    public var stars: Int { tiles.filter(\.star).count }
    public var initialRotations: [Int] { tiles.map(\.rotation) }
    public func contains(_ cell: Cell) -> Bool { cell.row >= 0 && cell.col >= 0 && cell.row < size && cell.col < size }
    public func index(of cell: Cell) -> Int { cell.row * size + cell.col }
    public func cell(at index: Int) -> Cell { Cell(row: index / size, col: index % size) }
    public func tile(at cell: Cell) -> Tile? {
        guard hasValidShape, contains(cell), tiles.indices.contains(index(of: cell)) else { return nil }
        return tiles[index(of: cell)]
    }
}

public struct BeamSegment: Hashable, Codable, Sendable {
    public var cell: Cell
    /// A direction names the edge of this cell. Nil denotes the cell center.
    public var from: Direction?
    public var to: Direction?
    public init(cell: Cell, from: Direction?, to: Direction?) { self.cell = cell; self.from = from; self.to = to }
}

public struct TraceResult: Sendable {
    public var litCells: Set<Cell>
    public var collectedStars: Set<Cell>
    public var goalReached: Bool
    public var isSolved: Bool
    public var segments: [BeamSegment]
    public var loopDetected: Bool
}

public struct Hint: Equatable, Sendable {
    public var cell: Cell
    public var steps: Int
    public init(cell: Cell, steps: Int) { self.cell = cell; self.steps = steps }
}

public enum BoardEngine {
    private struct Ray: Hashable {
        var cell: Cell
        var entry: Direction
    }

    /// Traces at most four directed entries per cell. Split branches are evaluated independently;
    /// crossings carry each beam straight through, and a destination never emits light onward.
    public static func trace(level: Level, rotations: [Int]? = nil) -> TraceResult {
        var lit = Set<Cell>()
        var stars = Set<Cell>()
        var segments: [BeamSegment] = []
        var goalReached = false
        var loopDetected = false
        guard level.hasValidShape,
              rotations == nil || rotations?.count == level.tiles.count else {
            return TraceResult(litCells: [], collectedStars: [], goalReached: false, isSolved: false, segments: [], loopDetected: false)
        }
        var tiles = level.tiles
        if let rotations {
            for i in tiles.indices { tiles[i].rotation = rotations[i] }
        }
        var queue: [(Ray, Set<Ray>)] = []
        for i in tiles.indices where tiles[i].kind == .source {
            let cell = level.cell(at: i)
            lit.insert(cell)
            if tiles[i].star { stars.insert(cell) }
            if let exit = tiles[i].ports.first {
                segments.append(BeamSegment(cell: cell, from: nil, to: exit))
                queue.append((Ray(cell: cell.neighbor(exit), entry: exit.opposite), []))
            }
        }
        var visited = Set<Ray>()
        var cursor = 0
        while cursor < queue.count {
            let (ray, ancestors) = queue[cursor]
            cursor += 1
            if ancestors.contains(ray) { loopDetected = true; continue }
            guard level.contains(ray.cell), !visited.contains(ray) else { continue }
            visited.insert(ray)
            let tile = tiles[level.index(of: ray.cell)]
            guard tile.ports.contains(ray.entry), tile.kind != .source else { continue }
            lit.insert(ray.cell)
            if tile.star { stars.insert(ray.cell) }
            if tile.kind == .goal {
                goalReached = true
                segments.append(BeamSegment(cell: ray.cell, from: ray.entry, to: nil))
                continue
            }
            if tile.kind == .terminal {
                segments.append(BeamSegment(cell: ray.cell, from: ray.entry, to: nil))
                continue
            }
            let exits = tile.kind == .cross ? [ray.entry.opposite] : tile.ports.filter { $0 != ray.entry }
            var nextAncestors = ancestors
            nextAncestors.insert(ray)
            for exit in exits {
                segments.append(BeamSegment(cell: ray.cell, from: ray.entry, to: exit))
                queue.append((Ray(cell: ray.cell.neighbor(exit), entry: exit.opposite), nextAncestors))
            }
        }
        return TraceResult(litCells: lit, collectedStars: stars, goalReached: goalReached,
                           isSolved: goalReached && stars.count == level.stars, segments: segments, loopDetected: loopDetected)
    }

    /// A linked group always moves by the same delta, retaining reachability from the authored solution.
    public static func rotated(level: Level, rotations: [Int], at cell: Cell, steps: Int = 1) -> [Int] {
        guard level.hasValidShape, rotations.count == level.tiles.count,
              let tile = level.tile(at: cell), tile.isRotatable else { return rotations }
        var result = rotations
        for i in level.tiles.indices {
            let candidate = level.tiles[i]
            if i == level.index(of: cell) || (tile.group != nil && candidate.group == tile.group && candidate.isRotatable) {
                result[i] = ((result[i] % 4 + steps % 4) % 4 + 4) % 4
            }
        }
        return result
    }

    /// Aligns one authored tile or linked group, preferring the current
    /// light path and its blocked outgoing neighbors.
    public static func hint(level: Level, rotations: [Int]) -> Hint? {
        guard level.hasValidShape, rotations.count == level.tiles.count,
              level.solution.count == level.tiles.count else { return nil }
        let light = trace(level: level, rotations: rotations)
        guard !light.isSolved else { return nil }

        var candidates: [Int] = []
        var seen = Set<Int>()
        func consider(_ cell: Cell) {
            guard level.contains(cell) else { return }
            let index = level.index(of: cell)
            guard level.tiles.indices.contains(index),
                  seen.insert(index).inserted else { return }
            candidates.append(index)
        }
        for segment in light.segments {
            consider(segment.cell)
            if let exit = segment.to { consider(segment.cell.neighbor(exit)) }
        }
        for index in level.tiles.indices where seen.insert(index).inserted {
            candidates.append(index)
        }
        for index in candidates where level.tiles[index].isRotatable {
            var current = level.tiles[index]
            var target = current
            current.rotation = rotations[index]
            target.rotation = level.solution[index]
            if current.ports != target.ports {
                let steps = ((level.solution[index] % 4 - rotations[index] % 4) % 4 + 4) % 4
                return Hint(cell: level.cell(at: index), steps: steps)
            }
        }
        return nil
    }
}

/// Chooses an unfinished constellation without discarding an active replay.
/// Completing a late chapter wraps back to any earlier unfinished puzzles.
public enum JourneyNavigation {
    public static func continueLevel(levels: [Level], selectedLevel: Int,
                                     completed: Set<Int>, selectedIsSolved: Bool) -> Int? {
        guard !levels.isEmpty else { return nil }
        if let selected = levels.firstIndex(where: { $0.id == selectedLevel }) {
            if !selectedIsSolved { return levels[selected].id }
            for offset in 1...levels.count {
                let level = levels[(selected + offset) % levels.count]
                if !completed.contains(level.id) { return level.id }
            }
            return nil
        }
        return levels.first(where: { !completed.contains($0.id) })?.id
    }
}
