import XCTest
@testable import GameCore

final class JourneyNavigationTests: XCTestCase {
    private let levels = LevelCatalog.levels

    func testIncompleteCurrentPuzzleAndReplayStaySelected() {
        XCTAssertEqual(JourneyNavigation.continueLevel(levels: levels, selectedLevel: 5,
                       completed: [], selectedIsSolved: false), 5)
        XCTAssertEqual(JourneyNavigation.continueLevel(levels: levels, selectedLevel: 5,
                       completed: [5], selectedIsSolved: false), 5)
    }

    func testFinishedPuzzleSkipsCompletedNeighbors() {
        XCTAssertEqual(JourneyNavigation.continueLevel(levels: levels, selectedLevel: 4,
                       completed: [4, 5, 6], selectedIsSolved: true), 7)
    }

    func testFinalPuzzleWrapsBackToUnfinishedCollection() {
        XCTAssertEqual(JourneyNavigation.continueLevel(levels: levels, selectedLevel: 36,
                       completed: [1, 2, 36], selectedIsSolved: true), 3)
    }

    func testCompletedCollectionHasNoFalseContinueDestination() {
        XCTAssertNil(JourneyNavigation.continueLevel(levels: levels, selectedLevel: 36,
                     completed: Set(levels.map(\.id)), selectedIsSolved: true))
    }

    func testUnknownSelectionAndEmptyCatalogRemainSafe() {
        XCTAssertEqual(JourneyNavigation.continueLevel(levels: levels, selectedLevel: Int.max,
                       completed: [1, 2], selectedIsSolved: false), 3)
        XCTAssertNil(JourneyNavigation.continueLevel(levels: [], selectedLevel: 1,
                     completed: [], selectedIsSolved: false))
    }
}
