import SwiftUI

@main
struct LumaTangleApp: App {
    @StateObject private var game = GameModel()
    var body: some Scene {
        WindowGroup { RootView().environmentObject(game).preferredColorScheme(.dark) }
    }
}
