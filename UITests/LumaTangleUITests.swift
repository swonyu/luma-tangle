import XCTest
import UIKit

@MainActor
final class LumaTangleUITests: XCTestCase {
    private var app: XCUIApplication!
    override func setUp() async throws {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchArguments = ["-ui-testing-reset"]
        app.launch()
    }

    override func tearDown() async throws {
        if let testRun, testRun.failureCount > 0 {
            capture("failure-screen")
            let hierarchy = XCTAttachment(string: app.debugDescription)
            hierarchy.name = "failure-accessibility-hierarchy"
            hierarchy.lifetime = .keepAlways
            add(hierarchy)
        }
        XCUIDevice.shared.orientation = .portrait
        app.terminate()
    }

    private func capture(_ name: String) {
        let appCapture = app.screenshot()
        let screenCapture = XCUIScreen.main.screenshot()
        for (suffix, screenshot) in [("app-window", appCapture), ("full-screen", screenCapture)] {
            let attachment = XCTAttachment(screenshot: screenshot)
            attachment.name = "\(name)-\(suffix)"
            attachment.lifetime = .keepAlways
            add(attachment)
        }
        func describe(_ screenshot: XCUIScreenshot) -> String {
            let image = screenshot.image
            return "points=\(image.size), pixels=\(image.cgImage?.width ?? 0)x\(image.cgImage?.height ?? 0), uiImageOrientationRaw=\(image.imageOrientation.rawValue)"
        }
        let metadata = XCTAttachment(string: """
        Device orientation: \(XCUIDevice.shared.orientation.rawValue)
        App frame: \(app.frame)
        Window frame: \(app.windows.firstMatch.frame)
        App-window capture: \(describe(appCapture))
        Full-screen capture: \(describe(screenCapture))
        UIImage orientation raw values are not EXIF orientation values; inspect exported PNG metadata separately.
        These captures preserve original orientation and pixels. Geometry alone is not visual acceptance.
        """)
        metadata.name = "\(name)-capture-metadata"
        metadata.lifetime = .keepAlways
        add(metadata)
    }

    private func rotate(toLandscape landscape: Bool) {
        let window = app.windows.firstMatch
        let before = window.frame
        let longSide = max(before.width, before.height)
        let shortSide = min(before.width, before.height)
        let expectedWidth = landscape ? longSide : shortSide
        let expectedHeight = landscape ? shortSide : longSide
        XCUIDevice.shared.orientation = landscape ? .landscapeLeft : .portrait
        let settled = NSPredicate { _, _ in
            let frame = window.frame
            return abs(frame.width - expectedWidth) < 1 &&
                abs(frame.height - expectedHeight) < 1 &&
                abs(frame.minX) < 1 && abs(frame.minY) < 1
        }
        let expectation = XCTNSPredicateExpectation(predicate: settled, object: nil)
        XCTAssertEqual(XCTWaiter.wait(for: [expectation], timeout: 5), .completed,
                       "The system rotation must finish before measuring or tapping the layout")
    }

    private func openLevel(_ id: Int) {
        if app.buttons["collection"].exists { app.buttons["collection"].tap() }
        else { app.buttons["gameCollection"].tap() }
        let button = app.buttons["level_\(id)"]
        for _ in 0..<40 where !button.isHittable { app.scrollViews["collectionScroll"].swipeUp() }
        XCTAssertTrue(button.waitForExistence(timeout: 3))
        button.tap()
        XCTAssertTrue(app.staticTexts["moves"].waitForExistence(timeout: 3))
    }

    func testOnboardingCompletionReplayAndChapters() throws {
        capture("01-home")
        app.buttons["play"].tap()
        capture("02-first-light")
        XCTAssertEqual(app.staticTexts["moves"].label, "0 turns")
        app.buttons["hint"].tap()
        XCTAssertTrue(app.staticTexts["success"].waitForExistence(timeout: 3))
        capture("03-first-completion")
        app.buttons["undo"].tap()
        XCTAssertTrue(app.buttons["hint"].exists)
        XCTAssertEqual(app.staticTexts["moves"].label, "0 turns")
        app.buttons["hint"].tap()
        app.buttons["playAgain"].tap()
        XCTAssertEqual(app.staticTexts["moves"].label, "0 turns")
        app.buttons["hint"].tap()
        app.buttons["next"].tap()
        XCTAssertEqual(app.staticTexts["moves"].label, "0 turns")
        capture("04-second-constellation")
        openLevel(10)
        capture("05-branching-light")
        openLevel(19)
        capture("06-cross-currents")
        openLevel(28)
        capture("07-linked-tiles")
    }

    func testRotationUndoRestartAndPersistence() throws {
        openLevel(5)
        let tile = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'tile_' ")).firstMatch
        let original = tile.value as? String
        tile.tap()
        XCTAssertEqual(app.staticTexts["moves"].label, "1 turn")
        app.buttons["undo"].tap()
        XCTAssertEqual(tile.value as? String, original)
        XCTAssertEqual(app.staticTexts["moves"].label, "0 turns")
        tile.tap()
        let turned = tile.value as? String
        app.buttons["restart"].tap()
        XCTAssertTrue(app.alerts.buttons.matching(identifier: "restartCancel").firstMatch.waitForExistence(timeout: 3))
        app.alerts.buttons.matching(identifier: "restartCancel").firstMatch.tap()
        XCTAssertEqual(app.staticTexts["moves"].label, "1 turn")
        XCTAssertEqual(tile.value as? String, turned)
        app.buttons["restart"].tap()
        app.alerts.buttons.matching(identifier: "restartConfirm").firstMatch.tap()
        XCTAssertEqual(app.staticTexts["moves"].label, "0 turns")
        XCTAssertEqual(tile.value as? String, original)
        app.buttons["hint"].tap()
        let moves = app.staticTexts["moves"].label
        let stars = app.staticTexts["stars"].label
        XCUIDevice.shared.press(.home)
        app.activate()
        XCTAssertEqual(app.staticTexts["moves"].label, moves)
        app.terminate()
        app.launchArguments = []
        app.launch()
        app.buttons["play"].tap()
        XCTAssertEqual(app.staticTexts["moves"].label, moves)
        XCTAssertEqual(app.staticTexts["stars"].label, stars)
        app.buttons["undo"].tap()
        XCTAssertEqual(app.staticTexts["moves"].label, "0 turns")
        capture("08-resumed-puzzle")
    }

    func testSettingsRetentionAndConfirmedReset() throws {
        app.buttons["settings"].tap()
        XCTAssertEqual(app.switches.matching(identifier: "haptics").count, 1)
        XCTAssertEqual(app.switches.matching(identifier: "contrast").count, 1)
        XCTAssertEqual(app.switches["haptics"].value as? String, "1")
        XCTAssertEqual(app.switches["contrast"].value as? String, "0")
        app.switches["haptics"].tap()
        XCTAssertEqual(app.switches["haptics"].value as? String, "0", "Haptics must change on the first tap")
        app.switches["contrast"].tap()
        XCTAssertEqual(app.switches["contrast"].value as? String, "1", "Brighter paths must change on the first tap")
        capture("09-settings-privacy")
        app.buttons["settingsDone"].tap()
        app.buttons["settings"].tap()
        XCTAssertEqual(app.switches["haptics"].value as? String, "0")
        XCTAssertEqual(app.switches["contrast"].value as? String, "1")
        XCUIDevice.shared.press(.home)
        app.activate()
        XCTAssertEqual(app.switches["haptics"].value as? String, "0")
        XCTAssertEqual(app.switches["contrast"].value as? String, "1")
        app.buttons["settingsDone"].tap()
        app.terminate()
        app.launchArguments = []
        app.launch()
        app.buttons["settings"].tap()
        XCTAssertEqual(app.switches["haptics"].value as? String, "0")
        XCTAssertEqual(app.switches["contrast"].value as? String, "1")
        let reset = app.buttons["reset"]
        for _ in 0..<5 where !reset.isHittable { app.swipeUp() }
        reset.tap()
        XCTAssertTrue(app.alerts.buttons.matching(identifier: "resetCancel").firstMatch.waitForExistence(timeout: 3))
        app.alerts.buttons.matching(identifier: "resetCancel").firstMatch.tap()
        XCTAssertTrue(app.navigationBars["A quiet corner"].exists)
        reset.tap()
        app.alerts.buttons.matching(identifier: "eraseProgress").firstMatch.tap()
        XCTAssertTrue(app.buttons["play"].exists)
        app.buttons["settings"].tap()
        XCTAssertEqual(app.switches["haptics"].value as? String, "1")
        XCTAssertEqual(app.switches["contrast"].value as? String, "0")
    }

    func testRecoveryWarningReviewCancelRelaunchAndExplicitReset() throws {
        app.terminate()
        app.launchArguments = ["-ui-testing-reset", "-ui-testing-recovery-full"]
        app.launch()
        let review = app.buttons["reviewRecovery"]
        XCTAssertTrue(review.waitForExistence(timeout: 3))
        XCTAssertTrue(review.isHittable)
        capture("recovery-held-home")

        func openReset() {
            review.tap()
            let reset = app.buttons["reset"]
            for _ in 0..<12 where !reset.isHittable {
                let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.75))
                let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35))
                start.press(forDuration: 0.05, thenDragTo: end)
            }
            XCTAssertTrue(reset.isHittable)
            reset.tap()
            XCTAssertTrue(app.alerts.buttons.matching(identifier: "resetCancel").firstMatch.waitForExistence(timeout: 3))
            let explanation = app.alerts.firstMatch.staticTexts.allElementsBoundByIndex.map(\.label).joined(separator: " ")
            XCTAssertTrue(explanation.contains("recovery copies"))
        }

        openReset()
        app.alerts.buttons.matching(identifier: "resetCancel").firstMatch.tap()
        app.buttons["settingsDone"].tap()
        XCTAssertTrue(review.exists, "Cancelling reset must leave the preservation hold visible")
        app.terminate()
        app.launchArguments = []
        app.launch()
        XCTAssertTrue(review.waitForExistence(timeout: 3), "An ordinary relaunch must retain the pending original and hold")
        openReset()
        app.alerts.buttons.matching(identifier: "eraseProgress").firstMatch.tap()
        let cleared = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: review)
        XCTAssertEqual(XCTWaiter.wait(for: [cleared], timeout: 3), .completed)
        XCTAssertTrue(app.buttons["play"].isHittable)
        app.buttons["play"].tap()
        app.buttons["hint"].tap()
        XCTAssertTrue(app.staticTexts["success"].waitForExistence(timeout: 3))
        capture("recovery-reset-playable")
    }

    func testRecoveryFixtureRequiresExplicitResetFlag() throws {
        app.terminate()
        app.launchArguments = ["-ui-testing-recovery-full"]
        app.launch()
        XCTAssertTrue(app.buttons["play"].waitForExistence(timeout: 3))
        XCTAssertFalse(app.buttons["reviewRecovery"].exists)
    }

    func testLargeTextAndLandscape() throws {
        app.terminate()
        app.launchArguments = ["-ui-testing-reset", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        app.launch()
        app.buttons["settings"].tap()
        XCTAssertTrue(app.switches["haptics"].isHittable)
        app.switches["haptics"].tap()
        XCTAssertEqual(app.switches["haptics"].value as? String, "0")
        capture("10-settings-accessibility-large-text")
        app.buttons["settingsDone"].tap()
        app.buttons["play"].tap()
        capture("10-accessibility-large-text")
        XCTAssertTrue(app.buttons["hint"].isHittable)
        rotate(toLandscape: true)
        XCTAssertTrue(app.buttons["hint"].waitForExistence(timeout: 3))
        capture("11-landscape")
        XCTAssertTrue(app.buttons["hint"].isHittable)
        app.buttons["hint"].tap()
        XCTAssertTrue(app.buttons["next"].waitForExistence(timeout: 3))
        XCTAssertTrue(app.buttons["next"].isHittable)
        app.buttons["next"].tap()
        XCTAssertTrue(app.buttons["hint"].isHittable)
        app.buttons["hint"].tap()
        XCTAssertTrue(app.buttons["undo"].isEnabled)
        capture("12-accessibility-landscape-play")
        rotate(toLandscape: false)
        openLevel(10)
        XCTAssertTrue(app.buttons["hint"].isHittable)
        app.buttons["hint"].tap()
        XCTAssertTrue(app.buttons["next"].waitForExistence(timeout: 3))
        capture("15-accessibility-collection-and-branching")
    }

    func testSixBySixLandscapeBoardAndActionsRemainReachable() throws {
        openLevel(17)
        let tiles = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'tile_'"))
        XCTAssertGreaterThan(tiles.count, 10)
        for tile in tiles.allElementsBoundByIndex {
            XCTAssertGreaterThanOrEqual(tile.frame.width, 44)
            XCTAssertGreaterThanOrEqual(tile.frame.height, 44)
            XCTAssertTrue(tile.isHittable, tile.identifier)
            XCTAssertTrue(app.frame.contains(tile.frame), "\(tile.identifier) must fit in portrait")
        }
        capture("13-six-by-six-portrait")
        rotate(toLandscape: true)
        for tile in tiles.allElementsBoundByIndex {
            XCTAssertGreaterThanOrEqual(tile.frame.width, 44)
            XCTAssertGreaterThanOrEqual(tile.frame.height, 44)
            XCTAssertTrue(tile.isHittable, tile.identifier)
            XCTAssertTrue(app.frame.contains(tile.frame), "\(tile.identifier) must fit onscreen")
        }
        XCTAssertTrue(app.buttons["hint"].isHittable)
        app.buttons["hint"].tap()
        XCTAssertTrue(app.buttons["undo"].isEnabled)
        capture("13-six-by-six-landscape")
    }

    func testLinkedTurnsUndoAndCrossingDescriptions() throws {
        openLevel(28)
        let first = app.buttons["tile_3_2"]
        let second = app.buttons["tile_1_2"]
        let firstBefore = first.value as? String
        let secondBefore = second.value as? String
        first.tap()
        XCTAssertNotEqual(first.value as? String, firstBefore)
        XCTAssertNotEqual(second.value as? String, secondBefore)
        XCTAssertTrue(app.buttons["next"].exists)
        app.buttons["undo"].tap()
        XCTAssertEqual(first.value as? String, firstBefore)
        XCTAssertEqual(second.value as? String, secondBefore)
        openLevel(19)
        let crossing = app.descendants(matching: .any).matching(identifier: "fixed_tile_2_2").firstMatch
        XCTAssertTrue(crossing.waitForExistence(timeout: 3))
        let value = crossing.value as? String ?? ""
        XCTAssertTrue(value.contains("North to south"))
        XCTAssertTrue(value.contains("east to west"))
        capture("14-crossing-accessibility")
    }

    func testAutomatedAccessibilityHome() throws {
        XCTAssertTrue(app.buttons["play"].waitForExistence(timeout: 3))
        continueAfterFailure = true
        capture("audit-home")
        try app.performAccessibilityAudit()
    }

    func testAutomatedAccessibilityHomeFooter() throws {
        let footer = app.staticTexts["homeFooter"]
        XCTAssertTrue(footer.waitForExistence(timeout: 3))
        let viewport = app.scrollViews.firstMatch
        XCTAssertTrue(viewport.waitForExistence(timeout: 3))
        for _ in 0..<5 {
            if footer.isHittable && viewport.frame.contains(footer.frame) { break }
            viewport.swipeUp()
        }
        XCTAssertTrue(footer.isHittable, "The footer must be visible for its regression audit")
        XCTAssertTrue(viewport.frame.contains(footer.frame), "The scroll view must expose all footer text")
        XCTAssertTrue(app.frame.contains(footer.frame), "Audit the entire footer, including wrapped text")
        continueAfterFailure = true
        capture("audit-home-footer")
        try app.performAccessibilityAudit()
    }

    func testAutomatedAccessibilitySettings() throws {
        app.buttons["settings"].tap()
        XCTAssertTrue(app.navigationBars["A quiet corner"].waitForExistence(timeout: 3))
        continueAfterFailure = true
        capture("audit-settings")
        try app.performAccessibilityAudit()
    }

    func testAutomatedAccessibilityPuzzle() throws {
        app.buttons["play"].tap()
        XCTAssertTrue(app.buttons["hint"].waitForExistence(timeout: 3))
        continueAfterFailure = true
        capture("audit-puzzle")
        try app.performAccessibilityAudit()
    }
}
