import SwiftUI

struct RootView: View {
    @EnvironmentObject private var game: GameModel
    @Environment(\.scenePhase) private var scenePhase
    @State private var collection = false
    @State private var settings = false
    @ScaledMetric(relativeTo: .largeTitle) private var brandSize = 43.0
    var body: some View {
        ZStack {
            NightSky()
            if game.playing { PuzzleView(showCollection: $collection, showSettings: $settings) }
            else { home }
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            if game.recoveryWriteBlocked {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Saving is paused to keep unreadable progress safe.")
                        .font(.footnote).fixedSize(horizontal: false, vertical: true)
                    Button("Review saved progress") { settings = true }
                        .frame(minHeight: 44).accessibilityIdentifier("reviewRecovery")
                }.padding(.horizontal, 20).padding(.vertical, 8)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .foregroundStyle(Palette.cream).background(Palette.ink)
                    .accessibilityIdentifier("recoveryWarning")
            }
        }
        .tint(Palette.mint)
        .sheet(isPresented: $collection) { CollectionView().environmentObject(game) }
        .sheet(isPresented: $settings) { SettingsView().environmentObject(game) }
        .onChange(of: scenePhase) { _, phase in if phase != .active { game.persist() } }
    }

    private var home: some View {
        GeometryReader { geometry in
        ScrollView {
            VStack(spacing: geometry.size.height < 700 ? 16 : 24) {
                HStack {
                    Label("A LITTLE ROOM FOR WONDER", systemImage: "sparkle")
                        .font(.system(.caption2, design: .rounded, weight: .semibold)).tracking(1.8).foregroundStyle(Palette.muted)
                    Spacer(minLength: 8)
                    SmallControl(symbol: "slider.horizontal.3", label: "Settings") { settings = true }.accessibilityIdentifier("settings")
                }
                LoomMark().frame(maxWidth: geometry.size.height < 700 ? 190 : 300).frame(height: geometry.size.height < 700 ? 140 : 240).padding(.top, 8)
                VStack(spacing: 12) {
                    Text("Luma Tangle").font(.system(size: brandSize, weight: .light, design: .serif))
                        .tracking(-1.5).multilineTextAlignment(.center)
                        .fixedSize(horizontal: false, vertical: true).accessibilityAddTraits(.isHeader)
                    Text("Turn a little.\nLet the light find its way.")
                        .font(.system(.title3, design: .rounded, weight: .medium)).multilineTextAlignment(.center).foregroundStyle(Palette.muted).lineSpacing(4)
                }
                VStack(spacing: 12) {
                    Button {
                        if let levelID = game.continuationLevelID { game.open(levelID) }
                        else { collection = true }
                    } label: {
                        HStack { Text(game.continuationLevelID == nil ? "Explore your collection" : game.saved.completed.isEmpty && game.session.moves == 0 ? "Find your first light" : "Continue your journey"); Spacer(); Image(systemName: "arrow.right") }
                    }.buttonStyle(SoftButton(prominent: true)).accessibilityIdentifier("play")
                    Button { collection = true } label: {
                        HStack { Image(systemName: "square.grid.2x2"); Text("The collection"); Spacer(); Text("\(game.saved.completed.count) / 36").foregroundStyle(Palette.muted) }
                    }.buttonStyle(SoftButton()).accessibilityIdentifier("collection")
                }.frame(maxWidth: 420)
                HStack(spacing: 8) {
                    Circle().fill(Palette.mint).frame(width: 5, height: 5)
                    Text("36 quiet puzzles · No clocks · All yours")
                        .font(.system(.footnote, design: .rounded, weight: .semibold))
                        .foregroundStyle(.white).multilineTextAlignment(.center)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("homeFooter")
                }.padding(.bottom, 12)
            }.padding(.horizontal, 26).padding(.top, 12).frame(maxWidth: 650).frame(maxWidth: .infinity)
        }
        }
    }
}

struct CollectionView: View {
    @EnvironmentObject private var game: GameModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var textSize
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 30) {
                    Text("A constellation at a time.").font(.system(.title, design: .serif)).padding(.top)
                    Text("Explore in your own order. Every puzzle is always open.").font(.body).foregroundStyle(Palette.muted)
                    ForEach(0..<4) { chapter in
                        VStack(alignment: .leading, spacing: 15) {
                            HStack(alignment: .firstTextBaseline) {
                                Text(String(format: "%02d", chapter + 1)).font(.system(.caption, design: .monospaced)).foregroundStyle(Palette.mint)
                                Text(Palette.chapters[chapter]).font(.system(.title2, design: .serif))
                            }.accessibilityAddTraits(.isHeader)
                            Text(Palette.chapterNotes[chapter]).font(.subheadline).foregroundStyle(Palette.muted)
                            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: textSize.isAccessibilitySize ? 1 : 3), spacing: 10) {
                                ForEach(game.levels.filter { $0.chapter == chapter + 1 }, id: \.id) { level in
                                    Button { game.open(level.id); dismiss() } label: {
                                        VStack(spacing: 5) {
                                            HStack(spacing: 5) {
                                                Text(String(format: "%02d", level.id)).font(.system(.title3, design: .rounded, weight: .medium))
                                                if game.saved.completed.contains(level.id) { Image(systemName: "sparkle").font(.caption).foregroundStyle(Palette.cream) }
                                            }
                                            Text(level.name).font(.system(.caption2, design: .rounded)).multilineTextAlignment(.center)
                                        }.frame(maxWidth: .infinity, minHeight: 67).padding(5)
                                            .background(Palette.panel, in: RoundedRectangle(cornerRadius: 16))
                                            .overlay(RoundedRectangle(cornerRadius: 16).strokeBorder(Palette.lavender.opacity(0.15)))
                                    }.buttonStyle(.plain).accessibilityLabel("Constellation \(level.id), \(level.name)\(game.saved.completed.contains(level.id) ? ", completed" : "")")
                                        .accessibilityIdentifier("level_\(level.id)")
                                }
                            }
                        }
                    }
                }.padding(24)
            }.accessibilityIdentifier("collectionScroll")
                .background(Palette.ink).navigationTitle("The collection").navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
        }.tint(Palette.mint)
    }
}

struct SettingsView: View {
    @EnvironmentObject private var game: GameModel
    @Environment(\.dismiss) private var dismiss
    @State private var reset = false
    var body: some View {
        NavigationStack {
            Form {
                Section("Make yourself comfortable") {
                    preference("Gentle haptics", id: "haptics", isOn: Binding(get: { game.saved.haptics }, set: game.setHaptics))
                    preference("Brighter paths", id: "contrast", isOn: Binding(get: { game.saved.brighterPaths }, set: game.setBrighterPaths))
                    Text("Luma Tangle follows your iPhone’s Increase Contrast, Reduce Motion and text size settings. Stars, shapes, and labels carry meaning alongside color.").font(.footnote).foregroundStyle(Palette.muted)
                }
                Section("A small, private universe") {
                    Text("Every puzzle works offline. Your progress and preferences stay on this device. No account, ads, analytics, or purchases.")
                    Text("Deleting the app removes its local progress. There is no cloud sync.").font(.footnote).foregroundStyle(Palette.muted)
                }
                Section("How the light moves") {
                    Text("Tap a tile to rotate it clockwise. Connect the glowing sun to the hollow destination and illuminate every star. The beam updates as you turn.")
                    Text("Forks send light down both open branches. Crossings keep paths separate. Tiles with matching link marks turn together. Small lock marks show fixed tiles.")
                    Text("Hints align one tile or linked group. They are always free. Undo and restart are yours to use as often as you like.")
                }
                Section("Your journey") {
                    Text("\(game.saved.completed.count) of 36 constellations completed")
                    if game.recoveredSave {
                        Text(game.recoveryWriteBlocked
                             ? "The unreadable progress is still untouched. The recovery archive could not keep another copy, so new play is not being saved. Reset all progress only when you are ready to erase the original and its recovery copies."
                             : "A saved journey could not be read. Its original bytes were kept locally before starting fresh. Recovery copies stay here until you reset all progress.")
                            .foregroundStyle(Palette.cream)
                    }
                    Button("Reset all progress", role: .destructive) { reset = true }.accessibilityIdentifier("reset")
                }
                Section { Text("Luma Tangle · 1.0\nAn original puzzle collection for Saleh Alayed.").font(.footnote).foregroundStyle(Palette.muted) }
            }.scrollContentBackground(.hidden).background(Palette.ink)
                .navigationTitle("A quiet corner").navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() }.accessibilityIdentifier("settingsDone") } }
                .alert("Start a new journey?", isPresented: $reset) {
                    Button("Cancel", role: .cancel) { }.accessibilityIdentifier("resetCancel")
                    Button("Erase progress", role: .destructive) { game.resetProgress(); dismiss() }.accessibilityIdentifier("eraseProgress")
                } message: { Text("This removes all saved puzzles, completions, preferences, and unreadable recovery copies from this device.") }
        }.tint(Palette.mint)
    }

    private func preference(_ title: String, id: String, isOn: Binding<Bool>) -> some View {
        HStack(spacing: 12) {
            Button { isOn.wrappedValue.toggle() } label: {
                Text(title).fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                    .contentShape(Rectangle())
            }.buttonStyle(.plain).foregroundStyle(.primary).accessibilityHidden(true)
            Toggle(title, isOn: isOn).labelsHidden().fixedSize()
                .frame(minHeight: 44).accessibilityLabel(title).accessibilityIdentifier(id)
        }.accessibilityRepresentation {
            Toggle(title, isOn: isOn).accessibilityIdentifier(id)
        }
    }
}
