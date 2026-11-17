import Foundation
import Combine
#if canImport(UIKit)
import UIKit
#endif
#if SWIFT_PACKAGE
import GameCore
#endif

struct PuzzleSession: Codable {
    var rotations: [Int]
    var moves = 0
    var hints = 0
    var history: [[Int]] = []
}

struct SavedGame: Codable {
    var version = 1
    var selectedLevel = 1
    var completed: Set<Int> = []
    var sessions: [String: PuzzleSession] = [:]
    var bestMoves: [String: Int] = [:]
    var haptics = true
    var brighterPaths = false
}

@MainActor
final class GameModel: ObservableObject {
    @Published var saved: SavedGame
    @Published var playing = false
    @Published var message: String?
    @Published var highlighted: Cell?
    @Published var recoveredSave = false
    @Published private(set) var recoveryWriteBlocked = false
    private let defaults: UserDefaults
    private let saveKey = "LumaTangle.save.v1"
    private let recoveryKey = "LumaTangle.unreadableSave"
    private let recoveryCopiesKey = "LumaTangle.unreadableSaveCopies"
    static let recoveryArchiveLimit = 8
    static let recoveryArchiveByteLimit = 8 * 1024 * 1024
    let levels = LevelCatalog.levels

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        saved = SavedGame()
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-ui-testing-reset") {
            defaults.removeObject(forKey: saveKey)
            defaults.removeObject(forKey: recoveryKey)
            defaults.removeObject(forKey: recoveryCopiesKey)
            if ProcessInfo.processInfo.arguments.contains("-ui-testing-recovery-full") {
                defaults.set(Data("QA retained original zero".utf8), forKey: recoveryKey)
                defaults.set((1..<Self.recoveryArchiveLimit).map { Data("QA retained original \($0)".utf8) },
                             forKey: recoveryCopiesKey)
                defaults.set(Data("QA pending original remains protected".utf8), forKey: saveKey)
            }
        }
        #endif
        if let data = defaults.data(forKey: saveKey) {
            if let decoded = try? JSONDecoder().decode(SavedGame.self, from: data), decoded.version == 1 {
                saved = decoded
            } else {
                recoveryWriteBlocked = !preserveUnreadableSave(data)
                recoveredSave = true
            }
        }
        sanitize()
        recoveredSave = recoveryWriteBlocked || defaults.data(forKey: recoveryKey) != nil
            || !(defaults.array(forKey: recoveryCopiesKey) as? [Data] ?? []).isEmpty
    }

    var level: Level { levels.first { $0.id == saved.selectedLevel } ?? levels[0] }
    var session: PuzzleSession { saved.sessions[String(level.id)] ?? PuzzleSession(rotations: level.tiles.map(\.rotation)) }
    var trace: TraceResult { BoardEngine.trace(level: level, rotations: session.rotations) }
    var progress: Double { Double(saved.completed.count) / Double(levels.count) }
    var continuationLevelID: Int? {
        JourneyNavigation.continueLevel(levels: levels, selectedLevel: saved.selectedLevel,
                                        completed: saved.completed, selectedIsSolved: trace.isSolved)
    }
    var turnCountText: String { "\(session.moves) \(session.moves == 1 ? "turn" : "turns")" }

    func sanitize() {
        let ids = Set(levels.map(\.id))
        saved.completed.formIntersection(ids)
        if !ids.contains(saved.selectedLevel) { saved.selectedLevel = 1 }
        saved.bestMoves = saved.bestMoves.filter { key, value in
            guard let id = Int(key) else { return false }
            return ids.contains(id) && String(id) == key && value > 0
        }
        saved.sessions = saved.sessions.filter { key, value in
            guard let id = Int(key), String(id) == key,
                  let level = levels.first(where: { $0.id == id }) else { return false }
            func valid(_ rotations: [Int]) -> Bool {
                guard rotations.count == level.tiles.count, rotations.allSatisfy({ (0...3).contains($0) }) else { return false }
                var groupDeltas: [Int: Int] = [:]
                for index in level.tiles.indices {
                    let tile = level.tiles[index]
                    if !tile.isRotatable && rotations[index] != tile.rotation { return false }
                    if let group = tile.group {
                        let delta = (rotations[index] - tile.rotation + 4) % 4
                        if let previous = groupDeltas[group], previous != delta { return false }
                        groupDeltas[group] = delta
                    }
                }
                return true
            }
            return valid(value.rotations) && value.moves >= 0 && value.hints >= 0
                && value.history.count <= 300 && value.history.allSatisfy(valid)
        }
    }

    func open(_ id: Int) {
        guard levels.contains(where: { $0.id == id }) else { return }
        saved.selectedLevel = id
        playing = true
        message = nil
        highlighted = nil
        persist()
    }

    func turn(_ cell: Cell, steps: Int = 1, hint: Bool = false) {
        guard !trace.isSolved, level.tile(at: cell)?.isRotatable == true else { return }
        var next = session
        let rotations = BoardEngine.rotated(level: level, rotations: next.rotations, at: cell, steps: steps)
        guard rotations != next.rotations else { return }
        next.history.append(next.rotations)
        if next.history.count > 300 { next.history.removeFirst() }
        next.rotations = rotations
        if next.moves < Int.max { next.moves += 1 }
        if hint && next.hints < Int.max { next.hints += 1 }
        saved.sessions[String(level.id)] = next
        highlighted = hint ? cell : nil
        let linked = level.tile(at: cell)?.group.map { " and link \($0)" } ?? ""
        message = hint ? "A little nudge: row \(cell.row + 1), column \(cell.col + 1)\(linked) is aligned." : nil
        finishIfNeeded()
        if hint && !trace.isSolved, let message {
            announce(message)
        }
        persist()
        feedback(success: trace.isSolved)
    }

    func hint() {
        guard let hint = BoardEngine.hint(level: level, rotations: session.rotations) else { return }
        turn(hint.cell, steps: hint.steps, hint: true)
    }

    func undo() {
        var next = session
        guard let previous = next.history.popLast() else { return }
        next.rotations = previous
        next.moves = max(0, next.moves - 1)
        saved.sessions[String(level.id)] = next
        highlighted = nil
        message = nil
        persist()
        feedback()
    }

    func restart() {
        saved.sessions[String(level.id)] = PuzzleSession(rotations: level.tiles.map(\.rotation))
        highlighted = nil
        message = nil
        persist()
    }

    func next() {
        open(level.id < levels.count ? level.id + 1 : 1)
    }

    func finishIfNeeded() {
        guard trace.isSolved else { return }
        saved.completed.insert(level.id)
        if session.hints == 0 {
            let key = String(level.id)
            saved.bestMoves[key] = min(saved.bestMoves[key] ?? Int.max, session.moves)
        }
        announce("Constellation complete. All stars lit.")
    }

    /// Preserve each distinct unreadable original before a fresh journey may replace it.
    /// A full or invalid archive holds ordinary writes until the explicit reset action.
    private func preserveUnreadableSave(_ data: Data) -> Bool {
        let first = defaults.data(forKey: recoveryKey)
        let storedCopies = defaults.object(forKey: recoveryCopiesKey)
        guard storedCopies == nil || storedCopies is [Data] else { return false }
        let copies = storedCopies as? [Data] ?? []
        if first == data || copies.contains(data) { return true }
        let count = (first == nil ? 0 : 1) + copies.count
        guard count < Self.recoveryArchiveLimit, data.count <= Self.recoveryArchiveByteLimit else { return false }
        var remaining = Self.recoveryArchiveByteLimit - data.count
        for original in (first.map { [$0] } ?? []) + copies {
            guard original.count <= remaining else { return false }
            remaining -= original.count
        }
        if first == nil {
            // A non-data value is unexpected metadata; do not erase it implicitly.
            guard defaults.object(forKey: recoveryKey) == nil else { return false }
            defaults.set(data, forKey: recoveryKey)
            return defaults.data(forKey: recoveryKey) == data
        }
        let updated = copies + [data]
        defaults.set(updated, forKey: recoveryCopiesKey)
        return (defaults.array(forKey: recoveryCopiesKey) as? [Data]) == updated
    }

    func persist() {
        guard !recoveryWriteBlocked else { return }
        if let data = try? JSONEncoder().encode(saved) { defaults.set(data, forKey: saveKey) }
    }

    func setHaptics(_ enabled: Bool) {
        saved.haptics = enabled
        persist()
    }

    func setBrighterPaths(_ enabled: Bool) {
        saved.brighterPaths = enabled
        persist()
    }

    func resetProgress() {
        saved = SavedGame()
        defaults.removeObject(forKey: recoveryKey)
        defaults.removeObject(forKey: recoveryCopiesKey)
        recoveryWriteBlocked = false
        recoveredSave = false
        playing = false
        message = nil
        highlighted = nil
        persist()
    }

    private func announce(_ message: String) {
        #if canImport(UIKit)
        UIAccessibility.post(notification: .announcement, argument: message)
        #endif
    }

    func feedback(success: Bool = false) {
        guard saved.haptics else { return }
        #if canImport(UIKit)
        if success { UINotificationFeedbackGenerator().notificationOccurred(.success) }
        else { UIImpactFeedbackGenerator(style: .soft).impactOccurred(intensity: 0.6) }
        #endif
    }
}
