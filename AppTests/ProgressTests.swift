import XCTest
@testable import LumenWeave

@MainActor
final class ProgressTests: XCTestCase {
    private func storage() -> UserDefaults {
        let name = "LumaTangle.tests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: name)!
        defaults.removePersistentDomain(forName: name)
        addTeardownBlock { defaults.removePersistentDomain(forName: name) }
        return defaults
    }

    func testCompletionUndoAndReplaySurviveReload() {
        let defaults = storage()
        let original = GameModel(defaults: defaults)
        original.open(1)
        original.hint()
        XCTAssertTrue(original.trace.isSolved)
        XCTAssertTrue(original.saved.completed.contains(1))
        XCTAssertNil(original.saved.bestMoves["1"], "Assisted completion must not create an unassisted record")
        let reloaded = GameModel(defaults: defaults)
        XCTAssertEqual(reloaded.session.rotations, original.session.rotations)
        XCTAssertEqual(reloaded.session.moves, 1)
        XCTAssertTrue(reloaded.trace.isSolved)
        reloaded.undo()
        XCTAssertFalse(reloaded.trace.isSolved)
        XCTAssertTrue(reloaded.saved.completed.contains(1))
        XCTAssertEqual(reloaded.session.moves, 0)
        reloaded.restart()
        XCTAssertEqual(reloaded.session.hints, 0)
        XCTAssertTrue(reloaded.session.history.isEmpty)
    }

    func testInterruptedLevelsAndSettingsRemainSeparate() {
        let defaults = storage()
        let game = GameModel(defaults: defaults)
        game.open(5)
        game.hint()
        let fifth = game.session.rotations
        game.open(10)
        game.hint()
        game.saved.haptics = false
        game.saved.brighterPaths = true
        game.persist()
        let restored = GameModel(defaults: defaults)
        XCTAssertEqual(restored.saved.selectedLevel, 10)
        XCTAssertFalse(restored.saved.haptics)
        XCTAssertTrue(restored.saved.brighterPaths)
        restored.open(5)
        XCTAssertEqual(restored.session.rotations, fifth)
        XCTAssertEqual(restored.session.moves, 1)
    }

    func testCorruptSaveIsRetainedAndFreshProgressLoads() {
        let defaults = storage()
        let corrupt = Data("not json".utf8)
        defaults.set(corrupt, forKey: "LumaTangle.save.v1")
        let game = GameModel(defaults: defaults)
        XCTAssertTrue(game.recoveredSave)
        XCTAssertEqual(defaults.data(forKey: "LumaTangle.unreadableSave"), corrupt)
        XCTAssertEqual(game.saved.selectedLevel, 1)
        XCTAssertEqual(game.session.moves, 0)
        game.resetProgress()
        XCTAssertNil(defaults.data(forKey: "LumaTangle.unreadableSave"))
        XCTAssertFalse(game.recoveredSave)
    }

    func testInvalidSessionAndUnknownLevelAreSanitized() throws {
        let defaults = storage()
        var save = SavedGame()
        save.selectedLevel = 999
        save.completed = [1, 999]
        save.sessions["1"] = PuzzleSession(rotations: [99])
        defaults.set(try JSONEncoder().encode(save), forKey: "LumaTangle.save.v1")
        let game = GameModel(defaults: defaults)
        XCTAssertEqual(game.saved.selectedLevel, 1)
        XCTAssertEqual(game.saved.completed, [1])
        XCTAssertNil(game.saved.sessions["1"])
        XCTAssertFalse(game.trace.isSolved)
    }

    func testResetErasesAllOwnedProgressAndPreferences() {
        let defaults = storage()
        defaults.set("keep", forKey: "unrelated")
        let game = GameModel(defaults: defaults)
        game.open(1)
        game.hint()
        game.saved.haptics = false
        game.resetProgress()
        let restored = GameModel(defaults: defaults)
        XCTAssertTrue(restored.saved.completed.isEmpty)
        XCTAssertTrue(restored.saved.sessions.isEmpty)
        XCTAssertTrue(restored.saved.haptics)
        XCTAssertEqual(defaults.string(forKey: "unrelated"), "keep")
    }

    func testFixedTileAndDesynchronizedLinkCorruptionCannotTrapPlayer() throws {
        let defaults = storage()
        var save = SavedGame()
        let first = LevelCatalog.levels[0]
        var invalidFixed = first.initialRotations
        let fixed = first.tiles.firstIndex { $0.kind == .source }!
        invalidFixed[fixed] = (invalidFixed[fixed] + 1) % 4
        save.sessions["1"] = PuzzleSession(rotations: invalidFixed)
        let linked = LevelCatalog.levels[27]
        var invalidLink = linked.initialRotations
        let member = linked.tiles.firstIndex { $0.group != nil }!
        invalidLink[member] = (invalidLink[member] + 1) % 4
        save.sessions["28"] = PuzzleSession(rotations: invalidLink)
        defaults.set(try JSONEncoder().encode(save), forKey: "LumaTangle.save.v1")
        let restored = GameModel(defaults: defaults)
        XCTAssertNil(restored.saved.sessions["1"])
        XCTAssertNil(restored.saved.sessions["28"])
    }

    func testEntireCollectionCompletesAndReloadsThroughRealGameModel() {
        let defaults = storage()
        let game = GameModel(defaults: defaults)
        for level in game.levels {
            game.open(level.id)
            var nudges = 0
            while !game.trace.isSolved && nudges < level.tiles.count * 2 {
                game.hint()
                nudges += 1
            }
            XCTAssertTrue(game.trace.isSolved, "Constellation \(level.id) must finish through app actions")
            XCTAssertTrue(game.saved.completed.contains(level.id))
        }
        let restored = GameModel(defaults: defaults)
        XCTAssertEqual(restored.saved.completed.count, 36)
        XCTAssertEqual(restored.saved.selectedLevel, 36)
        XCTAssertEqual(restored.saved.sessions.count, 36)
        XCTAssertEqual(restored.progress, 1)
        XCTAssertTrue(restored.trace.isSolved)
        restored.restart()
        XCTAssertFalse(restored.trace.isSolved)
        XCTAssertEqual(restored.saved.completed.count, 36)
    }

    func testMaximumSavedCountersCannotCrashTurnOrHint() throws {
        let defaults = storage()
        var saved = SavedGame()
        saved.selectedLevel = 5
        let level = LevelCatalog.levels[4]
        saved.sessions["5"] = PuzzleSession(rotations: level.initialRotations, moves: Int.max, hints: Int.max)
        defaults.set(try JSONEncoder().encode(saved), forKey: "LumaTangle.save.v1")
        let game = GameModel(defaults: defaults)
        let before = game.session.rotations
        game.hint()
        XCTAssertNotEqual(game.session.rotations, before)
        XCTAssertEqual(game.session.moves, Int.max)
        XCTAssertEqual(game.session.hints, Int.max)
        let movable = level.tiles.firstIndex(where: \.isRotatable)!
        game.turn(level.cell(at: movable))
        XCTAssertEqual(game.session.moves, Int.max)
        let restored = GameModel(defaults: defaults)
        XCTAssertEqual(restored.session.rotations, game.session.rotations)
        XCTAssertEqual(restored.session.moves, Int.max)
        XCTAssertEqual(restored.session.hints, Int.max)
    }

    func testInvalidRecordsAndNoncanonicalSessionsAreDiscarded() throws {
        let defaults = storage()
        var saved = SavedGame()
        saved.bestMoves = ["1": -1, "2": 8, "3": 0, "02": 2, "999": 1]
        saved.sessions["01"] = PuzzleSession(rotations: LevelCatalog.levels[0].initialRotations)
        defaults.set(try JSONEncoder().encode(saved), forKey: "LumaTangle.save.v1")
        let game = GameModel(defaults: defaults)
        XCTAssertEqual(game.saved.bestMoves, ["2": 8])
        XCTAssertTrue(game.saved.sessions.isEmpty)
        game.open(1)
        game.turn(Cell(row: 3, col: 2))
        XCTAssertTrue(game.trace.isSolved)
        XCTAssertEqual(game.saved.bestMoves["1"], 1)
    }

    func testRecoveryNoticeAndOriginalBytesSurviveFreshSaveAndRelaunch() {
        let defaults = storage()
        let corrupt = Data("damaged progress".utf8)
        defaults.set(corrupt, forKey: "LumaTangle.save.v1")
        let game = GameModel(defaults: defaults)
        game.open(5)
        game.hint()
        let restored = GameModel(defaults: defaults)
        XCTAssertTrue(restored.recoveredSave)
        XCTAssertEqual(defaults.data(forKey: "LumaTangle.unreadableSave"), corrupt)
        XCTAssertEqual(restored.session.rotations, game.session.rotations)
        restored.resetProgress()
        XCTAssertFalse(GameModel(defaults: defaults).recoveredSave)
        XCTAssertNil(defaults.data(forKey: "LumaTangle.unreadableSave"))
    }

    func testPreferenceActionsPersistWithoutAViewLifecycleCallback() {
        let defaults = storage()
        let game = GameModel(defaults: defaults)
        game.setHaptics(false)
        XCTAssertFalse(GameModel(defaults: defaults).saved.haptics)
        game.setBrighterPaths(true)
        let restored = GameModel(defaults: defaults)
        XCTAssertFalse(restored.saved.haptics)
        XCTAssertTrue(restored.saved.brighterPaths)
    }

    func testLongSessionKeepsBoundedUndoAndReloadableProgress() {
        let defaults = storage()
        let game = GameModel(defaults: defaults)
        game.open(5)
        let index = game.level.tiles.firstIndex(where: \.isRotatable)!
        for _ in 0..<305 { game.turn(game.level.cell(at: index)) }
        XCTAssertEqual(game.session.moves, 305)
        XCTAssertEqual(game.session.history.count, 300)
        let restored = GameModel(defaults: defaults)
        XCTAssertEqual(restored.session.rotations, game.session.rotations)
        XCTAssertEqual(restored.session.history.count, 300)
        for _ in 0..<300 { restored.undo() }
        XCTAssertTrue(restored.session.history.isEmpty)
        XCTAssertEqual(restored.session.moves, 5)
    }
}
