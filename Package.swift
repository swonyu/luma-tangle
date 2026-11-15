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
        .target(name: "RewardedExtras"),
        .testTarget(name: "RewardedExtrasTests", dependencies: ["RewardedExtras", "GameCore"])
    ]
)
