// swift-tools-version: 6.0
// Solar for iOS 1.0.0 — Swift Package manifest.
// Modules: SolarCore (engines, prompts, store, models — pure Swift + Apple frameworks),
// SolarApp (SwiftUI app target, built by SolarIOS.xcodeproj on iOS), SolarCoreTests (XCTest).
// `swift test` on macOS runs the SolarCoreTests suite (SolarCore compiles on macOS too).
import PackageDescription

let package = Package(
    name: "SolarIOS",
    platforms: [
        .iOS(.v17),
        .macOS(.v14)
    ],
    products: [
        .library(name: "SolarCore", targets: ["SolarCore"]),
        .library(name: "SolarApp", targets: ["SolarApp"])
    ],
    targets: [
        .target(
            name: "SolarCore",
            path: "Sources/SolarCore"
        ),
        .target(
            name: "SolarApp",
            dependencies: ["SolarCore"],
            path: "Sources/SolarApp"
        ),
        .testTarget(
            name: "SolarCoreTests",
            dependencies: ["SolarCore"],
            path: "Tests/SolarCoreTests"
        )
    ]
)
