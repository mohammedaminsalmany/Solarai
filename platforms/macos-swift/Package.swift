// swift-tools-version: 6.0
// Solar for macOS 6.0.0 — Swift Package manifest.
// `swift build` builds the SolarCore library and the Solar executable;
// `swift test` runs the SolarCoreTests suite. The Xcode project (SolarMac.xcodeproj) builds the
// bundled Solar.app with its Assets.xcassets, Info.plist and entitlements.
import PackageDescription

let package = Package(
    name: "SolarMac",
    platforms: [
        .macOS(.v15)
    ],
    products: [
        .library(name: "SolarCore", targets: ["SolarCore"]),
        .executable(name: "Solar", targets: ["Solar"]),
    ],
    targets: [
        .target(
            name: "SolarCore",
            path: "Sources/SolarCore"
        ),
        .executableTarget(
            name: "Solar",
            dependencies: ["SolarCore"],
            path: "Sources/SolarApp"
        ),
        .testTarget(
            name: "SolarCoreTests",
            dependencies: ["SolarCore"],
            path: "Tests/SolarCoreTests"
        ),
    ]
)
