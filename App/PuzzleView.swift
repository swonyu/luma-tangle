import SwiftUI

struct PuzzleView: View {
    @EnvironmentObject private var game: GameModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.colorSchemeContrast) private var colorSchemeContrast
    @Binding var showCollection: Bool
    @Binding var showSettings: Bool
    @State private var restart = false

    var body: some View {
        GeometryReader { geometry in
            if geometry.size.width > geometry.size.height && !textSize.isAccessibilitySize {
                let minimumBoard = CGFloat(game.level.size * 44 + (game.level.size - 1) * 3 + 14)
                let boardSize = max(minimumBoard, min(geometry.size.height - 20, geometry.size.width * 0.48))
                HStack(spacing: 16) {
                    board.frame(width: boardSize)
                    VStack(spacing: 10) {
                        navigation
                        ScrollView {
                            VStack(spacing: 12) {
                                heading(compact: true)
                                statistics
                                details
                                settingsLink
                            }.frame(maxWidth: .infinity)
                        }.accessibilityIdentifier("puzzleDetails")
                        controls
                    }
                }.padding(.horizontal, 12).padding(.vertical, 10)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollView {
                    VStack(spacing: geometry.size.height < 700 ? 12 : 20) {
                        navigation
                        heading(compact: geometry.size.height < 700)
                        statistics
                        board
                        legend
                        details
                        settingsLink
                    }.padding(.horizontal, 24).padding(.top, 10).padding(.bottom, 16)
                        .frame(maxWidth: 490).frame(maxWidth: .infinity)
                }.accessibilityIdentifier("puzzleScroll")
                    .safeAreaInset(edge: .bottom, spacing: 0) {
                        controls.padding(.horizontal, 20).padding(.top, 10).padding(.bottom, 8)
                            .frame(maxWidth: 530).frame(maxWidth: .infinity)
                            .background(Palette.ink.opacity(0.97))
                    }
            }
        }
        .alert("Try this constellation again?", isPresented: $restart) {
            Button("Cancel", role: .cancel) { }.accessibilityIdentifier("restartCancel")
            Button("Restart puzzle", role: .destructive) { game.restart() }.accessibilityIdentifier("restartConfirm")
        } message: { Text("This puzzle returns to its first arrangement. Completed constellations stay saved.") }
    }

    private var navigation: some View {
        HStack {
            SmallControl(symbol: "arrow.left", label: "Return home") { game.playing = false }
                .accessibilityIdentifier("home")
            Spacer(minLength: 4)
            Text("LUMA TANGLE")
                .font(.system(.caption, design: .rounded, weight: .medium)).tracking(2)
                .foregroundStyle(Palette.muted).dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                .lineLimit(1).minimumScaleFactor(0.75).accessibilityHidden(true)
            Spacer(minLength: 4)
            SmallControl(symbol: "square.grid.2x2", label: "Open collection") { showCollection = true }
                .accessibilityIdentifier("gameCollection")
        }
    }

    private func heading(compact: Bool) -> some View {
        VStack(spacing: compact ? 6 : 9) {
            Text("\(String(format: "%02d", game.level.id))  /  \(Palette.chapters[max(0, min(3, game.level.chapter - 1))].uppercased())")
                .font(.system(.caption2, design: .rounded, weight: .semibold)).tracking(2)
                .foregroundStyle(Palette.lavender).fixedSize(horizontal: false, vertical: true)
            Text(game.level.name).font(.system(compact ? .title2 : .largeTitle, design: .serif))
                .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
            Text(game.level.subtitle).font(.system(.subheadline, design: .rounded))
                .foregroundStyle(Palette.muted).multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder private var statistics: some View {
        if textSize.isAccessibilitySize {
            VStack(alignment: .leading, spacing: 8) { starCount; moveCount }.frame(maxWidth: .infinity, alignment: .leading)
        } else {
            HStack { starCount; Spacer(); moveCount }
                .font(.system(.subheadline, design: .rounded, weight: .medium)).padding(.horizontal, 5)
        }
    }

    private var starCount: some View {
        Label("\(game.trace.collectedStars.count) / \(game.level.stars) stars", systemImage: "star.fill")
            .foregroundStyle(Palette.cream).accessibilityIdentifier("stars")
    }

    private var moveCount: some View {
        Text(game.turnCountText).foregroundStyle(Palette.muted).monospacedDigit()
            .accessibilityIdentifier("moves")
    }

    private var board: some View {
        BoardView(level: game.level, rotations: game.session.rotations, trace: game.trace,
                  highlighted: game.highlighted,
                  brighter: game.saved.brighterPaths || colorSchemeContrast == .increased) { cell in
            withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.22)) { game.turn(cell) }
        }.accessibilityIdentifier("puzzleBoard")
    }

    private var legend: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 20) { sourceLegend; destinationLegend }
            VStack(spacing: 8) { sourceLegend; destinationLegend }
        }.font(.system(.caption, design: .rounded)).accessibilityElement(children: .combine)
    }
    private var sourceLegend: some View { Label("Source", systemImage: "sun.max.fill").foregroundStyle(Palette.mint) }
    private var destinationLegend: some View { Label("Destination", systemImage: "circle.dotted").foregroundStyle(Palette.lavender) }

    @ViewBuilder private var details: some View {
        if game.trace.isSolved {
            VStack(spacing: 10) {
                Image(systemName: "sparkles").foregroundStyle(Palette.cream).accessibilityHidden(true)
                Text(game.saved.completed.count == game.levels.count ? "A universe, illuminated." : "A little light, found.")
                    .font(.system(.title2, design: .serif)).accessibilityIdentifier("success")
                Text("Every star is glowing. \(game.turnCountText)\(game.session.hints > 0 ? " · \(game.session.hints) gentle \(game.session.hints == 1 ? "hint" : "hints")" : " · All you")")
                    .font(.system(.footnote, design: .rounded)).foregroundStyle(Palette.muted)
            }.multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                .padding(16).frame(maxWidth: .infinity)
                .background(Palette.mint.opacity(0.055), in: RoundedRectangle(cornerRadius: 20))
                .overlay(RoundedRectangle(cornerRadius: 20).strokeBorder(Palette.mint.opacity(0.25)))
        } else if let message = game.message {
            Text(message).font(.footnote).foregroundStyle(Palette.cream)
                .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("hintMessage")
        } else {
            Text(game.trace.goalReached ? "The destination is glowing. A little light is still missing from the stars." :
                 game.level.id <= 3 ? "Tap a path tile to turn it.\nKeep every star lit and connect to the destination." : "No rush. Follow the light.")
                .font(.system(.footnote, design: .rounded)).foregroundStyle(Palette.muted)
                .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true).lineSpacing(4)
        }
    }

    private var settingsLink: some View {
        Button { showSettings = true } label: {
            Label("How to play & settings", systemImage: "questionmark.circle")
                .font(.footnote).padding(10).frame(minHeight: 44)
        }.foregroundStyle(Palette.muted).accessibilityIdentifier("gameSettings")
    }

    private var controls: some View {
        HStack(spacing: 8) {
            control("Undo", symbol: "arrow.uturn.backward", id: "undo", enabled: !game.session.history.isEmpty) { game.undo() }
            if game.trace.isSolved {
                control("Play again", symbol: "arrow.counterclockwise", id: "playAgain") { game.restart() }
                if game.level.id < game.levels.count {
                    control("Next", symbol: "arrow.right", id: "next", prominent: true) { game.next() }
                        .accessibilityLabel("Next constellation")
                } else {
                    control("Collection", symbol: "square.grid.2x2", id: "completedCollection", prominent: true) { showCollection = true }
                }
            } else {
                control("Restart", symbol: "arrow.counterclockwise", id: "restart") { restart = true }
                control("Hint", symbol: "sparkle", id: "hint") {
                    withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.22)) { game.hint() }
                }
            }
        }.accessibilityElement(children: .contain).accessibilityLabel("Puzzle actions")
    }

    private func control(_ title: String, symbol: String, id: String, enabled: Bool = true,
                         prominent: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 5) {
                Image(systemName: symbol).font(.title3).accessibilityHidden(true)
                Text(title).font(.system(.caption, design: .rounded, weight: .semibold))
                    .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
            }.frame(maxWidth: .infinity, minHeight: 50).padding(.horizontal, 4).padding(.vertical, 8)
                .foregroundStyle(prominent ? Palette.ink : Palette.mint)
                .background(prominent ? Palette.mint : Palette.panel, in: RoundedRectangle(cornerRadius: 16))
                .contentShape(Rectangle()).opacity(enabled ? 1 : 0.45)
        }.buttonStyle(.plain).disabled(!enabled).accessibilityIdentifier(id)
    }
}

struct BoardView: View {
    let level: Level
    let rotations: [Int]
    let trace: TraceResult
    let highlighted: Cell?
    let brighter: Bool
    let turn: (Cell) -> Void

    var body: some View {
        VStack(spacing: 3) {
            ForEach(0..<level.size, id: \.self) { row in
                HStack(spacing: 3) {
                    ForEach(0..<level.size, id: \.self) { col in
                        let cell = Cell(row: row, col: col)
                        let index = row * level.size + col
                        let tile = level.tiles[index]
                        let visual = TileView(tile: tile, rotation: rotations[index], segments: trace.segments.filter { $0.cell == cell }, lit: trace.litCells.contains(cell), collected: trace.collectedStars.contains(cell), highlighted: isHighlighted(cell, tile: tile), brighter: brighter)
                        if tile.isRotatable {
                            Button { turn(cell) } label: { visual }.buttonStyle(.plain)
                                .accessibilityLabel(tileLabel(tile, cell: cell))
                                .accessibilityValue(tileValue(tile, cell: cell, rotation: rotations[index]))
                                .accessibilityHint("Rotates clockwise\(tile.group != nil ? " with its linked tiles" : "")")
                                .accessibilityIdentifier("tile_\(row)_\(col)")
                        } else {
                            visual.accessibilityElement(children: .ignore)
                                .accessibilityLabel(tileLabel(tile, cell: cell))
                                .accessibilityValue(tileValue(tile, cell: cell, rotation: rotations[index]))
                                .accessibilityIdentifier("fixed_tile_\(row)_\(col)")
                                .accessibilityHidden(tile.kind == .wall)
                        }
                    }
                }
            }
        }.padding(7).background(Palette.lavender.opacity(0.025), in: RoundedRectangle(cornerRadius: 26))
            .overlay(RoundedRectangle(cornerRadius: 26).strokeBorder(Palette.lavender.opacity(0.16)))
            .accessibilityElement(children: .contain).accessibilityLabel("Light puzzle, \(level.size) rows and columns")
    }

    private func isHighlighted(_ cell: Cell, tile: Tile) -> Bool {
        if highlighted == cell { return true }
        guard let highlighted, let group = tile.group else { return false }
        return level.tile(at: highlighted)?.group == group
    }

    private func tileValue(_ tile: Tile, cell: Cell, rotation: Int) -> String {
        if tile.kind == .cross {
            let segments = trace.segments.filter { $0.cell == cell }
            let vertical = segments.contains { $0.from == .north || $0.from == .south }
            let horizontal = segments.contains { $0.from == .east || $0.from == .west }
            return "North to south \(vertical ? "lit" : "unlit"); east to west \(horizontal ? "lit" : "unlit"). The paths stay separate."
        }
        let star = tile.star ? (trace.collectedStars.contains(cell) ? ", star lit" : ", star unlit") : ""
        return "Ports \(portsText(tile: tile, rotation: rotation)), \(trace.litCells.contains(cell) ? "lit" : "unlit")\(star)"
    }

    private func tileLabel(_ tile: Tile, cell: Cell) -> String {
        let type = switch tile.kind {
        case .source: "Source"
        case .goal: "Destination"
        case .elbow: "Turning path"
        case .straight: "Straight path"
        case .splitter: "Fork"
        case .cross: "Crossing"
        case .wall: "Space"
        case .terminal: "End path"
        }
        return "Row \(cell.row + 1), column \(cell.col + 1), \(type)\(tile.star ? ", star" : "")\(tile.locked ? ", fixed" : "")\(tile.group.map { ", link \($0)" } ?? "")"
    }

    private func portsText(tile: Tile, rotation: Int) -> String {
        Tile(kind: tile.kind, rotation: rotation).ports.map { direction in
            switch direction { case .north: "north"; case .east: "east"; case .south: "south"; case .west: "west" }
        }.joined(separator: ", ")
    }
}

private struct TileView: View {
    let tile: Tile
    let rotation: Int
    let segments: [BeamSegment]
    let lit: Bool
    let collected: Bool
    let highlighted: Bool
    let brighter: Bool
    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 13)
                .fill(tile.kind == .wall ? Color.clear : lit ? Palette.mint.opacity(0.07) : Palette.panel.opacity(0.75))
                .overlay(RoundedRectangle(cornerRadius: 13).strokeBorder(highlighted ? Palette.cream : tile.kind == .wall ? .clear : Palette.lavender.opacity(lit ? 0.24 : 0.12), lineWidth: highlighted ? 2 : 1))
                .padding(2)
            if tile.kind == .wall {
                Circle().fill(Palette.lavender.opacity(0.12)).frame(width: 3, height: 3)
            } else {
                Canvas { context, size in
                    let center = CGPoint(x: size.width / 2, y: size.height / 2)
                    func edge(_ direction: Direction?) -> CGPoint {
                        guard let direction else { return center }
                        switch direction {
                        case .north: return .init(x: center.x, y: 0)
                        case .east: return .init(x: size.width, y: center.y)
                        case .south: return .init(x: center.x, y: size.height)
                        case .west: return .init(x: 0, y: center.y)
                        }
                    }
                    let ports = Tile(kind: tile.kind, rotation: rotation).ports
                    var path = Path()
                    for port in ports { path.move(to: center); path.addLine(to: edge(port)) }
                    context.stroke(path, with: .color(Palette.lavender.opacity(brighter ? 0.65 : 0.55)), style: StrokeStyle(lineWidth: brighter ? 5 : 4, lineCap: .round))
                    var beam = Path()
                    for segment in segments {
                        beam.move(to: edge(segment.from)); beam.addLine(to: center); beam.addLine(to: edge(segment.to))
                    }
                    context.drawLayer { glow in
                        glow.addFilter(.blur(radius: 5))
                        glow.stroke(beam, with: .color(Palette.mint.opacity(0.7)), style: StrokeStyle(lineWidth: 10, lineCap: .round, lineJoin: .round))
                    }
                    context.stroke(beam, with: .color(Palette.mint), style: StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round))
                    context.stroke(beam, with: .color(.white.opacity(0.85)), style: StrokeStyle(lineWidth: 1, lineCap: .round, lineJoin: .round))
                    if tile.kind == .cross {
                        context.stroke(Path(ellipseIn: CGRect(x: center.x - 7, y: center.y - 7, width: 14, height: 14)), with: .color(Palette.ink), lineWidth: 2)
                    }
                }
                if tile.kind == .source { Image(systemName: "sun.max.fill").font(.system(size: 22)).foregroundStyle(Palette.mint).background(Palette.ink, in: Circle()) }
                if tile.kind == .goal { Image(systemName: lit ? "circle.inset.filled" : "circle.dotted").font(.system(size: 25)).foregroundStyle(lit ? Palette.mint : Palette.lavender).background(Palette.ink, in: Circle()) }
                if tile.kind == .terminal { Circle().strokeBorder(Palette.lavender.opacity(0.65), lineWidth: 1).frame(width: 29, height: 29) }
                if tile.star { Image(systemName: collected ? "star.fill" : "star").font(.system(size: 18, weight: .medium)).foregroundStyle(Palette.cream).padding(3).background(Palette.panel, in: Circle()) }
                if let group = tile.group {
                    Text("\(group)").font(.system(size: 9, weight: .bold, design: .rounded)).foregroundStyle(Palette.lavender)
                        .frame(width: 14, height: 14).background(Palette.ink, in: Circle())
                        .overlay(Circle().strokeBorder(Palette.lavender, lineWidth: 1))
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing).padding(6)
                } else if tile.locked && tile.kind != .source && tile.kind != .goal {
                    Image(systemName: "lock.fill").font(.system(size: 7)).foregroundStyle(Palette.muted)
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing).padding(8)
                }
            }
        }.aspectRatio(1, contentMode: .fit).frame(minWidth: 44, minHeight: 44).contentShape(Rectangle())
    }
}
