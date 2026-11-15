import Foundation

/// A local policy model, not UMP, ATT, an advertising SDK, or a legal consent record.
/// This package is deliberately not linked into the iOS app.
public struct RewardedConfiguration: Equatable, Sendable {
    public enum Mode: Equatable, Sendable { case disabled, offlineMock }
    public let mode: Mode
    public init(mode: Mode = .disabled) { self.mode = mode }
    public static let production = Self()
    public static let offlineMock = Self(mode: .offlineMock)
}

public enum AudienceReview: Equatable, Sendable {
    case unverified, eligibleForMock, ineligible
}

public struct ConsentContext: Equatable, Hashable, Sendable {
    public let launchID: UUID
    public let refreshID: UUID
    public init(launchID: UUID, refreshID: UUID) {
        self.launchID = launchID
        self.refreshID = refreshID
    }
}

public struct MockConsentDecision: Equatable, Sendable {
    public let canRequestAds: Bool
    public let privacyOptionsRequired: Bool
    public init(canRequestAds: Bool, privacyOptionsRequired: Bool = false) {
        self.canRequestAds = canRequestAds
        self.privacyOptionsRequired = privacyOptionsRequired
    }
}

public struct RewardedContext: Equatable, Hashable, Codable, Sendable {
    public let launchID: UUID
    public let requestID: UUID
    public let consentGeneration: UUID
    public init(launchID: UUID, requestID: UUID, consentGeneration: UUID) {
        self.launchID = launchID
        self.requestID = requestID
        self.consentGeneration = consentGeneration
    }
}

/// One fixed, nonconsumable cosmetic. No currency, turns, hints, levels or reward amount.
/// Persist this whole value atomically if a future app integration stores the unlock.
public struct CosmeticReceipt: Equatable, Codable, Sendable {
    public enum Cosmetic: String, Codable, Sendable { case auroraSky }
    public let cosmetic: Cosmetic
    public let context: RewardedContext
    public init(context: RewardedContext) {
        cosmetic = .auroraSky
        self.context = context
    }
}

public enum MockFailure: Equatable, Sendable {
    case initialization, load, noFill, presentation, timedOut
}

public enum MockProviderEvent: Equatable, Sendable {
    case initialized, loaded, presented, earned, clicked, dismissed, finished
    case failed(MockFailure)
}

public enum RewardedEffect: Equatable, Sendable {
    case refreshMockConsent(ConsentContext)
    case showMockPrivacyOptions(ConsentContext)
    case initializeMock(RewardedContext)
    case loadMock(RewardedContext)
    case presentMock(RewardedContext)
    case dismissMock(RewardedContext)
    case cancelMock(RewardedContext)
}

public enum RewardedAction: Equatable, Sendable {
    case launch(id: UUID, refreshID: UUID)
    case refreshConsent(id: UUID)
    case consentUpdated(ConsentContext, MockConsentDecision)
    case consentFailed(ConsentContext)
    case openPrivacyOptions(refreshID: UUID)
    case withdrawConsent
    case audienceChanged(AudienceReview)
    case setForeground(Bool)
    case setSimulatedNetworkAvailable(Bool)
    case requestBonus(id: UUID)
    case presentBonus
    case cancel
    case provider(RewardedContext, MockProviderEvent)
}

public struct RewardedState: Equatable, Sendable {
    public enum Phase: Equatable, Sendable { case initializing, loading, ready, presenting, settling }
    public struct Attempt: Equatable, Sendable {
        public let context: RewardedContext
        public fileprivate(set) var phase: Phase
        public fileprivate(set) var didPresent = false
    }
    public enum Availability: Equatable, Sendable {
        case disabled, audienceUnverified, audienceIneligible, consentRefreshRequired
        case consentDeclined, background, offline, alreadyUnlocked, busy, available
    }
    public enum Outcome: Equatable, Sendable {
        case none, cancelled, finished, consentUnavailable
        case failed(MockFailure)
    }

    public let configuration: RewardedConfiguration
    public private(set) var audience: AudienceReview
    public private(set) var launchID: UUID?
    public private(set) var pendingConsent: ConsentContext?
    public private(set) var consent: MockConsentDecision?
    public private(set) var consentContext: ConsentContext?
    public private(set) var privacyOptionsRequired = false
    public private(set) var isForeground = true
    public private(set) var simulatedNetworkAvailable = true
    public private(set) var attempt: Attempt?
    public private(set) var receipt: CosmeticReceipt?
    public private(set) var lastOutcome: Outcome = .none
    private var usedRequestIDs: Set<UUID> = []
    private var usedRefreshIDs: Set<UUID> = []
    private var usedLaunchIDs: Set<UUID> = []

    public init(configuration: RewardedConfiguration = .production,
                audience: AudienceReview = .unverified,
                restoredReceipt: CosmeticReceipt? = nil) {
        self.configuration = configuration
        self.audience = audience
        receipt = restoredReceipt
    }

    public var hasAuroraSky: Bool { receipt != nil }
    public var availability: Availability {
        guard configuration.mode == .offlineMock else { return .disabled }
        if hasAuroraSky { return .alreadyUnlocked }
        switch audience {
        case .unverified: return .audienceUnverified
        case .ineligible: return .audienceIneligible
        case .eligibleForMock: break
        }
        guard launchID != nil, pendingConsent == nil, consentContext?.launchID == launchID,
              let consent else { return .consentRefreshRequired }
        guard consent.canRequestAds else { return .consentDeclined }
        guard isForeground else { return .background }
        guard simulatedNetworkAvailable else { return .offline }
        return attempt == nil ? .available : .busy
    }

    /// Recheck immediately before executing an effect, after committing the new state.
    public func allows(_ effect: RewardedEffect) -> Bool {
        switch effect {
        case .refreshMockConsent(let context):
            return configuration.mode == .offlineMock && pendingConsent == context
        case .showMockPrivacyOptions(let context):
            return configuration.mode == .offlineMock && pendingConsent == context && isForeground
        case .initializeMock(let context):
            return canOperate(context, phase: .initializing)
        case .loadMock(let context):
            return canOperate(context, phase: .loading)
        case .presentMock(let context):
            return canOperate(context, phase: .presenting) && attempt?.didPresent == false
        case .dismissMock(let context):
            return attempt?.context == context && attempt?.phase == .settling
        case .cancelMock:
            return true // Disposal must remain possible after withdrawal or disabling.
        }
    }

    /// The sole grant path is `.provider(context, .earned)` for an authorized presentation.
    /// Dismissal is nonterminal; `.finished` closes callback delivery without granting.
    @discardableResult
    public mutating func send(_ action: RewardedAction) -> [RewardedEffect] {
        switch action {
        case .launch(let id, let refreshID):
            guard usedLaunchIDs.insert(id).inserted else { return [] }
            let cleanup = retireAttempt()
            launchID = id
            pendingConsent = nil
            consent = nil
            consentContext = nil
            privacyOptionsRequired = false
            lastOutcome = .none
            usedRequestIDs = []
            usedRefreshIDs = [refreshID]
            guard configuration.mode == .offlineMock else { return cleanup }
            let context = ConsentContext(launchID: id, refreshID: refreshID)
            pendingConsent = context
            return cleanup + [.refreshMockConsent(context)]

        case .refreshConsent(let id):
            return beginConsentRefresh(id: id, privacyOptions: false)
        case .openPrivacyOptions(let id):
            guard privacyOptionsRequired, isForeground else { return [] }
            return beginConsentRefresh(id: id, privacyOptions: true)
        case .consentUpdated(let context, let decision):
            guard pendingConsent == context, context.launchID == launchID,
                  configuration.mode == .offlineMock else { return [] }
            pendingConsent = nil
            consentContext = context
            consent = decision
            privacyOptionsRequired = decision.privacyOptionsRequired
            return []
        case .consentFailed(let context):
            guard pendingConsent == context else { return [] }
            pendingConsent = nil
            consent = nil
            consentContext = nil
            lastOutcome = .consentUnavailable
            return []
        case .withdrawConsent:
            pendingConsent = nil
            consent = nil
            consentContext = nil
            return retireAttempt()
        case .audienceChanged(let review):
            guard review != audience else { return [] }
            audience = review
            pendingConsent = nil
            consent = nil
            consentContext = nil
            return retireAttempt()
        case .setForeground(let foreground):
            isForeground = foreground
            return foreground || attempt?.didPresent == true ? [] : retireAttempt()
        case .setSimulatedNetworkAvailable(let available):
            simulatedNetworkAvailable = available
            return available || attempt?.didPresent == true ? [] : retireAttempt()
        case .requestBonus(let id):
            guard availability == .available, !usedRequestIDs.contains(id),
                  let launchID, let consentContext else { return [] }
            usedRequestIDs.insert(id)
            let context = RewardedContext(launchID: launchID, requestID: id,
                                          consentGeneration: consentContext.refreshID)
            attempt = Attempt(context: context, phase: .initializing)
            lastOutcome = .none
            return [.initializeMock(context)]
        case .presentBonus:
            guard let current = attempt, canOperate(current.context, phase: .ready) else { return [] }
            attempt?.phase = .presenting
            return [.presentMock(current.context)]
        case .cancel:
            guard let current = attempt else { return [] }
            lastOutcome = .cancelled
            if current.didPresent {
                guard current.phase != .settling else { return [] }
                attempt?.phase = .settling
                return [.dismissMock(current.context)]
            }
            return retireAttempt()
        case .provider(let context, let event):
            return receive(event, context: context)
        }
    }

    private func canOperate(_ context: RewardedContext, phase: Phase) -> Bool {
        configuration.mode == .offlineMock && audience == .eligibleForMock
            && context.launchID == launchID && pendingConsent == nil
            && consentContext?.refreshID == context.consentGeneration
            && consent?.canRequestAds == true && isForeground && simulatedNetworkAvailable
            && attempt?.context == context && attempt?.phase == phase
    }

    private mutating func beginConsentRefresh(id: UUID, privacyOptions: Bool) -> [RewardedEffect] {
        guard configuration.mode == .offlineMock, let launchID, !usedRefreshIDs.contains(id) else { return [] }
        usedRefreshIDs.insert(id)
        let cleanup = retireAttempt()
        consent = nil
        consentContext = nil
        let context = ConsentContext(launchID: launchID, refreshID: id)
        pendingConsent = context
        return cleanup + [privacyOptions ? .showMockPrivacyOptions(context) : .refreshMockConsent(context)]
    }

    private mutating func retireAttempt() -> [RewardedEffect] {
        guard let current = attempt else { return [] }
        attempt = nil
        return [.cancelMock(current.context)]
    }

    private mutating func receive(_ event: MockProviderEvent, context: RewardedContext) -> [RewardedEffect] {
        guard let current = attempt, current.context == context,
              context.launchID == launchID, configuration.mode == .offlineMock else { return [] }
        switch event {
        case .initialized:
            guard canOperate(context, phase: .initializing) else { return [] }
            attempt?.phase = .loading
            return [.loadMock(context)]
        case .loaded:
            guard canOperate(context, phase: .loading) else { return [] }
            attempt?.phase = .ready
        case .presented:
            guard canOperate(context, phase: .presenting) else { return [] }
            attempt?.didPresent = true
        case .earned:
            guard current.didPresent, [.presenting, .settling].contains(current.phase),
                  audience == .eligibleForMock, consent?.canRequestAds == true,
                  consentContext?.refreshID == context.consentGeneration, receipt == nil else { return [] }
            // Entitlement and its receipt are one value, committed before any caller observes it.
            receipt = CosmeticReceipt(context: context)
        case .dismissed:
            guard current.didPresent, [.presenting, .settling].contains(current.phase) else { return [] }
            attempt?.phase = .settling
        case .finished:
            guard [.presenting, .settling].contains(current.phase) else { return [] }
            lastOutcome = .finished
            return retireAttempt()
        case .failed(let failure):
            // A delayed failure from an earlier phase must not cancel a later phase.
            switch failure {
            case .initialization: guard current.phase == .initializing else { return [] }
            case .load, .noFill: guard current.phase == .loading else { return [] }
            case .presentation:
                guard [.presenting, .settling].contains(current.phase) else { return [] }
            case .timedOut: break
            }
            lastOutcome = .failed(failure)
            return retireAttempt()
        case .clicked:
            break // Clicks, impressions, dismissal and finishing never earn rewards.
        }
        return []
    }
}
