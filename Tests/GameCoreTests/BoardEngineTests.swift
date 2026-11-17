import XCTest
@testable import GameCore

final class BoardEngineTests: XCTestCase {
    private func board(size: Int = 3, _ entries: [(Int, Int, Tile)]) -> Level {
        var tiles = Array(repeating: Tile(kind: .wall, locked: true), count: size * size)
        for (row, col, tile) in entries { tiles[row * size + col] = tile }
        return Level(id: 999, chapter: 0, name: "Test", subtitle: "", size: size,
                     tiles: tiles, solution: tiles.map(\.rotation))
    }

    private var cornerBoard: Level {
        board([
            (1, 0, Tile(kind: .source, rotation: 1, locked: true)),
            (1, 1, Tile(kind: .elbow, rotation: 3, star: true)),
            (0, 1, Tile(kind: .goal, rotation: 2, locked: true))
        ])
    }

    func testDirectionsAndPortsRotateClockwise() {
        XCTAssertEqual(Direction.north.rotated(by: 1), .east)
        XCTAssertEqual(Direction.north.rotated(by: -1), .west)
        XCTAssertEqual(Direction.west.opposite, .east)
        XCTAssertEqual(Tile(kind: .elbow, rotation: 0).ports, [.north, .east])
        XCTAssertEqual(Tile(kind: .elbow, rotation: 1).ports, [.east, .south])
        XCTAssertEqual(Tile(kind: .splitter, rotation: 2).ports, [.east, .south, .west])
        XCTAssertEqual(Cell(row: 2, col: 3).neighbor(.north), Cell(row: 1, col: 3))
    }

    func testLightTurnsCollectsStarAndStopsAtDestination() {
        let result = BoardEngine.trace(level: cornerBoard)
        XCTAssertTrue(result.isSolved)
        XCTAssertTrue(result.goalReached)
        XCTAssertEqual(result.collectedStars, [Cell(row: 1, col: 1)])
        XCTAssertEqual(result.litCells, [Cell(row: 1, col: 0), Cell(row: 1, col: 1), Cell(row: 0, col: 1)])
        XCTAssertEqual(result.segments, [
            BeamSegment(cell: Cell(row: 1, col: 0), from: nil, to: .east),
            BeamSegment(cell: Cell(row: 1, col: 1), from: .west, to: .north),
            BeamSegment(cell: Cell(row: 0, col: 1), from: .south, to: nil)
        ])
    }

    func testClosedEntryDoesNotIlluminateOrCollectStar() {
        let level = cornerBoard
        let changed = BoardEngine.rotated(level: level, rotations: level.initialRotations, at: Cell(row: 1, col: 1))
        let result = BoardEngine.trace(level: level, rotations: changed)
        XCTAssertFalse(result.isSolved)
        XCTAssertFalse(result.goalReached)
        XCTAssertTrue(result.collectedStars.isEmpty)
        XCTAssertEqual(result.litCells, [Cell(row: 1, col: 0)])
    }

    func testSplitterLightsGoalAndIndependentStarWell() {
        let level = board([
            (1, 0, Tile(kind: .source, rotation: 1, locked: true)),
            (1, 1, Tile(kind: .splitter)),
            (1, 2, Tile(kind: .goal, rotation: 3, locked: true)),
            (0, 1, Tile(kind: .terminal, rotation: 2, star: true))
        ])
        let solved = BoardEngine.trace(level: level)
        XCTAssertTrue(solved.isSolved)
        XCTAssertEqual(solved.segments.filter { $0.cell == Cell(row: 1, col: 1) }.count, 2)
        let changed = BoardEngine.rotated(level: level, rotations: level.initialRotations, at: Cell(row: 0, col: 1))
        let missingStar = BoardEngine.trace(level: level, rotations: changed)
        XCTAssertTrue(missingStar.goalReached)
        XCTAssertFalse(missingStar.isSolved, "Reaching the goal without every star must not win")
        XCTAssertTrue(missingStar.collectedStars.isEmpty)
    }

    func testCrossingNeverTurnsOrSplits() {
        let level = board([
            (1, 0, Tile(kind: .source, rotation: 1, locked: true)),
            (1, 1, Tile(kind: .cross, locked: true)),
            (1, 2, Tile(kind: .terminal, rotation: 3, star: true)),
            (0, 1, Tile(kind: .goal, rotation: 2, locked: true))
        ])
        let result = BoardEngine.trace(level: level)
        XCTAssertEqual(result.collectedStars.count, 1)
        XCTAssertFalse(result.goalReached)
        XCTAssertFalse(result.litCells.contains(Cell(row: 0, col: 1)))
        XCTAssertEqual(result.segments.filter { $0.cell == Cell(row: 1, col: 1) }, [
            BeamSegment(cell: Cell(row: 1, col: 1), from: .west, to: .east)
        ])
    }

    func testCrossingCanCarryTheSameRayTwiceOnDifferentAxes() {
        let level = LevelCatalog.levels[18]
        let result = BoardEngine.trace(level: level, rotations: level.solution)
        XCTAssertTrue(result.isSolved)
        XCTAssertEqual(Set(result.segments.filter { $0.cell == Cell(row: 2, col: 2) }), [
            BeamSegment(cell: Cell(row: 2, col: 2), from: .west, to: .east),
            BeamSegment(cell: Cell(row: 2, col: 2), from: .north, to: .south)
        ])
    }

    func testConnectedLoopTerminatesAndReportsCycle() {
        let level = board([
            (1, 0, Tile(kind: .source, rotation: 1, locked: true)),
            (1, 1, Tile(kind: .splitter)),
            (0, 1, Tile(kind: .elbow, rotation: 1)),
            (0, 2, Tile(kind: .elbow, rotation: 2, star: true)),
            (1, 2, Tile(kind: .elbow, rotation: 3)),
            (2, 2, Tile(kind: .goal, locked: true))
        ])
        let result = BoardEngine.trace(level: level)
        XCTAssertTrue(result.loopDetected)
        XCTAssertFalse(result.goalReached)
        XCTAssertLessThan(result.segments.count, 20)
        XCTAssertEqual(result.collectedStars.count, 1)
    }

    func testLockedTilesAndOutOfBoundsRotationDoNothing() {
        let level = cornerBoard
        for cell in [Cell(row: 1, col: 0), Cell(row: 0, col: 1), Cell(row: 2, col: 2), Cell(row: -1, col: 0)] {
            XCTAssertEqual(BoardEngine.rotated(level: level, rotations: level.initialRotations, at: cell), level.initialRotations)
        }
    }

    func testLinkedTilesRotateTogetherAndFourTurnsRestoreState() {
        let level = LevelCatalog.levels[27]
        let first = Cell(row: 3, col: 2)
        let second = Cell(row: 1, col: 2)
        XCTAssertEqual(level.tile(at: first)?.group, level.tile(at: second)?.group)
        var rotations = level.initialRotations
        rotations = BoardEngine.rotated(level: level, rotations: rotations, at: first)
        XCTAssertEqual(rotations[level.index(of: first)], (level.initialRotations[level.index(of: first)] + 1) % 4)
        XCTAssertEqual(rotations[level.index(of: second)], (level.initialRotations[level.index(of: second)] + 1) % 4)
        rotations = BoardEngine.rotated(level: level, rotations: rotations, at: second, steps: 3)
        XCTAssertEqual(rotations, level.initialRotations)
    }

    func testMalformedInputFailsClosedWithoutCrash() {
        var level = cornerBoard
        XCTAssertFalse(BoardEngine.trace(level: level, rotations: []).isSolved)
        XCTAssertNil(BoardEngine.hint(level: level, rotations: []))
        XCTAssertEqual(BoardEngine.rotated(level: level, rotations: [], at: Cell(row: 1, col: 1)), [])
        level.tiles.removeLast()
        XCTAssertFalse(BoardEngine.trace(level: level).isSolved)
    }

    func testHintsTreatStraightHalfTurnAsEquivalent() {
        let level = board([
            (1, 0, Tile(kind: .source, rotation: 1, locked: true)),
            (1, 1, Tile(kind: .straight, rotation: 1, star: true)),
            (1, 2, Tile(kind: .goal, rotation: 3, locked: true))
        ])
        var rotations = level.initialRotations
        rotations[4] += 2
        XCTAssertTrue(BoardEngine.trace(level: level, rotations: rotations).isSolved)
        XCTAssertNil(BoardEngine.hint(level: level, rotations: rotations))
    }

    func testAllThirtySixAuthoredLevelsAreValidInitiallyUnsolvedAndSolvable() {
        XCTAssertEqual(LevelCatalog.levels.map(\.id), Array(1...36))
        XCTAssertEqual(LevelCatalog.chapters.count, 4)
        for chapter in 1...4 { XCTAssertEqual(LevelCatalog.levels.filter { $0.chapter == chapter }.count, 9) }
        for level in LevelCatalog.levels {
            XCTAssertTrue((5...6).contains(level.size), "Level \(level.id)")
            XCTAssertEqual(level.tiles.count, level.size * level.size)
            XCTAssertEqual(level.solution.count, level.tiles.count)
            XCTAssertEqual(level.tiles.filter { $0.kind == .source }.count, 1)
            XCTAssertEqual(level.tiles.filter { $0.kind == .goal }.count, 1)
            XCTAssertGreaterThan(level.stars, 0)
            XCTAssertFalse(BoardEngine.trace(level: level).isSolved, "Level \(level.id) starts solved")
            let solved = BoardEngine.trace(level: level, rotations: level.solution)
            XCTAssertTrue(solved.isSolved, "Level \(level.id) authored solution fails; \(solved.collectedStars.count)/\(level.stars) stars, goal \(solved.goalReached)")
            XCTAssertEqual(solved.collectedStars.count, level.stars)
            XCTAssertLessThanOrEqual(solved.segments.count, level.tiles.count * 8)
            let groups = Dictionary(grouping: level.tiles.compactMap(\.group), by: { $0 })
            if level.chapter == 4 { XCTAssertFalse(groups.isEmpty, "Level \(level.id) needs linked turns") }
            for count in groups.values.map(\.count) { XCTAssertGreaterThanOrEqual(count, 2) }
        }
    }

    func testHintsSolveEveryLevelFromInitialAndArbitrarilyRotatedReachableStates() {
        var generator: UInt64 = 0x4C554D41
        for level in LevelCatalog.levels {
            for scramble in 0..<8 {
                var rotations = level.initialRotations
                if scramble > 0 {
                    for _ in 0..<24 {
                        generator = generator &* 6364136223846793005 &+ 1442695040888963407
                        let index = Int((generator >> 32) % UInt64(level.tiles.count))
                        rotations = BoardEngine.rotated(level: level, rotations: rotations, at: level.cell(at: index))
                    }
                }
                var count = 0
                while let hint = BoardEngine.hint(level: level, rotations: rotations), count <= level.tiles.count {
                    let previous = rotations
                    rotations = BoardEngine.rotated(level: level, rotations: rotations, at: hint.cell, steps: hint.steps)
                    XCTAssertNotEqual(rotations, previous, "Hint must change a valid tile: level \(level.id)")
                    count += 1
                }
                XCTAssertTrue(BoardEngine.trace(level: level, rotations: rotations).isSolved, "Hints cannot solve level \(level.id), scramble \(scramble)")
                XCTAssertLessThanOrEqual(count, level.tiles.count)
            }
        }
    }

    func testHandcraftedOnboardingNeedsOneTwoThenThreeHints() {
        for (offset, expected) in [1, 2, 3].enumerated() {
            let level = LevelCatalog.levels[offset]
            var rotations = level.initialRotations
            var count = 0
            while let hint = BoardEngine.hint(level: level, rotations: rotations), count < 10 {
                XCTAssertEqual(hint.steps, 1, "Each teaching corner needs one clockwise tap")
                rotations = BoardEngine.rotated(level: level, rotations: rotations, at: hint.cell, steps: hint.steps)
                count += 1
            }
            XCTAssertEqual(count, expected)
            XCTAssertTrue(BoardEngine.trace(level: level, rotations: rotations).isSolved)
        }
    }

    func testFirstHintAdvancesLightOnEarlyComplexBoards() throws {
        for id in [4, 5, 19] {
            let level = try XCTUnwrap(LevelCatalog.levels.first { $0.id == id })
            let source = try XCTUnwrap(level.tiles.firstIndex { $0.kind == .source })
            let exit = try XCTUnwrap(level.tiles[source].ports.first)
            let firstChannel = level.cell(at: source).neighbor(exit)
            let before = BoardEngine.trace(level: level, rotations: level.initialRotations)
            XCTAssertFalse(before.litCells.contains(firstChannel))
            let hint = try XCTUnwrap(BoardEngine.hint(level: level, rotations: level.initialRotations))
            XCTAssertEqual(hint, BoardEngine.hint(level: level, rotations: level.initialRotations))
            let changed = BoardEngine.rotated(level: level, rotations: level.initialRotations,
                                             at: hint.cell, steps: hint.steps)
            let after = BoardEngine.trace(level: level, rotations: changed)
            XCTAssertTrue(after.litCells.contains(firstChannel), "Level \(id): the opening channel should receive light")
            XCTAssertGreaterThan(after.litCells.count, before.litCells.count,
                                 "Level \(id): the first hint should visibly advance the light")
        }
    }

    func testExtremeTurnCountsNormalizeWithoutOverflow() {
        for steps in [Int.min, Int.min + 1, -5, -1, 0, 4, Int.max - 1, Int.max] {
            let normalized = ((steps % 4) + 4) % 4
            for direction in Direction.allCases {
                XCTAssertEqual(direction.rotated(by: steps), direction.rotated(by: normalized))
            }
            let level = LevelCatalog.levels[27]
            let cell = Cell(row: 3, col: 2)
            XCTAssertEqual(BoardEngine.rotated(level: level, rotations: level.initialRotations, at: cell, steps: steps),
                           BoardEngine.rotated(level: level, rotations: level.initialRotations, at: cell, steps: normalized))
        }
    }

    func testExtremeRotationValuesTraceAndHintLikeNormalizedValues() {
        var level = cornerBoard
        let cell = Cell(row: 1, col: 1)
        let index = level.index(of: cell)
        for rotation in [Int.min, Int.min + 1, Int.max - 1, Int.max] {
            var raw = level.initialRotations
            raw[index] = rotation
            var normalized = raw
            normalized[index] = ((rotation % 4) + 4) % 4
            let expected = BoardEngine.trace(level: level, rotations: normalized)
            let actual = BoardEngine.trace(level: level, rotations: raw)
            XCTAssertEqual(actual.segments, expected.segments)
            XCTAssertEqual(actual.isSolved, expected.isSolved)
            XCTAssertEqual(BoardEngine.hint(level: level, rotations: raw),
                           BoardEngine.hint(level: level, rotations: normalized))
            XCTAssertEqual(BoardEngine.rotated(level: level, rotations: raw, at: cell, steps: Int.max),
                           BoardEngine.rotated(level: level, rotations: normalized, at: cell, steps: 3))
        }
        level.solution[index] = Int.min
        XCTAssertNotNil(BoardEngine.hint(level: level, rotations: level.initialRotations.map { _ in Int.max }))
    }

    func testMalformedBoardDimensionsFailClosedForEveryEngineEntryPoint() {
        for size in [0, -1, Int.min, Int.max] {
            let level = Level(id: 999, chapter: 0, name: "Invalid", subtitle: "", size: size,
                              tiles: [Tile(kind: .elbow)], solution: [0])
            XCTAssertFalse(BoardEngine.trace(level: level).isSolved)
            XCTAssertNil(BoardEngine.hint(level: level, rotations: [1]))
            XCTAssertEqual(BoardEngine.rotated(level: level, rotations: [1], at: Cell(row: 0, col: 0)), [1])
            XCTAssertNil(level.tile(at: Cell(row: Int.max - 1, col: Int.max - 1)))
        }
        var incomplete = cornerBoard
        incomplete.tiles.removeLast()
        XCTAssertNil(BoardEngine.hint(level: incomplete, rotations: incomplete.initialRotations))
        XCTAssertEqual(BoardEngine.rotated(level: incomplete, rotations: incomplete.initialRotations,
                                          at: Cell(row: 1, col: 1)), incomplete.initialRotations)
    }

    func testTraceIsDeterministicAndBoundedAcrossTwoThousandStates() {
        var generator: UInt64 = 0x53544152
        let start = Date()
        var count = 0
        for level in LevelCatalog.levels {
            var rotations = level.initialRotations
            for _ in 0..<64 {
                generator = generator &* 2862933555777941757 &+ 3037000493
                let index = Int((generator >> 32) % UInt64(level.tiles.count))
                rotations = BoardEngine.rotated(level: level, rotations: rotations, at: level.cell(at: index))
                let first = BoardEngine.trace(level: level, rotations: rotations)
                let second = BoardEngine.trace(level: level, rotations: rotations)
                XCTAssertEqual(first.segments, second.segments)
                XCTAssertEqual(first.collectedStars, second.collectedStars)
                XCTAssertEqual(first.isSolved, second.isSolved)
                XCTAssertLessThanOrEqual(first.segments.count, level.tiles.count * 8)
                count += 1
            }
        }
        print("Engine stress: \(count) states, each traced twice, \(String(format: "%.3f", Date().timeIntervalSince(start)))s elapsed on this Mac")
    }
}
