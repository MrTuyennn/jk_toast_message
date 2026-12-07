// swift-tools-version: 5.9
// Swift 5 language mode (tools-version 5.9). Hỗ trợ Swift Package Manager song song với CocoaPods.

import PackageDescription

let package = Package(
    name: "jk_toast_message",
    platforms: [
        .iOS("15.0")
    ],
    products: [
        .library(name: "jk-toast-message", targets: ["jk_toast_message"])
    ],
    dependencies: [
        .package(name: "FlutterFramework", path: "../FlutterFramework")
    ],
    targets: [
        .target(
            name: "jk_toast_message",
            dependencies: [
                .product(name: "FlutterFramework", package: "FlutterFramework")
            ],
            resources: [
                .process("PrivacyInfo.xcprivacy")
            ]
        )
    ]
)
