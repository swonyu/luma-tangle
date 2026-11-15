import Foundation
import XCTest
import GameCore
@testable import RewardedExtras

final class RewardedExtrasTests: XCTestCase {
    private func id(_ number: Int) -> UUID {
        UUID(uuidString: String(format: "00000000-0000-0000-0000-%012d", number))!
    }

    private func approved() -> RewardedState {
        var state = RewardedState(configuration: .offlineMock, audience: .eligibleForMock)
        state.send(.launch(id: id(1), refreshID: id(2)))
        state.send(.consentUpdated(ConsentContext(launchID: id(1), refreshID: id(2)),
                                   MockConsentDecision(canRequestAds: true)))
        return state
    }

    private func ready(_ state: inout RewardedState, request: Int = 3) throws -> RewardedContext {
        let effects = state.send(.requestBonus(id: id(request)))
        let context = try XCTUnwrap(state.attempt?.context)
        XCTAssertEqual(effects, [.initializeMock(context)])
        XCTAssertEqual(state.send(.provider(context, .initialized)), [.loadMock(context)])
        state.send(.provider(context, .loaded))
        XCTAssertEqual(state.attempt?.phase, .ready)
        return context
    }

    private func presenting(_ state: inout RewardedState, request: Int = 3) throws -> RewardedContext {
        let context = try ready(&state, request: request)
        XCTAssertEqual(state.send(.presentBonus), [.presentMock(context)])
        state.send(.provider(context, .presented))
        XCTAssertTrue(state.attempt?.didPresent == true)
        return context
    }

    func testProductionDefaultNeverEmitsProviderOrConsentWork() {
        var state = RewardedState()
        let consent = ConsentContext(launchID: id(1), refreshID: id(2))
        let request = RewardedContext(launchID: id(1), requestID: id(3), consentGeneration: id(2))
        let actions: [RewardedAction] = [
            .launch(id: id(1), refreshID: id(2)), .audienceChanged(.eligibleForMock),
            .consentUpdated(consent, MockConsentDecision(canRequestAds: true, privacyOptionsRequired: true)),
            .refreshConsent(id: id(4)), .openPrivacyOptions(refreshID: id(5)),
            .requestBonus(id: id(3)), .presentBonus, .provider(request, .presented),
            .provider(request, .earned), .provider(request, .clicked), .provider(request, .finished)
        ]
        for action in actions { XCTAssertTrue(state.send(action).isEmpty) }
        XCTAssertEqual(state.availability, .disabled)
        XCTAssertNil(state.receipt)
    }

    func testUnverifiedAndIneligibleAudiencesCannotInitialize() {
        for audience in [AudienceReview.unverified, .ineligible] {
            var state = RewardedState(configuration: .offlineMock, audience: audience)
            state.send(.launch(id: id(1), refreshID: id(2)))
            state.send(.consentUpdated(ConsentContext(launchID: id(1), refreshID: id(2)),
                                       MockConsentDecision(canRequestAds: true)))
            XCTAssertTrue(state.send(.requestBonus(id: id(3))).isEmpty)
            XCTAssertNil(state.attempt)
        }
    }

    func testEachLaunchRequiresFreshConsentAndRejectsPriorLaunch() {
        var state = approved()
        let expected = ConsentContext(launchID: id(10), refreshID: id(11))
        XCTAssertEqual(state.send(.launch(id: id(10), refreshID: id(11))), [.refreshMockConsent(expected)])
        XCTAssertEqual(state.availability, .consentRefreshRequired)
        state.send(.consentUpdated(ConsentContext(launchID: id(1), refreshID: id(2)),
                                   MockConsentDecision(canRequestAds: true)))
        XCTAssertTrue(state.send(.requestBonus(id: id(12))).isEmpty)
        state.send(.consentUpdated(expected, MockConsentDecision(canRequestAds: true)))
        XCTAssertEqual(state.availability, .available)
    }

    func testConsentFailureRequiresExplicitFreshRetry() {
        var state = approved()
        state.send(.refreshConsent(id: id(10)))
        let refresh = ConsentContext(launchID: id(1), refreshID: id(10))
        state.send(.consentFailed(refresh))
        XCTAssertEqual(state.lastOutcome, .consentUnavailable)
        XCTAssertTrue(state.send(.requestBonus(id: id(3))).isEmpty)
        XCTAssertTrue(state.send(.refreshConsent(id: id(10))).isEmpty)
        state.send(.refreshConsent(id: id(11)))
        state.send(.consentUpdated(ConsentContext(launchID: id(1), refreshID: id(11)),
                                   MockConsentDecision(canRequestAds: true)))
        XCTAssertEqual(state.availability, .available)
    }

    func testRequiredPrivacyControlsRemainAvailableWhenConsentDeclined() {
        var state = approved()
        state.send(.refreshConsent(id: id(10)))
        state.send(.consentUpdated(ConsentContext(launchID: id(1), refreshID: id(10)),
                                   MockConsentDecision(canRequestAds: false, privacyOptionsRequired: true)))
        XCTAssertEqual(state.availability, .consentDeclined)
        XCTAssertTrue(state.privacyOptionsRequired)
        XCTAssertTrue(state.send(.requestBonus(id: id(3))).isEmpty)
        XCTAssertEqual(state.send(.openPrivacyOptions(refreshID: id(11))),
                       [.showMockPrivacyOptions(ConsentContext(launchID: id(1), refreshID: id(11)))])
        XCTAssertEqual(state.availability, .consentRefreshRequired)
    }

    func testOpeningPrivacyControlsRetiresPreloadedAd() throws {
        var state = approved()
        state.send(.refreshConsent(id: id(10)))
        state.send(.consentUpdated(ConsentContext(launchID: id(1), refreshID: id(10)),
                                   MockConsentDecision(canRequestAds: true, privacyOptionsRequired: true)))
        let context = try ready(&state)
        let effects = state.send(.openPrivacyOptions(refreshID: id(11)))
        XCTAssertEqual(effects.first, .cancelMock(context))
        XCTAssertNil(state.attempt)
        XCTAssertFalse(state.allows(.presentMock(context)))
    }

    func testDuplicateTapsAndLoadCallbacksDoNotDuplicateOperations() throws {
        var state = approved()
        let context = try ready(&state)
        XCTAssertTrue(state.send(.requestBonus(id: id(4))).isEmpty)
        XCTAssertTrue(state.send(.provider(context, .initialized)).isEmpty)
        XCTAssertTrue(state.send(.provider(context, .loaded)).isEmpty)
        XCTAssertEqual(state.send(.presentBonus), [.presentMock(context)])
        XCTAssertTrue(state.send(.presentBonus).isEmpty)
    }

    func testOnlyEarnedCallbackGrantsOnce() throws {
        var state = approved()
        let context = try presenting(&state)
        state.send(.provider(context, .clicked))
        XCTAssertNil(state.receipt)
        state.send(.provider(context, .earned))
        let first = try XCTUnwrap(state.receipt)
        XCTAssertEqual(first.cosmetic, .auroraSky)
        for _ in 0..<10 { state.send(.provider(context, .earned)) }
        state.send(.provider(context, .dismissed))
        state.send(.provider(context, .finished))
        XCTAssertEqual(state.receipt, first)
        XCTAssertEqual(state.availability, .alreadyUnlocked)
        XCTAssertTrue(state.send(.requestBonus(id: id(4))).isEmpty)
    }

    func testLoadOrPresentationRequestAloneCannotEarn() throws {
        var state = approved()
        let context = try ready(&state)
        state.send(.provider(context, .earned))
        XCTAssertNil(state.receipt)
        state.send(.presentBonus)
        state.send(.provider(context, .earned))
        XCTAssertNil(state.receipt, "Provider must confirm the authorized presentation actually began")
    }

    func testDismissalAllowsAnEarnedCallbackBeforeTerminalSettlement() throws {
        var state = approved()
        let context = try presenting(&state)
        state.send(.provider(context, .dismissed))
        XCTAssertNil(state.receipt)
        XCTAssertEqual(state.attempt?.phase, .settling)
        state.send(.provider(context, .earned))
        state.send(.provider(context, .finished))
        XCTAssertEqual(state.receipt?.context, context)
        XCTAssertNil(state.attempt)
    }

    func testSkippedFinishedAttemptNeverRewardsLateCallback() throws {
        var state = approved()
        let context = try presenting(&state)
        state.send(.provider(context, .dismissed))
        state.send(.provider(context, .finished))
        state.send(.provider(context, .earned))
        XCTAssertNil(state.receipt)
        XCTAssertEqual(state.availability, .available)
    }

    func testCancellationBeforePresentationInvalidatesEveryCallback() throws {
        var state = approved()
        let context = try ready(&state)
        XCTAssertEqual(state.send(.cancel), [.cancelMock(context)])
        for event in [MockProviderEvent.loaded, .presented, .earned, .failed(.load), .finished] {
            state.send(.provider(context, event))
        }
        XCTAssertNil(state.receipt)
        XCTAssertNil(state.attempt)
    }

    func testCancellationDuringPresentationRequestsDismissalWithoutGrant() throws {
        var state = approved()
        let context = try presenting(&state)
        XCTAssertEqual(state.send(.cancel), [.dismissMock(context)])
        XCTAssertTrue(state.send(.cancel).isEmpty)
        XCTAssertNil(state.receipt)
        state.send(.provider(context, .dismissed))
        state.send(.provider(context, .finished))
        XCTAssertNil(state.receipt)
        XCTAssertNil(state.attempt)
    }

    func testInitializationLoadNoFillPresentationAndTimeoutFailuresPermitExplicitRetry() throws {
        for failure in [MockFailure.initialization, .load, .noFill, .presentation, .timedOut] {
            var state = approved()
            state.send(.requestBonus(id: id(3)))
            let old = try XCTUnwrap(state.attempt?.context)
            if failure != .initialization { state.send(.provider(old, .initialized)) }
            if failure == .presentation || failure == .timedOut {
                state.send(.provider(old, .loaded))
                state.send(.presentBonus)
            }
            state.send(.provider(old, .failed(failure)))
            XCTAssertEqual(state.lastOutcome, .failed(failure))
            XCTAssertNil(state.receipt)
            XCTAssertNil(state.attempt)
            XCTAssertTrue(state.send(.requestBonus(id: id(3))).isEmpty, "Retired IDs cannot be reused")
            let retry = try ready(&state, request: 4)
            XCTAssertNotEqual(retry, old)
            for event in [MockProviderEvent.loaded, .earned, .failed(.load), .dismissed, .finished] {
                state.send(.provider(old, event))
                XCTAssertEqual(state.attempt?.context, retry)
                XCTAssertEqual(state.attempt?.phase, .ready)
            }
        }
    }

    func testFailureAfterEarnedKeepsCosmetic() throws {
        var state = approved()
        let context = try presenting(&state)
        state.send(.provider(context, .earned))
        let receipt = state.receipt
        state.send(.provider(context, .failed(.presentation)))
        XCTAssertEqual(state.receipt, receipt)
        XCTAssertNil(state.attempt)
    }

    func testBackgroundBeforePresentationCancelsAndDoesNotAutoRetry() throws {
        var state = approved()
        let context = try ready(&state)
        XCTAssertEqual(state.send(.setForeground(false)), [.cancelMock(context)])
        state.send(.provider(context, .presented))
        state.send(.provider(context, .earned))
        XCTAssertTrue(state.send(.setForeground(true)).isEmpty)
        XCTAssertTrue(state.send(.presentBonus).isEmpty)
        XCTAssertNil(state.receipt)
    }

    func testBackgroundAndOfflineAfterPresentationPreserveSettlement() throws {
        var state = approved()
        let context = try presenting(&state)
        XCTAssertTrue(state.send(.setForeground(false)).isEmpty)
        XCTAssertTrue(state.send(.setSimulatedNetworkAvailable(false)).isEmpty)
        XCTAssertFalse(state.allows(.presentMock(context)))
        state.send(.provider(context, .dismissed))
        state.send(.provider(context, .earned))
        state.send(.provider(context, .finished))
        XCTAssertEqual(state.receipt?.context, context)
        XCTAssertTrue(state.send(.setForeground(true)).isEmpty, "No automatic cosmetic presentation")
    }

    func testOfflineBeforePresentationCancelsAndRequiresNewOptIn() throws {
        var state = approved()
        let context = try ready(&state)
        XCTAssertEqual(state.send(.setSimulatedNetworkAvailable(false)), [.cancelMock(context)])
        XCTAssertEqual(state.availability, .offline)
        state.send(.provider(context, .loaded))
        XCTAssertTrue(state.send(.requestBonus(id: id(4))).isEmpty)
        XCTAssertTrue(state.send(.setSimulatedNetworkAvailable(true)).isEmpty)
        XCTAssertNil(state.attempt)
        _ = try ready(&state, request: 4)
    }

    func testWithdrawalRejectsPendingRefreshAndLateEarnedCallbacks() throws {
        var state = approved()
        let context = try presenting(&state)
        XCTAssertEqual(state.send(.withdrawConsent), [.cancelMock(context)])
        state.send(.provider(context, .earned))
        state.send(.consentUpdated(ConsentContext(launchID: id(1), refreshID: id(2)),
                                   MockConsentDecision(canRequestAds: true)))
        XCTAssertNil(state.receipt)
        XCTAssertEqual(state.availability, .consentRefreshRequired)
        state.send(.refreshConsent(id: id(10)))
        let pending = try XCTUnwrap(state.pendingConsent)
        state.send(.withdrawConsent)
        state.send(.consentUpdated(pending, MockConsentDecision(canRequestAds: true)))
        XCTAssertNil(state.consent)
    }

    func testWithdrawalKeepsAlreadyEarnedReward() throws {
        var state = approved()
        let context = try presenting(&state)
        state.send(.provider(context, .earned))
        let earned = state.receipt
        state.send(.withdrawConsent)
        state.send(.audienceChanged(.ineligible))
        XCTAssertEqual(state.receipt, earned)
    }

    func testReconsentCannotResurrectOldAttempt() throws {
        var state = approved()
        let old = try presenting(&state)
        state.send(.withdrawConsent)
        state.send(.refreshConsent(id: id(10)))
        state.send(.consentUpdated(ConsentContext(launchID: id(1), refreshID: id(10)),
                                   MockConsentDecision(canRequestAds: true)))
        let retry = try ready(&state, request: 4)
        state.send(.provider(old, .earned))
        state.send(.provider(old, .failed(.load)))
        XCTAssertNil(state.receipt)
        XCTAssertEqual(state.attempt?.context, retry)
    }

    func testAudienceChangeInvalidatesPendingConsentAndProviderEffects() throws {
        var state = approved()
        let context = try ready(&state)
        state.send(.audienceChanged(.ineligible))
        XCTAssertFalse(state.allows(.presentMock(context)))
        state.send(.audienceChanged(.eligibleForMock))
        XCTAssertEqual(state.availability, .consentRefreshRequired)
        XCTAssertTrue(state.send(.requestBonus(id: id(4))).isEmpty)
    }

    func testStaleEffectsAreRejectedBeforeExecution() throws {
        var state = approved()
        let initialization = try XCTUnwrap(state.send(.requestBonus(id: id(3))).first)
        state.send(.withdrawConsent)
        XCTAssertFalse(state.allows(initialization))
        state = approved()
        _ = try ready(&state)
        let presentation = try XCTUnwrap(state.send(.presentBonus).first)
        state.send(.setForeground(false))
        XCTAssertFalse(state.allows(presentation))
    }

    func testNewLaunchCancelsPriorAttemptButPreservesReceipt() throws {
        var state = approved()
        let context = try presenting(&state)
        state.send(.provider(context, .earned))
        let receipt = state.receipt
        let effects = state.send(.launch(id: id(10), refreshID: id(11)))
        XCTAssertEqual(effects.first, .cancelMock(context))
        state.send(.provider(context, .earned))
        XCTAssertEqual(state.receipt, receipt)
        XCTAssertNil(state.attempt)
        XCTAssertNil(state.consent)
    }

    func testReceiptRoundTripRestoresOneCosmeticWithoutResumingAttempt() throws {
        var state = approved()
        let context = try presenting(&state)
        state.send(.provider(context, .earned))
        let encoded = try JSONEncoder().encode(XCTUnwrap(state.receipt))
        let restored = try JSONDecoder().decode(CosmeticReceipt.self, from: encoded)
        var relaunched = RewardedState(configuration: .offlineMock,
                                      audience: .eligibleForMock, restoredReceipt: restored)
        relaunched.send(.launch(id: id(10), refreshID: id(11)))
        relaunched.send(.provider(context, .earned))
        XCTAssertEqual(relaunched.receipt, state.receipt)
        XCTAssertNil(relaunched.attempt)
        XCTAssertEqual(relaunched.availability, .alreadyUnlocked)
    }

    func testReusedLaunchCannotRecreateAnOldProviderContext() throws {
        var state = approved()
        let old = try presenting(&state)
        state.send(.launch(id: id(10), refreshID: id(11)))
        state.send(.consentUpdated(ConsentContext(launchID: id(10), refreshID: id(11)),
                                   MockConsentDecision(canRequestAds: true)))
        let current = try presenting(&state, request: 4)
        let before = state
        XCTAssertTrue(state.send(.launch(id: id(1), refreshID: id(2))).isEmpty)
        XCTAssertEqual(state, before, "Reusing a launch must not reset the current session")
        state.send(.consentUpdated(ConsentContext(launchID: id(1), refreshID: id(2)),
                                   MockConsentDecision(canRequestAds: true)))
        state.send(.provider(old, .earned))
        state.send(.provider(old, .failed(.presentation)))
        state.send(.provider(old, .finished))
        XCTAssertEqual(state, before)
        XCTAssertNil(state.receipt)
        XCTAssertEqual(state.attempt?.context, current)
        state.send(.provider(current, .earned))
        XCTAssertEqual(state.receipt?.context, current)
    }

    func testDelayedFailureFromEarlierPhaseCannotCancelPresentation() throws {
        var state = approved()
        state.send(.requestBonus(id: id(3)))
        let context = try XCTUnwrap(state.attempt?.context)
        state.send(.provider(context, .initialized))
        state.send(.provider(context, .failed(.initialization)))
        XCTAssertEqual(state.attempt?.phase, .loading)
        state.send(.provider(context, .loaded))
        state.send(.provider(context, .failed(.load)))
        XCTAssertEqual(state.attempt?.phase, .ready)
        state.send(.presentBonus)
        state.send(.provider(context, .presented))
        let before = state
        for failure in [MockFailure.initialization, .load, .noFill] {
            XCTAssertTrue(state.send(.provider(context, .failed(failure))).isEmpty)
            XCTAssertEqual(state, before)
        }
        state.send(.provider(context, .earned))
        XCTAssertEqual(state.receipt?.context, context)
    }

    func testPrivacyControlsDoNotPresentInBackground() {
        var state = approved()
        state.send(.refreshConsent(id: id(10)))
        state.send(.consentUpdated(ConsentContext(launchID: id(1), refreshID: id(10)),
                                   MockConsentDecision(canRequestAds: false, privacyOptionsRequired: true)))
        state.send(.setForeground(false))
        XCTAssertTrue(state.send(.openPrivacyOptions(refreshID: id(11))).isEmpty)
        XCTAssertTrue(state.privacyOptionsRequired)
        state.send(.setForeground(true))
        let effect = state.send(.openPrivacyOptions(refreshID: id(11)))
        XCTAssertEqual(effect.count, 1)
        state.send(.setForeground(false))
        XCTAssertFalse(state.allows(effect[0]))
    }

    func testAllThirtySixPuzzlesRemainSolvableWithOfflineOrDeclinedBonus() {
        for unavailable in ["offline", "declined", "disabled"] {
            var state = unavailable == "disabled" ? RewardedState() : approved()
            if unavailable == "offline" { state.send(.setSimulatedNetworkAvailable(false)) }
            if unavailable == "declined" {
                state.send(.refreshConsent(id: id(10)))
                state.send(.consentUpdated(ConsentContext(launchID: id(1), refreshID: id(10)),
                                           MockConsentDecision(canRequestAds: false)))
            }
            XCTAssertTrue(state.send(.requestBonus(id: id(3))).isEmpty)
            for level in LevelCatalog.levels {
                var rotations = level.initialRotations
                for _ in 0..<(level.tiles.count * 4) {
                    if BoardEngine.trace(level: level, rotations: rotations).isSolved { break }
                    guard let hint = BoardEngine.hint(level: level, rotations: rotations) else {
                        XCTFail("Missing free hint on level \(level.id)"); break
                    }
                    rotations = BoardEngine.rotated(level: level, rotations: rotations,
                                                    at: hint.cell, steps: hint.steps)
                }
                XCTAssertTrue(BoardEngine.trace(level: level, rotations: rotations).isSolved,
                              "Level \(level.id), bonus \(unavailable)")
                XCTAssertEqual(level.initialRotations.count, level.tiles.count)
            }
            XCTAssertNil(state.receipt)
        }
    }

    func testSynchronousMockCallbacksCommitStateBeforeReentry() async throws {
        try await MainActor.run {
            let session = MockRewardedSession(configuration: .offlineMock, audience: .eligibleForMock)
            let launch = UUID(), refresh = UUID()
            session.send(.launch(id: launch, refreshID: refresh))
            session.send(.consentUpdated(ConsentContext(launchID: launch, refreshID: refresh),
                                         MockConsentDecision(canRequestAds: true)))
            session.send(.requestBonus(id: UUID()))
            XCTAssertEqual(session.state.attempt?.phase, .ready)
            XCTAssertEqual(session.providerCreationCount, 1)
            let provider = try XCTUnwrap(session.provider)
            session.send(.presentBonus)
            XCTAssertTrue(session.state.attempt?.didPresent == true)
            provider.emit(.earned)
            let receipt = session.state.receipt
            provider.emit(.earned)
            provider.emit(.dismissed)
            provider.emit(.finished)
            XCTAssertEqual(session.state.receipt, receipt)
            XCTAssertNotNil(receipt)
            XCTAssertNil(session.provider)
            provider.emit(.failed(.load))
            XCTAssertEqual(session.state.receipt, receipt)
            XCTAssertEqual(provider.operations.count, 4, "Initialize, load, present, dispose only")
        }
    }

    func testLazyProviderFactoryStaysUnusedForDisabledAndUnverifiedSessions() async {
        await MainActor.run {
            for configuration in [RewardedConfiguration.production, .offlineMock] {
                let session = MockRewardedSession(configuration: configuration)
                let launch = UUID(), refresh = UUID()
                session.send(.launch(id: launch, refreshID: refresh))
                session.send(.consentUpdated(ConsentContext(launchID: launch, refreshID: refresh),
                                             MockConsentDecision(canRequestAds: true)))
                session.send(.requestBonus(id: UUID()))
                session.send(.presentBonus)
                XCTAssertEqual(session.providerCreationCount, 0)
                XCTAssertNil(session.provider)
            }
        }
    }
}
