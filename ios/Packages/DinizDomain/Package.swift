// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "DinizDomain",
    defaultLocalization: "fr",
    platforms: [.iOS("26.0")],
    products: [.library(name: "DinizDomain", targets: ["DinizDomain"])],
    dependencies: [
    ],
    targets: [
        .target(name: "DinizDomain", dependencies: [])
    ],
    swiftLanguageModes: [.v6]
)
