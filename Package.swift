// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "LumenWeaveCore",
    platforms: [.macOS(.v13), .iOS(.v17)],
    products: [
        .library(name: "GameCore", targets: ["GameCore"]),
        .library(name: "RewardedExtras", targets: ["RewardedExtras"])
    ],
    targets: [
        .target(name: "GameCore"),
        .testTarget(name: "GameCoreTests", dependencies: ["GameCore"]),
        // Exercise the same app session/persistence implementation on the host.
        // UIKit announcements/haptics remain iOS-only and require native acceptance.
        .target(name: "GameSession", dependencies: ["GameCore"], path: "App",
                exclude: ["LumaTangleApp.swift", "RootView.swift", "PuzzleView.swift", "Theme.swift",
                          "Assets.xcassets", "Info.plist", "Info 2.plist", "PrivacyInfo.xcprivacy"],
                sources: ["GameModel.swift"]),
        .testTarget(name: "GameSessionTests", dependencies: ["GameSession", "GameCore"],
                    path: "AppTests", sources: ["ProgressTests.swift"]),
        .target(name: "RewardedExtras"),
        .testTarget(name: "RewardedExtrasTests", dependencies: ["RewardedExtras", "GameCore"])
    ]
)
