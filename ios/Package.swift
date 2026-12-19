// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "VAD",
    platforms: [.iOS(.v13), .macOS(.v11)],
    products: [.library(name: "VAD", targets: ["VAD"])],
    dependencies: [
        .package(url: "https://github.com/microsoft/onnxruntime-swift-package-manager.git", from: "1.18.0")
    ],
    targets: [
        .target(name: "VAD", dependencies: [.product(name: "onnxruntime", package: "onnxruntime-swift-package-manager")]),
        .testTarget(name: "VADTests", dependencies: ["VAD"], resources: [.copy("Resources")])
    ]
)
