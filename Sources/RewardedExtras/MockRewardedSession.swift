import Foundation

/// Deterministic local simulator. It has no URLs, ad identifiers, timers or network client.
/// A future SDK adapter must be separately reviewed; this type cannot make real ad requests.
@MainActor
public final class MockRewardedProvider {
    public let context: RewardedContext
    public private(set) var operations: [RewardedEffect] = []
    private let receive: @MainActor (RewardedContext, MockProviderEvent) -> Void

    public init(context: RewardedContext,
                receive: @escaping @MainActor (RewardedContext, MockProviderEvent) -> Void) {
        self.context = context
        self.receive = receive
    }

    public func perform(_ effect: RewardedEffect) {
        operations.append(effect)
        switch effect {
        case .initializeMock(let id) where id == context: emit(.initialized)
        case .loadMock(let id) where id == context: emit(.loaded)
        case .presentMock(let id) where id == context: emit(.presented)
        case .dismissMock(let id) where id == context:
            emit(.dismissed)
            emit(.finished)
        default: break
        }
    }

    /// QA injects failures, duplicate/stale callbacks, and earned/terminal ordering explicitly.
    public func emit(_ event: MockProviderEvent) { receive(context, event) }
}

/// Serializes callbacks and commits state before running potentially synchronous effects.
/// Consent answers and connectivity are simulated inputs, never UMP/ATT substitutes.
@MainActor
public final class MockRewardedSession {
    public private(set) var state: RewardedState
    public private(set) var provider: MockRewardedProvider?
    public private(set) var providerCreationCount = 0
    public private(set) var executedEffects: [RewardedEffect] = []

    public init(configuration: RewardedConfiguration = .production,
                audience: AudienceReview = .unverified,
                restoredReceipt: CosmeticReceipt? = nil) {
        state = RewardedState(configuration: configuration, audience: audience,
                              restoredReceipt: restoredReceipt)
    }

    public func send(_ action: RewardedAction) {
        let effects = state.send(action)
        for effect in effects { execute(effect) }
    }

    private func execute(_ effect: RewardedEffect) {
        guard state.allows(effect) else { return }
        executedEffects.append(effect)
        switch effect {
        case .initializeMock(let context):
            let created = MockRewardedProvider(context: context) { [weak self] context, event in
                self?.send(.provider(context, event))
            }
            provider = created
            providerCreationCount += 1
            created.perform(effect)
        case .loadMock(let context), .presentMock(let context), .dismissMock(let context):
            guard provider?.context == context else { return }
            provider?.perform(effect)
        case .cancelMock(let context):
            guard provider?.context == context else { return }
            let retired = provider
            provider = nil
            retired?.perform(effect)
        case .refreshMockConsent, .showMockPrivacyOptions:
            break // A test supplies a decision; there is no consent service or form.
        }
    }
}
