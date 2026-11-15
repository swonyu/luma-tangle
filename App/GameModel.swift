import SwiftUI
import UIKit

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
    private let defaults: UserDefaults
    private let saveKey = "LumaTangle.save.v1"
    let levels = LevelCatalog.levels

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        #if DEBUG
        if ProcessInfo.processInfo.arguments.contains("-ui-testing-reset") {
            defaults.removeObject(forKey: saveKey)
        }
        #endif
        if let data = defaults.data(forKey: saveKey) {
            if let decoded = try? JSONDecoder().decode(SavedGame.self, from: data), decoded.version == 1 {
                saved = decoded
            } else {
                defaults.set(data, forKey: "LumaTangle.unreadableSave")
                saved = SavedGame()
                recoveredSave = true
            }
        } else { saved = SavedGame() }
        sanitize()
        recoveredSave = defaults.data(forKey: "LumaTangle.unreadableSave") != nil
    }

    var level: Level { levels.first { $0.id == saved.selectedLevel } ?? levels[0] }
    var session: PuzzleSession { saved.sessions[String(level.id)] ?? PuzzleSession(rotations: level.tiles.map(\.rotation)) }
    var trace: TraceResult { BoardEngine.trace(level: level, rotations: session.rotations) }
    var progress: Double { Double(saved.completed.count) / Double(levels.count) }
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
        next.history.append(next.rotations)
        if next.history.count > 300 { next.history.removeFirst() }
        next.rotations = BoardEngine.rotated(level: level, rotations: next.rotations, at: cell, steps: steps)
        if next.moves < Int.max { next.moves += 1 }
        if hint && next.hints < Int.max { next.hints += 1 }
        saved.sessions[String(level.id)] = next
        highlighted = hint ? cell : nil
        let linked = level.tile(at: cell)?.group.map { " and link \($0)" } ?? ""
        message = hint ? "A little nudge: row \(cell.row + 1), column \(cell.col + 1)\(linked) is aligned." : nil
        finishIfNeeded()
        if hint && !trace.isSolved, let message {
            UIAccessibility.post(notification: .announcement, argument: message)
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
        UIAccessibility.post(notification: .announcement, argument: "Constellation complete. All stars lit.")
    }

    func persist() {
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
        defaults.removeObject(forKey: "LumaTangle.unreadableSave")
        recoveredSave = false
        playing = false
        message = nil
        highlighted = nil
        persist()
    }

    func feedback(success: Bool = false) {
        guard saved.haptics else { return }
        if success { UINotificationFeedbackGenerator().notificationOccurred(.success) }
        else { UIImpactFeedbackGenerator(style: .soft).impactOccurred(intensity: 0.6) }
    }
}
